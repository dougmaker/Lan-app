package com.example.runtime

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unified HTTP/1.1 + RFC 6455 WebSocket server bound to a real TCP ServerSocket.
 * Supports sharing a single TCP port between HTTP requests and WebSocket upgrades
 * (`new WebSocket.Server({ server })`) as well as standalone WebSocket servers.
 */
class DualHttpWebSocketServer(
    val serverId: Int,
    private val onHttpRequest: (reqId: Int, method: String, url: String, headersJson: String, body: String) -> Unit,
    private val onWsConnect: (wsId: Int, url: String, headersJson: String) -> Unit,
    private val onWsMessage: (wsId: Int, message: String) -> Unit,
    private val onWsClose: (wsId: Int) -> Unit,
    private val onLog: (LogLevel, String) -> Unit
) {
    data class HttpResponsePayload(
        val statusCode: Int,
        val headers: Map<String, String>,
        val bodyBytes: ByteArray
    )

    private class WsSession(
        val id: Int,
        val socket: Socket,
        val out: OutputStream
    ) {
        val writeLock = Any()
        val closed = AtomicBoolean(false)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private val nextReqId = AtomicInteger(1)
    private val nextWsId = AtomicInteger(1)

    private val pendingHttp = ConcurrentHashMap<Int, CompletableDeferred<HttpResponsePayload>>()
    private val wsSessions = ConcurrentHashMap<Int, WsSession>()
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()

    private val _wsClientCount = MutableStateFlow(0)
    val wsClientCount: StateFlow<Int> = _wsClientCount.asStateFlow()

    var boundPort: Int = 0
        private set

    fun start(requestedPort: Int, host: String = "0.0.0.0"): Int {
        if (running.get()) return boundPort
        val bindAddr = InetAddress.getByName(host.ifBlank { "0.0.0.0" })
        val ss = ServerSocket(requestedPort.coerceAtLeast(0), 64, bindAddr)
        ss.reuseAddress = true
        serverSocket = ss
        boundPort = ss.localPort
        running.set(true)

        scope.launch {
            while (running.get()) {
                try {
                    val client = ss.accept()
                    activeSockets.add(client)
                    scope.launch { handleConnection(client) }
                } catch (e: SocketException) {
                    if (running.get()) {
                        onLog(LogLevel.WARN, "Socket accept interrupted: ${e.message}")
                    }
                    break
                } catch (e: Exception) {
                    if (running.get()) {
                        onLog(LogLevel.ERROR, "Server accept error: ${e.message}")
                    }
                }
            }
        }
        return boundPort
    }

    fun completeHttpResponse(reqId: Int, statusCode: Int, headersJson: String, body: String, isBase64: Boolean = false) {
        val deferred = pendingHttp.remove(reqId) ?: return
        val headersMap = mutableMapOf<String, String>()
        runCatching {
            val obj = JSONObject(headersJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                headersMap[k] = obj.optString(k)
            }
        }
        val bytes = if (isBase64) {
            Base64.getDecoder().decode(body)
        } else {
            body.toByteArray(Charsets.UTF_8)
        }
        deferred.complete(HttpResponsePayload(statusCode, headersMap, bytes))
    }

    fun sendWsText(wsId: Int, text: String) {
        val session = wsSessions[wsId] ?: return
        if (session.closed.get()) return
        scope.launch {
            try {
                writeWsFrame(session, opcode = 0x1, payload = text.toByteArray(Charsets.UTF_8))
            } catch (e: Exception) {
                closeWsSession(session)
            }
        }
    }

    fun closeWs(wsId: Int) {
        val session = wsSessions[wsId] ?: return
        scope.launch {
            try {
                writeWsFrame(session, opcode = 0x8, payload = ByteArray(0))
            } catch (_: Exception) {
            } finally {
                closeWsSession(session)
            }
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        pendingHttp.values.forEach { it.cancel() }
        pendingHttp.clear()
        wsSessions.values.toList().forEach { closeWsSession(it) }
        wsSessions.clear()
        activeSockets.toList().forEach { sock ->
            runCatching { sock.close() }
        }
        activeSockets.clear()
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope.cancel()
    }

    private suspend fun handleConnection(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val targetUrl = parts[1]

            val headers = linkedMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim().lowercase()
                    val value = line.substring(idx + 1).trim()
                    headers[key] = value
                }
            }

            val upgrade = headers["upgrade"]?.lowercase()
            val wsKey = headers["sec-websocket-key"]
            if (upgrade == "websocket" && !wsKey.isNullOrBlank()) {
                handleWebSocketUpgrade(socket, input, output, targetUrl, headers, wsKey)
                return
            }

            // Read HTTP request body if Content-Length is present
            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 4 * 1024 * 1024) ?: 0
            val bodyBytes = if (contentLength > 0) readExact(input, contentLength) else ByteArray(0)
            val bodyStr = bodyBytes.toString(Charsets.UTF_8)

            val reqId = nextReqId.getAndIncrement()
            val deferred = CompletableDeferred<HttpResponsePayload>()
            pendingHttp[reqId] = deferred

            val headersJson = JSONObject(headers as Map<*, *>).toString()
            onHttpRequest(reqId, method, targetUrl, headersJson, bodyStr)

            val response = withTimeoutOrNull(10_000L) { deferred.await() }
                ?: run {
                    pendingHttp.remove(reqId)
                    HttpResponsePayload(
                        504,
                        mapOf("Content-Type" to "text/plain"),
                        "Server request handler timed out".toByteArray(Charsets.UTF_8)
                    )
                }

            writeHttpResponse(output, response)
        } catch (_: Exception) {
            // Client closed or malformed request
        } finally {
            if (!wsSessions.values.any { it.socket === socket }) {
                activeSockets.remove(socket)
                runCatching { socket.close() }
            }
        }
    }

    private fun handleWebSocketUpgrade(
        socket: Socket,
        input: InputStream,
        output: OutputStream,
        url: String,
        headers: Map<String, String>,
        wsKey: String
    ) {
        val acceptSeed = "${wsKey.trim()}258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val sha1 = MessageDigest.getInstance("SHA-1").digest(acceptSeed.toByteArray(Charsets.US_ASCII))
        val acceptKey = Base64.getEncoder().encodeToString(sha1)

        val handshake = buildString {
            append("HTTP/1.1 101 Switching Protocols\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Accept: $acceptKey\r\n")
            append("\r\n")
        }
        output.write(handshake.toByteArray(Charsets.US_ASCII))
        output.flush()

        val wsId = nextWsId.getAndIncrement()
        val session = WsSession(wsId, socket, output)
        wsSessions[wsId] = session
        _wsClientCount.value = wsSessions.size

        val headersJson = JSONObject(headers as Map<*, *>).toString()
        onWsConnect(wsId, url, headersJson)

        try {
            val messageBuffer = ByteArrayOutputStream()
            var currentOpcode = -1
            while (running.get() && !session.closed.get()) {
                val b1 = input.read()
                if (b1 < 0) break
                val b2 = input.read()
                if (b2 < 0) break

                val fin = (b1 and 0x80) != 0
                val opcode = b1 and 0x0F
                val masked = (b2 and 0x80) != 0
                var payloadLen = (b2 and 0x7F).toLong()

                if (payloadLen == 126L) {
                    val hi = input.read()
                    val lo = input.read()
                    if (hi < 0 || lo < 0) break
                    payloadLen = ((hi shl 8) or lo).toLong()
                } else if (payloadLen == 127L) {
                    val lenBytes = readExact(input, 8)
                    var len = 0L
                    for (i in 0 until 8) {
                        len = (len shl 8) or (lenBytes[i].toLong() and 0xFF)
                    }
                    payloadLen = len
                }

                if (payloadLen > 4 * 1024 * 1024) {
                    throw IOException("WebSocket frame exceeds 4MB limit")
                }

                val maskKey = if (masked) readExact(input, 4) else null
                val payload = if (payloadLen > 0) readExact(input, payloadLen.toInt()) else ByteArray(0)
                if (maskKey != null) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
                    }
                }

                when (opcode) {
                    0x8 -> { // Close
                        runCatching { writeWsFrame(session, 0x8, ByteArray(0)) }
                        break
                    }
                    0x9 -> { // Ping -> Pong
                        runCatching { writeWsFrame(session, 0xA, payload) }
                    }
                    0xA -> { // Pong
                        // Ignore
                    }
                    0x0 -> { // Continuation
                        messageBuffer.write(payload)
                        if (fin && (currentOpcode == 0x1 || currentOpcode == 0x2)) {
                            val text = messageBuffer.toByteArray().toString(Charsets.UTF_8)
                            messageBuffer.reset()
                            currentOpcode = -1
                            onWsMessage(wsId, text)
                        }
                    }
                    0x1, 0x2 -> { // Text or Binary
                        if (fin) {
                            onWsMessage(wsId, payload.toString(Charsets.UTF_8))
                        } else {
                            currentOpcode = opcode
                            messageBuffer.reset()
                            messageBuffer.write(payload)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Connection ended
        } finally {
            closeWsSession(session)
        }
    }

    private fun closeWsSession(session: WsSession) {
        if (!session.closed.compareAndSet(false, true)) return
        wsSessions.remove(session.id)
        _wsClientCount.value = wsSessions.size
        activeSockets.remove(session.socket)
        runCatching { session.socket.close() }
        onWsClose(session.id)
    }

    private fun writeWsFrame(session: WsSession, opcode: Int, payload: ByteArray) {
        synchronized(session.writeLock) {
            if (session.closed.get()) return
            val len = payload.size
            val out = ByteArrayOutputStream(len + 10)
            out.write(0x80 or (opcode and 0x0F))
            when {
                len <= 125 -> out.write(len)
                len <= 65535 -> {
                    out.write(126)
                    out.write((len shr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
                else -> {
                    out.write(127)
                    val l = len.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        out.write(((l shr shift) and 0xFF).toInt())
                    }
                }
            }
            out.write(payload)
            session.out.write(out.toByteArray())
            session.out.flush()
        }
    }

    private fun writeHttpResponse(output: OutputStream, payload: HttpResponsePayload) {
        val statusText = when (payload.statusCode) {
            200 -> "OK"
            201 -> "Created"
            204 -> "No Content"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            500 -> "Internal Server Error"
            504 -> "Gateway Timeout"
            else -> "Status"
        }
        val mergedHeaders = linkedMapOf<String, String>()
        mergedHeaders["Access-Control-Allow-Origin"] = "*"
        mergedHeaders["Connection"] = "close"
        payload.headers.forEach { (k, v) ->
            if (!k.equals("content-length", ignoreCase = true) && !k.equals("transfer-encoding", ignoreCase = true)) {
                mergedHeaders[k] = v
            }
        }
        mergedHeaders["Content-Length"] = payload.bodyBytes.size.toString()

        val head = buildString {
            append("HTTP/1.1 ${payload.statusCode} $statusText\r\n")
            mergedHeaders.forEach { (k, v) ->
                append("$k: $v\r\n")
            }
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.US_ASCII))
        if (payload.bodyBytes.isNotEmpty()) {
            output.write(payload.bodyBytes)
        }
        output.flush()
    }

    private fun readAsciiLine(input: InputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("US-ASCII")
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val end = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, end, Charsets.US_ASCII)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buf, offset, count - offset)
            if (read < 0) throw EOFException("Unexpected EOF")
            offset += read
        }
        return buf
    }
}

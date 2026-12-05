package com.example.network

import com.example.runtime.DualHttpWebSocketServer
import com.example.runtime.LogLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets

enum class DiagnosticStageStatus {
    PENDING,
    RUNNING,
    PASSED,
    FAILED
}

data class VisibilityTestReport(
    val targetLabel: String = "",
    val discoveryStatus: DiagnosticStageStatus = DiagnosticStageStatus.PENDING,
    val resolutionStatus: DiagnosticStageStatus = DiagnosticStageStatus.PENDING,
    val tcpStatus: DiagnosticStageStatus = DiagnosticStageStatus.PENDING,
    val handshakeStatus: DiagnosticStageStatus = DiagnosticStageStatus.PENDING,
    val resolvedHost: String? = null,
    val resolvedPort: Int = 0,
    val latencyMs: Long? = null,
    val summaryMessage: String = "Ready to test offline LAN visibility."
) {
    val isCompleteSuccess: Boolean
        get() = discoveryStatus == DiagnosticStageStatus.PASSED &&
            resolutionStatus == DiagnosticStageStatus.PASSED &&
            tcpStatus == DiagnosticStageStatus.PASSED &&
            handshakeStatus == DiagnosticStageStatus.PASSED
}

data class DiagnosticHostState(
    val isHostingTestLobby: Boolean = false,
    val port: Int = 0,
    val hostIp: String? = null,
    val receivedPingsCount: Int = 0,
    val lastEvent: String = "Test lobby stopped."
)

/**
 * Implements Section 10: Test Offline Network Visibility.
 * Runs an isolated temporary test lobby (separate from game servers) and verifies
 * Discovery, Service Resolution, TCP Connectivity, and real WebSocket PING/PONG handshake.
 */
class OfflineVisibilityDiagnostic(
    private val nsdManager: LanNsdManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _hostState = MutableStateFlow(DiagnosticHostState())
    val hostState: StateFlow<DiagnosticHostState> = _hostState.asStateFlow()

    private val _report = MutableStateFlow(VisibilityTestReport())
    val report: StateFlow<VisibilityTestReport> = _report.asStateFlow()

    private var diagServer: DualHttpWebSocketServer? = null

    fun startTemporaryTestLobby() {
        stopTemporaryTestLobby()
        val net = NetworkUtils.getLocalNetworkSummary()
        lateinit var server: DualHttpWebSocketServer
        server = DualHttpWebSocketServer(
            serverId = 9001,
            onHttpRequest = { reqId, _, url, _, _ ->
                if (url.startsWith("/lan-ping")) {
                    val body = """{"type":"PONG","ts":${System.currentTimeMillis()}}"""
                    server.completeHttpResponse(reqId, 200, """{"Content-Type":"application/json"}""", body)
                    _hostState.value = _hostState.value.copy(
                        receivedPingsCount = _hostState.value.receivedPingsCount + 1,
                        lastEvent = "Answered HTTP PING -> PONG"
                    )
                } else {
                    server.completeHttpResponse(reqId, 200, """{"Content-Type":"text/plain"}""", "LAN Discovered Diagnostic Probe")
                }
            },
            onWsConnect = { _, _, _ ->
                _hostState.value = _hostState.value.copy(
                    lastEvent = "Diagnostic peer connected via WebSocket."
                )
            },
            onWsMessage = { wsId, msg ->
                if (msg.startsWith("PING")) {
                    val reply = "PONG" + msg.removePrefix("PING")
                    server.sendWsText(wsId, reply)
                    _hostState.value = _hostState.value.copy(
                        receivedPingsCount = _hostState.value.receivedPingsCount + 1,
                        lastEvent = "Exchanged $msg -> $reply"
                    )
                }
            },
            onWsClose = {},
            onLog = { level, msg ->
                if (level == LogLevel.ERROR) {
                    _hostState.value = _hostState.value.copy(lastEvent = msg)
                }
            }
        )

        val actualPort = runCatching { server.start(0, "0.0.0.0") }.getOrElse { err ->
            _hostState.value = DiagnosticHostState(
                isHostingTestLobby = false,
                lastEvent = "Failed to bind diagnostic socket: ${err.message}"
            )
            return
        }

        diagServer = server
        nsdManager.registerDiagnosticLobby(actualPort)
        _hostState.value = DiagnosticHostState(
            isHostingTestLobby = true,
            port = actualPort,
            hostIp = net.primaryIpv4,
            receivedPingsCount = 0,
            lastEvent = "Advertising diagnostic NSD lobby on ${net.primaryIpv4 ?: "0.0.0.0"}:$actualPort"
        )
    }

    fun stopTemporaryTestLobby() {
        nsdManager.unregisterDiagnosticLobby()
        diagServer?.stop()
        diagServer = null
        _hostState.value = DiagnosticHostState(
            isHostingTestLobby = false,
            lastEvent = "Diagnostic test lobby stopped."
        )
    }

    fun runConnectionTest(lobby: DiscoveredLobby) {
        scope.launch {
            runConnectionTestSync(lobby)
        }
    }

    suspend fun runConnectionTestSync(lobby: DiscoveredLobby): VisibilityTestReport = withContext(Dispatchers.IO) {
        var current = VisibilityTestReport(
            targetLabel = lobby.projectName,
            discoveryStatus = DiagnosticStageStatus.PASSED,
            resolutionStatus = if (lobby.isResolved && !lobby.hostAddress.isNullOrBlank() && lobby.port > 0) {
                DiagnosticStageStatus.PASSED
            } else {
                DiagnosticStageStatus.FAILED
            },
            tcpStatus = DiagnosticStageStatus.PENDING,
            handshakeStatus = DiagnosticStageStatus.PENDING,
            resolvedHost = lobby.hostAddress,
            resolvedPort = lobby.port,
            summaryMessage = "Checking service resolution..."
        )
        _report.value = current

        val host = lobby.hostAddress
        val port = lobby.port
        if (host.isNullOrBlank() || port <= 0) {
            current = current.copy(
                resolutionStatus = DiagnosticStageStatus.FAILED,
                summaryMessage = "Discovery succeeded, but NSD service resolution did not return a valid IP and port."
            )
            _report.value = current
            return@withContext current
        }

        // Stage 3: Raw TCP socket connectivity
        current = current.copy(
            tcpStatus = DiagnosticStageStatus.RUNNING,
            summaryMessage = "Testing TCP socket connection to $host:$port..."
        )
        _report.value = current

        val tcpOk = runCatching {
            Socket().use { sock ->
                sock.connect(InetSocketAddress(host, port), 3500)
            }
            true
        }.getOrDefault(false)

        if (!tcpOk) {
            current = current.copy(
                tcpStatus = DiagnosticStageStatus.FAILED,
                handshakeStatus = DiagnosticStageStatus.FAILED,
                summaryMessage = "Discovery and resolution worked ($host:$port), but TCP connection failed or was refused."
            )
            _report.value = current
            return@withContext current
        }

        current = current.copy(
            tcpStatus = DiagnosticStageStatus.PASSED,
            handshakeStatus = DiagnosticStageStatus.RUNNING,
            summaryMessage = "TCP connected! Performing PING/PONG WebSocket handshake..."
        )
        _report.value = current

        // Stage 4: Real WebSocket PING/PONG application-level handshake
        val startNs = System.nanoTime()
        val handshakeResult = performWsPingPong(host, port)
        val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        current = if (handshakeResult.isSuccess) {
            current.copy(
                handshakeStatus = DiagnosticStageStatus.PASSED,
                latencyMs = rttMs,
                summaryMessage = "All 4 stages passed! ${handshakeResult.getOrNull()} (${rttMs}ms RTT)."
            )
        } else {
            current.copy(
                handshakeStatus = DiagnosticStageStatus.FAILED,
                summaryMessage = "TCP reachable at $host:$port, but PING/PONG handshake failed: ${handshakeResult.exceptionOrNull()?.message}"
            )
        }
        _report.value = current
        current
    }

    private suspend fun performWsPingPong(host: String, port: Int): Result<String> {
        val deferred = CompletableDeferred<Result<String>>()
        val token = System.currentTimeMillis().toString()
        val expectedPong = "PONG:$token"

        val client = object : WebSocketClient(URI("ws://$host:$port")) {
            override fun onOpen(handshakedata: ServerHandshake?) {
                send("PING:$token")
            }

            override fun onMessage(message: String?) {
                if (message == expectedPong || message?.startsWith("PONG") == true) {
                    deferred.complete(Result.success("Received $message"))
                } else {
                    deferred.complete(Result.failure(IllegalStateException("Unexpected reply: $message")))
                }
            }

            override fun onClose(code: Int, reason: String?, remote: Boolean) {
                if (!deferred.isCompleted) {
                    deferred.complete(Result.failure(IllegalStateException("Closed before PONG ($code: $reason)")))
                }
            }

            override fun onError(ex: Exception?) {
                if (!deferred.isCompleted) {
                    deferred.complete(Result.failure(ex ?: IllegalStateException("WebSocket handshake error")))
                }
            }
        }
        client.connectionLostTimeout = 4
        client.connect()

        val result = withTimeoutOrNull(4500L) {
            deferred.await()
        } ?: Result.failure(IllegalStateException("Timed out waiting for PONG reply"))

        runCatching { client.close() }
        return result
    }
}

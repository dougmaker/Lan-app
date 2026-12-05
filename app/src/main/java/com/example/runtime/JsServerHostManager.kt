package com.example.runtime

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.FunctionBinding
import com.dokar.quickjs.binding.ObjectBindingScope
import com.dokar.quickjs.binding.define
import com.example.project.GameProject
import com.example.project.ProjectValidator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Manages the active JavaScript server instance for a single hosted GameProject.
 * Ensures single-threaded QuickJS access, clean socket/port release on shutdown,
 * sandboxed file access, and deterministic lifecycle state transitions.
 */
class JsServerHostManager {

    private val _status = MutableStateFlow(HostServerStatus())
    val status: StateFlow<HostServerStatus> = _status.asStateFlow()

    private val lock = Any()
    private var jsExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "lan-js-runtime").apply { isDaemon = true }
    }
    private var jsDispatcher: CoroutineDispatcher = jsExecutor.asCoroutineDispatcher()
    private var runtimeScope: CoroutineScope? = null
    private var timerScheduler: ScheduledExecutorService? = null
    private var quickJs: QuickJs? = null

    private val servers = ConcurrentHashMap<Int, DualHttpWebSocketServer>()
    private val scheduledTimers = ConcurrentHashMap<Int, ScheduledFuture<*>>()
    private val nextServerId = AtomicInteger(1)
    private var primaryListeningPort = 0

    fun startProjectServer(
        project: GameProject,
        hostAddress: String?,
        onServerStarted: (port: Int) -> Unit,
        onServerStopped: () -> Unit,
        onServerFailed: (String) -> Unit
    ) {
        synchronized(lock) {
            if (_status.value.state == ServerState.RUNNING || _status.value.state == ServerState.STARTING) {
                if (_status.value.projectId == project.manifest.id) {
                    appendLog(LogLevel.WARN, "Server is already active for ${project.manifest.name}.")
                    return
                }
                stopServerSync()
            }

            primaryListeningPort = 0
            _status.value = HostServerStatus(
                state = ServerState.STARTING,
                projectId = project.manifest.id,
                projectName = project.manifest.name,
                hostAddress = hostAddress,
                port = 0,
                connectedPlayers = 0,
                errorMessage = null,
                logs = emptyList()
            )
        }

        val projectDir = File(project.directoryPath)
        val serverFile = ProjectValidator.resolveSafeChild(projectDir, project.manifest.serverJs)
        if (serverFile == null || !serverFile.exists()) {
            val err = "Server file '${project.manifest.serverJs}' not found in project."
            failServer(err, onServerFailed)
            return
        }

        if (!project.validation.isCompatible) {
            val firstError = project.validation.issues.firstOrNull { it.severity == com.example.project.ValidationSeverity.ERROR }
            val err = firstError?.let { "${it.title}: ${it.detail}" } ?: "Project validation failed."
            failServer(err, onServerFailed)
            return
        }

        if (jsExecutor.isShutdown) {
            jsExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "lan-js-runtime").apply { isDaemon = true }
            }
            jsDispatcher = jsExecutor.asCoroutineDispatcher()
        }

        val scope = CoroutineScope(SupervisorJob() + jsDispatcher)
        runtimeScope = scope
        timerScheduler = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "lan-js-timers").apply { isDaemon = true }
        }

        scope.launch {
            try {
                appendLog(LogLevel.INFO, "Starting QuickJS runtime for ${project.manifest.name}...")
                val qjs = QuickJs.create(jsDispatcher)
                quickJs = qjs

                bindNativeHostBridge(qjs, projectDir, scope)

                val prelude = NodeCompatPrelude.buildPreludeScript(
                    preferredPort = project.manifest.preferredPort,
                    entryServerFile = project.manifest.serverJs
                )
                qjs.evaluate<Any?>(prelude)

                val serverCode = serverFile.readText(Charsets.UTF_8)
                qjs.evaluate<Any?>(serverCode)

                if (primaryListeningPort <= 0) {
                    // Give microtasks/promises one tick to call listen()
                    val firstServer = servers.values.firstOrNull { it.boundPort > 0 }
                    if (firstServer != null) {
                        primaryListeningPort = firstServer.boundPort
                    }
                }

                if (primaryListeningPort <= 0) {
                    throw IllegalStateException("server.js executed without calling server.listen(). No active listening port detected.")
                }

                _status.value = _status.value.copy(
                    state = ServerState.RUNNING,
                    port = primaryListeningPort,
                    errorMessage = null
                )
                appendLog(LogLevel.INFO, "Server listening on ${hostAddress ?: "0.0.0.0"}:$primaryListeningPort")
                onServerStarted(primaryListeningPort)
            } catch (e: Throwable) {
                val msg = e.message ?: e::class.java.simpleName
                appendLog(LogLevel.ERROR, "Server startup failed: $msg")
                cleanupRuntimeResources()
                _status.value = _status.value.copy(
                    state = ServerState.FAILED,
                    port = 0,
                    connectedPlayers = 0,
                    errorMessage = msg
                )
                onServerFailed(msg)
                onServerStopped()
            }
        }
    }

    fun stopServer(onStopped: () -> Unit = {}) {
        synchronized(lock) {
            if (_status.value.state == ServerState.STOPPED) {
                onStopped()
                return
            }
            _status.value = _status.value.copy(state = ServerState.STOPPING)
            appendLog(LogLevel.INFO, "Stopping local server...")
        }
        stopServerSync()
        _status.value = _status.value.copy(
            state = ServerState.STOPPED,
            port = 0,
            connectedPlayers = 0
        )
        appendLog(LogLevel.INFO, "Server stopped and ports released.")
        onStopped()
    }

    fun updateHostAddress(ip: String?) {
        _status.value = _status.value.copy(hostAddress = ip)
    }

    private fun stopServerSync() {
        cleanupRuntimeResources()
    }

    private fun cleanupRuntimeResources() {
        scheduledTimers.values.forEach { it.cancel(false) }
        scheduledTimers.clear()
        runCatching { timerScheduler?.shutdownNow() }
        timerScheduler = null

        servers.values.toList().forEach { runCatching { it.stop() } }
        servers.clear()
        primaryListeningPort = 0

        runtimeScope?.cancel()
        runtimeScope = null

        val qjsToClose = quickJs
        quickJs = null
        if (qjsToClose != null) {
            if (Thread.currentThread().name == "lan-js-runtime") {
                runCatching { qjsToClose.close() }
            } else {
                // Close on jsDispatcher with bounded wait so UI/caller thread never deadlocks
                val executor = Executors.newSingleThreadExecutor()
                val future = executor.submit {
                    runCatching { qjsToClose.close() }
                }
                runCatching { future.get(1500, TimeUnit.MILLISECONDS) }
                executor.shutdownNow()
            }
        }
    }

    private fun ObjectBindingScope.fn(
        name: String,
        block: (Array<Any?>) -> Any?
    ) {
        function(name, object : FunctionBinding<Any?> {
            override fun invoke(args: Array<Any?>): Any? = block(args)
        })
    }

    private fun bindNativeHostBridge(qjs: QuickJs, projectDir: File, scope: CoroutineScope) {
        qjs.define("__lan") {
            fn("log") { args ->
                val levelStr = args.getOrNull(0)?.toString() ?: "INFO"
                val msg = args.getOrNull(1)?.toString() ?: ""
                val level = runCatching { LogLevel.valueOf(levelStr) }.getOrDefault(LogLevel.INFO)
                appendLog(level, msg)
                Unit
            }

            fn("scheduleTimer") { args ->
                val id = (args.getOrNull(0) as? Number)?.toInt() ?: return@fn Unit
                val delayMs = ((args.getOrNull(1) as? Number)?.toLong() ?: 0L).coerceAtLeast(1L)
                val repeat = (args.getOrNull(2) as? Boolean) ?: false
                val scheduler = timerScheduler ?: return@fn Unit

                val runnable = Runnable {
                    if (quickJs == null) return@Runnable
                    scope.launch {
                        runCatching {
                            quickJs?.evaluate<Any?>("__lanDispatchTimer($id)")
                        }.onFailure { err ->
                            appendLog(LogLevel.ERROR, "Timer error: ${err.message}")
                        }
                    }
                }
                val future = if (repeat) {
                    scheduler.scheduleAtFixedRate(runnable, delayMs, delayMs, TimeUnit.MILLISECONDS)
                } else {
                    scheduler.schedule(runnable, delayMs, TimeUnit.MILLISECONDS)
                }
                scheduledTimers[id] = future
                Unit
            }

            fn("cancelTimer") { args ->
                val id = (args.getOrNull(0) as? Number)?.toInt() ?: return@fn Unit
                scheduledTimers.remove(id)?.cancel(false)
                Unit
            }

            fn("createServer") { _ ->
                val sid = nextServerId.getAndIncrement()
                lateinit var dualServer: DualHttpWebSocketServer
                dualServer = DualHttpWebSocketServer(
                    serverId = sid,
                    onHttpRequest = { reqId, method, url, headersJson, body ->
                        scope.launch {
                            runCatching {
                                quickJs?.evaluate<Any?>(
                                    "__lanOnHttpRequest($sid, $reqId, ${JSONObject.quote(method)}, ${JSONObject.quote(url)}, ${JSONObject.quote(headersJson)}, ${JSONObject.quote(body)})"
                                )
                            }.onFailure { err ->
                                appendLog(LogLevel.ERROR, "HTTP dispatch error: ${err.message}")
                            }
                        }
                    },
                    onWsConnect = { wsId, url, headersJson ->
                        scope.launch {
                            updateConnectedPlayerCount()
                            runCatching {
                                quickJs?.evaluate<Any?>(
                                    "__lanOnWsConnect($sid, $wsId, ${JSONObject.quote(url)}, ${JSONObject.quote(headersJson)})"
                                )
                            }.onFailure { err ->
                                appendLog(LogLevel.ERROR, "WS connect error: ${err.message}")
                            }
                        }
                    },
                    onWsMessage = { wsId, message ->
                        scope.launch {
                            runCatching {
                                quickJs?.evaluate<Any?>(
                                    "__lanOnWsMessage($wsId, ${JSONObject.quote(message)})"
                                )
                            }.onFailure { err ->
                                appendLog(LogLevel.ERROR, "WS message error: ${err.message}")
                            }
                        }
                    },
                    onWsClose = { wsId ->
                        scope.launch {
                            updateConnectedPlayerCount()
                            runCatching {
                                quickJs?.evaluate<Any?>("__lanOnWsClose($wsId)")
                            }
                        }
                    },
                    onLog = { level, msg -> appendLog(level, msg) }
                )
                servers[sid] = dualServer
                sid
            }

            fn("listenServer") { args ->
                val sid = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                val port = (args.getOrNull(1) as? Number)?.toInt() ?: 0
                val host = args.getOrNull(2)?.toString() ?: "0.0.0.0"
                val srv = servers[sid] ?: error("Unknown server id: $sid")
                val actual = srv.start(port, host)
                if (primaryListeningPort == 0) {
                    primaryListeningPort = actual
                }
                actual
            }

            fn("stopServer") { args ->
                val sid = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                servers.remove(sid)?.stop()
                Unit
            }

            fn("completeHttp") { args ->
                val sid = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                val reqId = (args.getOrNull(1) as? Number)?.toInt() ?: 0
                val status = (args.getOrNull(2) as? Number)?.toInt() ?: 200
                val headersJson = args.getOrNull(3)?.toString() ?: "{}"
                val body = args.getOrNull(4)?.toString() ?: ""
                servers[sid]?.completeHttpResponse(reqId, status, headersJson, body)
                Unit
            }

            fn("sendWs") { args ->
                val sid = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                val wsId = (args.getOrNull(1) as? Number)?.toInt() ?: 0
                val text = args.getOrNull(2)?.toString() ?: ""
                servers[sid]?.sendWsText(wsId, text)
                Unit
            }

            fn("closeWs") { args ->
                val sid = (args.getOrNull(0) as? Number)?.toInt() ?: 0
                val wsId = (args.getOrNull(1) as? Number)?.toInt() ?: 0
                servers[sid]?.closeWs(wsId)
                Unit
            }

            fn("fsExists") { args ->
                val rel = args.getOrNull(0)?.toString() ?: ""
                val target = ProjectValidator.resolveSafeChild(projectDir, rel)
                target?.exists() == true
            }

            fn("fsIsDir") { args ->
                val rel = args.getOrNull(0)?.toString() ?: ""
                val target = ProjectValidator.resolveSafeChild(projectDir, rel)
                target?.isDirectory == true
            }

            fn("fsSize") { args ->
                val rel = args.getOrNull(0)?.toString() ?: ""
                val target = ProjectValidator.resolveSafeChild(projectDir, rel)
                (target?.length() ?: 0L).toInt()
            }

            fn("fsReadText") { args ->
                val rel = args.getOrNull(0)?.toString() ?: ""
                val target = ProjectValidator.resolveSafeChild(projectDir, rel)
                if (target != null && target.exists() && target.isFile) {
                    target.readText(Charsets.UTF_8)
                } else {
                    null
                }
            }

            fn("fsWriteText") { args ->
                val rel = args.getOrNull(0)?.toString() ?: ""
                val data = args.getOrNull(1)?.toString() ?: ""
                val target = ProjectValidator.resolveSafeChild(projectDir, rel)
                if (target != null) {
                    target.parentFile?.mkdirs()
                    target.writeText(data, Charsets.UTF_8)
                    true
                } else {
                    false
                }
            }

            fn("fsListDir") { args ->
                val rel = args.getOrNull(0)?.toString() ?: "."
                val target = if (rel == "." || rel.isEmpty()) projectDir else ProjectValidator.resolveSafeChild(projectDir, rel)
                val names = target?.list()?.toList() ?: emptyList()
                JSONArray(names).toString()
            }

            fn("resolveModule") { args ->
                val modId = args.getOrNull(0)?.toString() ?: ""
                resolveLocalModulePath(projectDir, modId)
            }

            fn("mimeType") { args ->
                val p = args.getOrNull(0)?.toString() ?: ""
                guessMimeType(p)
            }

            fn("randomUuid") { _ -> UUID.randomUUID().toString() }

            fn("base64Decode") { args ->
                val str = args.getOrNull(0)?.toString() ?: ""
                val bytes = Base64.getDecoder().decode(str)
                String(bytes, Charsets.ISO_8859_1)
            }

            fn("base64EncodeBytes") { args ->
                val list = args.getOrNull(0) as? List<*> ?: emptyList<Any>()
                val bytes = ByteArray(list.size) { i -> ((list[i] as? Number)?.toInt() ?: 0).toByte() }
                Base64.getEncoder().encodeToString(bytes)
            }
        }
    }

    private fun resolveLocalModulePath(projectDir: File, modId: String): String? {
        val candidates = if (modId.startsWith("./") || modId.startsWith("../") || modId.startsWith("/")) {
            listOf(modId, "$modId.js", "$modId.json", "$modId/index.js")
        } else {
            listOf(
                "node_modules/$modId.js",
                "node_modules/$modId/index.js",
                "node_modules/$modId/package.json"
            )
        }
        for (c in candidates) {
            val file = ProjectValidator.resolveSafeChild(projectDir, c) ?: continue
            if (file.exists() && file.isFile) {
                if (file.name == "package.json") {
                    val main = runCatching {
                        JSONObject(file.readText()).optString("main").ifBlank { "index.js" }
                    }.getOrDefault("index.js")
                    val mainRel = c.removeSuffix("package.json") + main
                    val mainFile = ProjectValidator.resolveSafeChild(projectDir, mainRel)
                    if (mainFile != null && mainFile.exists() && mainFile.isFile) {
                        return mainFile.relativeTo(projectDir).path.replace('\\', '/')
                    }
                }
                return file.relativeTo(projectDir).path.replace('\\', '/')
            }
        }
        return null
    }

    private fun guessMimeType(path: String): String {
        return when (path.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html; charset=utf-8"
            "js", "mjs" -> "application/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "svg" -> "image/svg+xml"
            "wasm" -> "application/wasm"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            else -> "application/octet-stream"
        }
    }

    private fun updateConnectedPlayerCount() {
        val total = servers.values.sumOf { it.wsClientCount.value }
        _status.value = _status.value.copy(connectedPlayers = total)
    }

    private fun failServer(message: String, onFailed: (String) -> Unit) {
        appendLog(LogLevel.ERROR, message)
        _status.value = _status.value.copy(
            state = ServerState.FAILED,
            port = 0,
            connectedPlayers = 0,
            errorMessage = message
        )
        onFailed(message)
    }

    private fun appendLog(level: LogLevel, message: String) {
        val entry = ServerLogEntry(System.currentTimeMillis(), level, message)
        val current = _status.value.logs
        val updated = (current + entry).takeLast(200)
        _status.value = _status.value.copy(logs = updated)
    }
}

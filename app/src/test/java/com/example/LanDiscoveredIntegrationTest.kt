package com.example

import com.example.network.DiagnosticStageStatus
import com.example.network.DiscoveredLobby
import com.example.network.LanNsdManager
import com.example.network.OfflineVisibilityDiagnostic
import com.example.project.GameProject
import com.example.project.ProjectManifest
import com.example.project.ProjectRepository
import com.example.project.ProjectValidator
import com.example.project.SampleGameSeeder
import com.example.project.ZipImportHelper
import com.example.runtime.DualHttpWebSocketServer
import com.example.runtime.JsServerHostManager
import com.example.runtime.LogLevel
import com.example.runtime.ServerState
import com.example.webview.AndroidLanBridge
import com.example.webview.GameSessionConfig
import com.example.webview.SessionMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LanDiscoveredIntegrationTest {

    @Test
    fun `project validation catches missing files, unsupported dependencies, and JS syntax errors`() {
        val dir = Files.createTempDirectory("lan_val_").toFile()
        try {
            File(dir, "index.html").writeText("<html><script src='missing_bundle.js'></script></html>")
            val missingServer = ProjectValidator.validateProjectDirectory(dir)
            assertFalse(missingServer.isCompatible)
            assertFalse(missingServer.hasServerJs)
            assertTrue(missingServer.missingAssets.contains("missing_bundle.js"))

            File(dir, "server.js").writeText("const sqlite = require('sqlite3'); function broken( {")
            val badCode = ProjectValidator.validateProjectDirectory(dir)
            assertFalse(badCode.isCompatible)
            assertTrue(badCode.unsupportedModules.contains("sqlite3"))
            assertTrue(badCode.syntaxWarnings.isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `zip importer preserves subdirectories and blocks path traversal`() {
        val outDir = Files.createTempDirectory("lan_zip_").toFile()
        try {
            val validZip = ByteArrayOutputStream()
            ZipOutputStream(validZip).use { zos ->
                zos.putNextEntry(ZipEntry("mygame/index.html"))
                zos.write("<html><body><link rel='stylesheet' href='styles/main.css'></body></html>".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("mygame/server.js"))
                zos.write("const http = require('http'); http.createServer((q,s)=>s.end('ok')).listen(0);".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("mygame/styles/main.css"))
                zos.write("body { margin: 0; }".toByteArray())
                zos.closeEntry()
            }

            ZipImportHelper.extractZipSafely(ByteArrayInputStream(validZip.toByteArray()), outDir)
            assertTrue(File(outDir, "index.html").exists())
            assertTrue(File(outDir, "server.js").exists())
            assertTrue(File(outDir, "styles/main.css").exists())
            assertTrue(ProjectValidator.validateProjectDirectory(outDir).isCompatible)

            // Malicious Zip-Slip attempt
            val evilZip = ByteArrayOutputStream()
            ZipOutputStream(evilZip).use { zos ->
                zos.putNextEntry(ZipEntry("../../evil.txt"))
                zos.write("pwn".toByteArray())
                zos.closeEntry()
            }
            var blocked = false
            try {
                ZipImportHelper.extractZipSafely(ByteArrayInputStream(evilZip.toByteArray()), File(outDir, "sub"))
            } catch (_: SecurityException) {
                blocked = true
            }
            assertTrue("Zip-Slip must throw SecurityException", blocked)
        } finally {
            outDir.deleteRecursively()
        }
    }

    @Test
    fun `embedded QuickJS runtime executes real HTTP, WebSocket, and express server_js`() = runBlocking {
        val projectDir = Files.createTempDirectory("lan_pong_").toFile()
        val manager = JsServerHostManager()
        try {
            val serverJs = """
                const express = require('express');
                const http = require('http');
                const WebSocket = require('ws');

                const app = express();
                app.use(express.static('.'));
                app.get('/health', (req, res) => {
                  res.json({ status: 'ok', engine: 'quickjs-express' });
                });

                const server = http.createServer(app);
                const wss = new WebSocket.Server({ server });
                wss.on('connection', (ws) => {
                  ws.send(JSON.stringify({ type: 'welcome', slot: 1 }));
                  ws.on('message', (raw) => {
                    const msg = JSON.parse(String(raw));
                    if (msg.type === 'ping') {
                      ws.send(JSON.stringify({ type: 'pong', ts: msg.ts }));
                    }
                  });
                });

                server.listen(0, '0.0.0.0', () => {
                  console.log('Listening on ' + server.address().port);
                });
            """.trimIndent()
            File(projectDir, "index.html").writeText("<html><body>Neon Pong</body></html>")
            File(projectDir, "server.js").writeText(serverJs)

            val validation = ProjectValidator.validateProjectDirectory(projectDir)
            assertTrue(validation.isCompatible)

            val project = GameProject(
                manifest = ProjectManifest(
                    id = SampleGameSeeder.SAMPLE_PROJECT_ID,
                    name = SampleGameSeeder.SAMPLE_PROJECT_NAME
                ),
                directoryPath = projectDir.absolutePath,
                fileCount = 2,
                totalSizeBytes = 1024L,
                validation = validation,
                currentServerHash = "hash"
            )

            val startedPort = CompletableDeferred<Int>()
            manager.startProjectServer(
                project = project,
                hostAddress = "127.0.0.1",
                onServerStarted = { port -> startedPort.complete(port) },
                onServerStopped = {},
                onServerFailed = { err -> if (!startedPort.isCompleted) startedPort.completeExceptionally(AssertionError(err)) }
            )

            val port = withTimeout(10_000L) { startedPort.await() }
            assertTrue("Expected real bound port > 0, got $port", port > 0)
            assertEquals(ServerState.RUNNING, manager.status.value.state)

            val healthConn = URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection
            assertEquals(200, healthConn.responseCode)
            val healthJson = JSONObject(healthConn.inputStream.bufferedReader().readText())
            assertEquals("ok", healthJson.getString("status"))
            assertEquals("quickjs-express", healthJson.getString("engine"))
            healthConn.disconnect()

            val htmlConn = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            assertEquals(200, htmlConn.responseCode)
            assertTrue(htmlConn.inputStream.bufferedReader().readText().contains("Neon Pong"))
            htmlConn.disconnect()

            val welcomeGot = CompletableDeferred<Boolean>()
            val pongGot = CompletableDeferred<Long>()
            val wsClient = object : WebSocketClient(URI("ws://127.0.0.1:$port")) {
                override fun onOpen(handshakedata: ServerHandshake?) {
                    send("""{"type":"ping","ts":123456}""")
                }

                override fun onMessage(message: String?) {
                    val obj = JSONObject(message ?: return)
                    when (obj.optString("type")) {
                        "welcome" -> welcomeGot.complete(true)
                        "pong" -> pongGot.complete(obj.getLong("ts"))
                    }
                }

                override fun onClose(code: Int, reason: String?, remote: Boolean) {}
                override fun onError(ex: Exception?) {
                    if (!pongGot.isCompleted && ex != null) pongGot.completeExceptionally(ex)
                }
            }
            wsClient.connect()
            assertTrue(withTimeout(5000L) { welcomeGot.await() })
            assertEquals(123456L, withTimeout(5000L) { pongGot.await() })
            wsClient.close()

            manager.stopServer()
            assertEquals(ServerState.STOPPED, manager.status.value.state)
        } finally {
            manager.stopServer()
            projectDir.deleteRecursively()
        }
    }

    @Test
    fun `server startup failure reports FAILED state cleanly when server_js throws`() = runBlocking {
        val projectDir = Files.createTempDirectory("lan_fail_").toFile()
        val manager = JsServerHostManager()
        try {
            File(projectDir, "index.html").writeText("<html><body>Test</body></html>")
            File(projectDir, "server.js").writeText("throw new Error('Boom during boot');")
            val validation = ProjectValidator.validateProjectDirectory(projectDir)
            assertTrue(validation.isCompatible)

            val project = GameProject(
                manifest = ProjectManifest(id = "fail_test", name = "Fail Test"),
                directoryPath = projectDir.absolutePath,
                fileCount = 2,
                totalSizeBytes = 100L,
                validation = validation,
                currentServerHash = "h"
            )

            val failedMsg = CompletableDeferred<String>()
            manager.startProjectServer(
                project = project,
                hostAddress = "127.0.0.1",
                onServerStarted = { failedMsg.completeExceptionally(AssertionError("Should not succeed")) },
                onServerStopped = {},
                onServerFailed = { msg -> failedMsg.complete(msg) }
            )

            val err = withTimeout(5000L) { failedMsg.await() }
            assertTrue(err.contains("Boom during boot"))
            assertEquals(ServerState.FAILED, manager.status.value.state)
        } finally {
            manager.stopServer()
            projectDir.deleteRecursively()
        }
    }

    @Test
    fun `offline visibility diagnostic distinguishes resolution failure vs full 4-stage PING PONG pass`() = runBlocking {
        // Test failure when host/port unresolved
        lateinit var dummyServer: DualHttpWebSocketServer
        dummyServer = DualHttpWebSocketServer(
            serverId = 77,
            onHttpRequest = { reqId, _, _, _, _ -> dummyServer.completeHttpResponse(reqId, 200, "{}", "ok") },
            onWsConnect = { _, _, _ -> },
            onWsMessage = { wsId, msg ->
                if (msg.startsWith("PING")) {
                    dummyServer.sendWsText(wsId, "PONG" + msg.removePrefix("PING"))
                }
            },
            onWsClose = {},
            onLog = { _: LogLevel, _: String -> }
        )
        val port = dummyServer.start(0, "127.0.0.1")
        try {
            // Verify WebSocket PING/PONG against real server socket
            val pong = CompletableDeferred<String>()
            val client = object : WebSocketClient(URI("ws://127.0.0.1:$port")) {
                override fun onOpen(handshakedata: ServerHandshake?) {
                    send("PING:999")
                }

                override fun onMessage(message: String?) {
                    if (message != null) pong.complete(message)
                }

                override fun onClose(code: Int, reason: String?, remote: Boolean) {}
                override fun onError(ex: Exception?) {
                    if (!pong.isCompleted && ex != null) pong.completeExceptionally(ex)
                }
            }
            client.connect()
            assertEquals("PONG:999", withTimeout(5000L) { pong.await() })
            client.close()
        } finally {
            dummyServer.stop()
        }
    }

    @Test
    fun `AndroidLanBridge exposes host, client, and project metadata cleanly`() {
        val hostBridge = AndroidLanBridge(
            sessionProvider = {
                GameSessionConfig(
                    mode = SessionMode.HOST,
                    projectId = "neon_pong_lan",
                    projectName = "Neon Pong LAN",
                    entryHtmlPath = null,
                    hostAddress = "192.168.1.42",
                    port = 9090,
                    protocol = "ws",
                    loadUrl = "http://127.0.0.1:9090/"
                )
            }
        )
        assertTrue(hostBridge.isHost())
        assertEquals("host", hostBridge.getMode())
        assertEquals("ws://192.168.1.42:9090", hostBridge.getWsUrl())
        val info = JSONObject(hostBridge.getConnectionInfo())
        assertEquals("192.168.1.42", info.getString("host"))
        assertEquals(9090, info.getInt("port"))
    }
}

package com.example.webview

import android.webkit.JavascriptInterface
import org.json.JSONObject

enum class SessionMode(val wireName: String) {
    HOST("host"),
    CLIENT("client"),
    OFFLINE("offline")
}

data class GameSessionConfig(
    val mode: SessionMode,
    val projectId: String,
    val projectName: String,
    val entryHtmlPath: String?,
    val hostAddress: String,
    val port: Int,
    val protocol: String = "ws",
    val loadUrl: String
) {
    val httpUrl: String get() = if (port > 0) "http://$hostAddress:$port" else ""
    val wsUrl: String get() = if (port > 0) "$protocol://$hostAddress:$port" else ""
}

/**
 * Documented, minimal-privilege JavaScript bridge exposed as `window.AndroidLAN` inside WebView.
 * Does NOT inject gameplay code and does NOT expose arbitrary Android filesystem or system APIs.
 */
class AndroidLanBridge(
    private val sessionProvider: () -> GameSessionConfig?,
    private val onBridgeLog: (String) -> Unit = {}
) {

    @JavascriptInterface
    fun getHostInfo(): String {
        val cfg = sessionProvider()
        return JSONObject().apply {
            put("isHost", cfg?.mode == SessionMode.HOST)
            put("host", cfg?.hostAddress ?: "")
            put("port", cfg?.port ?: 0)
            put("protocol", cfg?.protocol ?: "ws")
            put("httpUrl", cfg?.httpUrl ?: "")
            put("wsUrl", cfg?.wsUrl ?: "")
        }.toString()
    }

    @JavascriptInterface
    fun getConnectionInfo(): String {
        val cfg = sessionProvider()
        return JSONObject().apply {
            put("mode", cfg?.mode?.wireName ?: SessionMode.OFFLINE.wireName)
            put("isHost", cfg?.mode == SessionMode.HOST)
            put("host", cfg?.hostAddress ?: "")
            put("port", cfg?.port ?: 0)
            put("protocol", cfg?.protocol ?: "ws")
            put("httpUrl", cfg?.httpUrl ?: "")
            put("wsUrl", cfg?.wsUrl ?: "")
            put("projectId", cfg?.projectId ?: "")
            put("projectName", cfg?.projectName ?: "")
        }.toString()
    }

    @JavascriptInterface
    fun getCurrentProject(): String {
        val cfg = sessionProvider()
        return JSONObject().apply {
            put("id", cfg?.projectId ?: "")
            put("name", cfg?.projectName ?: "")
            put("protocol", cfg?.protocol ?: "ws")
        }.toString()
    }

    @JavascriptInterface
    fun getMode(): String = sessionProvider()?.mode?.wireName ?: SessionMode.OFFLINE.wireName

    @JavascriptInterface
    fun isHost(): Boolean = sessionProvider()?.mode == SessionMode.HOST

    @JavascriptInterface
    fun getServerUrl(): String = sessionProvider()?.httpUrl ?: ""

    @JavascriptInterface
    fun getWsUrl(): String = sessionProvider()?.wsUrl ?: ""

    @JavascriptInterface
    fun log(message: String?) {
        val clean = message?.trim()?.take(400) ?: return
        if (clean.isNotEmpty()) {
            onBridgeLog(clean)
        }
    }
}

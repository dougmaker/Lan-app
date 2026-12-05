package com.example.webview

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GameArenaWebView(
    session: GameSessionConfig,
    reloadTrigger: Int,
    onPageError: (String) -> Unit,
    onConsoleLog: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestSession by rememberUpdatedState(session)
    var isLoading by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var rendererGeneration by remember { mutableIntStateOf(0) }
    var useSoftwareLayer by remember { mutableStateOf(false) }
    var rendererFailedPermanently by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        if (rendererFailedPermanently) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "WebView renderer stopped unexpectedly.",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Tap below to restart the game canvas.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = {
                    rendererFailedPermanently = false
                    useSoftwareLayer = true
                    rendererGeneration++
                }) {
                    Text("Restart Game View")
                }
            }
        } else {
            key(rendererGeneration) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(Color.parseColor("#070D19"))
                            if (useSoftwareLayer) {
                                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                            }
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                allowFileAccess = true
                                allowContentAccess = false
                                @Suppress("DEPRECATION")
                                allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                allowUniversalAccessFromFileURLs = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    safeBrowsingEnabled = false
                                }
                            }
                            addJavascriptInterface(
                                AndroidLanBridge(
                                    sessionProvider = { latestSession },
                                    onBridgeLog = onConsoleLog
                                ),
                                "AndroidLAN"
                            )
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                    consoleMessage?.let {
                                        onConsoleLog("[WebView] ${it.message()}")
                                    }
                                    return true
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    isLoading = true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isLoading = false
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        isLoading = false
                                        onPageError(error?.description?.toString() ?: "Failed to load game page")
                                    }
                                }

                                @RequiresApi(Build.VERSION_CODES.O)
                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    isLoading = false
                                    val crashed = detail?.didCrash() == true
                                    onConsoleLog(
                                        "[WebView] Renderer process ${if (crashed) "crashed" else "terminated"}; recovering safely..."
                                    )
                                    view?.let { deadView ->
                                        runCatching {
                                            deadView.stopLoading()
                                            deadView.removeJavascriptInterface("AndroidLAN")
                                            (deadView.parent as? ViewGroup)?.removeView(deadView)
                                            deadView.destroy()
                                        }
                                    }
                                    webViewRef = null
                                    if (rendererGeneration < 2) {
                                        useSoftwareLayer = true
                                        rendererGeneration++
                                    } else {
                                        rendererFailedPermanently = true
                                        onPageError("WebView renderer exited repeatedly. Tap Restart Game View.")
                                    }
                                    return true
                                }
                            }
                            val initialTag = "${session.loadUrl}#$reloadTrigger#$rendererGeneration"
                            tag = initialTag
                            loadUrl(session.loadUrl)
                            webViewRef = this
                        }
                    },
                    update = { view ->
                        val desiredTag = "${session.loadUrl}#$reloadTrigger#$rendererGeneration"
                        if (view.tag != desiredTag) {
                            view.tag = desiredTag
                            view.loadUrl(session.loadUrl)
                        }
                    }
                )

                DisposableEffect(rendererGeneration) {
                    onDispose {
                        webViewRef?.let { wv ->
                            runCatching {
                                wv.onPause()
                                wv.stopLoading()
                                wv.loadUrl("about:blank")
                                wv.removeJavascriptInterface("AndroidLAN")
                                (wv.parent as? ViewGroup)?.removeView(wv)
                                wv.clearHistory()
                                wv.removeAllViews()
                                wv.destroy()
                            }
                        }
                        webViewRef = null
                    }
                }
            }
        }

        if (isLoading && !rendererFailedPermanently) {
            LinearProgressIndicator(
                modifier = Modifier.align(Alignment.TopCenter),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

package com.patreondl.app.auth

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.patreondl.app.ui.Cobalt
import kotlinx.coroutines.delay

private const val SESSION_COOKIE = "session_id="

/**
 * La WebView est le seul navigateur dont l'app peut lire les cookies, HttpOnly compris.
 * [onCookie] répond true quand le cookie correspond à une vraie session.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(baseUrl: String, expired: Boolean, onCookie: suspend (String) -> Boolean) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    LaunchedEffect(Unit) {
        var lastTried: String? = null
        var nextRetry = 0L
        while (true) {
            val cookie = CookieManager.getInstance().getCookie(baseUrl)
            val hasSession = cookie?.split(';')?.any { it.trim().startsWith(SESSION_COOKIE) } == true
            val now = System.currentTimeMillis()
            // Le même cookie est retenté de temps en temps : l'échec vient peut-être du réseau.
            if (hasSession && (cookie != lastTried || now >= nextRetry)) {
                lastTried = cookie
                nextRetry = now + 15_000
                if (runCatching { onCookie(cookie) }.getOrDefault(false)) return@LaunchedEffect
            }
            delay(1_000)
        }
    }

    Column(Modifier.fillMaxSize().background(Cobalt).statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                if (expired) "Ta session a expiré" else "Connecte-toi à Patreon",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
            )
            Text(
                "Utilise ton email : Google refuse les connexions faites depuis une app.",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                CookieManager.getInstance().setAcceptCookie(true)
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false
                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            canGoBack = view.canGoBack()
                        }
                    }
                    loadUrl("$baseUrl/login")
                    webView = this
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

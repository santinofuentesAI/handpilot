package com.mobilebot.app.platform

import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import com.mobilebot.sandbox.BrowserDomScripts
import com.mobilebot.sandbox.BrowserViewSnapshot
import com.mobilebot.sandbox.MobileBrowserController
import com.mobilebot.sandbox.RecordedUiAction
import com.mobilebot.sandbox.TeachTaskRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.coroutines.resume

/**
 * Bridges an Android [WebView] with DOM ref indexing, live manual takeover,
 * and `Teach a Task` action capture.
 */
class AndroidMobileBrowser(
    private val teachRecorder: TeachTaskRecorder,
) : MobileBrowserController {

    private val json = Json { ignoreUnknownKeys = true }
    private var attachedWebView: WebView? = null

    private val _snapshot = MutableStateFlow(
        BrowserViewSnapshot(
            url = "https://duckduckgo.com",
            title = "Navegador del Bot",
            visibleTextSnippet = "Abre una página o navega manualmente con Tomar Control.",
            elements = emptyList(),
        )
    )
    override val snapshot: StateFlow<BrowserViewSnapshot> = _snapshot.asStateFlow()

    fun attachWebView(webView: WebView) {
        attachedWebView = webView
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                return scheme != "https" && scheme != "http"
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (url != null) {
                    _snapshot.update { it.copy(url = url, title = view?.title.orEmpty()) }
                }
            }
        }
    }

    override suspend fun navigate(url: String): BrowserViewSnapshot = withContext(Dispatchers.Main) {
        val cleanUrl = url.trim()
        val allowed = cleanUrl.startsWith("https://", ignoreCase = true) ||
            cleanUrl.startsWith("http://localhost", ignoreCase = true) ||
            cleanUrl.startsWith("http://127.0.0.1", ignoreCase = true)
        if (!allowed) {
            return@withContext _snapshot.value.copy(
                visibleTextSnippet = "URL bloqueada por seguridad: solo se permiten enlaces HTTPS (o localhost).",
            )
        }
        val wv = attachedWebView
        if (wv == null) {
            return@withContext _snapshot.value.copy(url = cleanUrl, visibleTextSnippet = "WebView no adjunto aún; abre la pestaña Navegador.")
        }
        teachRecorder.recordAction(RecordedUiAction("navigate", cleanUrl, "page"))
        wv.loadUrl(cleanUrl)
        kotlinx.coroutines.delay(900)
        captureDomSnapshot(wv)
    }

    override suspend fun clickRef(refId: Int): BrowserViewSnapshot = withContext(Dispatchers.Main) {
        val wv = attachedWebView ?: return@withContext _snapshot.value
        val hint = _snapshot.value.elements.firstOrNull { it.refId == refId }?.label ?: "#$refId"
        teachRecorder.recordAction(RecordedUiAction("click_ref", _snapshot.value.url, hint))
        evalJs(wv, "document.querySelector('[data-mb-ref=\"$refId\"]')?.click();")
        kotlinx.coroutines.delay(500)
        captureDomSnapshot(wv)
    }

    override suspend fun typeRef(refId: Int, text: String): BrowserViewSnapshot = withContext(Dispatchers.Main) {
        val wv = attachedWebView ?: return@withContext _snapshot.value
        val hint = _snapshot.value.elements.firstOrNull { it.refId == refId }?.label ?: "#$refId"
        teachRecorder.recordAction(RecordedUiAction("type_ref", _snapshot.value.url, hint, paramValue = text))
        val quotedJson = JSONObject.quote(text)
        evalJs(
            wv,
            """
            (function(){
              const el = document.querySelector('[data-mb-ref="$refId"]');
              if (!el) return;
              el.focus();
              el.value = $quotedJson;
              el.dispatchEvent(new Event('input', {bubbles:true}));
            })();
            """.trimIndent()
        )
        captureDomSnapshot(wv)
    }

    override suspend fun extractReadableText(): String = withContext(Dispatchers.Main) {
        val wv = attachedWebView ?: return@withContext _snapshot.value.visibleTextSnippet
        captureDomSnapshot(wv).visibleTextSnippet
    }

    override fun setManualTakeover(active: Boolean) {
        _snapshot.update { it.copy(isTakeoverActive = active) }
    }

    fun detachWebView(webView: WebView) {
        if (attachedWebView === webView) {
            attachedWebView = null
        }
    }

    private suspend fun captureDomSnapshot(wv: WebView): BrowserViewSnapshot {
        val raw = evalJs(wv, BrowserDomScripts.INDEX_DOM_JS)
        val parsed = runCatching {
            val clean = raw.trim().removeSurrounding("\"").replace("\\\"", "\"").replace("\\\\", "\\")
            json.decodeFromString<BrowserViewSnapshot>(clean)
        }.getOrNull()
        if (parsed != null) {
            val merged = parsed.copy(isTakeoverActive = _snapshot.value.isTakeoverActive)
            _snapshot.value = merged
            return merged
        }
        return _snapshot.value
    }

    private suspend fun evalJs(wv: WebView, script: String): String =
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(script) { value ->
                if (cont.isActive) cont.resume(value ?: "")
            }
        }
}

package com.mobilebot.sandbox

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
data class DomInteractiveElement(
    val refId: Int,
    val tag: String,
    val role: String,
    val label: String,
    val valuePreview: String = "",
)

@Serializable
data class BrowserViewSnapshot(
    val url: String,
    val title: String,
    val visibleTextSnippet: String,
    val elements: List<DomInteractiveElement>,
    val isTakeoverActive: Boolean = false,
)

@Serializable
data class RecordedUiAction(
    val action: String, // "navigate" | "click_ref" | "type_ref"
    val url: String,
    val labelHint: String,
    val paramValue: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Abstraction over Android WebView + live manual takeover mode ("Tomar control / Iniciar sesión")
 * plus action recording for `Teach a Task`.
 */
interface MobileBrowserController {
    val snapshot: StateFlow<BrowserViewSnapshot>
    suspend fun navigate(url: String): BrowserViewSnapshot
    suspend fun clickRef(refId: Int): BrowserViewSnapshot
    suspend fun typeRef(refId: Int, text: String): BrowserViewSnapshot
    suspend fun extractReadableText(): String
    fun setManualTakeover(active: Boolean)
}

object BrowserDomScripts {
    /**
     * Injected into Android WebView to index interactive elements (`data-mb-ref`) with compact IDs
     * so small 0.6B-1.7B SLMs click by `refId` instead of guessing screen pixels.
     */
    val INDEX_DOM_JS: String = """
        (function() {
          const nodes = document.querySelectorAll('a,button,input,textarea,select,[role="button"]');
          const items = [];
          let ref = 1;
          for (const el of nodes) {
            const rect = el.getBoundingClientRect();
            if (rect.width <= 0 || rect.height <= 0) continue;
            el.setAttribute('data-mb-ref', String(ref));
            const label = (el.innerText || el.getAttribute('aria-label') || el.getAttribute('placeholder') || el.name || '').trim().slice(0, 60);
            items.push({ refId: ref, tag: el.tagName.toLowerCase(), role: el.getAttribute('role') || '', label: label, valuePreview: (el.value || '').slice(0, 30) });
            ref++;
            if (items.length >= 60) break;
          }
          const text = (document.body ? document.body.innerText : '').replace(/\s+/g, ' ').trim().slice(0, 2000);
          return JSON.stringify({ url: location.href, title: document.title, visibleTextSnippet: text, elements: items });
        })();
    """.trimIndent()
}

/**
 * Records user actions during "Teach a Task" demonstrations (up to 10 min) so
 * the compiler can turn them into reusable `SKILL.md` templates.
 */
class TeachTaskRecorder {
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val actions = mutableListOf<RecordedUiAction>()

    fun startRecording() {
        synchronized(actions) { actions.clear() }
        _isRecording.value = true
    }

    fun recordAction(action: RecordedUiAction) {
        if (!_isRecording.value) return
        synchronized(actions) {
            if (actions.size < 200) actions += action
        }
    }

    fun stopAndDrain(): List<RecordedUiAction> {
        _isRecording.value = false
        return synchronized(actions) {
            val copy = actions.toList()
            actions.clear()
            copy
        }
    }
}

@Serializable
data class TakeoverDiffReport(
    val urlBefore: String,
    val titleBefore: String,
    val urlAfter: String,
    val titleAfter: String,
    val summary: String,
)

/**
 * Captures the delta between bot navigation failure and user manual correction
 * ("Tomar Control") so IdleReflectionEngine can distill resilient browser instincts.
 */
class TakeoverSessionTracker {
    private var beforeSnapshot: BrowserViewSnapshot? = null
    private var reasonHint: String = "Intervención manual del usuario"

    fun beginTakeover(snapshot: BrowserViewSnapshot, reason: String = "Bot detenido / captcha / login") {
        beforeSnapshot = snapshot
        reasonHint = reason
    }

    fun completeTakeover(after: BrowserViewSnapshot): TakeoverDiffReport? {
        val before = beforeSnapshot ?: return null
        beforeSnapshot = null
        val urlChanged = before.url != after.url
        val newInputs = (after.elements.size - before.elements.size)
        val summary = buildString {
            append("Takeover ($reasonHint): ")
            if (urlChanged) append("${before.url} -> ${after.url}")
            else append("misma página ${after.url}")
            if (newInputs != 0) append(" (elementos interactivos delta=${newInputs})")
        }
        return TakeoverDiffReport(
            urlBefore = before.url,
            titleBefore = before.title,
            urlAfter = after.url,
            titleAfter = after.title,
            summary = summary,
        )
    }
}

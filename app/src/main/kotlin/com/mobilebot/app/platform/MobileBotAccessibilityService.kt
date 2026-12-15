package com.mobilebot.app.platform

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.mobilebot.security.PromptGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

data class UiA11yNode(
    val refId: Int,
    val className: String,
    val label: String,
    val clickable: Boolean,
)

data class ScreenCopilotCapture(
    val packageName: String = "",
    val fullText: String = "",
    val nodeCount: Int = 0,
    val blockedByPrivacy: Boolean = false,
    val message: String = "",
)

/**
 * Shared singleton bridge holding references only while the user opts into [MobileBotAccessibilityService].
 */
object AccessibilityScreenBridge {
    private val _lastNodes = MutableStateFlow<List<UiA11yNode>>(emptyList())
    val lastNodes: StateFlow<List<UiA11yNode>> = _lastNodes.asStateFlow()

    @Volatile
    private var serviceRef: WeakReference<MobileBotAccessibilityService>? = null

    fun attach(service: MobileBotAccessibilityService) {
        serviceRef = WeakReference(service)
    }

    fun detach() {
        serviceRef = null
        _lastNodes.value = emptyList()
    }

    private val BLOCKED_SENSITIVE_PACKAGES = setOf(
        "com.android.systemui",
        "com.google.android.gms.auth",
        "com.onepassword.android",
        "com.agilebits.onepassword",
        "com.x8bit.bitwarden",
        "keepass2android.keepass2android",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "com.google.android.apps.authenticator2",
        "com.authy.authy",
    )

    fun refreshSnapshot(): String {
        val svc = serviceRef?.get()
            ?: return "Servicio de Accesibilidad desactivado. Actívalo manualmente en Sistema > Accesibilidad."
        val root = svc.rootInActiveWindow
            ?: return "No hay ventana activa inspeccionable."
        val pkg = root.packageName?.toString()?.lowercase().orEmpty()
        if (pkg in BLOCKED_SENSITIVE_PACKAGES || "keyguard" in pkg || "bank" in pkg || "wallet" in pkg || "authenticator" in pkg) {
            _lastNodes.value = emptyList()
            return "Captura bloqueada por privacidad en app sensible ($pkg)."
        }
        val collected = ArrayList<UiA11yNode>(40)
        val nodeRefs = HashMap<Int, AccessibilityNodeInfo>()
        walkTree(root, collected, nodeRefs, 40)
        svc.cacheNodeMap(nodeRefs)
        _lastNodes.value = collected
        return buildString {
            appendLine("Nodos de pantalla actuales (${collected.size}):")
            for (n in collected) {
                appendLine("  [${n.refId}] ${n.className}${if (n.clickable) " (clickable)" else ""}: ${n.label}")
            }
        }
    }

    fun captureCopilotPayload(): ScreenCopilotCapture {
        val svc = serviceRef?.get()
            ?: return ScreenCopilotCapture(message = "Servicio de Accesibilidad desactivado. Actívalo en Ajustes > Accesibilidad o pega texto manualmente.")
        val root = svc.rootInActiveWindow
            ?: return ScreenCopilotCapture(message = "No hay ventana activa inspeccionable.")
        val pkg = root.packageName?.toString()?.lowercase().orEmpty()
        if (pkg in BLOCKED_SENSITIVE_PACKAGES || "keyguard" in pkg || "bank" in pkg || "wallet" in pkg || "authenticator" in pkg) {
            return ScreenCopilotCapture(
                packageName = pkg,
                blockedByPrivacy = true,
                message = "Captura bloqueada por privacidad en app sensible ($pkg).",
            )
        }
        val collected = ArrayList<UiA11yNode>(80)
        val nodeRefs = HashMap<Int, AccessibilityNodeInfo>()
        walkTree(root, collected, nodeRefs, 80)
        svc.cacheNodeMap(nodeRefs)
        _lastNodes.value = collected.take(40)
        val text = collected.mapNotNull { n -> n.label.takeIf { it.isNotBlank() } }.distinct().joinToString("\n")
        return ScreenCopilotCapture(
            packageName = pkg,
            fullText = text,
            nodeCount = collected.size,
            blockedByPrivacy = false,
            message = "Capturados ${collected.size} nodos de $pkg.",
        )
    }

    fun clickNode(refId: Int): Boolean {
        val svc = serviceRef?.get() ?: return false
        return svc.performClickOnRef(refId)
    }

    private fun walkTree(
        node: AccessibilityNodeInfo?,
        out: MutableList<UiA11yNode>,
        map: MutableMap<Int, AccessibilityNodeInfo>,
        limit: Int,
    ) {
        if (node == null || out.size >= limit) return
        // Hard privacy invariant: NEVER capture or expose password fields
        if (node.isPassword) return
        val rawLabel = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
        val safeLabel = PromptGuard.sanitizeForAudit(rawLabel)
        if (safeLabel.isNotEmpty() || node.isClickable) {
            val id = out.size + 1
            val cls = node.className?.toString()?.substringAfterLast('.') ?: "View"
            out += UiA11yNode(id, cls, safeLabel.take(70), node.isClickable)
            map[id] = node
        }
        for (i in 0 until node.childCount) {
            if (out.size >= limit) break
            walkTree(node.getChild(i), out, map, limit)
        }
    }
}

/**
 * Opt-in AccessibilityService exposing semantic Android UI elements under strict `UNTRUSTED_A11Y`
 * taint and `ApprovalBroker` gating for clicks.
 */
class MobileBotAccessibilityService : AccessibilityService() {
    private var cachedNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityScreenBridge.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        AccessibilityScreenBridge.detach()
        return super.onUnbind(intent)
    }

    fun cacheNodeMap(map: Map<Int, AccessibilityNodeInfo>) {
        cachedNodes = map
    }

    fun performClickOnRef(refId: Int): Boolean {
        val target = cachedNodes[refId] ?: return false
        return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }
}

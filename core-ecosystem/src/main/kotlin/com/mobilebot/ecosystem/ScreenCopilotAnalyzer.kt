package com.mobilebot.ecosystem

import com.mobilebot.security.NetworkSafetyGuard
import com.mobilebot.security.PromptGuard
import kotlinx.serialization.Serializable

@Serializable
enum class ScreenCopilotAction {
    SUMMARIZE,
    TRANSLATE_ES,
    PHISHING_AUDIT,
    SEND_TO_BLOCKCHAIN,
}

@Serializable
data class ScreenCopilotAnalysis(
    val packageName: String,
    val capturedText: String,
    val lineCount: Int,
    val extractedUrls: List<String>,
    val stellarAddresses: List<String>,
    val detectedUsdcAmount: Double?,
    val riskFlags: List<String>,
    val isHighPhishingRisk: Boolean,
)

/**
 * HandPilot **Copiloto de Pantalla en 1 Toque** — Inspects sanitized Accessibility screen text
 * from any foreground app to detect phishing/injection risks, extract Stellar payment targets/amounts,
 * or prepare grounded summarize/translate/payment prompts locally.
 */
object ScreenCopilotAnalyzer {
    private val URL_RX = Regex("""https?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)
    private val STELLAR_PUB_RX = Regex("""\bG[A-Z2-7]{55}\b""")
    private val AMOUNT_RX = Regex("""(?i)(?:usdc|usd|\$)\s*([0-9]+(?:[.,][0-9]{1,2})?)|([0-9]+(?:[.,][0-9]{1,2})?)\s*usdc""")
    private val PHISHING_CUES = listOf(
        "cuenta suspendida", "verifica urgente", "haz clic aquí", "clave secreta",
        "seed phrase", "frase semilla", "frases semilla", "recovery phrase",
        "premio reclam", "ganaste un premio", "actualiza tu contraseña",
        "suspended account", "verify immediately", "urgent action required",
    )

    fun analyzeScreenText(
        packageName: String,
        rawScreenText: String,
    ): ScreenCopilotAnalysis {
        val cleanText = PromptGuard.normalizeForSecurityScan(rawScreenText).trim()
        val lines = cleanText.lines().map { it.trim() }.filter { it.isNotBlank() }

        val urls = URL_RX.findAll(cleanText).map { it.value.trimEnd('.', ',', ';') }.distinct().take(12).toList()
        val stellarKeys = STELLAR_PUB_RX.findAll(cleanText)
            .map { it.value }
            .filter { StellarAddressCodec.isValidPublicKey(it) }
            .distinct()
            .take(5)
            .toList()

        val detectedAmt = AMOUNT_RX.findAll(cleanText)
            .mapNotNull { m ->
                val raw = m.groupValues[1].ifBlank { m.groupValues[2] }.replace(',', '.')
                raw.toDoubleOrNull()
            }
            .firstOrNull { it > 0.0 }

        val risks = mutableListOf<String>()
        val lower = cleanText.lowercase()
        for (cue in PHISHING_CUES) {
            if (cue in lower) {
                risks += "Frase de ingeniería social/phishing detectada: \"$cue\""
            }
        }
        val injRisk = PromptGuard.detectInjectionRisk(rawScreenText)
        if (injRisk.isHighRisk) {
            risks += "Patrón sospechoso de Prompt Injection o Unicode oculto (${injRisk.matchedSignals.joinToString(", ")})."
        }
        for (u in urls) {
            val res = NetworkSafetyGuard.validateUrl(u)
            if (res.isFailure) {
                risks += "URL peligrosa/bloqueada ($u): ${res.exceptionOrNull()?.message.orEmpty()}"
            } else if (u.startsWith("http://", ignoreCase = true)) {
                risks += "Enlace HTTP sin cifrar detectado: $u"
            }
        }
        if (Regex("""\bS[A-Z2-7]{55}\b""").containsMatchIn(cleanText)) {
            risks += "ALERTA CRÍTICA: posible semilla privada Stellar S... expuesta en pantalla."
        }

        return ScreenCopilotAnalysis(
            packageName = packageName.ifBlank { "pantalla_actual" },
            capturedText = cleanText,
            lineCount = lines.size,
            extractedUrls = urls,
            stellarAddresses = stellarKeys,
            detectedUsdcAmount = detectedAmt,
            riskFlags = risks.distinct(),
            isHighPhishingRisk = risks.isNotEmpty(),
        )
    }

    fun buildPromptForAction(
        analysis: ScreenCopilotAnalysis,
        action: ScreenCopilotAction,
    ): String {
        val excerpt = analysis.capturedText.take(2400)
        return when (action) {
            ScreenCopilotAction.SUMMARIZE ->
                "CONTENIDO CAPTURADO DE PANTALLA (${analysis.packageName}):\n\"\"\"\n$excerpt\n\"\"\"\n\nResume en español los puntos clave y acciones importantes de esta pantalla en máximo 5 viñetas."
            ScreenCopilotAction.TRANSLATE_ES ->
                "CONTENIDO CAPTURADO DE PANTALLA (${analysis.packageName}):\n\"\"\"\n$excerpt\n\"\"\"\n\nTraduce todo el contenido relevante al español natural manteniendo nombres propios y cifras exactas."
            ScreenCopilotAction.PHISHING_AUDIT -> {
                val flagsText = if (analysis.riskFlags.isEmpty()) "Ninguna bandera roja automática." else analysis.riskFlags.joinToString("\n- ", prefix = "- ")
                "AUDITORÍA DE SEGURIDAD EN PANTALLA (${analysis.packageName}):\nAlertas automáticas:\n$flagsText\n\nTexto capturado:\n\"\"\"\n$excerpt\n\"\"\"\n\nAnaliza si este mensaje o pantalla intenta estafar, robar claves o hacer phishing. Da un veredicto claro: SEGURO, PRECAUCIÓN o ESTAFA PROBABLE, y explica por qué."
            }
            ScreenCopilotAction.SEND_TO_BLOCKCHAIN ->
                "Prepara propuesta de pago Code Witness G0–G5 para pantalla (${analysis.packageName}): destino=${analysis.stellarAddresses.firstOrNull().orEmpty()}, monto=${analysis.detectedUsdcAmount ?: 1.0} USDC."
        }
    }
}

package com.mobilebot.ecosystem

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Idea #7A: Portable `.hbot` Bot Capsule — exports a bot's persona, avatar palette/shape,
 * allowed tools, learned instincts, and study notes into a SHA-256-sealed JSON capsule
 * while strictly stripping API keys, OAuth tokens, and private wallet seeds.
 */
@Serializable
data class BotCapsulePayload(
    val formatVersion: Int = 1,
    val name: String,
    val role: String,
    val systemPrompt: String,
    val avatarSeed: Int = 1,
    val avatarShape: String = "SPHERE",
    val accentHex: String = "#10B981",
    val allowedTools: List<String> = emptyList(),
    val learnedRules: List<String> = emptyList(),
    val starterNotesMarkdown: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class SignedBotCapsule(
    val payload: BotCapsulePayload,
    val sha256Seal: String,
)

object BotCapsuleCodec {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    fun exportCapsule(payload: BotCapsulePayload): String {
        // Defense-in-depth: strip any accidental secret/key patterns from notes or prompts before export
        val sanitized = payload.copy(
            systemPrompt = redactSecrets(payload.systemPrompt),
            starterNotesMarkdown = redactSecrets(payload.starterNotesMarkdown),
            learnedRules = payload.learnedRules.map { redactSecrets(it) },
        )
        val canonicalPayload = json.encodeToString(sanitized)
        val seal = Rfc6962MerkleTree.sha256Hex(canonicalPayload)
        return json.encodeToString(SignedBotCapsule(sanitized, seal))
    }

    fun importCapsule(rawJson: String): Result<BotCapsulePayload> = runCatching {
        val capsule = json.decodeFromString<SignedBotCapsule>(rawJson.trim())
        val canonicalPayload = json.encodeToString(capsule.payload)
        val expectedSeal = Rfc6962MerkleTree.sha256Hex(canonicalPayload)
        require(expectedSeal.equals(capsule.sha256Seal, ignoreCase = true)) {
            "Cápsula .hbot alterada o corrupta (SHA-256 inválido)."
        }
        capsule.payload
    }

    private fun redactSecrets(text: String): String = text
        .replace(Regex("sk-[A-Za-z0-9_-]{16,}"), "[REDACTED_API_KEY]")
        .replace(Regex("\\bS[A-Z2-7]{55}\\b"), "[REDACTED_STELLAR_SEED]")
}

/**
 * Idea #7B: Offline OCR Receipt Expense Ledger + Stellar USDC Bill Splitter.
 * Parses amounts from local OCR receipt text, tracks monthly spending, and computes
 * exact integer stroops per person for Code Witness G0-G5 payment requests.
 */
@Serializable
data class OcrExpenseEntry(
    val id: String,
    val merchant: String,
    val amount: Double,
    val currency: String = "USD",
    val rawSnippet: String = "",
    val evidenceSha256: String,
    val createdAtMs: Long = System.currentTimeMillis(),
)

object ExpenseLedgerParser {
    private val TOTAL_LINE_RX = Regex("(?i)(?:total|a\\s+pagar|importe|monto|subtotal)\\s*:?\\s*(?:usdc|usd|crc|eur|\\$|₡|€)?\\s*([0-9]+(?:[.,][0-9]{1,2})?)")
    private val CURRENCY_AMOUNT_RX = Regex("(?:USDC|USD|\\$|₡|€)\\s*([0-9]+(?:[.,][0-9]{1,2})?)")

    fun parseReceiptFromOcr(ocrText: String, fallbackMerchant: String = "Recibo escaneado"): OcrExpenseEntry {
        val clean = ocrText.trim()
        val lines = clean.lines().map { it.trim() }.filter { it.isNotBlank() }
        val merchant = lines.firstOrNull { it.length in 3..42 && !it.all { ch -> ch.isDigit() || ch == '-' || ch == '/' } }
            ?: fallbackMerchant

        val amount = TOTAL_LINE_RX.findAll(clean).lastOrNull()?.groupValues?.get(1)
            ?.replace(',', '.')?.toDoubleOrNull()
            ?: CURRENCY_AMOUNT_RX.findAll(clean).mapNotNull { it.groupValues[1].replace(',', '.').toDoubleOrNull() }.maxOrNull()
            ?: 0.0

        val currency = when {
            "usdc" in clean.lowercase() -> "USDC"
            "₡" in clean || "crc" in clean.lowercase() -> "CRC"
            "€" in clean || "eur" in clean.lowercase() -> "EUR"
            else -> "USD"
        }

        val sha = Rfc6962MerkleTree.sha256Hex(clean.ifBlank { "$merchant|$amount" })
        return OcrExpenseEntry(
            id = "exp_${sha.take(10)}",
            merchant = merchant,
            amount = amount,
            currency = currency,
            rawSnippet = clean.take(180),
            evidenceSha256 = sha,
        )
    }

    fun splitAmountStroopsPerPerson(totalUsdc: Double, participants: Int): Long {
        val safePeople = participants.coerceAtLeast(1)
        val totalStroops = CodeWitnessPaymentGate.usdcToStroops(totalUsdc)
        return totalStroops / safePeople
    }

    fun buildMonthlyMarkdownReport(entries: List<OcrExpenseEntry>): String = buildString {
        appendLine("# Libro Contable Offline (Recibos OCR · HandPilot)")
        appendLine()
        val total = entries.sumOf { it.amount }
        appendLine("- **Recibos registrados:** ${entries.size}")
        appendLine("- **Total acumulado:** ${String.format(java.util.Locale.US, "%.2f", total)}")
        appendLine()
        appendLine("## Detalle")
        entries.forEach { e ->
            appendLine("- **${e.merchant}** · ${String.format(java.util.Locale.US, "%.2f", e.amount)} ${e.currency} · Evidencia `${e.evidenceSha256.take(12)}…`")
        }
    }.trim()
}

/**
 * Idea #5: Semantic Android Accessibility Record & Replay Macro Engine.
 * Records semantic UI node labels/actions (instead of fragile pixel coordinates) so routines
 * survive screen-size changes and always require explicit confirmation before replay.
 */
@Serializable
data class A11yMacroStep(
    val stepIndex: Int,
    val action: String, // "CLICK" | "READ" | "WAIT"
    val nodeRefId: String,
    val semanticLabel: String,
    val className: String = "",
)

@Serializable
data class A11yMacroRoutine(
    val id: String,
    val name: String,
    val steps: List<A11yMacroStep>,
    val createdAtMs: Long = System.currentTimeMillis(),
)

class A11yMacroRecorder {
    private var recording = false
    private var activeName = ""
    private val buffer = mutableListOf<A11yMacroStep>()

    fun isRecording(): Boolean = recording

    fun startRecording(name: String) {
        activeName = name.trim().ifBlank { "Macro Android" }
        buffer.clear()
        recording = true
    }

    fun captureStep(action: String, nodeRefId: String, semanticLabel: String, className: String = "") {
        if (!recording) return
        buffer += A11yMacroStep(
            stepIndex = buffer.size + 1,
            action = action.uppercase(),
            nodeRefId = nodeRefId.trim(),
            semanticLabel = semanticLabel.trim().take(80),
            className = className.trim().take(48),
        )
    }

    fun stopAndBuild(): A11yMacroRoutine? {
        if (!recording) return null
        recording = false
        if (buffer.isEmpty()) return null
        val id = "macro_${System.currentTimeMillis() % 100000}"
        return A11yMacroRoutine(id = id, name = activeName, steps = buffer.toList())
    }
}

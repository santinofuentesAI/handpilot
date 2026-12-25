package com.mobilebot.agent

/**
 * Deterministic, zero-LLM history compressor for low-end mobile devices.
 *
 * When a chat grows past the context budget, older turns are distilled into a compact
 * `[Memoria de sesión]` block preserving user facts, numbers, paths, URLs, and explicit
 * requests, while keeping the most recent turns verbatim. This prevents small SLMs from
 * losing instructions or thrashing KV-cache prefill on budget hardware.
 */
data class CompactHistoryResult(
    val memorySummary: String,
    val keptRecent: List<Pair<String, String>>,
    val compressedTurnCount: Int,
    val estimatedTokensSaved: Int,
)

object HistoryCompressor {

    private val preferencePattern = Regex(
        """\b(me llamo|soy |prefiero|mi |vivo en|trabajo en|uso |tengo |recuerda que)\b.*""",
        RegexOption.IGNORE_CASE,
    )
    private val factTokenPattern = Regex(
        """(\d{1,4}[.,/:-]\d{1,4}|\$\d+(?:[.,]\d+)?|https?://\S+|/[A-Za-z0-9_./-]{4,}|G[A-Z2-7]{10,})""",
    )

    fun estimateTokens(text: String): Int =
        ((text.length + 3) / 4).coerceAtLeast(if (text.isBlank()) 0 else 1)

    /**
     * Compresses older `(role, content)` turns so total estimated tokens stay under [tokenBudget].
     * Always preserves at least [minRecentTurns] latest turns verbatim.
     */
    fun compress(
        turns: List<Pair<String, String>>,
        tokenBudget: Int = 900,
        minRecentTurns: Int = 4,
    ): CompactHistoryResult {
        if (turns.isEmpty()) {
            return CompactHistoryResult("", emptyList(), 0, 0)
        }
        val originalTokens = turns.sumOf { estimateTokens(it.second) + 4 }
        if (originalTokens <= tokenBudget || turns.size <= minRecentTurns) {
            return CompactHistoryResult("", turns, 0, 0)
        }

        val recentBudget = (tokenBudget * 0.72).toInt().coerceAtLeast(180)
        val keptReversed = mutableListOf<Pair<String, String>>()
        var usedRecent = 0
        var idx = turns.lastIndex
        while (idx >= 0) {
            val turn = turns[idx]
            val cost = estimateTokens(turn.second) + 4
            if (keptReversed.size >= minRecentTurns && usedRecent + cost > recentBudget) {
                break
            }
            keptReversed += turn
            usedRecent += cost
            idx--
        }

        val older = if (idx >= 0) turns.subList(0, idx + 1) else emptyList()
        if (older.isEmpty()) {
            return CompactHistoryResult("", turns, 0, 0)
        }

        val summaryLines = linkedSetOf<String>()
        for ((role, rawContent) in older) {
            val content = rawContent.replace(Regex("""\s+"""), " ").trim()
            if (content.isBlank()) continue
            val isUser = role.equals("user", ignoreCase = true)

            if (isUser) {
                preferencePattern.find(content)?.value?.take(140)?.let {
                    summaryLines += "- Usuario: $it"
                }
                val anchors = factTokenPattern.findAll(content).map { it.value }.take(3).toList()
                if (anchors.isNotEmpty()) {
                    summaryLines += "- Datos citados: ${anchors.joinToString(", ")}"
                }
                if (summaryLines.size < 8 && content.length <= 120) {
                    summaryLines += "- Pedido previo: $content"
                }
            } else {
                val anchors = factTokenPattern.findAll(content).map { it.value }.take(2).toList()
                if (anchors.isNotEmpty()) {
                    summaryLines += "- Resultado previo: ${anchors.joinToString(", ")}"
                }
            }
            if (summaryLines.size >= 10) break
        }

        val summaryBudgetChars = ((tokenBudget * 0.25).toInt().coerceIn(80, 260)) * 4
        val body = if (summaryLines.isEmpty()) {
            "- ${older.size} turnos previos omitidos para ahorrar contexto."
        } else {
            summaryLines.joinToString("\n").take(summaryBudgetChars)
        }
        val summary = "[Memoria de sesión (${older.size} turnos previos)]\n$body"
        val finalTokens = estimateTokens(summary) + usedRecent
        return CompactHistoryResult(
            memorySummary = summary,
            keptRecent = keptReversed.asReversed(),
            compressedTurnCount = older.size,
            estimatedTokensSaved = (originalTokens - finalTokens).coerceAtLeast(0),
        )
    }
}

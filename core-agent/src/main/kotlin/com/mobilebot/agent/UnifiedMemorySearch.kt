package com.mobilebot.agent

import java.text.Normalizer

/**
 * Unified local episodic memory search ("Cápsula del Tiempo").
 *
 * Queries across indexed documents/PDFs ([LocalMemoryIndex]), recent conversation messages,
 * and reversible agent file snapshots ([ActionSnapshotStore]), returning ranked hits with
 * clear human citations (`[archivo · pág. N]`, `[chat]`, `[acción]`).
 */
data class UnifiedMemoryHit(
    val kind: String, // "documento" | "chat" | "acción"
    val citation: String,
    val snippet: String,
    val score: Double,
)

object UnifiedMemorySearch {

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")

    private fun termsOf(query: String): Set<String> =
        normalize(query)
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 2 }
            .toSet()

    fun searchAll(
        query: String,
        localIndex: LocalMemoryIndex,
        recentMessages: List<Pair<String, String>>,
        snapshots: List<ActionSnapshot>,
        limit: Int = 6,
    ): List<UnifiedMemoryHit> {
        val terms = termsOf(query)
        if (terms.isEmpty()) return emptyList()

        val hits = mutableListOf<UnifiedMemoryHit>()

        // 1. Documents / notes via BM25
        for (doc in localIndex.search(query, limit = limit)) {
            hits += UnifiedMemoryHit(
                kind = "documento",
                citation = doc.formatCitation(),
                snippet = doc.snippet,
                score = doc.score + 0.5,
            )
        }

        // 2. Recent chat turns
        for ((role, content) in recentMessages) {
            val norm = normalize(content)
            val matched = terms.count { it in norm }
            if (matched == 0) continue
            val ratio = matched.toDouble() / terms.size.toDouble()
            hits += UnifiedMemoryHit(
                kind = "chat",
                citation = if (role.equals("user", ignoreCase = true)) "[chat · tú]" else "[chat · asistente]",
                snippet = content.replace(Regex("""\s+"""), " ").trim().take(160),
                score = ratio * 2.0,
            )
        }

        // 3. Reversible file actions
        for (snap in snapshots) {
            val hay = normalize("${snap.label} ${snap.targetPath}")
            val matched = terms.count { it in hay }
            if (matched == 0) continue
            hits += UnifiedMemoryHit(
                kind = "acción",
                citation = "[acción · ${snap.id}]",
                snippet = "${snap.label} (${snap.targetPath.substringAfterLast('/')})",
                score = (matched.toDouble() / terms.size.toDouble()) * 1.6,
            )
        }

        return hits.sortedByDescending { it.score }.take(limit.coerceIn(1, 15))
    }

    fun formatReport(
        query: String,
        localIndex: LocalMemoryIndex,
        recentMessages: List<Pair<String, String>>,
        snapshots: List<ActionSnapshot>,
        limit: Int = 5,
    ): String {
        val hits = searchAll(query, localIndex, recentMessages, snapshots, limit)
        if (hits.isEmpty()) {
            return "No encontré recuerdos locales para \"$query\"."
        }
        return buildString {
            appendLine("Memoria unificada para \"$query\":")
            hits.forEach { h ->
                appendLine("• ${h.citation} ${h.snippet}")
            }
        }.trim()
    }
}

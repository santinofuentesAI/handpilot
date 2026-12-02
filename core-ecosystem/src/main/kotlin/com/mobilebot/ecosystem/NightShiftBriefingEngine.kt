package com.mobilebot.ecosystem

data class MorningBriefing(
    val generatedAtMs: Long,
    val completedOvernightCount: Int,
    val attentionNeededCount: Int,
    val upcomingCount: Int,
    val indexedDocsCount: Int,
    val markdownSummary: String,
)

/**
 * Deterministic, zero-cloud Night-Shift Morning Briefing generator.
 * Aggregates overnight routine executions, failures needing user review,
 * upcoming schedules, and recently indexed offline documents without burning battery on an LLM.
 */
class NightShiftBriefingEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    fun generate(
        routines: List<RoutineSpec>,
        indexedDocumentTitles: List<String> = emptyList(),
        lookbackHours: Long = 12L,
    ): MorningBriefing {
        val now = clockMs()
        val cutoffMs = now - lookbackHours * 3_600_000L

        val overnightRuns = routines.filter { (it.lastRunAtMs ?: 0L) >= cutoffMs }
        val completed = overnightRuns.filter { !isFailureOutcome(it.lastOutcome) }
        val attention = overnightRuns.filter { isFailureOutcome(it.lastOutcome) }
        val upcoming = routines.filter { r ->
            r.enabled && r.exactTriggerAtMs != null && r.exactTriggerAtMs in now..(now + 24L * 3_600_000L)
        }.sortedBy { it.exactTriggerAtMs }

        val md = buildString {
            appendLine("## Resumen Matutino (Offline)")
            appendLine()
            appendLine("- **Rutinas completadas (${lookbackHours}h):** ${completed.size}")
            completed.take(5).forEach { r ->
                appendLine("  - `${r.name}`: ${r.lastOutcome}")
            }
            if (attention.isNotEmpty()) {
                appendLine("- **Requieren atención (${attention.size}):**")
                attention.forEach { r ->
                    appendLine("  - `${r.name}`: ${r.lastOutcome}")
                }
            }
            if (upcoming.isNotEmpty()) {
                appendLine("- **Próximas 24h (${upcoming.size}):**")
                upcoming.take(5).forEach { r ->
                    appendLine("  - `${r.name}`")
                }
            }
            if (indexedDocumentTitles.isNotEmpty()) {
                appendLine("- **Documentos indexados listos para consulta:** ${indexedDocumentTitles.distinct().joinToString(", ")}")
            }
        }.trim()

        return MorningBriefing(
            generatedAtMs = now,
            completedOvernightCount = completed.size,
            attentionNeededCount = attention.size,
            upcomingCount = upcoming.size,
            indexedDocsCount = indexedDocumentTitles.distinct().size,
            markdownSummary = md,
        )
    }

    private fun isFailureOutcome(outcome: String): Boolean {
        val lower = outcome.lowercase()
        return lower.contains("error") || lower.contains("fail") || lower.contains("fall") || lower.contains("bloque") || lower.contains("denied")
    }
}

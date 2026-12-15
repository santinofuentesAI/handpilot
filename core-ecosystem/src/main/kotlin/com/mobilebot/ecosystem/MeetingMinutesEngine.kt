package com.mobilebot.ecosystem

import kotlinx.serialization.Serializable

/**
 * HandPilot **Modo Reunión / Clase Offline** — Converts long offline voice transcripts
 * or pasted class/meeting notes into structured minutes, decisions, calendar-ready action items,
 * and clean Markdown ready for instant PDF export to Descargas.
 */
@Serializable
data class MeetingTranscriptSegment(
    val timestampLabel: String,
    val text: String,
)

@Serializable
data class MeetingActionItem(
    val title: String,
    val ownerHint: String = "Yo",
    val whenHint: String = "Próxima semana",
)

@Serializable
data class MeetingMinutesReport(
    val title: String,
    val durationSec: Long,
    val segmentCount: Int,
    val summaryBullets: List<String>,
    val decisions: List<String>,
    val actionItems: List<MeetingActionItem>,
    val fullTranscript: String,
    val markdownReport: String,
)

object MeetingMinutesEngine {
    private val DECISION_CUES = listOf(
        "acordamos", "decidimos", "se definió", "queda definido", "aprobado",
        "elegimos", "vamos a usar", "se concluyó", "conclusión", "agreed", "decided",
    )
    private val ACTION_CUES = listOf(
        "hay que", "tengo que", "debemos", "pendiente", "tarea", "enviar",
        "revisar", "preparar", "agendar", "entregar", "llamar", "pagar",
        "subir", "hacer", "completar", "action", "todo",
    )
    private val TIME_HINTS = listOf(
        "hoy", "mañana", "pasado mañana", "lunes", "martes", "miércoles", "miercoles",
        "jueves", "viernes", "sábado", "sabado", "domingo", "esta semana", "próxima semana",
    )

    fun formatDuration(durationSec: Long): String {
        val safe = durationSec.coerceAtLeast(0L)
        val mins = safe / 60L
        val secs = safe % 60L
        return "%02d:%02d".format(mins, secs)
    }

    fun extractStructuredMinutes(
        title: String,
        segments: List<MeetingTranscriptSegment>,
        durationSec: Long,
        llmEnhancedOverview: String? = null,
    ): MeetingMinutesReport {
        val cleanTitle = title.trim().ifBlank { "Minuta de Reunión / Clase" }
        val nonBlankSegments = segments.filter { it.text.isNotBlank() }
        val fullTranscript = nonBlankSegments.joinToString("\n") { "[${it.timestampLabel}] ${it.text.trim()}" }

        val sentences = nonBlankSegments
            .flatMap { seg ->
                seg.text.split(Regex("(?<=[.!?;\\n])\\s+"))
                    .map { it.trim() }
                    .filter { it.length >= 8 }
            }

        val decisions = sentences
            .filter { s -> val lo = s.lowercase(); DECISION_CUES.any { it in lo } }
            .distinct()
            .take(8)

        val actionItems = sentences
            .filter { s -> val lo = s.lowercase(); ACTION_CUES.any { it in lo } }
            .distinct()
            .take(10)
            .map { s ->
                val lo = s.lowercase()
                val whenHint = TIME_HINTS.firstOrNull { it in lo }?.replaceFirstChar { it.uppercase() } ?: "Pendiente"
                MeetingActionItem(
                    title = s.take(140),
                    whenHint = whenHint,
                )
            }

        val summaryBullets = if (!llmEnhancedOverview.isNullOrBlank()) {
            llmEnhancedOverview.lines()
                .map { it.trim().removePrefix("-").removePrefix("•").removePrefix("*").trim() }
                .filter { it.length >= 6 }
                .take(8)
        } else {
            sentences
                .filterNot { s -> s in decisions || actionItems.any { it.title == s.take(140) } }
                .take(5)
                .ifEmpty { sentences.take(4) }
        }

        val md = buildString {
            appendLine("# $cleanTitle")
            appendLine()
            appendLine("- **Duración:** ${formatDuration(durationSec)} · **Fragmentos:** ${nonBlankSegments.size}")
            appendLine("- **Procesamiento:** 100% Offline en HandPilot")
            appendLine()
            appendLine("## Resumen Ejecutivo")
            if (summaryBullets.isEmpty()) {
                appendLine("- Sin contenido transcrito suficiente.")
            } else {
                summaryBullets.forEach { appendLine("- $it") }
            }
            if (decisions.isNotEmpty()) {
                appendLine()
                appendLine("## Acuerdos y Decisiones")
                decisions.forEach { appendLine("- $it") }
            }
            if (actionItems.isNotEmpty()) {
                appendLine()
                appendLine("## Tareas y Próximos Pasos")
                actionItems.forEach { item -> appendLine("- [ ] ${item.title} *(${item.whenHint})*") }
            }
            if (fullTranscript.isNotBlank()) {
                appendLine()
                appendLine("## Transcripción Completa")
                nonBlankSegments.forEach { seg ->
                    appendLine("- `[${seg.timestampLabel}]` ${seg.text.trim()}")
                }
            }
        }.trim()

        return MeetingMinutesReport(
            title = cleanTitle,
            durationSec = durationSec,
            segmentCount = nonBlankSegments.size,
            summaryBullets = summaryBullets,
            decisions = decisions,
            actionItems = actionItems,
            fullTranscript = fullTranscript,
            markdownReport = md,
        )
    }
}

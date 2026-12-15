package com.mobilebot.ecosystem

import kotlinx.serialization.Serializable

/**
 * HandPilot **Pulso Matutino** — Zero-Write Overnight Autonomous Digest Engine.
 *
 * Strictly enforces:
 * 1. Hardware & Thermal Protection (skips heavy runs on low battery when unplugged or overheating).
 * 2. Zero-Write Read-Only Contract (never sends messages, never signs payments, never modifies files).
 * 3. Unified digest combining Calendar, Habits, Notifications, OCR Expenses, and Code Witness G0 integrity.
 */
@Serializable
data class MorningPulseSnapshotInput(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val thermalHot: Boolean,
    val calendarEventsCount: Int,
    val calendarSummary: String = "",
    val activeHabitStreaks: Int = 0,
    val unreadNotificationsCount: Int = 0,
    val ocrExpensesCount: Int = 0,
    val ocrExpensesTotal: Double = 0.0,
    val codeWitnessG0Intact: Boolean = true,
)

@Serializable
data class MorningPulseReport(
    val generatedAtMs: Long,
    val executedSafely: Boolean,
    val skippedReason: String? = null,
    val headline: String,
    val bullets: List<String>,
    val readOnlyEnforced: Boolean = true,
)

object MorningPulseEngine {
    const val MIN_UNPLUGGED_BATTERY_PCT = 25

    fun canRunSafely(batteryPercent: Int, isCharging: Boolean, thermalHot: Boolean): Pair<Boolean, String?> = when {
        thermalHot -> false to "Pausado por protección térmica del dispositivo."
        !isCharging && batteryPercent < MIN_UNPLUGGED_BATTERY_PCT ->
            false to "Pausado por batería baja ($batteryPercent% sin cargador)."
        else -> true to null
    }

    fun buildPulse(
        input: MorningPulseSnapshotInput,
        nowMs: Long = System.currentTimeMillis(),
    ): MorningPulseReport {
        val (safe, skipReason) = canRunSafely(input.batteryPercent, input.isCharging, input.thermalHot)
        if (!safe) {
            return MorningPulseReport(
                generatedAtMs = nowMs,
                executedSafely = false,
                skippedReason = skipReason,
                headline = "Pulso Matutino pospuesto",
                bullets = listOf(skipReason.orEmpty()),
            )
        }
        val bullets = mutableListOf<String>()
        bullets += if (input.calendarEventsCount > 0) {
            "Agenda: ${input.calendarEventsCount} evento(s) próximos${if (input.calendarSummary.isNotBlank()) " · ${input.calendarSummary.take(90)}" else ""}."
        } else {
            "Agenda despejada hoy."
        }
        if (input.activeHabitStreaks > 0) {
            bullets += "Hábitos: ${input.activeHabitStreaks} racha(s) activa(s) listas para mantener hoy."
        }
        bullets += "Notificaciones recientes pendientes: ${input.unreadNotificationsCount}."
        if (input.ocrExpensesCount > 0) {
            bullets += "Gastos OCR registrados: ${input.ocrExpensesCount} recibos (${String.format(java.util.Locale.US, "%.2f", input.ocrExpensesTotal)} USD/USDC)."
        }
        bullets += if (input.codeWitnessG0Intact) {
            "Code Witness (G0): política SKILL.md íntegra ✓ (modo solo lectura activo)."
        } else {
            "ALERTA Code Witness (G0): política SKILL.md alterada — pagos congelados hasta resellado."
        }
        return MorningPulseReport(
            generatedAtMs = nowMs,
            executedSafely = true,
            headline = "Pulso Matutino · Resumen seguro (0 envíos)",
            bullets = bullets,
            readOnlyEnforced = true,
        )
    }
}

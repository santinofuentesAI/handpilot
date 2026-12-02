package com.mobilebot.app.platform

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mobilebot.app.MobileBotApplication
import java.util.concurrent.TimeUnit

/**
 * Deferred self-improvement worker scheduled via WorkManager under charging / battery-not-low
 * constraints so error reflection never impacts foreground chat RAM or thermal budget.
 */
class IdleReflectionWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MobileBotApplication ?: return Result.success()
        val count = runCatching { app.container.reflectionEngine.runBatch() }.getOrElse { return Result.retry() }
        if (count > 0) {
            app.container.workspace.writeText(
                ".memory/CUSTOM_RULES.md",
                app.container.instinctStore.exportCustomRulesMarkdown("mobile_bot"),
            )
        }
        // Night Shift: build 100% offline Morning Briefing locally without sending anything externally
        runCatching { generateBriefingNow(app) }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "mobilebot_idle_reflection"

        fun generateBriefingNow(app: MobileBotApplication): String {
            val c = app.container
            val nowFmt = java.text.SimpleDateFormat("EEE d MMM · HH:mm", java.util.Locale.forLanguageTag("es-ES"))
                .format(java.util.Date())
            val (_, calendarSummary) = AndroidCalendarReader.readUpcomingEvents(app, daysAhead = 1)
            val memories = c.personalMemoryStore.memories.value.take(4)
            val recentNotifCount = RecentNotificationsStore.items.value.size
            val auditReport = c.auditTrail.verifyChain()
            val jsonlAudit = c.chainedAuditLog.verifyChain()
            val nightShift = com.mobilebot.ecosystem.NightShiftBriefingEngine().generate(
                routines = c.routineManager.routines.value,
                indexedDocumentTitles = c.memoryEngine.books.value.map { it.title },
            )

            val briefing = buildString {
                appendLine("Resumen del día ($nowFmt · 100% offline)")
                appendLine()
                appendLine("• Seguridad: Cadena SHA-256 ${if (auditReport.valid && jsonlAudit.valid) "íntegra (${auditReport.verifiedCount + jsonlAudit.entriesChecked} registros)" else "requiere revisión"}")
                appendLine("• Notificaciones recientes: $recentNotifCount")
                appendLine()
                appendLine(nightShift.markdownSummary)
                if (memories.isNotEmpty()) {
                    appendLine()
                    appendLine("Recordatorios personales en bóveda:")
                    memories.forEach { appendLine("• ${it.fact}") }
                }
                appendLine()
                appendLine(calendarSummary)
            }.trim()

            runCatching { c.workspace.writeText(".memory/MORNING_BRIEFING.md", briefing) }
            runCatching {
                c.db.setSetting("latest_morning_briefing", briefing)
                c.db.setSetting("latest_morning_briefing_ms", System.currentTimeMillis().toString())
            }
            return briefing
        }

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .setRequiresDeviceIdle(false)
                .build()
            val req = PeriodicWorkRequestBuilder<IdleReflectionWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }
    }
}

package com.mobilebot.app.platform

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mobilebot.app.MobileBotApplication
import com.mobilebot.ecosystem.RoutineTriggerType
import com.mobilebot.security.PromptGuard
import com.mobilebot.security.TaintOrigin
import com.mobilebot.selfimprove.FailureEntry
import com.mobilebot.selfimprove.FailureKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager worker executing enabled scheduled routines safely under thermal/battery guardrails.
 */
class RoutineWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MobileBotApplication ?: return Result.success()
        val c = app.container
        c.taskQueue.recoverInterruptedTasks()
        val dueRoutines = c.routineManager.routines.value.filter {
            it.enabled && it.triggerType == RoutineTriggerType.PERIODIC_WORKMANAGER
        }
        for (routine in dueRoutines) {
            val queued = c.taskQueue.enqueue(
                kind = "periodic_routine",
                payload = routine.prompt,
                id = "routine_${routine.id}_${System.currentTimeMillis() / 60_000L}",
            )
            c.taskQueue.dequeueNextPending()
            c.taskQueue.recordCheckpoint(queued.id, "dispatched_to_orchestrator")
            val bot = c.botsFlow.value.firstOrNull { it.id == routine.botId } ?: c.botsFlow.value.first()
            val turn = c.agentOrchestrator.runTurn(
                threadId = "routine_${routine.id}",
                bot = bot,
                userPrompt = routine.prompt,
                taskCategory = "scheduled_routine",
            )
            turn.fold(
                onSuccess = { msg ->
                    c.taskQueue.markCompleted(queued.id)
                    c.routineManager.recordExecution(routine.id, msg.content)
                },
                onFailure = { err ->
                    c.taskQueue.markFailed(queued.id, err.message ?: "Error en rutina ${routine.name}")
                    c.routineManager.recordExecution(routine.id, "Error: ${err.message}")
                    c.failureJournal.record(
                        FailureEntry(
                            botId = bot.id,
                            modelId = bot.brainConfig.localModelId,
                            taskCategory = "scheduled_routine",
                            toolName = null,
                            kind = FailureKind.ROUTINE_FAILED,
                            symptom = err.message ?: "Error en rutina ${routine.name}",
                        )
                    )
                },
            )
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "mobilebot_periodic_routines"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<RoutineWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }
    }
}

/**
 * Exact reminder / routine alarm trigger scheduled via [AlarmManager].
 */
class RoutineAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val routineId = intent.getStringExtra(EXTRA_ROUTINE_ID) ?: return
        val app = context.applicationContext as? MobileBotApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val c = app.container
                val routine = c.routineManager.routines.value.firstOrNull { it.id == routineId } ?: return@launch
                if (!routine.enabled) return@launch
                val bot = c.botsFlow.value.firstOrNull { it.id == routine.botId } ?: c.botsFlow.value.first()
                val res = c.agentOrchestrator.runTurn("alarm_$routineId", bot, routine.prompt, taskCategory = "exact_alarm")
                res.fold(
                    onSuccess = { c.routineManager.recordExecution(routine.id, it.content) },
                    onFailure = { c.routineManager.recordExecution(routine.id, "Alarma fallida: ${it.message}") },
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val EXTRA_ROUTINE_ID = "routine_id"

        fun scheduleExact(context: Context, routineId: String, triggerAtMs: Long) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = PendingIntent.getBroadcast(
                context,
                routineId.hashCode(),
                Intent(context, RoutineAlarmReceiver::class.java).putExtra(EXTRA_ROUTINE_ID, routineId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        }
    }
}

/**
 * Opt-in [NotificationListenerService] wrapping incoming Android notifications as `<untrusted_observation>`
 * payloads and triggering matching keyword routines safely through [PolicyEngine] / [ApprovalBroker].
 */
class MobileBotNotificationListener : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notif = sbn?.notification ?: return
        if (sbn.packageName == packageName) return
        val extras = notif.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val combined = "$title: $text".trim()
        if (combined.length < 4) return

        val replyActionPair = notif.actions.orEmpty()
            .firstNotNullOfOrNull { action ->
                val ri = action.remoteInputs?.firstOrNull()
                if (ri != null) action to ri else null
            }
        RecentNotificationsStore.push(
            packageName = sbn.packageName,
            title = title,
            text = text,
            replyAction = replyActionPair?.first,
            remoteInput = replyActionPair?.second,
        )

        val app = applicationContext as? MobileBotApplication ?: return
        val matches = app.container.routineManager.matchingNotificationRoutines(combined)
        if (matches.isEmpty()) return

        val guarded = PromptGuard.wrapObservation(
            source = "notification:${sbn.packageName}",
            rawContent = combined,
            taint = TaintOrigin.UNTRUSTED_EMAIL,
        )
        serviceScope.launch {
            for (routine in matches) {
                val bot = app.container.botsFlow.value.firstOrNull { it.id == routine.botId }
                    ?: app.container.botsFlow.value.first()
                val res = app.container.agentOrchestrator.runTurn(
                    threadId = "notif_${routine.id}",
                    bot = bot,
                    userPrompt = "${routine.prompt}\n\n${guarded.wrappedText}",
                    taskCategory = "notification_trigger",
                )
                res.fold(
                    onSuccess = { app.container.routineManager.recordExecution(routine.id, it.content) },
                    onFailure = { app.container.routineManager.recordExecution(routine.id, "Error trigger: ${it.message}") },
                )
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        val title = sbn.notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        RecentNotificationsStore.markReplyExpired(pkg, title)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}

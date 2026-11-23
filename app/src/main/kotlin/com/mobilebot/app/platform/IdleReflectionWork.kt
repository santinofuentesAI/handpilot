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
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "mobilebot_idle_reflection"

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

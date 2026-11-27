package com.mobilebot.app.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mobilebot.app.MainActivity
import com.mobilebot.app.MobileBotApplication
import com.mobilebot.security.ApprovalRequest
import com.mobilebot.security.ApprovalResolution
import com.mobilebot.security.ToolCategory

/**
 * Handles inline push notification Approve Once / Remember Bot / Deny actions directly
 * from Android's notification shade when an agent hits `WAITING_APPROVAL`.
 */
class ApprovalActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reqId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val resName = intent.getStringExtra(EXTRA_RESOLUTION) ?: return
        val resolution = runCatching { ApprovalResolution.valueOf(resName) }.getOrNull() ?: return
        val app = context.applicationContext as? MobileBotApplication ?: return
        app.container.approvalBroker.resolve(reqId, resolution)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(reqId.hashCode())
    }

    companion object {
        const val EXTRA_REQUEST_ID = "request_id"
        const val EXTRA_RESOLUTION = "resolution"
    }
}

class ApprovalNotificationHelper(private val context: Context) {
    private val activeIds = mutableSetOf<String>()

    fun syncPendingApprovals(pending: List<ApprovalRequest>) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel(nm)

        val currentIds = pending.map { it.id }.toSet()
        val stale = activeIds.filterNot { it in currentIds }
        for (id in stale) {
            nm.cancel(id.hashCode())
            activeIds.remove(id)
        }

        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!canNotify) return

        for (req in pending) {
            if (req.id in activeIds) continue
            activeIds += req.id
            val openAppIntent = PendingIntent.getActivity(
                context,
                req.id.hashCode(),
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val approveOnce = actionPendingIntent(req.id, ApprovalResolution.APPROVED_ONCE, 1)
            val rememberBot = actionPendingIntent(req.id, ApprovalResolution.APPROVED_REMEMBER_BOT, 2)
            val deny = actionPendingIntent(req.id, ApprovalResolution.DENIED, 3)
            val isHighRisk = req.category in setOf(
                ToolCategory.SHELL_EXEC,
                ToolCategory.EXTERNAL_SEND,
                ToolCategory.OAUTH_WRITE,
                ToolCategory.A11Y_INTERACT,
                ToolCategory.FILE_DELETE,
                ToolCategory.RULE_PROMOTION,
            )
            val shortHash = req.argsSha256().take(12)

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Aprobación requerida (${req.botName})")
                .setContentText("${req.toolName}: ${req.summary}")
                .setStyle(NotificationCompat.BigTextStyle().bigText("${req.toolName} · #$shortHash\n${req.argumentsPreview.take(180)}"))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openAppIntent)
                .setAutoCancel(true)

            if (isHighRisk) {
                // High-risk actions cannot bypass hardware biometrics from the notification shade
                builder.addAction(0, "Abrir y autorizar (Huella)", openAppIntent)
                builder.addAction(0, "Denegar", deny)
            } else {
                builder.addAction(0, "Aprobar 1x", approveOnce)
                builder.addAction(0, "Recordar", rememberBot)
                builder.addAction(0, "Denegar", deny)
            }

            nm.notify(req.id.hashCode(), builder.build())
        }
    }

    private fun actionPendingIntent(reqId: String, resolution: ApprovalResolution, salt: Int): PendingIntent {
        val intent = Intent(context, ApprovalActionReceiver::class.java).apply {
            putExtra(ApprovalActionReceiver.EXTRA_REQUEST_ID, reqId)
            putExtra(ApprovalActionReceiver.EXTRA_RESOLUTION, resolution.name)
        }
        return PendingIntent.getBroadcast(
            context,
            reqId.hashCode() * 31 + salt,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Aprobaciones de Seguridad", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "mobilebot_approvals"
    }
}

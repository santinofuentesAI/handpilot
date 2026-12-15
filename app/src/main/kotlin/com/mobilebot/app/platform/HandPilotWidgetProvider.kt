package com.mobilebot.app.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.mobilebot.app.MainActivity
import com.mobilebot.app.R
import com.mobilebot.security.NetworkSafetyGuard

/**
 * HandPilot Noir Craft Home Widget: 1-tap access to Local Voice/Assist,
 * Screen Copilot, and Blockchain Mode directly from the Android Launcher.
 */
class HandPilotWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        fun updateWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_handpilot)
            val locked = NetworkSafetyGuard.isZeroOutboundLocked()
            views.setTextViewText(
                R.id.widget_status,
                if (locked) "100% OFFLINE · CERROJO ACTIVO" else "IA LOCAL LISTA · ZERO LEAK",
            )

            views.setOnClickPendingIntent(
                R.id.widget_btn_assist,
                buildActionPendingIntent(context, MainActivity.ACTION_QUICK_ASSIST, 1001),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_screen,
                buildActionPendingIntent(context, MainActivity.ACTION_SCREEN_COPILOT, 1002),
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_chain,
                buildActionPendingIntent(context, MainActivity.ACTION_OPEN_BLOCKCHAIN, 1003),
            )
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun buildActionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                this.action = action
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            return PendingIntent.getActivity(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

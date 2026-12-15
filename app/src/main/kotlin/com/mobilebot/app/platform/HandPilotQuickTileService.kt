package com.mobilebot.app.platform

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mobilebot.app.MainActivity
import com.mobilebot.security.NetworkSafetyGuard

/**
 * HandPilot Quick Settings Tile — 1-tap launch into Voice/Screen Copilot
 * from Android's quick notification shade, showing live Cerrojo Offline Total status.
 */
class HandPilotQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val locked = NetworkSafetyGuard.isZeroOutboundLocked()
        qsTile?.apply {
            label = if (locked) "HandPilot (Offline)" else "HandPilot IA"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = if (locked) "Cerrojo Offline" else "Voz · Pantalla"
            }
            state = if (locked) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_QUICK_ASSIST
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                401,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            launchLegacy(intent)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }
}

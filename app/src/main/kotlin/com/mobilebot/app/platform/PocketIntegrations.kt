package com.mobilebot.app.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import com.mobilebot.security.PromptGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CapturedNotificationItem(
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val timestampMs: Long,
)

/**
 * In-memory bounded ring buffer holding recent Android notifications captured via opt-in
 * [MobileBotNotificationListener]. Never persists raw third-party notification payloads to disk
 * and always strips potential secrets before exposure.
 */
object RecentNotificationsStore {
    private const val MAX_ITEMS = 25
    private val lock = Any()
    private val _items = MutableStateFlow<List<CapturedNotificationItem>>(emptyList())
    val items: StateFlow<List<CapturedNotificationItem>> = _items.asStateFlow()

    fun push(packageName: String, title: String, text: String) {
        val cleanTitle = PromptGuard.sanitizeForAudit(title.trim()).take(100)
        val cleanText = PromptGuard.sanitizeForAudit(text.trim()).take(280)
        if (cleanTitle.isBlank() && cleanText.isBlank()) return
        val appLabel = friendlyAppLabel(packageName)
        synchronized(lock) {
            val next = (_items.value + CapturedNotificationItem(
                packageName = packageName,
                appLabel = appLabel,
                title = cleanTitle,
                text = cleanText,
                timestampMs = System.currentTimeMillis(),
            )).takeLast(MAX_ITEMS)
            _items.value = next
        }
    }

    fun formatSummary(appFilter: String = ""): String {
        val snapshot = _items.value
        val filterLower = appFilter.trim().lowercase()
        val matched = if (filterLower.isBlank()) {
            snapshot
        } else {
            snapshot.filter {
                filterLower in it.appLabel.lowercase() ||
                    filterLower in it.packageName.lowercase() ||
                    filterLower in it.title.lowercase()
            }
        }
        if (matched.isEmpty()) {
            return if (snapshot.isEmpty()) {
                "No tengo notificaciones recientes capturadas todavía. Activa el acceso a Notificaciones en **Ajustes → Más → Rutinas y Conexiones → Android** si quieres que resuma mensajes entrantes (WhatsApp, correo, etc.)."
            } else {
                "No encontré notificaciones recientes que coincidan con '$appFilter'."
            }
        }
        val fmt = SimpleDateFormat("HH:mm", Locale.forLanguageTag("es-ES"))
        return buildString {
            appendLine("Notificaciones recientes en este teléfono (${matched.size}):")
            matched.takeLast(10).reversed().forEach { item ->
                val time = fmt.format(Date(item.timestampMs))
                appendLine("• [$time · ${item.appLabel}] ${item.title}: ${item.text}")
            }
        }.trim()
    }

    private fun friendlyAppLabel(pkg: String): String = when {
        "whatsapp" in pkg -> "WhatsApp"
        "telegram" in pkg -> "Telegram"
        "gm" in pkg || "mail" in pkg || "outlook" in pkg -> "Correo"
        "messaging" in pkg || "mms" in pkg -> "SMS"
        else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }
}

/**
 * Local read-only Android Calendar bridge via [CalendarContract.Instances].
 */
object AndroidCalendarReader {

    fun hasCalendarPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun readUpcomingEvents(context: Context, daysAhead: Int = 7): Pair<Boolean, String> {
        if (!hasCalendarPermission(context)) {
            return false to "Falta permiso de **Calendario**. Actívalo en **Ajustes → Más → Rutinas y Conexiones → Android** (o en permisos de la app) para consultar tu agenda local sin internet."
        }
        val safeDays = daysAhead.coerceIn(1, 30)
        val now = System.currentTimeMillis()
        val end = now + safeDays * 86_400_000L
        val fmt = SimpleDateFormat("EEE d MMM · HH:mm", Locale.forLanguageTag("es-ES"))
        val events = mutableListOf<String>()

        return runCatching {
            val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            android.content.ContentUris.appendId(uriBuilder, now)
            android.content.ContentUris.appendId(uriBuilder, end)
            val projection = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.EVENT_LOCATION,
            )
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c ->
                while (c.moveToNext() && events.size < 15) {
                    val title = c.getString(0).orEmpty().ifBlank { "(Sin título)" }
                    val begin = c.getLong(1)
                    val allDay = c.getInt(2) != 0
                    val loc = c.getString(3).orEmpty().trim()
                    val whenStr = if (allDay) {
                        SimpleDateFormat("EEE d MMM (Todo el día)", Locale.forLanguageTag("es-ES")).format(Date(begin))
                    } else {
                        fmt.format(Date(begin))
                    }
                    val locSuffix = if (loc.isNotBlank()) " — $loc" else ""
                    events += "• **$whenStr:** $title$locSuffix"
                }
            }
            if (events.isEmpty()) {
                true to "No tienes eventos en tu calendario para los próximos $safeDays días."
            } else {
                true to buildString {
                    appendLine("**Agenda local (próximos $safeDays días):**")
                    events.forEach { appendLine(it) }
                }.trim()
            }
        }.getOrElse { err ->
            false to "No pude leer el calendario local: ${err.message}"
        }
    }
}

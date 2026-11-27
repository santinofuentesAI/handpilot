package com.mobilebot.app.platform

import android.Manifest
import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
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
    val replyKey: String? = null,
    val canReply: Boolean = false,
)

/**
 * In-memory bounded ring buffer holding recent Android notifications captured via opt-in
 * [MobileBotNotificationListener] plus live [RemoteInput] handles so verified user-approved replies
 * can be sent back into WhatsApp / Telegram / SMS while the notification remains active.
 */
object RecentNotificationsStore {
    private const val MAX_ITEMS = 25
    private val lock = Any()
    private val _items = MutableStateFlow<List<CapturedNotificationItem>>(emptyList())
    val items: StateFlow<List<CapturedNotificationItem>> = _items.asStateFlow()

    private val replyActions = LinkedHashMap<String, Pair<Notification.Action, RemoteInput>>()

    fun push(
        packageName: String,
        title: String,
        text: String,
        replyAction: Notification.Action? = null,
        remoteInput: RemoteInput? = null,
    ) {
        val cleanTitle = PromptGuard.sanitizeForAudit(title.trim()).take(100)
        val cleanText = PromptGuard.sanitizeForAudit(text.trim()).take(280)
        if (cleanTitle.isBlank() && cleanText.isBlank()) return
        val appLabel = friendlyAppLabel(packageName)
        val replyKey = if (replyAction != null && remoteInput != null) {
            "${packageName}:${cleanTitle.lowercase()}"
        } else null

        synchronized(lock) {
            if (replyKey != null && replyAction != null && remoteInput != null) {
                replyActions[replyKey] = replyAction to remoteInput
                if (replyActions.size > MAX_ITEMS) {
                    val oldestKey = replyActions.keys.firstOrNull()
                    if (oldestKey != null) replyActions.remove(oldestKey)
                }
            }
            val next = (_items.value + CapturedNotificationItem(
                packageName = packageName,
                appLabel = appLabel,
                title = cleanTitle,
                text = cleanText,
                timestampMs = System.currentTimeMillis(),
                replyKey = replyKey,
                canReply = replyKey != null,
            )).takeLast(MAX_ITEMS)
            _items.value = next
        }
    }

    fun markReplyExpired(packageName: String, title: String) {
        val cleanTitle = PromptGuard.sanitizeForAudit(title.trim()).take(100)
        if (cleanTitle.isBlank()) return
        val key = "${packageName}:${cleanTitle.lowercase()}"
        synchronized(lock) {
            replyActions.remove(key)
            _items.value = _items.value.map { item ->
                if (item.replyKey == key) item.copy(replyKey = null, canReply = false) else item
            }
        }
    }

    fun sendDirectReply(context: Context, recipientQuery: String, message: String): Pair<Boolean, String> {
        val cleanRecipient = recipientQuery.trim()
        val cleanMsg = message.trim()
        if (cleanRecipient.isBlank() || cleanMsg.isBlank()) {
            return false to "Necesito el nombre del contacto y el mensaje exacto para responder."
        }
        val queryLower = cleanRecipient.lowercase()
        val match = synchronized(lock) {
            _items.value.lastOrNull { item ->
                item.canReply && item.replyKey != null && (
                    queryLower in item.title.lowercase() ||
                        item.title.lowercase() in queryLower ||
                        queryLower in item.appLabel.lowercase()
                    )
            }?.let { item ->
                val actionPair = replyActions[item.replyKey]
                if (actionPair != null) item to actionPair else null
            }
        }
        if (match == null) {
            return false to "No encontré una notificación activa y respondible de \"$cleanRecipient\". Asegúrate de que siga en la barra de notificaciones y que el permiso de Notificaciones esté activo."
        }

        val (item, actionPair) = match
        val (action, remoteInput) = actionPair
        return runCatching {
            val intent = Intent()
            val bundle = Bundle().apply {
                putCharSequence(remoteInput.resultKey, cleanMsg)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
            action.actionIntent.send(context, 0, intent)
            true to "Respuesta enviada a **${item.title}** (${item.appLabel}): \"$cleanMsg\""
        }.getOrElse { err ->
            false to "No se pudo enviar la respuesta a ${item.title}: ${err.message}"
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
                val replyBadge = if (item.canReply) " · [Respondible]" else ""
                appendLine("• [$time · ${item.appLabel}$replyBadge] ${item.title}: ${item.text}")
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
 * Local read-only Android Calendar bridge + safe [Intent.ACTION_INSERT] launcher.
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

    fun addEventViaSystemIntentOrCalendar(
        context: Context,
        title: String,
        startEpochMs: Long,
        durationMinutes: Int = 60,
        whenLabel: String = "",
    ): Pair<Boolean, String> {
        val safeTitle = title.trim().ifBlank { "Evento MobileBot" }
        val safeDuration = durationMinutes.coerceIn(15, 480)
        val endMs = startEpochMs + safeDuration * 60_000L
        val displayTime = whenLabel.ifBlank {
            SimpleDateFormat("EEE d MMM · HH:mm", Locale.forLanguageTag("es-ES")).format(Date(startEpochMs))
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_INSERT).apply {
                data = CalendarContract.Events.CONTENT_URI
                putExtra(CalendarContract.Events.TITLE, safeTitle)
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startEpochMs)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
                putExtra(CalendarContract.Events.DESCRIPTION, "Creado desde MobileBot (100% local)")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true to "Evento listo para confirmar en tu Calendario: **\"$safeTitle\"** ($displayTime · $safeDuration min)."
        }.getOrElse { err ->
            false to "No encontré una app de Calendario disponible para abrir \"$safeTitle\" ($displayTime): ${err.message}"
        }
    }
}

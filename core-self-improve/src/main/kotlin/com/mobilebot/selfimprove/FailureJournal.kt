package com.mobilebot.selfimprove

import com.mobilebot.security.TaintOrigin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class FailureKind {
    TOOL_ERROR,
    GBNF_RETRY,
    USER_CORRECTION,
    MANUAL_WEB_TAKEOVER,
    ROUTINE_FAILED,
    MODEL_LOW_CONFIDENCE,
}

@Serializable
data class FailureEntry(
    val id: String = UUID.randomUUID().toString(),
    val botId: String,
    val modelId: String,
    val taskCategory: String,
    val toolName: String?,
    val kind: FailureKind,
    val symptom: String,
    val correctionOrFix: String? = null,
    val taint: TaintOrigin = TaintOrigin.TRUSTED_USER,
    val timestampMs: Long = System.currentTimeMillis(),
    val reflected: Boolean = false,
)

interface FailureJournalPersistence {
    fun loadFailures(): List<FailureEntry>
    fun appendFailure(entry: FailureEntry)
    fun markReflected(ids: Set<String>)
}

/**
 * Lightweight, zero-LLM capture journal for live errors, user corrections, and manual takeovers.
 */
class FailureJournal(
    private val persistence: FailureJournalPersistence? = null,
) {
    private val _entries = MutableStateFlow(
        persistence?.loadFailures()?.takeLast(500).orEmpty()
    )
    val entries: StateFlow<List<FailureEntry>> = _entries.asStateFlow()

    fun record(entry: FailureEntry) {
        persistence?.appendFailure(entry)
        _entries.update { list -> (list + entry).takeLast(500) }
    }

    fun pendingForReflection(): List<FailureEntry> =
        _entries.value.filter { !it.reflected }

    fun markReflected(ids: Set<String>) {
        persistence?.markReflected(ids)
        _entries.update { list ->
            list.map { if (it.id in ids) it.copy(reflected = true) else it }
        }
    }
}

package com.mobilebot.security

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class ApprovalRequest(
    val id: String = UUID.randomUUID().toString(),
    val botId: String,
    val botName: String,
    val toolName: String,
    val category: ToolCategory,
    val summary: String,
    val argumentsPreview: String,
    val taint: TaintOrigin,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Serializable
enum class ApprovalResolution {
    APPROVED_ONCE,
    APPROVED_REMEMBER_BOT,
    DENIED,
    CANCELLED,
}

@Serializable
data class AuditEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val botId: String,
    val toolName: String,
    val category: ToolCategory,
    val argumentsSanitized: String,
    val taint: TaintOrigin,
    val decision: String,
    val outcome: String,
    val durationMs: Long,
)

interface AuditPersistence {
    fun loadEntries(): List<AuditEntry>
    fun saveEntry(entry: AuditEntry)
}

class AuditTrail(
    private val persistence: AuditPersistence? = null,
) {
    private val _entries = MutableStateFlow(
        persistence?.loadEntries()?.takeLast(1000).orEmpty()
    )
    val entries: StateFlow<List<AuditEntry>> = _entries.asStateFlow()

    fun record(entry: AuditEntry) {
        val clean = entry.copy(argumentsSanitized = PromptGuard.sanitizeForAudit(entry.argumentsSanitized))
        persistence?.saveEntry(clean)
        _entries.update { current -> (current + clean).takeLast(1000) }
    }
}

/**
 * Suspends risky agent tool calls until the user resolves the inline Approval Card or push action.
 */
class ApprovalBroker(
    private val auditTrail: AuditTrail,
) {
    private val _pending = MutableStateFlow<List<ApprovalRequest>>(emptyList())
    val pendingApprovals: StateFlow<List<ApprovalRequest>> = _pending.asStateFlow()

    private val waiters = LinkedHashMap<String, CompletableDeferred<ApprovalResolution>>()

    suspend fun requestApproval(request: ApprovalRequest): ApprovalResolution {
        val sanitizedReq = request.copy(
            argumentsPreview = PromptGuard.sanitizeForAudit(request.argumentsPreview),
        )
        val deferred = CompletableDeferred<ApprovalResolution>()
        synchronized(waiters) {
            waiters[sanitizedReq.id] = deferred
        }
        _pending.update { it + sanitizedReq }

        val resolution = try {
            deferred.await()
        } catch (t: Throwable) {
            ApprovalResolution.CANCELLED
        } finally {
            synchronized(waiters) { waiters.remove(sanitizedReq.id) }
            _pending.update { list -> list.filterNot { it.id == sanitizedReq.id } }
        }

        auditTrail.record(
            AuditEntry(
                botId = sanitizedReq.botId,
                toolName = sanitizedReq.toolName,
                category = sanitizedReq.category,
                argumentsSanitized = sanitizedReq.argumentsPreview,
                taint = sanitizedReq.taint,
                decision = resolution.name,
                outcome = if (resolution == ApprovalResolution.APPROVED_ONCE || resolution == ApprovalResolution.APPROVED_REMEMBER_BOT) "ALLOWED" else "BLOCKED",
                durationMs = System.currentTimeMillis() - sanitizedReq.createdAtMs,
            )
        )
        return resolution
    }

    fun resolve(requestId: String, resolution: ApprovalResolution): Boolean {
        val waiter = synchronized(waiters) { waiters[requestId] } ?: return false
        return waiter.complete(resolution)
    }

    fun cancelAllForBot(botId: String) {
        val matching = _pending.value.filter { it.botId == botId }
        for (req in matching) {
            resolve(req.id, ApprovalResolution.CANCELLED)
        }
    }
}

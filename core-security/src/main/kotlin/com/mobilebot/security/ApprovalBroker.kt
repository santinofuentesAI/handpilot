package com.mobilebot.security

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.util.UUID

object SecurityHashes {
    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun shortSha256(raw: String): String = sha256Hex(raw).take(12)
}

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
) {
    fun argsSha256(): String = SecurityHashes.sha256Hex("$toolName|$argumentsPreview")
}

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
    val approvalArgHash: String = "",
    val prevHash: String = "",
    val entryHash: String = "",
)

@Serializable
data class AuditIntegrityReport(
    val valid: Boolean,
    val verifiedCount: Int,
    val legacyUnchainedCount: Int = 0,
    val brokenAtIndex: Int? = null,
    val headHash: String = GENESIS_HASH,
) {
    companion object {
        const val GENESIS_HASH = "GENESIS"
    }
}

object AuditChainVerifier {
    const val GENESIS_HASH = AuditIntegrityReport.GENESIS_HASH

    fun computeEntryHash(entry: AuditEntry, prevHash: String): String {
        val canonical = buildString {
            append(entry.id).append('|')
            append(entry.timestampMs).append('|')
            append(entry.botId).append('|')
            append(entry.toolName).append('|')
            append(entry.category.name).append('|')
            append(entry.argumentsSanitized).append('|')
            append(entry.taint.name).append('|')
            append(entry.decision).append('|')
            append(entry.outcome).append('|')
            append(entry.durationMs).append('|')
            append(entry.approvalArgHash).append('|')
            append(prevHash)
        }
        return SecurityHashes.sha256Hex(canonical)
    }

    fun verify(entries: List<AuditEntry>): AuditIntegrityReport {
        var expectedPrev = GENESIS_HASH
        var verified = 0
        var legacy = 0
        for ((idx, entry) in entries.withIndex()) {
            if (entry.entryHash.isBlank()) {
                legacy++
                continue
            }
            if (entry.prevHash != expectedPrev) {
                return AuditIntegrityReport(
                    valid = false,
                    verifiedCount = verified,
                    legacyUnchainedCount = legacy,
                    brokenAtIndex = idx,
                    headHash = expectedPrev,
                )
            }
            val actualHash = computeEntryHash(entry, expectedPrev)
            if (entry.entryHash != actualHash) {
                return AuditIntegrityReport(
                    valid = false,
                    verifiedCount = verified,
                    legacyUnchainedCount = legacy,
                    brokenAtIndex = idx,
                    headHash = expectedPrev,
                )
            }
            expectedPrev = entry.entryHash
            verified++
        }
        return AuditIntegrityReport(
            valid = true,
            verifiedCount = verified,
            legacyUnchainedCount = legacy,
            brokenAtIndex = null,
            headHash = expectedPrev,
        )
    }
}

interface AuditPersistence {
    fun loadEntries(): List<AuditEntry>
    fun saveEntry(entry: AuditEntry)
}

class AuditTrail(
    private val persistence: AuditPersistence? = null,
) {
    private val lock = Any()
    private val initial = persistence?.loadEntries()?.takeLast(1000).orEmpty()
    private val _entries = MutableStateFlow(initial)
    val entries: StateFlow<List<AuditEntry>> = _entries.asStateFlow()

    private val _integrity = MutableStateFlow(AuditChainVerifier.verify(initial))
    val integrity: StateFlow<AuditIntegrityReport> = _integrity.asStateFlow()

    fun verifyChain(): AuditIntegrityReport = AuditChainVerifier.verify(_entries.value).also {
        _integrity.value = it
    }

    fun record(entry: AuditEntry) {
        synchronized(lock) {
            val cleanArgs = PromptGuard.sanitizeForAudit(entry.argumentsSanitized)
            val prevHash = _entries.value.lastOrNull { it.entryHash.isNotBlank() }?.entryHash
                ?: AuditChainVerifier.GENESIS_HASH
            val staged = entry.copy(
                argumentsSanitized = cleanArgs,
                prevHash = prevHash,
            )
            val computedHash = AuditChainVerifier.computeEntryHash(staged, prevHash)
            val finalized = staged.copy(entryHash = computedHash)
            persistence?.saveEntry(finalized)
            val next = (_entries.value + finalized).takeLast(1000)
            _entries.value = next
            _integrity.value = AuditChainVerifier.verify(next)
        }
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
        val argHash = sanitizedReq.argsSha256()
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
                approvalArgHash = argHash,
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

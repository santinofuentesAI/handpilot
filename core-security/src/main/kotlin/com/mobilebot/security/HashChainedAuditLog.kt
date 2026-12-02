package com.mobilebot.security

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

@Serializable
data class ChainedAuditEntry(
    val seq: Long,
    val timestampMs: Long,
    val actor: String,
    val action: String,
    val target: String,
    val outcome: String,
    val detail: String = "",
    val prevHash: String,
    val entryHash: String,
)

data class ChainVerificationResult(
    val valid: Boolean,
    val entriesChecked: Int,
    val brokenAtSeq: Long? = null,
    val reason: String? = null,
)

/**
 * Cryptographic SHA-256 hash-chained audit log with automatic secret redaction
 * and crash-safe JSONL persistence. Any deleted, inserted, or mutated entry breaks
 * the chain and is caught by [verifyChain].
 */
class HashChainedAuditLog(
    private val backingFile: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val entries = mutableListOf<ChainedAuditEntry>()

    init {
        if (backingFile != null && backingFile.exists()) {
            loadFromDisk()
        }
    }

    @Synchronized
    fun append(
        actor: String,
        action: String,
        target: String,
        outcome: String,
        detail: String = "",
    ): ChainedAuditEntry {
        val prevHash = entries.lastOrNull()?.entryHash ?: GENESIS_HASH
        val seq = (entries.lastOrNull()?.seq ?: -1L) + 1L
        val ts = clockMs()

        val safeActor = PromptGuard.sanitizeForAudit(actor)
        val safeAction = PromptGuard.sanitizeForAudit(action)
        val safeTarget = PromptGuard.sanitizeForAudit(target)
        val safeOutcome = PromptGuard.sanitizeForAudit(outcome)
        val safeDetail = PromptGuard.sanitizeForAudit(detail)

        val entryHash = computeHash(
            prevHash = prevHash,
            seq = seq,
            timestampMs = ts,
            actor = safeActor,
            action = safeAction,
            target = safeTarget,
            outcome = safeOutcome,
            detail = safeDetail,
        )

        val entry = ChainedAuditEntry(
            seq = seq,
            timestampMs = ts,
            actor = safeActor,
            action = safeAction,
            target = safeTarget,
            outcome = safeOutcome,
            detail = safeDetail,
            prevHash = prevHash,
            entryHash = entryHash,
        )
        entries.add(entry)
        backingFile?.let { file ->
            file.parentFile?.mkdirs()
            file.appendText(json.encodeToString(entry) + "\n")
        }
        return entry
    }

    @Synchronized
    fun snapshot(): List<ChainedAuditEntry> = entries.toList()

    @Synchronized
    fun verifyChain(): ChainVerificationResult {
        var expectedPrev = GENESIS_HASH
        for ((idx, entry) in entries.withIndex()) {
            if (entry.seq != idx.toLong()) {
                return ChainVerificationResult(
                    valid = false,
                    entriesChecked = idx + 1,
                    brokenAtSeq = entry.seq,
                    reason = "Sequence gap or reorder at index $idx (got seq=${entry.seq})",
                )
            }
            if (entry.prevHash != expectedPrev) {
                return ChainVerificationResult(
                    valid = false,
                    entriesChecked = idx + 1,
                    brokenAtSeq = entry.seq,
                    reason = "prevHash mismatch at seq=${entry.seq}",
                )
            }
            val recomputed = computeHash(
                prevHash = entry.prevHash,
                seq = entry.seq,
                timestampMs = entry.timestampMs,
                actor = entry.actor,
                action = entry.action,
                target = entry.target,
                outcome = entry.outcome,
                detail = entry.detail,
            )
            if (entry.entryHash != recomputed) {
                return ChainVerificationResult(
                    valid = false,
                    entriesChecked = idx + 1,
                    brokenAtSeq = entry.seq,
                    reason = "entryHash tampered at seq=${entry.seq}",
                )
            }
            expectedPrev = entry.entryHash
        }
        return ChainVerificationResult(valid = true, entriesChecked = entries.size)
    }

    private fun loadFromDisk() {
        val file = backingFile ?: return
        file.readLines()
            .filter { it.isNotBlank() }
            .forEach { line ->
                entries.add(json.decodeFromString<ChainedAuditEntry>(line))
            }
    }

    companion object {
        const val GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000"

        internal fun computeHash(
            prevHash: String,
            seq: Long,
            timestampMs: Long,
            actor: String,
            action: String,
            target: String,
            outcome: String,
            detail: String,
        ): String {
            val payload = listOf(
                prevHash,
                seq.toString(),
                timestampMs.toString(),
                actor,
                action,
                target,
                outcome,
                detail,
            ).joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

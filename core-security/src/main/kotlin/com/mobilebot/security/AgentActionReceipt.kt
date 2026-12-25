package com.mobilebot.security

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Cryptographic hash-chained action receipt log ("Code Witness for Phone Actions").
 *
 * Every sensitive local action performed by an agent (file create/edit/delete, rollback,
 * or policy change) is recorded with the previous receipt's SHA-256 hash so tampering
 * with the audit history is mathematically detectable.
 */
@Serializable
data class AgentActionReceipt(
    val index: Long,
    val timestampMs: Long,
    val action: String,
    val target: String,
    val summary: String,
    val prevHash: String,
    val receiptHash: String,
)

class AgentActionReceiptLedger(
    private val storeFile: File? = null,
    private val maxReceipts: Int = 300,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val receipts = mutableListOf<AgentActionReceipt>()

    init {
        loadSafely()
    }

    @Synchronized
    fun record(
        action: String,
        target: String,
        summary: String,
        timestampMs: Long = System.currentTimeMillis(),
    ): AgentActionReceipt {
        val prevHash = receipts.lastOrNull()?.receiptHash ?: GENESIS_HASH
        val idx = (receipts.lastOrNull()?.index ?: -1L) + 1L
        val cleanAction = action.trim().take(48)
        val cleanTarget = target.trim().take(180)
        val cleanSummary = summary.trim().take(240)
        val hash = computeHash(idx, timestampMs, cleanAction, cleanTarget, cleanSummary, prevHash)
        val receipt = AgentActionReceipt(
            index = idx,
            timestampMs = timestampMs,
            action = cleanAction,
            target = cleanTarget,
            summary = cleanSummary,
            prevHash = prevHash,
            receiptHash = hash,
        )
        receipts += receipt
        if (receipts.size > maxReceipts) {
            receipts.removeAt(0)
        }
        saveAtomically()
        return receipt
    }

    @Synchronized
    fun listReceipts(): List<AgentActionReceipt> = receipts.toList()

    /**
     * Verifies the entire SHA-256 hash chain from its first stored receipt onward.
     * Note: if older receipts were pruned after `maxReceipts`, the first remaining entry
     * is treated as the local anchor and every subsequent link must match exactly.
     */
    @Synchronized
    fun verifyChain(): Boolean {
        if (receipts.isEmpty()) return true
        for (i in receipts.indices) {
            val r = receipts[i]
            if (i == 0 && r.index == 0L && r.prevHash != GENESIS_HASH) return false
            if (i > 0 && r.prevHash != receipts[i - 1].receiptHash) return false
            val expected = computeHash(r.index, r.timestampMs, r.action, r.target, r.summary, r.prevHash)
            if (r.receiptHash != expected) return false
        }
        return true
    }

    @Synchronized
    fun latestHash(): String = receipts.lastOrNull()?.receiptHash ?: GENESIS_HASH

    private fun computeHash(
        index: Long,
        timestampMs: Long,
        action: String,
        target: String,
        summary: String,
        prevHash: String,
    ): String {
        val payload = "$index|$timestampMs|$action|$target|$summary|$prevHash"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun loadSafely() {
        val f = storeFile ?: return
        if (!f.isFile || f.length() == 0L) return
        runCatching {
            val loaded = json.decodeFromString<List<AgentActionReceipt>>(f.readText(Charsets.UTF_8))
            receipts.clear()
            receipts.addAll(loaded.takeLast(maxReceipts))
        }.onFailure {
            runCatching { f.delete() }
        }
    }

    private fun saveAtomically() {
        val f = storeFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(json.encodeToString(receipts), Charsets.UTF_8)
            if (f.exists()) f.delete()
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        const val GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000"
    }
}

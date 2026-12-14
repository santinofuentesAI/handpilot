package com.mobilebot.ecosystem

import kotlinx.serialization.Serializable
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

/**
 * HandPilot × Code Witness (`marcell6449/Code-Witness`, Pura Vida Hackathon 2026)
 *
 * "La IA razona, la criptografía autoriza":
 * Deterministic, fail-closed 6-gate payment verifier (`G0–G5`) + RFC 6962 Merkle Tree Witness
 * for autonomous AI agents operating on Stellar Testnet (USDC in exact integer stroops).
 */
@Serializable
data class MerkleInclusionProof(
    val leafIndex: Int,
    val totalLeaves: Int,
    val leafHashHex: String,
    val rootHashHex: String,
    val auditPathHex: List<String>,
)

object Rfc6962MerkleTree {
    private const val LEAF_PREFIX: Byte = 0x00
    private const val NODE_PREFIX: Byte = 0x01

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    fun sha256Hex(text: String): String =
        toHex(sha256(text.toByteArray(StandardCharsets.UTF_8)))

    fun leafHash(data: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(LEAF_PREFIX)
        md.update(data)
        return md.digest()
    }

    fun nodeHash(left: ByteArray, right: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(NODE_PREFIX)
        md.update(left)
        md.update(right)
        return md.digest()
    }

    fun computeRoot(leaves: List<ByteArray>): ByteArray {
        if (leaves.isEmpty()) return sha256(ByteArray(0))
        return computeSubtreeRoot(leaves.map { leafHash(it) })
    }

    private fun computeSubtreeRoot(hashes: List<ByteArray>): ByteArray {
        if (hashes.size == 1) return hashes[0]
        val split = largestPowerOfTwoLessThan(hashes.size)
        val left = computeSubtreeRoot(hashes.subList(0, split))
        val right = computeSubtreeRoot(hashes.subList(split, hashes.size))
        return nodeHash(left, right)
    }

    fun generateInclusionProof(leaves: List<ByteArray>, index: Int): MerkleInclusionProof {
        require(index in leaves.indices) { "Leaf index $index out of range 0..${leaves.lastIndex}" }
        val hashedLeaves = leaves.map { leafHash(it) }
        val path = mutableListOf<ByteArray>()
        collectAuditPath(hashedLeaves, index, path)
        val root = computeSubtreeRoot(hashedLeaves)
        return MerkleInclusionProof(
            leafIndex = index,
            totalLeaves = leaves.size,
            leafHashHex = toHex(hashedLeaves[index]),
            rootHashHex = toHex(root),
            auditPathHex = path.map { toHex(it) },
        )
    }

    private fun collectAuditPath(hashes: List<ByteArray>, index: Int, out: MutableList<ByteArray>) {
        if (hashes.size <= 1) return
        val split = largestPowerOfTwoLessThan(hashes.size)
        if (index < split) {
            collectAuditPath(hashes.subList(0, split), index, out)
            out += computeSubtreeRoot(hashes.subList(split, hashes.size))
        } else {
            collectAuditPath(hashes.subList(split, hashes.size), index - split, out)
            out += computeSubtreeRoot(hashes.subList(0, split))
        }
    }

    fun verifyInclusionProof(leafData: ByteArray, proof: MerkleInclusionProof): Boolean {
        if (proof.totalLeaves <= 0 || proof.leafIndex !in 0 until proof.totalLeaves) return false
        val computedLeaf = leafHash(leafData)
        if (!toHex(computedLeaf).equals(proof.leafHashHex, ignoreCase = true)) return false
        val path = proof.auditPathHex.mapNotNull { fromHexOrNull(it) }
        if (path.size != proof.auditPathHex.size) return false

        var fn = proof.leafIndex
        var sn = proof.totalLeaves - 1
        var r = computedLeaf
        for (p in path) {
            if (sn == 0) return false
            if ((fn and 1) == 1 || fn == sn) {
                r = nodeHash(p, r)
                while ((fn and 1) == 0 && fn != 0) {
                    fn = fn ushr 1
                    sn = sn ushr 1
                }
            } else {
                r = nodeHash(r, p)
            }
            fn = fn ushr 1
            sn = sn ushr 1
        }
        return sn == 0 && toHex(r).equals(proof.rootHashHex, ignoreCase = true)
    }

    private fun largestPowerOfTwoLessThan(n: Int): Int {
        var k = 1
        while ((k shl 1) < n) {
            k = k shl 1
        }
        return k
    }

    fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun fromHexOrNull(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0 || clean.isEmpty()) return null
        return runCatching {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }
}

@Serializable
data class CodeWitnessPolicy(
    val policyMarkdown: String,
    val signedPolicySha256: String,
    val maxSingleTxStroops: Long = 250_000_000L, // 25.00 USDC
    val highValueThresholdStroops: Long = 50_000_000L, // 5.00 USDC -> requires 2/2 human co-approval
    val requireEvidenceReceipt: Boolean = true,
    val allowedDestinations: List<String> = emptyList(),
)

@Serializable
data class CodeWitnessPaymentProposal(
    val senderPublicKey: String,
    val destinationPublicKey: String,
    val amountStroops: Long,
    val evidenceSummary: String,
    val evidenceSha256: String,
    val humanCoApproved: Boolean = false,
    val escrowContractId: String = "",
    val milestoneIndex: Int? = null,
    val nonce: String = "",
)

@Serializable
data class GateCheckResult(
    val gateId: String, // G0..G5
    val name: String,
    val passed: Boolean,
    val detail: String,
)

@Serializable
data class CodeWitnessReceipt(
    val receiptId: String,
    val timestampMs: Long,
    val destination: String,
    val amountStroops: Long,
    val amountUsdcFormatted: String,
    val approved: Boolean,
    val blockedByGate: String? = null,
    val gates: List<GateCheckResult>,
    val merkleRootHex: String = "",
    val merkleRootBase64: String = "",
    val sep7VerifiedUri: String? = null,
    val evidenceSha256: String = "",
    val policySha256: String = "",
    val reservationId: String = "",
    val inclusionProof: MerkleInclusionProof? = null,
)

/**
 * Deterministic 6-Gate (`G0–G5`) fail-closed payment engine inspired by `marcell6449/Code-Witness`.
 * Every amount is represented in exact integer Stellar stroops (`1 USDC = 10,000,000 stroops`).
 */
class CodeWitnessPaymentGate(
    private val usdcIssuer: String = StellarTestnetClient.TESTNET_USDC_ISSUER,
) {
    private val reservationLock = Any()
    private val activeReservations = LinkedHashSet<String>()

    fun evaluate(
        policy: CodeWitnessPolicy,
        currentPolicyMarkdownOnDisk: String,
        proposal: CodeWitnessPaymentProposal,
        nowMs: Long = System.currentTimeMillis(),
    ): CodeWitnessReceipt {
        val gates = mutableListOf<GateCheckResult>()
        val actualPolicySha = Rfc6962MerkleTree.sha256Hex(currentPolicyMarkdownOnDisk)
        val formattedUsdc = formatStroopsAsUsdc(proposal.amountStroops)

        // G0 — Enforced Financial SKILL.md (bit-for-bit SHA-256 verification)
        val g0Ok = policy.signedPolicySha256.isNotBlank() &&
            actualPolicySha.equals(policy.signedPolicySha256.trim(), ignoreCase = true)
        gates += GateCheckResult(
            gateId = "G0",
            name = "Política financiera SKILL.md firmada",
            passed = g0Ok,
            detail = if (g0Ok) {
                "SHA-256 íntegro (${actualPolicySha.take(12)}…)"
            } else {
                "BLOQUEADO: SKILL.md alterado en disco (esperado ${policy.signedPolicySha256.take(12)}…, real ${actualPolicySha.take(12)}…)"
            },
        )
        if (!g0Ok) return blockedReceipt("G0", gates, proposal, formattedUsdc, actualPolicySha, nowMs)

        // G1 — Exact integer stroops bounds + 2/2 Human Co-Approval over high-value threshold
        val needs2of2 = proposal.amountStroops >= policy.highValueThresholdStroops
        val g1BoundsOk = proposal.amountStroops > 0L && proposal.amountStroops <= policy.maxSingleTxStroops
        val g1ApprovalOk = !needs2of2 || proposal.humanCoApproved
        val g1Ok = g1BoundsOk && g1ApprovalOk
        gates += GateCheckResult(
            gateId = "G1",
            name = "Límite en stroops y Co-Aprobación 2/2",
            passed = g1Ok,
            detail = when {
                !g1BoundsOk -> "BLOQUEADO: $formattedUsdc USDC (${proposal.amountStroops} stroops) fuera de límite máx. ${formatStroopsAsUsdc(policy.maxSingleTxStroops)} USDC."
                !g1ApprovalOk -> "ESPERANDO 2/2: monto >= ${formatStroopsAsUsdc(policy.highValueThresholdStroops)} USDC requiere co-aprobación humana explícita."
                needs2of2 -> "Co-aprobación humana 2/2 verificada para $formattedUsdc USDC."
                else -> "Liberación 1/1 permitida bajo umbral (${proposal.amountStroops} stroops)."
            },
        )
        if (!g1Ok) return blockedReceipt("G1", gates, proposal, formattedUsdc, actualPolicySha, nowMs)

        // G2 — Destination StrKey CRC-16, non-self check, allowlist
        val destClean = proposal.destinationPublicKey.trim()
        val senderClean = proposal.senderPublicKey.trim()
        val validDest = StellarAddressCodec.isValidPublicKey(destClean)
        val notSelf = senderClean.isBlank() || !destClean.equals(senderClean, ignoreCase = true)
        val inAllowlist = policy.allowedDestinations.isEmpty() ||
            policy.allowedDestinations.any { it.trim().equals(destClean, ignoreCase = true) }
        val g2Ok = validDest && notSelf && inAllowlist
        gates += GateCheckResult(
            gateId = "G2",
            name = "Validación destino Stellar (StrKey)",
            passed = g2Ok,
            detail = when {
                !validDest -> "BLOQUEADO: clave pública destino inválida (CRC-16/StrKey)."
                !notSelf -> "BLOQUEADO: destino idéntico a la cuenta emisora."
                !inAllowlist -> "BLOQUEADO: destino no figura en la lista blanca de la política firmada."
                else -> "Destino verificado (${destClean.take(6)}…${destClean.takeLast(4)})."
            },
        )
        if (!g2Ok) return blockedReceipt("G2", gates, proposal, formattedUsdc, actualPolicySha, nowMs)

        // G3 — Cryptographic Evidence Receipt (SHA-256 of invoice/OCR/proof)
        val evHex = proposal.evidenceSha256.trim().lowercase()
        val validEvidenceHash = Regex("^[0-9a-f]{64}$").matches(evHex)
        val g3Ok = !policy.requireEvidenceReceipt || (validEvidenceHash && proposal.evidenceSummary.isNotBlank())
        gates += GateCheckResult(
            gateId = "G3",
            name = "Recibo criptográfico de evidencia",
            passed = g3Ok,
            detail = if (g3Ok) {
                "Evidencia SHA-256 verificada (${evHex.take(12)}… · ${proposal.evidenceSummary.take(40)})."
            } else {
                "BLOQUEADO: falta evidencia auditable SHA-256 (factura, OCR o recibo firmado)."
            },
        )
        if (!g3Ok) return blockedReceipt("G3", gates, proposal, formattedUsdc, actualPolicySha, nowMs)

        // G4 — Atomic reservation & anti-double-spend lock
        val effectiveNonce = proposal.nonce.trim().ifBlank { "default" }
        val reservationCanonical = "$senderClean|$destClean|${proposal.amountStroops}|$evHex|$effectiveNonce"
        val reservationId = Rfc6962MerkleTree.sha256Hex(reservationCanonical)
        val reservedNow = synchronized(reservationLock) {
            activeReservations.add(reservationId)
        }
        gates += GateCheckResult(
            gateId = "G4",
            name = "Reserva atómica anti-doble-gasto",
            passed = reservedNow,
            detail = if (reservedNow) {
                "Reserva única bloqueada (${reservationId.take(12)}…)."
            } else {
                "BLOQUEADO: intento de doble liberación / replay detectado (${reservationId.take(12)}…)."
            },
        )
        if (!reservedNow) return blockedReceipt("G4", gates, proposal, formattedUsdc, actualPolicySha, nowMs)

        // G5 — Trustless Witness RFC 6962 Merkle Root + SEP-0007 MEMO_HASH binding
        val proposalCanonical = "dest=$destClean|stroops=${proposal.amountStroops}|escrow=${proposal.escrowContractId}|milestone=${proposal.milestoneIndex ?: -1}"
        val approvalCanonical = "co_approved=${proposal.humanCoApproved}|threshold=${policy.highValueThresholdStroops}|ts=$nowMs"
        val leaves = listOf(
            "G0:policy:$actualPolicySha".toByteArray(StandardCharsets.UTF_8),
            "G1G2:proposal:$proposalCanonical".toByteArray(StandardCharsets.UTF_8),
            "G3:evidence:$evHex".toByteArray(StandardCharsets.UTF_8),
            "G1:approval:$approvalCanonical".toByteArray(StandardCharsets.UTF_8),
            "G4:reservation:$reservationId".toByteArray(StandardCharsets.UTF_8),
        )
        val rootBytes = Rfc6962MerkleTree.computeRoot(leaves)
        val rootHex = Rfc6962MerkleTree.toHex(rootBytes)
        val rootBase64 = Base64.getEncoder().encodeToString(rootBytes)
        val evidenceProof = Rfc6962MerkleTree.generateInclusionProof(leaves, 2)
        val sep7Uri = StellarTestnetClient(usdcIssuer = usdcIssuer)
            .buildSep7WitnessPayUri(destClean, proposal.amountStroops, rootBase64)
            .getOrNull()

        gates += GateCheckResult(
            gateId = "G5",
            name = "Testigo Merkle RFC 6962 (MEMO_HASH)",
            passed = sep7Uri != null,
            detail = "Raíz Merkle anclada en SEP-7 MEMO_HASH (${rootHex.take(14)}…).",
        )

        return CodeWitnessReceipt(
            receiptId = "cw_${reservationId.take(10)}",
            timestampMs = nowMs,
            destination = destClean,
            amountStroops = proposal.amountStroops,
            amountUsdcFormatted = formattedUsdc,
            approved = sep7Uri != null,
            blockedByGate = if (sep7Uri == null) "G5" else null,
            gates = gates,
            merkleRootHex = rootHex,
            merkleRootBase64 = rootBase64,
            sep7VerifiedUri = sep7Uri,
            evidenceSha256 = evHex,
            policySha256 = actualPolicySha,
            reservationId = reservationId,
            inclusionProof = evidenceProof,
        )
    }

    fun clearReservationsForTesting() {
        synchronized(reservationLock) { activeReservations.clear() }
    }

    private fun blockedReceipt(
        gateId: String,
        gates: List<GateCheckResult>,
        proposal: CodeWitnessPaymentProposal,
        formattedUsdc: String,
        actualPolicySha: String,
        nowMs: Long,
    ): CodeWitnessReceipt = CodeWitnessReceipt(
        receiptId = "cw_blocked_${nowMs % 100000}",
        timestampMs = nowMs,
        destination = proposal.destinationPublicKey.trim(),
        amountStroops = proposal.amountStroops,
        amountUsdcFormatted = formattedUsdc,
        approved = false,
        blockedByGate = gateId,
        gates = gates,
        evidenceSha256 = proposal.evidenceSha256.trim(),
        policySha256 = actualPolicySha,
    )

    companion object {
        const val STROOPS_PER_USDC: Long = 10_000_000L

        fun usdcToStroops(amountUsdc: Double): Long {
            if (!amountUsdc.isFinite() || amountUsdc <= 0.0) return 0L
            return Math.round(amountUsdc * STROOPS_PER_USDC)
        }

        fun formatStroopsAsUsdc(stroops: Long): String {
            val safe = stroops.coerceAtLeast(0L)
            val whole = safe / STROOPS_PER_USDC
            val frac = (safe % STROOPS_PER_USDC) / 100_000L // 2 decimal places
            return "$whole.${"%02d".format(frac)}"
        }

        fun defaultFinancialSkillMarkdown(
            maxUsdc: Double = 25.0,
            highValueThresholdUsdc: Double = 5.0,
            network: String = "TESTNET",
        ): String = buildString {
            appendLine("# SKILL.md — Política Financiera Verificable (HandPilot × Code Witness)")
            appendLine()
            appendLine("- **Red autorizada:** Stellar $network (USDC oficial Circle Testnet)")
            appendLine("- **Límite máximo por transacción:** ${String.format(java.util.Locale.US, "%.2f", maxUsdc)} USDC")
            appendLine("- **Umbral co-aprobación humana 2/2:** ${String.format(java.util.Locale.US, "%.2f", highValueThresholdUsdc)} USDC")
            appendLine("- **Evidencia obligatoria:** SHA-256 de factura, recibo OCR o propuesta auditable (G3)")
            appendLine("- **Integridad:** Cualquier alteración de este archivo congela el pago en compuerta G0.")
            appendLine("- **Testigo:** Raíz Merkle RFC 6962 anclada en `MEMO_HASH` (G5).")
        }.trim()
    }
}

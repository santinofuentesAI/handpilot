package com.mobilebot.ecosystem

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CodeWitnessPaymentGateTest {

    private fun sampleKeys(): Pair<String, String> {
        val sender = StellarAddressCodec.generateKeypair().publicKey
        val dest = StellarAddressCodec.generateKeypair().publicKey
        return sender to dest
    }

    @Test
    fun `RFC 6962 Merkle tree computes valid inclusion proofs and rejects tampered leaves`() {
        val leaves = listOf(
            "G0:policy:abc".toByteArray(),
            "G1:proposal:123".toByteArray(),
            "G3:evidence:invoice_991".toByteArray(),
            "G1:approval:2of2".toByteArray(),
            "G4:reservation:lock_01".toByteArray(),
        )
        for (idx in leaves.indices) {
            val proof = Rfc6962MerkleTree.generateInclusionProof(leaves, idx)
            assertTrue(Rfc6962MerkleTree.verifyInclusionProof(leaves[idx], proof), "Proof failed for leaf $idx")
            assertFalse(Rfc6962MerkleTree.verifyInclusionProof("tampered-leaf".toByteArray(), proof))
        }
    }

    @Test
    fun `G0 through G5 pass end-to-end and anchor RFC 6962 Merkle root in SEP-7 MEMO_HASH`() {
        val (sender, dest) = sampleKeys()
        val policyMd = CodeWitnessPaymentGate.defaultFinancialSkillMarkdown(maxUsdc = 50.0, highValueThresholdUsdc = 10.0)
        val policy = CodeWitnessPolicy(
            policyMarkdown = policyMd,
            signedPolicySha256 = Rfc6962MerkleTree.sha256Hex(policyMd),
            maxSingleTxStroops = CodeWitnessPaymentGate.usdcToStroops(50.0),
            highValueThresholdStroops = CodeWitnessPaymentGate.usdcToStroops(10.0),
        )
        val evidenceHash = Rfc6962MerkleTree.sha256Hex("Factura #402 · Servicio hosting · 15.00 USDC")
        val gate = CodeWitnessPaymentGate()

        val receipt = gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = dest,
                amountStroops = CodeWitnessPaymentGate.usdcToStroops(15.0),
                evidenceSummary = "Factura #402",
                evidenceSha256 = evidenceHash,
                humanCoApproved = true,
                nonce = "tx-1",
            ),
        )

        assertTrue(receipt.approved, "Expected all gates G0-G5 to pass: ${receipt.gates}")
        assertEquals(6, receipt.gates.size)
        assertTrue(receipt.gates.all { it.passed })
        assertTrue(receipt.sep7VerifiedUri!!.contains("memo_type=MEMO_HASH"))
        assertTrue(receipt.sep7VerifiedUri!!.contains("amount=15.00"))
        assertNotNull(receipt.inclusionProof)
        assertTrue(
            Rfc6962MerkleTree.verifyInclusionProof(
                "G3:evidence:$evidenceHash".toByteArray(),
                receipt.inclusionProof!!,
            )
        )
    }

    @Test
    fun `G0 freezes payment immediately if a single character of SKILL_md is altered`() {
        val (sender, dest) = sampleKeys()
        val signedMd = CodeWitnessPaymentGate.defaultFinancialSkillMarkdown(maxUsdc = 25.0, highValueThresholdUsdc = 5.0)
        val tamperedMd = signedMd.replace("25.00 USDC", "2500.00 USDC")
        val policy = CodeWitnessPolicy(
            policyMarkdown = signedMd,
            signedPolicySha256 = Rfc6962MerkleTree.sha256Hex(signedMd),
        )
        val receipt = CodeWitnessPaymentGate().evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = tamperedMd,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = dest,
                amountStroops = CodeWitnessPaymentGate.usdcToStroops(2.0),
                evidenceSummary = "Test",
                evidenceSha256 = Rfc6962MerkleTree.sha256Hex("ok"),
            ),
        )
        assertFalse(receipt.approved)
        assertEquals("G0", receipt.blockedByGate)
    }

    @Test
    fun `G1 enforces 2-of-2 human co-approval above threshold and G4 blocks concurrent double-spend`() {
        val (sender, dest) = sampleKeys()
        val policyMd = CodeWitnessPaymentGate.defaultFinancialSkillMarkdown(maxUsdc = 50.0, highValueThresholdUsdc = 10.0)
        val policy = CodeWitnessPolicy(
            policyMarkdown = policyMd,
            signedPolicySha256 = Rfc6962MerkleTree.sha256Hex(policyMd),
            maxSingleTxStroops = CodeWitnessPaymentGate.usdcToStroops(50.0),
            highValueThresholdStroops = CodeWitnessPaymentGate.usdcToStroops(10.0),
        )
        val gate = CodeWitnessPaymentGate()
        val evHash = Rfc6962MerkleTree.sha256Hex("Recibo diseño UI")

        // High-value without human co-approval -> blocked at G1
        val blockedG1 = gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = dest,
                amountStroops = CodeWitnessPaymentGate.usdcToStroops(12.50),
                evidenceSummary = "Diseño UI",
                evidenceSha256 = evHash,
                humanCoApproved = false,
                nonce = "n-42",
            ),
        )
        assertFalse(blockedG1.approved)
        assertEquals("G1", blockedG1.blockedByGate)

        // Approved with 2/2 human co-approval -> passes once
        val ok = gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = dest,
                amountStroops = CodeWitnessPaymentGate.usdcToStroops(12.50),
                evidenceSummary = "Diseño UI",
                evidenceSha256 = evHash,
                humanCoApproved = true,
                nonce = "n-42",
            ),
        )
        assertTrue(ok.approved)

        // Exact replay -> blocked at G4 (anti-double-spend)
        val replay = gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = dest,
                amountStroops = CodeWitnessPaymentGate.usdcToStroops(12.50),
                evidenceSummary = "Diseño UI",
                evidenceSha256 = evHash,
                humanCoApproved = true,
                nonce = "n-42",
            ),
        )
        assertFalse(replay.approved)
        assertEquals("G4", replay.blockedByGate)
    }

    @Test
    fun `G2 blocks invalid or self-transfer address and G3 blocks missing evidence hash`() {
        val (sender, dest) = sampleKeys()
        val policyMd = CodeWitnessPaymentGate.defaultFinancialSkillMarkdown()
        val policy = CodeWitnessPolicy(
            policyMarkdown = policyMd,
            signedPolicySha256 = Rfc6962MerkleTree.sha256Hex(policyMd),
        )
        val gate = CodeWitnessPaymentGate()

        val selfTransfer = gate.evaluate(
            policy, policyMd,
            CodeWitnessPaymentProposal(sender, sender, CodeWitnessPaymentGate.usdcToStroops(1.0), "Self", Rfc6962MerkleTree.sha256Hex("x")),
        )
        assertEquals("G2", selfTransfer.blockedByGate)

        val missingEvidence = gate.evaluate(
            policy, policyMd,
            CodeWitnessPaymentProposal(sender, dest, CodeWitnessPaymentGate.usdcToStroops(1.0), "", "not-a-sha256"),
        )
        assertEquals("G3", missingEvidence.blockedByGate)
    }
}

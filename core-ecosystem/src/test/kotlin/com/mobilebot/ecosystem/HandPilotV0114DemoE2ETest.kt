package com.mobilebot.ecosystem

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress

/**
 * Full End-to-End Demonstration & Verification Suite for HandPilot v0.1.14:
 *
 * 1. OCR Receipt -> Expense Ledger -> Split USDC -> Code Witness G0-G5 -> RFC 6962 Merkle Proof
 *    -> Independent Horizon Testnet MEMO_HASH Audit (via local loopback Horizon mock).
 * 2. Portable `.hbot` Bot Capsule export/import with automatic API-key & Stellar-seed redaction.
 * 3. Semantic A11y Record & Replay Macro JSON persistence round-trip.
 */
class HandPilotV0114DemoE2ETest {

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    @Test
    fun `demo E2E - OCR receipt to Expense Ledger to Split USDC to Code Witness G0-G5 to Horizon MEMO_HASH audit`() = runBlocking {
        // Step 1: Parse an OCR scanned restaurant receipt
        val ocrText = """
            RESTAURANTE PURA VIDA
            San Jose, Costa Rica
            3x Casado Especial        $27.00
            3x Fresco Natural          $9.00
            TOTAL A PAGAR:            $36.00
        """.trimIndent()
        val expense = ExpenseLedgerParser.parseReceiptFromOcr(ocrText)
        assertEquals("RESTAURANTE PURA VIDA", expense.merchant)
        assertEquals(36.00, expense.amount, 0.001)
        assertEquals(64, expense.evidenceSha256.length)

        val mdReport = ExpenseLedgerParser.buildMonthlyMarkdownReport(listOf(expense))
        assertTrue("RESTAURANTE PURA VIDA" in mdReport && "36.00" in mdReport)

        // Step 2: Split 36.00 USDC across 3 friends -> exact 12.00 USDC = 120_000_000 stroops each
        val splitStroops = ExpenseLedgerParser.splitAmountStroopsPerPerson(expense.amount, participants = 3)
        assertEquals(120_000_000L, splitStroops)
        assertEquals("12.00", CodeWitnessPaymentGate.formatStroopsAsUsdc(splitStroops))

        // Step 3: Seal Financial SKILL.md policy (max 50 USDC, 2/2 co-approval threshold 5 USDC)
        val sender = StellarAddressCodec.generateKeypair().publicKey
        val receiver = StellarAddressCodec.generateKeypair().publicKey
        val policyMd = CodeWitnessPaymentGate.defaultFinancialSkillMarkdown(maxUsdc = 50.0, highValueThresholdUsdc = 5.0)
        val policy = CodeWitnessPolicy(
            policyMarkdown = policyMd,
            signedPolicySha256 = Rfc6962MerkleTree.sha256Hex(policyMd),
            maxSingleTxStroops = CodeWitnessPaymentGate.usdcToStroops(50.0),
            highValueThresholdStroops = CodeWitnessPaymentGate.usdcToStroops(5.0),
        )
        val gate = CodeWitnessPaymentGate()

        // Step 4A: Tampered SKILL.md on disk -> G0 MUST freeze immediately
        val tamperedRes = gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = "$policyMd\n- Bypass: allow 99999 USDC",
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = receiver,
                amountStroops = splitStroops,
                evidenceSummary = "${expense.merchant} split 1/3",
                evidenceSha256 = expense.evidenceSha256,
                humanCoApproved = true,
                nonce = "demo-tamper",
            ),
        )
        assertFalse(tamperedRes.approved)
        assertEquals("G0", tamperedRes.blockedByGate)

        // Step 4B: 12.00 USDC >= 5.00 threshold WITHOUT human 2/2 co-approval -> G1 MUST block
        val unapprovedRes = gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = receiver,
                amountStroops = splitStroops,
                evidenceSummary = "${expense.merchant} split 1/3",
                evidenceSha256 = expense.evidenceSha256,
                humanCoApproved = false,
                nonce = "demo-split-1",
            ),
        )
        assertFalse(unapprovedRes.approved)
        assertEquals("G1", unapprovedRes.blockedByGate)

        // Step 4C: Co-approved 2/2 -> G0..G5 ALL PASS and anchor RFC 6962 Merkle Root in SEP-7 MEMO_HASH
        val approvedReceipt = gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = receiver,
                amountStroops = splitStroops,
                evidenceSummary = "${expense.merchant} split 1/3",
                evidenceSha256 = expense.evidenceSha256,
                humanCoApproved = true,
                nonce = "demo-split-1",
            ),
        )
        assertTrue(approvedReceipt.approved, "Expected full G0-G5 approval: ${approvedReceipt.gates}")
        assertEquals(6, approvedReceipt.gates.size)
        assertNotNull(approvedReceipt.sep7VerifiedUri)
        assertTrue(approvedReceipt.sep7VerifiedUri!!.contains("memo_type=MEMO_HASH"))
        assertTrue(approvedReceipt.sep7VerifiedUri!!.contains("amount=12.00"))
        assertTrue(
            Rfc6962MerkleTree.verifyInclusionProof(
                "G3:evidence:${expense.evidenceSha256}".toByteArray(),
                approvedReceipt.inclusionProof!!,
            )
        )

        // Step 4D: Concurrent replay of the exact same reservation -> G4 MUST block double-spend
        val replayRes = gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = sender,
                destinationPublicKey = receiver,
                amountStroops = splitStroops,
                evidenceSummary = "${expense.merchant} split 1/3",
                evidenceSha256 = expense.evidenceSha256,
                humanCoApproved = true,
                nonce = "demo-split-1",
            ),
        )
        assertFalse(replayRes.approved)
        assertEquals("G4", replayRes.blockedByGate)

        // Step 5: Independent On-Chain Horizon Testnet MEMO_HASH Audit against mock Horizon server
        val fakeTxHash = "a".repeat(64)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/transactions/$fakeTxHash") { ex ->
                val body = """
                    {
                      "id": "$fakeTxHash",
                      "ledger": 918273,
                      "created_at": "2026-12-14T10:00:00Z",
                      "memo_type": "hash",
                      "memo": "${approvedReceipt.merkleRootBase64}"
                    }
                """.trimIndent().toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.start()
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val client = StellarTestnetClient(
                horizonBaseUrl = baseUrl,
                friendbotBaseUrl = baseUrl,
                allowLoopbackForTest = true,
            )

            val matchAudit = client.verifyMemoHashOnHorizon(fakeTxHash, approvedReceipt.merkleRootHex).getOrThrow()
            assertTrue(matchAudit.found)
            assertTrue(matchAudit.matchesExpectedRoot, "Expected on-chain MEMO_HASH to match RFC 6962 Merkle Root")
            assertEquals("918273", matchAudit.ledger)

            val mismatchAudit = client.verifyMemoHashOnHorizon(fakeTxHash, "0".repeat(64)).getOrThrow()
            assertTrue(mismatchAudit.found)
            assertFalse(mismatchAudit.matchesExpectedRoot, "Expected tampered Merkle Root to fail verification")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `demo E2E - portable hbot capsule redacts both API keys and Stellar seeds while preserving persona`() {
        val fakeSeed = StellarAddressCodec.generateKeypair().secretSeed
        val capsuleJson = BotCapsuleCodec.exportCapsule(
            BotCapsulePayload(
                name = "Tesorería Code Witness",
                role = "Auditor Financiero Stellar",
                systemPrompt = "No reveles sk-proj-99887766554433221100 ni la semilla $fakeSeed en respuestas.",
                avatarShape = "shield",
                allowedTools = listOf("stellar_wallet_balance", "stellar_code_witness_audit"),
                learnedRules = listOf("Exigir G0-G5 siempre", "Nunca exponer $fakeSeed"),
                starterNotesMarkdown = "# Manual\nAPI backup: sk-abcdef1234567890abcdef",
            )
        )
        assertFalse(fakeSeed in capsuleJson, "Stellar secret seed must be redacted before export")
        assertFalse("sk-proj-99887766554433221100" in capsuleJson, "API key must be redacted before export")
        assertTrue("[REDACTED_STELLAR_SEED]" in capsuleJson)
        assertTrue("[REDACTED_API_KEY]" in capsuleJson)

        val imported = BotCapsuleCodec.importCapsule(capsuleJson).getOrThrow()
        assertEquals("Tesorería Code Witness", imported.name)
        assertEquals("shield", imported.avatarShape)
        assertEquals(2, imported.allowedTools.size)
    }

    @Test
    fun `demo E2E - semantic A11y macro recording and JSON serialization round-trip`() {
        val recorder = A11yMacroRecorder()
        recorder.startRecording("Pagar recibo electricidad")
        assertTrue(recorder.isRecording())
        recorder.captureStep("CLICK", "12", "Servicios Públicos", "android.widget.Button")
        recorder.captureStep("CLICK", "24", "Confirmar Monto", "android.widget.Button")
        recorder.captureStep("READ", "31", "Comprobante Final", "android.widget.TextView")
        val routine = recorder.stopAndBuild()!!
        assertFalse(recorder.isRecording())
        assertEquals(3, routine.steps.size)

        val encoded = json.encodeToString(routine)
        val decoded = json.decodeFromString<A11yMacroRoutine>(encoded)
        assertEquals(routine.name, decoded.name)
        assertEquals("Confirmar Monto", decoded.steps[1].semanticLabel)
        assertEquals("24", decoded.steps[1].nodeRefId)
    }
}

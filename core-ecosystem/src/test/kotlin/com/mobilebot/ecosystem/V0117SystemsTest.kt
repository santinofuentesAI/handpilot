package com.mobilebot.ecosystem

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V0117SystemsTest {

    @Test
    fun `Pulso Matutino pauses on low unplugged battery or thermal hot and runs safely when healthy`() {
        val lowBat = MorningPulseEngine.buildPulse(
            MorningPulseSnapshotInput(
                batteryPercent = 18,
                isCharging = false,
                thermalHot = false,
                calendarEventsCount = 2,
            ),
        )
        assertFalse(lowBat.executedSafely)
        assertTrue(lowBat.skippedReason.orEmpty().contains("batería baja", ignoreCase = true))

        val hot = MorningPulseEngine.buildPulse(
            MorningPulseSnapshotInput(
                batteryPercent = 90,
                isCharging = true,
                thermalHot = true,
                calendarEventsCount = 2,
            ),
        )
        assertFalse(hot.executedSafely)
        assertTrue(hot.skippedReason.orEmpty().contains("térmica", ignoreCase = true))

        val healthy = MorningPulseEngine.buildPulse(
            MorningPulseSnapshotInput(
                batteryPercent = 20,
                isCharging = true,
                thermalHot = false,
                calendarEventsCount = 3,
                calendarSummary = "Daily 09:00, Demo 14:00",
                activeHabitStreaks = 2,
                unreadNotificationsCount = 4,
                ocrExpensesCount = 2,
                ocrExpensesTotal = 34.50,
                codeWitnessG0Intact = true,
            ),
        )
        assertTrue(healthy.executedSafely)
        assertTrue(healthy.readOnlyEnforced)
        assertTrue(healthy.bullets.any { it.contains("3 evento(s)") })
        assertTrue(healthy.bullets.any { it.contains("34.50") })
        assertTrue(healthy.bullets.any { it.contains("íntegra ✓") })

        val tamperedG0 = MorningPulseEngine.buildPulse(
            MorningPulseSnapshotInput(
                batteryPercent = 85,
                isCharging = false,
                thermalHot = false,
                calendarEventsCount = 0,
                codeWitnessG0Intact = false,
            ),
        )
        assertTrue(tamperedG0.executedSafely)
        assertTrue(tamperedG0.bullets.any { it.contains("ALERTA Code Witness (G0)") })
    }

    @Test
    fun `Peaje Autonomo 402 parses JSON and headers and enforces Code Witness G0-G5`() {
        val sender = StellarAddressCodec.generateKeypair().publicKey
        val dest = StellarAddressCodec.generateKeypair().publicKey
        val sampleJson = AutonomousToll402Engine.buildSampleChallengeJson(dest)
        val parsedJson = AutonomousToll402Engine.parseChallenge(sampleJson).getOrThrow()
        assertEquals(dest, parsedJson.destinationPublicKey)
        assertEquals(0.50, parsedJson.amountUsdc, 0.0001)

        val header = """X-Payment-Required: destination="$dest", amount_usdc="12.50", resource="https://api.weather.pro/forecast", invoice_id="inv_hdr_01""""
        val parsedHeader = AutonomousToll402Engine.parseChallenge(header).getOrThrow()
        assertEquals(dest, parsedHeader.destinationPublicKey)
        assertEquals(12.50, parsedHeader.amountUsdc, 0.0001)
        assertEquals("inv_hdr_01", parsedHeader.invoiceId)

        val policyMd = CodeWitnessPaymentGate.defaultFinancialSkillMarkdown(maxUsdc = 50.0, highValueThresholdUsdc = 10.0)
        val policy = CodeWitnessPolicy(
            policyMarkdown = policyMd,
            signedPolicySha256 = Rfc6962MerkleTree.sha256Hex(policyMd),
            maxSingleTxStroops = CodeWitnessPaymentGate.usdcToStroops(50.0),
            highValueThresholdStroops = CodeWitnessPaymentGate.usdcToStroops(10.0),
        )
        val gate = CodeWitnessPaymentGate()

        // High-value 402 (12.50 USDC > 10.00 threshold) without human co-approval must fail G1
        val blockedG1 = AutonomousToll402Engine.evaluateChallenge(
            gate = gate,
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            senderPublicKey = sender,
            challenge = parsedHeader,
            humanCoApproved = false,
        )
        assertFalse(blockedG1.approved)
        assertTrue(blockedG1.gates.any { it.gateId == "G1" && !it.passed })

        // Tampered policy markdown on disk must freeze at G0
        val blockedG0 = AutonomousToll402Engine.evaluateChallenge(
            gate = gate,
            policy = policy,
            currentPolicyMarkdownOnDisk = "$policyMd\n<!-- tampered -->",
            senderPublicKey = sender,
            challenge = parsedJson,
            humanCoApproved = true,
        )
        assertFalse(blockedG0.approved)
        assertTrue(blockedG0.gates.any { it.gateId == "G0" && !it.passed })

        // Valid 402 with intact policy & co-approval passes all 6 gates G0-G5 with Merkle MEMO_HASH
        val approved = AutonomousToll402Engine.evaluateChallenge(
            gate = gate,
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            senderPublicKey = sender,
            challenge = parsedHeader,
            humanCoApproved = true,
        )
        assertTrue(approved.approved, "Expected G0-G5 approval: ${approved.gates}")
        assertNotNull(approved.merkleRootHex)
        assertEquals(64, approved.merkleRootHex!!.length)
        assertTrue(approved.sep7VerifiedUri.orEmpty().contains("memo_type=MEMO_HASH"))

        // Replay of the exact same invoice_id must be blocked by G4
        val replayed = AutonomousToll402Engine.evaluateChallenge(
            gate = gate,
            policy = policy,
            currentPolicyMarkdownOnDisk = policyMd,
            senderPublicKey = sender,
            challenge = parsedHeader,
            humanCoApproved = true,
        )
        assertFalse(replayed.approved)
        assertTrue(replayed.gates.any { it.gateId == "G4" && !it.passed })
    }
}

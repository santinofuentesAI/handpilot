package com.mobilebot.security

import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BiometricApprovalGateTest {

    @Test
    fun `blocks high-risk approval without biometric or when argHash mismatches`() = runTest {
        val audit = AuditTrail()
        val broker = ApprovalBroker(audit)
        val gate = BiometricApprovalGate(broker)

        val req1 = ApprovalRequest(
            id = "req-bio-1",
            botId = "b1",
            botName = "HandPilot",
            toolName = "send_whatsapp",
            category = ToolCategory.EXTERNAL_SEND,
            summary = "Send message to Carla",
            argumentsPreview = "to=Carla msg=Nos vemos a las 7",
            taint = TaintOrigin.TRUSTED_USER,
        )
        val challenge1 = gate.createChallenge(req1)
        val deferred1 = async { broker.requestApproval(req1) }
        testScheduler.advanceUntilIdle()

        // Attempt approval without biometric -> must deny
        val statusNoBio = gate.submitDecision(
            challenge = challenge1,
            resolution = ApprovalResolution.APPROVED_ONCE,
            biometricSucceeded = false,
        )
        assertEquals(BiometricGateStatus.DENIED_MISSING_BIOMETRIC, statusNoBio)
        assertEquals(ApprovalResolution.DENIED, deferred1.await())

        // Attempt with mismatched argHash (TOCTOU attack) -> must deny
        val req2 = req1.copy(id = "req-bio-2")
        val challenge2 = gate.createChallenge(req2)
        val deferred2 = async { broker.requestApproval(req2) }
        testScheduler.advanceUntilIdle()

        val statusSwap = gate.submitDecision(
            challenge = challenge2,
            resolution = ApprovalResolution.APPROVED_ONCE,
            biometricSucceeded = true,
            presentedArgHash = "deadbeef",
        )
        assertEquals(BiometricGateStatus.DENIED_ARG_MISMATCH, statusSwap)
        assertEquals(ApprovalResolution.DENIED, deferred2.await())

        // Valid biometric + matching argHash -> must approve and record biometricVerified=true
        val req3 = req1.copy(id = "req-bio-3")
        val challenge3 = gate.createChallenge(req3)
        val deferred3 = async { broker.requestApproval(req3) }
        testScheduler.advanceUntilIdle()

        val statusOk = gate.submitDecision(
            challenge = challenge3,
            resolution = ApprovalResolution.APPROVED_ONCE,
            biometricSucceeded = true,
        )
        assertEquals(BiometricGateStatus.APPROVED, statusOk)
        assertEquals(ApprovalResolution.APPROVED_ONCE, deferred3.await())
        assertTrue(audit.entries.value.last().biometricVerified)
    }
}

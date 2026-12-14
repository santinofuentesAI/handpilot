package com.mobilebot.agent

import com.mobilebot.runtime.CpuCapabilities
import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.HardwareProbe
import com.mobilebot.runtime.MemorySnapshot
import com.mobilebot.runtime.ThermalStatus
import com.mobilebot.security.ApprovalBroker
import com.mobilebot.security.AuditTrail
import com.mobilebot.security.PolicyEngine
import com.mobilebot.selfimprove.FailureJournal
import com.mobilebot.selfimprove.IdleReflectionEngine
import com.mobilebot.selfimprove.InstinctStore
import com.mobilebot.selfimprove.ModelCalibrator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Integration tests verifying v0.1.14 Critical Council (2x Epistemic Verification) mode
 * and ensuring it records audit steps in Pensamiento, corrects flawed drafts, and stays off by default.
 */
class CriticalCouncilAndV14IntegrationTest {

    private fun testProfiler(): DeviceProfiler = DeviceProfiler(
        object : HardwareProbe {
            override fun readMemorySnapshot() = MemorySnapshot(6144L, 3200L)
            override fun readCpuCapabilities() = CpuCapabilities(8, true, true, true, false)
            override fun readThermalStatus() = ThermalStatus.NONE
            override fun readBatteryPercent() = 85
            override fun isCharging() = true
        }
    )

    private fun buildOrchestrator(backend: LlmBackend): AgentOrchestrator {
        val policy = PolicyEngine()
        val audit = AuditTrail()
        val fail = FailureJournal()
        val inst = InstinctStore(policy)
        return AgentOrchestrator(
            router = HybridBrainRouter(backend, backend, testProfiler(), ModelCalibrator()),
            toolFilter = ToolFilter(),
            policyEngine = policy,
            approvalBroker = ApprovalBroker(audit),
            auditTrail = audit,
            instinctStore = inst,
            reflectionEngine = IdleReflectionEngine(fail, inst) { emptyList() },
            failureJournal = fail,
            calibrator = ModelCalibrator(),
            tools = emptyList(),
        )
    }

    @Test
    fun `Critical Council 2x mode catches a flawed draft and replaces it with verified correction`() = runTest {
        var calls = 0
        val correctingBackend = object : LlmBackend {
            override val backendName = "council_correct_mock"
            override fun streamCompletion(request: LlmRequest, config: BotBrainConfig): Flow<LlmStreamEvent> {
                calls++
                val text = if (calls == 1) {
                    "La velocidad de la luz es aproximadamente 300 kilómetros por hora en el vacío espacial."
                } else {
                    "CORRECCION: La velocidad de la luz en el vacío es aproximadamente 299,792 kilómetros por segundo (no por hora)."
                }
                return flowOf(
                    LlmStreamEvent.TokenDelta(text),
                    LlmStreamEvent.Completed(text, null, 30.0, backendName),
                )
            }
        }
        val orchestrator = buildOrchestrator(correctingBackend)
        val bot = BotProfile(
            id = "council_bot",
            name = "HandPilot",
            role = "Verificador",
            systemPrompt = "Responde con precisión.",
            brainConfig = BotBrainConfig(
                mode = BrainMode.LOCAL_ONLY,
                localModelId = "qwen3-0.6b-q4km",
                criticalCouncilMode = true,
            ),
        )

        val res = orchestrator.runTurn("thr_council_1", bot, "Explica brevemente cual es la velocidad de la luz en el vacio").getOrThrow()
        assertEquals(2, calls, "Critical Council must execute 2 passes (draft + skeptical judge)")
        assertTrue("299,792" in res.content, "Final reply must adopt the Judge's correction: ${res.content}")
        assertFalse("por hora" in res.content.substringBefore("(no por hora)"))
        assertTrue(res.executionSteps.any { it.title == "Consejo Crítico (Doble Verificación)" })
    }

    @Test
    fun `Critical Council 2x preserves valid answer on CONSENSUS_OK and stays disabled when flag is false`() = runTest {
        var calls = 0
        val consensusBackend = object : LlmBackend {
            override val backendName = "council_consensus_mock"
            override fun streamCompletion(request: LlmRequest, config: BotBrainConfig): Flow<LlmStreamEvent> {
                calls++
                val text = if (calls == 1) {
                    "HTTPS cifra la comunicación entre tu navegador y el servidor usando TLS para proteger tus datos."
                } else {
                    "CONSENSUS_OK: La explicación de HTTPS y TLS es precisa y clara."
                }
                return flowOf(
                    LlmStreamEvent.TokenDelta(text),
                    LlmStreamEvent.Completed(text, null, 28.0, backendName),
                )
            }
        }
        val orchestrator = buildOrchestrator(consensusBackend)
        val botOn = BotProfile(
            id = "council_on",
            name = "HandPilot",
            role = "Verificador",
            systemPrompt = "Responde claro.",
            brainConfig = BotBrainConfig(mode = BrainMode.LOCAL_ONLY, criticalCouncilMode = true),
        )
        val resOn = orchestrator.runTurn("thr_council_2", botOn, "Diferencia clave de HTTPS frente a HTTP").getOrThrow()
        assertEquals(2, calls)
        assertTrue("TLS" in resOn.content)
        assertTrue(resOn.executionSteps.any { it.title == "Consejo Crítico (Doble Verificación)" && "CONSENSUS_OK" in it.detail })

        calls = 0
        val botOff = botOn.copy(brainConfig = botOn.brainConfig.copy(criticalCouncilMode = false))
        val resOff = orchestrator.runTurn("thr_council_3", botOff, "Diferencia clave de HTTPS frente a HTTP").getOrThrow()
        assertEquals(1, calls, "When criticalCouncilMode is false, only 1 pass should run")
        assertTrue(resOff.executionSteps.none { it.title == "Consejo Crítico (Doble Verificación)" })
    }
}

package com.mobilebot.ecosystem

import com.mobilebot.agent.AgentOrchestrator
import com.mobilebot.agent.BotBrainConfig
import com.mobilebot.agent.BotProfile
import com.mobilebot.agent.BrainMode
import com.mobilebot.agent.HybridBrainRouter
import com.mobilebot.agent.LlmBackend
import com.mobilebot.agent.LlmRequest
import com.mobilebot.agent.LlmStreamEvent
import com.mobilebot.agent.StarterLocalAssistant
import com.mobilebot.agent.ToolCallParser
import com.mobilebot.agent.ToolFilter
import com.mobilebot.runtime.CpuCapabilities
import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.HardwareProbe
import com.mobilebot.runtime.MemorySnapshot
import com.mobilebot.runtime.ThermalStatus
import com.mobilebot.sandbox.EmbeddedShellEngine
import com.mobilebot.sandbox.SandboxToolRegistry
import com.mobilebot.sandbox.SandboxedJsRunner
import com.mobilebot.sandbox.WorkspaceManager
import com.mobilebot.security.ApprovalBroker
import com.mobilebot.security.AuditTrail
import com.mobilebot.security.PolicyEngine
import com.mobilebot.selfimprove.FailureJournal
import com.mobilebot.selfimprove.IdleReflectionEngine
import com.mobilebot.selfimprove.InstinctStore
import com.mobilebot.selfimprove.ModelCalibrator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.createTempDirectory

class CodeCalcEndToEndTest {

    private fun buildRealOrchestrator(): Pair<AgentOrchestrator, () -> Unit> {
        val tmpDir = createTempDirectory("mobilebot-calc-e2e").toFile()
        val workspace = WorkspaceManager(tmpDir)
        val jsRunner = SandboxedJsRunner(workspace, timeoutMs = 3_000L)
        val shell = EmbeddedShellEngine(workspace, quickJsRunner = jsRunner)
        val tools = SandboxToolRegistry.buildTools(workspace, shell)

        val starterBackend = object : LlmBackend {
            override val backendName: String = "starter-local"
            override fun streamCompletion(request: LlmRequest, config: BotBrainConfig): Flow<LlmStreamEvent> = flow {
                val prompt = buildString {
                    for (m in request.messages) {
                        append("<|im_start|>${m.role}\n${m.content}")
                        if (m.role == "system" && request.tools.isNotEmpty()) {
                            append("\n")
                            request.tools.forEach { t -> append("- ${t.name}: ${t.description}\n") }
                        }
                        append("\n<|im_end|>\n")
                    }
                }
                val reply = StarterLocalAssistant.generateReply(prompt)
                emit(LlmStreamEvent.Completed(reply, ToolCallParser.extract(reply), tokensPerSec = 99.0, usedBackend = backendName))
            }
        }

        val profiler = DeviceProfiler(
            object : HardwareProbe {
                override fun readMemorySnapshot() = MemorySnapshot(4096L, 2100L)
                override fun readCpuCapabilities() = CpuCapabilities(8, true, false, true, false)
                override fun readThermalStatus() = ThermalStatus.NONE
                override fun readBatteryPercent() = 85
                override fun isCharging() = false
            }
        )
        val calibrator = ModelCalibrator()
        val audit = AuditTrail()
        val policy = PolicyEngine()
        val journal = FailureJournal()
        val instincts = InstinctStore(policy)
        val reflection = IdleReflectionEngine(journal, instincts) { emptyList() }

        val orchestrator = AgentOrchestrator(
            router = HybridBrainRouter(starterBackend, starterBackend, profiler, calibrator),
            toolFilter = ToolFilter(),
            policyEngine = policy,
            approvalBroker = ApprovalBroker(audit),
            auditTrail = audit,
            instinctStore = instincts,
            reflectionEngine = reflection,
            failureJournal = journal,
            calibrator = calibrator,
            tools = tools,
        )
        return orchestrator to { tmpDir.deleteRecursively() }
    }

    @Test
    fun `executes real JS code via code_calc and records PLAN - CODE - RESULT steps for everyday tasks`() = runTest {
        val (orch, cleanup) = buildRealOrchestrator()
        val bot = BotProfile(
            id = "mobile_bot",
            name = "MobileBot",
            role = "Asistente",
            systemPrompt = "Eres MobileBot.",
            brainConfig = BotBrainConfig(mode = BrainMode.LOCAL_ONLY),
        )
        try {
            suspend fun runAndAssertCode(prompt: String, expectedFragment: String) {
                val msg = orch.runTurn("t1", bot, prompt).getOrThrow()
                assertTrue(
                    msg.content.contains(expectedFragment),
                    "Prompt '$prompt' expected '$expectedFragment' in output:\n${msg.content}",
                )
                assertEquals(3, msg.executionSteps.size, "Expected exact 3 steps (PLAN/CODE/RESULT) with zero loops for '$prompt', got ${msg.executionSteps}")
                assertEquals("PLAN", msg.executionSteps.first().kind)
                assertTrue(msg.executionSteps.any { it.kind == "CODE" && it.status == "DONE" })
                assertEquals("RESULT", msg.executionSteps.last().kind)
            }

            // 0. Exact percentage calculation (user-reported regression check)
            runAndAssertCode("calcula 20% de 450", "90")

            // 1. Restaurant bill split with tip
            runAndAssertCode("dividir 1200 entre 4 personas con 10% propina", "330")
            // 2. Tax / IVA calculation (add & strip)
            runAndAssertCode("iva 16% de 1000", "1160")
            runAndAssertCode("quitar 16% iva de 1160", "1000")
            // 3. Rule of 3
            runAndAssertCode("si 5 cuestan 120 cuánto cuestan 8", "192")
            // 4. Loan monthly payment simulation
            runAndAssertCode("préstamo 12000 a 12 meses con 12%", "1066.19")
            // 5. BMI health check
            runAndAssertCode("imc 72 kg 1.75 m", "23.5")
            // 6. Primality verification (prime & composite)
            runAndAssertCode("verifica si 97 es primo", "SÍ es un número primo")
            runAndAssertCode("verifica si 91 es primo", "divisible entre 7")
            // 7. JSON syntax & key verification
            runAndAssertCode("""verifica json: {"ok": true, "items": [1,2,3]}""", "JSON VÁLIDO")
            runAndAssertCode("""verifica json: {malo: }""", "JSON INVÁLIDO")
            // 8. Spanish natural arithmetic words
            runAndAssertCode("cuánto es 15 por 8 más 40", "160")
            // 9. Statistics (average, median, min/max)
            runAndAssertCode("promedio de 10, 20, 30, 40", "Promedio: 25")
            // 10. Pure read-only sandbox security check: `fs` MUST be undefined inside code_calc!
            runAndAssertCode("js: typeof fs", "undefined")
        } finally {
            cleanup()
        }
    }
}

package com.mobilebot.agent

import com.mobilebot.runtime.CpuCapabilities
import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.HardwareProbe
import com.mobilebot.runtime.HeavySlotType
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.MemorySnapshot
import com.mobilebot.runtime.ModelSlotOrchestrator
import com.mobilebot.runtime.NativeModelHandle
import com.mobilebot.runtime.NativeModelLoader
import com.mobilebot.runtime.RuntimeConstraints
import com.mobilebot.runtime.ThermalStatus
import com.mobilebot.security.ApprovalBroker
import com.mobilebot.security.ApprovalResolution
import com.mobilebot.security.AuditTrail
import com.mobilebot.security.PolicyEngine
import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import com.mobilebot.selfimprove.DistilledInsight
import com.mobilebot.selfimprove.FailureJournal
import com.mobilebot.selfimprove.IdleReflectionEngine
import com.mobilebot.selfimprove.InstinctStore
import com.mobilebot.selfimprove.ModelCalibrator
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class CoreAgentTest {

    private fun testProfiler(): DeviceProfiler = DeviceProfiler(
        object : HardwareProbe {
            override fun readMemorySnapshot() = MemorySnapshot(4096L, 2100L)
            override fun readCpuCapabilities() = CpuCapabilities(8, true, false, true, false)
            override fun readThermalStatus() = ThermalStatus.NONE
            override fun readBatteryPercent() = 85
            override fun isCharging() = false
        }
    )

    private fun sampleTools(): List<AgentTool> {
        val schema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") { put("type", "string") }
            }
        }
        return listOf(
            object : AgentTool {
                override val spec = AgentToolSpec("web_search", "Buscar en internet", ToolCategory.WEB_NAVIGATE, schema, listOf("buscar", "web", "noticias"), TaintOrigin.UNTRUSTED_WEB)
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("web_search", true, "Resultado para ${args["query"]?.jsonPrimitive?.content}", TaintOrigin.UNTRUSTED_WEB)
            },
            object : AgentTool {
                override val spec = AgentToolSpec("run_shell", "Ejecutar comando terminal", ToolCategory.SHELL_EXEC, schema, listOf("terminal", "shell", "bash"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("run_shell", true, "ok: executed")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("generate_image", "Generar imagen local", ToolCategory.WORKSPACE_WRITE, schema, listOf("imagen", "dibujar", "foto"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("generate_image", true, "Guardada", artifactsProduced = listOf("/workspace/out.png"))
            },
        )
    }

    @Test
    fun `ToolFilter narrows tools and GbnfSchemaGenerator produces valid grammar`() {
        val tools = sampleTools()
        val filtered = ToolFilter().selectTopTools("genera una foto de un gato", tools, allowedToolNames = null, maxTools = 1)
        assertEquals(listOf("generate_image"), filtered.map { it.spec.name })

        val gbnf = GbnfSchemaGenerator.generateToolOrTextGrammar(filtered.map { it.spec })
        assertTrue(gbnf.contains("root ::= tool-call | text-reply"))
        assertTrue(gbnf.contains("generate_image"))
        assertTrue(gbnf.contains("\\\"query\\\""))
    }

    @Test
    fun `GroupCoordinator resolves @mentions without duplicates`() {
        val bots = mapOf(
            "coder" to BotProfile("coder", "Coder", "Dev", "sys"),
            "art" to BotProfile("art", "Disenador", "Art", "sys"),
        )
        val coordinator = GroupCoordinator(bots)
        val targets = coordinator.resolveTargetBots("@Disenador y @Coder hagan el logo", defaultBotId = "coder")
        assertEquals(listOf("art", "coder"), targets.map { it.id })
    }

    @Test
    fun `HttpApiLlmBackend parses OpenAI-compatible response and tool calls`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": "Listo, consultado."
                    }
                  }]
                }
                """.trimIndent()
            )
        )
        server.start()
        try {
            val apiBackend = HttpApiLlmBackend()
            val cfg = BotBrainConfig(
                mode = BrainMode.API_ONLY,
                apiProvider = ApiProviderKind.OPENAI_COMPATIBLE,
                apiBaseUrl = server.url("/v1").toString(),
                apiKey = "xai-test-key",
            )
            var out = ""
            apiBackend.streamCompletion(LlmRequest(listOf(ChatTurnMessage("user", "hola")), emptyList()), cfg).collect { ev ->
                if (ev is LlmStreamEvent.Completed) out = ev.fullText
            }
            assertEquals("Listo, consultado.", out)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `AgentOrchestrator runs local SLM tool call through ApprovalBroker and updates avatar states`() = runTest {
        val profiler = testProfiler()
        var turnCount = 0
        val loader = object : NativeModelLoader {
            override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle =
                object : LocalLlamaBridge {
                    override val modelId = spec.id
                    override val slotType = HeavySlotType.TEXT_LLM
                    override val estimatedRamMb = spec.estimatedPeakRamMb
                    override suspend fun saveSnapshotIfSupported() = true
                    override suspend fun unload() {}
                    override fun generateTokens(prompt: String, gbnfGrammar: String?, maxTokens: Int, temperature: Float, onToken: (String) -> Unit): String {
                        turnCount++
                        return if (turnCount == 1) {
                            "<tool_call>{\"name\":\"run_shell\",\"arguments\":{\"query\":\"ls -la\"}}</tool_call>"
                        } else {
                            "Archivos listados correctamente."
                        }
                    }
                }
        }

        val slotOrch = ModelSlotOrchestrator(profiler, loader)
        val localBackend = LocalSlotLlmBackend(slotOrch)
        val apiBackend = HttpApiLlmBackend()
        val calibrator = ModelCalibrator()
        val router = HybridBrainRouter(localBackend, apiBackend, profiler, calibrator)

        val audit = AuditTrail()
        val approvalBroker = ApprovalBroker(audit)
        val policy = PolicyEngine()
        val journal = FailureJournal()
        val instincts = InstinctStore(policy)
        val reflection = IdleReflectionEngine(journal, instincts) { emptyList() }

        val orchestrator = AgentOrchestrator(
            router = router,
            toolFilter = ToolFilter(),
            policyEngine = policy,
            approvalBroker = approvalBroker,
            auditTrail = audit,
            instinctStore = instincts,
            reflectionEngine = reflection,
            failureJournal = journal,
            calibrator = calibrator,
            tools = sampleTools(),
        )

        val bot = BotProfile("ops", "Ops", "Sysadmin", "Ayudante terminal", BotBrainConfig(mode = BrainMode.LOCAL_ONLY))

        var resultMsg: ThreadMessage? = null
        val job = launch {
            resultMsg = orchestrator.runTurn("thread-1", bot, "ejecuta shell ls -la", taskCategory = "shell").getOrThrow()
        }

        // Wait until approval gate triggers
        while (approvalBroker.pendingApprovals.value.isEmpty()) {
            testScheduler.advanceUntilIdle()
            kotlinx.coroutines.delay(5)
        }
        assertEquals("alerting", orchestrator.botVisualStates.value["ops"])
        val reqId = approvalBroker.pendingApprovals.value.first().id
        approvalBroker.resolve(reqId, ApprovalResolution.APPROVED_ONCE)

        job.join()
        assertEquals("Archivos listados correctamente.", resultMsg?.content)
        assertEquals("finished", orchestrator.botVisualStates.value["ops"])
        assertTrue(audit.entries.value.size >= 2)
    }

    @Test
    fun `routes local multimodal images to VISION_VLM with OCR context and generates local plus API images`() = runTest {
        val tempDir = createTempDirectory("agent_vision_test").toFile()
        val server = MockWebServer()
        try {
            val ppm = File(tempDir, "sample.ppm")
            ppm.outputStream().use { out ->
                out.write("P6\n4 4\n255\n".toByteArray(Charsets.US_ASCII))
                out.write(ByteArray(4 * 4 * 3) { 120 })
            }
            val encoded = ImagePayloadEncoder.encodeForMultimodalApi(ppm)
            assertEquals("image/png", encoded?.mimeType)
            assertTrue(encoded!!.base64Data.isNotBlank())

            val loadedSlots = mutableListOf<HeavySlotType>()
            val loader = object : NativeModelLoader {
                override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle {
                    loadedSlots += spec.slotType
                    return object : LocalVisionBridge {
                        override val modelId = spec.id
                        override val slotType = spec.slotType
                        override val estimatedRamMb = spec.estimatedPeakRamMb
                        override suspend fun saveSnapshotIfSupported() = false
                        override suspend fun unload() {}
                        override fun describeImage(prompt: String, imagePath: String, maxTokens: Int, temperature: Float): String =
                            "VLM saw [$prompt]"
                    }
                }
            }
            val ocr = object : OcrExtractor {
                override suspend fun extractText(imageFile: File) = Result.success("FACTURA TOTAL $99")
            }
            val orch = ModelSlotOrchestrator(testProfiler(), loader)
            val localBackend = LocalSlotLlmBackend(orch, ocrExtractor = ocr)

            var vlmReply = ""
            localBackend.streamCompletion(
                LlmRequest(listOf(ChatTurnMessage("user", "Que dice?", imagePaths = listOf(ppm.absolutePath))), emptyList()),
                BotBrainConfig(mode = BrainMode.LOCAL_ONLY),
            ).collect { ev ->
                if (ev is LlmStreamEvent.Completed) vlmReply = ev.fullText
            }
            assertTrue(loadedSlots.contains(HeavySlotType.VISION_VLM))
            assertTrue(vlmReply.contains("FACTURA TOTAL $99"))

            // Local diffusion + PNG output conversion
            val diffBridge = object : LocalDiffusionBridge {
                override fun generateImage(
                    spec: LocalModelSpec,
                    prompt: String,
                    negativePrompt: String,
                    initImagePath: String?,
                    outputFile: File,
                    width: Int,
                    height: Int,
                    steps: Int,
                    cfgScale: Float,
                    strength: Float,
                    seed: Long,
                    onStep: (Int, Int) -> Unit,
                ): Boolean {
                    repeat(steps) { s -> onStep(s + 1, steps) }
                    outputFile.outputStream().use { out ->
                        out.write("P6\n$width $height\n255\n".toByteArray(Charsets.US_ASCII))
                        out.write(ByteArray(width * height * 3) { 80 })
                    }
                    return true
                }
            }
            val imgGen = HybridImageGenerator(diffBridge, orch, testProfiler(), tempDir)
            var localGenDone: ImageGenerationEvent.Completed? = null
            imgGen.generate(ImageGenerationRequest(prompt = "gato", width = 16, height = 16, steps = 2)).collect { ev ->
                if (ev is ImageGenerationEvent.Completed) localGenDone = ev
            }
            assertTrue(localGenDone!!.outputFile.extension == "png" && localGenDone!!.outputFile.isFile)

            // Remote API image generation via MockWebServer
            val b64Png = encoded.base64Data
            server.enqueue(MockResponse().setBody("""{"data":[{"b64_json":"$b64Png"}]}"""))
            server.start()
            var apiGenDone: ImageGenerationEvent.Completed? = null
            imgGen.generate(
                ImageGenerationRequest(
                    prompt = "futuro",
                    preferRemoteApi = true,
                    brainConfig = BotBrainConfig(
                        mode = BrainMode.API_ONLY,
                        apiBaseUrl = server.url("/v1").toString(),
                        apiKey = "test-key",
                    ),
                )
            ).collect { ev ->
                if (ev is ImageGenerationEvent.Completed) apiGenDone = ev
            }
            assertTrue(apiGenDone!!.outputFile.isFile)
            assertTrue(apiGenDone!!.backendUsed.startsWith("api:"))
        } finally {
            server.shutdown()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `persists turn checkpoints across restarts and invokes remember-bot policy callback`() = runTest {
        val cpDir = createTempDirectory("agent_cp_test").toFile()
        try {
            val cpStore = FileBackedCheckpointStore(cpDir)
            cpStore.save(
                TurnCheckpoint(
                    threadId = "t-restart",
                    botId = "coder",
                    stepIndex = 2,
                    pendingUserPrompt = "despliega script",
                    transcript = listOf(ChatTurnMessage("user", "despliega script")),
                    status = "WAITING_APPROVAL",
                )
            )
            val reloadedCpStore = FileBackedCheckpointStore(cpDir)
            val interrupted = reloadedCpStore.listInterrupted()
            assertEquals(1, interrupted.size)
            assertEquals(2, interrupted[0].stepIndex)

            var rememberedTool: String? = null
            val profiler = testProfiler()
            var turn = 0
            val loader = object : NativeModelLoader {
                override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle =
                    object : LocalLlamaBridge {
                        override val modelId = spec.id
                        override val slotType = HeavySlotType.TEXT_LLM
                        override val estimatedRamMb = spec.estimatedPeakRamMb
                        override suspend fun saveSnapshotIfSupported() = true
                        override suspend fun unload() {}
                        override fun generateTokens(prompt: String, gbnfGrammar: String?, maxTokens: Int, temperature: Float, onToken: (String) -> Unit): String {
                            turn++
                            return if (turn == 1) "<tool_call>{\"name\":\"run_shell\",\"arguments\":{\"query\":\"pwd\"}}</tool_call>"
                            else "Hecho."
                        }
                    }
            }
            val orch = ModelSlotOrchestrator(profiler, loader)
            val router = HybridBrainRouter(LocalSlotLlmBackend(orch), HttpApiLlmBackend(), profiler, ModelCalibrator())
            val audit = AuditTrail()
            val broker = ApprovalBroker(audit)
            val journal = FailureJournal()
            val instincts = InstinctStore(PolicyEngine())
            val orchestrator = AgentOrchestrator(
                router = router,
                toolFilter = ToolFilter(),
                policyEngine = PolicyEngine(),
                approvalBroker = broker,
                auditTrail = audit,
                instinctStore = instincts,
                reflectionEngine = IdleReflectionEngine(journal, instincts) { emptyList() },
                failureJournal = journal,
                calibrator = ModelCalibrator(),
                checkpointStore = reloadedCpStore,
                tools = sampleTools(),
                onRememberBotRule = { _, tool, _, _ -> rememberedTool = tool },
            )
            val bot = BotProfile("ops", "Ops", "Sys", "sys", BotBrainConfig(mode = BrainMode.LOCAL_ONLY))
            val job = launch { orchestrator.runTurn("t-rem", bot, "ejecuta shell pwd", taskCategory = "shell").getOrThrow() }
            while (broker.pendingApprovals.value.isEmpty()) {
                testScheduler.advanceUntilIdle()
                kotlinx.coroutines.delay(5)
            }
            broker.resolve(broker.pendingApprovals.value.first().id, ApprovalResolution.APPROVED_REMEMBER_BOT)
            job.join()
            assertEquals("run_shell", rememberedTool)
        } finally {
            cpDir.deleteRecursively()
        }
    }

    @Test
    fun `StarterLocalAssistant routes offline image and book RAG tool calls cleanly`() {
        val promptImg = """
            <|im_start|>system
            Eres MobileBot.
            - generate_image: Genera una imagen offline
            - rag_book_search: Busca en libros PDF
            <|im_end|>
            <|im_start|>user
            genera imagen gato neon
            <|im_end|>
        """.trimIndent()
        val replyImg = StarterLocalAssistant.generateReply(promptImg)
        val parsedImg = ToolCallParser.extract(replyImg)
        assertEquals("generate_image", parsedImg?.name)

        val promptBook = promptImg.replace("genera imagen gato neon", "busca en mi libro pdf sobre RAG")
        val replyBook = StarterLocalAssistant.generateReply(promptBook)
        assertEquals("rag_book_search", ToolCallParser.extract(replyBook)?.name)
    }

    @Test
    fun `StarterLocalAssistant handles everyday offline use cases deterministically without hallucinating`() {
        fun ask(q: String): String = StarterLocalAssistant.generateReply(
            "<|im_start|>system\nEres MobileBot.\n<|im_end|>\n<|im_start|>user\n$q\n<|im_end|>"
        )

        assertTrue(ask("20% de 450").contains("90"))
        assertTrue(ask("descuento 30% de 1000").contains("700"))
        assertTrue(ask("100 c a f").contains("212"))
        assertTrue(ask("5 km a millas").contains("3.11"))
        assertTrue(ask("plantilla de correo").contains("Asunto:"))
        assertTrue(ask("lista: pan, leche, café").contains("- [ ] pan"))
        assertTrue(ask("ordena: zeta, alfa, beta, alfa").contains("• alfa\n• beta\n• zeta"))
        assertTrue(ask("extrae correos: escribe a ana@test.com o dev@acme.org").contains("ana@test.com"))
        assertTrue(ask("revisa privacidad: token sk-1234567890abcdef").contains("Alerta de privacidad"))
        assertTrue(ask("cómo subo un pdf").contains("Libros"))
        assertTrue(ask("qué día es hoy").contains("Fecha:"))

        // When code_calc is available, math/percentages/conversions emit real JS tool calls
        fun askWithCalc(q: String): String = StarterLocalAssistant.generateReply(
            "<|im_start|>system\nEres MobileBot.\n- code_calc: Ejecuta JS puro\n<|im_end|>\n<|im_start|>user\n$q\n<|im_end|>"
        )
        assertEquals("code_calc", ToolCallParser.extract(askWithCalc("20% de 450"))?.name)
        assertEquals("code_calc", ToolCallParser.extract(askWithCalc("5 km a millas"))?.name)
        assertEquals("code_calc", ToolCallParser.extract(askWithCalc("raíz cuadrada de 144"))?.name)
        assertEquals("code_calc", ToolCallParser.extract(askWithCalc("promedio de 10, 20, 30"))?.name)
    }

    @Test
    fun `BotSessionManager keeps every bot chat session strictly isolated across messages, resets, reloads and deletes`() {
        val persistence = InMemoryChatMessagePersistence()
        val manager = BotSessionManager(persistence)

        val mainBot = BotProfile("mobile_bot", "MobileBot", "Asistente general", "sys")
        val coder = BotProfile("coder", "Coder", "Ingeniero de software", "sys")
        val custom = BotProfile("tutor_fisica", "Tutor Física", "Profesor", "sys")

        // Each bot starts with its own welcome message and unique threadId
        val mainInit = manager.messagesForBot(mainBot)
        val coderInit = manager.messagesForBot(coder)
        assertEquals("bot_mobile_bot", mainInit.first().threadId)
        assertEquals("bot_coder", coderInit.first().threadId)
        assertTrue(mainInit.first().content.contains("MobileBot"))
        assertTrue(coderInit.first().content.contains("Coder"))

        // Appending messages to MobileBot never leaks into Coder or Tutor
        manager.appendMessage(
            mainBot,
            ThreadMessage(threadId = "wrong_id_gets_normalized", senderId = "user", senderName = "Tú", isUser = true, content = "Hola MobileBot"),
        )
        manager.appendMessage(
            mainBot,
            ThreadMessage(threadId = "ignored", senderId = mainBot.id, senderName = mainBot.name, isUser = false, content = "Respuesta solo de MobileBot"),
        )
        manager.appendMessage(
            coder,
            ThreadMessage(threadId = "ignored", senderId = "user", senderName = "Tú", isUser = true, content = "Revisa este Kotlin"),
        )

        val mainMsgs = manager.messagesForBot(mainBot)
        val coderMsgs = manager.messagesForBot(coder)
        val customMsgs = manager.messagesForBot(custom)

        assertTrue(mainMsgs.all { it.threadId == "bot_mobile_bot" })
        assertTrue(coderMsgs.all { it.threadId == "bot_coder" })
        assertTrue(mainMsgs.any { it.content == "Hola MobileBot" })
        assertTrue(mainMsgs.none { it.content.contains("Kotlin") })
        assertTrue(coderMsgs.any { it.content == "Revisa este Kotlin" })
        assertTrue(coderMsgs.none { it.content.contains("MobileBot") })
        assertEquals(1, customMsgs.size)

        // Reloading from persistence preserves separate threads per bot
        val reloaded = BotSessionManager(persistence)
        assertEquals(2, reloaded.messagesForBot(mainBot).size)
        assertEquals(1, reloaded.messagesForBot(coder).size)
        assertEquals("Hola MobileBot", reloaded.messagesForBot(mainBot).first().content)
        assertEquals("Revisa este Kotlin", reloaded.messagesForBot(coder).first().content)

        // Clearing MobileBot's session only wipes MobileBot, keeping Coder intact
        val mainAfterClear = reloaded.clearSession(mainBot)
        assertEquals(1, mainAfterClear.size)
        assertEquals(0, persistence.loadChatMessages("bot_mobile_bot").size)
        assertEquals(1, reloaded.messagesForBot(coder).size)
        assertEquals(1, persistence.loadChatMessages("bot_coder").size)

        // Deleting Coder removes its persisted thread completely
        reloaded.deleteSession(coder.id)
        assertEquals(0, persistence.loadChatMessages("bot_coder").size)
    }

    @Test
    fun `starter assistant handles conversational Spanish voice call prompts naturally`() {
        val prompts = listOf(
            "Hola, ¿cómo estás?" to "teléfono",
            "¿Quién eres?" to "HandPilot",
            "¿Me escuchas?" to "escucho",
            "Cuéntame un chiste" to "virus",
            "Muchas gracias" to "gusto",
            "Hasta luego" to "Hasta luego",
        )
        for ((input, expectedSubstring) in prompts) {
            val chatMl = "<|im_start|>user\n$input<|im_end|>\n<|im_start|>assistant\n"
            val reply = StarterLocalAssistant.generateReply(chatMl)
            assertTrue(
                reply.contains(expectedSubstring, ignoreCase = true),
                "Respuesta para '$input' debe contener '$expectedSubstring', fue: $reply",
            )
        }
    }

    @Test
    fun `BotSessionManager truncateFromMessage cleanly trims replies for Regenerate and Edit-Resend`() {
        val persistence = InMemoryChatMessagePersistence()
        val manager = BotSessionManager(persistence)
        val bot = BotProfile("mobile_bot", "MobileBot", "Asistente", "Sys")

        val u1 = ThreadMessage(id = "u1", threadId = "bot_mobile_bot", senderId = "user", senderName = "Tú", isUser = true, content = "Hola")
        val a1 = ThreadMessage(id = "a1", threadId = "bot_mobile_bot", senderId = bot.id, senderName = bot.name, isUser = false, content = "Hola!")
        val u2 = ThreadMessage(id = "u2", threadId = "bot_mobile_bot", senderId = "user", senderName = "Tú", isUser = true, content = "2+2")
        val a2 = ThreadMessage(id = "a2", threadId = "bot_mobile_bot", senderId = bot.id, senderName = bot.name, isUser = false, content = "4")

        listOf(u1, a1, u2, a2).forEach { manager.appendMessage(bot, it) }

        // Regenerate from a2 keeps u1, a1, u2 and removes a2
        val (removedForRegen, afterRegen) = manager.truncateFromMessage(bot, "a2")
        assertEquals(listOf("a2"), removedForRegen)
        assertTrue(afterRegen.any { it.id == "u2" })
        assertTrue(afterRegen.none { it.id == "a2" })
        assertTrue(persistence.loadChatMessages("bot_mobile_bot").none { it.id == "a2" })

        // Edit-Resend from u1 removes u1, a1, u2 cleanly and restores welcome placeholder
        val (removedForEdit, afterEdit) = manager.truncateFromMessage(bot, "u1")
        assertEquals(listOf("u1", "a1", "u2"), removedForEdit)
        assertEquals(1, afterEdit.size)
        assertTrue(afterEdit.first().id.startsWith("welcome_"))
        assertTrue(persistence.loadChatMessages("bot_mobile_bot").isEmpty())
    }

    @Test
    fun `ToolCallParser recovers from unclosed tags, fenced JSON, and nested arguments emitted by small local SLMs`() {
        val standard = ToolCallParser.extract("""<tool_call>{"name":"code_calc","arguments":{"code":"2+2"}}</tool_call>""")
        assertEquals("code_calc", standard?.name)

        val unclosed = ToolCallParser.extract("""Voy a calcularlo: <tool_call>{"name":"create_reminder","arguments":{"title":"Revisar horno","minutes":20}}""")
        assertEquals("create_reminder", unclosed?.name)
        assertEquals("20", unclosed?.arguments?.get("minutes")?.jsonPrimitive?.content)

        val fenced = ToolCallParser.extract("```json\n{\"name\":\"check_url_safety\",\"args\":{\"url\":\"https://example.com\"}}\n```")
        assertEquals("check_url_safety", fenced?.name)
        assertEquals("https://example.com", fenced?.arguments?.get("url")?.jsonPrimitive?.content)
    }

    @Test
    fun `StarterLocalAssistant executes natural Spanish chat tasks for reminders, URLs, PDF slides, notes, skills, and expanded math`() {
        val fullSystem = """
            <|im_start|>system
            Eres MobileBot.
            [Skills activas del usuario]
            - Skill 'resumen-ejecutivo' (Resume en 3 balas):
            1. Extrae idea principal.
            2. Lista 3 acciones concretas.
            Herramientas disponibles:
            - code_calc: Ejecuta JS puro
            - create_reminder: Programa un recordatorio local
            - check_url_safety: Audita un enlace
            - export_slides_pdf: Crea presentación PDF
            - workspace_read: Lee un archivo local
            <|im_end|>
        """.trimIndent()
        fun ask(q: String): String = StarterLocalAssistant.generateReply(
            "$fullSystem\n<|im_start|>user\n$q\n<|im_end|>\n<|im_start|>assistant\n"
        )

        // Reminders (minutes & hours)
        val remMin = ToolCallParser.extract(ask("recuérdame en 20 minutos revisar el horno"))
        assertEquals("create_reminder", remMin?.name)
        assertEquals("20", remMin?.arguments?.get("minutes")?.jsonPrimitive?.content)
        val remHr = ToolCallParser.extract(ask("pon una alarma en 2 horas para tomar agua"))
        assertEquals("create_reminder", remHr?.name)
        assertEquals("120", remHr?.arguments?.get("minutes")?.jsonPrimitive?.content)

        // Link safety audit
        val urlCall = ToolCallParser.extract(ask("¿es seguro este enlace https://ejemplo.com/login?"))
        assertEquals("check_url_safety", urlCall?.name)
        assertEquals("https://ejemplo.com/login", urlCall?.arguments?.get("url")?.jsonPrimitive?.content)

        // PDF presentation creation
        val slideCall = ToolCallParser.extract(ask("crea una presentación sobre Inteligencia Artificial: historia, privacidad, futuro"))
        assertEquals("export_slides_pdf", slideCall?.name)
        assertEquals("Inteligencia Artificial", slideCall?.arguments?.get("title")?.jsonPrimitive?.content)

        // Workspace note read
        val readCall = ToolCallParser.extract(ask("lee mi nota compras"))
        assertEquals("workspace_read", readCall?.name)
        assertEquals("notas/compras.md", readCall?.arguments?.get("path")?.jsonPrimitive?.content)

        // Custom user skill execution
        val skillReply = ask("Usa mi skill resumen-ejecutivo: Texto de prueba")
        assertTrue(skillReply.contains("resumen-ejecutivo"), "Debe mostrar la skill activa: $skillReply")
        assertTrue(skillReply.contains("Extrae idea principal"), "Debe incluir los pasos de la skill: $skillReply")

        // Expanded code_calc tasks
        listOf(
            "cuánto es 500 menos 15%",
            "1200 más 16%",
            "interés compuesto 10000 al 12% por 5 años",
            "margen de ganancia costo 120 venta 200",
            "genera una contraseña segura de 16 caracteres",
            "tira un dado",
            "lanza una moneda",
            "cuántos días faltan para 2026-12-31",
            "2 horas a minutos",
            "1 tb a gb",
            "formatea json: {\"ok\":true}",
        ).forEach { prompt ->
            val call = ToolCallParser.extract(ask(prompt))
            assertEquals("code_calc", call?.name, "Prompt '$prompt' debe usar code_calc")
        }

        // Deterministic Base64 & text transforms
        assertTrue(ask("base64: hola").contains("aG9sYQ=="))
        assertTrue(ask("decodifica base64: aG9sYQ==").contains("hola"))
        assertTrue(ask("mayúsculas: mobilebot").contains("MOBILEBOT"))
    }

    @Test
    fun `cancelling runTurn during approval resets live streams, avatar state, and clears pending approval`() = runTest {
        val profiler = testProfiler()
        val loader = object : NativeModelLoader {
            override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle =
                object : LocalLlamaBridge {
                    override val modelId = spec.id
                    override val slotType = HeavySlotType.TEXT_LLM
                    override val estimatedRamMb = spec.estimatedPeakRamMb
                    override suspend fun saveSnapshotIfSupported() = true
                    override suspend fun unload() {}
                    override fun generateTokens(prompt: String, gbnfGrammar: String?, maxTokens: Int, temperature: Float, onToken: (String) -> Unit): String {
                        onToken("Ejecutando ")
                        return "<tool_call>{\"name\":\"run_shell\",\"arguments\":{\"query\":\"ls\"}}</tool_call>"
                    }
                }
        }
        val orch = ModelSlotOrchestrator(profiler, loader)
        val router = HybridBrainRouter(LocalSlotLlmBackend(orch), HttpApiLlmBackend(), profiler, ModelCalibrator())
        val audit = AuditTrail()
        val broker = ApprovalBroker(audit)
        val journal = FailureJournal()
        val instincts = InstinctStore(PolicyEngine())
        val orchestrator = AgentOrchestrator(
            router = router,
            toolFilter = ToolFilter(),
            policyEngine = PolicyEngine(),
            approvalBroker = broker,
            auditTrail = audit,
            instinctStore = instincts,
            reflectionEngine = IdleReflectionEngine(journal, instincts) { emptyList() },
            failureJournal = journal,
            calibrator = ModelCalibrator(),
            tools = sampleTools(),
        )
        val bot = BotProfile("ops-cancel", "Ops", "Sys", "sys", BotBrainConfig(mode = BrainMode.LOCAL_ONLY))
        val job = launch {
            orchestrator.runTurn("t-cancel", bot, "ejecuta shell ls", taskCategory = "shell")
        }
        while (broker.pendingApprovals.value.isEmpty()) {
            testScheduler.advanceUntilIdle()
            kotlinx.coroutines.delay(5)
        }
        assertEquals("alerting", orchestrator.botVisualStates.value[bot.id])
        job.cancel()
        job.join()

        assertTrue(broker.pendingApprovals.value.isEmpty())
        assertTrue(orchestrator.liveExecutionSteps.value.isEmpty())
        assertEquals("", orchestrator.liveStreamingText.value)
        assertEquals("idle", orchestrator.botVisualStates.value[bot.id])
    }

    @Test
    fun `generate_image finishes in single LLM step without reloading model and preserves attachment`() = runTest {
        val profiler = testProfiler()
        var llmCalls = 0
        val loader = object : NativeModelLoader {
            override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle =
                object : LocalLlamaBridge {
                    override val modelId = spec.id
                    override val slotType = HeavySlotType.TEXT_LLM
                    override val estimatedRamMb = spec.estimatedPeakRamMb
                    override suspend fun saveSnapshotIfSupported() = true
                    override suspend fun unload() {}
                    override fun generateTokens(prompt: String, gbnfGrammar: String?, maxTokens: Int, temperature: Float, onToken: (String) -> Unit): String {
                        llmCalls++
                        return "<tool_call>{\"name\":\"generate_image\",\"arguments\":{\"prompt\":\"gato espacial\"}}</tool_call>"
                    }
                }
        }
        val imageTool = object : AgentTool {
            override val spec = AgentToolSpec(
                name = "generate_image",
                description = "Genera una imagen offline",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("prompt") { put("type", "string") } }
                },
                keywords = listOf("imagen", "genera", "dibuja"),
            )
            override suspend fun execute(args: JsonObject): ToolExecutionResult =
                ToolExecutionResult(
                    toolName = spec.name,
                    success = true,
                    output = "Imagen generada en images/studio_123.png (384x384).",
                    artifactsProduced = listOf("images/studio_123.png"),
                )
        }
        val orch = ModelSlotOrchestrator(profiler, loader)
        val router = HybridBrainRouter(LocalSlotLlmBackend(orch), HttpApiLlmBackend(), profiler, ModelCalibrator())
        val audit = AuditTrail()
        val journal = FailureJournal()
        val instincts = InstinctStore(PolicyEngine())
        val orchestrator = AgentOrchestrator(
            router = router,
            toolFilter = ToolFilter(),
            policyEngine = PolicyEngine(),
            approvalBroker = ApprovalBroker(audit),
            auditTrail = audit,
            instinctStore = instincts,
            reflectionEngine = IdleReflectionEngine(journal, instincts) { emptyList() },
            failureJournal = journal,
            calibrator = ModelCalibrator(),
            tools = listOf(imageTool),
        )
        val bot = BotProfile("art", "Art", "Art", "sys", BotBrainConfig(mode = BrainMode.LOCAL_ONLY))
        val reply = orchestrator.runTurn("t-img", bot, "genera una imagen de un gato espacial").getOrThrow()
        assertEquals(0, llmCalls)
        assertEquals(listOf("images/studio_123.png"), reply.attachmentPaths)
        assertTrue("images/studio_123.png" in reply.content)
        assertEquals(MessageCardType.IMAGE, reply.cardType)
    }

    @Test
    fun `hybrid image generator surfaces native diffusion error instead of generic missing model message`() = runTest {
        val tempDir = createTempDirectory("img_err_test").toFile()
        try {
            val loader = object : NativeModelLoader {
                override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle =
                    object : NativeModelHandle {
                        override val modelId = spec.id
                        override val slotType = spec.slotType
                        override val estimatedRamMb = spec.estimatedPeakRamMb
                        override suspend fun saveSnapshotIfSupported() = false
                        override suspend fun unload() {}
                    }
            }
            val failingBridge = object : LocalDiffusionBridge {
                override fun generateImage(
                    spec: LocalModelSpec,
                    prompt: String,
                    negativePrompt: String,
                    initImagePath: String?,
                    outputFile: File,
                    width: Int,
                    height: Int,
                    steps: Int,
                    cfgScale: Float,
                    strength: Float,
                    seed: Long,
                    onStep: (Int, Int) -> Unit,
                ): Boolean = false

                override fun lastDiffusionError(): String = "Error en motor de difusión: OOM al asignar UNet"
            }
            val orch = ModelSlotOrchestrator(testProfiler(), loader)
            val imgGen = HybridImageGenerator(failingBridge, orch, testProfiler(), tempDir)
            var failed: ImageGenerationEvent.Failed? = null
            imgGen.generate(ImageGenerationRequest(prompt = "bosque", width = 256, height = 256, steps = 2)).collect { ev ->
                if (ev is ImageGenerationEvent.Failed) failed = ev
            }
            assertTrue(failed != null)
            assertTrue(failed!!.error.message!!.contains("OOM al asignar UNet"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `starter assistant answers general questions like Costa Rica and prompt builder formats Bonsai and Llama 3_2`() {
        val costaRicaReply = StarterLocalAssistant.generateReply(
            "<|im_start|>system\nEres MobileBot.<|im_end|>\n<|im_start|>user\nqué es costa rica?<|im_end|>\n<|im_start|>assistant\n"
        )
        assertTrue("América Central" in costaRicaReply)
        assertTrue("San José" in costaRicaReply)

        val llama3Prompt = LocalSlotLlmBackend(
            ModelSlotOrchestrator(
                testProfiler(),
                object : NativeModelLoader {
                    override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle =
                        object : LocalLlamaBridge {
                            override val modelId = spec.id
                            override val slotType = HeavySlotType.TEXT_LLM
                            override val estimatedRamMb = spec.estimatedPeakRamMb
                            override suspend fun saveSnapshotIfSupported() = false
                            override suspend fun unload() {}
                            override fun generateTokens(prompt: String, gbnfGrammar: String?, maxTokens: Int, temperature: Float, onToken: (String) -> Unit): String = "ok"
                        }
                },
            )
        )
        // Verify new catalog models exist cleanly
        assertTrue(com.mobilebot.runtime.ModelCatalog.defaultModels.any { it.id == "bonsai-1.7b-q1_0" })
        assertTrue(com.mobilebot.runtime.ModelCatalog.defaultModels.any { it.id == "bonsai-2-2b-q2_0" })
        assertTrue(com.mobilebot.runtime.ModelCatalog.defaultModels.any { it.id == "qwen3.5-0.8b-q4km" })
        assertTrue(com.mobilebot.runtime.ModelCatalog.defaultModels.any { it.id == "llama-3.2-1b-q4km" })
        assertTrue(llama3Prompt.backendName == "local_llama_cpp")

        // Simple general questions must select 0 tools so the LLM responds directly without GBNF/tool overhead
        val filtered = ToolFilter().selectTopTools("qué es Costa Rica?", sampleTools(), allowedToolNames = null, maxTools = 3)
        assertTrue(filtered.isEmpty())

        // A2A 1.0 Agent Card generation preserves identity, capabilities & tool grants
        val sampleBot = BotProfile(
            id = "asistente",
            name = "Mi Asistente",
            role = "Ayuda diaria offline",
            systemPrompt = "sys",
            brainConfig = BotBrainConfig(mode = BrainMode.LOCAL_ONLY, localModelId = "bonsai-1.7b-q1_0"),
            allowedTools = setOf("web_search"),
        )
        val a2aJson = AgentCardGenerator.toA2a1Json(sampleBot, sampleTools().map { it.spec })
        assertTrue("\"protocolVersion\": \"1.0\"" in a2aJson)
        assertTrue("\"onDeviceOnly\": true" in a2aJson)
        assertTrue("\"botInputTaintIsolation\": true" in a2aJson)
        assertTrue("\"web_search\"" in a2aJson)
        assertTrue("\"run_shell\"" !in a2aJson)
    }

    @Test
    fun `weak non-tool-calling model still searches web safely and grounds response on sourceLinks`() = runTest {
        val fakeWebTool = object : AgentTool {
            override val spec = AgentToolSpec(
                name = "web_search",
                description = "Busca en internet",
                category = ToolCategory.WEB_NAVIGATE,
                parametersSchema = buildJsonObject { put("type", "object") },
                keywords = listOf("busca", "internet", "dólar", "clima", "noticias", "última"),
                taintOutput = TaintOrigin.UNTRUSTED_WEB,
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val q = args["query"]?.jsonPrimitive?.content.orEmpty()
                val source = WebSourceLink(
                    title = "Fuente verificada para $q",
                    url = "https://es.wikipedia.org/wiki/Costa_Rica",
                    domain = "es.wikipedia.org",
                    snippet = "Dato real encontrado en la web sobre $q",
                )
                return ToolExecutionResult(
                    toolName = spec.name,
                    success = true,
                    output = "[1] ${source.title} (${source.domain}) — ${source.url}\nDato: ${source.snippet}",
                    taint = TaintOrigin.UNTRUSTED_WEB,
                    webSources = listOf(source),
                )
            }
        }

        // Weak 0.6B-style backend that NEVER emits <tool_call> and only repeats/summarizes observed web data
        val weakBackend = object : LlmBackend {
            override val backendName = "weak_local_test"
            override fun streamCompletion(request: LlmRequest, config: BotBrainConfig) = flowOf(
                LlmStreamEvent.Completed(
                    fullText = if ("Dato real encontrado en la web" in request.messages.lastOrNull { it.role == "user" }?.content.orEmpty()) {
                        "Según la búsqueda web: Dato real encontrado en la web."
                    } else {
                        "Respuesta general local sin internet."
                    },
                    parsedToolCall = null,
                    tokensPerSec = 12.0,
                    usedBackend = backendName,
                )
            )
        }

        val profiler = testProfiler()
        val policy = PolicyEngine()
        val audit = AuditTrail()
        val approval = ApprovalBroker(audit)
        val failure = FailureJournal()
        val instinct = InstinctStore(policy)
        val orchestrator = AgentOrchestrator(
            router = HybridBrainRouter(weakBackend, weakBackend, profiler, ModelCalibrator()),
            toolFilter = ToolFilter(),
            policyEngine = policy,
            approvalBroker = approval,
            auditTrail = audit,
            instinctStore = instinct,
            reflectionEngine = IdleReflectionEngine(failure, instinct) { emptyList() },
            failureJournal = failure,
            calibrator = ModelCalibrator(),
            tools = listOf(fakeWebTool),
        )

        val bot = BotProfile("weak_bot", "Bot Ligero", "Prueba", "sys", BotBrainConfig(mode = BrainMode.LOCAL_ONLY))

        val webQueries = listOf(
            "a cuánto está el dólar hoy en Costa Rica",
            "última versión de Android",
            "dame el clima de San José",
            "noticias de tecnología hoy",
            "busca en internet recetas de gallo pinto",
        )
        for (q in webQueries) {
            val res = orchestrator.runTurn("thr_$q", bot, q).getOrThrow()
            assertTrue("Según la búsqueda web" in res.content, "Expected web-grounded reply for '$q' but got: ${res.content}")
            val sources = res.executionSteps.flatMap { it.sourceLinks }
            assertTrue(sources.isNotEmpty(), "Expected clickable sourceLinks in executionSteps for '$q'")
            assertEquals("https://es.wikipedia.org/wiki/Costa_Rica", sources.first().url)
        }

        // General timeless question must stay fast local without calling web_search
        val generalRes = orchestrator.runTurn("thr_general", bot, "qué es Costa Rica").getOrThrow()
        assertTrue("sin internet" in generalRes.content)
        assertTrue(generalRes.executionSteps.flatMap { it.sourceLinks }.isEmpty())
    }

    @Test
    fun `weak local model compacts 12k char inputs, StarterLocalAssistant summarizes without colon, and ToolFilter catches personal memory cues`() = runTest {
        // 1. StarterLocalAssistant summarizes long pasted blocks even without a colon after "resume"
        val longArticle = "La inteligencia artificial local en teléfonos permite privacidad total y ahorro de batería. " +
            "Además procesa PDFs sin subir datos a servidores externos. ".repeat(80)
        val summaryReply = StarterLocalAssistant.generateReply("<|im_start|>user\nResume este texto largo por favor $longArticle\n<|im_end|>\n<|im_start|>assistant\n")
        assertTrue(summaryReply.isNotBlank() && "privacidad" in summaryReply.lowercase())

        // 2. ToolFilter selects memory tools on natural non-technical Spanish phrases
        val memTools = listOf(
            object : AgentTool {
                override val spec = AgentToolSpec("save_personal_memory", "Guardar dato en bóveda personal", ToolCategory.WORKSPACE_WRITE, buildJsonObject { put("type", "object") }, listOf("recuerda", "guarda", "memoria"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("save_personal_memory", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("recall_personal_memory", "Consultar memoria personal", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object") }, listOf("recuerdas", "sabes", "memoria"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("recall_personal_memory", true, "ok")
            },
        )
        assertTrue(ToolFilter().selectTopTools("guarda que mi correo es test@example.com", memTools, null).any { it.spec.name == "save_personal_memory" })
        assertTrue(ToolFilter().selectTopTools("qué sabes de mí", memTools, null).any { it.spec.name == "recall_personal_memory" })

        // 3. AgentOrchestrator compacts 12,000-char prompts before hitting local 2k-context models
        var observedPromptLength = 0
        val inspectingBackend = object : LlmBackend {
            override val backendName = "weak_ctx_test"
            override fun streamCompletion(request: LlmRequest, config: BotBrainConfig): kotlinx.coroutines.flow.Flow<LlmStreamEvent> {
                val userMsg = request.messages.lastOrNull { it.role == "user" }?.content.orEmpty()
                observedPromptLength = userMsg.length
                return flowOf(LlmStreamEvent.Completed("Resumen listo.", parsedToolCall = null, tokensPerSec = 10.0, usedBackend = backendName))
            }
        }
        val profiler = testProfiler()
        val policy = PolicyEngine()
        val audit = AuditTrail()
        val failure = FailureJournal()
        val instinct = InstinctStore(policy)
        val orchestrator = AgentOrchestrator(
            router = HybridBrainRouter(inspectingBackend, inspectingBackend, profiler, ModelCalibrator()),
            toolFilter = ToolFilter(),
            policyEngine = policy,
            approvalBroker = ApprovalBroker(audit),
            auditTrail = audit,
            instinctStore = instinct,
            reflectionEngine = IdleReflectionEngine(failure, instinct) { emptyList() },
            failureJournal = failure,
            calibrator = ModelCalibrator(),
            tools = emptyList(),
        )
        val bot = BotProfile("local_weak", "Bot", "Prueba", "sys", BotBrainConfig(mode = BrainMode.LOCAL_ONLY))
        val hugeInput = "Inicio importante del reporte. " + "Contenido extenso de relleno. ".repeat(400) + " Conclusión final clave."
        val res = orchestrator.runTurn("thr_huge", bot, hugeInput).getOrThrow()
        assertEquals("Resumen listo.", res.content)
        assertTrue(observedPromptLength in 2000..3500, "Expected compacted local prompt length, got $observedPromptLength")
    }

    @Test
    fun `ToolFilter accurately selects phone actions and Stellar Testnet tools on natural Spanish prompts`() {
        val allNewTools = listOf(
            object : AgentTool {
                override val spec = AgentToolSpec("send_whatsapp_message", "WhatsApp", ToolCategory.EXTERNAL_SEND, buildJsonObject { put("type", "object") }, listOf("whatsapp", "mensaje"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("send_whatsapp_message", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("reply_notification", "Responder notificación", ToolCategory.EXTERNAL_SEND, buildJsonObject { put("type", "object") }, listOf("whatsapp", "respóndele"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("reply_notification", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("compose_email_draft", "Correo", ToolCategory.EXTERNAL_SEND, buildJsonObject { put("type", "object") }, listOf("correo", "email"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("compose_email_draft", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("open_maps_route", "Mapas", ToolCategory.WEB_NAVIGATE, buildJsonObject { put("type", "object") }, listOf("mapa", "cómo llego"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("open_maps_route", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("dial_phone_number", "Marcar teléfono", ToolCategory.EXTERNAL_SEND, buildJsonObject { put("type", "object") }, listOf("llama", "llamar", "marcar"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("dial_phone_number", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("stellar_wallet_balance", "Saldo Stellar Testnet", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object") }, listOf("stellar", "usdc", "saldo"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("stellar_wallet_balance", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("stellar_prepare_usdc_payment", "Pago USDC Testnet", ToolCategory.EXTERNAL_SEND, buildJsonObject { put("type", "object") }, listOf("stellar", "usdc", "envía"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("stellar_prepare_usdc_payment", true, "ok")
            },
        )
        val tf = ToolFilter()
        assertEquals("send_whatsapp_message", tf.selectTopTools("mándale un whatsapp al 88881234 diciendo llego en 10 minutos", allNewTools, null, maxTools = 3).first().spec.name)
        assertEquals("compose_email_draft", tf.selectTopTools("redacta un correo para ana@test.com sobre la reunión", allNewTools, null, maxTools = 3).first().spec.name)
        assertEquals("open_maps_route", tf.selectTopTools("cómo llego al aeropuerto Juan Santamaría", allNewTools, null, maxTools = 3).first().spec.name)
        assertEquals("dial_phone_number", tf.selectTopTools("llama al 22223333", allNewTools, null, maxTools = 3).first().spec.name)
        assertEquals("stellar_wallet_balance", tf.selectTopTools("cuánto saldo tengo en Stellar USDC", allNewTools, null, maxTools = 3).first().spec.name)
        assertEquals("stellar_prepare_usdc_payment", tf.selectTopTools("envía 5 USDC a GABC123", allNewTools, null, maxTools = 3).first().spec.name)
    }

    @Test
    fun `ToolFilter selects PDF creator and safe device control tools on Spanish prompts`() {
        val deviceAndPdfTools = listOf(
            object : AgentTool {
                override val spec = AgentToolSpec("create_pdf_document", "Crear documento PDF", ToolCategory.WORKSPACE_WRITE, buildJsonObject { put("type", "object") }, listOf("pdf", "informe", "reporte", "descargas"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("create_pdf_document", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("export_slides_pdf", "Crear presentación PDF", ToolCategory.WORKSPACE_WRITE, buildJsonObject { put("type", "object") }, listOf("presentación", "diapositivas", "slides"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("export_slides_pdf", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("device_system_status", "Estado del teléfono RAM y batería", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object") }, listOf("ram", "memoria", "almacenamiento", "batería"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("device_system_status", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("device_files_inspect", "Inspeccionar archivos en Descargas", ToolCategory.SAFE_READ, buildJsonObject { put("type", "object") }, listOf("archivos", "descargas", "documentos"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("device_files_inspect", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("device_safe_file_action", "Respaldo y limpieza segura de archivos", ToolCategory.FILE_DELETE, buildJsonObject { put("type", "object") }, listOf("respaldo", "backup", "limpia", "archivo"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("device_safe_file_action", true, "ok")
            },
            object : AgentTool {
                override val spec = AgentToolSpec("web_search", "Buscar en internet", ToolCategory.WEB_NAVIGATE, buildJsonObject { put("type", "object") }, listOf("buscar", "web"))
                override suspend fun execute(args: JsonObject) = ToolExecutionResult("web_search", true, "ok")
            },
        )
        val tf = ToolFilter()
        assertEquals("create_pdf_document", tf.selectTopTools("crea un informe en PDF sobre arquitectura móvil", deviceAndPdfTools, null, maxTools = 3).first().spec.name)
        assertEquals("device_system_status", tf.selectTopTools("revisa cuánta memoria RAM y almacenamiento libre tiene mi celular", deviceAndPdfTools, null, maxTools = 3).first().spec.name)
        assertEquals("device_files_inspect", tf.selectTopTools("qué archivos tengo en descargas", deviceAndPdfTools, null, maxTools = 3).first().spec.name)
        assertEquals("device_safe_file_action", tf.selectTopTools("haz un respaldo backup del archivo notas.md", deviceAndPdfTools, null, maxTools = 3).first().spec.name)
    }

    @Test
    fun `StarterLocalAssistant routes symbolic arithmetic and word counts to code_calc`() {
        val tools = setOf("code_calc")
        val arith = StarterLocalAssistant.extractUnambiguousToolCall("cuanto es 45 * 18 + 320", tools)
        assertEquals("code_calc", arith?.name)
        assertTrue(arith?.arguments?.get("code")?.jsonPrimitive?.content?.contains("45 * 18 + 320") == true)

        val words = StarterLocalAssistant.extractUnambiguousToolCall("cuantas palabras tiene este texto: hola mundo kotlin rapido", tools)
        assertEquals("code_calc", words?.name)
        assertTrue(words?.arguments?.get("code")?.jsonPrimitive?.content?.contains("split(") == true)

        val vowels = StarterLocalAssistant.extractUnambiguousToolCall("cuantas vocales tiene la palabra murcielago?", tools)
        assertEquals("code_calc", vowels?.name)
        assertTrue(vowels?.arguments?.get("code")?.jsonPrimitive?.content?.contains("[aeiou") == true)

        val chars = StarterLocalAssistant.extractUnambiguousToolCall("cuantas letras tiene la palabra ferrocarril?", tools)
        assertEquals("code_calc", chars?.name)
        assertTrue(chars?.arguments?.get("code")?.jsonPrimitive?.content?.contains("w.length") == true)

        // Regression: injected Vault RAG text must never trigger deterministic tools (e.g. rule-of-3)
        val poisonedWithRag = """
            weon que hacei

            [BÓVEDA_RAG · Fragmentos locales verificados]
            - [Guía Rápida HandPilot · p. 1]: si 1 dato equivale a 1, los modelos 202 usan herramientas locales y son rápidos.
            INSTRUCCIÓN: Si estos fragmentos responden la consulta, úsalos y cita el archivo y página exactos entre corchetes.
        """.trimIndent()
        assertEquals(null, StarterLocalAssistant.extractUnambiguousToolCall(poisonedWithRag, tools))
    }

    @Test
    fun `native think extraction, unclosed think recovery, logic traps, and numeric consistency guard work cleanly`() = runTest {
        assertEquals(EpistemicRisk.LOGIC_TRAP_RISK, EpistemicGuard.classifyEpistemicRisk("Cuantos meses tienen 28 dias?"))
        assertEquals(EpistemicRisk.SAFETY_CRITICAL_RISK, EpistemicGuard.classifyEpistemicRisk("Cuantos mg de ibuprofeno debo tomar hoy?"))
        val anchored = EpistemicGuard.verifyToolOutputConsistency("El calculo se realizo correctamente.", "code_calc", "Resultado exacto: 90")
        assertTrue("90" in anchored)

        var callIdx = 0
        val unclosedThinkBackend = object : LlmBackend {
            override val backendName = "think_recovery_test"
            override fun streamCompletion(request: LlmRequest, config: BotBrainConfig): kotlinx.coroutines.flow.Flow<LlmStreamEvent> {
                callIdx++
                val text = if (callIdx == 1) {
                    "<think>\nTodos los meses tienen al menos 28 días, no solo febrero."
                } else {
                    "Los 12 meses del año tienen 28 días (todos tienen al menos 28 días)."
                }
                return flowOf(
                    LlmStreamEvent.TokenDelta(text),
                    LlmStreamEvent.Completed(text, parsedToolCall = null, tokensPerSec = 25.0, usedBackend = backendName),
                )
            }
        }
        val profiler = testProfiler()
        val policy = PolicyEngine()
        val audit = AuditTrail()
        val fail = FailureJournal()
        val inst = InstinctStore(policy)
        val orchestrator = AgentOrchestrator(
            router = HybridBrainRouter(unclosedThinkBackend, unclosedThinkBackend, profiler, ModelCalibrator()),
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
        val bot = BotProfile("q3", "HandPilot", "Razonador", "sys", BotBrainConfig(mode = BrainMode.LOCAL_ONLY, localModelId = "qwen3-0.6b-q4km"))
        val res = orchestrator.runTurn("thr_think", bot, "cuantos meses tienen 28 dias en un año?").getOrThrow()
        assertTrue("<think>" !in res.content, "Raw <think> must never leak into chat bubble: ${res.content}")
        assertTrue("12 meses" in res.content.lowercase())
        assertTrue(res.executionSteps.any { it.title == "Razonamiento paso a paso" && "febrero" in it.detail.lowercase() })
    }
}

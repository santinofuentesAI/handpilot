package com.mobilebot.agent

import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.security.ApprovalBroker
import com.mobilebot.security.ApprovalRequest
import com.mobilebot.security.ApprovalResolution
import com.mobilebot.security.AuditEntry
import com.mobilebot.security.AuditTrail
import com.mobilebot.security.BotPolicyConfig
import com.mobilebot.security.HashChainedAuditLog
import com.mobilebot.security.PermissionDecision
import com.mobilebot.security.PolicyEngine
import com.mobilebot.security.PromptGuard
import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import com.mobilebot.selfimprove.FailureEntry
import com.mobilebot.selfimprove.FailureJournal
import com.mobilebot.selfimprove.FailureKind
import com.mobilebot.selfimprove.IdleReflectionEngine
import com.mobilebot.selfimprove.InstinctStore
import com.mobilebot.selfimprove.ModelCalibrator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

@Serializable
data class BotProfile(
    val id: String,
    val name: String,
    val role: String,
    val systemPrompt: String,
    val brainConfig: BotBrainConfig = BotBrainConfig(),
    val policyConfig: BotPolicyConfig = BotPolicyConfig(botId = id),
    val allowedTools: Set<String>? = null,
    val avatarShape: String = "pixel_pingu",
    val avatarSeed: Int = 1,
    val accentArgb: Int = 0xFF4F7CFF.toInt(),
)

@Serializable
enum class MessageCardType {
    NONE,
    APPROVAL,
    DIFF,
    EMAIL_DRAFT,
    IMAGE,
    SLIDES,
}

@Serializable
data class WebSourceLink(
    val title: String,
    val url: String,
    val domain: String = "",
    val snippet: String = "",
)

@Serializable
data class AgentExecutionStep(
    val kind: String, // "PLAN" | "CODE" | "TOOL" | "APPROVAL" | "RESULT"
    val title: String,
    val detail: String = "",
    val status: String = "DONE", // "RUNNING" | "DONE" | "ERROR" | "BLOCKED"
    val durationMs: Long = 0L,
    val sourceLinks: List<WebSourceLink> = emptyList(),
)

@Serializable
data class ThreadMessage(
    val id: String = UUID.randomUUID().toString(),
    val threadId: String,
    val senderId: String,
    val senderName: String,
    val isUser: Boolean,
    val content: String,
    val cardType: MessageCardType = MessageCardType.NONE,
    val attachmentPaths: List<String> = emptyList(),
    val executionSteps: List<AgentExecutionStep> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis(),
)

@Serializable
data class TurnCheckpoint(
    val threadId: String,
    val botId: String,
    val stepIndex: Int,
    val pendingUserPrompt: String,
    val transcript: List<ChatTurnMessage>,
    val status: String, // "RUNNING" | "WAITING_APPROVAL" | "DONE" | "FAILED"
)

interface CheckpointStore {
    fun save(checkpoint: TurnCheckpoint)
    fun load(threadId: String): TurnCheckpoint?
    fun listInterrupted(): List<TurnCheckpoint> = emptyList()
    fun clear(threadId: String)
}

class InMemoryCheckpointStore : CheckpointStore {
    private val map = LinkedHashMap<String, TurnCheckpoint>()
    override fun save(checkpoint: TurnCheckpoint) { synchronized(map) { map[checkpoint.threadId] = checkpoint } }
    override fun load(threadId: String): TurnCheckpoint? = synchronized(map) { map[threadId] }
    override fun listInterrupted(): List<TurnCheckpoint> = synchronized(map) {
        map.values.filter { it.status == "RUNNING" || it.status == "WAITING_APPROVAL" }
    }
    override fun clear(threadId: String) { synchronized(map) { map.remove(threadId) } }
}

/**
 * Durable JSON file-backed checkpoint store surviving app crashes/process kills.
 */
class FileBackedCheckpointStore(private val dir: File) : CheckpointStore {
    private val json = Json { ignoreUnknownKeys = true }

    init {
        if (!dir.exists()) dir.mkdirs()
    }

    override fun save(checkpoint: TurnCheckpoint) {
        File(dir, "${safeName(checkpoint.threadId)}.json").writeText(json.encodeToString(checkpoint))
    }

    override fun load(threadId: String): TurnCheckpoint? {
        val f = File(dir, "${safeName(threadId)}.json")
        if (!f.isFile) return null
        return runCatching { json.decodeFromString<TurnCheckpoint>(f.readText()) }.getOrNull()
    }

    override fun listInterrupted(): List<TurnCheckpoint> =
        dir.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "json" }
            .mapNotNull { runCatching { json.decodeFromString<TurnCheckpoint>(it.readText()) }.getOrNull() }
            .filter { it.status == "RUNNING" || it.status == "WAITING_APPROVAL" }

    override fun clear(threadId: String) {
        File(dir, "${safeName(threadId)}.json").delete()
    }

    private fun safeName(id: String): String = id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
}

/**
 * Coordinates `@mention` routing across a group of specialized bots, sharing a single active
 * local SLM slot sequentially so 4 GB phones never OOM during multi-bot collaboration.
 */
class GroupCoordinator(
    private val botsById: Map<String, BotProfile>,
) {
    private val mentionRegex = Regex("@([\\p{L}0-9_-]+)")

    fun resolveTargetBots(prompt: String, defaultBotId: String): List<BotProfile> {
        val matches = mentionRegex.findAll(prompt).map { it.groupValues[1].lowercase() }.toList()
        if (matches.isEmpty()) return listOfNotNull(botsById[defaultBotId])

        val resolved = matches.mapNotNull { handle ->
            botsById.values.firstOrNull {
                it.id.lowercase() == handle || it.name.lowercase().replace(" ", "") == handle
            }
        }.distinctBy { it.id }

        return resolved.ifEmpty { listOfNotNull(botsById[defaultBotId]) }
    }
}

/**
 * Executes an agent turn (`Observe -> Filter -> Inject Learnings -> Reason -> Policy/Approval -> Act -> Checkpoint`)
 * while broadcasting live avatar states (`idle`, `thinking`, `searching`, `coding`, `alerting`, `finished`, `failed`).
 */
class AgentOrchestrator(
    private val router: HybridBrainRouter,
    private val toolFilter: ToolFilter,
    private val policyEngine: PolicyEngine,
    private val approvalBroker: ApprovalBroker,
    private val auditTrail: AuditTrail,
    private val instinctStore: InstinctStore,
    private val reflectionEngine: IdleReflectionEngine,
    private val failureJournal: FailureJournal,
    private val calibrator: ModelCalibrator,
    private val checkpointStore: CheckpointStore = InMemoryCheckpointStore(),
    private val tools: List<AgentTool> = emptyList(),
    private val onRememberBotRule: ((botId: String, toolName: String, category: ToolCategory, taint: TaintOrigin) -> Unit)? = null,
    private val customContextProvider: ((botId: String, userPrompt: String) -> String)? = null,
    private val preLlmRouter: PreLlmIntentRouter = PreLlmIntentRouter(),
    private val chainedAuditLog: HashChainedAuditLog = HashChainedAuditLog(),
) {
    private val _botVisualStates = MutableStateFlow<Map<String, String>>(emptyMap())
    val botVisualStates: StateFlow<Map<String, String>> = _botVisualStates.asStateFlow()

    private val _liveExecutionSteps = MutableStateFlow<List<AgentExecutionStep>>(emptyList())
    val liveExecutionSteps: StateFlow<List<AgentExecutionStep>> = _liveExecutionSteps.asStateFlow()

    private val _liveStreamingText = MutableStateFlow("")
    val liveStreamingText: StateFlow<String> = _liveStreamingText.asStateFlow()

    private val _lastTokensPerSec = MutableStateFlow(0.0)
    val lastTokensPerSec: StateFlow<Double> = _lastTokensPerSec.asStateFlow()

    private val dynamicTools = CopyOnWriteArrayList<AgentTool>()

    fun setDynamicTools(extraTools: List<AgentTool>) {
        dynamicTools.clear()
        dynamicTools.addAll(extraTools)
    }

    private fun currentTools(): List<AgentTool> {
        if (dynamicTools.isEmpty()) return tools
        val merged = LinkedHashMap<String, AgentTool>()
        for (t in tools) merged[t.spec.name] = t
        for (t in dynamicTools) merged[t.spec.name] = t
        return merged.values.toList()
    }

    suspend fun runTurn(
        threadId: String,
        bot: BotProfile,
        userPrompt: String,
        history: List<ThreadMessage> = emptyList(),
        taskCategory: String = "general",
        maxSteps: Int = 6,
        attachmentPaths: List<String> = emptyList(),
        initialTaint: TaintOrigin = TaintOrigin.TRUSTED_USER,
    ): Result<ThreadMessage> {
        setAvatarState(bot.id, "thinking")
        val recordedSteps = mutableListOf<AgentExecutionStep>()
        var completedNormally = false
        fun pushStep(step: AgentExecutionStep): Int {
            recordedSteps += step
            _liveExecutionSteps.value = recordedSteps.toList()
            return recordedSteps.lastIndex
        }
        fun updateStep(idx: Int, transform: (AgentExecutionStep) -> AgentExecutionStep) {
            if (idx in recordedSteps.indices) {
                recordedSteps[idx] = transform(recordedSteps[idx])
                _liveExecutionSteps.value = recordedSteps.toList()
            }
        }

        try {
            val availableTools = currentTools()
        val toolsByName = availableTools.associateBy { it.spec.name }

        // Zero-LLM Direct Fast-Path for explicit image generation requests:
        // skips loading/running llama.cpp (~10–30s + ~1.5 GB RAM) and jumps straight into stable-diffusion.cpp!
        val directImagePrompt = if (attachmentPaths.isEmpty()) toolFilter.extractDirectImagePrompt(userPrompt) else null
        val imageTool = toolsByName["generate_image"]?.takeIf { bot.allowedTools == null || "generate_image" in bot.allowedTools }
        if (directImagePrompt != null && imageTool != null) {
            val imgArgs = kotlinx.serialization.json.buildJsonObject {
                put("prompt", kotlinx.serialization.json.JsonPrimitive(directImagePrompt))
            }
            val decision = policyEngine.evaluate(
                toolName = imageTool.spec.name,
                category = imageTool.spec.category,
                policy = bot.policyConfig,
                taint = TaintOrigin.TRUSTED_USER,
            )
            if (decision == PermissionDecision.ALLOW) {
                setAvatarState(bot.id, "working")
                val stepIdx = pushStep(
                    AgentExecutionStep(
                        kind = "TOOL",
                        title = "Generando imagen directamente (sin espera de LLM)",
                        detail = directImagePrompt.take(180),
                        status = "RUNNING",
                    )
                )
                val started = System.currentTimeMillis()
                val execResult = runCatching { imageTool.execute(imgArgs) }.getOrElse { err ->
                    if (err is CancellationException) throw err
                    ToolExecutionResult(imageTool.spec.name, false, "Error generando imagen: ${err.message}")
                }
                val elapsed = System.currentTimeMillis() - started
                updateStep(stepIdx) {
                    it.copy(
                        status = if (execResult.success) "DONE" else "ERROR",
                        durationMs = elapsed,
                        detail = execResult.output.trim().take(180),
                    )
                }
                auditTrail.record(
                    AuditEntry(
                        botId = bot.id,
                        toolName = imageTool.spec.name,
                        category = imageTool.spec.category,
                        argumentsSanitized = imgArgs.toString(),
                        taint = execResult.taint,
                        decision = decision.name,
                        outcome = if (execResult.success) "SUCCESS" else "ERROR",
                        durationMs = elapsed,
                    )
                )
                chainedAuditLog.append(
                    actor = bot.id,
                    action = "tool:${imageTool.spec.name}",
                    target = imageTool.spec.category.name,
                    outcome = if (execResult.success) "SUCCESS" else "ERROR",
                    detail = "${decision.name} · ${elapsed}ms · $imgArgs",
                )
                val replyText = if (execResult.success) {
                    ToolArgumentGuard.formatDeterministicConfirmation(imageTool.spec.name, execResult.output)
                } else {
                    execResult.output.ifBlank { "No se pudo generar la imagen." }
                }
                completedNormally = true
                setAvatarState(bot.id, if (execResult.success) "finished" else "failed")
                return Result.success(
                    ThreadMessage(
                        threadId = threadId,
                        senderId = bot.id,
                        senderName = bot.name,
                        isUser = false,
                        content = replyText,
                        cardType = if (execResult.artifactsProduced.any { it.endsWith(".png", true) || it.endsWith(".ppm", true) }) {
                            MessageCardType.IMAGE
                        } else {
                            MessageCardType.NONE
                        },
                        attachmentPaths = execResult.artifactsProduced,
                        executionSteps = recordedSteps.toList(),
                    )
                )
            }
        }

        val epistemicRisk = EpistemicGuard.classifyEpistemicRisk(userPrompt)
        val directWebQuery = if (attachmentPaths.isEmpty()) toolFilter.extractDirectWebSearchQuery(userPrompt) else null
        val webSearchTool = toolsByName["web_search"]?.takeIf { bot.allowedTools == null || "web_search" in bot.allowedTools }
        var preFetchedWebObservation: String? = null
        var sawHighRiskUntrusted = false
        val collectedWebUrls = linkedSetOf<String>()

        val deterministicFallbackCall = if (attachmentPaths.isEmpty() && directWebQuery == null) {
            StarterLocalAssistant.extractUnambiguousToolCall(
                userPrompt = userPrompt,
                availableTools = availableTools.map { it.spec.name }.toSet(),
            )
        } else {
            null
        }
        val resolvedWebQuery = directWebQuery ?: if (
            attachmentPaths.isEmpty() &&
            epistemicRisk == EpistemicRisk.FALSE_PREMISE_RISK &&
            webSearchTool != null
        ) {
            EpistemicGuard.extractFactCheckQuery(userPrompt)
        } else {
            null
        }
        if (resolvedWebQuery != null && webSearchTool != null) {
            val decision = policyEngine.evaluate(
                toolName = webSearchTool.spec.name,
                category = webSearchTool.spec.category,
                policy = bot.policyConfig,
                taint = TaintOrigin.TRUSTED_USER,
            )
            if (decision == PermissionDecision.ALLOW) {
                setAvatarState(bot.id, "searching")
                val webStepIdx = pushStep(
                    AgentExecutionStep(
                        kind = "TOOL",
                        title = "Buscando en internet",
                        detail = resolvedWebQuery.take(180),
                        status = "RUNNING",
                    )
                )
                val started = System.currentTimeMillis()
                val webArgs = kotlinx.serialization.json.buildJsonObject {
                    put("query", kotlinx.serialization.json.JsonPrimitive(resolvedWebQuery))
                }
                val webRes = runCatching { webSearchTool.execute(webArgs) }.getOrElse { err ->
                    if (err is CancellationException) throw err
                    ToolExecutionResult(webSearchTool.spec.name, false, "Error buscando en internet: ${err.message}", TaintOrigin.UNTRUSTED_WEB)
                }
                val elapsed = System.currentTimeMillis() - started
                updateStep(webStepIdx) {
                    it.copy(
                        status = if (webRes.success) "DONE" else "ERROR",
                        durationMs = elapsed,
                        detail = if (webRes.webSources.isNotEmpty()) {
                            "$resolvedWebQuery\n→ ${webRes.webSources.size} fuentes verificadas"
                        } else {
                            webRes.output.take(180)
                        },
                        sourceLinks = webRes.webSources,
                    )
                }
                auditTrail.record(
                    AuditEntry(
                        botId = bot.id,
                        toolName = webSearchTool.spec.name,
                        category = webSearchTool.spec.category,
                        argumentsSanitized = webArgs.toString(),
                        taint = TaintOrigin.UNTRUSTED_WEB,
                        decision = decision.name,
                        outcome = if (webRes.success) "SUCCESS" else "ERROR",
                        durationMs = elapsed,
                    )
                )
                chainedAuditLog.append(
                    actor = bot.id,
                    action = "tool:${webSearchTool.spec.name}",
                    target = webSearchTool.spec.category.name,
                    outcome = if (webRes.success) "SUCCESS" else "ERROR",
                    detail = "${decision.name} · ${elapsed}ms · ${webRes.webSources.size} fuentes",
                )
                if (webRes.success && webRes.output.isNotBlank()) {
                    webRes.webSources.forEach { src -> if (src.url.isNotBlank()) collectedWebUrls += src.url }
                    val risk = PromptGuard.detectInjectionRisk(webRes.output)
                    preFetchedWebObservation = if (risk.isHighRisk) {
                        sawHighRiskUntrusted = true
                        PromptGuard.wrapObservation(webSearchTool.spec.name, webRes.output.take(1400), TaintOrigin.UNTRUSTED_WEB).wrappedText
                    } else {
                        PromptGuard.normalizeForSecurityScan(webRes.output).take(1400)
                    }
                }
            }
        }

        val routingPlan = if (availableTools.isNotEmpty()) {
            preLlmRouter.route(userPrompt, availableTools)
        } else {
            null
        }
        val prioritizedTools = if (routingPlan != null && routingPlan.narrowedToolNames.isNotEmpty()) {
            val preferred = routingPlan.narrowedToolNames.toSet()
            availableTools.sortedByDescending { if (it.spec.name in preferred) 1 else 0 }
        } else {
            availableTools
        }
        val selectedTools = when {
            preFetchedWebObservation != null -> emptyList()
            (epistemicRisk == EpistemicRisk.LOGIC_TRAP_RISK || isConceptualOrDebugQuestion(userPrompt)) &&
                directWebQuery == null &&
                deterministicFallbackCall == null -> emptyList()
            else -> toolFilter.selectTopTools(userPrompt, prioritizedTools, bot.allowedTools, maxTools = 3)
        }
        val gbnf = if (selectedTools.isNotEmpty()) GbnfSchemaGenerator.generateToolOrTextGrammar(selectedTools.map { it.spec }) else null
        val step0NativeThinking = shouldEnableNativeThinking(
            userPrompt = userPrompt,
            epistemicRisk = epistemicRisk,
            selectedTools = selectedTools,
            gbnf = gbnf,
            preFetchedWebObservation = preFetchedWebObservation,
            brainConfig = bot.brainConfig,
        )

        val planIdx = pushStep(
            AgentExecutionStep(
                kind = "PLAN",
                title = "Planificando respuesta",
                detail = if (selectedTools.isEmpty()) "Modo directo local" else "Herramientas listas: ${selectedTools.joinToString(", ") { it.spec.name }}",
                status = "RUNNING",
            )
        )
        val planStarted = System.currentTimeMillis()

        val learnedRules = instinctStore.activeRulesForPrompt(bot.id, maxChars = 400)
        val priorLessons = reflectionEngine.relevantLessons(userPrompt, limit = 1)
        val customUserContext = customContextProvider?.invoke(bot.id, userPrompt)?.trim().orEmpty()

        val systemBlock = buildString {
            appendLine(bot.systemPrompt)
            appendLine("Directrices: eres un asistente personal versátil y claro en español. Responde preguntas generales, cultura, estudio, código y ayuda diaria con naturalidad y detalle útil (da respuestas completas y bien desarrolladas salvo que el usuario pida brevedad); no inventes datos de archivos locales ni páginas web que no hayas consultado. Si el usuario pide información actual, noticias, precios o datos que no conoces con certeza, usa web_search y cita únicamente las URLs reales devueltas.")
            appendLine(EpistemicGuard.buildAntiHallucinationSystemRules())
            if (routingPlan != null && routingPlan.route != IntentRoute.GENERAL_CHAT) {
                appendLine(routingPlan.groundingHintBlock)
            }
            if (customUserContext.isNotEmpty()) {
                appendLine("\n$customUserContext")
            }
            if (learnedRules.isNotEmpty()) {
                appendLine("\n[Reglas]")
                learnedRules.forEach { appendLine("- ${it.ruleText}") }
            }
            if (priorLessons.isNotEmpty()) {
                appendLine("\n[Evitar]")
                priorLessons.forEach { appendLine("- ${it.symptom} -> ${it.fix}") }
            }
        }

        val compressedHistory = HistoryCompressor.compress(
            turns = history.map { (if (it.isUser) "user" else "assistant") to it.content },
            tokenBudget = 550,
            minRecentTurns = 4,
        )
        val systemWithSessionMemory = if (compressedHistory.memorySummary.isNotBlank()) {
            "$systemBlock\n\n${compressedHistory.memorySummary}"
        } else {
            systemBlock
        }
        val transcript = mutableListOf(ChatTurnMessage("system", systemWithSessionMemory))
        // Keep recent turns tightly bounded for low-end mobile prefill speed (never more than 6 raw turns)
        val recentTurns = history.takeLast(compressedHistory.keptRecent.size.coerceIn(1, 6))
        for (h in recentTurns) {
            val trimmedContent = if (h.content.length > 600) h.content.take(600) + "…" else h.content
            transcript += ChatTurnMessage(
                role = if (h.isUser) "user" else "assistant",
                content = trimmedContent,
                imagePaths = h.attachmentPaths,
            )
        }
        val effectiveUserPrompt = if (PromptGuard.isUntrusted(initialTaint)) {
            PromptGuard.wrapObservation("peer_input", userPrompt, initialTaint).wrappedText
        } else {
            userPrompt
        }
        val compactedUserPrompt = if (
            effectiveUserPrompt.length > 3600 &&
            bot.brainConfig.mode != BrainMode.API_ONLY &&
            bot.brainConfig.apiKey.isBlank()
        ) {
            effectiveUserPrompt.take(1800) +
                "\n\n[... ${effectiveUserPrompt.length - 3200} caracteres intermedios compactados para modelo local ...]\n\n" +
                effectiveUserPrompt.takeLast(1400)
        } else {
            effectiveUserPrompt
        }
        val turnHint = EpistemicGuard.buildTurnGroundingHint(
            risk = epistemicRisk,
            hasVerifiedObservation = preFetchedWebObservation != null,
            userPrompt = userPrompt,
        )
        val finalUserTurn = when {
            preFetchedWebObservation != null && epistemicRisk == EpistemicRisk.FALSE_PREMISE_RISK ->
                "HECHOS VERIFICADOS EN LA WEB:\n$preFetchedWebObservation\n\n" +
                    "PREGUNTA DEL USUARIO: $compactedUserPrompt\n\n" +
                    "INSTRUCCIÓN: Compara la pregunta con HECHOS VERIFICADOS arriba. Si la afirmación del usuario es falsa o imposible según HECHOS VERIFICADOS, empieza DIRECTAMENTE con 'Falso: ' o 'No, ' y corrige el error con las fuentes de arriba (jamás digas que los hechos la confirman cuando la desmienten)."
            preFetchedWebObservation != null ->
                "HECHOS VERIFICADOS EN LA WEB:\n$preFetchedWebObservation\n\n" +
                    "PREGUNTA DEL USUARIO: $compactedUserPrompt\n\n" +
                    "INSTRUCCIÓN: Resume en español de forma clara y directa la información verificada arriba y cita únicamente las URLs reales incluidas arriba (sin inventar enlaces)."
            turnHint != null ->
                "$turnHint\n\nPREGUNTA DEL USUARIO: $compactedUserPrompt"
            else -> compactedUserPrompt
        }
        transcript += ChatTurnMessage("user", finalUserTurn, imagePaths = attachmentPaths)

        var lastTaint = initialTaint
        var finalText = ""
        var lastToolName: String? = null
        var lastToolOutput = ""
        val producedAttachments = mutableListOf<String>()

        for (step in 0 until maxSteps) {
            checkpointStore.save(TurnCheckpoint(threadId, bot.id, step, userPrompt, transcript.toList(), "RUNNING"))

            val totalChars = transcript.sumOf { it.content.length }
            val backend = router.chooseBackend(bot.brainConfig, taskCategory, totalChars)
            val useThinkingThisStep = step == 0 && step0NativeThinking
            val stepMessages = if (useThinkingThisStep) {
                transcript.mapIndexed { idx, msg ->
                    if (idx == 0 && msg.role == "system") {
                        msg.copy(
                            content = msg.content +
                                "\nRazonamiento interno: analiza primero brevemente dentro de <think> (máximo 3 frases directas) verificando lógica, código o datos, cierra </think> enseguida y responde 100% en español claro."
                        )
                    } else {
                        msg
                    }
                }
            } else {
                transcript
            }
            val isMicroAppStep = stepMessages.lastOrNull { it.role == "user" }
                ?.content?.contains("[MODO MICRO-APP INLINE]") == true
            val adaptiveTemp = when {
                preFetchedWebObservation != null -> bot.brainConfig.temperature.coerceAtMost(0.10)
                epistemicRisk != EpistemicRisk.NORMAL -> bot.brainConfig.temperature.coerceAtMost(0.12)
                step > 0 -> bot.brainConfig.temperature.coerceAtMost(0.12)
                isMicroAppStep -> bot.brainConfig.temperature.coerceAtMost(0.45)
                else -> bot.brainConfig.temperature
            }
            val effectiveMaxTokens = when {
                isMicroAppStep -> maxOf(bot.brainConfig.maxTokens, 1280)
                useThinkingThisStep -> maxOf(bot.brainConfig.maxTokens, 768)
                else -> bot.brainConfig.maxTokens
            }
            val req = LlmRequest(
                messages = stepMessages,
                tools = selectedTools.map { it.spec },
                gbnfGrammar = if (backend is LocalSlotLlmBackend && !transcript.any { it.imagePaths.isNotEmpty() }) gbnf else null,
                temperature = adaptiveTemp,
                maxTokens = effectiveMaxTokens,
                taskCategory = taskCategory,
                enableThinking = useThinkingThisStep,
            )

            var completed: LlmStreamEvent.Completed? = null
            var failure: Throwable? = null
            val streamBuf = StringBuilder()
            _liveStreamingText.value = ""
            backend.streamCompletion(req, bot.brainConfig).collect { ev ->
                when (ev) {
                    is LlmStreamEvent.TokenDelta -> {
                        streamBuf.append(ev.text)
                        val rawPartial = streamBuf.toString()
                        val closeThinkIdx = rawPartial.lastIndexOf("</think>", ignoreCase = true)
                        val afterThink = if (closeThinkIdx >= 0) {
                            setAvatarState(bot.id, "streaming")
                            rawPartial.substring(closeThinkIdx + "</think>".length)
                        } else {
                            val trimmedPartial = rawPartial.trimStart()
                            if (trimmedPartial.contains("<think", ignoreCase = true) ||
                                (trimmedPartial.startsWith("<") && trimmedPartial.length < 8)
                            ) {
                                setAvatarState(bot.id, "thinking")
                                ""
                            } else {
                                setAvatarState(bot.id, "streaming")
                                rawPartial
                            }
                        }
                        // Never flash raw <tool_call> XML/JSON payloads to the user while streaming
                        val toolTagIdx = afterThink.indexOf("<tool_call", ignoreCase = true)
                        val cleanVisible = if (toolTagIdx >= 0) afterThink.substring(0, toolTagIdx) else afterThink
                        _liveStreamingText.value = cleanVisible.trimStart()
                    }
                    is LlmStreamEvent.Completed -> completed = ev
                    is LlmStreamEvent.Failed -> failure = ev.error
                }
            }

            if (failure != null) {
                updateStep(planIdx) { it.copy(status = "ERROR", durationMs = System.currentTimeMillis() - planStarted) }
                _liveExecutionSteps.value = emptyList()
                _liveStreamingText.value = ""
                calibrator.recordRun(bot.brainConfig.localModelId, taskCategory, succeededFirstTry = false, retriesUsed = 1, tokensPerSec = 0.0)
                failureJournal.record(
                    FailureEntry(
                        botId = bot.id,
                        modelId = bot.brainConfig.localModelId,
                        taskCategory = taskCategory,
                        toolName = null,
                        kind = FailureKind.MODEL_LOW_CONFIDENCE,
                        symptom = failure?.message ?: "Model execution error",
                    )
                )
                setAvatarState(bot.id, "failed")
                checkpointStore.save(TurnCheckpoint(threadId, bot.id, step, userPrompt, transcript.toList(), "FAILED"))
                return Result.failure(failure!!)
            }

            val done = completed ?: run {
                updateStep(planIdx) { it.copy(status = "ERROR", durationMs = System.currentTimeMillis() - planStarted) }
                setAvatarState(bot.id, "failed")
                checkpointStore.save(TurnCheckpoint(threadId, bot.id, step, userPrompt, transcript.toList(), "FAILED"))
                return Result.failure(IllegalStateException("El motor no devolvió una respuesta completa."))
            }
            val parsedTool = done.parsedToolCall
            val toolCall = if (parsedTool == null && step == 0 && deterministicFallbackCall != null) {
                deterministicFallbackCall
            } else {
                parsedTool
            }
            if (step == 0) {
                updateStep(planIdx) {
                    it.copy(
                        status = "DONE",
                        durationMs = System.currentTimeMillis() - planStarted,
                        detail = if (toolCall != null) "Elegida herramienta: ${toolCall.name}" else "Respuesta directa sin herramientas externas",
                    )
                }
            }
            if (toolCall == null) {
                val (capturedThought, initialVisible) = extractThinkingAndVisible(done.fullText)
                if (capturedThought.isNotBlank()) {
                    pushStep(
                        AgentExecutionStep(
                            kind = "PLAN",
                            title = "Razonamiento paso a paso",
                            detail = capturedThought.take(500),
                            status = "DONE",
                        )
                    )
                }
                var resolvedVisible = initialVisible
                if (resolvedVisible.isBlank() && capturedThought.isNotBlank()) {
                    val recoveryReq = LlmRequest(
                        messages = listOf(
                            ChatTurnMessage("system", "Entrega directamente la respuesta final en español claro, preciso y completo siguiendo las verificaciones dadas. No uses etiquetas XML."),
                            ChatTurnMessage("user", "$finalUserTurn\n\nAnálisis previo:\n${capturedThought.takeLast(500)}\n\nRespuesta final directa en español:"),
                        ),
                        tools = emptyList(),
                        temperature = 0.10,
                        maxTokens = 320,
                        taskCategory = taskCategory,
                        enableThinking = false,
                    )
                    var recoveredText = ""
                    runCatching {
                        backend.streamCompletion(recoveryReq, bot.brainConfig).collect { ev ->
                            if (ev is LlmStreamEvent.Completed) {
                                recoveredText = extractThinkingAndVisible(ev.fullText).second
                                    .ifBlank { ev.fullText.replace(Regex("(?is)</?think>"), "").trim() }
                            }
                        }
                    }
                    if (recoveredText.isNotBlank()) {
                        resolvedVisible = recoveredText
                    }
                }
                if (resolvedVisible.isNotBlank() &&
                    resolvedVisible.length >= (effectiveMaxTokens * 2.6).toInt().coerceAtLeast(320) &&
                    !resolvedVisible.trimEnd().let { it.endsWith('.') || it.endsWith('!') || it.endsWith('?') || it.endsWith("```") || it.endsWith("</html>") }
                ) {
                    pushStep(
                        AgentExecutionStep(
                            kind = "PLAN",
                            title = "Continuando respuesta larga...",
                            detail = "Se alcanzó el límite del turno; compactando contexto y continuando.",
                            status = "RUNNING",
                        )
                    )
                    val contReq = LlmRequest(
                        messages = listOf(
                            ChatTurnMessage("system", "Continúa EXACTAMENTE desde donde se cortó el texto anterior. NO repitas frases previas ni saludos."),
                            ChatTurnMessage("user", "Último fragmento generado:\n${resolvedVisible.takeLast(220)}\n\nContinúa directamente:"),
                        ),
                        tools = emptyList(),
                        temperature = adaptiveTemp.coerceAtMost(0.35),
                        maxTokens = 640,
                        taskCategory = taskCategory,
                        enableThinking = false,
                    )
                    val contBuf = StringBuilder()
                    runCatching {
                        backend.streamCompletion(contReq, bot.brainConfig).collect { ev ->
                            if (ev is LlmStreamEvent.TokenDelta) {
                                contBuf.append(ev.text)
                                _liveStreamingText.value = "$resolvedVisible${contBuf}"
                            }
                        }
                    }
                    val (_, contVisible) = extractThinkingAndVisible(contBuf.toString())
                    if (contVisible.isNotBlank()) {
                        resolvedVisible = resolvedVisible + contVisible
                    }
                }
                finalText = resolvedVisible
                if (done.tokensPerSec > 0.0) {
                    _lastTokensPerSec.value = done.tokensPerSec
                }
                calibrator.recordRun(bot.brainConfig.localModelId, taskCategory, succeededFirstTry = step == 0, retriesUsed = step, tokensPerSec = done.tokensPerSec)
                break
            }
            _liveStreamingText.value = ""

            val tool = toolsByName[toolCall.name]
            if (tool == null) {
                failureJournal.record(
                    FailureEntry(
                        botId = bot.id,
                        modelId = bot.brainConfig.localModelId,
                        taskCategory = taskCategory,
                        toolName = toolCall.name,
                        kind = FailureKind.GBNF_RETRY,
                        symptom = "Herramienta desconocida '${toolCall.name}'",
                    )
                )
                transcript += ChatTurnMessage("tool", "Error: herramienta '${toolCall.name}' no disponible.")
                continue
            }

            // Code validates and repairs small-SLM tool arguments before policy check or approval hash binding
            var repairedArgs = ToolArgumentGuard.validateAndRepair(tool.spec.name, toolCall.arguments, userPrompt)
            if (tool.spec.name == "create_pdf_document" &&
                repairedArgs["content"]?.toString()?.trim('"').isNullOrBlank()
            ) {
                val pdfTitle = repairedArgs["title"]?.toString()?.trim('"').orEmpty().ifBlank { "Documento" }
                val draftReq = LlmRequest(
                    messages = listOf(
                        ChatTurnMessage("system", "Redacta un informe claro, verídico y estructurado en español con 4 secciones y viñetas prácticas. No inventes estadísticas falsas."),
                        ChatTurnMessage("user", "Escribe el contenido completo para un informe titulado: $pdfTitle"),
                    ),
                    tools = emptyList(),
                    temperature = 0.2,
                    maxTokens = 450,
                    taskCategory = "writing",
                )
                val draftBackend = router.chooseBackend(bot.brainConfig, "writing", pdfTitle.length)
                var generatedDraft = ""
                runCatching {
                    draftBackend.streamCompletion(draftReq, bot.brainConfig).collect { ev ->
                        if (ev is LlmStreamEvent.Completed) generatedDraft = ev.fullText.trim()
                    }
                }
                val safeDraft = generatedDraft
                    .replace(Regex("(?s)<think>.*?</think>"), "")
                    .trim()
                    .ifBlank { "# $pdfTitle\n\n- Puntos clave y guía práctica generada con HandPilot." }
                repairedArgs = kotlinx.serialization.json.buildJsonObject {
                    put("title", kotlinx.serialization.json.JsonPrimitive(pdfTitle))
                    put("content", kotlinx.serialization.json.JsonPrimitive(safeDraft))
                }
            }

            // Policy & Approval gate check before running any tool
            val decision = policyEngine.evaluate(tool.spec.name, tool.spec.category, bot.policyConfig, lastTaint)
            if (decision == PermissionDecision.DENY) {
                transcript += ChatTurnMessage("tool", "Acción bloqueada por política de seguridad para ${tool.spec.name}.")
                continue
            }
            if (decision == PermissionDecision.ASK_APPROVAL) {
                setAvatarState(bot.id, "alerting")
                checkpointStore.save(TurnCheckpoint(threadId, bot.id, step, userPrompt, transcript.toList(), "WAITING_APPROVAL"))
                val approval = approvalBroker.requestApproval(
                    ApprovalRequest(
                        botId = bot.id,
                        botName = bot.name,
                        toolName = tool.spec.name,
                        category = tool.spec.category,
                        summary = humanToolStepTitle(tool.spec.name),
                        argumentsPreview = repairedArgs.toString(),
                        taint = lastTaint,
                    )
                )
                if (approval == ApprovalResolution.APPROVED_REMEMBER_BOT) {
                    onRememberBotRule?.invoke(bot.id, tool.spec.name, tool.spec.category, lastTaint)
                }
                if (approval != ApprovalResolution.APPROVED_ONCE && approval != ApprovalResolution.APPROVED_REMEMBER_BOT) {
                    setAvatarState(bot.id, "blocked")
                    transcript += ChatTurnMessage("tool", "El usuario rechazó ejecutar ${tool.spec.name}.")
                    continue
                }
            }

            setAvatarState(bot.id, visualStateForTool(tool.spec.name))
            val isCodeTool = tool.spec.name == "code_calc" || tool.spec.name == "shell_exec"
            val previewDetail = formatToolStepDetail(tool.spec.name, repairedArgs)
            val toolStepIdx = pushStep(
                AgentExecutionStep(
                    kind = if (isCodeTool) "CODE" else "TOOL",
                    title = humanToolStepTitle(tool.spec.name),
                    detail = previewDetail,
                    status = "RUNNING",
                )
            )
            val started = System.currentTimeMillis()
            val execResult = runCatching { tool.execute(repairedArgs) }.getOrElse { err ->
                if (err is CancellationException) throw err
                ToolExecutionResult(tool.spec.name, false, "Error ejecutando ${tool.spec.name}: ${err.message}")
            }
            val elapsed = System.currentTimeMillis() - started
            val outSnippet = execResult.output.trim().take(180)
            updateStep(toolStepIdx) {
                it.copy(
                    status = if (execResult.success) "DONE" else "ERROR",
                    durationMs = elapsed,
                    detail = if (outSnippet.isNotBlank()) "$previewDetail\n→ $outSnippet" else previewDetail,
                    sourceLinks = execResult.webSources,
                )
            }

            auditTrail.record(
                AuditEntry(
                    botId = bot.id,
                    toolName = tool.spec.name,
                    category = tool.spec.category,
                    argumentsSanitized = repairedArgs.toString(),
                    taint = execResult.taint,
                    decision = decision.name,
                    outcome = if (execResult.success) "SUCCESS" else "ERROR",
                    durationMs = elapsed,
                )
            )
            chainedAuditLog.append(
                actor = bot.id,
                action = "tool:${tool.spec.name}",
                target = tool.spec.category.name,
                outcome = if (execResult.success) "SUCCESS" else "ERROR",
                detail = "${decision.name} · ${elapsed}ms · $repairedArgs",
            )

            if (!execResult.success) {
                failureJournal.record(
                    FailureEntry(
                        botId = bot.id,
                        modelId = bot.brainConfig.localModelId,
                        taskCategory = taskCategory,
                        toolName = tool.spec.name,
                        kind = FailureKind.TOOL_ERROR,
                        symptom = execResult.output.take(300),
                        taint = execResult.taint,
                    )
                )
            }

            producedAttachments += execResult.artifactsProduced
            execResult.webSources.forEach { src -> if (src.url.isNotBlank()) collectedWebUrls += src.url }
            if (execResult.output.isNotBlank()) {
                lastToolName = tool.spec.name
                lastToolOutput = execResult.output.trim()
            }
            if (PromptGuard.isUntrusted(execResult.taint)) {
                lastTaint = execResult.taint
            }

            // Trusted local action tools finish deterministically in 1 LLM call (cuts latency & avoids hallucinated confirmations)
            if (execResult.success &&
                tool.spec.name in ToolArgumentGuard.DETERMINISTIC_CONFIRMATION_TOOLS &&
                !PromptGuard.isUntrusted(execResult.taint) &&
                execResult.output.isNotBlank()
            ) {
                finalText = ToolArgumentGuard.formatDeterministicConfirmation(tool.spec.name, execResult.output)
                calibrator.recordRun(bot.brainConfig.localModelId, taskCategory, succeededFirstTry = step == 0, retriesUsed = step, tokensPerSec = done.tokensPerSec)
                break
            }
            if (!execResult.success && tool.spec.name == "workspace_read") {
                finalText = "No encontré ese archivo en tu workspace ni en Descargas/Documentos, así que no puedo resumirlo sin inventar contenido. Guárdalo primero en la app o indícame la ruta exacta."
                calibrator.recordRun(bot.brainConfig.localModelId, taskCategory, succeededFirstTry = step == 0, retriesUsed = step, tokensPerSec = done.tokensPerSec)
                break
            }

            val observation = PromptGuard.wrapObservation(tool.spec.name, execResult.output, execResult.taint)
            if (observation.injectionRiskScore >= 50) {
                sawHighRiskUntrusted = true
            }
            transcript += ChatTurnMessage("assistant", "<tool_call>{\"name\":\"${toolCall.name}\",\"arguments\":${repairedArgs}}</tool_call>")
            transcript += ChatTurnMessage("tool", observation.wrappedText)
            setAvatarState(bot.id, "thinking")
        }

        if (finalText.isBlank()) {
            finalText = lastToolOutput.ifBlank { "Completé los pasos solicitados." }
        }
        finalText = EpistemicGuard.verifyToolOutputConsistency(finalText, lastToolName, lastToolOutput)
        finalText = EpistemicGuard.sanitizeAndVerifyReply(finalText, epistemicRisk, collectedWebUrls)
        // Idea #6: Optional Multi-Pass "Critical Council" Epistemic Auditor for high-stakes verification
        if (bot.brainConfig.criticalCouncilMode &&
            lastToolName == null &&
            finalText.length >= 40 &&
            epistemicRisk != EpistemicRisk.PRIVACY_UNAVAILABLE
        ) {
            val auditBackend = router.chooseBackend(bot.brainConfig, "verification", finalText.length)
            val auditReq = LlmRequest(
                messages = listOf(
                    ChatTurnMessage(
                        "system",
                        "Eres un Juez Epistémico escéptico. Revisa la respuesta candidata buscando errores matemáticos, premisas falsas o contradicciones. Si es correcta, responde exactamente 'CONSENSUS_OK: <1 frase breve>'. Si hay un error claro, responde 'CORRECCION: <respuesta corregida en español>'.",
                    ),
                    ChatTurnMessage("user", "Pregunta: $userPrompt\n\nRespuesta candidata:\n$finalText"),
                ),
                tools = emptyList(),
                temperature = 0.05,
                maxTokens = 260,
                taskCategory = "verification",
                enableThinking = false,
            )
            var verdictText = ""
            runCatching {
                auditBackend.streamCompletion(auditReq, bot.brainConfig).collect { ev ->
                    if (ev is LlmStreamEvent.Completed) {
                        verdictText = extractThinkingAndVisible(ev.fullText).second.trim()
                    }
                }
            }
            if (verdictText.isNotBlank()) {
                val corrected = verdictText.startsWith("CORRECCION:", ignoreCase = true) ||
                    verdictText.startsWith("CORRECCIÓN:", ignoreCase = true)
                if (corrected) {
                    val fixed = verdictText.substringAfter(":").trim()
                    if (fixed.length >= 25) finalText = fixed
                }
                pushStep(
                    AgentExecutionStep(
                        kind = "PLAN",
                        title = "Consejo Crítico (Doble Verificación)",
                        detail = verdictText.take(360),
                        status = "DONE",
                    )
                )
            }
        }
        val isTinyOfflineSlm = listOf("0.6b", "0.8b").any { it in bot.brainConfig.localModelId.lowercase() }
        if (isTinyOfflineSlm &&
            epistemicRisk == EpistemicRisk.FALSE_PREMISE_RISK &&
            preFetchedWebObservation == null &&
            collectedWebUrls.isEmpty() &&
            lastToolOutput.isBlank()
        ) {
            finalText += "\n\n⚠️ _Modo local 0.6B sin respaldo web: verifica fechas, nombres propios o datos externos cuando tengas conexión._"
        }
        // Outbound secret leak defense: if untrusted external data carried a high-risk prompt-injection signal,
        // automatically redact any credential-like tokens before delivering the final reply.
        if (sawHighRiskUntrusted && PromptGuard.detectLeakedSecrets(finalText).isNotEmpty()) {
            finalText = PromptGuard.sanitizeForAudit(finalText) +
                "\n\n_(Escudo de privacidad: se ocultaron posibles claves o tokens detectados tras leer contenido externo no confiable.)_"
        }
        val finalSteps = when {
            recordedSteps.any { it.kind == "CODE" || it.kind == "TOOL" } -> {
                pushStep(
                    AgentExecutionStep(
                        kind = "RESULT",
                        title = "Respuesta verificada",
                        detail = "Basada en la salida real de las herramientas",
                        status = "DONE",
                    )
                )
                recordedSteps.toList()
            }
            recordedSteps.any { it.title == "Razonamiento paso a paso" || it.title == "Consejo Crítico (Doble Verificación)" } -> {
                recordedSteps.toList()
            }
            else -> emptyList()
        }
        _liveExecutionSteps.value = emptyList()
        _liveStreamingText.value = ""
        checkpointStore.clear(threadId)
        setAvatarState(bot.id, "finished")
        completedNormally = true

        return Result.success(
            ThreadMessage(
                threadId = threadId,
                senderId = bot.id,
                senderName = bot.name,
                isUser = false,
                content = finalText,
                cardType = when {
                    producedAttachments.any { it.endsWith(".png", ignoreCase = true) } -> MessageCardType.IMAGE
                    producedAttachments.any { it.endsWith(".pdf", ignoreCase = true) } -> MessageCardType.SLIDES
                    else -> MessageCardType.NONE
                },
                attachmentPaths = producedAttachments,
                executionSteps = finalSteps,
            )
        )
        } finally {
            _liveExecutionSteps.value = emptyList()
            _liveStreamingText.value = ""
            if (!completedNormally && _botVisualStates.value[bot.id] != "failed") {
                setAvatarState(bot.id, "idle")
            }
        }
    }

    private fun humanToolStepTitle(toolName: String): String = when (toolName) {
        "code_calc" -> "Ejecutando código JS"
        "shell_exec" -> "Ejecutando terminal sandbox"
        "rag_book_search" -> "Buscando en tus libros PDF"
        "workspace_write" -> "Guardando archivo local"
        "workspace_list" -> "Revisando archivos locales"
        "workspace_read" -> "Leyendo archivo local"
        "generate_image" -> "Generando imagen"
        "web_search" -> "Buscando en internet"
        "web_fetch" -> "Leyendo página web (sandbox)"
        "deep_search" -> "Investigando en la web"
        "create_reminder" -> "Programando recordatorio"
        "check_url_safety" -> "Auditando seguridad del enlace"
        "export_slides_pdf" -> "Creando presentación PDF"
        "create_pdf_document" -> "Creando documento PDF"
        "device_system_status" -> "Revisando estado del teléfono"
        "device_files_inspect" -> "Inspeccionando archivos seguros"
        "device_safe_file_action" -> "Ejecutando acción segura de archivos"
        "companion_daily_briefing" -> "Generando resumen del día"
        "start_focus_session" -> "Activando modo enfoque"
        "habit_streak_tracker" -> "Actualizando hábitos y racha"
        "create_study_flashcards" -> "Creando tarjetas de estudio"
        "ocr_image" -> "Leyendo texto de imagen (OCR)"
        "read_calendar_events" -> "Consultando calendario local"
        "read_recent_notifications" -> "Revisando notificaciones recientes"
        "save_personal_memory" -> "Guardando en memoria cifrada"
        "recall_personal_memory" -> "Consultando tu memoria personal"
        "forget_personal_memory" -> "Olvidando dato de memoria"
        "add_calendar_event" -> "Agregando evento al calendario"
        "send_whatsapp_message" -> "Preparando mensaje de WhatsApp"
        "compose_email_draft" -> "Preparando borrador de correo"
        "open_maps_route" -> "Abriendo ruta en Mapas"
        "dial_phone_number" -> "Abriendo marcador telefónico"
        "stellar_wallet_balance" -> "Consultando wallet Stellar Testnet"
        "stellar_prepare_usdc_payment" -> "Evaluando pago USDC (Code Witness G0–G5)"
        "stellar_code_witness_audit" -> "Auditando Code Witness (G0 / Horizon)"
        "reply_notification" -> "Enviando respuesta autorizada"
        else -> "Ejecutando $toolName"
    }

    private fun formatToolStepDetail(toolName: String, args: JsonObject): String {
        val raw = args["code"]?.toString()?.trim('"')
            ?: args["command"]?.toString()?.trim('"')
            ?: args["fact"]?.toString()?.trim('"')
            ?: args["recipient"]?.toString()?.trim('"')?.let { r ->
                val m = args["message"]?.toString()?.trim('"').orEmpty()
                if (m.isNotBlank()) "Para $r: $m" else r
            }
            ?: args["query"]?.toString()?.trim('"')
            ?: args["prompt"]?.toString()?.trim('"')
            ?: args["title"]?.toString()?.trim('"')
            ?: args["url"]?.toString()?.trim('"')
            ?: args["path"]?.toString()?.trim('"')
            ?: args.toString()
        return raw.replace("\\n", "\n").replace("\\\"", "\"").take(220)
    }

    private fun visualStateForTool(toolName: String): String = when {
        "search" in toolName || "web" in toolName || "rag" in toolName || "book" in toolName -> "searching"
        "image" in toolName -> "working"
        "write" in toolName || "slide" in toolName || "canvas" in toolName -> "writing"
        "shell" in toolName || "code" in toolName -> "coding"
        else -> "working"
    }

    private fun isConceptualOrDebugQuestion(userPrompt: String): Boolean {
        val l = userPrompt.lowercase().trim()
        val explicitToolActionCues = listOf(
            "busca en internet", "buscar en internet", "genera un pdf", "crea un pdf",
            "guarda en", "lee el archivo", "resume el contenido del archivo",
            "revisa este enlace", "analiza si este enlace", "http://", "https://",
        )
        if (explicitToolActionCues.any { it in l }) return false
        return listOf(
            "qué imprime", "que imprime",
            "cuál es el bug", "cual es el bug", "cuál es el error", "cual es el error",
            "por qué es peligroso", "por que es peligroso",
            "explica paso a paso cuando", "explica paso a paso cuándo",
        ).any { it in l }
    }

    private fun shouldEnableNativeThinking(
        userPrompt: String,
        epistemicRisk: EpistemicRisk,
        selectedTools: List<AgentTool>,
        gbnf: String?,
        preFetchedWebObservation: String?,
        brainConfig: BotBrainConfig,
    ): Boolean {
        if (selectedTools.isNotEmpty() || gbnf != null || preFetchedWebObservation != null) return false
        if (epistemicRisk == EpistemicRisk.FUTURE_UNPREDICTABLE || epistemicRisk == EpistemicRisk.PRIVACY_UNAVAILABLE) return false
        if (brainConfig.mode == BrainMode.API_ONLY) return false
        val lowerModel = brainConfig.localModelId.lowercase()
        if (!lowerModel.startsWith("qwen3") && "bonsai" !in lowerModel) return false
        if (epistemicRisk == EpistemicRisk.LOGIC_TRAP_RISK || isConceptualOrDebugQuestion(userPrompt)) return true
        val clean = userPrompt.trim().lowercase()
        // Keep brief single-fact lookups & compact definitions fast without risking <think> truncation
        return clean.length >= 85
    }

    internal fun extractThinkingAndVisible(rawText: String): Pair<String, String> {
        val closedMatches = Regex("(?s)<think>(.*?)</think>").findAll(rawText).toList()
        if (closedMatches.isNotEmpty()) {
            val thought = closedMatches.joinToString("\n\n") { it.groupValues[1].trim() }.trim()
            val visible = rawText.replace(Regex("(?s)<think>.*?</think>"), "").trim()
            return thought to visible
        }
        val openIdx = rawText.indexOf("<think>", ignoreCase = true)
        if (openIdx >= 0) {
            val before = rawText.substring(0, openIdx).trim()
            val partialThought = rawText.substring(openIdx + "<think>".length).trim()
            return partialThought to before
        }
        return "" to rawText.trim()
    }

    private fun setAvatarState(botId: String, state: String) {
        if (_botVisualStates.value[botId] == state) return
        _botVisualStates.update { it + (botId to state) }
    }
}

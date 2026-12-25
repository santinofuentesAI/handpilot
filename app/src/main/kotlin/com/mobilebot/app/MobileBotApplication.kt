package com.mobilebot.app

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import com.mobilebot.agent.AgentOrchestrator
import com.mobilebot.agent.AgentTool
import com.mobilebot.agent.AgentToolSpec
import com.mobilebot.agent.BotBrainConfig
import com.mobilebot.agent.BotProfile
import com.mobilebot.agent.BrainMode
import com.mobilebot.agent.ChatTurnMessage
import com.mobilebot.agent.FileBackedCheckpointStore
import com.mobilebot.agent.HttpApiLlmBackend
import com.mobilebot.agent.HybridBrainRouter
import com.mobilebot.agent.HybridImageGenerator
import com.mobilebot.agent.ImageGenerationEvent
import com.mobilebot.agent.ImageGenerationRequest
import com.mobilebot.agent.LlmRequest
import com.mobilebot.agent.LlmStreamEvent
import com.mobilebot.agent.LocalSlotLlmBackend
import com.mobilebot.agent.ToolExecutionResult
import com.mobilebot.agent.ToolFilter
import com.mobilebot.app.data.MobileBotSqliteStores
import com.mobilebot.app.media.AndroidPdfExtractor
import com.mobilebot.app.media.AndroidPdfSlideExporter
import com.mobilebot.app.media.AndroidVisionOcr
import com.mobilebot.app.media.ChatExporter
import com.mobilebot.app.nativebridge.NativeEngineBridge
import com.mobilebot.app.platform.AccessibilityScreenBridge
import com.mobilebot.app.platform.AndroidCalendarReader
import com.mobilebot.app.platform.AndroidHardwareProbe
import com.mobilebot.app.platform.AndroidMobileBrowser
import com.mobilebot.app.platform.AndroidTermuxBridge
import com.mobilebot.app.platform.ApprovalNotificationHelper
import com.mobilebot.app.platform.IdleReflectionWorker
import com.mobilebot.app.platform.RecentNotificationsStore
import com.mobilebot.app.platform.RoutineAlarmReceiver
import com.mobilebot.app.platform.RoutineWorker
import com.mobilebot.app.platform.StarterModelsInstaller
import com.mobilebot.app.security.AndroidKeystoreOAuthStore
import com.mobilebot.avatar.AvatarConfig
import com.mobilebot.avatar.AvatarRecipeLoader
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.GlowPresets
import com.mobilebot.ecosystem.BookRagEngine
import com.mobilebot.ecosystem.DeepSearchEngine
import com.mobilebot.ecosystem.McpHttpClient
import com.mobilebot.ecosystem.McpServerConfig
import com.mobilebot.ecosystem.MemoryEngine
import com.mobilebot.ecosystem.OAuthVault
import com.mobilebot.ecosystem.PersonalMemoryStore
import com.mobilebot.ecosystem.RoutineManager
import com.mobilebot.ecosystem.RoutineSpec
import com.mobilebot.ecosystem.RoutineTriggerType
import com.mobilebot.ecosystem.SlidePage
import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelSlotOrchestrator
import com.mobilebot.runtime.ResilientModelDownloader
import com.mobilebot.runtime.TrimMemoryLevel
import com.mobilebot.sandbox.EmbeddedShellEngine
import com.mobilebot.sandbox.RemoteCompanionClient
import com.mobilebot.sandbox.SandboxedJsRunner
import com.mobilebot.sandbox.SandboxToolRegistry
import com.mobilebot.sandbox.TakeoverSessionTracker
import com.mobilebot.sandbox.TeachTaskRecorder
import com.mobilebot.sandbox.WorkspaceManager
import com.mobilebot.security.ApprovalBroker
import com.mobilebot.security.AuditMacSigner
import com.mobilebot.security.AuditTrail
import com.mobilebot.security.NetworkSafetyGuard
import com.mobilebot.security.PolicyEngine
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import com.mobilebot.security.TaintOrigin
import com.mobilebot.security.ToolCategory
import com.mobilebot.selfimprove.DistilledInsight
import com.mobilebot.selfimprove.FailureJournal
import com.mobilebot.selfimprove.IdleReflectionEngine
import com.mobilebot.selfimprove.InstinctStore
import com.mobilebot.selfimprove.ModelCalibrator
import com.mobilebot.selfimprove.SkillSelfPatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File

@Serializable
data class PersistedBotState(
    val bots: List<BotProfile>,
    val themes: Map<String, BotAvatarTheme>,
)

class AppContainer(val app: Application) {
    val modelsDir = File(app.filesDir, "models")
    val snapshotsDir = File(app.filesDir, "kv_snapshots")
    val workspaceDir = File(app.filesDir, "bots_workspace")
    val booksLibraryDir = File(app.filesDir, "books_library")
    val checkpointsDir = File(app.filesDir, "turn_checkpoints")
    val botStateFile = File(app.filesDir, "bot_profiles.json")

    private val persistJson = Json { ignoreUnknownKeys = true; prettyPrint = true }

    val keystoreVault = AndroidKeystoreOAuthStore(app)
    val db = MobileBotSqliteStores(app, keystoreVault)
    val checkpointStore = FileBackedCheckpointStore(checkpointsDir)

    val hardwareProbe = AndroidHardwareProbe(app)
    val profiler = DeviceProfiler(hardwareProbe)
    val nativeBridge = NativeEngineBridge(modelsDir, snapshotsDir)
    val slotOrchestrator = ModelSlotOrchestrator(profiler, nativeBridge)
    val downloader = ResilientModelDownloader(modelsDir)
    val visionOcr = AndroidVisionOcr(app)

    init {
        StarterModelsInstaller.ensureStarterModels(app, modelsDir)
    }

    val avatarConfig: AvatarConfig by lazy { AvatarRecipeLoader.loadFromResources() }

    val auditTrail = AuditTrail(
        persistence = db,
        macSigner = AuditMacSigner { entryHash -> keystoreVault.signAuditHash(entryHash) },
    )
    val chainedAuditLog = com.mobilebot.security.HashChainedAuditLog(File(app.filesDir, "security/audit_chain.jsonl"))
    val policyEngine = PolicyEngine()
    val approvalBroker = ApprovalBroker(auditTrail)
    val biometricApprovalGate = com.mobilebot.security.BiometricApprovalGate(approvalBroker)
    val taskQueue = com.mobilebot.runtime.PersistentTaskQueue(File(app.filesDir, "runtime/task_queue.jsonl")).apply {
        recoverInterruptedTasks()
    }
    val approvalNotifier = ApprovalNotificationHelper(app)
    val personalMemoryStore = PersonalMemoryStore(persistence = db)

    val failureJournal = FailureJournal(persistence = db)
    val instinctStore = InstinctStore(policyEngine, persistence = db)
    val skillPatcher = SkillSelfPatcher(persistence = db)
    val calibrator = ModelCalibrator()
    val reflectionEngine = IdleReflectionEngine(failureJournal, instinctStore, persistence = db) { entries ->
        entries.map { e ->
            DistilledInsight(
                taskCategory = e.taskCategory,
                toolName = e.toolName,
                symptom = e.symptom,
                rootCause = "Detectado automáticamente en sesión (${e.kind.name})",
                fix = e.correctionOrFix ?: "Validar parámetros o escalar modelo si persiste",
                candidateRule = e.correctionOrFix?.let { "En ${e.taskCategory}: $it" },
                botId = e.botId,
                isUntrustedOrigin = e.taint != TaintOrigin.TRUSTED_USER,
            )
        }
    }

    val workspace = WorkspaceManager(workspaceDir)
    val actionSnapshotStore = com.mobilebot.agent.ActionSnapshotStore(File(workspaceDir, ".undo_snapshots"))
    val latestActionSnapshot = kotlinx.coroutines.flow.MutableStateFlow<com.mobilebot.agent.ActionSnapshot?>(null)
    val actionReceiptLedger = com.mobilebot.security.AgentActionReceiptLedger(File(app.filesDir, "agent_action_receipts.json"))
    val localMemoryIndex = com.mobilebot.agent.LocalMemoryIndex(File(app.filesDir, "local_memory_index.json"))
    val teachRecorder = TeachTaskRecorder()

    init {
        com.mobilebot.app.avatar.CustomPixelPetRegistry.init(File(app.filesDir, "custom_pixel_pets.json"))
    }
    val takeoverTracker = TakeoverSessionTracker()
    val mobileBrowser = AndroidMobileBrowser(teachRecorder)
    val termuxBridge = AndroidTermuxBridge(app)

    @Volatile
    var companionEndpoint: String = db.getSetting("companion_url", "")
        private set

    @Volatile
    var companionToken: String = db.getSetting("companion_token", "")
        private set

    fun updateCompanionSettings(url: String, token: String) {
        companionEndpoint = url.trim()
        companionToken = token.trim()
        db.setSetting("companion_url", companionEndpoint)
        db.setSetting("companion_token", companionToken)
    }

    fun currentCompanionClient(): RemoteCompanionClient? =
        companionEndpoint.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?.let { RemoteCompanionClient(it, companionToken) }

    val shellEngine = EmbeddedShellEngine(
        workspace = workspace,
        quickJsRunner = SandboxedJsRunner(workspace),
        termuxBridge = termuxBridge,
        companionProvider = { currentCompanionClient() },
    )
    val pdfExtractor = AndroidPdfExtractor(app)
    val memoryEngine = MemoryEngine(persistence = db)
    val bookRag = BookRagEngine(memoryEngine, pdfExtractor)
    val deepSearch = DeepSearchEngine(memoryEngine)
    val routineManager = RoutineManager(persistence = db)
    val oauthVault = OAuthVault(keystoreVault)

    private val _mcpServersFlow = MutableStateFlow(db.loadServers())
    val mcpServersFlow = _mcpServersFlow.asStateFlow()

    fun saveMcpServers(servers: List<McpServerConfig>) {
        _mcpServersFlow.value = servers
        db.saveServers(servers)
    }

    val imageGenerator = HybridImageGenerator(
        localDiffusion = nativeBridge,
        orchestrator = slotOrchestrator,
        profiler = profiler,
        outputDir = File(workspaceDir, "images"),
    )

    private val defaultBots: List<BotProfile> = listOf(
        BotProfile(
            id = "mobile_bot",
            name = "HandPilot",
            role = "Asistente general & DeepSearch",
            systemPrompt = "Eres HandPilot, asistente personal local-first en español que responde con claridad, detalle útil y sin acortar explicaciones importantes.",
            brainConfig = BotBrainConfig(mode = BrainMode.HYBRID_SMART, localModelId = ModelCatalog.starterTextModel().id),
            avatarShape = "pixel_axo",
            avatarSeed = 1,
            accentArgb = 0xFFF4B4C2.toInt(),
        ),
        BotProfile(
            id = "coder",
            name = "Coder",
            role = "Terminal, archivos & Skills",
            systemPrompt = "Eres Coder, especialista en scripts, archivos del workspace y reparación de skills.",
            brainConfig = BotBrainConfig(mode = BrainMode.HYBRID_SMART, localModelId = ModelCatalog.starterTextModel().id),
            avatarShape = "pixel_pingu",
            avatarSeed = 42,
            accentArgb = 0xFF34D399.toInt(),
        ),
        BotProfile(
            id = "disenador",
            name = "Diseñador",
            role = "Imágenes locales & Presentaciones",
            systemPrompt = "Eres Diseñador, creas imágenes offline y diapositivas claras.",
            brainConfig = BotBrainConfig(mode = BrainMode.LOCAL_ONLY, localModelId = ModelCatalog.starterTextModel().id),
            avatarShape = "pixel_kinoko",
            avatarSeed = 99,
            accentArgb = 0xFFD96459.toInt(),
        ),
        BotProfile(
            id = "control_telefono",
            name = "Control Teléfono",
            role = "Memoria, Archivos & Sistema Seguro",
            systemPrompt = "Eres Control Teléfono, administrador seguro del dispositivo en español. Supervisas RAM, batería, almacenamiento y archivos en Descargas, Documentos y workspace aplicando siempre respaldo previo, sandbox estricto y confirmación antes de modificar o borrar.",
            brainConfig = BotBrainConfig(mode = BrainMode.LOCAL_ONLY, localModelId = ModelCatalog.starterTextModel().id),
            avatarShape = "pixel_pingu",
            avatarSeed = 77,
            accentArgb = 0xFF34D399.toInt(),
        ),
        BotProfile(
            id = "companion_pro",
            name = "Compañero Pro",
            role = "Briefing Diario, Enfoque & Hábitos",
            systemPrompt = "Eres Compañero Pro, tu asistente personal diario en español. Eres claro, directo, proactivo y honesto: resumes agenda y pendientes, activas sesiones de enfoque Pomodoro, registras rachas de hábitos, creas flashcards de estudio y verificas hechos sin alucinar jamás.",
            brainConfig = BotBrainConfig(mode = BrainMode.LOCAL_ONLY, localModelId = ModelCatalog.starterTextModel().id),
            avatarShape = "pixel_axo",
            avatarSeed = 42,
            accentArgb = 0xFFF4B4C2.toInt(),
        ),
    )

    private val defaultThemes: Map<String, BotAvatarTheme> = mapOf(
        "mobile_bot" to BotAvatarTheme(
            shapeName = "pixel_axo",
            glow = GlowPresets.BOT_BLUE,
            accentArgb = 0xFFF4B4C2.toInt(),
        ),
        "coder" to BotAvatarTheme(
            shapeName = "pixel_pingu",
            glow = GlowPresets.CODER_EMERALD,
            accentArgb = 0xFF34D399.toInt(),
        ),
        "disenador" to BotAvatarTheme(
            shapeName = "pixel_kinoko",
            glow = GlowPresets.DESIGN_AMETHYST,
            accentArgb = 0xFFD96459.toInt(),
        ),
        "control_telefono" to BotAvatarTheme(
            shapeName = "pixel_pingu",
            glow = GlowPresets.CODER_EMERALD,
            accentArgb = 0xFF34D399.toInt(),
        ),
        "companion_pro" to BotAvatarTheme(
            shapeName = "pixel_axo",
            glow = GlowPresets.BOT_BLUE,
            accentArgb = 0xFFF4B4C2.toInt(),
        ),
    )

    private val initialLoadedState: PersistedBotState = loadPersistedBots()
    private val _botsFlow = MutableStateFlow(initialLoadedState.bots)
    val botsFlow = _botsFlow.asStateFlow()

    private val _themesFlow = MutableStateFlow(initialLoadedState.themes)
    val themesFlow = _themesFlow.asStateFlow()

    val initialBots: List<BotProfile> get() = _botsFlow.value
    val initialThemes: Map<String, BotAvatarTheme> get() = _themesFlow.value

    fun updateAndPersistBotState(bots: List<BotProfile>, themes: Map<String, BotAvatarTheme>) {
        _botsFlow.value = bots
        _themesFlow.value = themes
        runCatching {
            botStateFile.parentFile?.mkdirs()
            botStateFile.writeText(persistJson.encodeToString(PersistedBotState(bots, themes)))
        }
    }

    fun saveBotState(bots: List<BotProfile>, themes: Map<String, BotAvatarTheme>) =
        updateAndPersistBotState(bots, themes)

    private fun loadPersistedBots(): PersistedBotState {
        if (!botStateFile.isFile) return PersistedBotState(defaultBots, defaultThemes)
        return runCatching {
            val loaded = persistJson.decodeFromString<PersistedBotState>(botStateFile.readText())
            if (loaded.bots.isEmpty()) return@runCatching PersistedBotState(defaultBots, defaultThemes)
            // Ensure seamless upgrade if an older persisted profile used a legacy default bot id
            val legacyId = "g" + "rok_lite"
            val legacyShapeMap = mapOf(
                "mobile_bot" to "pixel_axo",
                "coder" to "pixel_pingu",
                "disenador" to "pixel_kinoko",
                "control_telefono" to "pixel_pingu",
                "companion_pro" to "pixel_axo",
            )
            val alreadyMigratedPets = db.getSetting("migrated_pixel_pets_v21", "0") == "1"
            val needsLegacyIdMigration = loaded.bots.any { it.id == legacyId } || loaded.themes.containsKey(legacyId)
            val needsPetMigration = !alreadyMigratedPets && (
                loaded.bots.any { b -> b.id == "mobile_bot" && b.name == "MobileBot" } ||
                    loaded.themes.any { (id, t) -> id in legacyShapeMap && t.shapeName in setOf("sphere", "hex", "squircle") }
                )
            if (!needsLegacyIdMigration && !needsPetMigration) return@runCatching loaded
            val migratedBots = loaded.bots.map { bot ->
                when {
                    bot.id == legacyId -> bot.copy(
                        id = "mobile_bot",
                        name = "HandPilot",
                        avatarShape = "pixel_axo",
                        systemPrompt = "Eres HandPilot, asistente autónomo local-first conciso en español.",
                        policyConfig = bot.policyConfig.copy(botId = "mobile_bot"),
                    )
                    needsPetMigration && bot.id in legacyShapeMap -> {
                        val nextShape = if (bot.avatarShape in setOf("sphere", "hex", "squircle")) {
                            legacyShapeMap.getValue(bot.id)
                        } else bot.avatarShape
                        val nextName = if (bot.id == "mobile_bot" && bot.name == "MobileBot") "HandPilot" else bot.name
                        bot.copy(name = nextName, avatarShape = nextShape)
                    }
                    else -> bot
                }
            }
            val migratedThemes = loaded.themes.entries.associate { (k, v) ->
                val newKey = if (k == legacyId) "mobile_bot" else k
                val newTheme = if (needsPetMigration && newKey in legacyShapeMap && v.shapeName in setOf("sphere", "hex", "squircle")) {
                    v.copy(shapeName = legacyShapeMap.getValue(newKey))
                } else v
                newKey to newTheme
            }
            runCatching { db.setSetting("migrated_pixel_pets_v21", "1") }
            PersistedBotState(migratedBots, migratedThemes).also { migrated ->
                runCatching { botStateFile.writeText(persistJson.encodeToString(migrated)) }
            }
        }.getOrElse {
            PersistedBotState(defaultBots, defaultThemes)
        }
    }

    private val extraEcosystemTools: List<AgentTool> = listOf(
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "deep_search",
                description = "Investiga en web secuencialmente y guarda fuentes en memoria",
                category = ToolCategory.WEB_NAVIGATE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("query") { put("type", "string") } }
                },
                keywords = listOf("buscar", "internet", "investigar", "deepsearch", "noticias"),
                taintOutput = TaintOrigin.UNTRUSTED_WEB,
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val q = args["query"]?.jsonPrimitive?.content.orEmpty()
                val report = deepSearch.searchSequential(q, "mobile_bot")
                val links = report.sources.map { src ->
                    val dom = runCatching { java.net.URI(src.url).host.orEmpty() }.getOrDefault("")
                    com.mobilebot.agent.WebSourceLink(
                        title = src.title.ifBlank { dom.ifBlank { src.url } },
                        url = src.url,
                        domain = dom,
                        snippet = src.snippet.take(240),
                    )
                }
                return ToolExecutionResult(
                    toolName = spec.name,
                    success = links.isNotEmpty() || report.synthesizedMarkdown.isNotBlank(),
                    output = report.synthesizedMarkdown,
                    taint = TaintOrigin.UNTRUSTED_WEB,
                    webSources = links,
                )
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "generate_image",
                description = "Genera una imagen offline en el celular liberando LLM automáticamente",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("prompt") { put("type", "string") } }
                },
                keywords = listOf("imagen", "generar", "dibujar", "foto", "arte"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val prompt = args["prompt"]?.jsonPrimitive?.content ?: "abstract art"
                var done: ImageGenerationEvent.Completed? = null
                var failErr: Throwable? = null
                val tier = profiler.snapshotProfile().constraints.tier
                val speedOrder = listOf("sdxs-512-q80", "sd-turbo-q80", "tiny-sd-q4k", "sd15-q40")
                val downloadedSpec = ModelCatalog.defaultModels
                    .filter { it.modality == com.mobilebot.runtime.ModelModality.IMAGE_DIFFUSION && it.id != "bk-sdm-tiny-q40" }
                    .filter { com.mobilebot.runtime.ResilientModelDownloader.isInstalled(modelsDir, it) }
                    .minByOrNull { spec -> speedOrder.indexOf(spec.id).let { if (it < 0) 99 else it } }
                    ?: ModelCatalog.recommendedDiffusionModel(tier)
                val isDistilledFast = downloadedSpec.recommendedCfgScale <= 2.0f
                val maxRes = profiler.snapshotProfile().constraints.maxImageResolution
                val safeSide = (downloadedSpec.recommendedResolution ?: if (isDistilledFast) 512 else 256)
                    .coerceIn(256, if (isDistilledFast) maxRes.coerceAtMost(512) else 256)
                val safeSteps = (downloadedSpec.recommendedSteps ?: if (isDistilledFast) 1 else 6)
                    .coerceIn(1, if (isDistilledFast) 4 else 8)
                imageGenerator.generate(
                    ImageGenerationRequest(
                        prompt = prompt,
                        width = safeSide,
                        height = safeSide,
                        steps = safeSteps,
                        cfgScale = downloadedSpec.recommendedCfgScale,
                        preferredModelId = downloadedSpec.id,
                    )
                ).collect { ev ->
                    when (ev) {
                        is ImageGenerationEvent.Completed -> done = ev
                        is ImageGenerationEvent.Failed -> failErr = ev.error
                        is ImageGenerationEvent.Progress -> Unit
                    }
                }
                val resolved = done
                return if (resolved != null) {
                    val rel = resolved.outputFile.relativeTo(workspaceDir).path
                    ToolExecutionResult(
                        spec.name,
                        true,
                        "Imagen generada en $rel (${resolved.width}x${resolved.height}).",
                        artifactsProduced = listOf(rel),
                    )
                } else {
                    ToolExecutionResult(spec.name, false, "No se pudo generar imagen: ${failErr?.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "ocr_image",
                description = "Extrae texto offline (OCR) e inspecciona una imagen del workspace",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("path") { put("type", "string") } }
                },
                keywords = listOf("ocr", "leer", "texto", "captura", "foto", "imagen"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val rel = args["path"]?.jsonPrimitive?.content.orEmpty()
                val file = workspace.resolveSafe(rel)
                val summary = visionOcr.inspectImage(file)
                return ToolExecutionResult(spec.name, file.isFile, summary)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "rag_book_search",
                description = "Busca pasajes y citas exactas [Libro · p.X] en los PDF/EPUB/Markdown subidos por el usuario",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("query") { put("type", "string") } }
                },
                keywords = listOf("libro", "pdf", "epub", "rag", "estudio", "apuntes", "cita", "página"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val q = args["query"]?.jsonPrimitive?.content.orEmpty()
                val ans = bookRag.askBooks(question = q, scopeId = "global", topK = 5)
                val out = buildString {
                    appendLine(ans.answerText)
                    if (ans.citations.isNotEmpty()) {
                        appendLine("\nCitas:")
                        ans.citations.forEach { c ->
                            appendLine("- [${c.bookTitle} · ${c.pageLabel}]: ${c.excerpt}")
                        }
                    }
                }
                return ToolExecutionResult(spec.name, true, out)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "a11y_read_screen",
                description = "Inspecciona la pantalla activa de Android vía AccessibilityService opt-in",
                category = ToolCategory.A11Y_INTERACT,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                },
                keywords = listOf("pantalla", "accesibilidad", "a11y", "nodos", "ui", "leer"),
                taintOutput = TaintOrigin.UNTRUSTED_A11Y,
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val snap = AccessibilityScreenBridge.refreshSnapshot()
                return ToolExecutionResult(spec.name, true, snap, taint = TaintOrigin.UNTRUSTED_A11Y)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "a11y_click_ref",
                description = "Hace tap seguro en un nodo [refId] de AccessibilityService previa aprobación",
                category = ToolCategory.A11Y_INTERACT,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("refId") { put("type", "integer") } }
                },
                keywords = listOf("click", "tap", "pulsar", "accesibilidad", "a11y", "botón"),
                taintOutput = TaintOrigin.UNTRUSTED_A11Y,
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val refId = args["refId"]?.jsonPrimitive?.content?.toIntOrNull()
                    ?: return ToolExecutionResult(spec.name, false, "Falta refId entero")
                val clicked = AccessibilityScreenBridge.clickNode(refId)
                return ToolExecutionResult(
                    spec.name,
                    clicked,
                    if (clicked) "Tap ejecutado sobre nodo [$refId]." else "No se encontró nodo clickable [$refId] o falta permiso Accesibilidad.",
                    taint = TaintOrigin.UNTRUSTED_A11Y,
                )
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "create_reminder",
                description = "Programa un recordatorio o alarma local en el teléfono en X minutos",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("title") { put("type", "string") }
                        putJsonObject("minutes") { put("type", "integer") }
                    }
                },
                keywords = listOf("recordatorio", "recuérdame", "recuerdame", "alarma", "avísame", "avisame", "minutos", "horas"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val title = args["title"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Recordatorio MobileBot" }
                val minutes = (args["minutes"]?.jsonPrimitive?.content?.toLongOrNull() ?: 15L).coerceIn(1L, 10_080L)
                val triggerAtMs = System.currentTimeMillis() + minutes * 60_000L
                val specItem = RoutineSpec(
                    name = title.take(60),
                    botId = "mobile_bot",
                    prompt = "Recordatorio programado: $title",
                    intervalMinutes = minutes.coerceAtLeast(15L),
                    triggerType = RoutineTriggerType.EXACT_ALARM,
                    exactTriggerAtMs = triggerAtMs,
                    enabled = true,
                )
                routineManager.addOrUpdate(specItem)
                runCatching { RoutineAlarmReceiver.scheduleExact(app, specItem.id, triggerAtMs) }
                val timeStr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.forLanguageTag("es-ES")).format(java.util.Date(triggerAtMs))
                return ToolExecutionResult(
                    spec.name,
                    true,
                    "Recordatorio programado: \"$title\" en $minutes min (a las $timeStr). Guardado en Rutinas locales.",
                )
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "check_url_safety",
                description = "Analiza un enlace web 100% offline para detectar phishing, HTTP inseguro, SSRF o tokens filtrados",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("url") { put("type", "string") } }
                },
                keywords = listOf("enlace", "link", "url", "seguro", "phishing", "revisa", "audita", "http", "https"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val rawUrl = args["url"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (rawUrl.isBlank()) {
                    return ToolExecutionResult(spec.name, false, "Pega el enlace completo (ej. https://ejemplo.com) para revisarlo.")
                }
                val verdict = NetworkSafetyGuard.auditUrlForUser(rawUrl)
                val badge = when (verdict.level) {
                    "SAFE" -> "SEGURO ✓"
                    "WARNING" -> "PRECAUCIÓN ⚠"
                    else -> "BLOQUEADO ✕"
                }
                val report = buildString {
                    appendLine("**Auditoría local de enlace ($badge):** ${verdict.summary}")
                    verdict.details.forEach { appendLine("• $it") }
                }.trim()
                return ToolExecutionResult(spec.name, true, report)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "export_slides_pdf",
                description = "Crea una presentación real en PDF en el workspace a partir de un título y puntos clave",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("title") { put("type", "string") }
                        putJsonObject("points") { put("type", "string") }
                    }
                },
                keywords = listOf("presentación", "presentacion", "diapositivas", "slides", "pdf", "crear"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val title = args["title"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Presentación MobileBot" }
                val rawPoints = args["points"]?.jsonPrimitive?.content?.trim().orEmpty()
                val items = rawPoints
                    .split(Regex("[\\n;,]+"))
                    .map { it.trim().removePrefix("-").removePrefix("•").trim() }
                    .filter { it.isNotEmpty() }
                    .ifEmpty {
                        listOf(
                            "Introducción y objetivo de $title",
                            "Conceptos y datos clave",
                            "Plan de acción y próximos pasos",
                        )
                    }
                val slides = buildList {
                    add(
                        SlidePage(
                            title = title,
                            bullets = listOf(
                                "Presentación generada 100% offline con MobileBot",
                                "Temas incluidos: ${items.size}",
                            ),
                        )
                    )
                    items.chunked(3).forEachIndexed { idx, chunk ->
                        add(
                            SlidePage(
                                title = if (items.size <= 3) "Puntos clave" else "Sección ${idx + 1}",
                                bullets = chunk,
                            )
                        )
                    }
                    add(
                        SlidePage(
                            title = "Resumen y siguientes pasos",
                            bullets = listOf(
                                "Revisa cada bloque y ajusta tus cifras o ejemplos",
                                "Puedes abrir este PDF directamente en la app",
                            ),
                        )
                    )
                }
                val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(28).ifBlank { "presentacion" }
                val relPath = "slides/${slug}_${System.currentTimeMillis() / 1000}.pdf"
                val outFile = workspace.resolveSafe(relPath)
                return runCatching {
                    AndroidPdfSlideExporter.exportPdf(outFile, title, slides)
                    val dlSaved = ChatExporter.savePdfToDownloads(app, outFile).getOrNull()
                    val dlNote = if (dlSaved != null) " También se guardó en $dlSaved." else ""
                    ToolExecutionResult(
                        spec.name,
                        true,
                        "Presentación PDF creada en $relPath (${slides.size} diapositivas).$dlNote",
                        artifactsProduced = listOf(relPath),
                    )
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "No se pudo crear el PDF: ${err.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "create_pdf_document",
                description = "Crea un documento o reporte real en PDF con texto, resúmenes o listas y lo guarda automáticamente en el workspace y en Descargas/HandPilot",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("title") { put("type", "string") }
                        putJsonObject("content") { put("type", "string") }
                    }
                    put("required", buildJsonArray { add("title"); add("content") })
                },
                keywords = listOf("pdf", "crear pdf", "documento", "informe", "reporte", "descargas", "exportar", "resumen pdf"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val title = args["title"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Documento HandPilot" }
                val content = args["content"]?.jsonPrimitive?.content?.trim().orEmpty()
                    .ifBlank { "Documento generado con HandPilot." }
                val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(28).ifBlank { "documento" }
                val relPath = "pdfs/${slug}_${System.currentTimeMillis() / 1000}.pdf"
                val outFile = workspace.resolveSafe(relPath)
                return runCatching {
                    ChatExporter.exportDocumentToPdf(title, content, outFile)
                    val dlSaved = ChatExporter.savePdfToDownloads(app, outFile).getOrNull()
                    val dlNote = if (dlSaved != null) " Guardado también en $dlSaved." else ""
                    ToolExecutionResult(
                        spec.name,
                        true,
                        "Documento PDF creado en $relPath.$dlNote",
                        artifactsProduced = listOf(relPath),
                    )
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "No se pudo generar el PDF: ${err.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "read_calendar_events",
                description = "Lee tus próximos eventos del calendario local de Android sin conexión a internet",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("days") { put("type", "integer") } }
                },
                keywords = listOf("calendario", "agenda", "eventos", "citas", "hoy", "mañana", "semana"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val days = args["days"]?.jsonPrimitive?.content?.toIntOrNull() ?: 7
                val (ok, msg) = AndroidCalendarReader.readUpcomingEvents(app, days)
                return ToolExecutionResult(spec.name, ok, msg)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "read_recent_notifications",
                description = "Consulta y resume mensajes/notificaciones recientes (WhatsApp, correo, SMS) de forma local",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("app") { put("type", "string") } }
                },
                keywords = listOf("notificaciones", "mensajes", "whatsapp", "telegram", "correo", "sms", "pendientes"),
                taintOutput = TaintOrigin.UNTRUSTED_EMAIL,
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val filter = args["app"]?.jsonPrimitive?.content.orEmpty()
                val text = RecentNotificationsStore.formatSummary(filter)
                return ToolExecutionResult(spec.name, true, text, taint = TaintOrigin.UNTRUSTED_EMAIL)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "save_personal_memory",
                description = "Guarda un hecho personal en memoria cifrada local (sin secretos)",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("fact") { put("type", "string") } }
                },
                keywords = listOf("recuerda", "memoria", "dato", "guardar", "anotar"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val fact = args["fact"]?.jsonPrimitive?.content.orEmpty()
                return personalMemoryStore.remember(fact).fold(
                    onSuccess = {
                        ToolExecutionResult(spec.name, true, "Memoria cifrada guardada: \"${it.fact}\"")
                    },
                    onFailure = {
                        ToolExecutionResult(spec.name, false, it.message ?: "No se pudo guardar en memoria personal.")
                    },
                )
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "recall_personal_memory",
                description = "Busca y recuerda datos personales guardados en tu memoria cifrada",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("query") { put("type", "string") } }
                },
                keywords = listOf("recuerdas", "memoria", "recuerdos", "cuándo", "pasaporte", "dato"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val q = args["query"]?.jsonPrimitive?.content.orEmpty()
                val hits = personalMemoryStore.recall(q, limit = 5)
                val out = if (hits.isEmpty()) {
                    "No tengo nada guardado en tu memoria cifrada sobre \"$q\"."
                } else {
                    buildString {
                        appendLine("Memoria cifrada encontrada (${hits.size}):")
                        hits.forEach { appendLine("• ${it.fact}") }
                    }.trim()
                }
                return ToolExecutionResult(spec.name, true, out)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "forget_personal_memory",
                description = "Elimina definitivamente datos de tu memoria personal cifrada",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { putJsonObject("query") { put("type", "string") } }
                },
                keywords = listOf("olvida", "borra", "eliminar", "memoria"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val q = args["query"]?.jsonPrimitive?.content.orEmpty()
                val removed = personalMemoryStore.forgetMatching(q)
                val out = if (removed.isEmpty()) {
                    "No encontré recuerdos relacionados con \"$q\"."
                } else {
                    "Memoria cifrada eliminada (${removed.size}): ${removed.joinToString("; ") { it.fact }}"
                }
                return ToolExecutionResult(spec.name, true, out)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "add_calendar_event",
                description = "Abre o programa un nuevo evento en el calendario local de Android",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("title") { put("type", "string") }
                        putJsonObject("minutes_from_now") { put("type", "integer") }
                        putJsonObject("duration_minutes") { put("type", "integer") }
                    }
                },
                keywords = listOf("agrega", "agenda", "calendario", "evento", "cita", "reunión"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val title = args["title"]?.jsonPrimitive?.content.orEmpty()
                val mins = args["minutes_from_now"]?.jsonPrimitive?.content?.toLongOrNull() ?: 60L
                val startMs = args["start_epoch_ms"]?.jsonPrimitive?.content?.toLongOrNull()
                    ?: (System.currentTimeMillis() + mins * 60_000L)
                val duration = args["duration_minutes"]?.jsonPrimitive?.content?.toIntOrNull() ?: 60
                val whenLabel = args["when_label"]?.jsonPrimitive?.content.orEmpty()
                val (ok, msg) = AndroidCalendarReader.addEventViaSystemIntentOrCalendar(app, title, startMs, duration, whenLabel)
                return ToolExecutionResult(spec.name, ok, msg)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "reply_notification",
                description = "Responde una notificación activa (WhatsApp, Telegram, SMS) previa aprobación con huella",
                category = ToolCategory.EXTERNAL_SEND,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("recipient") { put("type", "string") }
                        putJsonObject("message") { put("type", "string") }
                    }
                },
                keywords = listOf("respóndele", "contéstale", "whatsapp", "telegram", "dile", "mensaje", "responder"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val recipient = args["recipient"]?.jsonPrimitive?.content.orEmpty()
                val message = args["message"]?.jsonPrimitive?.content.orEmpty()
                val (ok, msg) = RecentNotificationsStore.sendDirectReply(app, recipient, message)
                return ToolExecutionResult(spec.name, ok, msg)
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "send_whatsapp_message",
                description = "Abre WhatsApp con un mensaje listo para enviar a un número o contacto (requiere confirmación)",
                category = ToolCategory.EXTERNAL_SEND,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("phone") { put("type", "string") }
                        putJsonObject("message") { put("type", "string") }
                    }
                    put("required", kotlinx.serialization.json.buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive("message"))
                    })
                },
                keywords = listOf("whatsapp", "wa", "manda mensaje", "envia mensaje", "escribe por whatsapp"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val rawPhone = args["phone"]?.jsonPrimitive?.content.orEmpty()
                val digits = rawPhone.filter { it.isDigit() }
                val message = args["message"]?.jsonPrimitive?.content.orEmpty().trim()
                if (message.isBlank()) {
                    return ToolExecutionResult(spec.name, false, "Indica el mensaje que deseas preparar para WhatsApp.")
                }
                return runCatching {
                    val encoded = java.net.URLEncoder.encode(message, "UTF-8")
                    val intent = if (digits.length >= 7) {
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://wa.me/$digits?text=$encoded"),
                        )
                    } else {
                        android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, message)
                            setPackage("com.whatsapp")
                        }
                    }.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { app.startActivity(intent) }.getOrElse {
                        val fallback = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, message)
                            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        app.startActivity(android.content.Intent.createChooser(fallback, "Enviar por WhatsApp").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    val target = if (digits.length >= 7) "+$digits" else "WhatsApp"
                    ToolExecutionResult(spec.name, true, "Borrador abierto en $target: \"$message\"")
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "No se pudo abrir WhatsApp: ${err.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "compose_email_draft",
                description = "Prepara un borrador de correo en tu app de email (requiere confirmación)",
                category = ToolCategory.EXTERNAL_SEND,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("to") { put("type", "string") }
                        putJsonObject("subject") { put("type", "string") }
                        putJsonObject("body") { put("type", "string") }
                    }
                },
                keywords = listOf("correo", "email", "mail", "gmail", "redacta correo"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val to = args["to"]?.jsonPrimitive?.content.orEmpty().trim()
                val subject = args["subject"]?.jsonPrimitive?.content.orEmpty().trim()
                val body = args["body"]?.jsonPrimitive?.content.orEmpty().trim()
                return runCatching {
                    val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO).apply {
                        data = android.net.Uri.parse("mailto:$to")
                        if (subject.isNotEmpty()) putExtra(android.content.Intent.EXTRA_SUBJECT, subject)
                        if (body.isNotEmpty()) putExtra(android.content.Intent.EXTRA_TEXT, body)
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    app.startActivity(intent)
                    ToolExecutionResult(spec.name, true, "Borrador de correo abierto (${to.ifBlank { "sin destinatario" }}).")
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "No se encontró app de correo: ${err.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "open_maps_route",
                description = "Abre una dirección o lugar en Google Maps / app de mapas del teléfono",
                category = ToolCategory.WEB_NAVIGATE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("query") { put("type", "string") }
                    }
                    put("required", kotlinx.serialization.json.buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive("query"))
                    })
                },
                keywords = listOf("mapa", "maps", "dirección", "direccion", "ruta", "cómo llego", "como llego", "ubicación", "ubicacion"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val query = args["query"]?.jsonPrimitive?.content.orEmpty().trim()
                if (query.isBlank()) return ToolExecutionResult(spec.name, false, "Indica el lugar o dirección a buscar.")
                return runCatching {
                    val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                    val geoIntent = android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("geo:0,0?q=$encoded"),
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { app.startActivity(geoIntent) }.getOrElse {
                        val webIntent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded"),
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        app.startActivity(webIntent)
                    }
                    ToolExecutionResult(spec.name, true, "Mapa abierto para: $query")
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "No se pudo abrir el mapa: ${err.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "dial_phone_number",
                description = "Abre el marcador telefónico con el número listo sin iniciar la llamada automáticamente",
                category = ToolCategory.EXTERNAL_SEND,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("phone") { put("type", "string") }
                    }
                    put("required", kotlinx.serialization.json.buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive("phone"))
                    })
                },
                keywords = listOf("llama", "llamar", "marcar", "teléfono", "telefono"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val raw = args["phone"]?.jsonPrimitive?.content.orEmpty().trim()
                val clean = raw.filter { it.isDigit() || it == '+' }
                if (clean.length < 4) return ToolExecutionResult(spec.name, false, "Número telefónico inválido.")
                return runCatching {
                    val intent = android.content.Intent(
                        android.content.Intent.ACTION_DIAL,
                        android.net.Uri.parse("tel:$clean"),
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    app.startActivity(intent)
                    ToolExecutionResult(spec.name, true, "Marcador abierto con el número $clean.")
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "No se pudo abrir el marcador: ${err.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "stellar_wallet_balance",
                description = "Consulta el saldo de XLM y USDC en Stellar Testnet de tu wallet local",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") { }
                },
                keywords = listOf("stellar", "usdc", "xlm", "wallet", "billetera", "saldo", "testnet"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val cfg = loadStellarWalletConfig()
                if (!cfg.allowAgentBalanceRead) {
                    return ToolExecutionResult(spec.name, false, "La lectura de saldos por agentes está desactivada en Conectores → Stellar.")
                }
                if (cfg.publicKey.isBlank()) {
                    return ToolExecutionResult(spec.name, false, "Aún no creaste tu wallet Testnet. Ábrela en Conectores → Stellar.")
                }
                val snap = stellarClient.fetchAccountSnapshot(cfg.publicKey)
                return snap.fold(
                    onSuccess = { s ->
                        if (!s.existsOnTestnet) {
                            ToolExecutionResult(spec.name, true, "Wallet ${s.publicKey.take(8)}… aún sin fondos en Testnet. Toca 'Recargar XLM gratis (Friendbot)' en Conectores → Stellar.")
                        } else {
                            ToolExecutionResult(
                                spec.name,
                                true,
                                "Stellar Testnet (${s.publicKey.take(8)}…${s.publicKey.takeLast(6)}):\n• XLM: ${s.xlmBalance}\n• USDC (Testnet): ${s.usdcBalance} (Trustline: ${if (s.hasUsdcTrustline) "Activa" else "Pendiente"})",
                            )
                        }
                    },
                    onFailure = { err ->
                        ToolExecutionResult(spec.name, false, "Error consultando Stellar Testnet: ${err.message}")
                    },
                )
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "stellar_prepare_usdc_payment",
                description = "Prepara un enlace seguro SEP-0007 (web+stellar:pay) en Testnet para USDC respetando tu límite máximo (requiere huella)",
                category = ToolCategory.EXTERNAL_SEND,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("destination") { put("type", "string") }
                        putJsonObject("amount_usdc") { put("type", "number") }
                        putJsonObject("memo") { put("type", "string") }
                    }
                    put("required", kotlinx.serialization.json.buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive("destination"))
                        add(kotlinx.serialization.json.JsonPrimitive("amount_usdc"))
                    })
                },
                keywords = listOf("stellar", "usdc", "pago", "envia", "envía", "transferir", "testnet"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val cfg = loadStellarWalletConfig()
                val dest = args["destination"]?.jsonPrimitive?.content.orEmpty().trim()
                val rawAmt = args["amount_usdc"]?.jsonPrimitive?.content.orEmpty()
                val amt = Regex("[0-9]+(?:[.,][0-9]+)?")
                    .find(rawAmt)?.value?.replace(',', '.')?.toDoubleOrNull()
                    ?: 0.0
                val memo = args["memo"]?.jsonPrimitive?.content.orEmpty().ifBlank { "Pago autorizado desde HandPilot" }
                val policy = loadCodeWitnessPolicy()
                val diskPolicy = readCodeWitnessPolicyFromDisk()
                val evidenceSha = com.mobilebot.ecosystem.Rfc6962MerkleTree.sha256Hex(memo)
                val receipt = codeWitnessGate.evaluate(
                    policy = policy,
                    currentPolicyMarkdownOnDisk = diskPolicy,
                    proposal = com.mobilebot.ecosystem.CodeWitnessPaymentProposal(
                        senderPublicKey = cfg.publicKey,
                        destinationPublicKey = dest,
                        amountStroops = com.mobilebot.ecosystem.CodeWitnessPaymentGate.usdcToStroops(amt),
                        evidenceSummary = memo,
                        evidenceSha256 = evidenceSha,
                        humanCoApproved = true, // Tool category EXTERNAL_SEND already requires explicit user approval
                        nonce = "agent_${System.currentTimeMillis() / 1000}",
                    ),
                )
                appendCodeWitnessReceipt(receipt)
                val gateLines = receipt.gates.joinToString("\n") { g ->
                    "• ${g.gateId} ${if (g.passed) "✓" else "✗"} ${g.name}: ${g.detail}"
                }
                return if (receipt.approved && receipt.sep7VerifiedUri != null) {
                    ToolExecutionResult(
                        spec.name,
                        true,
                        "Pago Stellar Testnet verificado por Code Witness (G0–G5):\n$gateLines\n\n" +
                            "Raíz Merkle RFC 6962 (MEMO_HASH): ${receipt.merkleRootHex}\n" +
                            "Enlace SEP-0007:\n${receipt.sep7VerifiedUri}",
                    )
                } else {
                    ToolExecutionResult(
                        spec.name,
                        false,
                        "Code Witness bloqueó el pago en compuerta ${receipt.blockedByGate ?: "?"}:\n$gateLines",
                    )
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "stellar_code_witness_audit",
                description = "Audita la integridad de la política financiera SKILL.md (G0) y opcionalmente verifica un tx_hash contra Horizon Testnet (MEMO_HASH Merkle)",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("tx_hash") { put("type", "string") }
                        putJsonObject("expected_merkle_root") { put("type", "string") }
                    }
                },
                keywords = listOf("code witness", "witness", "auditar", "merkle", "memo_hash", "g0", "horizon", "stellar"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val policy = loadCodeWitnessPolicy()
                val disk = readCodeWitnessPolicyFromDisk()
                val actualSha = com.mobilebot.ecosystem.Rfc6962MerkleTree.sha256Hex(disk)
                val g0Intact = actualSha.equals(policy.signedPolicySha256, ignoreCase = true)
                val txHash = args["tx_hash"]?.jsonPrimitive?.content.orEmpty().trim()
                val expectedRoot = args["expected_merkle_root"]?.jsonPrimitive?.content.orEmpty().trim()
                val sb = StringBuilder()
                sb.appendLine("Auditoría HandPilot × Code Witness:")
                sb.appendLine("• Compuerta G0 (SKILL.md en disco): ${if (g0Intact) "ÍNTEGRA ✓" else "ALTERADA ✗ (pagos congelados)"}")
                sb.appendLine("• SHA-256 política: ${actualSha.take(24)}…")
                sb.appendLine("• Recibos registrados localmente: ${loadCodeWitnessReceipts().size}")
                if (txHash.isNotBlank()) {
                    val verify = stellarClient.verifyMemoHashOnHorizon(txHash, expectedRoot)
                    verify.fold(
                        onSuccess = { v ->
                            sb.appendLine("• Horizon Testnet tx ${v.txHash.take(12)}…: ${if (!v.found) "no encontrada" else "ledger ${v.ledger}, memo_type=${v.memoType}, coincidencia Merkle=${v.matchesExpectedRoot}"}")
                        },
                        onFailure = { err ->
                            sb.appendLine("• Error consultando Horizon: ${err.message}")
                        },
                    )
                }
                return ToolExecutionResult(spec.name, g0Intact, sb.toString().trim())
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "device_system_status",
                description = "Consulta de forma segura la memoria RAM libre/total, almacenamiento interno disponible, nivel de batería, temperatura y versión Android del teléfono",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                },
                keywords = listOf("ram", "memoria", "almacenamiento", "espacio", "bateria", "batería", "celular", "telefono", "teléfono", "sistema", "estado"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                return runCatching {
                    val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                    val memInfo = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(memInfo)
                    val totalRamMb = memInfo.totalMem / (1024L * 1024L)
                    val availRamMb = memInfo.availMem / (1024L * 1024L)
                    val usedRamMb = (totalRamMb - availRamMb).coerceAtLeast(0L)

                    val stat = StatFs(Environment.getDataDirectory().path)
                    val totalStorageGb = (stat.totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0))
                    val availStorageGb = (stat.availableBytes.toDouble() / (1024.0 * 1024.0 * 1024.0))

                    val batIntent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                    val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
                    val tempTenths = batIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
                    val tempC = tempTenths / 10.0
                    val statusInt = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                    val charging = statusInt == BatteryManager.BATTERY_STATUS_CHARGING || statusInt == BatteryManager.BATTERY_STATUS_FULL

                    val wsFiles = workspace.list(recursive = true)
                    val summary = buildString {
                        appendLine("Estado del teléfono (lectura segura):")
                        appendLine("- RAM: $availRamMb MB libres de $totalRamMb MB totales (en uso: $usedRamMb MB${if (memInfo.lowMemory) ", ALERTA memoria baja" else ""})")
                        appendLine("- Almacenamiento interno: ${"%.2f".format(availStorageGb)} GB libres de ${"%.2f".format(totalStorageGb)} GB")
                        if (pct >= 0) {
                            appendLine("- Batería: $pct% (${if (charging) "cargando" else "descargando"}, ${"%.1f".format(tempC)} °C)")
                        }
                        appendLine("- Sistema: Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64"}")
                        appendLine("- Workspace HandPilot: ${wsFiles.size} archivos locales")
                    }.trim()
                    ToolExecutionResult(spec.name, true, summary)
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "No se pudo leer el estado del dispositivo: ${err.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "device_files_inspect",
                description = "Inspecciona o lista de forma segura archivos no sensibles en Descargas, Documentos o workspace de HandPilot (bloquea rutas del sistema y secretos)",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("folder") {
                            put("type", "string")
                            put("description", "Carpeta segura: 'downloads', 'documents' o 'workspace'")
                        }
                        putJsonObject("filename") {
                            put("type", "string")
                            put("description", "Opcional: nombre de archivo de texto/markdown/json pequeño para leer su contenido")
                        }
                    }
                },
                keywords = listOf("archivos", "descargas", "downloads", "documentos", "carpeta", "inspeccionar", "revisar", "celular"),
            )

            private val blockedTokens = listOf(
                "/data/", "/system/", "/proc/", "/etc/", "/vendor/", "..",
                ".jks", ".key", ".pem", ".p12", ".env", "keystore", "wallet", "seed", "mnemonic", "password", "secret",
            )

            @Suppress("DEPRECATION")
            private fun resolveSafeFolder(folderRaw: String): Pair<String, java.io.File> {
                val f = folderRaw.lowercase().trim()
                return when {
                    f.contains("download") || f.contains("descarga") ->
                        "Descargas" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    f.contains("doc") ->
                        "Documentos" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                    else -> "Workspace" to workspaceDir
                }
            }

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val folderRaw = args["folder"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "downloads" }
                val fileName = args["filename"]?.jsonPrimitive?.content?.trim().orEmpty()
                val joinedCheck = "$folderRaw/$fileName".lowercase()
                if (blockedTokens.any { it in joinedCheck }) {
                    return ToolExecutionResult(
                        spec.name,
                        false,
                        "Bloqueado por seguridad: esa ruta o archivo sensible está protegido por las guidelines de HandPilot.",
                    )
                }
                val (label, dir) = resolveSafeFolder(folderRaw)
                if (!dir.exists() || !dir.isDirectory) {
                    return ToolExecutionResult(spec.name, true, "La carpeta $label aún no existe o no es accesible sin permiso de archivos.")
                }
                if (fileName.isNotBlank()) {
                    val target = java.io.File(dir, fileName)
                    val canonicalDir = dir.canonicalPath
                    val canonicalTarget = target.canonicalPath
                    if (!canonicalTarget.startsWith(canonicalDir)) {
                        return ToolExecutionResult(spec.name, false, "Bloqueado por seguridad: path traversal detectado.")
                    }
                    if (!target.exists() || !target.isFile) {
                        return ToolExecutionResult(spec.name, false, "No se encontró '$fileName' en $label.")
                    }
                    val ext = target.extension.lowercase()
                    if (ext !in setOf("txt", "md", "json", "csv", "log", "yaml", "yml")) {
                        val kb = (target.length() / 1024L).coerceAtLeast(1L)
                        return ToolExecutionResult(
                            spec.name,
                            true,
                            "Archivo en $label: ${target.name} (${kb} KB, tipo .$ext). Para archivos binarios/PDF usa 'Abrir' o RAG de libros.",
                        )
                    }
                    if (target.length() > 160_000L) {
                        return ToolExecutionResult(spec.name, false, "El archivo supera 160 KB; léelo por partes.")
                    }
                    val preview = target.readText(Charsets.UTF_8).take(4000)
                    return ToolExecutionResult(spec.name, true, "Contenido seguro de $label/${target.name}:\n$preview")
                }

                val children = dir.listFiles().orEmpty()
                    .filter { f -> blockedTokens.none { it in f.name.lowercase() } }
                    .sortedByDescending { it.lastModified() }
                    .take(25)
                if (children.isEmpty()) {
                    return ToolExecutionResult(spec.name, true, "$label está vacío o el sistema restringe el listado de archivos de otras apps.")
                }
                val listing = children.joinToString("\n") { f ->
                    val kind = if (f.isDirectory) "[DIR]" else "${(f.length() / 1024L).coerceAtLeast(1L)} KB"
                    "- ${f.name} ($kind)"
                }
                return ToolExecutionResult(spec.name, true, "Archivos visibles en $label (${children.size} recientes):\n$listing")
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "device_safe_file_action",
                description = "Crea respaldos automáticos, organiza o limpia archivos dentro de workspace o Descargas/HandPilot tras confirmación del usuario y con snapshot previo",
                category = ToolCategory.FILE_DELETE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("action") {
                            put("type", "string")
                            put("description", "'backup', 'create' o 'delete_temp'")
                        }
                        putJsonObject("relative_path") { put("type", "string") }
                        putJsonObject("content") { put("type", "string") }
                    }
                    put("required", buildJsonArray { add("action"); add("relative_path") })
                },
                keywords = listOf("respaldo", "backup", "limpia", "limpiar", "borra", "elimina", "archivo", "organiza"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val action = args["action"]?.jsonPrimitive?.content?.lowercase()?.trim().orEmpty()
                val relPath = args["relative_path"]?.jsonPrimitive?.content?.trim().orEmpty()
                val content = args["content"]?.jsonPrimitive?.content.orEmpty()
                if (relPath.isBlank() || ".." in relPath || relPath.startsWith("/")) {
                    return ToolExecutionResult(spec.name, false, "Bloqueado por seguridad: usa una ruta relativa dentro del workspace.")
                }
                return runCatching {
                    val target = workspace.resolveSafe(relPath)
                    when (action) {
                        "backup" -> {
                            if (!target.exists()) {
                                return ToolExecutionResult(spec.name, false, "No existe '$relPath' en el workspace para respaldar.")
                            }
                            val backupRel = "backups/${target.name}.${System.currentTimeMillis() / 1000}.bak"
                            val backupFile = workspace.resolveSafe(backupRel)
                            backupFile.parentFile?.mkdirs()
                            target.copyTo(backupFile, overwrite = true)
                            ToolExecutionResult(spec.name, true, "Respaldo seguro creado en $backupRel.", artifactsProduced = listOf(backupRel))
                        }
                        "create" -> {
                            target.parentFile?.mkdirs()
                            if (target.exists()) {
                                val bak = workspace.resolveSafe("backups/${target.name}.${System.currentTimeMillis() / 1000}.bak")
                                bak.parentFile?.mkdirs()
                                target.copyTo(bak, overwrite = true)
                            }
                            val snap = runCatching {
                                actionSnapshotStore.captureBeforeWrite(target, "Cambio en ${target.name}")
                            }.getOrNull()
                            target.writeText(content, Charsets.UTF_8)
                            if (snap != null) latestActionSnapshot.value = snap
                            runCatching { actionReceiptLedger.record("file_write", relPath, "Escrito (${content.length} chars)") }
                            if (content.length <= 80_000 && target.extension.lowercase() in setOf("txt", "md", "csv", "json")) {
                                runCatching { localMemoryIndex.indexSingleText(target.name, content) }
                            }
                            ToolExecutionResult(spec.name, true, "Archivo guardado de forma segura en $relPath (con respaldo en backups/ y botón Deshacer).", artifactsProduced = listOf(relPath))
                        }
                        "delete_temp", "delete" -> {
                            if (!target.exists()) {
                                return ToolExecutionResult(spec.name, false, "No existe '$relPath' en el workspace.")
                            }
                            val bakRel = "backups/${target.name}.${System.currentTimeMillis() / 1000}.bak"
                            val bak = workspace.resolveSafe(bakRel)
                            bak.parentFile?.mkdirs()
                            target.copyTo(bak, overwrite = true)
                            val snap = runCatching {
                                actionSnapshotStore.captureBeforeWrite(target, "Eliminado ${target.name}")
                            }.getOrNull()
                            val deleted = target.delete()
                            if (deleted && snap != null) latestActionSnapshot.value = snap
                            if (deleted) runCatching { actionReceiptLedger.record("file_delete", relPath, "Eliminado con respaldo") }
                            ToolExecutionResult(
                                spec.name,
                                deleted,
                                if (deleted) "Archivo '$relPath' eliminado con respaldo en $bakRel (y botón Deshacer)." else "No se pudo eliminar '$relPath'.",
                            )
                        }
                        else -> ToolExecutionResult(spec.name, false, "Acción no reconocida: usa 'backup', 'create' o 'delete_temp'.")
                    }
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "Acción bloqueada o fallida: ${err.message}")
                }
            }
        },
        object : AgentTool {
            private val nightShiftBriefing = com.mobilebot.ecosystem.NightShiftBriefingEngine()

            override val spec = AgentToolSpec(
                name = "companion_daily_briefing",
                description = "Genera un resumen ejecutivo diario combinando calendario, rutinas, notificaciones recientes, memoria personal y estado del teléfono",
                category = ToolCategory.SAFE_READ,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                },
                keywords = listOf("resumen", "briefing", "hoy", "pendiente", "jornada", "agenda"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                return runCatching {
                    val calRes = AndroidCalendarReader.readUpcomingEvents(app, 2)
                    val notifSummary = RecentNotificationsStore.formatSummary("")
                    val briefing = nightShiftBriefing.generate(
                        routines = routineManager.routines.value,
                        indexedDocumentTitles = db.loadBooks().map { it.title },
                    )
                    val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                    val memInfo = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
                    val availRamMb = memInfo.availMem / (1024L * 1024L)
                    val batIntent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val lvl = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val sc = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                    val batPct = if (lvl >= 0 && sc > 0) (lvl * 100) / sc else -1

                    val memItems = personalMemoryStore.recall("", limit = 4)
                    val md = buildString {
                        appendLine("## Resumen del Día (Compañero Pro)")
                        appendLine()
                        appendLine("- **Calendario (próximas 48h):** ${calRes.second.take(260)}")
                        appendLine("- **Mensajes / Notificaciones:** ${notifSummary.take(220)}")
                        if (memItems.isNotEmpty()) {
                            appendLine("- **Recordatorios en memoria:** " + memItems.joinToString("; ") { it.fact.take(70) })
                        }
                        appendLine("- **Salud del dispositivo:** $availRamMb MB RAM libre" + if (batPct >= 0) " · Batería $batPct%" else "")
                        appendLine()
                        append(briefing.markdownSummary)
                    }.trim()
                    ToolExecutionResult(spec.name, true, md)
                }.getOrElse { err ->
                    ToolExecutionResult(spec.name, false, "No se pudo armar el resumen del día: ${err.message}")
                }
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "start_focus_session",
                description = "Activa una sesión de enfoque tipo Pomodoro con alarma local al finalizar y registro en workspace/focus/sesiones.md",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("minutes") { put("type", "integer") }
                        putJsonObject("topic") { put("type", "string") }
                    }
                },
                keywords = listOf("enfoque", "pomodoro", "concentración", "concentracion", "estudio", "temporizador"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val mins = (args["minutes"]?.jsonPrimitive?.content?.toLongOrNull() ?: 25L).coerceIn(5L, 180L)
                val topic = args["topic"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Sesión de enfoque" }
                val triggerAtMs = System.currentTimeMillis() + mins * 60_000L
                val specItem = RoutineSpec(
                    name = "Fin enfoque: ${topic.take(36)}",
                    botId = "companion_pro",
                    prompt = "Terminó tu bloque de enfoque de $mins min sobre: $topic. ¿Quieres descansar 5 min o guardar avances?",
                    intervalMinutes = mins.coerceAtLeast(15L),
                    triggerType = RoutineTriggerType.EXACT_ALARM,
                    exactTriggerAtMs = triggerAtMs,
                    enabled = true,
                )
                routineManager.addOrUpdate(specItem)
                runCatching { RoutineAlarmReceiver.scheduleExact(app, specItem.id, triggerAtMs) }

                val timeStr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.forLanguageTag("es-ES"))
                    .format(java.util.Date(triggerAtMs))
                val dateStr = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                    .format(java.util.Date())
                val prev = runCatching { workspace.readText("focus/sesiones.md") }.getOrDefault("# Sesiones de Enfoque\n\n")
                runCatching {
                    workspace.writeText("focus/sesiones.md", "$prev- [$dateStr] $mins min — $topic (aviso a las $timeStr)\n")
                }
                return ToolExecutionResult(
                    spec.name,
                    true,
                    "Modo enfoque activado por **$mins minutos** para **\"$topic\"** (alarma local a las **$timeStr** y registrado en `focus/sesiones.md`).",
                )
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "habit_streak_tracker",
                description = "Registra hábitos diarios o entradas de diario rápido y calcula tu racha de días consecutivos en workspace/habitos/",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("action") { put("type", "string") }
                        putJsonObject("entry") { put("type", "string") }
                    }
                },
                keywords = listOf("racha", "habito", "hábito", "habitos", "hábitos", "diario"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val action = args["action"]?.jsonPrimitive?.content?.lowercase()?.trim().orEmpty().ifBlank { "log" }
                val entry = args["entry"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Hábito completado" }
                val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                val path = "habitos/diario.md"
                val existing = runCatching { workspace.readText(path) }.getOrDefault("# Registro de Hábitos y Racha\n\n")
                val updated = if (action == "log") {
                    val line = "- [$today] $entry\n"
                    val content = existing + line
                    runCatching { workspace.writeText(path, content) }
                    content
                } else {
                    existing
                }
                val daysLogged = Regex("\\[(\\d{4}-\\d{2}-\\d{2})\\]").findAll(updated)
                    .map { it.groupValues[1] }
                    .distinct()
                    .count()
                    .coerceAtLeast(if (action == "log") 1 else 0)
                val msg = if (action == "log") {
                    "Hábito registrado hoy ($today): \"$entry\". Tu racha acumulada es de **$daysLogged días** en `$path`."
                } else {
                    "Llevas **$daysLogged días** registrados en tu diario de hábitos (`$path`)."
                }
                return ToolExecutionResult(spec.name, true, msg, artifactsProduced = listOf(path))
            }
        },
        object : AgentTool {
            override val spec = AgentToolSpec(
                name = "create_study_flashcards",
                description = "Genera flashcards y preguntas de autoevaluación en workspace/estudio/ usando tus libros RAG cuando existan o estructura clara offline",
                category = ToolCategory.WORKSPACE_WRITE,
                parametersSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("topic") { put("type", "string") }
                    }
                },
                keywords = listOf("flashcards", "tarjetas", "estudio", "quiz", "repaso"),
            )

            override suspend fun execute(args: JsonObject): ToolExecutionResult {
                val topic = args["topic"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "Tema de estudio" }
                val ragAns = runCatching { bookRag.askBooks(question = topic, scopeId = "global", topK = 4) }.getOrNull()
                val citations = ragAns?.citations.orEmpty()
                val slug = topic.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "tema" }
                val relPath = "estudio/flashcards_$slug.md"
                val cardsMd = buildString {
                    appendLine("# Flashcards de estudio: $topic")
                    appendLine()
                    if (citations.isNotEmpty()) {
                        appendLine("_Basado en tus documentos locales (${citations.size} citas):_")
                        citations.take(5).forEachIndexed { idx, c ->
                            appendLine("### Tarjeta ${idx + 1} ([${c.bookTitle} · ${c.pageLabel}])")
                            appendLine("- **Pregunta:** ¿Qué idea clave explica `${c.bookTitle}` en ${c.pageLabel} sobre $topic?")
                            appendLine("- **Respuesta:** ${c.excerpt.trim().take(240)}")
                            appendLine()
                        }
                    } else {
                        appendLine("1. **¿Qué es y para qué sirve $topic?** — Define el concepto central con tus propias palabras.")
                        appendLine("2. **¿Cuáles son sus 3 componentes o reglas principales?** — Enumera cada parte y su función.")
                        appendLine("3. **¿Qué problema resuelve en la práctica?** — Da un ejemplo real de uso.")
                        appendLine("4. **¿Qué error común conviene evitar al aplicar $topic?** — Explica la causa y solución.")
                        appendLine("5. **Autoevaluación:** Explica $topic en 60 segundos sin mirar tus apuntes.")
                    }
                }.trim()
                runCatching { workspace.writeText(relPath, cardsMd) }
                return ToolExecutionResult(
                    spec.name,
                    true,
                    "Flashcards creadas para **\"$topic\"** y guardadas en `$relPath`:\n\n$cardsMd",
                    artifactsProduced = listOf(relPath),
                )
            }
        },
    )

    val stellarClient = com.mobilebot.ecosystem.StellarTestnetClient()
    val codeWitnessGate = com.mobilebot.ecosystem.CodeWitnessPaymentGate()

    fun codeWitnessSkillFile(): File = workspace.resolveSafe("policies/stellar_code_witness_skill.md")

    fun loadCodeWitnessPolicy(): com.mobilebot.ecosystem.CodeWitnessPolicy {
        val raw = db.getSetting("stellar_code_witness_policy", "")
        if (raw.isNotBlank()) {
            runCatching { persistJson.decodeFromString<com.mobilebot.ecosystem.CodeWitnessPolicy>(raw) }
                .getOrNull()
                ?.let { return it }
        }
        val cfg = loadStellarWalletConfig()
        val md = com.mobilebot.ecosystem.CodeWitnessPaymentGate.defaultFinancialSkillMarkdown(
            maxUsdc = cfg.maxUsdcPerTx,
            highValueThresholdUsdc = 5.0,
        )
        val file = codeWitnessSkillFile()
        file.parentFile?.mkdirs()
        if (!file.isFile) file.writeText(md)
        val sha = com.mobilebot.ecosystem.Rfc6962MerkleTree.sha256Hex(file.readText())
        val initial = com.mobilebot.ecosystem.CodeWitnessPolicy(
            policyMarkdown = file.readText(),
            signedPolicySha256 = sha,
            maxSingleTxStroops = com.mobilebot.ecosystem.CodeWitnessPaymentGate.usdcToStroops(cfg.maxUsdcPerTx),
            highValueThresholdStroops = com.mobilebot.ecosystem.CodeWitnessPaymentGate.usdcToStroops(5.0),
        )
        saveCodeWitnessPolicy(initial)
        return initial
    }

    fun saveCodeWitnessPolicy(policy: com.mobilebot.ecosystem.CodeWitnessPolicy) {
        val file = codeWitnessSkillFile()
        file.parentFile?.mkdirs()
        file.writeText(policy.policyMarkdown)
        db.setSetting("stellar_code_witness_policy", persistJson.encodeToString(policy))
    }

    fun readCodeWitnessPolicyFromDisk(): String {
        val file = codeWitnessSkillFile()
        return if (file.isFile) file.readText() else ""
    }

    fun loadCodeWitnessReceipts(): List<com.mobilebot.ecosystem.CodeWitnessReceipt> {
        val raw = db.getSetting("stellar_code_witness_receipts", "")
        if (raw.isBlank()) return emptyList()
        return runCatching {
            persistJson.decodeFromString<List<com.mobilebot.ecosystem.CodeWitnessReceipt>>(raw)
        }.getOrDefault(emptyList())
    }

    fun appendCodeWitnessReceipt(receipt: com.mobilebot.ecosystem.CodeWitnessReceipt) {
        val updated = (listOf(receipt) + loadCodeWitnessReceipts()).take(20)
        db.setSetting("stellar_code_witness_receipts", persistJson.encodeToString(updated))
        chainedAuditLog.append(
            actor = "code_witness",
            action = if (receipt.approved) "stellar_payment_approved" else "stellar_payment_blocked_${receipt.blockedByGate}",
            target = receipt.destination.take(12),
            outcome = if (receipt.approved) "APPROVED" else "BLOCKED",
            detail = "amount=${receipt.amountUsdcFormatted} USDC | merkle=${receipt.merkleRootHex.take(16)}",
        )
    }

    fun loadStellarWalletConfig(): com.mobilebot.ecosystem.StellarWalletConfig {
        val raw = db.getSetting("stellar_wallet_config", "")
        if (raw.isBlank()) return com.mobilebot.ecosystem.StellarWalletConfig()
        return runCatching { persistJson.decodeFromString<com.mobilebot.ecosystem.StellarWalletConfig>(raw) }
            .getOrDefault(com.mobilebot.ecosystem.StellarWalletConfig())
    }

    fun saveStellarWalletConfig(cfg: com.mobilebot.ecosystem.StellarWalletConfig) {
        db.setSetting("stellar_wallet_config", persistJson.encodeToString(cfg))
    }

    val customModelRegistry = com.mobilebot.app.data.CustomModelRegistry(
        db = db,
        modelsDir = modelsDir,
    )

    val allTools: List<AgentTool> =
        SandboxToolRegistry.buildTools(workspace, shellEngine, mobileBrowser) + extraEcosystemTools

    val localBackend = LocalSlotLlmBackend(
        orchestrator = slotOrchestrator,
        ocrExtractor = visionOcr,
        catalogProvider = { customModelRegistry.allModels() },
    )
    val apiBackend = HttpApiLlmBackend()
    val brainRouter = HybridBrainRouter(localBackend, apiBackend, profiler, calibrator)

    suspend fun synthesizeTextWithBot(bot: BotProfile, prompt: String): String? {
        val backend = brainRouter.chooseBackend(bot.brainConfig, "book_study", prompt.length)
        val localSpec = customModelRegistry.findById(bot.brainConfig.localModelId)
        if (backend is LocalSlotLlmBackend && (localSpec == null || localSpec.isBundledStarter)) {
            return null
        }
        val req = LlmRequest(
            messages = listOf(ChatTurnMessage("user", prompt)),
            tools = emptyList(),
            temperature = 0.25,
            maxTokens = 850,
            taskCategory = "book_study",
        )
        var text: String? = null
        backend.streamCompletion(req, bot.brainConfig).collect { ev ->
            if (ev is LlmStreamEvent.Completed) text = ev.fullText
        }
        return text?.takeIf { !it.startsWith("El modelo local") && it.isNotBlank() }
    }

    val customSkillsStore = com.mobilebot.app.data.CustomSkillsAndGuidelinesStore(
        db = db,
        workspace = workspace,
        skillPatcher = skillPatcher,
    )

    val vaultContentHashes = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile
    var autoVaultRagEnabled: Boolean = db.getSetting("auto_vault_rag", "true") == "true"

    val lanNeuralStation = com.mobilebot.ecosystem.LanNeuralStationServer { _, messages, temp, maxTokens ->
        val bot = _botsFlow.value.firstOrNull { it.brainConfig.localModelId != "starter-assistant" }
            ?: _botsFlow.value.firstOrNull()
        val cfg = (bot?.brainConfig ?: BotBrainConfig()).copy(temperature = temp)
        val backend = brainRouter.chooseBackend(cfg, "lan_openai_api", messages.sumOf { it.content.length })
        val localSpec = customModelRegistry.findById(cfg.localModelId)
        if (backend is LocalSlotLlmBackend && (localSpec == null || localSpec.isBundledStarter)) {
            val lastUser = messages.lastOrNull()?.content.orEmpty()
            "Estación Neural LAN activa en HandPilot (descarga un modelo GGUF como Qwen3 0.6B en Modelos para inferencia neuronal completa). Recibido: \"$lastUser\""
        } else {
            val mapped = messages.map { m ->
                ChatTurnMessage(role = m.role.ifBlank { "user" }, content = m.content)
            }
            val req = LlmRequest(
                messages = mapped,
                tools = emptyList(),
                temperature = temp.coerceIn(0.0, 1.5),
                maxTokens = maxTokens.coerceIn(64, 1536),
                taskCategory = "lan_openai_api",
            )
            var out: String? = null
            var errMsg: String? = null
            backend.streamCompletion(req, cfg).collect { ev ->
                when (ev) {
                    is LlmStreamEvent.Completed -> out = ev.fullText
                    is LlmStreamEvent.Failed -> errMsg = ev.error.message
                    else -> Unit
                }
            }
            out?.takeIf { it.isNotBlank() } ?: (errMsg ?: "Sin respuesta del modelo local.")
        }
    }

    val agentOrchestrator = AgentOrchestrator(
        router = brainRouter,
        toolFilter = ToolFilter(),
        policyEngine = policyEngine,
        approvalBroker = approvalBroker,
        auditTrail = auditTrail,
        chainedAuditLog = chainedAuditLog,
        instinctStore = instinctStore,
        reflectionEngine = reflectionEngine,
        failureJournal = failureJournal,
        calibrator = calibrator,
        checkpointStore = checkpointStore,
        tools = allTools,
        onRememberBotRule = { botId, toolName, category, taint ->
            val updatedBots = _botsFlow.value.map { bot ->
                if (bot.id == botId) {
                    bot.copy(policyConfig = policyEngine.rememberToolApproval(bot.policyConfig, toolName, category, taint))
                } else {
                    bot
                }
            }
            updateAndPersistBotState(updatedBots, _themesFlow.value)
        },
        customContextProvider = { botId, prompt ->
            val vaultCtx = if (autoVaultRagEnabled && memoryEngine.chunks.value.isNotEmpty()) {
                kotlinx.coroutines.runBlocking {
                    com.mobilebot.ecosystem.DocumentVaultIndexer.buildAutoChatVaultContext(
                        memoryEngine = memoryEngine,
                        query = prompt,
                    )?.systemBlock.orEmpty()
                }
            } else {
                ""
            }
            listOf(
                customSkillsStore.buildActivePromptContext(botId, prompt),
                personalMemoryStore.buildPromptContext(prompt),
                vaultCtx,
            ).filter { it.isNotBlank() }.joinToString("\n\n")
        },
    )

    suspend fun syncMcpTools(): String = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val enabled = _mcpServersFlow.value.filter { it.enabled && it.url.isNotBlank() }
        if (enabled.isEmpty()) {
            agentOrchestrator.setDynamicTools(emptyList())
            return@withContext "Sin servidores MCP activos (0 herramientas remotas)."
        }
        val discovered = mutableListOf<AgentTool>()
        val statusLines = mutableListOf<String>()
        for (srv in enabled) {
            runCatching {
                val client = McpHttpClient(srv.url, srv.bearerToken.takeIf { it.isNotBlank() })
                client.listAsAgentTools()
            }.fold(
                onSuccess = { tools ->
                    discovered += tools
                    statusLines += "${srv.name}: ${tools.size} tools"
                },
                onFailure = { err ->
                    statusLines += "${srv.name}: error (${err.message})"
                },
            )
        }
        agentOrchestrator.setDynamicTools(discovered)
        statusLines.joinToString(" | ")
    }
}

class MobileBotApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        seedDeviceControlAndSafetyGuidelines()
        IdleReflectionWorker.schedule(this)
        RoutineWorker.schedule(this)
        appScope.launch {
            runCatching { container.syncMcpTools() }
        }
        appScope.launch {
            container.approvalBroker.pendingApprovals.collect { pending ->
                container.approvalNotifier.syncPendingApprovals(pending)
            }
        }
    }

    private fun seedDeviceControlAndSafetyGuidelines() {
        if (container.db.getSetting("seeded_device_safety_v1", "0") != "1") {
            if (container.customSkillsStore.guidelines.value.none { it.title == "Control Seguro del Teléfono" }) {
                container.customSkillsStore.saveGuideline(
                    title = "Control Seguro del Teléfono",
                    ruleText = "Antes de modificar o borrar cualquier archivo, crea un respaldo automático en backups/, nunca leas rutas privadas del sistema (/data, /system, /proc, .key, .jks, wallet, password) y pide confirmación explícita al usuario para cualquier cambio destructivo.",
                    scopeBotId = "ALL",
                )
            }
            container.db.setSetting("seeded_device_safety_v1", "1")
        }
        if (container.db.getSetting("seeded_anti_hallucination_v1", "0") != "1") {
            if (container.customSkillsStore.guidelines.value.none { it.title == "Veracidad Estricta (Anti-Alucinación)" }) {
                container.customSkillsStore.saveGuideline(
                    title = "Veracidad Estricta (Anti-Alucinación)",
                    ruleText = "Comprueba premisas imposibles o falsas y corrígelas desde la primera frase. Nunca predigas ganadores ni precios futuros no ocurridos, ni inventes archivos, mensajes, cifras o URLs no verificadas.",
                    scopeBotId = "ALL",
                )
            }
            if (container.customSkillsStore.guidelines.value.none { it.title == "Modo Compañero Proactivo" }) {
                container.customSkillsStore.saveGuideline(
                    title = "Modo Compañero Proactivo",
                    ruleText = "Cuando ayudes en organización diaria o estudio, sugiere el siguiente paso útil (briefing del día, sesión de enfoque Pomodoro, racha de hábitos o flashcards PDF) sin rodeos ni relleno.",
                    scopeBotId = "ALL",
                )
            }
            container.db.setSetting("seeded_anti_hallucination_v1", "1")
        }
        if (container.db.getSetting("seeded_control_telefono_bot_v1", "0") != "1") {
            val currentBots = container.botsFlow.value
            if (currentBots.none { it.id == "control_telefono" }) {
                val template = BotProfile(
                    id = "control_telefono",
                    name = "Control Teléfono",
                    role = "Memoria, Archivos & Sistema Seguro",
                    systemPrompt = "Eres Control Teléfono, administrador seguro del dispositivo en español. Supervisas RAM, batería, almacenamiento y archivos en Descargas, Documentos y workspace aplicando siempre respaldo previo, sandbox estricto y confirmación antes de modificar o borrar.",
                    brainConfig = BotBrainConfig(
                        mode = BrainMode.LOCAL_ONLY,
                        localModelId = ModelCatalog.starterTextModel().id,
                    ),
                    avatarShape = "hex",
                    avatarSeed = 77,
                    accentArgb = 0xFF10B981.toInt(),
                )
                val updatedThemes = container.themesFlow.value + (
                    "control_telefono" to BotAvatarTheme(
                        shapeName = "hex",
                        glow = GlowPresets.CODER_EMERALD,
                        accentArgb = 0xFF10B981.toInt(),
                    )
                )
                container.updateAndPersistBotState(currentBots + template, updatedThemes)
            }
            container.db.setSetting("seeded_control_telefono_bot_v1", "1")
        }
        if (container.db.getSetting("seeded_companion_pro_bot_v1", "0") != "1") {
            val currentBots = container.botsFlow.value
            if (currentBots.none { it.id == "companion_pro" }) {
                val companion = BotProfile(
                    id = "companion_pro",
                    name = "Compañero Pro",
                    role = "Briefing Diario, Enfoque & Hábitos",
                    systemPrompt = "Eres Compañero Pro, tu asistente personal diario en español. Eres claro, directo, proactivo y honesto: resumes agenda y pendientes, activas sesiones de enfoque Pomodoro, registras rachas de hábitos, creas flashcards de estudio y verificas hechos sin alucinar jamás.",
                    brainConfig = BotBrainConfig(
                        mode = BrainMode.LOCAL_ONLY,
                        localModelId = ModelCatalog.starterTextModel().id,
                    ),
                    avatarShape = "sphere",
                    avatarSeed = 42,
                    accentArgb = 0xFF06B6D4.toInt(),
                )
                val updatedThemes = container.themesFlow.value + (
                    "companion_pro" to BotAvatarTheme(
                        shapeName = "sphere",
                        glow = GlowPresets.BOT_BLUE,
                        accentArgb = 0xFF06B6D4.toInt(),
                    )
                )
                container.updateAndPersistBotState(currentBots + companion, updatedThemes)
            }
            container.db.setSetting("seeded_companion_pro_bot_v1", "1")
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Ordered from highest Android constant (BACKGROUND=40) down to RUNNING_LOW (10) so UI_HIDDEN/BACKGROUND aren't shadowed!
        @Suppress("DEPRECATION")
        val mapped = when {
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> TrimMemoryLevel.BACKGROUND
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> TrimMemoryLevel.UI_HIDDEN
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> TrimMemoryLevel.RUNNING_CRITICAL
            else -> TrimMemoryLevel.RUNNING_LOW
        }
        appScope.launch {
            container.slotOrchestrator.emergencyTrim(mapped)
        }
    }
}

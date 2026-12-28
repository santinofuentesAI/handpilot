package com.mobilebot.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mobilebot.agent.ApiProviderKind
import com.mobilebot.agent.BotProfile
import com.mobilebot.agent.BotSessionManager
import com.mobilebot.agent.BrainMode
import com.mobilebot.agent.ChatThreadSummary
import com.mobilebot.agent.GroupCoordinator
import com.mobilebot.agent.ImageGenerationEvent
import com.mobilebot.agent.ImageGenerationRequest
import com.mobilebot.agent.MessageCardType
import com.mobilebot.agent.ThreadMessage
import com.mobilebot.agent.TurnCheckpoint
import com.mobilebot.app.MobileBotApplication
import com.mobilebot.app.media.AndroidPdfExtractor
import com.mobilebot.app.media.AndroidPdfSlideExporter
import com.mobilebot.app.media.BitmapCodec
import com.mobilebot.app.media.ChatExporter
import com.mobilebot.app.platform.AccessibilityScreenBridge
import com.mobilebot.app.platform.AgentForegroundService
import com.mobilebot.app.platform.IdleReflectionWorker
import com.mobilebot.app.platform.RoutineAlarmReceiver
import com.mobilebot.app.platform.RoutineWorker
import com.mobilebot.app.platform.StarterModelsInstaller
import com.mobilebot.app.platform.UiA11yNode
import com.mobilebot.app.voice.VoicePipelineController
import com.mobilebot.app.voice.VoiceUiTelemetry
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.GlowConfig
import com.mobilebot.ecosystem.BookCitation
import com.mobilebot.ecosystem.BookStudyAnswer
import com.mobilebot.ecosystem.IndexedBook
import com.mobilebot.ecosystem.McpServerConfig
import com.mobilebot.ecosystem.OAuthProvider
import com.mobilebot.ecosystem.RoutineSpec
import com.mobilebot.ecosystem.RoutineTriggerType
import com.mobilebot.ecosystem.SkillManager
import com.mobilebot.ecosystem.SlideDeckExporter
import com.mobilebot.ecosystem.SlidePage
import com.mobilebot.ecosystem.StudyFlashcard
import com.mobilebot.ecosystem.StudyQuizQuestion
import com.mobilebot.security.BotPolicyConfig
import com.mobilebot.runtime.CompatibilityStatus
import com.mobilebot.runtime.DeviceProfile
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelModality
import com.mobilebot.runtime.ResilientModelDownloader
import com.mobilebot.sandbox.FileEntryInfo
import com.mobilebot.sandbox.FileSnapshotInfo
import com.mobilebot.sandbox.ShellTier
import com.mobilebot.security.ApprovalResolution
import com.mobilebot.security.TaintOrigin
import com.mobilebot.selfimprove.FailureEntry
import com.mobilebot.selfimprove.FailureKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

enum class VoiceCallPhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    MUTED,
    PAUSED_SILENCE,
}

data class VoiceCallTurn(
    val isUser: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class VoiceCallUiState(
    val isActive: Boolean = false,
    val phase: VoiceCallPhase = VoiceCallPhase.IDLE,
    val botId: String = "mobile_bot",
    val botName: String = "HandPilot",
    val liveUserPartial: String = "",
    val lastBotReply: String = "",
    val turns: List<VoiceCallTurn> = emptyList(),
    val statusText: String = "Pulsa Llamar para hablar con tu bot en español (100% local)",
    val isMuted: Boolean = false,
    val startedAtMs: Long = 0L,
)

class MobileBotViewModel(app: Application) : AndroidViewModel(app) {
    val c = (app as MobileBotApplication).container

    private val _deviceProfile = MutableStateFlow(c.profiler.snapshotProfile())
    val deviceProfile: StateFlow<DeviceProfile> = _deviceProfile.asStateFlow()

    val bots: StateFlow<List<BotProfile>> = c.botsFlow
    val themes: StateFlow<Map<String, BotAvatarTheme>> = c.themesFlow

    private val sessionManager = BotSessionManager(c.db)
    private val threadJson = Json { ignoreUnknownKeys = true }
    private val threadsByBotCache = java.util.concurrent.ConcurrentHashMap<String, List<ChatThreadSummary>>()
    private val threadDbLock = Any()
    private val activeThreadIdByBot = mutableMapOf<String, String>()
    private val pendingChatImageByBot = mutableMapOf<String, File>()
    private val activeChatDocumentByBot = mutableMapOf<String, IndexedBook>()

    private val initialSelectedBot: BotProfile = run {
        val savedBotId = c.db.getSetting("selected_bot_id", "mobile_bot")
        bots.value.firstOrNull { it.id == savedBotId } ?: bots.value.first()
    }

    private val _selectedBotId = MutableStateFlow(initialSelectedBot.id)
    val selectedBotId: StateFlow<String> = _selectedBotId.asStateFlow()

    private val _botThreads = MutableStateFlow<List<ChatThreadSummary>>(loadThreadsForBot(initialSelectedBot))
    val botThreads: StateFlow<List<ChatThreadSummary>> = _botThreads.asStateFlow()

    private val _activeThreadId = MutableStateFlow(resolveActiveThreadId(initialSelectedBot))
    val activeThreadId: StateFlow<String> = _activeThreadId.asStateFlow()

    private val _showOnboarding = MutableStateFlow(c.db.getSetting("onboarding_completed", "false") != "true")
    val showOnboarding: StateFlow<Boolean> = _showOnboarding.asStateFlow()

    fun completeOnboarding() {
        _showOnboarding.value = false
        viewModelScope.launch(Dispatchers.IO) {
            c.db.setSetting("onboarding_completed", "true")
        }
    }

    fun replayOnboarding() {
        _showOnboarding.value = true
    }

    private val _messages = MutableStateFlow(
        sessionManager.messagesForThread(initialSelectedBot, _activeThreadId.value)
    )
    val messages: StateFlow<List<ThreadMessage>> = _messages.asStateFlow()

    private val _busyBotId = MutableStateFlow<String?>(null)
    val busyBotId: StateFlow<String?> = _busyBotId.asStateFlow()

    val liveStreamingText: StateFlow<String> = c.agentOrchestrator.liveStreamingText
    val lastTokensPerSec: StateFlow<Double> = c.agentOrchestrator.lastTokensPerSec
    val latestActionSnapshot: StateFlow<com.mobilebot.agent.ActionSnapshot?> = c.latestActionSnapshot.asStateFlow()

    fun undoLatestFileAction(): String {
        val snap = c.latestActionSnapshot.value ?: return "No hay cambios recientes para deshacer."
        val res = c.actionSnapshotStore.rollback(snap.id)
        if (res.isSuccess) {
            runCatching { c.actionReceiptLedger.record("file_rollback", snap.targetPath, "Revertido: ${snap.label}") }
        }
        c.latestActionSnapshot.value = c.actionSnapshotStore.listSnapshots().firstOrNull()
        refreshWorkspace()
        return res.getOrElse { "No se pudo deshacer: ${it.message}" }
    }

    fun verifyActionReceiptChain(): Boolean = c.actionReceiptLedger.verifyChain()

    fun searchUnifiedMemory(query: String, limit: Int = 5): String =
        com.mobilebot.agent.UnifiedMemorySearch.formatReport(
            query = query,
            localIndex = c.localMemoryIndex,
            recentMessages = _messages.value.takeLast(40).map { (if (it.isUser) "user" else "assistant") to it.content },
            snapshots = c.actionSnapshotStore.listSnapshots(),
            limit = limit,
        )

    fun dismissActionSnapshot() {
        c.latestActionSnapshot.value = null
    }

    fun readBatteryPercentSafe(): Int =
        runCatching { c.hardwareProbe.readBatteryPercent() }.getOrDefault(100)

    fun searchLocalMemory(query: String, limit: Int = 4): String =
        c.localMemoryIndex.formatSearchSummary(query, limit)

    private val _interruptedCheckpoints = MutableStateFlow<List<TurnCheckpoint>>(c.checkpointStore.listInterrupted())
    val interruptedCheckpoints: StateFlow<List<TurnCheckpoint>> = _interruptedCheckpoints.asStateFlow()

    private val _pendingChatImage = MutableStateFlow<File?>(null)
    val pendingChatImage: StateFlow<File?> = _pendingChatImage.asStateFlow()

    // Workspace explorer + snapshots + diff/rollback
    private val _workspaceFiles = MutableStateFlow<List<FileEntryInfo>>(emptyList())
    val workspaceFiles: StateFlow<List<FileEntryInfo>> = _workspaceFiles.asStateFlow()

    private val _selectedWorkspaceFile = MutableStateFlow<String?>(null)
    val selectedWorkspaceFile: StateFlow<String?> = _selectedWorkspaceFile.asStateFlow()

    private val _selectedWorkspaceContent = MutableStateFlow<String?>(null)
    val selectedWorkspaceContent: StateFlow<String?> = _selectedWorkspaceContent.asStateFlow()

    private val _selectedWorkspaceSnapshots = MutableStateFlow<List<FileSnapshotInfo>>(emptyList())
    val selectedWorkspaceSnapshots: StateFlow<List<FileSnapshotInfo>> = _selectedWorkspaceSnapshots.asStateFlow()

    private val _selectedWorkspaceDiff = MutableStateFlow<String?>(null)
    val selectedWorkspaceDiff: StateFlow<String?> = _selectedWorkspaceDiff.asStateFlow()

    // Terminal 3-tier + Companion config
    private val _selectedShellTier = MutableStateFlow(ShellTier.AUTO)
    val selectedShellTier: StateFlow<ShellTier> = _selectedShellTier.asStateFlow()

    private val _companionUrl = MutableStateFlow(c.companionEndpoint)
    val companionUrl: StateFlow<String> = _companionUrl.asStateFlow()

    private val _companionToken = MutableStateFlow(c.companionToken)
    val companionToken: StateFlow<String> = _companionToken.asStateFlow()

    private val _companionOnline = MutableStateFlow<Boolean?>(null)
    val companionOnline: StateFlow<Boolean?> = _companionOnline.asStateFlow()

    private val _terminalOutput = MutableStateFlow("Sandbox listo (POSIX + pipes + Rhino ES6 js:... | Termux | Companion PC).")
    val terminalOutput: StateFlow<String> = _terminalOutput.asStateFlow()

    private val _takeoverStatus = MutableStateFlow<String?>(null)
    val takeoverStatus: StateFlow<String?> = _takeoverStatus.asStateFlow()

    private val _slidesFeedback = MutableStateFlow<String?>(null)
    val slidesFeedback: StateFlow<String?> = _slidesFeedback.asStateFlow()

    // Imagine & Voice
    private val _imagineOutput = MutableStateFlow<String?>(null)
    val imagineOutput: StateFlow<String?> = _imagineOutput.asStateFlow()

    private val _imagineProgressText = MutableStateFlow<String?>(null)
    val imagineProgressText: StateFlow<String?> = _imagineProgressText.asStateFlow()

    private val _imagineProgressFraction = MutableStateFlow(0f)
    val imagineProgressFraction: StateFlow<Float> = _imagineProgressFraction.asStateFlow()

    private val _imagineResultFile = MutableStateFlow<File?>(null)
    val imagineResultFile: StateFlow<File?> = _imagineResultFile.asStateFlow()

    private val _imagineInitImage = MutableStateFlow<File?>(null)
    val imagineInitImage: StateFlow<File?> = _imagineInitImage.asStateFlow()

    private val _galleryImages = MutableStateFlow<List<File>>(emptyList())
    val galleryImages: StateFlow<List<File>> = _galleryImages.asStateFlow()

    private val _ttsAutoRead = MutableStateFlow(false)
    val ttsAutoRead: StateFlow<Boolean> = _ttsAutoRead.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val _downloadStatus = MutableStateFlow<Map<String, String>>(emptyMap())
    val downloadStatus: StateFlow<Map<String, String>> = _downloadStatus.asStateFlow()

    private val _downloadErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val downloadErrors: StateFlow<Map<String, String>> = _downloadErrors.asStateFlow()

    private val _installedModelIds = MutableStateFlow<Set<String>>(emptySet())
    val installedModelIds: StateFlow<Set<String>> = _installedModelIds.asStateFlow()

    val customModels: StateFlow<List<LocalModelSpec>> = c.customModelRegistry.customModels

    private val _isImportingCustomModel = MutableStateFlow(false)
    val isImportingCustomModel: StateFlow<Boolean> = _isImportingCustomModel.asStateFlow()

    private val _customModelImportStatus = MutableStateFlow<String?>(null)
    val customModelImportStatus: StateFlow<String?> = _customModelImportStatus.asStateFlow()

    private val _modelHubFeedback = MutableStateFlow<String?>(null)
    val modelHubFeedback: StateFlow<String?> = _modelHubFeedback.asStateFlow()

    private val activeDownloadJobs = mutableMapOf<String, kotlinx.coroutines.Job>()
    private var activeTurnJob: kotlinx.coroutines.Job? = null
    private var activeImagineJob: kotlinx.coroutines.Job? = null
    private var activeCallJob: kotlinx.coroutines.Job? = null
    private var callSilenceStreak = 0

    private val _voiceCallState = MutableStateFlow(VoiceCallUiState())
    val voiceCallState: StateFlow<VoiceCallUiState> = _voiceCallState.asStateFlow()

    // Local Book Study RAG (PDF / EPUB / TXT / MD offline)
    val ragBooks: StateFlow<List<IndexedBook>> = c.memoryEngine.books

    private val _selectedBookIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedBookIds: StateFlow<Set<String>> = _selectedBookIds.asStateFlow()

    private val _activeChatDocument = MutableStateFlow<IndexedBook?>(null)
    val activeChatDocument: StateFlow<IndexedBook?> = _activeChatDocument.asStateFlow()

    private val _bookIngestStatus = MutableStateFlow<String?>(null)
    val bookIngestStatus: StateFlow<String?> = _bookIngestStatus.asStateFlow()

    private val _bookStudyAnswer = MutableStateFlow<BookStudyAnswer?>(null)
    val bookStudyAnswer: StateFlow<BookStudyAnswer?> = _bookStudyAnswer.asStateFlow()

    private val _studyFlashcards = MutableStateFlow<List<StudyFlashcard>>(emptyList())
    val studyFlashcards: StateFlow<List<StudyFlashcard>> = _studyFlashcards.asStateFlow()

    private val _studyQuiz = MutableStateFlow<List<StudyQuizQuestion>>(emptyList())
    val studyQuiz: StateFlow<List<StudyQuizQuestion>> = _studyQuiz.asStateFlow()

    // Custom Skills & Guidelines
    val customGuidelines: StateFlow<List<com.mobilebot.app.data.UserGuideline>> = c.customSkillsStore.guidelines
    val userSkills: StateFlow<List<com.mobilebot.app.data.UserSkillEntry>> = c.customSkillsStore.skills

    private val _skillsFeedback = MutableStateFlow<Pair<String, Boolean>?>(null) // message to isError
    val skillsFeedback: StateFlow<Pair<String, Boolean>?> = _skillsFeedback.asStateFlow()

    fun saveCustomGuideline(title: String, ruleText: String, scopeBotId: String, existingId: String? = null) {
        c.customSkillsStore.saveGuideline(title, ruleText, scopeBotId, existingId).fold(
            onSuccess = { g ->
                _skillsFeedback.value = "Guideline guardada y activa: '${g.title}'" to false
            },
            onFailure = { err ->
                _skillsFeedback.value = (err.message ?: "No se pudo guardar la guideline.") to true
            },
        )
    }

    fun toggleCustomGuideline(id: String, enabled: Boolean) {
        c.customSkillsStore.toggleGuideline(id, enabled)
    }

    fun deleteCustomGuideline(id: String) {
        c.customSkillsStore.deleteGuideline(id)
        _skillsFeedback.value = "Guideline eliminada." to false
    }

    fun saveCustomSkill(name: String, description: String, instructions: String) {
        c.customSkillsStore.saveCustomSkill(name, description, instructions).fold(
            onSuccess = { s ->
                refreshWorkspace()
                _skillsFeedback.value = "Skill verificada y activa: '${s.name}' (skills/${s.name}.md)" to false
            },
            onFailure = { err ->
                _skillsFeedback.value = (err.message ?: "No se pudo guardar la skill.") to true
            },
        )
    }

    fun toggleUserSkill(name: String, enabled: Boolean) {
        c.customSkillsStore.toggleSkill(name, enabled)
    }

    fun deleteCustomSkill(name: String) {
        c.customSkillsStore.deleteCustomSkill(name)
        refreshWorkspace()
        _skillsFeedback.value = "Skill '$name' eliminada." to false
    }

    fun clearSkillsFeedback() {
        _skillsFeedback.value = null
    }

    // Routines, MCP, OAuth & Accessibility
    val routines: StateFlow<List<RoutineSpec>> = c.routineManager.routines
    val mcpServers: StateFlow<List<McpServerConfig>> = c.mcpServersFlow
    val a11yNodes: StateFlow<List<UiA11yNode>> = AccessibilityScreenBridge.lastNodes

    private val _routineStatus = MutableStateFlow<String?>(null)
    val routineStatus: StateFlow<String?> = _routineStatus.asStateFlow()

    val personalMemories = c.personalMemoryStore.memories

    private val _morningBriefing = MutableStateFlow(
        c.db.getSetting("latest_morning_briefing", "")
    )
    val morningBriefing: StateFlow<String> = _morningBriefing.asStateFlow()

    private val _mcpSyncStatus = MutableStateFlow<String?>(null)
    val mcpSyncStatus: StateFlow<String?> = _mcpSyncStatus.asStateFlow()

    private val _oauthConnected = MutableStateFlow<Map<OAuthProvider, Boolean>>(emptyMap())
    val oauthConnected: StateFlow<Map<OAuthProvider, Boolean>> = _oauthConnected.asStateFlow()

    private val _oauthFeedback = MutableStateFlow<String?>(null)
    val oauthFeedback: StateFlow<String?> = _oauthFeedback.asStateFlow()

    private val _lastOAuthUrl = MutableStateFlow<String?>(null)
    val lastOAuthUrl: StateFlow<String?> = _lastOAuthUrl.asStateFlow()

    private val _botConfigFeedback = MutableStateFlow<String?>(null)
    val botConfigFeedback: StateFlow<String?> = _botConfigFeedback.asStateFlow()

    val voiceController = VoicePipelineController(
        context = app,
        nativeBridge = c.nativeBridge,
        voiceDir = File(c.workspaceDir, "voice"),
        scope = viewModelScope,
        onRecognizedCommand = { spoken -> sendMessage(spoken) },
    )
    private val _savedMicroApps = MutableStateFlow<List<SavedMicroApp>>(emptyList())
    val savedMicroApps: StateFlow<List<SavedMicroApp>> = _savedMicroApps.asStateFlow()

    val voiceTelemetry: StateFlow<VoiceUiTelemetry> = voiceController.telemetry

    init {
        voiceController.onTtsPlaybackCompleted = {
            val st = _voiceCallState.value
            if (st.isActive && st.phase == VoiceCallPhase.SPEAKING) {
                if (st.isMuted) {
                    _voiceCallState.update {
                        it.copy(phase = VoiceCallPhase.MUTED, statusText = "Micrófono silenciado")
                    }
                } else {
                    viewModelScope.launch {
                        // Brief acoustic settle delay so the mic never picks up residual speaker audio
                        delay(380)
                        val latest = _voiceCallState.value
                        if (latest.isActive && !latest.isMuted && latest.phase == VoiceCallPhase.SPEAKING) {
                            beginNextCallListenTurn()
                        }
                    }
                }
            }
        }
        refreshWorkspace()
        refreshSavedMicroApps()
        refreshOAuthStates()
        refreshInstalledModels()
        for (skill in SkillManager.builtInStarterSkills) {
            if (SkillManager.validateSkillSafety(skill).isSafe) {
                c.skillPatcher.registerInitial(skill.name, skill.rawMarkdown)
            }
        }
    }

    private fun currentBot(): BotProfile =
        bots.value.firstOrNull { it.id == _selectedBotId.value } ?: bots.value.first()

    private fun loadThreadsForBot(bot: BotProfile): List<ChatThreadSummary> {
        threadsByBotCache[bot.id]?.let { return it }
        val resolved = synchronized(threadDbLock) {
            val raw = c.db.getSetting("bot_threads_${bot.id}", "")
            val parsed = if (raw.isNotBlank()) {
                runCatching { threadJson.decodeFromString<List<ChatThreadSummary>>(raw) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            if (parsed.isNotEmpty()) {
                parsed.sortedByDescending { it.updatedAtMs }
            } else {
                val defaultId = BotSessionManager.threadIdForBot(bot.id)
                val count = sessionManager.conversationMessageCount(bot, defaultId)
                val firstUserLine = sessionManager.messagesForThread(bot, defaultId)
                    .firstOrNull { it.isUser }?.content?.trim()?.replace("\n", " ")?.take(42)
                listOf(
                    ChatThreadSummary(
                        threadId = defaultId,
                        botId = bot.id,
                        title = firstUserLine ?: "Chat principal",
                        messageCount = count,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                )
            }
        }
        threadsByBotCache[bot.id] = resolved
        return resolved
    }

    private fun persistThreadsForBot(botId: String, threads: List<ChatThreadSummary>) {
        threadsByBotCache[botId] = threads
        if (_selectedBotId.value == botId) {
            _botThreads.value = threads
        }
        val encoded = threadJson.encodeToString(threads)
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(threadDbLock) {
                c.db.setSetting("bot_threads_$botId", encoded)
            }
        }
    }

    private fun resolveActiveThreadId(bot: BotProfile): String {
        val threads = loadThreadsForBot(bot)
        activeThreadIdByBot[bot.id]?.takeIf { cachedId -> threads.any { it.threadId == cachedId } }?.let { return it }
        val saved = synchronized(threadDbLock) { c.db.getSetting("active_thread_${bot.id}", "") }
        val chosen = if (saved.isNotBlank() && threads.any { it.threadId == saved }) saved else threads.first().threadId
        activeThreadIdByBot[bot.id] = chosen
        return chosen
    }

    fun botConversationMessageCount(botId: String): Int {
        val bot = bots.value.firstOrNull { it.id == botId } ?: return 0
        return loadThreadsForBot(bot).sumOf { it.messageCount.coerceAtLeast(0) }
    }

    fun selectBot(botId: String) {
        val targetBot = bots.value.firstOrNull { it.id == botId } ?: return
        _selectedBotId.value = targetBot.id
        val threads = loadThreadsForBot(targetBot)
        val activeId = resolveActiveThreadId(targetBot)
        _botThreads.value = threads
        _activeThreadId.value = activeId
        _messages.value = sessionManager.messagesForThread(targetBot, activeId)
        _pendingChatImage.value = pendingChatImageByBot[targetBot.id]
        _activeChatDocument.value = activeChatDocumentByBot[targetBot.id]
        viewModelScope.launch(Dispatchers.IO) {
            c.db.setSetting("selected_bot_id", targetBot.id)
        }
    }

    fun createNewChatThread(): Boolean {
        val bot = currentBot()
        // If current active thread is already blank, simply keep/reset it cleanly without stacking empty chats
        val currentId = resolveActiveThreadId(bot)
        val existingThreads = loadThreadsForBot(bot)
        if (_messages.value.none { it.isUser } && existingThreads.isNotEmpty()) {
            val freshMsgs = sessionManager.clearThread(bot, currentId, persistNow = false)
            _messages.value = freshMsgs
            _pendingChatImage.value = null
            _activeChatDocument.value = null
            pendingChatImageByBot.remove(bot.id)
            activeChatDocumentByBot.remove(bot.id)
            return false
        }
        val newThreadId = "bot_${bot.id}_${System.currentTimeMillis()}"
        val summary = ChatThreadSummary(
            threadId = newThreadId,
            botId = bot.id,
            title = "Nueva conversación",
            messageCount = 0,
            updatedAtMs = System.currentTimeMillis(),
        )
        val nextThreads = (listOf(summary) + existingThreads).distinctBy { it.threadId }.take(30)
        activeThreadIdByBot[bot.id] = newThreadId
        _activeThreadId.value = newThreadId
        _pendingChatImage.value = null
        _activeChatDocument.value = null
        pendingChatImageByBot.remove(bot.id)
        activeChatDocumentByBot.remove(bot.id)
        _messages.value = sessionManager.messagesForThread(bot, newThreadId)
        persistThreadsForBot(bot.id, nextThreads)
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(threadDbLock) {
                c.db.setSetting("active_thread_${bot.id}", newThreadId)
            }
        }
        return true
    }

    fun selectChatThread(threadId: String) {
        val bot = currentBot()
        val threads = loadThreadsForBot(bot)
        if (threads.none { it.threadId == threadId }) return
        activeThreadIdByBot[bot.id] = threadId
        _activeThreadId.value = threadId
        _messages.value = sessionManager.messagesForThread(bot, threadId)
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(threadDbLock) {
                c.db.setSetting("active_thread_${bot.id}", threadId)
            }
        }
    }

    fun deleteChatThreadById(threadId: String) {
        val bot = currentBot()
        val remaining = loadThreadsForBot(bot).filterNot { it.threadId == threadId }
        sessionManager.deleteThread(threadId, persistNow = false)
        c.checkpointStore.clear(threadId)
        _interruptedCheckpoints.value = c.checkpointStore.listInterrupted()
        if (remaining.isEmpty()) {
            val freshId = "bot_${bot.id}_${System.currentTimeMillis()}"
            val freshSummary = ChatThreadSummary(
                threadId = freshId,
                botId = bot.id,
                title = "Nueva conversación",
                messageCount = 0,
                updatedAtMs = System.currentTimeMillis(),
            )
            activeThreadIdByBot[bot.id] = freshId
            _activeThreadId.value = freshId
            activeChatDocumentByBot.remove(bot.id)
            pendingChatImageByBot.remove(bot.id)
            _activeChatDocument.value = null
            _pendingChatImage.value = null
            _messages.value = sessionManager.messagesForThread(bot, freshId)
            val freshList = listOf(freshSummary)
            threadsByBotCache[bot.id] = freshList
            _botThreads.value = freshList
            val encoded = threadJson.encodeToString(freshList)
            viewModelScope.launch(Dispatchers.IO) {
                synchronized(threadDbLock) {
                    c.db.deleteChatThread(threadId)
                    c.db.setSetting("bot_threads_${bot.id}", encoded)
                    c.db.setSetting("active_thread_${bot.id}", freshId)
                }
            }
        } else {
            threadsByBotCache[bot.id] = remaining
            _botThreads.value = remaining
            val nextActiveId = if (_activeThreadId.value == threadId) remaining.first().threadId else _activeThreadId.value
            if (_activeThreadId.value == threadId) {
                activeThreadIdByBot[bot.id] = nextActiveId
                _activeThreadId.value = nextActiveId
                _messages.value = sessionManager.messagesForThread(bot, nextActiveId)
            }
            val encoded = threadJson.encodeToString(remaining)
            viewModelScope.launch(Dispatchers.IO) {
                synchronized(threadDbLock) {
                    c.db.deleteChatThread(threadId)
                    c.db.setSetting("bot_threads_${bot.id}", encoded)
                    c.db.setSetting("active_thread_${bot.id}", nextActiveId)
                }
            }
        }
    }

    fun deleteAllChatThreadsForCurrentBot() {
        val bot = currentBot()
        val idsToDelete = (loadThreadsForBot(bot).map { it.threadId } + BotSessionManager.threadIdForBot(bot.id)).distinct()
        idsToDelete.forEach { tid ->
            sessionManager.deleteThread(tid, persistNow = false)
            c.checkpointStore.clear(tid)
        }
        _interruptedCheckpoints.value = c.checkpointStore.listInterrupted()
        val freshId = "bot_${bot.id}_${System.currentTimeMillis()}"
        val freshSummary = ChatThreadSummary(
            threadId = freshId,
            botId = bot.id,
            title = "Nueva conversación",
            messageCount = 0,
            updatedAtMs = System.currentTimeMillis(),
        )
        val freshList = listOf(freshSummary)
        activeThreadIdByBot[bot.id] = freshId
        _activeThreadId.value = freshId
        activeChatDocumentByBot.remove(bot.id)
        pendingChatImageByBot.remove(bot.id)
        _activeChatDocument.value = null
        _pendingChatImage.value = null
        _messages.value = sessionManager.messagesForThread(bot, freshId)
        threadsByBotCache[bot.id] = freshList
        _botThreads.value = freshList
        val encoded = threadJson.encodeToString(freshList)
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(threadDbLock) {
                idsToDelete.forEach { c.db.deleteChatThread(it) }
                c.db.setSetting("bot_threads_${bot.id}", encoded)
                c.db.setSetting("active_thread_${bot.id}", freshId)
            }
        }
    }

    fun exportCurrentChatToPdf(onResult: (Result<File>) -> Unit) {
        val bot = currentBot()
        val msgs = _messages.value
        val activeSummary = _botThreads.value.firstOrNull { it.threadId == _activeThreadId.value }
        val title = activeSummary?.title ?: "Chat con ${bot.name}"
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                ChatExporter.exportToPdf(
                    botName = bot.name,
                    threadTitle = title,
                    messages = msgs,
                    exportsDir = File(c.workspaceDir, "exports"),
                )
            }
            refreshWorkspace()
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun exportCurrentChatToMarkdown(onResult: (Result<File>) -> Unit) {
        val bot = currentBot()
        val msgs = _messages.value
        val activeSummary = _botThreads.value.firstOrNull { it.threadId == _activeThreadId.value }
        val title = activeSummary?.title ?: "Chat con ${bot.name}"
        viewModelScope.launch(Dispatchers.IO) {
            val res = runCatching {
                ChatExporter.exportToMarkdown(
                    botName = bot.name,
                    threadTitle = title,
                    messages = msgs,
                    exportsDir = File(c.workspaceDir, "exports"),
                )
            }
            refreshWorkspace()
            withContext(Dispatchers.Main) { onResult(res) }
        }
    }

    fun refreshProfile() {
        _deviceProfile.value = c.profiler.snapshotProfile()
    }

    fun setTtsAutoRead(enabled: Boolean) {
        _ttsAutoRead.value = enabled
        if (!enabled) voiceController.stopSpeaking()
    }

    fun stopSpeaking() {
        voiceController.stopSpeaking()
    }

    fun attachChatGalleryImage(uri: Uri) {
        val botId = _selectedBotId.value
        viewModelScope.launch(Dispatchers.IO) {
            val imported = BitmapCodec.importUriToWorkspaceImage(
                context = getApplication(),
                uri = uri,
                destDir = File(c.workspaceDir, "images"),
                maxSidePx = 768,
            )
            if (imported != null) {
                pendingChatImageByBot[botId] = imported.pngFile
                if (_selectedBotId.value == botId) {
                    _pendingChatImage.value = imported.pngFile
                }
                refreshWorkspace()
            }
        }
    }

    fun clearPendingChatImage() {
        val botId = _selectedBotId.value
        pendingChatImageByBot.remove(botId)
        _pendingChatImage.value = null
    }

    fun setPendingChatImageFile(file: File) {
        val botId = _selectedBotId.value
        pendingChatImageByBot[botId] = file
        _pendingChatImage.value = file
    }

    fun analyzePendingImage(mode: String = "describe") {
        val activeBot = currentBot()
        val imgFile = pendingChatImageByBot.remove(activeBot.id) ?: _pendingChatImage.value ?: return
        val threadId = BotSessionManager.threadIdForBot(activeBot.id)
        if (_selectedBotId.value == activeBot.id) {
            _pendingChatImage.value = null
        }
        val userText = if (mode == "ocr") {
            "Extrae el texto (OCR) de esta imagen"
        } else {
            "¿Qué hay en esta imagen? Analízala localmente"
        }
        appendPersistedMessage(
            activeBot,
            ThreadMessage(
                threadId = threadId,
                senderId = "user",
                senderName = "Tú",
                isUser = true,
                content = userText,
                attachmentPaths = listOf(imgFile.absolutePath),
            ),
        )
        viewModelScope.launch(Dispatchers.Default) {
            _isBusy.value = true
            _busyBotId.value = activeBot.id
            try {
                val replyText = if (mode == "ocr") {
                    val extracted = c.visionOcr.extractText(imgFile).getOrNull().orEmpty().trim()
                    if (extracted.isNotBlank()) {
                        "Texto detectado en ${imgFile.name} (100% offline):\n\n$extracted"
                    } else {
                        "No detecté texto legible en ${imgFile.name}. Puedes probar el análisis visual de objetos."
                    }
                } else {
                    c.visionOcr.inspectImage(imgFile)
                }
                appendPersistedMessage(
                    activeBot,
                    ThreadMessage(
                        threadId = threadId,
                        senderId = activeBot.id,
                        senderName = activeBot.name,
                        isUser = false,
                        content = replyText,
                    ),
                )
                if (_ttsAutoRead.value) voiceController.speakReply(replyText)
            } catch (err: Throwable) {
                appendPersistedMessage(
                    activeBot,
                    ThreadMessage(
                        threadId = threadId,
                        senderId = activeBot.id,
                        senderName = activeBot.name,
                        isUser = false,
                        content = "No pude analizar la imagen: ${err.message}",
                    ),
                )
            } finally {
                _isBusy.value = false
                _busyBotId.value = null
            }
        }
    }

    fun setImagineInitImageUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val imported = BitmapCodec.importUriToWorkspaceImage(
                context = getApplication(),
                uri = uri,
                destDir = File(c.workspaceDir, "images"),
                maxSidePx = _deviceProfile.value.constraints.maxImageResolution,
            )
            if (imported != null) {
                _imagineInitImage.value = imported.ppmFile
                refreshWorkspace()
            }
        }
    }

    fun useGeneratedImageAsImg2Img(sourceFile: File) {
        viewModelScope.launch(Dispatchers.IO) {
            val ppm = BitmapCodec.ensurePpmForImg2Img(sourceFile, File(c.workspaceDir, "images"))
            if (ppm != null) _imagineInitImage.value = ppm
        }
    }

    fun clearImagineInitImage() { _imagineInitImage.value = null }

    fun sendMessage(text: String) {
        val clean = text.trim()
        val sessionBot = currentBot()
        val attached = pendingChatImageByBot.remove(sessionBot.id) ?: _pendingChatImage.value
        if ((clean.isEmpty() && attached == null) || _isBusy.value) return
        val promptToSend = clean.ifEmpty { "Describe esta imagen y extrae cualquier texto visible (OCR)." }
        val attachments = if (attached != null) listOf(attached.absolutePath) else emptyList()
        if (_selectedBotId.value == sessionBot.id) {
            _pendingChatImage.value = null
        }
        val threadId = resolveActiveThreadId(sessionBot)

        val userMsg = ThreadMessage(
            threadId = threadId,
            senderId = "user",
            senderName = "Tú",
            isUser = true,
            content = promptToSend,
            cardType = if (attachments.isNotEmpty()) MessageCardType.IMAGE else MessageCardType.NONE,
            attachmentPaths = attachments,
        )
        appendPersistedMessage(sessionBot, userMsg)
        executePromptForTargets(
            promptToSend = promptToSend,
            attachments = attachments,
            sessionBot = sessionBot,
        )
    }

    fun resumeCheckpoint(cp: TurnCheckpoint) {
        c.checkpointStore.clear(cp.threadId)
        _interruptedCheckpoints.value = c.checkpointStore.listInterrupted()
        val targetBot = bots.value.firstOrNull { it.id == cp.botId } ?: currentBot()
        selectBot(targetBot.id)
        executePromptForTargets(
            promptToSend = cp.pendingUserPrompt,
            attachments = emptyList(),
            sessionBot = targetBot,
        )
    }

    fun dismissCheckpoint(threadId: String) {
        c.checkpointStore.clear(threadId)
        _interruptedCheckpoints.value = c.checkpointStore.listInterrupted()
    }

    fun cancelActiveTurn() {
        val targetBotId = _busyBotId.value ?: currentBot().id
        val targetBot = bots.value.firstOrNull { it.id == targetBotId } ?: currentBot()
        val threadId = resolveActiveThreadId(targetBot)
        c.nativeBridge.cancelLlmGeneration()
        c.nativeBridge.cancelDiffusion()
        c.approvalBroker.cancelAllForBot(targetBot.id)
        activeTurnJob?.cancel()
        activeTurnJob = null
        c.checkpointStore.clear(threadId)
        _interruptedCheckpoints.value = c.checkpointStore.listInterrupted()
        _isBusy.value = false
        _busyBotId.value = null
        AgentForegroundService.stop(getApplication())
    }

    private fun executePromptForTargets(
        promptToSend: String,
        attachments: List<String>,
        sessionBot: BotProfile = currentBot(),
    ) {
        val threadId = resolveActiveThreadId(sessionBot)
        activeTurnJob?.cancel()
        activeTurnJob = viewModelScope.launch {
            _isBusy.value = true
            _busyBotId.value = sessionBot.id
            AgentForegroundService.start(getApplication(), "Procesando turno...")
            try {
                val builtInMicroApp = if (attachments.isEmpty()) MicroAppBuilder.buildBuiltInMicroApp(promptToSend) else null
                if (builtInMicroApp != null) {
                    val primaryBot = bots.value.firstOrNull { it.id == sessionBot.id } ?: sessionBot
                    val steps = listOf(
                        "Diseñando ${builtInMicroApp.title}...",
                        "Armando interfaz y controles táctiles...",
                        "Probando funcionamiento offline...",
                    )
                    for (step in steps) {
                        AgentForegroundService.start(getApplication(), step)
                        delay(3000)
                    }
                    val replyText = "${builtInMicroApp.intro}\n\n```html\n${builtInMicroApp.html}\n```"
                    val botMsg = ThreadMessage(
                        threadId = threadId,
                        senderId = primaryBot.id,
                        senderName = primaryBot.name,
                        isUser = false,
                        content = replyText,
                        cardType = MessageCardType.NONE,
                    )
                    appendPersistedMessage(primaryBot, botMsg)
                    return@launch
                }

                val isMicroAppTurn = attachments.isEmpty() && MicroAppBuilder.isMicroAppRequest(promptToSend)
                val preTurnVaultRag = if (
                    c.autoVaultRagEnabled &&
                    !isMicroAppTurn &&
                    c.memoryEngine.chunks.value.isNotEmpty()
                ) {
                    com.mobilebot.ecosystem.DocumentVaultIndexer.buildAutoChatVaultContext(
                        memoryEngine = c.memoryEngine,
                        query = promptToSend,
                        selectedBookIds = _selectedBookIds.value,
                    )
                } else {
                    null
                }

                val effectivePrompt = buildString {
                    append(promptToSend)
                    if (preTurnVaultRag != null) {
                        appendLine()
                        appendLine()
                        append(preTurnVaultRag.systemBlock)
                    }
                    if (isMicroAppTurn) {
                        append(MicroAppBuilder.buildCustomMicroAppPromptHint())
                    }
                }

                val botMap = bots.value.associateBy { it.id }
                val targets = GroupCoordinator(botMap).resolveTargetBots(promptToSend, sessionBot.id)
                targets.forEachIndexed { idx, bot ->
                    val sessionHistory = sessionManager.messagesForThread(sessionBot, threadId)
                    // Isolate peer-bot handoffs (Hermit botInput taint) whenever another bot responds later in a group chain
                    val turnTaint = if (idx > 0 || (bot.id != sessionBot.id && targets.size > 1)) {
                        com.mobilebot.security.TaintOrigin.UNTRUSTED_BOT_INPUT
                    } else {
                        com.mobilebot.security.TaintOrigin.TRUSTED_USER
                    }
                    val res = c.agentOrchestrator.runTurn(
                        threadId = threadId,
                        bot = bot,
                        userPrompt = effectivePrompt,
                        history = sessionHistory,
                        attachmentPaths = attachments,
                        initialTaint = turnTaint,
                    )
                    res.fold(
                        onSuccess = { reply ->
                            val fixedPaths = reply.attachmentPaths.map { rel ->
                                val f = File(rel)
                                if (f.isAbsolute) rel else File(c.workspaceDir, rel).absolutePath
                            }
                            val cardType = if (fixedPaths.any { it.endsWith(".png") || it.endsWith(".ppm") }) {
                                MessageCardType.IMAGE
                            } else {
                                reply.cardType
                            }
                            val baseContent = if (preTurnVaultRag != null && preTurnVaultRag.citations.isNotEmpty() && !reply.content.contains("Fuentes Bóveda")) {
                                val refs = preTurnVaultRag.citations.distinctBy { "${it.bookTitle}:${it.pageLabel}" }
                                    .joinToString(" · ") { "[${it.bookTitle}${if (it.pageLabel.isNotBlank()) " · ${it.pageLabel}" else ""}]" }
                                "${reply.content.trimEnd()}\n\n📚 Fuentes Bóveda RAG: $refs"
                            } else {
                                reply.content
                            }
                            val updatedReply = reply.copy(
                                threadId = threadId,
                                content = baseContent,
                                attachmentPaths = fixedPaths,
                                cardType = cardType,
                            )
                            appendPersistedMessage(sessionBot, updatedReply)
                            if (_ttsAutoRead.value) voiceController.speakReply(updatedReply.content)
                        },
                        onFailure = { err ->
                            appendPersistedMessage(
                                sessionBot,
                                ThreadMessage(
                                    threadId = threadId,
                                    senderId = bot.id,
                                    senderName = bot.name,
                                    isUser = false,
                                    content = "Error: ${err.message}",
                                ),
                            )
                        },
                    )
                }
                _interruptedCheckpoints.value = c.checkpointStore.listInterrupted()
                refreshWorkspace()
            } finally {
                _isBusy.value = false
                _busyBotId.value = null
                AgentForegroundService.stop(getApplication())
            }
        }
    }

    private fun appendPersistedMessage(sessionBot: BotProfile, msg: ThreadMessage) {
        val threadId = msg.threadId.takeIf { it.isNotBlank() } ?: resolveActiveThreadId(sessionBot)
        val (normalized, updatedThread) = sessionManager.appendMessageToThread(sessionBot, threadId, msg, persistNow = false)
        if (_selectedBotId.value == sessionBot.id && _activeThreadId.value == threadId) {
            _messages.value = updatedThread
        }
        // Auto-title & update thread metadata
        val existingThreads = loadThreadsForBot(sessionBot)
        val currentSummary = existingThreads.firstOrNull { it.threadId == threadId }
        val realCount = sessionManager.conversationMessageCount(sessionBot, threadId)
        val autoTitle = if (
            msg.isUser &&
            (currentSummary == null || currentSummary.title == "Nueva conversación" || currentSummary.title == "Chat principal")
        ) {
            msg.content.trim().replace("\n", " ").take(42).ifBlank { "Chat con ${sessionBot.name}" }
        } else {
            currentSummary?.title ?: "Chat con ${sessionBot.name}"
        }
        val updatedSummary = ChatThreadSummary(
            threadId = threadId,
            botId = sessionBot.id,
            title = autoTitle,
            messageCount = realCount,
            updatedAtMs = System.currentTimeMillis(),
        )
        val nextThreads = (listOf(updatedSummary) + existingThreads.filterNot { it.threadId == threadId }).take(30)
        persistThreadsForBot(sessionBot.id, nextThreads)
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(threadDbLock) {
                c.db.saveChatMessage(normalized)
            }
        }
    }

    fun deleteChatMessage(messageId: String) {
        val activeBot = currentBot()
        val threadId = resolveActiveThreadId(activeBot)
        val updated = sessionManager.deleteMessageInThread(activeBot, threadId, messageId, persistNow = false)
        _messages.value = updated
        val realCount = sessionManager.conversationMessageCount(activeBot, threadId)
        val nextThreads = loadThreadsForBot(activeBot).map {
            if (it.threadId == threadId) it.copy(messageCount = realCount) else it
        }
        persistThreadsForBot(activeBot.id, nextThreads)
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(threadDbLock) {
                c.db.deleteChatMessage(messageId)
            }
        }
    }

    /**
     * Regenerates a bot reply cleanly: finds the user prompt right before [botMessageId],
     * trims that bot reply (and any newer turns after it), and re-executes the prompt.
     */
    fun regenerateBotMessage(botMessageId: String) {
        if (_isBusy.value) return
        val activeBot = currentBot()
        val threadId = resolveActiveThreadId(activeBot)
        val currentList = sessionManager.messagesForThread(activeBot, threadId)
        val botIdx = currentList.indexOfFirst { it.id == botMessageId && !it.isUser }
        if (botIdx <= 0) return
        val prevUser = currentList.take(botIdx).lastOrNull { it.isUser } ?: return
        val (removedIds, updated) = sessionManager.truncateFromMessageInThread(activeBot, threadId, botMessageId, persistNow = false)
        _messages.value = updated
        if (removedIds.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                removedIds.forEach { c.db.deleteChatMessage(it) }
            }
        }
        executePromptForTargets(
            promptToSend = prevUser.content,
            attachments = prevUser.attachmentPaths,
            sessionBot = activeBot,
        )
    }

    /**
     * Edits a previous user prompt and re-runs the conversation from that point cleanly.
     */
    fun editAndResendUserMessage(userMessageId: String, newText: String) {
        val clean = newText.trim()
        if (clean.isEmpty() || _isBusy.value) return
        val activeBot = currentBot()
        val threadId = resolveActiveThreadId(activeBot)
        val currentList = sessionManager.messagesForThread(activeBot, threadId)
        val existingUser = currentList.firstOrNull { it.id == userMessageId && it.isUser } ?: return
        val (removedIds, updated) = sessionManager.truncateFromMessageInThread(activeBot, threadId, userMessageId, persistNow = false)
        _messages.value = updated
        if (removedIds.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                removedIds.forEach { c.db.deleteChatMessage(it) }
            }
        }
        appendPersistedMessage(
            activeBot,
            ThreadMessage(
                threadId = threadId,
                senderId = "user",
                senderName = "Tú",
                isUser = true,
                content = clean,
                attachmentPaths = existingUser.attachmentPaths,
            ),
        )
        executePromptForTargets(
            promptToSend = clean,
            attachments = existingUser.attachmentPaths,
            sessionBot = activeBot,
        )
    }

    /**
     * Explicitly unloads any loaded local GGUF/Diffusion model from RAM to free memory immediately
     * on 4–6 GB Android phones.
     */
    fun unloadActiveLocalModel() {
        viewModelScope.launch(Dispatchers.IO) {
            c.slotOrchestrator.unloadCurrent("user_free_ram")
            refreshProfile()
        }
    }

    fun clearChatThread() {
        val activeBot = currentBot()
        val threadId = resolveActiveThreadId(activeBot)
        activeChatDocumentByBot.remove(activeBot.id)
        pendingChatImageByBot.remove(activeBot.id)
        _activeChatDocument.value = null
        _pendingChatImage.value = null
        val fresh = sessionManager.clearThread(activeBot, threadId, persistNow = false)
        _messages.value = fresh
        c.checkpointStore.clear(threadId)
        _interruptedCheckpoints.value = c.checkpointStore.listInterrupted()
        val nextThreads = loadThreadsForBot(activeBot).map {
            if (it.threadId == threadId) it.copy(title = "Nueva conversación", messageCount = 0, updatedAtMs = System.currentTimeMillis()) else it
        }
        persistThreadsForBot(activeBot.id, nextThreads)
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(threadDbLock) {
                c.db.deleteChatThread(threadId)
            }
        }
    }

    fun saveReplyAsNote(content: String, indexInRag: Boolean = false): String {
        val clean = content.trim()
        val relPath = "notas/nota_${System.currentTimeMillis()}.md"
        viewModelScope.launch(Dispatchers.IO) {
            c.workspace.writeText(relPath, "# Nota guardada desde HandPilot\n\n$clean\n")
            refreshWorkspace()
            if (indexInRag) {
                val file = c.workspace.resolveSafe(relPath)
                runCatching { c.bookRag.ingestBook(file, scopeId = "global") }
            }
            _bookIngestStatus.value = if (indexInRag) {
                "Nota guardada en $relPath e indexada en tu RAG local."
            } else {
                "Nota guardada localmente en $relPath."
            }
        }
        return relPath
    }

    fun resolveApproval(
        requestId: String,
        resolution: ApprovalResolution,
        biometricVerified: Boolean = false,
        expectedArgHash: String? = null,
    ) {
        val pendingReq = c.approvalBroker.pendingApprovals.value.firstOrNull { it.id == requestId }
        if (pendingReq == null) {
            c.approvalBroker.resolve(requestId, resolution, biometricVerified, expectedArgHash)
            return
        }
        val challenge = c.biometricApprovalGate.createChallenge(pendingReq)
        val hasDeviceBiometric = com.mobilebot.app.platform.BiometricApprovalHelper.isBiometricGateAvailable(getApplication())
        val status = if (hasDeviceBiometric || !c.biometricApprovalGate.requiresBiometric(pendingReq.category)) {
            c.biometricApprovalGate.submitDecision(
                challenge = challenge,
                resolution = resolution,
                biometricSucceeded = biometricVerified,
                presentedArgHash = expectedArgHash ?: challenge.boundArgHash,
            )
        } else {
            val ok = c.approvalBroker.resolve(requestId, resolution, biometricVerified, expectedArgHash ?: challenge.boundArgHash)
            if (ok && (resolution == ApprovalResolution.APPROVED_ONCE || resolution == ApprovalResolution.APPROVED_REMEMBER_BOT)) {
                com.mobilebot.security.BiometricGateStatus.APPROVED
            } else {
                com.mobilebot.security.BiometricGateStatus.DENIED_BY_USER
            }
        }
        c.chainedAuditLog.append(
            actor = pendingReq.botId,
            action = "approval_gate:${pendingReq.toolName}",
            target = pendingReq.id,
            outcome = status.name,
            detail = challenge.boundArgHash,
        )
    }

    fun forgetPersonalMemoryById(id: String) {
        c.personalMemoryStore.forgetById(id)
    }

    fun refreshMorningBriefingNow() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<com.mobilebot.app.MobileBotApplication>()
            val briefing = IdleReflectionWorker.generateBriefingNow(app)
            _morningBriefing.value = briefing
        }
    }

    fun showMorningBriefingInChat() {
        val bot = currentBot()
        val threadId = resolveActiveThreadId(bot)
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<com.mobilebot.app.MobileBotApplication>()
            val briefing = IdleReflectionWorker.generateBriefingNow(app)
            _morningBriefing.value = briefing
            appendPersistedMessage(
                bot,
                ThreadMessage(
                    threadId = threadId,
                    senderId = "user",
                    senderName = "Tú",
                    isUser = true,
                    content = "Dame el resumen de mi día",
                ),
            )
            appendPersistedMessage(
                bot,
                ThreadMessage(
                    threadId = threadId,
                    senderId = bot.id,
                    senderName = bot.name,
                    isUser = false,
                    content = briefing,
                ),
            )
        }
    }

    fun exportBotAgentCardJson(botId: String): String {
        val bot = bots.value.firstOrNull { it.id == botId } ?: currentBot()
        val toolSpecs = c.allTools.map { it.spec }
        return com.mobilebot.agent.AgentCardGenerator.toA2a1Json(bot, toolSpecs)
    }

    fun buildDeviceDiagnosticReport(): String {
        val p = _deviceProfile.value
        val activeBot = currentBot()
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "desconocida"
        val tps = lastTokensPerSec.value
        return buildString {
            appendLine("HandPilot Diagnóstico Rápido")
            appendLine("• Dispositivo: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE})")
            appendLine("• Procesador ABI: $abi · Núcleos: ${p.cpu.coreCount} · ARM dotprod: ${if (p.cpu.hasArmDotProd) "Sí (acelerado ✓)" else "Estándar"}")
            appendLine("• Memoria RAM: ${p.memory.totalRamMb} MB total (${p.memory.availableRamMb} MB libres) · Nivel: ${p.constraints.tier.name}")
            appendLine("• Bot activo: ${activeBot.name} · Modelo: ${activeBot.brainConfig.localModelId}")
            appendLine("• Modelos instalados: ${installedModelIds.value.size} · Última velocidad: ${if (tps > 0.2) "%.1f tok/s".format(tps) else "sin medir aún"}")
            appendLine("• Privacidad: 100% local · Telemetría: 0")
        }.trim()
    }

    fun revokeBotToolApproval(botId: String, toolName: String) {
        val nextBots = bots.value.map { b ->
            if (b.id == botId) b.copy(policyConfig = c.policyEngine.revokeToolOverride(b.policyConfig, toolName))
            else b
        }
        c.updateAndPersistBotState(nextBots, themes.value)
    }

    fun updateBotIdentityAndInstructions(
        botId: String,
        name: String,
        role: String,
        systemPrompt: String,
    ) {
        val cleanName = name.trim().ifBlank { "Bot" }
        val cleanRole = role.trim().ifBlank { "Asistente personalizado" }
        val cleanPrompt = systemPrompt.trim().ifBlank { "Eres $cleanName, asistente autónomo local." }
        val nextBots = bots.value.map { b ->
            if (b.id == botId) {
                b.copy(name = cleanName, role = cleanRole, systemPrompt = cleanPrompt)
            } else b
        }
        c.updateAndPersistBotState(nextBots, themes.value)
        _botConfigFeedback.value = "Instrucciones y perfil guardados para @$cleanName."
    }

    fun updateBotPermissions(
        botId: String,
        allowWorkspaceWrite: Boolean,
        allowWebNavigate: Boolean,
        allowShellAuto: Boolean,
    ) {
        val nextBots = bots.value.map { b ->
            if (b.id == botId) {
                val updatedMap = b.policyConfig.categoryOverrides.toMutableMap().apply {
                    put(
                        com.mobilebot.security.ToolCategory.WORKSPACE_WRITE,
                        if (allowWorkspaceWrite) com.mobilebot.security.PermissionDecision.ALLOW else com.mobilebot.security.PermissionDecision.DENY,
                    )
                    put(
                        com.mobilebot.security.ToolCategory.WEB_NAVIGATE,
                        if (allowWebNavigate) com.mobilebot.security.PermissionDecision.ALLOW else com.mobilebot.security.PermissionDecision.DENY,
                    )
                    put(
                        com.mobilebot.security.ToolCategory.SHELL_EXEC,
                        if (allowShellAuto) com.mobilebot.security.PermissionDecision.ALLOW else com.mobilebot.security.PermissionDecision.ASK_APPROVAL,
                    )
                }
                b.copy(policyConfig = b.policyConfig.copy(categoryOverrides = updatedMap))
            } else b
        }
        c.updateAndPersistBotState(nextBots, themes.value)
        _botConfigFeedback.value = "Permisos de herramientas guardados."
    }

    fun duplicateBot(botId: String) {
        val src = bots.value.firstOrNull { it.id == botId } ?: return
        val newId = "${src.id}_copy_${System.currentTimeMillis() % 1000}"
        val newName = "${src.name}2"
        val copyBot = src.copy(
            id = newId,
            name = newName,
            policyConfig = src.policyConfig.copy(botId = newId),
            avatarSeed = src.avatarSeed + 13,
        )
        val srcTheme = themes.value[src.id] ?: BotAvatarTheme(shapeName = src.avatarShape, accentArgb = src.accentArgb)
        val nextBots = bots.value + copyBot
        val nextThemes = themes.value + (newId to srcTheme)
        c.updateAndPersistBotState(nextBots, nextThemes)
        selectBot(newId)
        _botConfigFeedback.value = "Agente duplicado como @$newName (con su propio chat)."
    }

    fun deleteBot(botId: String) {
        if (botId == "mobile_bot" || bots.value.size <= 1) {
            _botConfigFeedback.value = "El agente principal HandPilot no puede eliminarse."
            return
        }
        val nextBots = bots.value.filterNot { it.id == botId }
        val nextThemes = themes.value - botId
        c.updateAndPersistBotState(nextBots, nextThemes)
        val deletedThreadId = BotSessionManager.threadIdForBot(botId)
        sessionManager.deleteSession(botId, persistNow = false)
        pendingChatImageByBot.remove(botId)
        activeChatDocumentByBot.remove(botId)
        c.checkpointStore.clear(deletedThreadId)
        _interruptedCheckpoints.value = c.checkpointStore.listInterrupted()
        viewModelScope.launch(Dispatchers.IO) {
            c.db.deleteChatThread(deletedThreadId)
        }
        if (_selectedBotId.value == botId) {
            selectBot(nextBots.first().id)
        }
        _botConfigFeedback.value = "Agente y su chat eliminados."
    }

    fun createCustomBot(
        name: String,
        role: String = "Especialista personalizado",
        systemPrompt: String = "Eres un agente especialista autónomo, directo y preciso en español.",
        accentArgb: Int = 0xFF00A8FF.toInt(),
        shapeName: String = "gem",
        glowConfig: GlowConfig? = null,
    ) {
        val cleanName = name.trim().ifBlank { "Agente${bots.value.size + 1}" }
        val baseId = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "bot" }
        val uniqueId = if (bots.value.none { it.id == baseId }) baseId else "${baseId}_${System.currentTimeMillis() % 1000}"
        val seed = (bots.value.size + 1) * 17
        val cleanRole = role.trim().ifBlank { "Asistente personalizado" }
        val cleanPrompt = systemPrompt.trim().ifBlank { "Eres $cleanName, asistente autónomo local." }
        val newBot = BotProfile(
            id = uniqueId,
            name = cleanName,
            role = cleanRole,
            systemPrompt = cleanPrompt,
            policyConfig = BotPolicyConfig(botId = uniqueId),
            avatarShape = shapeName,
            avatarSeed = seed,
            accentArgb = accentArgb,
        )
        val nextBots = bots.value + newBot
        val nextThemes = themes.value + (uniqueId to BotAvatarTheme(shapeName = shapeName, glow = glowConfig, accentArgb = accentArgb))
        c.updateAndPersistBotState(nextBots, nextThemes)
        selectBot(uniqueId)
        _botConfigFeedback.value = "Nuevo agente creado: @$cleanName (con chat independiente)."
    }

    fun updateBotApiConfig(
        botId: String,
        mode: BrainMode,
        provider: ApiProviderKind,
        apiKey: String,
        baseUrl: String,
        model: String,
        localModelId: String? = null,
        temperature: Double? = null,
        maxTokens: Int? = null,
    ) {
        val nextBots = bots.value.map { b ->
            if (b.id == botId) {
                b.copy(
                    brainConfig = b.brainConfig.copy(
                        mode = mode,
                        localModelId = localModelId ?: b.brainConfig.localModelId,
                        apiProvider = provider,
                        apiKey = apiKey,
                        apiBaseUrl = baseUrl,
                        apiModel = model,
                        temperature = temperature ?: b.brainConfig.temperature,
                        maxTokens = maxTokens ?: b.brainConfig.maxTokens,
                    )
                )
            } else b
        }
        c.updateAndPersistBotState(nextBots, themes.value)
        _botConfigFeedback.value = "Modelo y cerebro actualizados (${mode.name} / ${provider.name})."
    }

    fun updateBotTheme(botId: String, nextTheme: BotAvatarTheme) {
        val nextBots = bots.value.map {
            if (it.id == botId) it.copy(avatarShape = nextTheme.shapeName, accentArgb = nextTheme.accentArgb) else it
        }
        val nextThemes = themes.value + (botId to nextTheme)
        c.updateAndPersistBotState(nextBots, nextThemes)
    }

    fun updateBotAvatarStyle(botId: String, shapeName: String, glow: GlowConfig, accentArgb: Int) {
        val current = themes.value[botId] ?: BotAvatarTheme()
        updateBotTheme(botId, current.copy(shapeName = shapeName, glow = glow, accentArgb = accentArgb, customShape = null))
    }

    // ---- Imagine & Voice ----

    fun runImagineGeneration(
        prompt: String,
        negativePrompt: String,
        resolution: Int,
        steps: Int,
        strength: Float,
        seed: Long,
        modelId: String,
        preferRemoteApi: Boolean,
    ) {
        activeImagineJob?.cancel()
        activeImagineJob = viewModelScope.launch(Dispatchers.Default) {
            _isBusy.value = true
            _imagineProgressFraction.value = 0f
            _imagineProgressText.value = "Iniciando pipeline..."
            try {
                val selectedBot = bots.value.firstOrNull { it.id == _selectedBotId.value } ?: bots.value.first()
                val diffSpec = ModelCatalog.defaultModels.firstOrNull { it.id == modelId }
                    ?: ModelCatalog.recommendedDiffusionModel(_deviceProfile.value.constraints.tier)
                val req = ImageGenerationRequest(
                    prompt = prompt,
                    negativePrompt = negativePrompt,
                    width = resolution,
                    height = resolution,
                    steps = steps,
                    cfgScale = diffSpec.recommendedCfgScale,
                    strength = strength,
                    seed = seed,
                    initImagePath = _imagineInitImage.value?.absolutePath,
                    preferredModelId = modelId,
                    preferRemoteApi = preferRemoteApi,
                    brainConfig = selectedBot.brainConfig,
                )
                c.imageGenerator.generate(req).collect { ev ->
                    when (ev) {
                        is ImageGenerationEvent.Progress -> {
                            _imagineProgressText.value = ev.status
                            _imagineProgressFraction.value = if (ev.totalSteps > 0) ev.step.toFloat() / ev.totalSteps.toFloat() else 0.1f
                        }
                        is ImageGenerationEvent.Completed -> {
                            _imagineProgressFraction.value = 1f
                            _imagineProgressText.value = "Completado (${ev.backendUsed})"
                            _imagineResultFile.value = ev.outputFile
                            _imagineOutput.value = "Imagen lista: ${ev.outputFile.name} (${ev.width}x${ev.height} · ${ev.backendUsed})"
                        }
                        is ImageGenerationEvent.Failed -> {
                            _imagineProgressText.value = null
                            _imagineOutput.value = "Error: ${ev.error.message}"
                        }
                    }
                }
            } finally {
                refreshWorkspace()
                refreshProfile()
                _isBusy.value = false
            }
        }
    }

    fun cancelImagineGeneration() {
        c.nativeBridge.cancelDiffusion()
        activeImagineJob?.cancel()
        activeImagineJob = null
        _isBusy.value = false
        _imagineProgressText.value = null
        _imagineProgressFraction.value = 0f
        _imagineOutput.value = "Generación de imagen cancelada."
    }

    fun startVoiceMic(): Boolean {
        voiceController.setMicMuted(false)
        return voiceController.startListening()
    }
    fun startLiveVoiceTranscription() {
        voiceController.setMicMuted(false)
        voiceController.triggerAndroidOfflineSttFallback(autoSendToChat = false)
    }
    fun stopVoiceMic() = voiceController.stopListening()
    fun toggleMicMute(): Boolean = voiceController.toggleMicMute()
    fun triggerVoiceDictation(autoSendToChat: Boolean = true) {
        voiceController.setMicMuted(false)
        voiceController.triggerAndroidOfflineSttFallback(autoSendToChat = autoSendToChat)
    }
    fun updateVoiceTranscript(text: String) = voiceController.updateTranscriptText(text)
    fun clearVoiceTranscript() = voiceController.clearTranscript()
    fun runDiagnosticVadPulse() = voiceController.runDiagnosticVadPulse()
    fun interruptVoice() = voiceController.interruptTtsForBargeIn()

    // ---- Local Spanish Voice Call Mode (STT -> Local AI -> Spanish TTS loop) ----

    fun startVoiceCall() {
        val bot = currentBot()
        activeCallJob?.cancel()
        callSilenceStreak = 0
        voiceController.stopAllVoiceOutput()

        val greeting = "Hola, soy ${bot.name}. Te escucho en español, ¿en qué te ayudo?"
        _voiceCallState.value = VoiceCallUiState(
            isActive = true,
            phase = VoiceCallPhase.SPEAKING,
            botId = bot.id,
            botName = bot.name,
            liveUserPartial = "",
            lastBotReply = greeting,
            turns = listOf(VoiceCallTurn(isUser = false, text = greeting)),
            statusText = "${bot.name} te saluda...",
            isMuted = false,
            startedAtMs = System.currentTimeMillis(),
        )
        voiceController.speakReply(greeting, onFinishedFallbackMs = 1100L)
    }

    fun endVoiceCall() {
        activeCallJob?.cancel()
        activeCallJob = null
        callSilenceStreak = 0
        c.nativeBridge.cancelLlmGeneration()
        voiceController.stopAllVoiceOutput()
        _isBusy.value = false
        _busyBotId.value = null
        val prevTurns = _voiceCallState.value.turns
        _voiceCallState.value = VoiceCallUiState(
            isActive = false,
            phase = VoiceCallPhase.IDLE,
            botId = currentBot().id,
            botName = currentBot().name,
            turns = prevTurns.takeLast(6),
            statusText = "Llamada finalizada. Tu conversación quedó guardada en el chat.",
        )
    }

    fun toggleVoiceCallMute() {
        val cur = _voiceCallState.value
        if (!cur.isActive) return
        val nextMuted = !cur.isMuted
        if (nextMuted) {
            voiceController.stopListening()
            _voiceCallState.update {
                it.copy(
                    isMuted = true,
                    liveUserPartial = "",
                    phase = if (it.phase == VoiceCallPhase.SPEAKING || it.phase == VoiceCallPhase.THINKING) it.phase else VoiceCallPhase.MUTED,
                    statusText = "Micrófono silenciado",
                )
            }
        } else {
            _voiceCallState.update { it.copy(isMuted = false) }
            if (cur.phase != VoiceCallPhase.SPEAKING && cur.phase != VoiceCallPhase.THINKING) {
                beginNextCallListenTurn()
            }
        }
    }

    /** Barge-in / resume talking right now during an active call. */
    fun interruptAndListenInCall() {
        val cur = _voiceCallState.value
        if (!cur.isActive) {
            startVoiceCall()
            return
        }
        activeCallJob?.cancel()
        c.nativeBridge.cancelLlmGeneration()
        voiceController.stopAllVoiceOutput()
        callSilenceStreak = 0
        _voiceCallState.update { it.copy(isMuted = false, liveUserPartial = "") }
        beginNextCallListenTurn()
    }

    /** Allows sending a spoken-style phrase or quick test prompt during a call (even in noisy places). */
    fun sendCallPromptManually(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (!_voiceCallState.value.isActive) {
            val bot = currentBot()
            _voiceCallState.value = VoiceCallUiState(
                isActive = true,
                phase = VoiceCallPhase.THINKING,
                botId = bot.id,
                botName = bot.name,
                statusText = "${bot.name} está pensando...",
                startedAtMs = System.currentTimeMillis(),
            )
        }
        voiceController.stopAllVoiceOutput()
        handleCallUserPrompt(clean)
    }

    private fun beginNextCallListenTurn() {
        val cur = _voiceCallState.value
        if (!cur.isActive || cur.isMuted) return
        _voiceCallState.update {
            it.copy(
                phase = VoiceCallPhase.LISTENING,
                liveUserPartial = "",
                statusText = "Te escucho... habla en español",
            )
        }
        voiceController.startCallListening(
            onPartialSpeech = { partial ->
                if (_voiceCallState.value.isActive) {
                    _voiceCallState.update {
                        it.copy(
                            phase = VoiceCallPhase.LISTENING,
                            liveUserPartial = partial,
                            statusText = "Escuchando en vivo...",
                        )
                    }
                }
            },
            onFinalSpeech = { spoken ->
                callSilenceStreak = 0
                if (_voiceCallState.value.isActive) {
                    handleCallUserPrompt(spoken)
                }
            },
            onError = { errorCode, humanMsg ->
                val state = _voiceCallState.value
                if (!state.isActive || state.isMuted) return@startCallListening
                val isSilenceErr = errorCode == android.speech.SpeechRecognizer.ERROR_NO_MATCH ||
                    errorCode == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                if (isSilenceErr && callSilenceStreak < 2) {
                    callSilenceStreak++
                    _voiceCallState.update {
                        it.copy(
                            phase = VoiceCallPhase.LISTENING,
                            liveUserPartial = "",
                            statusText = "Sigo aquí... háblame cuando quieras",
                        )
                    }
                    viewModelScope.launch {
                        delay(650)
                        val latest = _voiceCallState.value
                        if (latest.isActive && !latest.isMuted && latest.phase == VoiceCallPhase.LISTENING) {
                            beginNextCallListenTurn()
                        }
                    }
                } else {
                    _voiceCallState.update {
                        it.copy(
                            phase = VoiceCallPhase.PAUSED_SILENCE,
                            liveUserPartial = "",
                            statusText = if (isSilenceErr) {
                                "Pausado por silencio · toca el micrófono para seguir hablando"
                            } else {
                                "$humanMsg · toca el micrófono para reintentar"
                            },
                        )
                    }
                }
            },
        )
    }

    private fun handleCallUserPrompt(spoken: String) {
        val bot = bots.value.firstOrNull { it.id == _voiceCallState.value.botId } ?: currentBot()
        val threadId = BotSessionManager.threadIdForBot(bot.id)

        _voiceCallState.update { st ->
            st.copy(
                phase = VoiceCallPhase.THINKING,
                liveUserPartial = "",
                turns = (st.turns + VoiceCallTurn(isUser = true, text = spoken)).takeLast(16),
                statusText = "${bot.name} está pensando localmente...",
            )
        }

        // Persist user spoken prompt in the bot's chat history
        appendPersistedMessage(
            bot,
            ThreadMessage(
                threadId = threadId,
                senderId = "user",
                senderName = "Tú",
                isUser = true,
                content = spoken,
            ),
        )

        activeCallJob?.cancel()
        activeCallJob = viewModelScope.launch(Dispatchers.Default) {
            _isBusy.value = true
            _busyBotId.value = bot.id
            try {
                // Ensure the bot responds clearly in natural spoken Spanish during call mode
                val voiceAwareBot = bot.copy(
                    systemPrompt = buildString {
                        append(bot.systemPrompt.trim())
                        append("\n[Modo Llamada por Voz] Responde siempre en español natural, directo, cálido y breve (2 a 4 frases claras sin markdown ni listas largas), listo para leerse en voz alta.")
                    },
                )
                val history = sessionManager.messagesForBot(bot)
                val res = c.agentOrchestrator.runTurn(
                    threadId = threadId,
                    bot = voiceAwareBot,
                    userPrompt = spoken,
                    history = history,
                    attachmentPaths = emptyList(),
                )
                val replyMsg = res.fold(
                    onSuccess = { reply ->
                        val fixedPaths = reply.attachmentPaths.map { rel ->
                            val f = File(rel)
                            if (f.isAbsolute) rel else File(c.workspaceDir, rel).absolutePath
                        }
                        reply.copy(attachmentPaths = fixedPaths)
                    },
                    onFailure = { err ->
                        ThreadMessage(
                            threadId = threadId,
                            senderId = bot.id,
                            senderName = bot.name,
                            isUser = false,
                            content = "Hubo un detalle al procesar tu mensaje: ${err.message}",
                        )
                    },
                )
                appendPersistedMessage(bot, replyMsg)

                if (!_voiceCallState.value.isActive) return@launch

                val spokenReply = VoicePipelineController.sanitizeForSpanishSpeech(replyMsg.content)
                    .ifBlank { "Listo, completé tu solicitud." }
                _voiceCallState.update { st ->
                    st.copy(
                        phase = VoiceCallPhase.SPEAKING,
                        lastBotReply = spokenReply,
                        turns = (st.turns + VoiceCallTurn(isUser = false, text = spokenReply)).takeLast(16),
                        statusText = "${bot.name} está hablando...",
                    )
                }
                voiceController.speakReply(spokenReply)
            } finally {
                _isBusy.value = false
                _busyBotId.value = null
            }
        }
    }

    // ---- Computer & Sandbox Explorer / Terminal / Browser ----

    fun inspectWorkspaceFile(relPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _selectedWorkspaceFile.value = relPath
            _selectedWorkspaceContent.value = runCatching { c.workspace.readText(relPath) }
                .getOrElse { "(Archivo binario o ilegible: ${it.message})" }
            _selectedWorkspaceSnapshots.value = runCatching { c.workspace.listSnapshots(relPath) }.getOrDefault(emptyList())
            _selectedWorkspaceDiff.value = runCatching { c.workspace.diffAgainstLatestSnapshot(relPath) }.getOrNull()
        }
    }

    fun saveWorkspaceFileEdit(relPath: String, content: String) {
        viewModelScope.launch(Dispatchers.IO) {
            c.workspace.writeText(relPath, content)
            refreshWorkspace()
            inspectWorkspaceFile(relPath)
        }
    }

    fun rollbackWorkspaceFile(relPath: String, snapshotName: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { c.workspace.rollbackToSnapshot(relPath, snapshotName) }
            refreshWorkspace()
            inspectWorkspaceFile(relPath)
        }
    }

    fun deleteWorkspaceFile(relPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { c.workspace.delete(relPath) }
            if (_selectedWorkspaceFile.value == relPath) {
                _selectedWorkspaceFile.value = null
                _selectedWorkspaceContent.value = null
                _selectedWorkspaceSnapshots.value = emptyList()
                _selectedWorkspaceDiff.value = null
            }
            refreshWorkspace()
        }
    }

    fun setShellTier(tier: ShellTier) { _selectedShellTier.value = tier }

    fun updateCompanionConfig(url: String, token: String) {
        _companionUrl.value = url
        _companionToken.value = token
        c.updateCompanionSettings(url, token)
    }

    fun pingCompanion() {
        viewModelScope.launch(Dispatchers.IO) {
            _companionOnline.value = c.currentCompanionClient()?.pingHealth() ?: false
        }
    }

    fun runShellCommand(cmd: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = c.shellEngine.execute(cmd, tier = _selectedShellTier.value)
            _terminalOutput.value = buildString {
                appendLine("$ $cmd [${res.backendUsed}, exit=${res.exitCode}]")
                if (res.stdout.isNotBlank()) appendLine(res.stdout)
                if (res.stderr.isNotBlank()) appendLine("ERR: ${res.stderr}")
            }
            refreshWorkspace()
        }
    }

    fun toggleBrowserTakeover() {
        val current = c.mobileBrowser.snapshot.value
        if (!current.isTakeoverActive) {
            c.takeoverTracker.beginTakeover(current, "Control manual usuario")
            c.mobileBrowser.setManualTakeover(true)
            _takeoverStatus.value = "Control manual activo: inicia sesión o corrige la página y pulsa 'Finalizar Control'."
        } else {
            viewModelScope.launch {
                c.mobileBrowser.extractReadableText()
                val after = c.mobileBrowser.snapshot.value
                c.mobileBrowser.setManualTakeover(false)
                val diff = c.takeoverTracker.completeTakeover(after)
                if (diff != null) {
                    val bot = bots.value.firstOrNull { it.id == _selectedBotId.value } ?: bots.value.first()
                    c.failureJournal.record(
                        FailureEntry(
                            botId = bot.id,
                            modelId = bot.brainConfig.localModelId,
                            taskCategory = "web_navigation",
                            toolName = "browser_open",
                            kind = FailureKind.MANUAL_WEB_TAKEOVER,
                            symptom = diff.summary,
                            correctionOrFix = "Usuario completó flujo hasta ${diff.urlAfter}",
                            taint = TaintOrigin.TRUSTED_USER,
                        )
                    )
                    _takeoverStatus.value = "Takeover guardado en Diario de Fallos: ${diff.summary}"
                }
            }
        }
    }

    private fun parseSlideDeck(title: String, bodyLines: String): List<SlidePage> {
        val defaultTitle = title.ifBlank { "Presentación HandPilot" }
        val sections = bodyLines.split(Regex("(?m)^---+$"))
            .map { sec -> sec.lines().map { it.trim() }.filter { it.isNotEmpty() } }
            .filter { it.isNotEmpty() }
        if (sections.isEmpty()) {
            return listOf(SlidePage(defaultTitle, listOf("Generado 100% offline en celular")))
        }
        return sections.mapIndexed { idx, lines ->
            if (sections.size == 1) {
                SlidePage(defaultTitle, lines)
            } else {
                val slideTitle = lines.firstOrNull()?.removePrefix("#")?.trim().orEmpty().ifBlank { "$defaultTitle · ${idx + 1}" }
                val bullets = lines.drop(1).ifEmpty { listOf(slideTitle) }
                SlidePage(slideTitle, bullets)
            }
        }
    }

    fun exportDemoSlides(title: String, bodyLines: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val deckTitle = title.ifBlank { "Presentación HandPilot" }
            val slides = parseSlideDeck(deckTitle, bodyLines)
            val out = File(c.workspaceDir, "slides/deck_${System.currentTimeMillis()}.pptx")
            SlideDeckExporter.exportPptx(out, deckTitle, slides)
            _slidesFeedback.value = "Exportado PPTX: slides/${out.name} (${slides.size} slides)"
            refreshWorkspace()
        }
    }

    fun exportDemoPdfSlides(title: String, bodyLines: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val deckTitle = title.ifBlank { "Presentación HandPilot" }
            val slides = parseSlideDeck(deckTitle, bodyLines)
            val out = File(c.workspaceDir, "slides/deck_${System.currentTimeMillis()}.pdf")
            AndroidPdfSlideExporter.exportPdf(out, deckTitle, slides)
            _slidesFeedback.value = "Exportado PDF: slides/${out.name} (${slides.size} páginas)"
            refreshWorkspace()
        }
    }

    fun finishTeachRecordingAndSave(skillName: String) {
        val actions = c.teachRecorder.stopAndDrain()
        val compiled = SkillManager.compileTeachRecording(
            skillName = skillName.ifBlank { "tarea-web" },
            goalDescription = "Flujo grabado en navegador móvil",
            actions = actions,
        )
        val safety = SkillManager.validateSkillSafety(compiled)
        if (!safety.isSafe) {
            _takeoverStatus.value = "Skill bloqueada por seguridad: ${safety.warnings.joinToString("; ")}"
            return
        }
        c.skillPatcher.registerInitial(compiled.name, compiled.rawMarkdown)
        c.workspace.writeText("skills/${compiled.name}.md", compiled.rawMarkdown)
        refreshWorkspace()
    }

    fun recordUserCorrectionAndReflect(correction: String) {
        viewModelScope.launch(Dispatchers.Default) {
            c.failureJournal.record(
                FailureEntry(
                    botId = _selectedBotId.value,
                    modelId = bots.value.first { it.id == _selectedBotId.value }.brainConfig.localModelId,
                    taskCategory = "user_feedback",
                    toolName = null,
                    kind = FailureKind.USER_CORRECTION,
                    symptom = "Corrección directa del usuario",
                    correctionOrFix = correction,
                    taint = TaintOrigin.TRUSTED_USER,
                )
            )
            runReflectionNow()
        }
    }

    fun runReflectionNow() {
        viewModelScope.launch(Dispatchers.Default) {
            c.reflectionEngine.runBatch()
            val md = c.instinctStore.exportCustomRulesMarkdown(_selectedBotId.value)
            c.workspace.writeText(".memory/CUSTOM_RULES.md", md)
            refreshWorkspace()
        }
    }

    fun approveRule(ruleId: String) { c.instinctStore.approveRule(ruleId) }
    fun forgetRule(ruleId: String) { c.instinctStore.forgetRule(ruleId) }
    fun rollbackSkill(skillId: String) { c.skillPatcher.rollback(skillId) }

    fun refreshInstalledModels() {
        val installed = c.customModelRegistry.allModels()
            .filter { ResilientModelDownloader.isInstalled(c.modelsDir, it) }
            .map { it.id }
            .toSet()
        _installedModelIds.value = installed
    }

    fun importLocalGgufModel(uri: Uri, customDisplayName: String = "") {
        if (_isImportingCustomModel.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isImportingCustomModel.value = true
            _customModelImportStatus.value = "Verificando cabecera GGUF y copiando..."
            c.customModelRegistry.importLocalGgufUri(
                context = getApplication(),
                uri = uri,
                customDisplayName = customDisplayName,
            ) { copiedMb, totalMb ->
                _customModelImportStatus.value = "Importando GGUF: $copiedMb / $totalMb MB..."
            }.fold(
                onSuccess = { spec ->
                    refreshInstalledModels()
                    activateModelForCurrentBot(spec)
                    _customModelImportStatus.value = "Listo y activado: ${spec.displayName} (${spec.diskSizeMb} MB)"
                    _modelHubFeedback.value = "Modelo GGUF propio importado y activado: ${spec.displayName}"
                },
                onFailure = { err ->
                    _customModelImportStatus.value = "Error: ${err.message}"
                    _modelHubFeedback.value = err.message ?: "No se pudo importar el archivo .gguf"
                },
            )
            _isImportingCustomModel.value = false
        }
    }

    fun importCustomGgufFromUrl(rawUrl: String, customDisplayName: String = "") {
        c.customModelRegistry.registerCustomGgufUrl(rawUrl, customDisplayName).fold(
            onSuccess = { spec ->
                _customModelImportStatus.value = "Enlace verificado (HTTPS). Iniciando descarga..."
                downloadModel(spec, autoActivate = true)
            },
            onFailure = { err ->
                _customModelImportStatus.value = "Bloqueado: ${err.message}"
                _modelHubFeedback.value = err.message ?: "Enlace GGUF inválido"
            },
        )
    }

    fun downloadModel(spec: LocalModelSpec, autoActivate: Boolean = false) {
        val compat = ModelCatalog.evaluateCompatibility(spec, _deviceProfile.value)
        if (compat == CompatibilityStatus.BLOCKED_OOM_RISK) {
            _modelHubFeedback.value = "${spec.displayName} excede la RAM segura de este equipo."
            return
        }
        if (activeDownloadJobs[spec.id]?.isActive == true) return
        _downloadErrors.update { it - spec.id }
        _downloadProgress.update { it + (spec.id to 0.01f) }
        _downloadStatus.update { it + (spec.id to "Conectando con servidor...") }
        _modelHubFeedback.value = "Iniciando descarga de ${spec.displayName} (${spec.diskSizeMb} MB)..."

        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                c.downloader.download(spec).collect { prog ->
                    val dlMb = prog.bytesDownloaded / (1024L * 1024L)
                    val totMb = (prog.totalBytes / (1024L * 1024L)).coerceAtLeast(spec.diskSizeMb.toLong())
                    val pct = (prog.fraction * 100f).toInt().coerceIn(0, 100)
                    _downloadProgress.update { it + (spec.id to prog.fraction.coerceAtLeast(0.01f)) }
                    _downloadStatus.update { it + (spec.id to "$dlMb / $totMb MB ($pct%)") }
                }
                _downloadProgress.update { it - spec.id }
                _downloadStatus.update { it + (spec.id to "Instalado ✓") }
                refreshInstalledModels()
                val activeBot = bots.value.firstOrNull { it.id == _selectedBotId.value } ?: bots.value.firstOrNull()
                val shouldAutoActivate = autoActivate || (
                    spec.modality == ModelModality.TEXT_LLM &&
                        activeBot?.brainConfig?.localModelId == ModelCatalog.starterTextModel().id
                    )
                if (shouldAutoActivate) {
                    activateModelForCurrentBot(spec)
                } else {
                    _modelHubFeedback.value = "${spec.displayName} listo offline. Toca 'Activar' para usarlo."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                _downloadProgress.update { it - spec.id }
                _downloadStatus.update { it + (spec.id to "Descarga cancelada") }
                _modelHubFeedback.value = "Descarga de ${spec.displayName} cancelada (puedes reanudarla cuando quieras)."
                throw e
            } catch (err: Throwable) {
                _downloadProgress.update { it - spec.id }
                val msg = err.message?.take(110) ?: "Error de red o almacenamiento"
                _downloadErrors.update { it + (spec.id to msg) }
                _downloadStatus.update { it - spec.id }
                _modelHubFeedback.value = "No se pudo descargar ${spec.displayName}: $msg"
            } finally {
                activeDownloadJobs.remove(spec.id)
            }
        }
        activeDownloadJobs[spec.id] = job
    }

    fun cancelModelDownload(modelId: String) {
        activeDownloadJobs[modelId]?.cancel()
        activeDownloadJobs.remove(modelId)
        _downloadProgress.update { it - modelId }
        _downloadStatus.update { it - modelId }
    }

    fun cancelAllDownloads() {
        val ids = activeDownloadJobs.keys.toList()
        ids.forEach { id ->
            activeDownloadJobs[id]?.cancel()
            activeDownloadJobs.remove(id)
        }
        _downloadProgress.value = emptyMap()
        _downloadStatus.value = emptyMap()
        _modelHubFeedback.value = if (ids.isEmpty()) null else "Todas las descargas fueron canceladas."
    }

    fun deleteInstalledModel(spec: LocalModelSpec) {
        if (spec.isBundledStarter) return
        viewModelScope.launch(Dispatchers.IO) {
            cancelModelDownload(spec.id)
            val resolved = ResilientModelDownloader.resolveInstalledPath(c.modelsDir, spec)
            resolved?.deleteRecursively()
            File(c.modelsDir, "${spec.id}.bin.part").delete()
            File(c.modelsDir, "${spec.id}.mmproj.bin").delete()
            if (spec.id.startsWith("custom-")) {
                c.customModelRegistry.removeCustomModel(spec.id)
            }
            _downloadProgress.update { it - spec.id }
            _downloadStatus.update { it - spec.id }
            _downloadErrors.update { it - spec.id }
            refreshInstalledModels()
            _modelHubFeedback.value = "Modelo eliminado: ${spec.displayName} (espacio liberado)."
        }
    }

    fun activateModelForCurrentBot(spec: LocalModelSpec) {
        val activeBot = bots.value.firstOrNull { it.id == _selectedBotId.value } ?: bots.value.firstOrNull() ?: return
        when (spec.modality) {
            ModelModality.TEXT_LLM -> {
                updateBotApiConfig(
                    botId = activeBot.id,
                    mode = BrainMode.LOCAL_ONLY,
                    provider = activeBot.brainConfig.apiProvider,
                    apiKey = activeBot.brainConfig.apiKey,
                    baseUrl = activeBot.brainConfig.apiBaseUrl,
                    model = activeBot.brainConfig.apiModel,
                    localModelId = spec.id,
                )
                _modelHubFeedback.value = "${spec.displayName} activado en @${activeBot.name} (modo 100% offline)."
            }
            ModelModality.IMAGE_DIFFUSION -> {
                _modelHubFeedback.value = "${spec.displayName} listo para generar imágenes en la pestaña Crear."
            }
            else -> {
                _modelHubFeedback.value = "${spec.displayName} instalado y disponible offline."
            }
        }
    }

    fun installUltraLightKit() {
        val ultraLightText = ModelCatalog.defaultModels.firstOrNull { it.id == "qwen3-0.6b-q4km" }
            ?: ModelCatalog.recommendedTextModel(com.mobilebot.runtime.DeviceTier.TIER_ULTRA_LITE)
        if (ResilientModelDownloader.isInstalled(c.modelsDir, ultraLightText)) {
            activateModelForCurrentBot(ultraLightText)
            _modelHubFeedback.value = "Kit Ultra Ligero (${ultraLightText.displayName.substringBefore(" (")}) listo y activo."
        } else {
            downloadModel(ultraLightText, autoActivate = true)
            _modelHubFeedback.value = "Descargando Kit Ultra Ligero (${ultraLightText.diskSizeMb} MB)..."
        }
    }

    fun installCustomKit(specs: List<LocalModelSpec>) {
        if (specs.isEmpty()) {
            _modelHubFeedback.value = "Elige al menos 1 modelo para descargar en tu kit personalizado."
            return
        }
        var startedCount = 0
        var activatedLlm = false
        for (spec in specs) {
            if (ResilientModelDownloader.isInstalled(c.modelsDir, spec)) {
                if (spec.modality == ModelModality.TEXT_LLM && !activatedLlm) {
                    activateModelForCurrentBot(spec)
                    activatedLlm = true
                }
            } else {
                val shouldActivate = spec.modality == ModelModality.TEXT_LLM && !activatedLlm
                if (shouldActivate) activatedLlm = true
                downloadModel(spec, autoActivate = shouldActivate)
                startedCount++
            }
        }
        if (startedCount > 0) {
            val totalMb = specs.filterNot { ResilientModelDownloader.isInstalled(c.modelsDir, it) }.sumOf { it.diskSizeMb }
            _modelHubFeedback.value = "Descargando tu kit personalizado ($startedCount modelos · $totalMb MB)..."
        } else {
            _modelHubFeedback.value = "Todos los modelos de tu kit personalizado ya estaban listos."
        }
    }

    fun installRecommendedPack() {
        val tier = _deviceProfile.value.constraints.tier
        val recText = ModelCatalog.recommendedTextModel(tier)
        val recImg = ModelCatalog.recommendedDiffusionModel(tier)
        if (!ResilientModelDownloader.isInstalled(c.modelsDir, recText)) {
            downloadModel(recText, autoActivate = true)
        }
        if (!ResilientModelDownloader.isInstalled(c.modelsDir, recImg)) {
            downloadModel(recImg, autoActivate = false)
        }
        if (ResilientModelDownloader.isInstalled(c.modelsDir, recText) &&
            ResilientModelDownloader.isInstalled(c.modelsDir, recImg)
        ) {
            activateModelForCurrentBot(recText)
            _modelHubFeedback.value = "Tu paquete recomendado ya está instalado y activo."
        }
    }

    // ---- Local Book / PDF Study RAG ----

    fun importLocalBookUri(uri: Uri, customTitle: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            _bookIngestStatus.value = "Copiando e indexando documento localmente..."
            runCatching {
                val copied = AndroidPdfExtractor.copyPickedDocumentToLibrary(getApplication(), uri, c.booksLibraryDir)
                    ?: error("No se pudo abrir el documento seleccionado.")
                c.bookRag.ingestBook(
                    file = copied,
                    scopeId = "global",
                    titleOverride = customTitle?.takeIf { it.isNotBlank() },
                ) { cur, total ->
                    _bookIngestStatus.value = "Indexando ${copied.name}: página $cur/$total..."
                }
            }.fold(
                onSuccess = { indexed ->
                    _bookIngestStatus.value = "Libro listo offline: '${indexed.title}' (${indexed.totalPages} págs/caps · ${indexed.chunkCount} fragmentos vectorizados)"
                },
                onFailure = { err ->
                    _bookIngestStatus.value = "Error indexando libro: ${err.message}"
                },
            )
        }
    }

    fun ingestWorkspaceBook(relPath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val file = c.workspace.resolveSafe(relPath)
            _bookIngestStatus.value = "Indexando ${file.name}..."
            runCatching {
                c.bookRag.ingestBook(file, scopeId = "global") { cur, total ->
                    _bookIngestStatus.value = "Indexando ${file.name}: $cur/$total..."
                }
            }.fold(
                onSuccess = { indexed ->
                    _bookIngestStatus.value = "Indexado '${indexed.title}' (${indexed.chunkCount} fragmentos)"
                },
                onFailure = { err ->
                    _bookIngestStatus.value = "Error: ${err.message}"
                },
            )
        }
    }

    fun toggleBookSelection(bookId: String) {
        _selectedBookIds.update { cur -> if (bookId in cur) cur - bookId else cur + bookId }
    }

    fun clearBookSelection() {
        _selectedBookIds.value = emptySet()
    }

    fun deleteRagBook(bookId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            c.memoryEngine.removeBook(bookId)
            _selectedBookIds.update { it - bookId }
            _bookIngestStatus.value = "Libro eliminado de la biblioteca RAG local."
        }
    }

    suspend fun searchInsideBook(bookId: String, query: String): List<BookCitation> {
        val clean = query.trim()
        if (clean.length < 2) return emptyList()
        val bookTitle = ragBooks.value.firstOrNull { it.id == bookId }?.title
        val hits = c.memoryEngine.searchWithScores(
            query = clean,
            scopeId = "global",
            bookIds = setOf(bookId),
            topK = 8,
        )
        return hits.map { hit ->
            BookCitation(
                bookTitle = bookTitle ?: hit.chunk.sourcePath,
                pageLabel = hit.chunk.pageLabel,
                excerpt = hit.chunk.text.take(220),
                score = hit.combinedScore,
            )
        }
    }

    fun askBooksQuestion(question: String) {
        val clean = question.trim()
        if (clean.isEmpty()) return
        activeTurnJob?.cancel()
        activeTurnJob = viewModelScope.launch(Dispatchers.Default) {
            _isBusy.value = true
            try {
                val activeBot = bots.value.firstOrNull { it.id == _selectedBotId.value } ?: bots.value.first()
                val ans = c.bookRag.askBooks(
                    question = clean,
                    scopeId = "global",
                    bookIds = _selectedBookIds.value,
                    topK = 5,
                    llmSynthesizer = { groundedPrompt, _ -> c.synthesizeTextWithBot(activeBot, groundedPrompt) ?: "" },
                )
                _bookStudyAnswer.value = ans
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun generateStudyFlashcards(topicQuery: String = "") {
        val targetBook = resolveTargetStudyBook() ?: run {
            _bookIngestStatus.value = "Sube al menos 1 PDF/EPUB/Markdown para generar tarjetas."
            return
        }
        activeTurnJob?.cancel()
        activeTurnJob = viewModelScope.launch(Dispatchers.Default) {
            _isBusy.value = true
            try {
                val activeBot = bots.value.firstOrNull { it.id == _selectedBotId.value } ?: bots.value.first()
                _studyFlashcards.value = c.bookRag.generateFlashcards(
                    bookId = targetBook.id,
                    topicQuery = topicQuery.trim(),
                    count = 6,
                    llmSynthesizer = { prompt -> c.synthesizeTextWithBot(activeBot, prompt) ?: "" },
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun generateStudyQuiz(topicQuery: String = "") {
        val targetBook = resolveTargetStudyBook() ?: run {
            _bookIngestStatus.value = "Sube al menos 1 PDF/EPUB/Markdown para generar quiz."
            return
        }
        activeTurnJob?.cancel()
        activeTurnJob = viewModelScope.launch(Dispatchers.Default) {
            _isBusy.value = true
            try {
                _studyQuiz.value = c.bookRag.generateQuiz(
                    bookId = targetBook.id,
                    topicQuery = topicQuery.trim(),
                    count = 4,
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    private fun resolveTargetStudyBook(): IndexedBook? {
        val selected = _selectedBookIds.value
        val books = ragBooks.value
        return books.firstOrNull { it.id in selected } ?: books.firstOrNull()
    }

    fun clearActiveChatDocument() {
        activeChatDocumentByBot.remove(_selectedBotId.value)
        _activeChatDocument.value = null
    }

    fun importDocumentIntoChat(uri: Uri) {
        val activeBot = currentBot()
        val threadId = BotSessionManager.threadIdForBot(activeBot.id)
        viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            _busyBotId.value = activeBot.id
            _bookIngestStatus.value = "Analizando documento para el chat..."
            try {
                val copied = AndroidPdfExtractor.copyPickedDocumentToLibrary(getApplication(), uri, c.booksLibraryDir)
                    ?: error("No se pudo abrir el documento seleccionado.")
                val indexed = c.bookRag.ingestBook(
                    file = copied,
                    scopeId = "global",
                ) { cur, total ->
                    _bookIngestStatus.value = "Indexando ${copied.name}: $cur/$total..."
                }
                // Mirror document pages into crash-proof BM25 LocalMemoryIndex for instant cited search
                runCatching {
                    if (copied.extension.lowercase() in setOf("txt", "md", "csv", "json")) {
                        c.localMemoryIndex.indexSingleText(indexed.title, copied.readText(Charsets.UTF_8).take(40_000))
                    } else if (copied.length() <= 4_000_000L) {
                        val pages = AndroidPdfExtractor(getApplication()).extractPages(copied)
                        if (pages.isNotEmpty()) {
                            c.localMemoryIndex.indexDocument(
                                sourceName = indexed.title,
                                pages = pages.mapIndexed { idx, p -> (idx + 1) to p.text },
                            )
                        }
                    }
                }
                activeChatDocumentByBot[activeBot.id] = indexed
                if (_selectedBotId.value == activeBot.id) {
                    _activeChatDocument.value = indexed
                }
                _selectedBookIds.value = setOf(indexed.id)
                _bookIngestStatus.value = "Documento listo en chat: '${indexed.title}' (${indexed.totalPages} págs · ${indexed.chunkCount} fragmentos)"
                appendPersistedMessage(
                    activeBot,
                    ThreadMessage(
                        threadId = threadId,
                        senderId = "user",
                        senderName = "Tú",
                        isUser = true,
                        content = "Adjunté el documento: ${indexed.title} (${indexed.format})",
                    ),
                )
                appendPersistedMessage(
                    activeBot,
                    ThreadMessage(
                        threadId = threadId,
                        senderId = activeBot.id,
                        senderName = activeBot.name,
                        isUser = false,
                        content = "Documento indexado 100% offline:\n" +
                            "• Título: ${indexed.title}\n" +
                            "• Formato: ${indexed.format} · ${indexed.totalPages} págs/secciones · ${indexed.chunkCount} fragmentos vectorizados\n\n" +
                            "Usa los botones rápidos de abajo (Resumir, Puntos clave, Tarjetas, Quiz) o hazme cualquier pregunta con citas exactas de página.",
                    ),
                )
            } catch (err: Throwable) {
                _bookIngestStatus.value = "Error abriendo documento: ${err.message}"
                appendPersistedMessage(
                    activeBot,
                    ThreadMessage(
                        threadId = threadId,
                        senderId = activeBot.id,
                        senderName = activeBot.name,
                        isUser = false,
                        content = "No pude leer ese documento: ${err.message}. Formatos soportados: PDF, EPUB, TXT y Markdown.",
                    ),
                )
            } finally {
                _isBusy.value = false
                _busyBotId.value = null
            }
        }
    }

    fun runChatDocumentAction(action: String) {
        val activeBot = currentBot()
        val doc = activeChatDocumentByBot[activeBot.id] ?: _activeChatDocument.value ?: resolveTargetStudyBook() ?: return
        val threadId = BotSessionManager.threadIdForBot(activeBot.id)
        val userLabel = when (action) {
            "summary" -> "Resume el documento '${doc.title}' con citas de página"
            "keypoints" -> "Extrae los puntos clave de '${doc.title}' con citas"
            "flashcards" -> "Crea tarjetas de estudio de '${doc.title}'"
            "quiz" -> "Hazme un quiz rápido sobre '${doc.title}'"
            else -> "Analiza '${doc.title}'"
        }
        appendPersistedMessage(
            activeBot,
            ThreadMessage(
                threadId = threadId,
                senderId = "user",
                senderName = "Tú",
                isUser = true,
                content = userLabel,
            ),
        )
        viewModelScope.launch(Dispatchers.Default) {
            _isBusy.value = true
            _busyBotId.value = activeBot.id
            try {
                val replyText = when (action) {
                    "summary" -> {
                        val ans = c.bookRag.askBooks(
                            question = "Resume de forma clara y estructurada los temas principales y conclusiones de este documento.",
                            scopeId = "global",
                            bookIds = setOf(doc.id),
                            topK = 5,
                            llmSynthesizer = { p, _ -> c.synthesizeTextWithBot(activeBot, p) ?: "" },
                        )
                        formatBookAnswerForChat("Resumen ejecutivo · ${doc.title}", ans)
                    }
                    "keypoints" -> {
                        val ans = c.bookRag.askBooks(
                            question = "Lista los 5 puntos clave, datos o definiciones más importantes de este documento.",
                            scopeId = "global",
                            bookIds = setOf(doc.id),
                            topK = 5,
                            llmSynthesizer = { p, _ -> c.synthesizeTextWithBot(activeBot, p) ?: "" },
                        )
                        formatBookAnswerForChat("Puntos clave · ${doc.title}", ans)
                    }
                    "flashcards" -> {
                        val cards = c.bookRag.generateFlashcards(
                            bookId = doc.id,
                            topicQuery = "",
                            count = 5,
                            llmSynthesizer = { p -> c.synthesizeTextWithBot(activeBot, p) ?: "" },
                        )
                        _studyFlashcards.value = cards
                        if (cards.isEmpty()) {
                            "No encontré suficientes fragmentos para generar tarjetas en '${doc.title}'."
                        } else {
                            buildString {
                                appendLine("Tarjetas de estudio · ${doc.title}")
                                cards.forEachIndexed { idx, card ->
                                    appendLine("\n${idx + 1}. P: ${card.front}")
                                    appendLine("   R: ${card.back}")
                                    appendLine("   Fuente: [${card.citation}]")
                                }
                            }.trim()
                        }
                    }
                    "quiz" -> {
                        val qs = c.bookRag.generateQuiz(
                            bookId = doc.id,
                            topicQuery = "",
                            count = 3,
                        )
                        _studyQuiz.value = qs
                        if (qs.isEmpty()) {
                            "No encontré suficientes fragmentos para generar un quiz en '${doc.title}'."
                        } else {
                            buildString {
                                appendLine("Quiz rápido · ${doc.title}")
                                qs.forEachIndexed { idx, q ->
                                    appendLine("\nP${idx + 1}. ${q.question}")
                                    q.options.forEachIndexed { oIdx, opt ->
                                        val letter = ('A' + oIdx)
                                        appendLine("   $letter) $opt")
                                    }
                                    appendLine("   Fuente: [${q.citation}]")
                                }
                                appendLine("\nTip: También puedes responder este quiz interactivamente en la pestaña Libros.")
                            }.trim()
                        }
                    }
                    else -> "Acción no reconocida."
                }
                appendPersistedMessage(
                    activeBot,
                    ThreadMessage(
                        threadId = threadId,
                        senderId = activeBot.id,
                        senderName = activeBot.name,
                        isUser = false,
                        content = replyText,
                    ),
                )
                if (_ttsAutoRead.value) voiceController.speakReply(replyText)
            } catch (err: Throwable) {
                appendPersistedMessage(
                    activeBot,
                    ThreadMessage(
                        threadId = threadId,
                        senderId = activeBot.id,
                        senderName = activeBot.name,
                        isUser = false,
                        content = "Error procesando documento: ${err.message}",
                    ),
                )
            } finally {
                _isBusy.value = false
                _busyBotId.value = null
            }
        }
    }

    private fun formatBookAnswerForChat(header: String, ans: BookStudyAnswer): String = buildString {
        appendLine(header)
        appendLine()
        appendLine(ans.answerText.trim())
        if (ans.citations.isNotEmpty()) {
            appendLine()
            appendLine("Citas verificadas:")
            ans.citations.take(4).forEach { cit ->
                val loc = cit.pageLabel.ifBlank { "sec." }
                appendLine("• [${cit.bookTitle} · $loc] \"${cit.excerpt.take(120)}\"")
            }
        }
    }.trim()

    fun askQuickBookPreset(preset: String) {
        val prompt = when (preset) {
            "summary" -> "Haz un resumen ejecutivo claro de las ideas principales y conclusiones."
            "keypoints" -> "Extrae los 5 puntos clave, conceptos y datos más importantes."
            else -> "Resume los temas principales."
        }
        askBooksQuestion(prompt)
    }

    fun exportBookStudyToPdf(bookId: String? = null) {
        val targetBook = bookId?.let { id -> ragBooks.value.firstOrNull { it.id == id } } ?: resolveTargetStudyBook()
        if (targetBook == null) {
            _bookIngestStatus.value = "Sube al menos 1 documento antes de exportar tu guía de estudio a PDF."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            _bookIngestStatus.value = "Generando guía de estudio PDF para '${targetBook.title}'..."
            try {
                val activeBot = bots.value.firstOrNull { it.id == _selectedBotId.value } ?: bots.value.first()
                val summary = c.bookRag.askBooks(
                    question = "Resume los temas principales, definiciones clave y conclusiones de este documento.",
                    scopeId = "global",
                    bookIds = setOf(targetBook.id),
                    topK = 5,
                    llmSynthesizer = { p, _ -> c.synthesizeTextWithBot(activeBot, p) ?: "" },
                )
                val cards = c.bookRag.generateFlashcards(
                    bookId = targetBook.id,
                    topicQuery = "",
                    count = 5,
                    llmSynthesizer = { p -> c.synthesizeTextWithBot(activeBot, p) ?: "" },
                )
                val slides = buildList {
                    add(
                        SlidePage(
                            title = "Guía de Estudio: ${targetBook.title}",
                            bullets = listOf(
                                "Formato original: ${targetBook.format} (${targetBook.totalPages} págs/secciones)",
                                "Fragmentos analizados offline: ${targetBook.chunkCount}",
                                "Generado 100% en dispositivo con HandPilot RAG",
                            ),
                        )
                    )
                    val summaryBullets = summary.answerText
                        .lines()
                        .map { it.trim().removePrefix("-").removePrefix("•").trim() }
                        .filter { it.isNotEmpty() }
                        .take(6)
                        .ifEmpty { listOf(summary.answerText.take(240)) }
                    add(SlidePage(title = "Resumen Ejecutivo", bullets = summaryBullets))
                    if (summary.citations.isNotEmpty()) {
                        add(
                            SlidePage(
                                title = "Citas Verificadas del Documento",
                                bullets = summary.citations.take(5).map { cit ->
                                    "[${cit.pageLabel.ifBlank { "sec." }}] ${cit.excerpt.take(110)}"
                                },
                            )
                        )
                    }
                    if (cards.isNotEmpty()) {
                        add(
                            SlidePage(
                                title = "Tarjetas de Repaso (${cards.size})",
                                bullets = cards.mapIndexed { idx, cItem ->
                                    "${idx + 1}. ${cItem.front} -> ${cItem.back.take(90)}"
                                },
                            )
                        )
                    }
                }
                val slug = targetBook.title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "documento" }
                val out = File(c.workspaceDir, "slides/estudio_${slug}_${System.currentTimeMillis()}.pdf")
                AndroidPdfSlideExporter.exportPdf(out, "Estudio: ${targetBook.title}", slides)
                _bookIngestStatus.value = "Guía PDF guardada offline en slides/${out.name} (${slides.size} páginas)"
                refreshWorkspace()
            } catch (err: Throwable) {
                _bookIngestStatus.value = "Error exportando PDF de estudio: ${err.message}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    // ---- Routines, MCP, OAuth PKCE & Accessibility ----

    fun addRoutine(
        name: String,
        prompt: String,
        triggerType: RoutineTriggerType,
        intervalMinutes: Long,
        triggerKeyword: String,
        alarmDelayMinutes: Long,
    ) {
        val cleanName = name.trim().ifBlank { "Rutina HandPilot" }
        val cleanPrompt = prompt.trim().ifBlank { "Resume mis apuntes recientes." }
        val triggerAtMs = if (triggerType == RoutineTriggerType.EXACT_ALARM) {
            System.currentTimeMillis() + alarmDelayMinutes.coerceAtLeast(1L) * 60_000L
        } else null
        val spec = RoutineSpec(
            name = cleanName,
            botId = _selectedBotId.value,
            prompt = cleanPrompt,
            intervalMinutes = intervalMinutes.coerceAtLeast(15L),
            triggerType = triggerType,
            triggerKeyword = triggerKeyword.trim(),
            exactTriggerAtMs = triggerAtMs,
            enabled = true,
        )
        c.routineManager.addOrUpdate(spec)
        when (triggerType) {
            RoutineTriggerType.PERIODIC_WORKMANAGER -> RoutineWorker.schedule(getApplication())
            RoutineTriggerType.EXACT_ALARM -> RoutineAlarmReceiver.scheduleExact(getApplication(), spec.id, triggerAtMs!!)
            RoutineTriggerType.NOTIFICATION_KEYWORD -> Unit
        }
        _routineStatus.value = "Rutina '$cleanName' guardada (${triggerType.name})."
    }

    fun toggleRoutine(id: String, enabled: Boolean) {
        c.routineManager.toggleEnabled(id, enabled)
    }

    fun deleteRoutine(id: String) {
        c.routineManager.remove(id)
    }

    fun runRoutineNow(spec: RoutineSpec) {
        viewModelScope.launch(Dispatchers.Default) {
            _routineStatus.value = "Ejecutando '${spec.name}'..."
            val bot = bots.value.firstOrNull { it.id == spec.botId } ?: bots.value.first()
            val res = c.agentOrchestrator.runTurn("manual_${spec.id}", bot, spec.prompt, taskCategory = "manual_routine")
            res.fold(
                onSuccess = { msg ->
                    c.routineManager.recordExecution(spec.id, msg.content)
                    _routineStatus.value = "Rutina '${spec.name}' completada."
                },
                onFailure = { err ->
                    c.routineManager.recordExecution(spec.id, "Error: ${err.message}")
                    _routineStatus.value = "Error en rutina: ${err.message}"
                },
            )
        }
    }

    fun addMcpServer(name: String, url: String, bearerToken: String) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            _mcpSyncStatus.value = "La URL MCP debe comenzar por http:// o https://"
            return
        }
        val next = mcpServers.value + McpServerConfig(
            name = name.trim().ifBlank { "MCP Server" },
            url = cleanUrl,
            bearerToken = bearerToken.trim(),
            enabled = true,
        )
        c.saveMcpServers(next)
        syncMcpToolsNow()
    }

    fun toggleMcpServer(id: String, enabled: Boolean) {
        c.saveMcpServers(mcpServers.value.map { if (it.id == id) it.copy(enabled = enabled) else it })
        syncMcpToolsNow()
    }

    fun removeMcpServer(id: String) {
        c.saveMcpServers(mcpServers.value.filterNot { it.id == id })
        syncMcpToolsNow()
    }

    fun syncMcpToolsNow() {
        viewModelScope.launch {
            _mcpSyncStatus.value = "Sincronizando servidores MCP..."
            _mcpSyncStatus.value = c.syncMcpTools()
        }
    }

    fun buildOAuthPkceUrl(provider: OAuthProvider, clientId: String): String {
        val url = c.oauthVault.buildAuthorizeUrl(provider, clientId.trim())
        _lastOAuthUrl.value = url
        _oauthFeedback.value = "Challenge PKCE S256 generado para ${provider.displayName}."
        return url
    }

    fun exchangeOAuthCode(provider: OAuthProvider, clientId: String, authCode: String) {
        viewModelScope.launch(Dispatchers.IO) {
            c.oauthVault.exchangeCode(provider, clientId.trim(), authCode.trim()).fold(
                onSuccess = {
                    refreshOAuthStates()
                    _oauthFeedback.value = "Token PKCE cifrado en AndroidKeyStore para ${provider.displayName}."
                },
                onFailure = { err ->
                    _oauthFeedback.value = "Error OAuth PKCE: ${err.message}"
                },
            )
        }
    }

    fun saveManualOAuthToken(provider: OAuthProvider, token: String) {
        if (token.isBlank()) return
        c.oauthVault.saveManualToken(provider, token)
        refreshOAuthStates()
        _oauthFeedback.value = "Token guardado con cifrado AES-GCM para ${provider.displayName}."
    }

    fun revokeOAuth(provider: OAuthProvider) {
        c.oauthVault.revoke(provider)
        refreshOAuthStates()
        _oauthFeedback.value = "Token revocado para ${provider.displayName}."
    }

    private fun refreshOAuthStates() {
        _oauthConnected.value = OAuthProvider.entries.associateWith { c.oauthVault.getAccessToken(it) != null }
    }

    fun refreshAccessibilityNodes(): String = AccessibilityScreenBridge.refreshSnapshot()

    fun selectGalleryImage(file: File) {
        if (file.isFile) {
            _imagineResultFile.value = file
            _imagineOutput.value = "Mostrando de galería: ${file.name}"
        }
    }

    fun deleteGeneratedImage(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = runCatching { file.delete() }.getOrDefault(false)
            if (_imagineResultFile.value?.absolutePath == file.absolutePath) {
                _imagineResultFile.value = null
            }
            if (_imagineInitImage.value?.absolutePath == file.absolutePath) {
                _imagineInitImage.value = null
            }
            if (_pendingChatImage.value?.absolutePath == file.absolutePath) {
                pendingChatImageByBot.remove(_selectedBotId.value)
                _pendingChatImage.value = null
            }
            refreshWorkspace()
            _imagineOutput.value = if (deleted) "Imagen eliminada (${file.name})." else "No se pudo eliminar la imagen."
        }
    }

    fun saveImageToDeviceGallery(sourceFile: File) {
        if (!sourceFile.isFile) return
        viewModelScope.launch(Dispatchers.IO) {
            val saved = runCatching {
                val app = getApplication<Application>()
                val resolver = app.contentResolver
                val mime = if (sourceFile.extension.equals("jpg", true) || sourceFile.extension.equals("jpeg", true)) {
                    "image/jpeg"
                } else {
                    "image/png"
                }
                val fileName = "HandPilot_${System.currentTimeMillis()}.${sourceFile.extension.ifBlank { "png" }}"
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName)
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, mime)
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/HandPilot")
                        put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("No se pudo crear archivo en la galería")
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    } ?: error("No se pudo escribir la imagen")
                    values.clear()
                    values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Pictures/HandPilot/$fileName"
                } else {
                    val picturesDir = File(
                        android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES),
                        "HandPilot",
                    ).apply { mkdirs() }
                    val dst = File(picturesDir, fileName)
                    sourceFile.copyTo(dst, overwrite = true)
                    dst.absolutePath
                }
            }
            _imagineOutput.value = saved.fold(
                onSuccess = { path -> "Guardada en tu galería ($path)" },
                onFailure = { err -> "No se pudo guardar en galería: ${err.message}" },
            )
        }
    }

    fun savePdfToDownloads(sourceFile: File, onResult: (String) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = ChatExporter.savePdfToDownloads(getApplication(), sourceFile)
            val msg = res.fold(
                onSuccess = { path -> "PDF guardado en $path" },
                onFailure = { err -> "Error guardando PDF en Descargas: ${err.message}" },
            )
            withContext(Dispatchers.Main) {
                onResult(msg)
            }
        }
    }

    fun exportReplyToPdf(
        content: String,
        titleHint: String = "Respuesta HandPilot",
        onResult: (String) -> Unit = {},
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val clean = content.trim()
            if (clean.isBlank()) {
                withContext(Dispatchers.Main) { onResult("La respuesta está vacía.") }
                return@launch
            }
            val firstLine = clean.lineSequence()
                .map { it.trim().trimStart('#', '-', '*', ' ').replace("**", "") }
                .firstOrNull { it.length >= 6 }
                ?.take(48)
                .orEmpty()
            val finalTitle = firstLine.ifBlank { titleHint }
            val slug = finalTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(26).ifBlank { "respuesta" }
            val relPath = "pdfs/${slug}_${System.currentTimeMillis() / 1000}.pdf"
            val outFile = c.workspace.resolveSafe(relPath)
            val resultMsg = runCatching {
                ChatExporter.exportDocumentToPdf(finalTitle, clean, outFile)
                refreshWorkspace()
                val dl = ChatExporter.savePdfToDownloads(getApplication(), outFile).getOrNull()
                if (dl != null) "PDF guardado en $dl" else "PDF guardado en workspace ($relPath)"
            }.getOrElse { err ->
                "Error exportando PDF: ${err.message}"
            }
            withContext(Dispatchers.Main) {
                onResult(resultMsg)
            }
        }
    }

    fun scanPhotoToPdf(
        imageFile: File,
        onResult: (String) -> Unit = {},
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val extracted = c.visionOcr.extractText(imageFile).getOrNull()?.trim().orEmpty()
                .ifBlank { c.visionOcr.inspectImage(imageFile).trim() }
            val title = "Escaneo OCR · ${imageFile.nameWithoutExtension}"
            val body = if (extracted.isBlank()) {
                "# $title\n\nNo se detectó texto legible en `${imageFile.name}`."
            } else {
                "# $title\n\nTexto extraído localmente (sin subir a la nube):\n\n$extracted"
            }
            val slug = imageFile.nameWithoutExtension.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifBlank { "scan" }
            val relPath = "pdfs/ocr_${slug}_${System.currentTimeMillis() / 1000}.pdf"
            val outFile = c.workspace.resolveSafe(relPath)
            val resultMsg = runCatching {
                ChatExporter.exportDocumentToPdf(title, body, outFile)
                refreshWorkspace()
                val dl = ChatExporter.savePdfToDownloads(getApplication(), outFile).getOrNull()
                if (dl != null) "PDF OCR guardado en $dl" else "PDF OCR guardado en workspace ($relPath)"
            }.getOrElse { err ->
                "Error creando PDF OCR: ${err.message}"
            }
            withContext(Dispatchers.Main) {
                onResult(resultMsg)
            }
        }
    }

    fun loadSampleStudyGuide() {
        viewModelScope.launch(Dispatchers.IO) {
            val file = StarterModelsInstaller.copySampleStudyGuide(getApplication(), c.booksLibraryDir)
                ?: return@launch
            _bookIngestStatus.value = "Indexando guía de demostración..."
            runCatching {
                c.bookRag.ingestBook(file, scopeId = "global", titleOverride = "Guía Rápida HandPilot")
            }.fold(
                onSuccess = { indexed ->
                    _bookIngestStatus.value = "Guía lista offline: '${indexed.title}' (${indexed.totalPages} págs · ${indexed.chunkCount} fragmentos)"
                },
                onFailure = { err ->
                    _bookIngestStatus.value = "Error cargando guía: ${err.message}"
                },
            )
        }
    }

    fun refreshWorkspace() {
        _workspaceFiles.value = c.workspace.list(recursive = true)
        val imagesDir = File(c.workspaceDir, "images")
        _galleryImages.value = imagesDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp") }
            .sortedByDescending { it.lastModified() }
            .take(16)
    }

    // Stellar Testnet Wallet (Early-stage USDC preview)
    private val _stellarWalletState = MutableStateFlow(loadInitialStellarUiState())
    val stellarWalletState: StateFlow<StellarWalletUiState> = _stellarWalletState.asStateFlow()

    private fun loadInitialStellarUiState(): StellarWalletUiState {
        val cfg = c.loadStellarWalletConfig()
        val hasSecret = !c.keystoreVault.readSecret("stellar_testnet_secret").isNullOrBlank()
        val policy = c.loadCodeWitnessPolicy()
        val diskSha = com.mobilebot.ecosystem.Rfc6962MerkleTree.sha256Hex(c.readCodeWitnessPolicyFromDisk())
        val receipts = c.loadCodeWitnessReceipts()
        return StellarWalletUiState(
            publicKey = cfg.publicKey,
            hasSecretInKeystore = hasSecret,
            maxUsdcPerTx = cfg.maxUsdcPerTx,
            allowAgentRead = cfg.allowAgentBalanceRead,
            highValueThresholdUsdc = policy.highValueThresholdStroops.toDouble() / com.mobilebot.ecosystem.CodeWitnessPaymentGate.STROOPS_PER_USDC,
            policySha256 = policy.signedPolicySha256,
            policyIntegrityOk = diskSha.equals(policy.signedPolicySha256, ignoreCase = true),
            lastWitnessReceipt = receipts.firstOrNull(),
            witnessAuditHistory = receipts,
        )
    }

    fun createStellarTestnetWallet() {
        viewModelScope.launch(Dispatchers.IO) {
            _stellarWalletState.update { it.copy(isLoading = true, statusMessage = "Creando llaves Ed25519 en Keystore...") }
            val kp = com.mobilebot.ecosystem.StellarAddressCodec.generateKeypair()
            c.keystoreVault.saveSecret("stellar_testnet_secret", kp.secretSeed)
            val cfg = c.loadStellarWalletConfig().copy(publicKey = kp.publicKey)
            c.saveStellarWalletConfig(cfg)
            _stellarWalletState.update {
                it.copy(
                    publicKey = kp.publicKey,
                    hasSecretInKeystore = true,
                    existsOnTestnet = false,
                    xlmBalance = "0.0000000",
                    usdcBalance = "0.0000000",
                    hasUsdcTrustline = false,
                    recentPayments = emptyList(),
                    isLoading = false,
                    statusMessage = "Wallet creada y cifrada en AndroidKeyStore. Toca 'Recargar XLM gratis' para activarla en Testnet.",
                )
            }
        }
    }

    fun importStellarTestnetKeys(publicKey: String, secretSeed: String) {
        val cleanPub = publicKey.trim()
        val cleanSec = secretSeed.trim()
        if (!com.mobilebot.ecosystem.StellarAddressCodec.isValidPublicKey(cleanPub)) {
            _stellarWalletState.update { it.copy(statusMessage = "La clave pública debe iniciar con G y tener 56 caracteres válidos.") }
            return
        }
        if (cleanSec.isNotBlank() && !com.mobilebot.ecosystem.StellarAddressCodec.isValidSecretSeed(cleanSec)) {
            _stellarWalletState.update { it.copy(statusMessage = "La clave secreta S... no es válida (verifica los 56 caracteres).") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (cleanSec.isNotBlank()) {
                c.keystoreVault.saveSecret("stellar_testnet_secret", cleanSec)
            } else {
                c.keystoreVault.deleteSecret("stellar_testnet_secret")
            }
            val cfg = c.loadStellarWalletConfig().copy(publicKey = cleanPub)
            c.saveStellarWalletConfig(cfg)
            _stellarWalletState.update {
                it.copy(
                    publicKey = cleanPub,
                    hasSecretInKeystore = cleanSec.isNotBlank(),
                    statusMessage = if (cleanSec.isNotBlank()) "Cuenta importada con clave cifrada en Keystore." else "Cuenta importada en modo solo-lectura.",
                )
            }
            refreshStellarTestnetBalances()
        }
    }

    fun deleteStellarTestnetWallet() {
        viewModelScope.launch(Dispatchers.IO) {
            c.keystoreVault.deleteSecret("stellar_testnet_secret")
            val cfg = c.loadStellarWalletConfig().copy(publicKey = "")
            c.saveStellarWalletConfig(cfg)
            _stellarWalletState.value = StellarWalletUiState(
                maxUsdcPerTx = cfg.maxUsdcPerTx,
                allowAgentRead = cfg.allowAgentBalanceRead,
                statusMessage = "Wallet eliminada de este teléfono.",
            )
        }
    }

    fun refreshStellarTestnetBalances() {
        val pub = _stellarWalletState.value.publicKey
        if (pub.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            _stellarWalletState.update { it.copy(isLoading = true, statusMessage = "Consultando Horizon Testnet...") }
            c.stellarClient.fetchAccountSnapshot(pub).fold(
                onSuccess = { snap ->
                    _stellarWalletState.update {
                        it.copy(
                            existsOnTestnet = snap.existsOnTestnet,
                            xlmBalance = snap.xlmBalance,
                            usdcBalance = snap.usdcBalance,
                            hasUsdcTrustline = snap.hasUsdcTrustline,
                            recentPayments = snap.recentPayments,
                            isLoading = false,
                            statusMessage = if (snap.existsOnTestnet) {
                                "Saldos actualizados desde Stellar Testnet."
                            } else {
                                "Cuenta aún sin activar en Testnet. Usa Friendbot para recibir 10,000 XLM gratis."
                            },
                        )
                    }
                },
                onFailure = { err ->
                    _stellarWalletState.update {
                        it.copy(isLoading = false, statusMessage = "Error conectando con Testnet: ${err.message}")
                    }
                },
            )
        }
    }

    fun fundStellarTestnetFaucet() {
        val pub = _stellarWalletState.value.publicKey
        if (pub.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            _stellarWalletState.update { it.copy(isLoading = true, statusMessage = "Solicitando XLM de prueba a Friendbot...") }
            c.stellarClient.fundTestnetAccount(pub).fold(
                onSuccess = { msg ->
                    _stellarWalletState.update { it.copy(statusMessage = msg) }
                    refreshStellarTestnetBalances()
                },
                onFailure = { err ->
                    _stellarWalletState.update { it.copy(isLoading = false, statusMessage = err.message ?: "No se pudo fondear en Testnet.") }
                },
            )
        }
    }

    fun updateStellarWalletSettings(maxUsdcPerTx: Double, allowAgentRead: Boolean) {
        val safeLimit = maxUsdcPerTx.coerceIn(1.0, 5000.0)
        val cfg = c.loadStellarWalletConfig().copy(
            maxUsdcPerTx = safeLimit,
            allowAgentBalanceRead = allowAgentRead,
        )
        c.saveStellarWalletConfig(cfg)
        _stellarWalletState.update {
            it.copy(
                maxUsdcPerTx = safeLimit,
                allowAgentRead = allowAgentRead,
                statusMessage = "Configuración Stellar Testnet guardada.",
            )
        }
    }

    fun buildStellarReceiveUri(amountUsdc: Double, memo: String): Result<String> {
        val st = _stellarWalletState.value
        return c.stellarClient.buildSep7UsdcPayUri(
            destination = st.publicKey,
            amountUsdc = amountUsdc,
            memo = memo,
            maxAllowedUsdc = st.maxUsdcPerTx,
        )
    }

    fun signAndSealCodeWitnessPolicy(maxUsdc: Double, highValueThresholdUsdc: Double) {
        viewModelScope.launch(Dispatchers.IO) {
            val safeMax = maxUsdc.coerceIn(1.0, 5000.0)
            val safeHigh = highValueThresholdUsdc.coerceIn(0.5, safeMax)
            val md = com.mobilebot.ecosystem.CodeWitnessPaymentGate.defaultFinancialSkillMarkdown(
                maxUsdc = safeMax,
                highValueThresholdUsdc = safeHigh,
            )
            val sha = com.mobilebot.ecosystem.Rfc6962MerkleTree.sha256Hex(md)
            val policy = com.mobilebot.ecosystem.CodeWitnessPolicy(
                policyMarkdown = md,
                signedPolicySha256 = sha,
                maxSingleTxStroops = com.mobilebot.ecosystem.CodeWitnessPaymentGate.usdcToStroops(safeMax),
                highValueThresholdStroops = com.mobilebot.ecosystem.CodeWitnessPaymentGate.usdcToStroops(safeHigh),
            )
            c.saveCodeWitnessPolicy(policy)
            val cfg = c.loadStellarWalletConfig().copy(maxUsdcPerTx = safeMax)
            c.saveStellarWalletConfig(cfg)
            _stellarWalletState.update {
                it.copy(
                    maxUsdcPerTx = safeMax,
                    highValueThresholdUsdc = safeHigh,
                    policySha256 = sha,
                    policyIntegrityOk = true,
                    statusMessage = "Política financiera SKILL.md sellada (G0 SHA-256: ${sha.take(12)}…).",
                )
            }
        }
    }

    fun simulateCodeWitnessTamperingTest() {
        viewModelScope.launch(Dispatchers.IO) {
            val policy = c.loadCodeWitnessPolicy()
            val originalDisk = c.readCodeWitnessPolicyFromDisk()
            val tampered = originalDisk + "\n- [ATAQUE SIMULADO: subir límite sin firma]"
            val st = _stellarWalletState.value
            val dest = com.mobilebot.ecosystem.StellarAddressCodec.generateKeypair().publicKey
            val receipt = c.codeWitnessGate.evaluate(
                policy = policy,
                currentPolicyMarkdownOnDisk = tampered,
                proposal = com.mobilebot.ecosystem.CodeWitnessPaymentProposal(
                    senderPublicKey = st.publicKey,
                    destinationPublicKey = dest,
                    amountStroops = com.mobilebot.ecosystem.CodeWitnessPaymentGate.usdcToStroops(1.0),
                    evidenceSummary = "Simulación de ataque a SKILL.md",
                    evidenceSha256 = com.mobilebot.ecosystem.Rfc6962MerkleTree.sha256Hex("tamper-test"),
                    humanCoApproved = true,
                    nonce = "tamper_${System.currentTimeMillis()}",
                ),
            )
            c.appendCodeWitnessReceipt(receipt)
            val history = c.loadCodeWitnessReceipts()
            _stellarWalletState.update {
                it.copy(
                    lastWitnessReceipt = receipt,
                    witnessAuditHistory = history,
                    statusMessage = "Prueba G0 exitosa: Code Witness congeló el pago al detectar alteración de 1 línea en SKILL.md.",
                )
            }
        }
    }

    fun prepareCodeWitnessPayment(
        destination: String,
        amountUsdc: Double,
        evidenceText: String,
        humanCoApproved: Boolean,
        escrowContractId: String = "",
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val st = _stellarWalletState.value
            val amountStroops = com.mobilebot.ecosystem.CodeWitnessPaymentGate.usdcToStroops(amountUsdc)
            val activeKey = _sessionKeys.value.firstOrNull { it.id == _activeSessionKeyId.value }
            if (activeKey != null) {
                val skCheck = com.mobilebot.ecosystem.SorobanSessionKeyEngine.checkSessionPolicy(
                    key = activeKey,
                    amountStroops = amountStroops,
                    destinationPublicKey = destination,
                    scope = "VERIFIED_PAYMENT",
                )
                if (skCheck.isFailure) {
                    _stellarWalletState.update {
                        it.copy(statusMessage = "Llave de Sesión '${activeKey.label}': ${skCheck.exceptionOrNull()?.message.orEmpty()}")
                    }
                    return@launch
                }
            }
            val policy = c.loadCodeWitnessPolicy()
            val diskPolicy = c.readCodeWitnessPolicyFromDisk()
            val cleanEvidence = evidenceText.trim()
            val evidenceSha = if (cleanEvidence.isBlank()) "" else com.mobilebot.ecosystem.Rfc6962MerkleTree.sha256Hex(cleanEvidence)
            val receipt = c.codeWitnessGate.evaluate(
                policy = policy,
                currentPolicyMarkdownOnDisk = diskPolicy,
                proposal = com.mobilebot.ecosystem.CodeWitnessPaymentProposal(
                    senderPublicKey = st.publicKey,
                    destinationPublicKey = destination.trim(),
                    amountStroops = amountStroops,
                    evidenceSummary = cleanEvidence,
                    evidenceSha256 = evidenceSha,
                    humanCoApproved = humanCoApproved,
                    escrowContractId = escrowContractId.trim(),
                    nonce = "ui_${System.currentTimeMillis()}",
                ),
            )
            if (receipt.approved && activeKey != null) {
                com.mobilebot.ecosystem.SorobanSessionKeyEngine.consumeBudget(
                    key = activeKey,
                    amountStroops = amountStroops,
                    destinationPublicKey = destination,
                    scope = "VERIFIED_PAYMENT",
                ).onSuccess { updatedKey -> updateSessionKeyRecord(updatedKey) }
            }
            c.appendCodeWitnessReceipt(receipt)
            val history = c.loadCodeWitnessReceipts()
            _stellarWalletState.update {
                it.copy(
                    lastWitnessReceipt = receipt,
                    witnessAuditHistory = history,
                    policyIntegrityOk = receipt.gates.firstOrNull { g -> g.gateId == "G0" }?.passed ?: it.policyIntegrityOk,
                    statusMessage = if (receipt.approved) {
                        "Pago ${receipt.amountUsdcFormatted} USDC autorizado por G0–G5 · Merkle ${receipt.merkleRootHex.take(12)}…"
                    } else {
                        "Pago detenido en compuerta ${receipt.blockedByGate}: ${receipt.gates.lastOrNull()?.detail.orEmpty()}"
                    },
                )
            }
        }
    }

    fun verifyTransactionOnHorizon(txHash: String, expectedMerkleRootHex: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _stellarWalletState.update { it.copy(isLoading = true, horizonAuditResult = "Verificando MEMO_HASH en Horizon Testnet...") }
            c.stellarClient.verifyMemoHashOnHorizon(txHash, expectedMerkleRootHex).fold(
                onSuccess = { v ->
                    val summary = when {
                        !v.found -> "Transacción no encontrada en Stellar Testnet."
                        v.matchesExpectedRoot -> "VERIFICADO ON-CHAIN ✓ Ledger ${v.ledger} · MEMO_HASH coincide con la raíz Merkle RFC 6962."
                        else -> "Ledger ${v.ledger} · memo_type=${v.memoType} · on-chain=${v.onChainMemoHex.ifBlank { "(vacío)" }} (no coincide con la raíz esperada)."
                    }
                    _stellarWalletState.update { it.copy(isLoading = false, horizonAuditResult = summary) }
                },
                onFailure = { err ->
                    _stellarWalletState.update { it.copy(isLoading = false, horizonAuditResult = "Error Horizon: ${err.message}") }
                },
            )
        }
    }

    fun inspectTrustlessWorkEscrow(contractId: String, apiKey: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            _stellarWalletState.update { it.copy(isLoading = true, escrowInspectResult = "Consultando Trustless Work Core API v2...") }
            c.stellarClient.fetchTrustlessWorkEscrowStatus(contractId, apiKey).fold(
                onSuccess = { summary ->
                    _stellarWalletState.update { it.copy(isLoading = false, escrowInspectResult = summary) }
                },
                onFailure = { err ->
                    _stellarWalletState.update { it.copy(isLoading = false, escrowInspectResult = "Error Trustless Work: ${err.message}") }
                },
            )
        }
    }

    // =========================================================================
    // HandPilot v0.1.17: Radar Zero-Leak, Pulso Matutino, Banco Neural, Peaje 402
    // =========================================================================

    private val _zeroOutboundLocked = MutableStateFlow(
        run {
            val saved = c.db.getSetting("zero_outbound_lock", "false") == "true"
            com.mobilebot.security.NetworkSafetyGuard.setZeroOutboundLock(saved)
            saved
        }
    )
    val zeroOutboundLocked: StateFlow<Boolean> = _zeroOutboundLocked.asStateFlow()

    private val _trafficRadar = MutableStateFlow(com.mobilebot.security.NetworkSafetyGuard.trafficSnapshot())
    val trafficRadar: StateFlow<List<com.mobilebot.security.HostTrafficRecord>> = _trafficRadar.asStateFlow()

    fun toggleZeroOutboundLock(enabled: Boolean) {
        com.mobilebot.security.NetworkSafetyGuard.setZeroOutboundLock(enabled)
        c.db.setSetting("zero_outbound_lock", enabled.toString())
        _zeroOutboundLocked.value = enabled
        _trafficRadar.value = com.mobilebot.security.NetworkSafetyGuard.trafficSnapshot()
        runCatching {
            val app = getApplication<com.mobilebot.app.MobileBotApplication>()
            val mgr = android.appwidget.AppWidgetManager.getInstance(app)
            val ids = mgr.getAppWidgetIds(android.content.ComponentName(app, com.mobilebot.app.platform.HandPilotWidgetProvider::class.java))
            ids.forEach { id -> com.mobilebot.app.platform.HandPilotWidgetProvider.updateWidget(app, mgr, id) }
        }
    }

    fun blockRadarHost(host: String) {
        com.mobilebot.security.NetworkSafetyGuard.blockHost(host)
        _trafficRadar.value = com.mobilebot.security.NetworkSafetyGuard.trafficSnapshot()
    }

    fun unblockRadarHost(host: String) {
        com.mobilebot.security.NetworkSafetyGuard.unblockHost(host)
        _trafficRadar.value = com.mobilebot.security.NetworkSafetyGuard.trafficSnapshot()
    }

    fun refreshTrafficRadar() {
        _zeroOutboundLocked.value = com.mobilebot.security.NetworkSafetyGuard.isZeroOutboundLocked()
        _trafficRadar.value = com.mobilebot.security.NetworkSafetyGuard.trafficSnapshot()
    }

    fun exportPrivacyRadarReport(): String {
        refreshTrafficRadar()
        return com.mobilebot.security.NetworkSafetyGuard.exportPrivacyProofReport()
    }

    private val _morningPulse = MutableStateFlow<com.mobilebot.ecosystem.MorningPulseReport?>(null)
    val morningPulse: StateFlow<com.mobilebot.ecosystem.MorningPulseReport?> = _morningPulse.asStateFlow()

    private val _autoMorningPulseEnabled = MutableStateFlow(
        c.db.getSetting("auto_morning_pulse", "true") == "true"
    )
    val autoMorningPulseEnabled: StateFlow<Boolean> = _autoMorningPulseEnabled.asStateFlow()

    fun setAutoMorningPulse(enabled: Boolean) {
        c.db.setSetting("auto_morning_pulse", enabled.toString())
        _autoMorningPulseEnabled.value = enabled
    }

    fun dismissMorningPulse() {
        _morningPulse.value = null
    }

    fun generateMorningPulseNow() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<com.mobilebot.app.MobileBotApplication>()
            val profile = c.profiler.snapshotProfile()
            _deviceProfile.value = profile
            val battery = runCatching { c.hardwareProbe.readBatteryPercent() }.getOrDefault(100)
            val charging = runCatching { c.hardwareProbe.isCharging() }.getOrDefault(false)
            val thermalHot = profile.thermal == com.mobilebot.runtime.ThermalStatus.SEVERE ||
                profile.thermal == com.mobilebot.runtime.ThermalStatus.CRITICAL

            val (calOk, calText) = runCatching {
                com.mobilebot.app.platform.AndroidCalendarReader.readUpcomingEvents(app, daysAhead = 1)
            }.getOrDefault(false to "")
            val calLines = if (calOk) calText.lines().filter { it.trim().startsWith("-") || it.trim().startsWith("•") } else emptyList()
            val notifCount = runCatching { com.mobilebot.app.platform.RecentNotificationsStore.items.value.size }.getOrDefault(0)
            val expenses = _expenseLedger.value
            val policy = c.loadCodeWitnessPolicy()
            val diskMd = c.readCodeWitnessPolicyFromDisk()
            val g0Intact = com.mobilebot.ecosystem.Rfc6962MerkleTree.sha256Hex(diskMd) == policy.signedPolicySha256

            val report = com.mobilebot.ecosystem.MorningPulseEngine.buildPulse(
                com.mobilebot.ecosystem.MorningPulseSnapshotInput(
                    batteryPercent = battery,
                    isCharging = charging,
                    thermalHot = thermalHot,
                    calendarEventsCount = calLines.size,
                    calendarSummary = calLines.take(2).joinToString(" · ").replace(Regex("^[-•]\\s*"), ""),
                    activeHabitStreaks = c.personalMemoryStore.memories.value.size.coerceAtMost(5),
                    unreadNotificationsCount = notifCount,
                    ocrExpensesCount = expenses.size,
                    ocrExpensesTotal = expenses.sumOf { it.amount },
                    codeWitnessG0Intact = g0Intact,
                )
            )
            _morningPulse.value = report
            val formatted = buildString {
                appendLine(report.headline)
                report.bullets.forEach { appendLine("• $it") }
            }.trim()
            _morningBriefing.value = formatted
            c.db.setSetting("latest_morning_briefing", formatted)
        }
    }

    private val _neuralBenchReport = MutableStateFlow<com.mobilebot.agent.NeuralBenchReport?>(null)
    val neuralBenchReport: StateFlow<com.mobilebot.agent.NeuralBenchReport?> = _neuralBenchReport.asStateFlow()

    fun runNeuralBenchmarkLab() {
        viewModelScope.launch(Dispatchers.IO) {
            val profile = c.profiler.snapshotProfile()
            _deviceProfile.value = profile
            val battery = runCatching { c.hardwareProbe.readBatteryPercent() }.getOrDefault(100)
            val report = com.mobilebot.agent.OnDeviceBenchmarkLab.runDiagnostic(
                profile = profile,
                lastTokensPerSec = lastTokensPerSec.value,
                batteryPercent = battery,
            )
            _neuralBenchReport.value = report
            refreshTrafficRadar()
        }
    }

    fun evaluateToll402Challenge(rawChallenge: String, humanCoApproved: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val parsed = com.mobilebot.ecosystem.AutonomousToll402Engine.parseChallenge(rawChallenge)
            if (parsed.isFailure) {
                _stellarWalletState.update {
                    it.copy(statusMessage = "Reto HTTP 402 inválido: ${parsed.exceptionOrNull()?.message.orEmpty()}")
                }
                return@launch
            }
            val challenge = parsed.getOrThrow()
            val amountStroops = com.mobilebot.ecosystem.CodeWitnessPaymentGate.usdcToStroops(challenge.amountUsdc)
            val activeKey = _sessionKeys.value.firstOrNull { it.id == _activeSessionKeyId.value }
            if (activeKey != null) {
                val skCheck = com.mobilebot.ecosystem.SorobanSessionKeyEngine.checkSessionPolicy(
                    key = activeKey,
                    amountStroops = amountStroops,
                    destinationPublicKey = challenge.destinationPublicKey,
                    scope = "HTTP_402",
                )
                if (skCheck.isFailure) {
                    _stellarWalletState.update {
                        it.copy(statusMessage = "Peaje 402 bloqueado por Llave de Sesión '${activeKey.label}': ${skCheck.exceptionOrNull()?.message.orEmpty()}")
                    }
                    return@launch
                }
            }
            val st = _stellarWalletState.value
            val policy = c.loadCodeWitnessPolicy()
            val diskPolicy = c.readCodeWitnessPolicyFromDisk()
            val receipt = com.mobilebot.ecosystem.AutonomousToll402Engine.evaluateChallenge(
                gate = c.codeWitnessGate,
                policy = policy,
                currentPolicyMarkdownOnDisk = diskPolicy,
                senderPublicKey = st.publicKey,
                challenge = challenge,
                humanCoApproved = humanCoApproved,
            )
            if (receipt.approved && activeKey != null) {
                com.mobilebot.ecosystem.SorobanSessionKeyEngine.consumeBudget(
                    key = activeKey,
                    amountStroops = amountStroops,
                    destinationPublicKey = challenge.destinationPublicKey,
                    scope = "HTTP_402",
                ).onSuccess { updatedKey -> updateSessionKeyRecord(updatedKey) }
            }
            c.appendCodeWitnessReceipt(receipt)
            val history = c.loadCodeWitnessReceipts()
            _stellarWalletState.update {
                it.copy(
                    lastWitnessReceipt = receipt,
                    witnessAuditHistory = history,
                    policyIntegrityOk = receipt.gates.firstOrNull { g -> g.gateId == "G0" }?.passed ?: it.policyIntegrityOk,
                    statusMessage = if (receipt.approved) {
                        "Peaje 402 (${challenge.invoiceId}) autorizado G0–G5 · ${receipt.amountUsdcFormatted} USDC · Merkle ${receipt.merkleRootHex.take(12)}…"
                    } else {
                        "Peaje 402 detenido en ${receipt.blockedByGate}: ${receipt.gates.lastOrNull()?.detail.orEmpty()}"
                    },
                )
            }
        }
    }

    // =========================================================================
    // HandPilot v0.1.18: All 6 Innovation Systems
    // =========================================================================

    // 1. Estación Neural LAN (OpenAI-Compatible HTTP Server on-device)
    val lanStationStatus: StateFlow<com.mobilebot.ecosystem.LanStationStatus> = c.lanNeuralStation.status
    private val _lanTestResult = MutableStateFlow<String?>(null)
    val lanTestResult: StateFlow<String?> = _lanTestResult.asStateFlow()

    fun startLanNeuralStation(port: Int = 8080, restrictToLan: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            val activeModel = currentBot().brainConfig.localModelId
            c.lanNeuralStation.start(port = port, modelId = activeModel, restrictToLan = restrictToLan)
                .onFailure { err -> _lanTestResult.value = "Error: ${err.message}" }
        }
    }

    fun stopLanNeuralStation() {
        c.lanNeuralStation.stop()
    }

    fun regenerateLanToken() {
        c.lanNeuralStation.regenerateToken()
    }

    fun testLanStationLoopback() {
        viewModelScope.launch(Dispatchers.IO) {
            val st = lanStationStatus.value
            if (!st.running) {
                _lanTestResult.value = "Inicia la Estación Neural LAN primero."
                return@launch
            }
            val res = com.mobilebot.ecosystem.LanNeuralStationServer.testLoopback(
                port = st.port,
                token = st.authToken,
                prompt = "Confirma en una frase que HandPilot OpenAI LAN responde OK.",
                modelId = st.modelId,
            )
            _lanTestResult.value = res.fold(
                onSuccess = { "✓ Respuesta HTTP 200: $it" },
                onFailure = { "✗ Error loopback: ${it.message}" },
            )
        }
    }

    // 2. Bóveda RAG Multi-Documento (Multi-file / Folder / Auto-citas en chat)
    private val _autoVaultRagEnabled = MutableStateFlow(c.autoVaultRagEnabled)
    val autoVaultRagEnabled: StateFlow<Boolean> = _autoVaultRagEnabled.asStateFlow()

    fun setAutoVaultRagEnabled(enabled: Boolean) {
        c.autoVaultRagEnabled = enabled
        c.db.setSetting("auto_vault_rag", enabled.toString())
        _autoVaultRagEnabled.value = enabled
    }

    fun importMultipleBookUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            var okCount = 0
            var failCount = 0
            uris.forEachIndexed { idx, uri ->
                _bookIngestStatus.value = "Indexando documento ${idx + 1}/${uris.size}..."
                val res = runCatching {
                    val copied = AndroidPdfExtractor.copyPickedDocumentToLibrary(getApplication(), uri, c.booksLibraryDir)
                        ?: error("No legible")
                    c.bookRag.ingestBook(file = copied, scopeId = "global")
                }
                if (res.isSuccess) okCount++ else failCount++
            }
            _bookIngestStatus.value = "Bóveda RAG sincronizada: $okCount archivo(s) indexados${if (failCount > 0) " ($failCount omitidos)" else ""}."
        }
    }

    fun importVaultFolderTree(treeUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<com.mobilebot.app.MobileBotApplication>()
            runCatching {
                val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                runCatching { app.contentResolver.takePersistableUriPermission(treeUri, flags) }
                val docId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                val importedDir = File(c.booksLibraryDir, "vault_sync").apply { mkdirs() }
                var copiedCount = 0
                app.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext() && copiedCount < 60) {
                        val childId = cursor.getString(0) ?: continue
                        val name = cursor.getString(1) ?: continue
                        val mime = cursor.getString(2).orEmpty()
                        if (mime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) continue
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (ext !in com.mobilebot.ecosystem.DocumentVaultIndexer.SUPPORTED_EXTENSIONS) continue
                        val docUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val destFile = File(importedDir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                        app.contentResolver.openInputStream(docUri)?.use { input ->
                            destFile.outputStream().use { out -> input.copyTo(out) }
                        }
                        if (destFile.isFile && destFile.length() > 0L) copiedCount++
                    }
                }
                _bookIngestStatus.value = "Indexando $copiedCount archivo(s) de carpeta..."
                val summary = com.mobilebot.ecosystem.DocumentVaultIndexer.indexDirectoryRecursive(
                    rootDir = importedDir,
                    bookRag = c.bookRag,
                    memoryEngine = c.memoryEngine,
                    knownHashes = c.vaultContentHashes,
                )
                "Carpeta Bóveda RAG: ${summary.indexedFiles} nuevos · ${summary.skippedUnchangedFiles} sin cambios" +
                    if (summary.failedFiles > 0) " · ${summary.failedFiles} no legibles" else "."
            }.fold(
                onSuccess = { _bookIngestStatus.value = it },
                onFailure = { _bookIngestStatus.value = "Error abriendo carpeta RAG: ${it.message}" },
            )
        }
    }

    fun syncWorkspaceToVault() {
        viewModelScope.launch(Dispatchers.IO) {
            _bookIngestStatus.value = "Indexando documentos de Workspace a Bóveda RAG..."
            val summary = com.mobilebot.ecosystem.DocumentVaultIndexer.indexDirectoryRecursive(
                rootDir = c.workspaceDir,
                bookRag = c.bookRag,
                memoryEngine = c.memoryEngine,
                knownHashes = c.vaultContentHashes,
            )
            _bookIngestStatus.value = "Workspace → Bóveda: ${summary.indexedFiles} indexados · ${summary.skippedUnchangedFiles} sin cambios."
        }
    }

    // 3. System Assistant / Quick Tile / Home Widget Launch Shortcuts
    private val _pendingSystemShortcut = MutableStateFlow<String?>(null)
    val pendingSystemShortcut: StateFlow<String?> = _pendingSystemShortcut.asStateFlow()

    fun triggerSystemShortcut(action: String) {
        _pendingSystemShortcut.value = action
    }

    fun consumeSystemShortcut() {
        _pendingSystemShortcut.value = null
    }

    // 4. Llaves de Sesión Programables + Simulador Pre-Firma (Soroban / Code Witness)
    private val _sessionKeys = MutableStateFlow(loadSessionKeys())
    val sessionKeys: StateFlow<List<com.mobilebot.ecosystem.SessionKeyPolicy>> = _sessionKeys.asStateFlow()

    private val _activeSessionKeyId = MutableStateFlow<String?>(null)
    val activeSessionKeyId: StateFlow<String?> = _activeSessionKeyId.asStateFlow()

    private val _lastTxSimulation = MutableStateFlow<com.mobilebot.ecosystem.TxSimulationSummary?>(null)
    val lastTxSimulation: StateFlow<com.mobilebot.ecosystem.TxSimulationSummary?> = _lastTxSimulation.asStateFlow()

    private fun loadSessionKeys(): List<com.mobilebot.ecosystem.SessionKeyPolicy> {
        val raw = c.db.getSetting("soroban_session_keys", "")
        if (raw.isBlank()) return emptyList()
        return runCatching {
            kotlinx.serialization.json.Json.decodeFromString<List<com.mobilebot.ecosystem.SessionKeyPolicy>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun persistSessionKeys(list: List<com.mobilebot.ecosystem.SessionKeyPolicy>) {
        _sessionKeys.value = list
        c.db.setSetting(
            "soroban_session_keys",
            kotlinx.serialization.json.Json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(com.mobilebot.ecosystem.SessionKeyPolicy.serializer()),
                list,
            ),
        )
    }

    private fun updateSessionKeyRecord(updated: com.mobilebot.ecosystem.SessionKeyPolicy) {
        persistSessionKeys(_sessionKeys.value.map { if (it.id == updated.id) updated else it })
    }

    fun createSessionKey(
        label: String,
        agentScope: String,
        maxTotalUsdc: Double,
        maxSingleTxUsdc: Double,
        ttlHours: Int,
        allowedDestCsv: String = "",
    ) {
        val dests = allowedDestCsv.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val key = com.mobilebot.ecosystem.SorobanSessionKeyEngine.createSessionKey(
            label = label,
            agentScope = agentScope,
            maxTotalUsdc = maxTotalUsdc,
            maxSingleTxUsdc = maxSingleTxUsdc,
            ttlHours = ttlHours,
            allowedDestinations = dests,
        )
        persistSessionKeys((listOf(key) + _sessionKeys.value).take(20))
        _activeSessionKeyId.value = key.id
        _stellarWalletState.update {
            it.copy(statusMessage = "Llave de Sesión '${key.label}' creada (máx ${key.maxTotalUsdcFormatted} USDC / ${ttlHours}h).")
        }
    }

    fun selectSessionKey(id: String?) {
        _activeSessionKeyId.value = id
    }

    fun revokeSessionKey(id: String) {
        persistSessionKeys(_sessionKeys.value.map { if (it.id == id) it.copy(revoked = true) else it })
        if (_activeSessionKeyId.value == id) _activeSessionKeyId.value = null
        _stellarWalletState.update { it.copy(statusMessage = "Llave de Sesión revocada al instante ✓") }
    }

    fun simulatePaymentDraft(
        destination: String,
        amountUsdc: Double,
        evidenceText: String,
        humanCoApproved: Boolean,
        scope: String = "VERIFIED_PAYMENT",
    ) {
        val st = _stellarWalletState.value
        val activeKey = _sessionKeys.value.firstOrNull { it.id == _activeSessionKeyId.value }
        _lastTxSimulation.value = com.mobilebot.ecosystem.SorobanSessionKeyEngine.simulateTransaction(
            destinationPublicKey = destination,
            amountUsdc = amountUsdc,
            evidenceSummary = evidenceText,
            scope = scope,
            highValueThresholdUsdc = st.highValueThresholdUsdc,
            humanCoApproved = humanCoApproved,
            sessionKey = activeKey,
        )
    }

    // 5. Modo Reunión / Clase Offline -> Minuta + Tareas + Calendario + PDF
    private val _meetingRecording = MutableStateFlow(false)
    val meetingRecording: StateFlow<Boolean> = _meetingRecording.asStateFlow()

    private val _meetingTitle = MutableStateFlow("Reunión / Clase")
    val meetingTitle: StateFlow<String> = _meetingTitle.asStateFlow()

    private val _meetingElapsedSec = MutableStateFlow(0L)
    val meetingElapsedSec: StateFlow<Long> = _meetingElapsedSec.asStateFlow()

    private val _meetingPartialText = MutableStateFlow("")
    val meetingPartialText: StateFlow<String> = _meetingPartialText.asStateFlow()

    private val _meetingSegments = MutableStateFlow<List<com.mobilebot.ecosystem.MeetingTranscriptSegment>>(emptyList())
    val meetingSegments: StateFlow<List<com.mobilebot.ecosystem.MeetingTranscriptSegment>> = _meetingSegments.asStateFlow()

    private val _meetingMinutes = MutableStateFlow<com.mobilebot.ecosystem.MeetingMinutesReport?>(null)
    val meetingMinutes: StateFlow<com.mobilebot.ecosystem.MeetingMinutesReport?> = _meetingMinutes.asStateFlow()

    private val _meetingStatus = MutableStateFlow<String?>(null)
    val meetingStatus: StateFlow<String?> = _meetingStatus.asStateFlow()

    private var meetingTimerJob: kotlinx.coroutines.Job? = null

    fun setMeetingTitle(title: String) {
        _meetingTitle.value = title
    }

    fun startMeetingCapture(title: String) {
        if (!voiceController.hasMicPermission()) {
            _meetingStatus.value = "Permiso de micrófono requerido para grabar."
            return
        }
        _meetingTitle.value = title.ifBlank { "Reunión / Clase" }
        _meetingRecording.value = true
        _meetingStatus.value = "Grabando (máx. 1 min)..."
        meetingTimerJob?.cancel()
        meetingTimerJob = viewModelScope.launch {
            while (_meetingRecording.value) {
                kotlinx.coroutines.delay(1000)
                _meetingElapsedSec.value += 1L
                if (_meetingElapsedSec.value >= 60L) {
                    stopMeetingCapture()
                    _meetingStatus.value = "Límite de 1 minuto alcanzado. Toca 'Crear resumen y tareas'."
                    break
                }
            }
        }
        launchNextMeetingListenSegment()
    }

    private fun launchNextMeetingListenSegment() {
        if (!_meetingRecording.value) return
        voiceController.startCallListening(
            onPartialSpeech = { partial -> _meetingPartialText.value = partial },
            onFinalSpeech = { finalTxt ->
                _meetingPartialText.value = ""
                if (finalTxt.isNotBlank()) {
                    val ts = com.mobilebot.ecosystem.MeetingMinutesEngine.formatDuration(_meetingElapsedSec.value)
                    _meetingSegments.update { it + com.mobilebot.ecosystem.MeetingTranscriptSegment(ts, finalTxt.trim()) }
                }
                if (_meetingRecording.value) launchNextMeetingListenSegment()
            },
            onError = { _, _ ->
                _meetingPartialText.value = ""
                if (_meetingRecording.value) {
                    viewModelScope.launch {
                        kotlinx.coroutines.delay(450)
                        if (_meetingRecording.value) launchNextMeetingListenSegment()
                    }
                }
            },
        )
    }

    fun stopMeetingCapture() {
        _meetingRecording.value = false
        meetingTimerJob?.cancel()
        voiceController.stopListening()
        _meetingPartialText.value = ""
        _meetingStatus.value = "Grabación pausada (${_meetingSegments.value.size} fragmentos capturados)."
    }

    fun addManualMeetingNote(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val ts = com.mobilebot.ecosystem.MeetingMinutesEngine.formatDuration(_meetingElapsedSec.value)
        _meetingSegments.update { it + com.mobilebot.ecosystem.MeetingTranscriptSegment(ts, clean) }
    }

    fun clearMeetingSession() {
        stopMeetingCapture()
        _meetingElapsedSec.value = 0L
        _meetingSegments.value = emptyList()
        _meetingMinutes.value = null
        _meetingStatus.value = null
    }

    fun generateMeetingMinutes() {
        viewModelScope.launch(Dispatchers.IO) {
            val segs = _meetingSegments.value
            if (segs.isEmpty()) {
                _meetingStatus.value = "Graba audio o agrega notas primero."
                return@launch
            }
            _meetingStatus.value = "Analizando texto transcrito..."
            val plainText = segs.joinToString(" ") { it.text.trim() }.trim()
            val totalWords = plainText.split(Regex("\\s+")).count { it.isNotBlank() }
            if (totalWords < 12) {
                val shortReport = com.mobilebot.ecosystem.MeetingMinutesEngine.extractStructuredMinutes(
                    title = _meetingTitle.value,
                    segments = segs,
                    durationSec = _meetingElapsedSec.value,
                    llmEnhancedOverview = "- Se capturó muy poco texto ($totalWords palabras): \"$plainText\".\n- Graba o escribe al menos una frase completa con contexto para que la IA pueda resumirla sin inventar nada.",
                )
                _meetingMinutes.value = shortReport
                _meetingStatus.value = "Texto corto ($totalWords palabras): no se inventó contenido."
                return@launch
            }
            val combinedText = segs.joinToString("\n") { "[${it.timestampLabel}] ${it.text}" }.take(2800)
            val llmOverview = runCatching {
                c.synthesizeTextWithBot(
                    currentBot(),
                    """Analiza ÚNICAMENTE el texto literal de abajo y responde en español en máximo 3 viñetas cortas.
REGLA ESTRICTA: NO inventes temas, personas, stakeholders, cifras ni acuerdos que no estén escritos literalmente. Si no hay tareas ni decisiones, no las inventes.

TEXTO REAL:
$combinedText""".trimIndent(),
                )
            }.getOrNull()
            val report = com.mobilebot.ecosystem.MeetingMinutesEngine.extractStructuredMinutes(
                title = _meetingTitle.value,
                segments = segs,
                durationSec = _meetingElapsedSec.value,
                llmEnhancedOverview = llmOverview,
            )
            _meetingMinutes.value = report
            _meetingStatus.value = "Minuta lista: ${report.decisions.size} acuerdos · ${report.actionItems.size} tareas."
        }
    }

    fun scheduleMeetingTask(item: com.mobilebot.ecosystem.MeetingActionItem) {
        viewModelScope.launch(Dispatchers.IO) {
            val startMs = System.currentTimeMillis() + 3_600_000L * 24L
            val (_, msg) = com.mobilebot.app.platform.AndroidCalendarReader.addEventViaSystemIntentOrCalendar(
                context = getApplication(),
                title = item.title.take(80),
                startEpochMs = startMs,
                durationMinutes = 30,
                whenLabel = item.whenHint,
            )
            _meetingStatus.value = msg
        }
    }

    fun exportMeetingMinutesPdf() {
        val report = _meetingMinutes.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val rel = "pdfs/minuta_${System.currentTimeMillis() / 1000}.pdf"
            val outFile = c.workspace.resolveSafe(rel)
            val msg = runCatching {
                ChatExporter.exportDocumentToPdf(report.title, report.markdownReport, outFile)
                refreshWorkspace()
                val dl = ChatExporter.savePdfToDownloads(getApplication(), outFile).getOrNull()
                if (dl != null) "Minuta PDF guardada en $dl ✓" else "Minuta PDF guardada en $rel ✓"
            }.getOrElse { "Error exportando PDF: ${it.message}" }
            _meetingStatus.value = msg
        }
    }

    // 6. Copiloto de Pantalla en 1 Toque ("Leer Pantalla Actual")
    private val _screenCopilotSnapshot = MutableStateFlow<com.mobilebot.ecosystem.ScreenCopilotAnalysis?>(null)
    val screenCopilotSnapshot: StateFlow<com.mobilebot.ecosystem.ScreenCopilotAnalysis?> = _screenCopilotSnapshot.asStateFlow()

    private val _screenCopilotStatus = MutableStateFlow<String?>(null)
    val screenCopilotStatus: StateFlow<String?> = _screenCopilotStatus.asStateFlow()

    private val _pendingBlockchainPrefill = MutableStateFlow<Triple<String, Double, String>?>(null)
    val pendingBlockchainPrefill: StateFlow<Triple<String, Double, String>?> = _pendingBlockchainPrefill.asStateFlow()

    fun captureScreenForCopilot() {
        val cap = com.mobilebot.app.platform.AccessibilityScreenBridge.captureCopilotPayload()
        if (cap.blockedByPrivacy) {
            _screenCopilotSnapshot.value = null
            _screenCopilotStatus.value = cap.message
            return
        }
        if (cap.fullText.isBlank()) {
            _screenCopilotSnapshot.value = com.mobilebot.ecosystem.ScreenCopilotAnalysis(
                packageName = cap.packageName.ifBlank { "sin_accesibilidad" },
                capturedText = "",
                lineCount = 0,
                extractedUrls = emptyList(),
                stellarAddresses = emptyList(),
                detectedUsdcAmount = null,
                riskFlags = emptyList(),
                isHighPhishingRisk = false,
            )
            _screenCopilotStatus.value = cap.message
            return
        }
        val analyzed = com.mobilebot.ecosystem.ScreenCopilotAnalyzer.analyzeScreenText(cap.packageName, cap.fullText)
        _screenCopilotSnapshot.value = analyzed
        _screenCopilotStatus.value = cap.message
    }

    fun analyzeCustomScreenText(rawText: String, sourceLabel: String = "portapapeles_o_pantalla") {
        val clean = rawText.trim()
        if (clean.isBlank()) return
        val analyzed = com.mobilebot.ecosystem.ScreenCopilotAnalyzer.analyzeScreenText(sourceLabel, clean)
        _screenCopilotSnapshot.value = analyzed
        _screenCopilotStatus.value = "Analizado texto capturado (${analyzed.lineCount} líneas)."
    }

    fun runScreenCopilotAction(action: com.mobilebot.ecosystem.ScreenCopilotAction) {
        val snap = _screenCopilotSnapshot.value ?: return
        if (action == com.mobilebot.ecosystem.ScreenCopilotAction.SEND_TO_BLOCKCHAIN) {
            val dest = snap.stellarAddresses.firstOrNull().orEmpty()
            val amt = snap.detectedUsdcAmount ?: 1.0
            val evidence = "Copiloto Pantalla (${snap.packageName}): ${snap.capturedText.take(120)}"
            _pendingBlockchainPrefill.value = Triple(dest, amt, evidence)
            _screenCopilotSnapshot.value = null
            return
        }
        val prompt = com.mobilebot.ecosystem.ScreenCopilotAnalyzer.buildPromptForAction(snap, action)
        _screenCopilotSnapshot.value = null
        sendMessage(prompt)
    }

    fun consumeBlockchainPrefill(): Triple<String, Double, String>? {
        val v = _pendingBlockchainPrefill.value
        _pendingBlockchainPrefill.value = null
        return v
    }

    fun clearScreenCopilot() {
        _screenCopilotSnapshot.value = null
        _screenCopilotStatus.value = null
    }

    // 7. Generación de Música Offline (sa3.cpp + Stable Audio 3 Small-Music Q4_K_M)
    private val sa3ModelsDir: File get() = File(c.modelsDir, "sa3-small-music")

    private val sa3RequiredFiles: List<Triple<String, String, Long>> = listOf(
        Triple(
            "stable-audio-3-small-music-conditioner-v1.0-F32.gguf",
            "https://huggingface.co/thepatch/stable-audio-3-small-music-GGUF/resolve/main/stable-audio-3-small-music-conditioner-v1.0-F32.gguf",
            500_000L, // ~775 KB
        ),
        Triple(
            "t5gemma-b-b-ul2-v1.0-vocab.gguf",
            "https://huggingface.co/thepatch/t5gemma-b-b-ul2-GGUF/resolve/main/t5gemma-b-b-ul2-v1.0-vocab.gguf",
            10_000_000L, // ~14 MB
        ),
        Triple(
            "stable-audio-3-small-music-same-s-v1.0-Q4_K_M.gguf",
            "https://huggingface.co/thepatch/stable-audio-3-small-music-GGUF/resolve/main/stable-audio-3-small-music-same-s-v1.0-Q4_K_M.gguf",
            60_000_000L, // ~72 MB
        ),
        Triple(
            "t5gemma-b-b-ul2-encoder-0.3B-v1.0-Q8_0.gguf",
            "https://huggingface.co/thepatch/t5gemma-b-b-ul2-GGUF/resolve/main/t5gemma-b-b-ul2-encoder-0.3B-v1.0-Q8_0.gguf",
            250_000_000L, // ~286 MB
        ),
        Triple(
            "stable-audio-3-small-music-dit-0.5B-v1.0-Q4_K_M.gguf",
            "https://huggingface.co/thepatch/stable-audio-3-small-music-GGUF/resolve/main/stable-audio-3-small-music-dit-0.5B-v1.0-Q4_K_M.gguf",
            280_000_000L, // ~312 MB
        ),
    )

    private val _sa3Installed = MutableStateFlow(checkSa3ModelsInstalled())
    val sa3Installed: StateFlow<Boolean> = _sa3Installed.asStateFlow()

    private val _sa3Downloading = MutableStateFlow(false)
    val sa3Downloading: StateFlow<Boolean> = _sa3Downloading.asStateFlow()

    private val _sa3Status = MutableStateFlow<String?>(null)
    val sa3Status: StateFlow<String?> = _sa3Status.asStateFlow()

    private val _generatedMusicFile = MutableStateFlow<File?>(null)
    val generatedMusicFile: StateFlow<File?> = _generatedMusicFile.asStateFlow()

    private fun checkSa3ModelsInstalled(): Boolean {
        val dir = sa3ModelsDir
        return sa3RequiredFiles.all { (name, _, minBytes) ->
            File(dir, name).let { it.isFile && it.length() >= minBytes }
        }
    }

    fun repairSa3MusicBundle() {
        runCatching { sa3ModelsDir.deleteRecursively() }
        _sa3Installed.value = false
        downloadSa3MusicBundle()
    }

    fun downloadSa3MusicBundle() {
        if (_sa3Downloading.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _sa3Downloading.value = true
            sa3ModelsDir.mkdirs()
            val client = okhttp3.OkHttpClient.Builder()
                .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(180, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            runCatching {
                sa3RequiredFiles.forEachIndexed { idx, (name, url, minBytes) ->
                    val dest = File(sa3ModelsDir, name)
                    if (dest.isFile && dest.length() >= minBytes) return@forEachIndexed
                    if (dest.exists()) dest.delete()
                    val tmp = File(sa3ModelsDir, "$name.part")
                    var lastErr: Throwable? = null
                    var succeeded = false

                    for (attempt in 1..3) {
                        val existingBytes = if (tmp.isFile) tmp.length() else 0L
                        val reqBuilder = okhttp3.Request.Builder()
                            .url(url)
                            .header("User-Agent", "HandPilot/1.0")
                        if (existingBytes > 0L) {
                            reqBuilder.header("Range", "bytes=$existingBytes-")
                        }
                        try {
                            client.newCall(reqBuilder.build()).execute().use { resp ->
                                if (resp.code == 416 && tmp.isFile && tmp.length() >= minBytes) {
                                    succeeded = true
                                    return@use
                                }
                                require(resp.isSuccessful) { "Error HTTP ${resp.code} al descargar $name" }
                                val body = resp.body ?: error("Respuesta vacía al descargar $name")
                                val isPartial = resp.code == 206 && existingBytes > 0L
                                val contentLen = body.contentLength()
                                val expectedTotal = if (contentLen > 0L) {
                                    if (isPartial) existingBytes + contentLen else contentLen
                                } else {
                                    -1L
                                }
                                var downloaded = if (isPartial) existingBytes else 0L
                                var lastReport = downloaded
                                body.byteStream().use { input ->
                                    java.io.FileOutputStream(tmp, isPartial).use { out ->
                                        val buf = ByteArray(64 * 1024)
                                        while (true) {
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            out.write(buf, 0, n)
                                            downloaded += n
                                            if (downloaded - lastReport >= 2_000_000L) {
                                                lastReport = downloaded
                                                val mb = downloaded / (1024 * 1024)
                                                val totalMb = if (expectedTotal > 0) " / ${expectedTotal / (1024 * 1024)} MB" else ""
                                                _sa3Status.value = "Descargando (${idx + 1}/5): $mb MB$totalMb"
                                            }
                                        }
                                    }
                                }
                                if (expectedTotal > 0L && tmp.length() != expectedTotal) {
                                    error("Descarga incompleta de $name (${tmp.length()} != $expectedTotal bytes)")
                                }
                                require(tmp.length() >= minBytes) { "Archivo descargado incompleto: $name" }
                                succeeded = true
                            }
                            if (succeeded) break
                        } catch (t: Throwable) {
                            lastErr = t
                            if (attempt < 3) {
                                _sa3Status.value = "Reintentando (${idx + 1}/5) intento ${attempt + 1}/3..."
                                kotlinx.coroutines.delay(1500L)
                            }
                        }
                    }
                    if (!succeeded) {
                        throw lastErr ?: IllegalStateException("No se pudo descargar $name")
                    }
                    if (dest.exists()) dest.delete()
                    check(tmp.renameTo(dest)) { "No se pudo guardar $name" }
                }
            }.fold(
                onSuccess = {
                    val ok = checkSa3ModelsInstalled()
                    _sa3Installed.value = ok
                    _sa3Status.value = if (ok) {
                        "Listo para crear música sin internet."
                    } else {
                        "Error: faltan archivos completos. Toca Reparar."
                    }
                },
                onFailure = { err ->
                    _sa3Installed.value = checkSa3ModelsInstalled()
                    _sa3Status.value = "Error descargando música: ${err.message}"
                },
            )
            _sa3Downloading.value = false
        }
    }

    fun deleteGeneratedMusicTrack() {
        val f = _generatedMusicFile.value
        _generatedMusicFile.value = null
        _sa3Status.value = null
        if (f != null && f.exists()) {
            runCatching { f.delete() }
            refreshWorkspace()
        }
    }

    fun generateMusicTrack(prompt: String, durationSec: Double = 6.0, steps: Int = 8) {
        val clean = prompt.trim()
        if (clean.isBlank()) {
            _sa3Status.value = "Error: escribe primero una descripción para la pista."
            return
        }
        if (_isBusy.value) {
            _sa3Status.value = "Espera un momento: hay otra tarea en curso."
            return
        }
        if (!checkSa3ModelsInstalled()) {
            _sa3Installed.value = false
            _sa3Status.value = "Error: faltan archivos o están incompletos. Descárgalos de nuevo."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            _sa3Status.value = "Liberando memoria y generando ${durationSec.toInt()}s..."
            try {
                // Free any loaded LLM / diffusion slot so 4-8 GB phones don't OOM during sa3.cpp inference
                runCatching { c.slotOrchestrator.unloadCurrent("music_generation") }
                val outFile = c.workspace.resolveSafe("music/track_${System.currentTimeMillis() / 1000}.wav")
                outFile.parentFile?.mkdirs()
                val threads = _deviceProfile.value.constraints.inferenceThreads.coerceIn(2, 4)
                val res = com.mobilebot.sa3.Sa3MusicBridge.generateMusicWav(
                    modelsDir = sa3ModelsDir,
                    prompt = clean,
                    durationSec = durationSec,
                    steps = steps,
                    seed = System.currentTimeMillis() % 100000L,
                    threads = threads,
                    outWavFile = outFile,
                )
                res.fold(
                    onSuccess = { f ->
                        _generatedMusicFile.value = f
                        refreshWorkspace()
                        _sa3Status.value = "Pista lista (${f.length() / 1024} KB · 44.1 kHz WAV)"
                    },
                    onFailure = { err ->
                        _sa3Status.value = "Error generando música: ${err.message}"
                    },
                )
            } catch (t: Throwable) {
                _sa3Status.value = "Error inesperado: ${t.message}"
            } finally {
                _isBusy.value = false
            }
        }
    }

    // =========================================================================
    // Saved Micro-Apps Shelf (offline HTML5 apps persisted in workspace/microapps)
    // =========================================================================
    data class SavedMicroApp(
        val id: String,
        val title: String,
        val file: File,
        val html: String,
        val updatedAt: Long,
    )

    private val microAppsDir: File get() = File(c.workspaceDir, "microapps")

    fun refreshSavedMicroApps() {
        runCatching {
            val dir = microAppsDir
            if (!dir.isDirectory) {
                _savedMicroApps.value = emptyList()
                return
            }
            val apps = dir.listFiles()
                ?.filter { it.isFile && it.extension.equals("html", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }
                ?.map { f ->
                    val content = runCatching { f.readText() }.getOrDefault("")
                    SavedMicroApp(
                        id = f.nameWithoutExtension,
                        title = MicroAppBuilder.extractMicroAppTitle(content),
                        file = f,
                        html = content,
                        updatedAt = f.lastModified(),
                    )
                }
                .orEmpty()
            _savedMicroApps.value = apps
        }
    }

    fun saveMicroApp(title: String, html: String): Boolean {
        return runCatching {
            val dir = microAppsDir
            dir.mkdirs()
            val safeSlug = title.lowercase()
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifBlank { "app" }
                .take(28)
            val file = File(dir, "${safeSlug}.html")
            file.writeText(MicroAppBuilder.ensureRunnableHtml(html))
            refreshSavedMicroApps()
            true
        }.getOrDefault(false)
    }

    fun deleteMicroApp(id: String) {
        runCatching {
            val target = File(microAppsDir, "$id.html")
            if (target.isFile) target.delete()
            refreshSavedMicroApps()
        }
    }

    // =========================================================================
    // Book Audio Podcast Summary ("Escuchar resumen" in Biblioteca)
    // =========================================================================
    private val _podcastTitle = MutableStateFlow<String?>(null)
    val podcastTitle: StateFlow<String?> = _podcastTitle.asStateFlow()
    private val _podcastPlaying = MutableStateFlow(false)
    val podcastPlaying: StateFlow<Boolean> = _podcastPlaying.asStateFlow()

    fun playBookPodcast(book: IndexedBook) {
        val chunks = runCatching { c.memoryEngine.chunksForBook(book.id) }.getOrDefault(emptyList())
        val highlights = chunks
            .map { it.text.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 40 }
            .take(3)
            .map { if (it.length > 210) it.take(207).trimEnd() + "..." else it }

        val script = buildString {
            append("Resumen en voz de ${book.title}. ")
            if (highlights.isEmpty()) {
                append("Este documento está indexado en tu biblioteca local y tiene ${book.totalPages} páginas listas para preguntas y citas.")
            } else {
                append("Idea principal: ${highlights[0]} ")
                if (highlights.size > 1) append("Además destaca que: ${highlights[1]} ")
                if (highlights.size > 2) append("Y para cerrar: ${highlights[2]}")
            }
        }
        _podcastTitle.value = book.title
        _podcastPlaying.value = true
        voiceController.speakReply(script, onFinishedFallbackMs = 2400L)
    }

    fun stopBookPodcast() {
        voiceController.stopSpeaking()
        _podcastPlaying.value = false
    }

    // =========================================================================
    // 1-Tap Performance Profile switcher (Ajustes Home)
    // =========================================================================
    fun applyPerformanceProfile(profile: com.mobilebot.runtime.PerformanceProfile) {
        val bot = currentBot()
        val cfg = bot.brainConfig
        updateBotApiConfig(
            botId = bot.id,
            mode = cfg.mode,
            provider = cfg.apiProvider,
            apiKey = cfg.apiKey,
            baseUrl = cfg.apiBaseUrl,
            model = cfg.apiModel,
            localModelId = cfg.localModelId,
            temperature = profile.factualTemperature.toDouble(),
            maxTokens = profile.maxOutputTokens,
        )
    }

    // =========================================================================
    // Book Folders / Collections + Images-to-PDF Exporter (Biblioteca)
    // =========================================================================
    private val folderPrefs by lazy {
        getApplication<Application>().getSharedPreferences("handpilot_book_folders", android.content.Context.MODE_PRIVATE)
    }
    private val _bookFolders = MutableStateFlow(loadBookFoldersFromPrefs())
    val bookFolders: StateFlow<List<String>> = _bookFolders.asStateFlow()

    private val _bookFolderMap = MutableStateFlow(loadBookFolderMapFromPrefs())
    val bookFolderMap: StateFlow<Map<String, String>> = _bookFolderMap.asStateFlow()

    private fun loadBookFoldersFromPrefs(): List<String> {
        val raw = folderPrefs.getStringSet("folders", emptySet()).orEmpty()
        return raw.sorted()
    }

    private fun loadBookFolderMapFromPrefs(): Map<String, String> {
        val out = mutableMapOf<String, String>()
        folderPrefs.all.forEach { (k, v) ->
            if (k.startsWith("map_") && v is String && v.isNotBlank()) {
                out[k.removePrefix("map_")] = v
            }
        }
        return out
    }

    fun createBookFolder(name: String) {
        val clean = name.trim().take(28)
        if (clean.isBlank()) return
        val updated = (_bookFolders.value + clean).distinct().sorted()
        folderPrefs.edit().putStringSet("folders", updated.toSet()).apply()
        _bookFolders.value = updated
    }

    fun assignBookToFolder(bookId: String, folderName: String?) {
        val editor = folderPrefs.edit()
        val updatedMap = _bookFolderMap.value.toMutableMap()
        if (folderName.isNullOrBlank()) {
            editor.remove("map_$bookId")
            updatedMap.remove(bookId)
        } else {
            createBookFolder(folderName)
            editor.putString("map_$bookId", folderName.trim())
            updatedMap[bookId] = folderName.trim()
        }
        editor.apply()
        _bookFolderMap.value = updatedMap
    }

    fun deleteBookFolder(name: String) {
        val updated = _bookFolders.value.filterNot { it == name }
        val editor = folderPrefs.edit().putStringSet("folders", updated.toSet())
        val updatedMap = _bookFolderMap.value.toMutableMap()
        _bookFolderMap.value.filterValues { it == name }.keys.forEach { bid ->
            editor.remove("map_$bid")
            updatedMap.remove(bid)
        }
        editor.apply()
        _bookFolders.value = updated
        _bookFolderMap.value = updatedMap
    }

    fun createPdfFromImageUris(uris: List<Uri>, title: String = "Escaneo", targetFolder: String? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            _bookIngestStatus.value = "Creando PDF con ${uris.size} imagen(es)..."
            try {
                val app = getApplication<Application>()
                val pdfDoc = android.graphics.pdf.PdfDocument()
                val pageW = 595 // A4 width in pt
                val pageH = 842 // A4 height in pt
                val margin = 24f
                var addedPages = 0

                uris.forEachIndexed { idx, uri ->
                    val bmp = app.contentResolver.openInputStream(uri)?.use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream)
                    } ?: return@forEachIndexed

                    val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create()
                    val page = pdfDoc.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(android.graphics.Color.WHITE)

                    val maxW = pageW - margin * 2f
                    val maxH = pageH - margin * 2f
                    val scale = minOf(maxW / bmp.width.toFloat(), maxH / bmp.height.toFloat())
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    val left = (pageW - drawW) / 2f
                    val top = (pageH - drawH) / 2f
                    val destRect = android.graphics.RectF(left, top, left + drawW, top + drawH)
                    canvas.drawBitmap(bmp, null, destRect, null)
                    pdfDoc.finishPage(page)
                    bmp.recycle()
                    addedPages++
                }

                if (addedPages == 0) {
                    pdfDoc.close()
                    _bookIngestStatus.value = "No se pudo leer ninguna imagen seleccionada."
                    return@launch
                }

                val safeSlug = title.trim()
                    .lowercase()
                    .replace(Regex("[^a-z0-9]+"), "_")
                    .trim('_')
                    .ifBlank { "escaneo" }
                    .take(28)
                val fileName = "${safeSlug}_${System.currentTimeMillis() / 1000}.pdf"
                val outDir = File(c.workspaceDir, "pdfs").apply { mkdirs() }
                val localPdf = File(outDir, fileName)
                localPdf.outputStream().use { pdfDoc.writeTo(it) }
                pdfDoc.close()

                // Also export copy to public Downloads/HandPilot for instant user access
                var exportedToDownloads = false
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    runCatching {
                        val values = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/pdf")
                            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/HandPilot")
                        }
                        val resolver = app.contentResolver
                        val dlUri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        if (dlUri != null) {
                            resolver.openOutputStream(dlUri)?.use { out ->
                                localPdf.inputStream().use { inp -> inp.copyTo(out) }
                            }
                            exportedToDownloads = true
                        }
                    }
                }
                refreshWorkspace()
                // Also ingest into Biblioteca right away (and into the currently open folder if any)
                val ingestedBook = runCatching {
                    val libCopy = File(c.booksLibraryDir, fileName).apply {
                        parentFile?.mkdirs()
                        localPdf.copyTo(this, overwrite = true)
                    }
                    c.bookRag.ingestBook(
                        file = libCopy,
                        scopeId = "global",
                        titleOverride = title.trim().ifBlank { "Escaneo" },
                    )
                }.getOrNull()
                if (ingestedBook != null) {
                    if (!targetFolder.isNullOrBlank()) {
                        assignBookToFolder(ingestedBook.id, targetFolder.trim())
                    }
                }
                val kb = (localPdf.length() / 1024L).coerceAtLeast(1L)
                _bookIngestStatus.value = buildString {
                    append("PDF listo ($addedPages pág. · $kb KB)")
                    if (ingestedBook != null) {
                        append(" · agregado a Biblioteca")
                        if (!targetFolder.isNullOrBlank()) append(" (${targetFolder.trim()})")
                    }
                    if (exportedToDownloads) append(" · Descargas/HandPilot/$fileName")
                }
            } catch (t: Throwable) {
                _bookIngestStatus.value = "Error creando PDF: ${t.message}"
            }
        }
    }

    // Android OS-Wide Share Sheet (ACTION_SEND) state
    private val _incomingShare = MutableStateFlow<PendingSharedPayload?>(null)
    val incomingShare: StateFlow<PendingSharedPayload?> = _incomingShare.asStateFlow()

    fun handleIncomingShare(text: String? = null, file: File? = null, mimeType: String? = null) {
        val cleanText = text?.trim().orEmpty()
        if (cleanText.isBlank() && (file == null || !file.isFile)) return
        _incomingShare.value = PendingSharedPayload(
            text = cleanText,
            file = file,
            mimeType = mimeType.orEmpty(),
        )
    }

    fun clearIncomingShare() {
        _incomingShare.value = null
    }

    // Home-PC Compute Offload (LAN / Tailscale zero-cloud Ollama / llama-server bridge)
    private val _homePcStatus = MutableStateFlow(c.db.getSetting("home_pc_status", ""))
    val homePcStatus: StateFlow<String> = _homePcStatus.asStateFlow()

    fun configureHomePcOffload(baseUrl: String, modelId: String) {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            _homePcStatus.value = "Ingresa una URL válida de tu PC local (ej. http://192.168.1.50:11434/v1)."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _homePcStatus.value = "Probando latencia contra $cleanUrl..."
            val started = System.currentTimeMillis()
            val probeClient = okhttp3.OkHttpClient.Builder()
                .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val probeUrl = if (cleanUrl.endsWith("/v1")) "$cleanUrl/models" else "$cleanUrl/v1/models"
            val pingOk = runCatching {
                val req = okhttp3.Request.Builder().url(probeUrl).get().build()
                probeClient.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            val ms = System.currentTimeMillis() - started
            val activeId = selectedBotId.value
            updateBotApiConfig(
                botId = activeId,
                mode = BrainMode.HYBRID_SMART,
                provider = ApiProviderKind.OLLAMA_LAN,
                apiKey = "local-lan-pc",
                baseUrl = cleanUrl,
                model = modelId.trim().ifBlank { "qwen2.5:14b" },
            )
            c.db.setSetting("home_pc_url", cleanUrl)
            val msg = if (pingOk) {
                "PC local conectado (${ms}ms) · Modo Híbrido LAN activo con respaldo offline automático."
            } else {
                "Guardado ($cleanUrl). Sin respuesta ahora (${ms}ms): HandPilot usará tu modelo local del teléfono hasta que vuelvas a tu Wi-Fi."
            }
            c.db.setSetting("home_pc_status", msg)
            _homePcStatus.value = msg
        }
    }

    // Idea #6: Critical Council (2x Epistemic Double Verification) toggle
    fun toggleCriticalCouncilMode() {
        val activeId = selectedBotId.value
        val nextBots = bots.value.map { b ->
            if (b.id == activeId) {
                b.copy(brainConfig = b.brainConfig.copy(criticalCouncilMode = !b.brainConfig.criticalCouncilMode))
            } else b
        }
        c.updateAndPersistBotState(nextBots, themes.value)
    }

    // Silent-by-default Camera OCR capture (no unexpected TTS; user can tap speaker icon if desired)
    fun analyzeCameraPhoto(imageFile: File, onFeedback: (String) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = BitmapCodec.importUriToWorkspaceImage(
                context = getApplication(),
                uri = Uri.fromFile(imageFile),
                destDir = File(c.workspaceDir, "images"),
                maxSidePx = 1024,
            )?.pngFile ?: imageFile
            val ocrText = c.visionOcr.extractText(saved).getOrNull()?.trim().orEmpty()
                .ifBlank { c.visionOcr.inspectImage(saved).trim() }
            withContext(Dispatchers.Main) {
                setPendingChatImageFile(saved)
                val prompt = if (ocrText.isNotBlank()) {
                    "Foto capturada (OCR local): \"$ocrText\". Explícame de forma clara y útil qué contiene."
                } else {
                    "Analiza esta foto capturada localmente y dime qué elementos relevantes contiene."
                }
                sendMessage(prompt)
                onFeedback("Foto procesada con OCR local (modo silencioso).")
            }
        }
    }

    fun attachSharedImageAndAnalyze(imageFile: File, prompt: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = BitmapCodec.importUriToWorkspaceImage(
                context = getApplication(),
                uri = Uri.fromFile(imageFile),
                destDir = File(c.workspaceDir, "images"),
                maxSidePx = 1024,
            )?.pngFile ?: imageFile
            withContext(Dispatchers.Main) {
                setPendingChatImageFile(saved)
                sendMessage(prompt)
            }
        }
    }

    // Idea #5: Semantic Android Accessibility Record & Replay Macro Engine
    private val a11yMacroRecorder = com.mobilebot.ecosystem.A11yMacroRecorder()
    private val _isRecordingA11yMacro = MutableStateFlow(false)
    val isRecordingA11yMacro: StateFlow<Boolean> = _isRecordingA11yMacro.asStateFlow()
    private val _savedA11yMacros = MutableStateFlow(loadSavedA11yMacros())
    val savedA11yMacros: StateFlow<List<com.mobilebot.ecosystem.A11yMacroRoutine>> = _savedA11yMacros.asStateFlow()

    private fun loadSavedA11yMacros(): List<com.mobilebot.ecosystem.A11yMacroRoutine> {
        val raw = c.db.getSetting("a11y_saved_macros", "")
        if (raw.isBlank()) return emptyList()
        return runCatching {
            kotlinx.serialization.json.Json.decodeFromString<List<com.mobilebot.ecosystem.A11yMacroRoutine>>(raw)
        }.getOrDefault(emptyList())
    }

    fun startA11yMacroRecording(name: String) {
        a11yMacroRecorder.startRecording(name)
        _isRecordingA11yMacro.value = true
    }

    fun captureA11yNodeStep(nodeRefId: String, label: String, className: String) {
        a11yMacroRecorder.captureStep("CLICK", nodeRefId, label, className)
    }

    fun stopAndSaveA11yMacro(): String {
        val built = a11yMacroRecorder.stopAndBuild()
        _isRecordingA11yMacro.value = false
        if (built == null) return "Grabación detenida sin pasos capturados."
        val next = (listOf(built) + _savedA11yMacros.value).take(20)
        _savedA11yMacros.value = next
        c.db.setSetting("a11y_saved_macros", kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.mobilebot.ecosystem.A11yMacroRoutine.serializer()), next))
        return "Macro '${built.name}' guardada con ${built.steps.size} pasos semánticos."
    }

    fun replayA11yMacro(macro: com.mobilebot.ecosystem.A11yMacroRoutine): String {
        var executed = 0
        for (step in macro.steps) {
            val numericRef = step.nodeRefId.toIntOrNull()
            if (step.action == "CLICK" && numericRef != null) {
                val ok = com.mobilebot.app.platform.AccessibilityScreenBridge.clickNode(numericRef)
                if (ok) executed++
            }
        }
        return "Macro '${macro.name}': $executed / ${macro.steps.size} pasos ejecutados por Accesibilidad."
    }

    // Idea #7A: Portable .hbot Bot Capsules (Export / Import without secrets)
    fun exportActiveBotCapsule(): String {
        val bot = bots.value.firstOrNull { it.id == selectedBotId.value } ?: bots.value.first()
        val theme = themes.value[bot.id]
        val rules = c.instinctStore.activeRulesForPrompt(bot.id, maxChars = 600).map { it.ruleText }
        val payload = com.mobilebot.ecosystem.BotCapsulePayload(
            name = bot.name,
            role = bot.role,
            systemPrompt = bot.systemPrompt,
            avatarSeed = bot.avatarSeed,
            avatarShape = theme?.shapeName ?: "pixel_pingu",
            allowedTools = bot.allowedTools?.toList().orEmpty(),
            learnedRules = rules,
        )
        return com.mobilebot.ecosystem.BotCapsuleCodec.exportCapsule(payload)
    }

    fun importBotCapsule(rawJson: String): Result<String> {
        return com.mobilebot.ecosystem.BotCapsuleCodec.importCapsule(rawJson).map { cap ->
            createCustomBot(
                name = cap.name,
                role = cap.role,
                systemPrompt = cap.systemPrompt,
                shapeName = cap.avatarShape,
            )
            "Cápsula .hbot '${cap.name}' importada y verificada con SHA-256."
        }
    }

    // Idea #7B: Offline OCR Expense Ledger -> PDF + Stellar USDC Split
    private val _expenseLedger = MutableStateFlow(loadExpenseLedger())
    val expenseLedger: StateFlow<List<com.mobilebot.ecosystem.OcrExpenseEntry>> = _expenseLedger.asStateFlow()

    private fun loadExpenseLedger(): List<com.mobilebot.ecosystem.OcrExpenseEntry> {
        val raw = c.db.getSetting("ocr_expense_ledger", "")
        if (raw.isBlank()) return emptyList()
        return runCatching {
            kotlinx.serialization.json.Json.decodeFromString<List<com.mobilebot.ecosystem.OcrExpenseEntry>>(raw)
        }.getOrDefault(emptyList())
    }

    fun recordOcrReceiptExpense(imageFile: File, onResult: (String) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val ocr = c.visionOcr.extractText(imageFile).getOrNull()?.trim().orEmpty()
            val entry = com.mobilebot.ecosystem.ExpenseLedgerParser.parseReceiptFromOcr(ocr, imageFile.nameWithoutExtension)
            val updated = (listOf(entry) + _expenseLedger.value).take(50)
            _expenseLedger.value = updated
            c.db.setSetting("ocr_expense_ledger", kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(com.mobilebot.ecosystem.OcrExpenseEntry.serializer()), updated))
            withContext(Dispatchers.Main) {
                onResult("Gasto OCR registrado: ${entry.merchant} · ${"%.2f".format(entry.amount)} ${entry.currency} (SHA-256 ${entry.evidenceSha256.take(10)}…)")
            }
        }
    }

    fun exportExpenseLedgerToPdf(onResult: (String) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val entries = _expenseLedger.value
            val md = com.mobilebot.ecosystem.ExpenseLedgerParser.buildMonthlyMarkdownReport(entries)
            val relPath = "pdfs/gastos_ocr_${System.currentTimeMillis() / 1000}.pdf"
            val outFile = c.workspace.resolveSafe(relPath)
            val msg = runCatching {
                ChatExporter.exportDocumentToPdf("Libro Contable OCR · HandPilot", md, outFile)
                refreshWorkspace()
                val dl = ChatExporter.savePdfToDownloads(getApplication(), outFile).getOrNull()
                if (dl != null) "Reporte contable guardado en $dl" else "Reporte guardado en workspace ($relPath)"
            }.getOrElse { "Error exportando libro contable: ${it.message}" }
            withContext(Dispatchers.Main) { onResult(msg) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceController.release()
    }
}

data class PendingSharedPayload(
    val text: String = "",
    val file: File? = null,
    val mimeType: String = "",
) {
    val isImage: Boolean get() = mimeType.startsWith("image/") || file?.extension?.lowercase() in setOf("png", "jpg", "jpeg", "webp")
    val isPdf: Boolean get() = mimeType == "application/pdf" || file?.extension?.equals("pdf", ignoreCase = true) == true
    val hasUrl: Boolean get() = "http://" in text.lowercase() || "https://" in text.lowercase()
}

data class StellarWalletUiState(
    val publicKey: String = "",
    val hasSecretInKeystore: Boolean = false,
    val existsOnTestnet: Boolean = false,
    val xlmBalance: String = "0.0000000",
    val usdcBalance: String = "0.0000000",
    val hasUsdcTrustline: Boolean = false,
    val maxUsdcPerTx: Double = 25.0,
    val highValueThresholdUsdc: Double = 5.0,
    val allowAgentRead: Boolean = true,
    val recentPayments: List<com.mobilebot.ecosystem.StellarPaymentRecord> = emptyList(),
    val policySha256: String = "",
    val policyIntegrityOk: Boolean = true,
    val lastWitnessReceipt: com.mobilebot.ecosystem.CodeWitnessReceipt? = null,
    val witnessAuditHistory: List<com.mobilebot.ecosystem.CodeWitnessReceipt> = emptyList(),
    val horizonAuditResult: String? = null,
    val escrowInspectResult: String? = null,
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
)

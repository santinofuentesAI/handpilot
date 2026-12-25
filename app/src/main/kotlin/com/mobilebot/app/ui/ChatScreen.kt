package com.mobilebot.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mobilebot.agent.AgentExecutionStep
import com.mobilebot.agent.BrainMode
import com.mobilebot.agent.ChatThreadSummary
import com.mobilebot.agent.ThreadMessage
import com.mobilebot.agent.WebSourceLink
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.app.platform.BiometricApprovalHelper
import com.mobilebot.app.voice.VoicePipelinePhase
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.ecosystem.IndexedBook
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelModality
import com.mobilebot.security.ApprovalResolution
import com.mobilebot.security.NetworkSafetyGuard
import com.mobilebot.security.PromptGuard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Pure-black OLED Chat workspace:
 * - Pitch-black #000000 canvas with the live Procedural Bot Avatar as the sole luminous focal point.
 * - Editorial full-bleed bot replies (no boxy SMS borders) + clean graphite user pills.
 * - Authentic 2-row floating composer with stark white send arrow, photo/PDF triggers, and mic.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    vm: MobileBotViewModel,
    onNavigateTab: (Int) -> Unit = {},
    onOpenModels: () -> Unit = { onNavigateTab(3) },
    onOpenSkills: () -> Unit = { onNavigateTab(3) },
    onOpenBlockchainMode: () -> Unit = {},
) {
    val bots by vm.bots.collectAsState()
    val themes by vm.themes.collectAsState()
    val selectedId by vm.selectedBotId.collectAsState()
    val messages by vm.messages.collectAsState()
    val visualStates by vm.c.agentOrchestrator.botVisualStates.collectAsState()
    val liveSteps by vm.c.agentOrchestrator.liveExecutionSteps.collectAsState()
    val liveStreamingText by vm.liveStreamingText.collectAsState()
    val lastTokensPerSec by vm.lastTokensPerSec.collectAsState()
    val installedIds by vm.installedModelIds.collectAsState()
    val customModels by vm.customModels.collectAsState()
    val botThreads by vm.botThreads.collectAsState()
    val activeThreadId by vm.activeThreadId.collectAsState()
    val pendingApprovals by vm.c.approvalBroker.pendingApprovals.collectAsState()
    val profile by vm.deviceProfile.collectAsState()
    val activeSlot by vm.c.slotOrchestrator.activeSlot.collectAsState()
    val busy by vm.isBusy.collectAsState()
    val busyBotId by vm.busyBotId.collectAsState()
    val pendingImage by vm.pendingChatImage.collectAsState()
    val activeChatDocument by vm.activeChatDocument.collectAsState()
    val interruptedCheckpoints by vm.interruptedCheckpoints.collectAsState()
    val incomingShare by vm.incomingShare.collectAsState()
    val morningPulse by vm.morningPulse.collectAsState()
    val latestActionSnapshot by vm.latestActionSnapshot.collectAsState()
    val screenCopilot by vm.screenCopilotSnapshot.collectAsState()
    val screenCopilotStatus by vm.screenCopilotStatus.collectAsState()
    var interactiveHtmlArtifact by remember { mutableStateOf<String?>(null) }
    val voiceTelemetry by vm.voiceController.telemetry.collectAsState()
    val isChatVoiceActive = voiceTelemetry.phase == VoicePipelinePhase.LISTENING ||
        voiceTelemetry.phase == VoicePipelinePhase.SPEECH_ACTIVE ||
        voiceTelemetry.phase == VoicePipelinePhase.TRANSCRIBING
    val isBotSpeaking = voiceTelemetry.phase == VoicePipelinePhase.SPEAKING

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) vm.attachChatGalleryImage(uri)
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) vm.importDocumentIntoChat(uri)
    }

    val launchDocumentPicker = {
        documentPicker.launch(
            arrayOf("application/pdf", "application/epub+zip", "text/plain", "text/markdown", "*/*")
        )
    }

    val systemSpeechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty().trim()
            if (spoken.isNotBlank()) {
                vm.voiceController.applyExternalTranscript(spoken, autoSendToChat = true)
            }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.triggerVoiceDictation()
    }

    var input by remember { mutableStateOf("") }
    var showTechDetails by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var chatSearchQuery by remember { mutableStateOf("") }
    var editingUserMsg by remember { mutableStateOf<ThreadMessage?>(null) }
    var threadPendingDelete by remember { mutableStateOf<ChatThreadSummary?>(null) }
    var showCreateBotDialog by remember { mutableStateOf(false) }
    var confirmClearChat by remember { mutableStateOf(false) }
    var confirmDeleteAllThreads by remember { mutableStateOf(false) }
    var previewImageFile by remember { mutableStateOf<File?>(null) }
    var viewerBook by remember { mutableStateOf<IndexedBook?>(null) }
    var safePreviewSource by remember { mutableStateOf<WebSourceLink?>(null) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(actionFeedback) {
        if (actionFeedback != null) {
            delay(3500L)
            actionFeedback = null
        }
    }
    val chatCtx = LocalContext.current
    // Silent Camera OCR launcher (no unexpected auto-TTS)
    val cameraCopilotLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview(),
    ) { bitmap ->
        if (bitmap != null) {
            runCatching {
                val f = File(chatCtx.cacheDir, "copilot_cam_${System.currentTimeMillis()}.png")
                f.outputStream().use { out -> bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 92, out) }
                vm.analyzeCameraPhoto(f) { msg -> actionFeedback = msg }
            }.onFailure { err ->
                actionFeedback = "No se pudo capturar cámara: ${err.message}"
            }
        }
    }
    val openAttachmentDoc: (File) -> Unit = { file ->
        val viewableExts = setOf("pdf", "md", "txt", "json", "csv", "log", "html", "js", "kt", "py")
        when {
            !file.exists() -> actionFeedback = "Archivo no encontrado: ${file.name}"
            file.extension.lowercase() in viewableExts -> {
                viewerBook = IndexedBook(
                    id = "att_${file.absolutePath.hashCode()}",
                    title = file.nameWithoutExtension.ifBlank { file.name },
                    filePath = file.absolutePath,
                    format = file.extension.uppercase().ifBlank { "TXT" },
                    totalPages = 1,
                    chunkCount = 0,
                )
            }
            else -> actionFeedback = "Guardado: ${file.name} (ver en Ajustes → Más → Terminal → Archivos)"
        }
    }

    val installedTextModels = remember(installedIds, customModels) {
        (ModelCatalog.defaultModels + customModels).filter {
            it.modality == ModelModality.TEXT_LLM && (it.isBundledStarter || it.id in installedIds)
        }
    }

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    LaunchedEffect(actionFeedback) {
        if (actionFeedback != null) {
            delay(2600)
            actionFeedback = null
        }
    }

    val selectedBot = bots.firstOrNull { it.id == selectedId } ?: bots.first()
    val selectedTheme = themes[selectedBot.id] ?: BotAvatarTheme()
    val selectedVisualState = visualStates[selectedBot.id] ?: "idle"
    val isCurrentBotBusy = busy && (busyBotId == null || busyBotId == selectedBot.id)
    val botCheckpoints = interruptedCheckpoints.filter { it.botId == selectedBot.id }
    val modeBadge = when {
        selectedBot.brainConfig.mode == BrainMode.LOCAL_ONLY -> "Offline"
        selectedBot.brainConfig.apiKey.isNotBlank() -> "Híbrido"
        else -> "Local"
    }

    if (showCreateBotDialog) {
        CreateBotDialog(
            avatarConfig = vm.c.avatarConfig,
            onDismiss = { showCreateBotDialog = false },
            onCreate = { name, role, prompt, accent, shape, glow ->
                vm.createCustomBot(
                    name = name,
                    role = role,
                    systemPrompt = prompt,
                    accentArgb = accent,
                    shapeName = shape,
                    glowConfig = glow,
                )
                showCreateBotDialog = false
            },
        )
    }

    if (confirmClearChat) {
        MbConfirmDialog(
            title = "Eliminar chat actual",
            message = "¿Borrar esta conversación de ${selectedBot.name} de tu historial y empezar una nueva?",
            confirmText = "Borrar chat",
            onConfirm = {
                vm.deleteChatThreadById(activeThreadId)
                actionFeedback = "Conversación eliminada"
            },
            onDismiss = { confirmClearChat = false },
        )
    }

    if (confirmDeleteAllThreads) {
        MbConfirmDialog(
            title = "Borrar todos los chats",
            message = "¿Eliminar todas las conversaciones guardadas de ${selectedBot.name}? Esta acción no se puede deshacer.",
            confirmText = "Borrar todo",
            onConfirm = {
                vm.deleteAllChatThreadsForCurrentBot()
                actionFeedback = "Historial de chats borrado"
            },
            onDismiss = { confirmDeleteAllThreads = false },
        )
    }

    previewImageFile?.let { imgFile ->
        MbImagePreviewDialog(
            file = imgFile,
            onDismiss = { previewImageFile = null },
            onSaveToGallery = {
                vm.saveImageToDeviceGallery(imgFile)
                actionFeedback = "Guardada en Pictures/MobileBot"
            },
            onScanToPdf = {
                vm.scanPhotoToPdf(imgFile) { status -> actionFeedback = status }
            },
            onDelete = {
                vm.deleteGeneratedImage(imgFile)
                actionFeedback = "Imagen eliminada"
            },
        )
    }

    viewerBook?.let { doc ->
        PdfViewerDialog(
            book = doc,
            initialPageZeroBased = 0,
            onSearchInBook = { query -> vm.searchInsideBook(doc.id, query) },
            onDismiss = { viewerBook = null },
        )
    }

    safePreviewSource?.let { source ->
        SafeWebPreviewDialog(
            source = source,
            onDismiss = { safePreviewSource = null },
        )
    }

    interactiveHtmlArtifact?.let { htmlSource ->
        InteractiveArtifactDialog(
            htmlSource = htmlSource,
            onDismiss = { interactiveHtmlArtifact = null },
        )
    }

    editingUserMsg?.let { userMsg ->
        EditUserPromptDialog(
            initialText = userMsg.content,
            onDismiss = { editingUserMsg = null },
            onConfirm = { newText ->
                editingUserMsg = null
                vm.editAndResendUserMessage(userMsg.id, newText)
            },
        )
    }

    threadPendingDelete?.let { thr ->
        MbConfirmDialog(
            title = "Eliminar conversación",
            message = "¿Borrar el chat '${thr.title}' de ${selectedBot.name}? Tus otras conversaciones seguirán guardadas.",
            confirmText = "Eliminar",
            onConfirm = {
                vm.deleteChatThreadById(thr.threadId)
                actionFeedback = "Conversación eliminada"
            },
            onDismiss = { threadPendingDelete = null },
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF09090B),
                modifier = Modifier.width(296.dp).fillMaxHeight(),
            ) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Mis Bots",
                            fontSize = 20.sp,
                            letterSpacing = (-0.4).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MbColors.SurfaceSoft)
                                .border(0.5.dp, MbColors.Border, RoundedCornerShape(999.dp))
                                .mbClickable(pressedScale = 0.94f) {
                                    showCreateBotDialog = true
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp))
                            Text("Nuevo bot", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)

                    LazyColumn(modifier = Modifier.weight(0.48f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(bots, key = { it.id }) { bot ->
                            val bTheme = themes[bot.id] ?: BotAvatarTheme()
                            val isSelected = bot.id == selectedBot.id
                            val st = visualStates[bot.id] ?: "idle"
                            val botMsgCount = remember(bot.id, messages.size, selectedId, botThreads.size) {
                                vm.botConversationMessageCount(bot.id)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSelected) MbColors.SurfaceSoft else Color.Transparent)
                                    .mbClickable(pressedScale = 0.98f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        vm.selectBot(bot.id)
                                        scope.launch { drawerState.close() }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                ProceduralAvatar(
                                    config = vm.c.avatarConfig,
                                    state = st,
                                    theme = bTheme,
                                    seed = bot.avatarSeed,
                                    size = 32.dp,
                                    maxFps = 24,
                                    raySamples = 96,
                                    includeHalo = false,
                                    interactive = false,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        bot.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MbColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        bot.role,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MbColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (botMsgCount > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MbColors.SurfaceElevated,
                                        border = BorderStroke(0.5.dp, MbColors.Border),
                                    ) {
                                        Text(
                                            "$botMsgCount",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MbColors.TextSecondary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                                if (isSelected) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(MbColors.PureWhite))
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)

                    // Multi-Thread Chat History for the Active Bot (ChatGPT/Claude pattern)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Chats de ${selectedBot.name}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextSecondary,
                        )
                        if (botThreads.size > 1 || messages.size > 1) {
                            Text(
                                "Borrar todos",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MbColors.Danger,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .mbClickable(pressedScale = 0.94f) { confirmDeleteAllThreads = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MbColors.PureWhite)
                            .mbClickable(pressedScale = 0.97f) {
                                val created = vm.createNewChatThread()
                                actionFeedback = if (created) "Nueva conversación iniciada" else "Chat listo para empezar"
                                scope.launch { drawerState.close() }
                            },
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("Nueva conversación", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.PureBlack)
                    }

                    LazyColumn(modifier = Modifier.weight(0.52f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(botThreads, key = { it.threadId }) { thr ->
                            val activeThr = thr.threadId == activeThreadId
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (activeThr) MbColors.SurfaceElevated else Color.Transparent)
                                    .border(
                                        width = if (activeThr) 0.75.dp else 0.dp,
                                        color = if (activeThr) MbColors.Border else Color.Transparent,
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .mbClickable(pressedScale = 0.98f) {
                                            vm.selectChatThread(thr.threadId)
                                            scope.launch { drawerState.close() }
                                        }
                                        .padding(vertical = 7.dp),
                                ) {
                                    Text(
                                        thr.title,
                                        fontSize = 14.sp,
                                        fontWeight = if (activeThr) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (activeThr) MbColors.TextPrimary else MbColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        if (thr.messageCount > 0) "${thr.messageCount} mensajes" else "Chat vacío",
                                        fontSize = 11.5.sp,
                                        color = MbColors.TextMuted,
                                    )
                                }
                                IconButton(
                                    onClick = { threadPendingDelete = thr },
                                    modifier = Modifier.size(44.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Delete,
                                        contentDescription = "Borrar conversación",
                                        tint = MbColors.TextSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)

                    if (messages.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            MbSecondaryButton(
                                text = "Exportar PDF",
                                leadingIcon = {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp))
                                },
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    vm.exportCurrentChatToPdf { res ->
                                        res.fold(
                                            onSuccess = { pdfFile ->
                                                actionFeedback = "PDF guardado: exports/${pdfFile.name}"
                                                viewerBook = IndexedBook(
                                                    id = "export_${pdfFile.name}",
                                                    title = pdfFile.nameWithoutExtension,
                                                    filePath = pdfFile.absolutePath,
                                                    format = "PDF",
                                                    totalPages = 1,
                                                    chunkCount = 0,
                                                )
                                            },
                                            onFailure = { err ->
                                                actionFeedback = "Error exportando PDF: ${err.message}"
                                            },
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            MbSecondaryButton(
                                text = "Exportar MD",
                                leadingIcon = {
                                    Icon(Icons.Outlined.Share, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp))
                                },
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    vm.exportCurrentChatToMarkdown { res ->
                                        res.fold(
                                            onSuccess = { mdFile ->
                                                actionFeedback = "Guardado en exports/${mdFile.name}"
                                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "text/plain"
                                                    putExtra(Intent.EXTRA_SUBJECT, mdFile.nameWithoutExtension)
                                                    putExtra(Intent.EXTRA_TEXT, runCatching { mdFile.readText() }.getOrDefault(""))
                                                }
                                                runCatching { context.startActivity(Intent.createChooser(sendIntent, "Compartir conversación")) }
                                            },
                                            onFailure = { err ->
                                                actionFeedback = "Error exportando MD: ${err.message}"
                                            },
                                        )
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    MbPrimaryButton(
                        text = "Crear mi propio bot",
                        onClick = {
                            scope.launch { drawerState.close() }
                            showCreateBotDialog = true
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(18.dp))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MbSecondaryButton(
                        text = "Mis Skills y Guidelines",
                        onClick = {
                            scope.launch { drawerState.close() }
                            onOpenSkills()
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MbSecondaryButton(
                        text = "Editar bots y modelos",
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateTab(3)
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MbSecondaryButton(
                        text = "Ver introducción",
                        onClick = {
                            scope.launch { drawerState.close() }
                            vm.replayOnboarding()
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.PlayCircleOutline, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MbColors.Bg)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            // Minimalist Top Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                    Icon(Icons.Rounded.Menu, contentDescription = "Bots", tint = MbColors.TextPrimary, modifier = Modifier.size(24.dp))
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(MbColors.Surface)
                            .border(0.75.dp, MbColors.BorderSubtle, RoundedCornerShape(999.dp))
                            .mbClickable(pressedScale = 0.97f) { showTechDetails = !showTechDetails }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        ProceduralAvatar(
                            config = vm.c.avatarConfig,
                            state = selectedVisualState,
                            theme = selectedTheme,
                            seed = selectedBot.avatarSeed,
                            size = 24.dp,
                            maxFps = 24,
                            raySamples = 96,
                            includeHalo = false,
                            interactive = false,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            selectedBot.name,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        Spacer(Modifier.width(7.dp))
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isCurrentBotBusy) Color(selectedTheme.accentArgb) else MbColors.Success)
                        )
                    }
                }
                if (messages.size > 1) {
                    IconButton(onClick = {
                        showSearchBar = !showSearchBar
                        if (!showSearchBar) chatSearchQuery = ""
                    }) {
                        Icon(
                            if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Buscar en el chat",
                            tint = if (showSearchBar) MbColors.PureWhite else MbColors.TextSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    IconButton(onClick = { confirmClearChat = true }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "Borrar chat actual",
                            tint = MbColors.TextSecondary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MbColors.SurfaceElevated)
                        .border(0.75.dp, MbColors.BorderSubtle, RoundedCornerShape(999.dp))
                        .mbClickable(pressedScale = 0.94f) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.captureScreenForCopilot()
                        }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                ) {
                    Icon(
                        Icons.Rounded.PhoneAndroid,
                        contentDescription = "Copiloto de Pantalla",
                        tint = MbColors.PureWhite,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        "Pantalla",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MbColors.PureWhite,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF0C1A13))
                        .border(0.9.dp, Color(0xFF9DFF8A).copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                        .mbClickable(pressedScale = 0.94f) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenBlockchainMode()
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    Icon(
                        Icons.Rounded.AccountBalanceWallet,
                        contentDescription = "Modo Blockchain",
                        tint = Color(0xFF9DFF8A),
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        "Chain",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF9DFF8A),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MbColors.SurfaceElevated)
                        .border(0.75.dp, MbColors.BorderSubtle, RoundedCornerShape(999.dp))
                        .mbClickable(pressedScale = 0.95f) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val created = vm.createNewChatThread()
                            actionFeedback = if (created) "Nueva conversación iniciada" else "Ya estás en un chat nuevo"
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, tint = MbColors.PureWhite, modifier = Modifier.size(16.dp))
                    Text("Nuevo", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = MbColors.PureWhite)
                }
            }

            // HandPilot v0.1.18: Copiloto de Pantalla en 1 Toque ("Leer Pantalla Actual")
            if (screenCopilot != null || screenCopilotStatus != null) {
                var manualScreenDraft by remember { mutableStateOf("") }
                val snap = screenCopilot
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    borderColor = if (snap?.isHighPhishingRisk == true) MbColors.Danger.copy(alpha = 0.65f) else MbColors.Border,
                    cornerRadius = 16.dp,
                    contentPadding = 12.dp,
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (snap?.isHighPhishingRisk == true) "⚠ Copiloto · Alerta Phishing" else "Copiloto de Pantalla",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (snap?.isHighPhishingRisk == true) MbColors.Danger else MbColors.PureWhite,
                        )
                        Text(
                            "Cerrar",
                            fontSize = 12.sp,
                            color = MbColors.TextMuted,
                            modifier = Modifier.mbClickable { vm.clearScreenCopilot() },
                        )
                    }
                    screenCopilotStatus?.let { status ->
                        Text(status, fontSize = 12.sp, color = MbColors.TextSecondary)
                    }
                    if (snap == null || snap.capturedText.isBlank()) {
                        MbTextField(
                            value = manualScreenDraft,
                            onValueChange = { manualScreenDraft = it },
                            placeholder = "O pega texto/mensaje capturado para analizar estafas, traducir o resumir...",
                            singleLine = false,
                            minLines = 2,
                            maxLines = 4,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MbPrimaryButton(
                                text = "Analizar Texto",
                                enabled = manualScreenDraft.isNotBlank(),
                                onClick = {
                                    vm.analyzeCustomScreenText(manualScreenDraft)
                                    manualScreenDraft = ""
                                },
                                modifier = Modifier.weight(1f),
                            )
                            MbSecondaryButton(
                                text = "Reintentar A11y",
                                onClick = { vm.captureScreenForCopilot() },
                            )
                        }
                    } else {
                        Text(
                            snap.capturedText.take(220),
                            fontSize = 12.sp,
                            color = MbColors.TextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (snap.riskFlags.isNotEmpty()) {
                            snap.riskFlags.take(2).forEach { rf ->
                                Text("• $rf", fontSize = 11.5.sp, color = MbColors.Danger)
                            }
                        }
                        if (snap.stellarAddresses.isNotEmpty() || snap.detectedUsdcAmount != null) {
                            Text(
                                "Detectado Chain: ${snap.stellarAddresses.firstOrNull()?.take(10) ?: "sin G..."} · ${snap.detectedUsdcAmount ?: 1.0} USDC",
                                fontSize = 11.5.sp,
                                color = MbColors.Success,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            MbPillChip(
                                text = "Resumir",
                                onClick = { vm.runScreenCopilotAction(com.mobilebot.ecosystem.ScreenCopilotAction.SUMMARIZE) },
                            )
                            MbPillChip(
                                text = "Traducir ES",
                                onClick = { vm.runScreenCopilotAction(com.mobilebot.ecosystem.ScreenCopilotAction.TRANSLATE_ES) },
                            )
                            MbPillChip(
                                text = "Estafa / Phishing",
                                onClick = { vm.runScreenCopilotAction(com.mobilebot.ecosystem.ScreenCopilotAction.PHISHING_AUDIT) },
                            )
                            MbPillChip(
                                text = "Cobro → Chain",
                                onClick = {
                                    vm.runScreenCopilotAction(com.mobilebot.ecosystem.ScreenCopilotAction.SEND_TO_BLOCKCHAIN)
                                    onOpenBlockchainMode()
                                },
                            )
                        }
                    }
                }
            }

            // HandPilot v0.1.17: Dismissible Pulso Matutino card (Zero-Write Read-Only Digest)
            latestActionSnapshot?.let { snap ->
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    borderColor = MbColors.Border,
                    cornerRadius = 14.dp,
                    contentPadding = 12.dp,
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            snap.label,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MbColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "Deshacer",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.Success,
                                modifier = Modifier.mbClickable {
                                    actionFeedback = vm.undoLatestFileAction()
                                },
                            )
                            Text(
                                "Cerrar",
                                fontSize = 12.sp,
                                color = MbColors.TextMuted,
                                modifier = Modifier.mbClickable { vm.dismissActionSnapshot() },
                            )
                        }
                    }
                }
            }

            morningPulse?.takeIf { it.executedSafely }?.let { pulse ->
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    borderColor = MbColors.Success.copy(alpha = 0.45f),
                    cornerRadius = 16.dp,
                    contentPadding = 12.dp,
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            pulse.headline,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.PureWhite,
                        )
                        Text(
                            "Ocultar",
                            fontSize = 12.sp,
                            color = MbColors.TextMuted,
                            modifier = Modifier.mbClickable { vm.dismissMorningPulse() },
                        )
                    }
                    pulse.bullets.take(4).forEach { line ->
                        Text(
                            "• $line",
                            fontSize = 12.sp,
                            color = MbColors.TextSecondary,
                        )
                    }
                }
            }

            // OS-Wide Android Share Sheet banner (ACTION_SEND from WhatsApp, Chrome, Gallery, Files)
            incomingShare?.let { shared ->
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    borderColor = MbColors.Success.copy(alpha = 0.55f),
                    cornerRadius = 16.dp,
                    contentPadding = 12.dp,
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Compartido con HandPilot",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.PureWhite,
                        )
                        Text(
                            "Cerrar",
                            fontSize = 12.sp,
                            color = MbColors.TextMuted,
                            modifier = Modifier.mbClickable { vm.clearIncomingShare() },
                        )
                    }
                    val previewDesc = when {
                        shared.file != null -> "${shared.file.name} (${(shared.file.length() / 1024L).coerceAtLeast(1L)} KB)"
                        else -> shared.text.take(120)
                    }
                    Text(
                        previewDesc,
                        fontSize = 12.sp,
                        color = MbColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (shared.isImage && shared.file != null) {
                            MbPillChip(
                                text = "OCR → PDF en Descargas",
                                onClick = {
                                    vm.scanPhotoToPdf(shared.file) { status -> actionFeedback = status }
                                    vm.clearIncomingShare()
                                },
                            )
                            MbPillChip(
                                text = "Registrar gasto OCR",
                                onClick = {
                                    vm.recordOcrReceiptExpense(shared.file) { status -> actionFeedback = status }
                                    vm.clearIncomingShare()
                                },
                            )
                            MbPillChip(
                                text = "Analizar imagen",
                                onClick = {
                                    vm.attachSharedImageAndAnalyze(shared.file, "Analiza esta imagen y extrae sus datos importantes.")
                                    vm.clearIncomingShare()
                                },
                            )
                        } else if (shared.isPdf && shared.file != null) {
                            MbPillChip(
                                text = "Indexar y resumir PDF",
                                onClick = {
                                    vm.importDocumentIntoChat(Uri.fromFile(shared.file))
                                    vm.sendMessage("Resume los puntos clave de este PDF.")
                                    vm.clearIncomingShare()
                                },
                            )
                        } else {
                            if (shared.hasUrl) {
                                MbPillChip(
                                    text = "Auditar phishing",
                                    onClick = {
                                        vm.sendMessage("Analiza si este enlace es seguro antes de abrirlo: ${shared.text}")
                                        vm.clearIncomingShare()
                                    },
                                )
                            }
                            MbPillChip(
                                text = "Resumir",
                                onClick = {
                                    vm.sendMessage("Resume esto de forma clara y verificada: ${shared.text}")
                                    vm.clearIncomingShare()
                                },
                            )
                            MbPillChip(
                                text = "Verificar datos",
                                onClick = {
                                    vm.sendMessage("Verifica si esta información es real o contiene errores: ${shared.text}")
                                    vm.clearIncomingShare()
                                },
                            )
                        }
                    }
                }
            }

            // Quick Mid-Chat Model Switcher + RAM / Speed Panel (PocketPal / ChatGPT mobile pattern)
            AnimatedVisibility(
                visible = showTechDetails,
                enter = expandVertically(tween(180)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(150)) + fadeOut(tween(120)),
            ) {
                val speedText = if (lastTokensPerSec > 0.5) " · ${"%.1f".format(lastTokensPerSec)} tok/s" else ""
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    cornerRadius = 16.dp,
                    contentPadding = 12.dp,
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "$modeBadge · ${profile.memory.availableRamMb} MB libres$speedText",
                            fontSize = 11.5.sp,
                            color = MbColors.TextSecondary,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MbPillChip(
                            text = if (selectedBot.brainConfig.criticalCouncilMode) "Consejo Crítico 2x: ON ✓" else "Consejo Crítico 2x: OFF",
                            onClick = {
                                vm.toggleCriticalCouncilMode()
                                actionFeedback = if (!selectedBot.brainConfig.criticalCouncilMode) {
                                    "Consejo Crítico activado (doble verificación epistémica)"
                                } else {
                                    "Consejo Crítico desactivado"
                                }
                            },
                        )
                        MbPillChip(
                            text = "Cámara OCR",
                            onClick = { cameraCopilotLauncher.launch(null) },
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (activeSlot.slotType.name != "NONE") {
                            Text(
                                "Liberar RAM",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.Warning,
                                modifier = Modifier.mbClickable {
                                    vm.unloadActiveLocalModel()
                                    actionFeedback = "Memoria RAM liberada"
                                },
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(installedTextModels, key = { it.id }) { spec ->
                            val isSelectedModel = selectedBot.brainConfig.localModelId == spec.id
                            MbPillChip(
                                text = spec.displayName.substringBefore(" (").replace(" ✓", ""),
                                selected = isSelectedModel,
                                onClick = {
                                    vm.activateModelForCurrentBot(spec)
                                    actionFeedback = "Modelo activo: ${spec.displayName.substringBefore(" (")}"
                                    showTechDetails = false
                                },
                            )
                        }
                        item {
                            MbPillChip(
                                text = "Descargar más",
                                leadingIcon = {
                                    Icon(Icons.Rounded.Download, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp))
                                },
                                onClick = {
                                    showTechDetails = false
                                    onOpenModels()
                                },
                            )
                        }
                    }
                }
            }

            // Inline In-Chat Search Bar
            AnimatedVisibility(
                visible = showSearchBar && messages.size > 1,
                enter = expandVertically(tween(180)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(150)) + fadeOut(tween(120)),
            ) {
                val matchCount = remember(messages, chatSearchQuery) {
                    val q = chatSearchQuery.trim()
                    if (q.isBlank()) messages.size
                    else messages.count { it.content.contains(q, ignoreCase = true) }
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                ) {
                    MbTextField(
                        value = chatSearchQuery,
                        onValueChange = { chatSearchQuery = it },
                        placeholder = "Buscar en esta conversación...",
                    )
                    if (chatSearchQuery.isNotBlank()) {
                        Text(
                            if (matchCount == 1) "1 mensaje encontrado" else "$matchCount mensajes encontrados",
                            fontSize = 11.5.sp,
                            color = MbColors.TextSecondary,
                        )
                    }
                }
            }

            // Interrupted Turn Recovery Banner (scoped to the active bot's own chat)
            for (cp in botCheckpoints) {
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    cornerRadius = 16.dp,
                    contentPadding = 12.dp,
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    Text("Conversación pausada (${cp.botId})", fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary, fontSize = 13.sp)
                    Text(cp.pendingUserPrompt.take(120), style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MbPrimaryButton(text = "Continuar", onClick = { vm.resumeCheckpoint(cp) })
                        MbSecondaryButton(text = "Descartar", onClick = { vm.dismissCheckpoint(cp.threadId) })
                    }
                }
            }

            // Human-in-the-Loop Security Approval Card (Biometric + SHA-256 argument binding + Cage guardrails)
            val biometricAvailable = remember { BiometricApprovalHelper.isBiometricGateAvailable(context) }
            for (req in pendingApprovals) {
                val fullHash = remember(req.id, req.argumentsPreview) { req.argsSha256() }
                val argHash = remember(fullHash) { fullHash.take(12) }
                val canRemember = remember(req.category, req.taint) {
                    vm.c.policyEngine.canRememberApproval(req.category, req.taint)
                }
                val isUntrustedOrigin = remember(req.taint) { PromptGuard.isUntrusted(req.taint) }
                MbCard(
                    containerColor = Color(0xFF1A1012),
                    borderColor = MbColors.Danger.copy(alpha = 0.45f),
                    cornerRadius = 18.dp,
                    contentPadding = 14.dp,
                    modifier = Modifier.padding(vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${req.botName} solicita permiso", fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        MbBadge(
                            text = if (biometricAvailable) "Huella · #$argHash" else "#$argHash",
                            color = MbColors.Warning,
                        )
                    }
                    if (isUntrustedOrigin) {
                        MbBadge(
                            text = "Origen externo (${req.taint.name}) · verifica antes de aprobar",
                            color = MbColors.Danger,
                        )
                    }
                    Text("${req.summary} (${req.toolName})", style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
                    Text(req.argumentsPreview.take(140), style = MaterialTheme.typography.labelSmall, color = MbColors.TextMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MbPrimaryButton(
                            text = if (biometricAvailable) "Autorizar (Huella)" else "Permitir 1x",
                            onClick = {
                                BiometricApprovalHelper.authenticateForApproval(
                                    context = context,
                                    request = req,
                                    onApproved = { usedBio ->
                                        vm.resolveApproval(
                                            requestId = req.id,
                                            resolution = ApprovalResolution.APPROVED_ONCE,
                                            biometricVerified = usedBio,
                                            expectedArgHash = fullHash,
                                        )
                                    },
                                    onDenied = { reason ->
                                        actionFeedback = reason.ifBlank { "Autorización cancelada" }
                                    },
                                )
                            },
                            leadingIcon = { Icon(Icons.Rounded.Check, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                        )
                        if (canRemember) {
                            MbSecondaryButton(
                                text = "Siempre",
                                onClick = {
                                    BiometricApprovalHelper.authenticateForApproval(
                                        context = context,
                                        request = req,
                                        onApproved = { usedBio ->
                                            vm.resolveApproval(
                                                requestId = req.id,
                                                resolution = ApprovalResolution.APPROVED_REMEMBER_BOT,
                                                biometricVerified = usedBio,
                                                expectedArgHash = fullHash,
                                            )
                                        },
                                        onDenied = { reason ->
                                            actionFeedback = reason.ifBlank { "Autorización cancelada" }
                                        },
                                    )
                                },
                            )
                        }
                        MbSecondaryButton(
                            text = "Denegar",
                            onClick = { vm.resolveApproval(req.id, ApprovalResolution.DENIED) },
                        )
                    }
                }
            }

            // Main Canvas: Radical Calm Hero + 1-Tap Action Grid OR Editorial Conversation Stream
            if (messages.size <= 1) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val hourOfDay = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
                    val batteryPct = remember(profile.thermal) { vm.readBatteryPercentSafe() }
                    val isThermalHot = profile.thermal == com.mobilebot.runtime.ThermalStatus.SEVERE ||
                        profile.thermal == com.mobilebot.runtime.ThermalStatus.CRITICAL
                    val activePetAccessory = when {
                        isChatVoiceActive || isBotSpeaking -> com.mobilebot.app.avatar.PixelPetAccessory.HEADPHONES
                        activeChatDocument != null -> com.mobilebot.app.avatar.PixelPetAccessory.GLASSES
                        hourOfDay >= 23 || hourOfDay < 6 -> com.mobilebot.app.avatar.PixelPetAccessory.NIGHTCAP
                        else -> com.mobilebot.app.avatar.PixelPetAccessory.NONE
                    }
                    ProceduralAvatar(
                        config = vm.c.avatarConfig,
                        state = selectedVisualState,
                        theme = selectedTheme,
                        seed = selectedBot.avatarSeed,
                        size = 128.dp,
                        maxFps = profile.constraints.avatarMaxFps,
                        raySamples = profile.constraints.avatarRaySamples,
                        includeHalo = profile.constraints.allowAvatarHalo,
                        petAccessory = activePetAccessory,
                        thermalHot = isThermalHot,
                        lowBattery = batteryPct in 1..15,
                        tokensPerSec = lastTokensPerSec,
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "¿En qué te ayudo hoy?",
                        fontSize = 27.sp,
                        letterSpacing = (-0.6).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        "${selectedBot.name} · ${selectedBot.role}",
                        fontSize = 14.5.sp,
                        color = MbColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))

                    // Calm 2x2 essentials by default; secondary actions stay behind progressive disclosure
                    var showMoreStartActions by remember { mutableStateOf(false) }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            QuickActionTile(
                                title = "Resumen del día",
                                subtitle = "Agenda y pendientes",
                                icon = Icons.Rounded.CalendarToday,
                                onClick = { vm.sendMessage("dame mi resumen del día con lo que tengo pendiente hoy") },
                                modifier = Modifier.weight(1f),
                            )
                            QuickActionTile(
                                title = "Llamada de voz",
                                subtitle = "Conversación en vivo",
                                icon = Icons.Rounded.Call,
                                onClick = { onNavigateTab(2) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            QuickActionTile(
                                title = "Estado del teléfono",
                                subtitle = "RAM, batería y archivos",
                                icon = Icons.Rounded.PhoneAndroid,
                                onClick = { vm.sendMessage("revisa cuánta memoria RAM, almacenamiento y batería tiene mi celular") },
                                modifier = Modifier.weight(1f),
                            )
                            QuickActionTile(
                                title = "Leer PDF o doc",
                                subtitle = "Resumir y consultar",
                                icon = Icons.Rounded.PictureAsPdf,
                                onClick = { launchDocumentPicker() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (showMoreStartActions) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                QuickActionTile(
                                    title = "Modo Enfoque 25m",
                                    subtitle = "Pomodoro con alarma",
                                    icon = Icons.Rounded.Timer,
                                    onClick = { vm.sendMessage("ponme modo enfoque 25 minutos para avanzar en mis tareas") },
                                    modifier = Modifier.weight(1f),
                                )
                                QuickActionTile(
                                    title = "Crear imagen",
                                    subtitle = "Generación local",
                                    icon = Icons.Rounded.AutoAwesome,
                                    onClick = { onNavigateTab(2) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                QuickActionTile(
                                    title = "Analizar foto",
                                    subtitle = "Texto o descripción",
                                    icon = Icons.Outlined.Image,
                                    onClick = {
                                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                QuickActionTile(
                                    title = "Dictar por voz",
                                    subtitle = "Offline o sistema",
                                    icon = Icons.Rounded.Mic,
                                    onClick = {
                                        if (!vm.voiceController.hasMicPermission()) {
                                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else if (vm.voiceController.isSpeechRecognitionSupported()) {
                                            vm.triggerVoiceDictation()
                                        } else {
                                            runCatching {
                                                systemSpeechLauncher.launch(vm.voiceController.buildSystemVoiceDialogIntent("Habla para preguntar"))
                                            }.onFailure {
                                                actionFeedback = "Dictado por voz no disponible en este dispositivo."
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Text(
                            text = if (showMoreStartActions) "Ver menos" else "Más herramientas",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MbColors.TextSecondary,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .mbClickable { showMoreStartActions = !showMoreStartActions }
                                .padding(vertical = 6.dp, horizontal = 10.dp),
                        )
                    }
                }

                // Secondary quick prompts right above composer
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    item {
                        MbPillChip(
                            text = "Informe PDF → Descargas",
                            leadingIcon = {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            },
                            onClick = { vm.sendMessage("crea un informe en pdf sobre productividad diaria") },
                        )
                    }
                    item {
                        MbPillChip(
                            text = "Flashcards de estudio",
                            leadingIcon = {
                                Icon(Icons.Rounded.Psychology, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            },
                            onClick = { vm.sendMessage("crea flashcards de estudio sobre hábitos efectivos") },
                        )
                    }
                    item {
                        MbPillChip(
                            text = "Buscar en internet",
                            leadingIcon = {
                                Icon(Icons.Rounded.Public, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            },
                            onClick = { vm.sendMessage("busca en internet noticias de tecnología hoy") },
                        )
                    }
                    item {
                        MbPillChip(
                            text = "Calcular 20% de 450",
                            leadingIcon = {
                                Icon(Icons.Rounded.Code, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            },
                            onClick = { vm.sendMessage("calcula 20% de 450") },
                        )
                    }
                    item {
                        MbPillChip(
                            text = "Wallet Stellar",
                            leadingIcon = {
                                Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            },
                            onClick = { vm.sendMessage("cuál es mi saldo en Stellar Testnet USDC") },
                        )
                    }
                    item {
                        MbPillChip(
                            text = "Nuevo asistente",
                            onClick = { showCreateBotDialog = true },
                            leadingIcon = {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            },
                        )
                    }
                }
            } else {
                val listState = rememberLazyListState()
                val visibleMessages = remember(messages, showSearchBar, chatSearchQuery) {
                    val q = chatSearchQuery.trim()
                    if (!showSearchBar || q.isBlank()) messages
                    else messages.filter { it.content.contains(q, ignoreCase = true) }
                }
                val showScrollToBottom by remember {
                    derivedStateOf { listState.canScrollForward }
                }
                LaunchedEffect(selectedBot.id, visibleMessages.size, isCurrentBotBusy, liveStreamingText.length / 40) {
                    if (!showSearchBar || chatSearchQuery.isBlank()) {
                        val target = (visibleMessages.size + if (isCurrentBotBusy) 1 else 0) - 1
                        if (target >= 0) {
                            listState.animateScrollToItem(target)
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    items(visibleMessages, key = { it.id }) { msg ->
                        if (msg.isUser) {
                            // Clean right-aligned graphite user pill with 1-tap edit
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth(0.84f)
                                        .clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp))
                                        .background(MbColors.SurfaceSoft)
                                        .padding(horizontal = 15.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        msg.content,
                                        fontSize = 16.sp,
                                        lineHeight = 23.sp,
                                        color = MbColors.TextPrimary,
                                    )
                                    MessageAttachments(
                                        paths = msg.attachmentPaths,
                                        onOpenImage = { previewImageFile = it },
                                        onOpenDocument = openAttachmentDoc,
                                        onDownloadDocument = { docFile ->
                                            vm.savePdfToDownloads(docFile) { status -> actionFeedback = status }
                                        },
                                    )
                                }
                                if (!busy) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .mbClickable(pressedScale = 0.90f) { editingUserMsg = msg },
                                    ) {
                                        Icon(
                                            Icons.Outlined.Edit,
                                            contentDescription = "Editar mensaje",
                                            tint = MbColors.TextMuted,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Text("Editar", fontSize = 11.sp, color = MbColors.TextMuted)
                                    }
                                }
                            }
                        } else {
                            // Full-bleed editorial bot response directly on #000000
                            val msgBotTheme = themes[msg.senderId] ?: selectedTheme
                            val msgBotSeed = bots.firstOrNull { it.id == msg.senderId }?.avatarSeed ?: selectedBot.avatarSeed
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ProceduralAvatar(
                                        config = vm.c.avatarConfig,
                                        state = "idle",
                                        theme = msgBotTheme,
                                        seed = msgBotSeed,
                                        size = 20.dp,
                                        maxFps = 16,
                                        raySamples = 96,
                                        includeHalo = false,
                                        interactive = false,
                                    )
                                    Text(
                                        msg.senderName,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MbColors.TextSecondary,
                                    )
                                }
                                if (msg.executionSteps.isNotEmpty()) {
                                    ExecutionStepsDisclosure(
                                        steps = msg.executionSteps,
                                        onCopyCode = { code ->
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            clipboard.setText(AnnotatedString(code))
                                            actionFeedback = "Código copiado"
                                        },
                                        onOpenWebSource = { link ->
                                            val verdict = NetworkSafetyGuard.auditUrlForUser(link.url)
                                            if (verdict.level == "BLOCKED") {
                                                actionFeedback = "Sitio bloqueado por seguridad: ${verdict.details.firstOrNull() ?: verdict.summary}"
                                            } else {
                                                safePreviewSource = link
                                            }
                                        },
                                    )
                                }
                                EditorialReplyContent(
                                    raw = msg.content,
                                    onCopyCodeBlock = { code ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        clipboard.setText(AnnotatedString(code))
                                        actionFeedback = "Bloque de código copiado"
                                    },
                                    onRunHtmlArtifact = { html ->
                                        interactiveHtmlArtifact = html
                                    },
                                )
                                MessageAttachments(
                                    paths = msg.attachmentPaths,
                                    onOpenImage = { previewImageFile = it },
                                    onDownloadImage = { imgFile ->
                                        vm.saveImageToDeviceGallery(imgFile)
                                        actionFeedback = "Imagen descargada en Pictures/MobileBot"
                                    },
                                    onOpenDocument = openAttachmentDoc,
                                    onDownloadDocument = { docFile ->
                                        vm.savePdfToDownloads(docFile) { status -> actionFeedback = status }
                                    },
                                )
                                if ("Falta descargar el modelo real" in msg.content) {
                                    MbPillChip(
                                        text = "Instalar motor de imágenes",
                                        leadingIcon = {
                                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp))
                                        },
                                        onClick = { onNavigateTab(2) },
                                    )
                                }
                                // Verification trust pill for grounded tool runs
                                val trustBadgeText = remember(msg.executionSteps) {
                                    val titles = msg.executionSteps.map { it.title.lowercase() }
                                    when {
                                        msg.executionSteps.any { it.sourceLinks.isNotEmpty() } -> "Fuentes web verificadas"
                                        titles.any { "código js" in it } -> "Calculado con JS sandbox"
                                        titles.any { "teléfono" in it || "archivos seguros" in it } -> "Sistema seguro del dispositivo"
                                        titles.any { "pdf" in it } -> "PDF en Descargas/HandPilot"
                                        else -> null
                                    }
                                }
                                if (trustBadgeText != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MbColors.SurfaceElevated)
                                            .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(999.dp))
                                            .padding(horizontal = 9.dp, vertical = 3.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Verified,
                                            contentDescription = null,
                                            tint = MbColors.Success,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            trustBadgeText,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MbColors.TextSecondary,
                                        )
                                    }
                                }
                                // Quiet monochrome action bar (+ PDF export & Regenerate)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(top = 2.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.ContentCopy,
                                        contentDescription = "Copiar respuesta",
                                        tint = MbColors.TextMuted,
                                        modifier = Modifier.size(16.dp).mbClickable(pressedScale = 0.88f) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            clipboard.setText(AnnotatedString(msg.content))
                                            actionFeedback = "Copiado al portapapeles"
                                        },
                                    )
                                    if (!msg.id.startsWith("welcome_") && !busy) {
                                        Icon(
                                            Icons.Rounded.Refresh,
                                            contentDescription = "Regenerar respuesta",
                                            tint = MbColors.TextMuted,
                                            modifier = Modifier.size(16.5.dp).mbClickable(pressedScale = 0.88f) {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                vm.regenerateBotMessage(msg.id)
                                            },
                                        )
                                    }
                                    Icon(
                                        Icons.Outlined.BookmarkAdd,
                                        contentDescription = "Guardar nota",
                                        tint = MbColors.TextMuted,
                                        modifier = Modifier.size(16.dp).mbClickable(pressedScale = 0.88f) {
                                            val saved = vm.saveReplyAsNote(msg.content, indexInRag = false)
                                            actionFeedback = "Guardado en $saved"
                                        },
                                    )
                                    Icon(
                                        Icons.Rounded.PictureAsPdf,
                                        contentDescription = "Exportar a PDF en Descargas",
                                        tint = MbColors.TextMuted,
                                        modifier = Modifier.size(16.5.dp).mbClickable(pressedScale = 0.88f) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.exportReplyToPdf(msg.content) { status -> actionFeedback = status }
                                        },
                                    )
                                    Icon(
                                        Icons.Outlined.Share,
                                        contentDescription = "Compartir",
                                        tint = MbColors.TextMuted,
                                        modifier = Modifier.size(16.dp).mbClickable(pressedScale = 0.88f) {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, msg.content)
                                            }
                                            context.startActivity(Intent.createChooser(sendIntent, "Compartir"))
                                        },
                                    )
                                    Icon(
                                        if (isBotSpeaking) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = if (isBotSpeaking) "Silenciar voz" else "Escuchar",
                                        tint = if (isBotSpeaking) MbColors.Danger else MbColors.TextMuted,
                                        modifier = Modifier.size(17.dp).mbClickable(pressedScale = 0.88f) {
                                            if (isBotSpeaking) {
                                                vm.stopSpeaking()
                                                actionFeedback = "Audio silenciado"
                                            } else {
                                                vm.voiceController.speakReply(msg.content)
                                            }
                                        },
                                    )
                                    if (!msg.id.startsWith("welcome_")) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = "Borrar mensaje",
                                            tint = MbColors.TextMuted,
                                            modifier = Modifier.size(16.dp).mbClickable(pressedScale = 0.88f) {
                                                vm.deleteChatMessage(msg.id)
                                                actionFeedback = "Mensaje borrado"
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (isCurrentBotBusy) {
                        item(key = "thinking-indicator") {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ProceduralAvatar(
                                        config = vm.c.avatarConfig,
                                        state = if (liveStreamingText.isNotBlank()) "streaming" else "thinking",
                                        theme = selectedTheme,
                                        seed = selectedBot.avatarSeed,
                                        size = 24.dp,
                                        maxFps = 24,
                                        raySamples = 96,
                                        includeHalo = false,
                                        interactive = false,
                                    )
                                    Text(
                                        when {
                                            liveStreamingText.isNotBlank() -> "${selectedBot.name} escribiendo..."
                                            liveSteps.isNotEmpty() -> liveSteps.last().title
                                            else -> "${selectedBot.name} está pensando..."
                                        },
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MbColors.TextPrimary,
                                    )
                                }
                                if (liveStreamingText.isNotBlank()) {
                                    val liveAnnotated = remember(liveStreamingText) { buildEditorialReplyText("$liveStreamingText ▍") }
                                    Text(
                                        liveAnnotated,
                                        fontSize = 15.5.sp,
                                        lineHeight = 23.5.sp,
                                        color = MbColors.TextPrimary,
                                    )
                                }
                                if (liveSteps.isNotEmpty()) {
                                    ExecutionTimelineCard(steps = liveSteps)
                                }
                            }
                        }
                    } else if (messages.lastOrNull()?.isUser == false) {
                        item(key = "follow-up-strip") {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            ) {
                                item {
                                    MbPillChip(
                                        text = "Subir PDF",
                                        onClick = { launchDocumentPicker() },
                                    )
                                }
                                item {
                                    MbPillChip(
                                        text = "Analizar foto",
                                        onClick = {
                                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                    )
                                }
                                item {
                                    MbPillChip(
                                        text = "Ver mis skills",
                                        onClick = { vm.sendMessage("skills") },
                                    )
                                }
                                item {
                                    MbPillChip(
                                        text = "Nueva conversación",
                                        onClick = {
                                            val created = vm.createNewChatThread()
                                            actionFeedback = if (created) "Nueva conversación iniciada" else "Ya estás en un chat nuevo"
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(140)),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 6.dp, bottom = 10.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MbColors.SurfaceElevated)
                            .border(0.75.dp, MbColors.Border, CircleShape)
                            .mbClickable(pressedScale = 0.90f) {
                                scope.launch {
                                    val target = (messages.size + if (isCurrentBotBusy) 1 else 0) - 1
                                    if (target >= 0) listState.animateScrollToItem(target)
                                }
                            },
                    ) {
                        Icon(
                            Icons.Rounded.ArrowDownward,
                            contentDescription = "Ir al final",
                            tint = MbColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                }
            }

            // Pending Image Analysis Bar
            pendingImage?.let { file ->
                Spacer(Modifier.height(6.dp))
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    cornerRadius = 18.dp,
                    contentPadding = 10.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val previewBmp = rememberAsyncImageBitmap(file)
                        if (previewBmp != null) {
                            Image(
                                bitmap = previewBmp,
                                contentDescription = file.name,
                                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop,
                            )
                        }
                        Text(
                            file.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = MbColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Quitar imagen",
                            tint = MbColors.TextMuted,
                            modifier = Modifier.size(18.dp).mbClickable { vm.clearPendingChatImage() },
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MbPillChip(text = "¿Qué es esto?", enabled = !busy, onClick = { vm.analyzePendingImage("describe") })
                        MbPillChip(text = "Leer texto (OCR)", enabled = !busy, onClick = { vm.analyzePendingImage("ocr") })
                        MbPillChip(
                            text = "OCR → PDF",
                            enabled = !busy,
                            onClick = {
                                vm.scanPhotoToPdf(file) { status -> actionFeedback = status }
                                vm.clearPendingChatImage()
                            },
                        )
                        MbPillChip(
                            text = "Registrar gasto",
                            enabled = !busy,
                            onClick = {
                                vm.recordOcrReceiptExpense(file) { status -> actionFeedback = status }
                                vm.clearPendingChatImage()
                            },
                        )
                    }
                }
            }

            // Active Document Action Bar
            activeChatDocument?.let { doc ->
                Spacer(Modifier.height(6.dp))
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    cornerRadius = 18.dp,
                    contentPadding = 10.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).mbClickable { viewerBook = doc },
                        ) {
                            Icon(Icons.Outlined.Description, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "${doc.title} · ${doc.totalPages}p",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = MbColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Quitar documento",
                            tint = MbColors.TextMuted,
                            modifier = Modifier.size(18.dp).mbClickable { vm.clearActiveChatDocument() },
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            MbPillChip(
                                text = "Ver / Buscar",
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp))
                                },
                                onClick = { viewerBook = doc },
                            )
                        }
                        item { MbPillChip(text = "Resumir", enabled = !busy, onClick = { vm.runChatDocumentAction("summary") }) }
                        item { MbPillChip(text = "Puntos clave", enabled = !busy, onClick = { vm.runChatDocumentAction("keypoints") }) }
                        item { MbPillChip(text = "Tarjetas", enabled = !busy, onClick = { vm.runChatDocumentAction("flashcards") }) }
                        item { MbPillChip(text = "Quiz", enabled = !busy, onClick = { vm.runChatDocumentAction("quiz") }) }
                        item {
                            MbPillChip(
                                text = "PDF",
                                enabled = !busy,
                                leadingIcon = {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp))
                                },
                                onClick = {
                                    vm.exportBookStudyToPdf(doc.id)
                                    actionFeedback = "Exportando guía PDF en slides/..."
                                },
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = actionFeedback != null,
                enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(140)),
            ) {
                actionFeedback?.let { fb ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MbColors.SurfaceElevated,
                        border = BorderStroke(0.75.dp, MbColors.Success.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text(fb, fontSize = 12.sp, color = MbColors.Success, modifier = Modifier.weight(1f))
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Cerrar aviso",
                                tint = MbColors.TextMuted,
                                modifier = Modifier.size(15.dp).clickable { actionFeedback = null },
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isBotSpeaking,
                enter = expandVertically(tween(160)) + fadeIn(tween(140)),
                exit = shrinkVertically(tween(140)) + fadeOut(tween(120)),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MbColors.SurfaceElevated,
                    border = BorderStroke(0.75.dp, MbColors.Warning.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, tint = MbColors.Warning, modifier = Modifier.size(16.dp))
                            Text("Leyendo respuesta en voz alta...", fontSize = 12.sp, color = MbColors.TextPrimary)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MbColors.Danger.copy(alpha = 0.20f))
                                .mbClickable(pressedScale = 0.92f) {
                                    vm.stopSpeaking()
                                    actionFeedback = "Audio silenciado"
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Silenciar", tint = MbColors.Danger, modifier = Modifier.size(14.dp))
                            Text("Silenciar", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.Danger)
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isChatVoiceActive,
                enter = expandVertically(tween(160)) + fadeIn(tween(140)),
                exit = shrinkVertically(tween(140)) + fadeOut(tween(120)),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MbColors.SurfaceElevated,
                    border = BorderStroke(0.75.dp, MbColors.Danger.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MbColors.Danger),
                        )
                        Text(
                            voiceTelemetry.partialTranscript.ifBlank { voiceTelemetry.statusText },
                            fontSize = 12.5.sp,
                            color = MbColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (voiceTelemetry.isMicMuted) "Activar micro" else "Silenciar micro",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.Warning,
                            modifier = Modifier.clickable { vm.toggleMicMute() },
                        )
                        Text(
                            "Detener",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.Danger,
                            modifier = Modifier.clickable { vm.stopVoiceMic() },
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val canSend = !busy && (input.isNotBlank() || pendingImage != null)
            val triggerSend = {
                if (canSend) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val toSend = input
                    input = ""
                    vm.sendMessage(toSend)
                }
            }

            // 2-Row Floating Graphite Composer
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MbColors.SurfaceElevated,
                border = BorderStroke(0.75.dp, MbColors.Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp)) {
                        if (input.isEmpty()) {
                            Text(
                                "Pregunta lo que quieras...",
                                color = MbColors.TextMuted,
                                fontSize = 17.sp,
                            )
                        }
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            textStyle = TextStyle(
                                color = MbColors.TextPrimary,
                                fontSize = 17.sp,
                                lineHeight = 24.sp,
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { triggerSend() }),
                            cursorBrush = SolidColor(MbColors.PureWhite),
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // Left tools inside composer
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ComposerCircleIcon(
                                contentDescription = "Adjuntar foto",
                                onClick = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            ) {
                                Icon(Icons.Outlined.Image, contentDescription = null, tint = MbColors.TextSecondary, modifier = Modifier.size(20.dp))
                            }
                            ComposerCircleIcon(
                                contentDescription = "Adjuntar documento PDF",
                                onClick = { launchDocumentPicker() },
                            ) {
                                Icon(Icons.Outlined.Description, contentDescription = null, tint = MbColors.TextSecondary, modifier = Modifier.size(20.dp))
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MbColors.SurfaceSoft,
                                border = BorderStroke(0.5.dp, MbColors.Border),
                            ) {
                                Text(
                                    modeBadge,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MbColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                )
                            }
                        }

                        // Right tools: Voice Mic + Stark White Send Arrow
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (isChatVoiceActive) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MbColors.Danger)
                                        .mbClickable(pressedScale = 0.92f) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.stopVoiceMic()
                                        },
                                ) {
                                    Icon(Icons.Rounded.Stop, contentDescription = "Detener micrófono", tint = MbColors.PureWhite, modifier = Modifier.size(19.dp))
                                }
                            } else {
                                ComposerCircleIcon(
                                    contentDescription = "Modo Llamada de voz",
                                    onClick = { onNavigateTab(2) },
                                ) {
                                    Icon(Icons.Rounded.Call, contentDescription = null, tint = MbColors.TextSecondary, modifier = Modifier.size(19.dp))
                                }
                                ComposerCircleIcon(
                                    contentDescription = "Dictar",
                                    onClick = {
                                        if (!vm.voiceController.hasMicPermission()) {
                                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else if (vm.voiceController.isSpeechRecognitionSupported()) {
                                            vm.triggerVoiceDictation()
                                        } else {
                                            runCatching {
                                                systemSpeechLauncher.launch(vm.voiceController.buildSystemVoiceDialogIntent("Habla para preguntar"))
                                            }.onFailure {
                                                actionFeedback = "Dictado por voz no disponible en este dispositivo."
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Rounded.Mic, contentDescription = null, tint = MbColors.TextSecondary, modifier = Modifier.size(20.dp))
                                }
                            }
                            if (isCurrentBotBusy) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(MbColors.PureWhite)
                                        .mbClickable(pressedScale = 0.92f) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            vm.cancelActiveTurn()
                                            actionFeedback = "Generación detenida"
                                        },
                                ) {
                                    Icon(
                                        Icons.Rounded.Stop,
                                        contentDescription = "Cancelar generación",
                                        tint = MbColors.PureBlack,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            } else {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(if (canSend) MbColors.PureWhite else MbColors.SurfaceSoft)
                                        .mbClickable(enabled = canSend, pressedScale = 0.92f) { triggerSend() },
                                ) {
                                    Icon(
                                        Icons.Rounded.ArrowUpward,
                                        contentDescription = "Enviar",
                                        tint = if (canSend) MbColors.PureBlack else MbColors.TextMuted,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MbColors.SurfaceElevated,
        border = BorderStroke(0.75.dp, MbColors.BorderSubtle),
        modifier = modifier.mbClickable(pressedScale = 0.97f, onClick = onClick),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(21.dp))
            Text(
                title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MbColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                fontSize = 12.sp,
                color = MbColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ComposerCircleIcon(
    contentDescription: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MbColors.SurfaceSoft)
            .border(0.5.dp, MbColors.Border, CircleShape)
            .mbClickable(pressedScale = 0.92f, onClick = onClick),
    ) {
        icon()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExecutionStepsDisclosure(
    steps: List<AgentExecutionStep>,
    onCopyCode: ((String) -> Unit)? = null,
    onOpenWebSource: ((WebSourceLink) -> Unit)? = null,
) {
    var expanded by remember(steps) { mutableStateOf(false) }
    val webSources = remember(steps) {
        steps.flatMap { it.sourceLinks }.distinctBy { it.url }
    }
    val hasCode = steps.any { it.kind == "CODE" }
    val hasImage = steps.any { "imagen" in it.title.lowercase() }
    val hasWeb = webSources.isNotEmpty() || steps.any { "internet" in it.title.lowercase() || "página web" in it.title.lowercase() }
    val hasTools = steps.any { it.kind == "TOOL" || it.kind == "CODE" }
    val hasThinking = steps.any { "razonamiento" in it.title.lowercase() }
    val totalMs = steps.sumOf { it.durationMs }
    val summaryLabel = buildString {
        append(
            when {
                hasImage -> "Generó imagen"
                hasWeb && webSources.isNotEmpty() -> "Buscó en ${webSources.size} ${if (webSources.size == 1) "página web" else "páginas web"}"
                hasWeb -> "Consultó internet (sandbox)"
                hasCode -> "Calculó con código"
                hasThinking && !hasTools -> "Pensó paso a paso"
                hasThinking -> "Pensó y usó herramientas"
                else -> "Usó herramientas"
            }
        )
        if (totalMs > 0L) {
            append(if (totalMs >= 1000L) " · ${"%.1f".format(totalMs / 1000.0)} s" else " · $totalMs ms")
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Ultra-clean 1-line inline sentence when collapsed; expands smoothly ONLY if tapped
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .mbClickable(pressedScale = 0.98f) { expanded = !expanded }
                .padding(vertical = 2.dp),
        ) {
            Icon(
                when {
                    hasImage -> Icons.Rounded.AutoAwesome
                    hasWeb -> Icons.Rounded.Public
                    hasCode -> Icons.Rounded.Code
                    hasThinking && !hasTools -> Icons.Rounded.Psychology
                    else -> Icons.Rounded.Build
                },
                contentDescription = null,
                tint = MbColors.TextMuted,
                modifier = Modifier.size(13.dp),
            )
            Text(
                summaryLabel,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Normal,
                color = MbColors.TextMuted,
            )
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ChevronRight,
                contentDescription = if (expanded) "Ocultar pasos" else "Ver pasos",
                tint = MbColors.TextMuted,
                modifier = Modifier.size(15.dp),
            )
        }

        // Clickable verified web sources right below the thinking summary
        if (webSources.isNotEmpty() && onOpenWebSource != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                webSources.forEach { link ->
                    val label = link.domain.ifBlank {
                        link.title.take(24)
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MbColors.SurfaceElevated,
                        border = BorderStroke(0.75.dp, MbColors.BorderSubtle),
                        modifier = Modifier.mbClickable(pressedScale = 0.95f) {
                            onOpenWebSource(link)
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MbColors.Success,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MbColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(200)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(160)) + fadeOut(tween(120)),
        ) {
            ExecutionTimelineCard(
                steps = steps,
                onCopyCode = onCopyCode,
                onOpenWebSource = onOpenWebSource,
            )
        }
    }
}

@Composable
private fun ExecutionTimelineCard(
    steps: List<AgentExecutionStep>,
    onCopyCode: ((String) -> Unit)? = null,
    onOpenWebSource: ((WebSourceLink) -> Unit)? = null,
) {
    MbCard(
        containerColor = MbColors.Surface,
        borderColor = MbColors.Border,
        cornerRadius = 16.dp,
        contentPadding = 12.dp,
    ) {
        steps.forEachIndexed { idx, step ->
            val icon = when (step.kind) {
                "PLAN" -> Icons.Rounded.Psychology
                "CODE" -> Icons.Rounded.Code
                "RESULT" -> Icons.Rounded.Check
                else -> Icons.Rounded.Build
            }
            val statusColor = when (step.status) {
                "ERROR", "BLOCKED" -> MbColors.Danger
                "RUNNING" -> MbColors.Warning
                else -> MbColors.Success
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(icon, contentDescription = null, tint = statusColor, modifier = Modifier.size(15.dp))
                    Text(
                        step.title,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (step.kind == "CODE" && step.detail.isNotBlank() && onCopyCode != null) {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = "Copiar código",
                            tint = MbColors.TextMuted,
                            modifier = Modifier.size(14.dp).mbClickable(pressedScale = 0.88f) {
                                onCopyCode(step.detail)
                            },
                        )
                    }
                    if (step.durationMs > 0L) {
                        Text("${step.durationMs} ms", fontSize = 11.sp, color = MbColors.TextMuted)
                    } else if (step.status == "RUNNING") {
                        Text("en curso", fontSize = 11.sp, color = MbColors.Warning)
                    }
                }
                if (step.detail.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF070709))
                            .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        Text(
                            step.detail,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            fontFamily = if (step.kind == "CODE") FontFamily.Monospace else FontFamily.Default,
                            color = MbColors.TextSecondary,
                        )
                    }
                }
                if (step.sourceLinks.isNotEmpty() && onOpenWebSource != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        step.sourceLinks.forEach { link ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF0A0D10),
                                border = BorderStroke(0.5.dp, MbColors.BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .mbClickable(pressedScale = 0.98f) { onOpenWebSource(link) },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                ) {
                                    Icon(Icons.Rounded.Public, contentDescription = null, tint = MbColors.Success, modifier = Modifier.size(16.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            link.title.ifBlank { link.domain },
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MbColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            link.url,
                                            fontSize = 11.sp,
                                            color = MbColors.TextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Abrir en sandbox", tint = MbColors.TextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
            if (idx < steps.lastIndex) {
                HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)
            }
        }
    }
}

@Composable
private fun SafeWebPreviewDialog(
    source: WebSourceLink,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var blockedNotice by remember(source.url) { mutableStateOf<String?>(null) }
    var currentUrl by remember(source.url) { mutableStateOf(source.url) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = MbColors.Bg,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(0.75.dp, MbColors.Border),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 12.dp, vertical = 16.dp),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MbColors.SurfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = MbColors.Success, modifier = Modifier.size(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            source.title.ifBlank { source.domain.ifBlank { "Fuente web verificada" } },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            currentUrl,
                            fontSize = 11.sp,
                            color = MbColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cerrar visor", tint = MbColors.TextPrimary)
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0A1410))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        "Sandbox seguro activo: scripts bloqueados, sin cookies ni acceso local.",
                        fontSize = 11.5.sp,
                        color = MbColors.Success,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Abrir externo",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                        modifier = Modifier.mbClickable {
                            val verdict = NetworkSafetyGuard.auditUrlForUser(currentUrl)
                            if (verdict.level != "BLOCKED") {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                                }
                            } else {
                                blockedNotice = "Bloqueado por seguridad: ${verdict.summary}"
                            }
                        },
                    )
                }

                blockedNotice?.let { msg ->
                    Text(
                        msg,
                        fontSize = 12.sp,
                        color = MbColors.Danger,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1A1012))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }

                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            CookieManager.getInstance().setAcceptCookie(false)
                            settings.apply {
                                javaScriptEnabled = false
                                domStorageEnabled = false
                                allowFileAccess = false
                                allowContentAccess = false
                                @Suppress("DEPRECATION")
                                allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                allowUniversalAccessFromFileURLs = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                safeBrowsingEnabled = true
                                setSupportMultipleWindows(false)
                            }
                            setDownloadListener { _, _, _, _, _ ->
                                blockedNotice = "Descarga bloqueada por seguridad en el visor sandbox."
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val target = request?.url?.toString().orEmpty()
                                    val ok = NetworkSafetyGuard.validateUrl(target).isSuccess &&
                                        NetworkSafetyGuard.auditUrlForUser(target).level != "BLOCKED"
                                    if (!ok) {
                                        blockedNotice = "Navegación bloqueada por seguridad anti-phishing/SSRF: $target"
                                        return true
                                    }
                                    currentUrl = target
                                    return false
                                }
                            }
                            if (NetworkSafetyGuard.validateUrl(source.url).isSuccess) {
                                loadUrl(source.url)
                            } else {
                                blockedNotice = "URL bloqueada por política de seguridad."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}

/**
 * Offline Zero-Network Sandbox for Live Interactive HTML/JS Artifacts generated inside chat
 * (calculators, expense charts, Kanban boards, interactive flashcards) — blocks all network/file exfiltration.
 */
@Composable
private fun InteractiveArtifactDialog(
    htmlSource: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = MbColors.Bg,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(0.75.dp, MbColors.Border),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 12.dp, vertical = 16.dp),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MbColors.SurfaceElevated)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MbColors.Success, modifier = Modifier.size(18.dp))
                        Column {
                            Text("Mini-App Interactiva (Sandbox)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                            Text("100% offline · Red y archivos bloqueados", fontSize = 11.sp, color = MbColors.TextSecondary)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cerrar mini-app", tint = MbColors.TextPrimary)
                    }
                }
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            CookieManager.getInstance().setAcceptCookie(false)
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = false
                                blockNetworkLoads = true
                                blockNetworkImage = true
                                allowFileAccess = false
                                allowContentAccess = false
                                @Suppress("DEPRECATION")
                                allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                allowUniversalAccessFromFileURLs = false
                                setSupportMultipleWindows(false)
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                            }
                            loadDataWithBaseURL("https://sandbox.handpilot.local/", htmlSource, "text/html", "UTF-8", null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            }
        }
    }
}

/**
 * Lightweight zero-dependency editorial formatter for bot replies:
 * renders `**bold**`, inline `` `code` ``, and `### headings` cleanly without raw markdown clutter.
 */
private fun buildEditorialReplyText(raw: String): AnnotatedString = buildAnnotatedString {
    val lines = raw.lines()
    lines.forEachIndexed { lineIdx, line ->
        val trimmed = line.trimStart()
        val headingText = when {
            trimmed.startsWith("### ") -> trimmed.removePrefix("### ")
            trimmed.startsWith("## ") -> trimmed.removePrefix("## ")
            trimmed.startsWith("# ") -> trimmed.removePrefix("# ")
            else -> null
        }
        if (headingText != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MbColors.PureWhite, fontSize = 16.5.sp)) {
                append(headingText)
            }
        } else {
            appendFormattedInline(line)
        }
        if (lineIdx < lines.lastIndex) append('\n')
    }
}

private fun AnnotatedString.Builder.appendFormattedInline(text: String) {
    val tokenRegex = Regex("(\\*\\*[^*]+\\*\\*|`[^`]+`)")
    var cursor = 0
    for (match in tokenRegex.findAll(text)) {
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("**") && token.endsWith("**") && token.length > 4 -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MbColors.PureWhite)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("`") && token.endsWith("`") && token.length > 2 -> {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.5.sp,
                        color = Color(0xFFE4E4E7),
                        background = Color(0xFF18181E),
                    )
                ) {
                    append(" ${token.substring(1, token.length - 1)} ")
                }
            }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

@Composable
private fun MessageAttachments(
    paths: List<String>,
    onOpenImage: ((File) -> Unit)? = null,
    onDownloadImage: ((File) -> Unit)? = null,
    onOpenDocument: ((File) -> Unit)? = null,
    onDownloadDocument: ((File) -> Unit)? = null,
) {
    if (paths.isEmpty()) return
    val imageExtensions = remember { setOf("png", "jpg", "jpeg", "webp", "bmp", "ppm", "gif") }
    for (att in paths) {
        val f = remember(att) { File(att) }
        val isImage = remember(att) { f.extension.lowercase() in imageExtensions }
        if (isImage) {
            val bmp = rememberAsyncImageBitmap(f)
            if (bmp != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(0.75.dp, MbColors.Border, RoundedCornerShape(16.dp))
                        .mbClickable(pressedScale = 0.98f) { onOpenImage?.invoke(f) },
                ) {
                    Image(
                        bitmap = bmp,
                        contentDescription = f.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xCC000000))
                                .border(0.5.dp, MbColors.Border, RoundedCornerShape(999.dp))
                                .mbClickable(pressedScale = 0.94f) { onOpenImage?.invoke(f) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text("Ver completa", fontSize = 11.sp, color = MbColors.PureWhite)
                        }
                        if (onDownloadImage != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MbColors.PureWhite)
                                    .mbClickable(pressedScale = 0.94f) { onDownloadImage(f) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(13.dp))
                                Text("Descargar", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MbColors.PureBlack)
                            }
                        }
                    }
                }
            } else {
                MbBadge(text = f.name, color = MbColors.TextSecondary)
            }
        } else {
            val isPdf = f.extension.equals("pdf", ignoreCase = true)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MbPillChip(
                    text = if (isPdf) "Abrir PDF · ${f.name}" else "Abrir · ${f.name}",
                    leadingIcon = {
                        Icon(
                            imageVector = if (isPdf) Icons.Rounded.PictureAsPdf else Icons.Outlined.Description,
                            contentDescription = null,
                            tint = MbColors.TextPrimary,
                            modifier = Modifier.size(15.dp),
                        )
                    },
                    onClick = { onOpenDocument?.invoke(f) },
                )
                if (isPdf && onDownloadDocument != null) {
                    MbPillChip(
                        text = "A Descargas",
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = MbColors.TextPrimary,
                                modifier = Modifier.size(14.dp),
                            )
                        },
                        onClick = { onDownloadDocument(f) },
                    )
                }
            }
        }
    }
}

private sealed class ReplySegment {
    data class Prose(val text: String) : ReplySegment()
    data class CodeBlock(val language: String, val code: String) : ReplySegment()
}

private fun parseReplySegments(raw: String): List<ReplySegment> {
    val fenceRegex = Regex("```([a-zA-Z0-9_+-]*)\\s*\\n([\\s\\S]*?)```")
    val segments = mutableListOf<ReplySegment>()
    var cursor = 0
    for (m in fenceRegex.findAll(raw)) {
        if (m.range.first > cursor) {
            val prose = raw.substring(cursor, m.range.first).trim()
            if (prose.isNotEmpty()) segments += ReplySegment.Prose(prose)
        }
        val lang = m.groupValues[1].trim().ifBlank { "código" }
        val code = m.groupValues[2].trimEnd()
        if (code.isNotBlank()) segments += ReplySegment.CodeBlock(lang, code)
        cursor = m.range.last + 1
    }
    if (cursor < raw.length) {
        val tail = raw.substring(cursor).trim()
        if (tail.isNotEmpty()) segments += ReplySegment.Prose(tail)
    }
    return if (segments.isEmpty()) listOf(ReplySegment.Prose(raw)) else segments
}

/**
 * Renders editorial bot prose + structured dark Code Artifact Cards (Claude/ChatGPT pattern)
 * with language badge and 1-tap Copy Code.
 */
@Composable
private fun EditorialReplyContent(
    raw: String,
    onCopyCodeBlock: (String) -> Unit,
    onRunHtmlArtifact: ((String) -> Unit)? = null,
) {
    val segments = remember(raw) { parseReplySegments(raw) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        segments.forEach { seg ->
            when (seg) {
                is ReplySegment.Prose -> {
                    val formatted = remember(seg.text) { buildEditorialReplyText(seg.text) }
                    Text(
                        formatted,
                        fontSize = 16.5.sp,
                        lineHeight = 25.sp,
                        color = MbColors.TextPrimary,
                    )
                }
                is ReplySegment.CodeBlock -> {
                    val isRunnableHtml = seg.language.lowercase() in setOf("html", "htm", "svg", "artifact", "artifact-html") ||
                        ("<html" in seg.code.lowercase() && "<body" in seg.code.lowercase())
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF0A0A0E))
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp)),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MbColors.SurfaceElevated)
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            Text(
                                seg.language.lowercase(),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MbColors.TextSecondary,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (isRunnableHtml && onRunHtmlArtifact != null) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.mbClickable(pressedScale = 0.92f) { onRunHtmlArtifact(seg.code) },
                                    ) {
                                        Icon(
                                            Icons.Rounded.PlayCircleOutline,
                                            contentDescription = "Ejecutar Mini-App",
                                            tint = MbColors.Success,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            "Mini-App",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MbColors.Success,
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.mbClickable(pressedScale = 0.92f) { onCopyCodeBlock(seg.code) },
                                ) {
                                    Icon(
                                        Icons.Outlined.ContentCopy,
                                        contentDescription = "Copiar código",
                                        tint = MbColors.TextPrimary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        "Copiar",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MbColors.TextPrimary,
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                seg.code,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = Color(0xFFE4E4E7),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditUserPromptDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var draft by remember(initialText) { mutableStateOf(initialText) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MbColors.SurfaceElevated,
            border = BorderStroke(0.75.dp, MbColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Editar mensaje",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MbColors.TextPrimary,
                )
                Text(
                    "Al reenviar se regenerará la respuesta desde este punto.",
                    fontSize = 12.5.sp,
                    color = MbColors.TextSecondary,
                )
                MbTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = "Escribe tu mensaje...",
                    singleLine = false,
                    minLines = 3,
                    maxLines = 6,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MbSecondaryButton(
                        text = "Cancelar",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    MbPrimaryButton(
                        text = "Reenviar",
                        enabled = draft.isNotBlank(),
                        onClick = { onConfirm(draft) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

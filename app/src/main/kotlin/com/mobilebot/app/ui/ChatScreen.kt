package com.mobilebot.app.ui

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.agent.BrainMode
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.app.media.BitmapCodec
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.security.ApprovalResolution
import kotlinx.coroutines.launch
import java.io.File

/**
 * Grok-Bot-inspired main workspace:
 * - Slide-out Bot Roster Drawer (`☰`) listing all persistent bots/teammates + `+ Crear mi propio bot`
 * - Minimalist calm header with centered active bot identity + Computer Peek (`🖥️`) shortcut
 * - Didactic centered Hero Avatar landing view when starting a conversation
 * - Floating pill composer at the bottom
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    vm: MobileBotViewModel,
    onNavigateTab: (Int) -> Unit = {},
) {
    val bots by vm.bots.collectAsState()
    val themes by vm.themes.collectAsState()
    val selectedId by vm.selectedBotId.collectAsState()
    val messages by vm.messages.collectAsState()
    val visualStates by vm.c.agentOrchestrator.botVisualStates.collectAsState()
    val pendingApprovals by vm.c.approvalBroker.pendingApprovals.collectAsState()
    val profile by vm.deviceProfile.collectAsState()
    val activeSlot by vm.c.slotOrchestrator.activeSlot.collectAsState()
    val busy by vm.isBusy.collectAsState()
    val pendingImage by vm.pendingChatImage.collectAsState()
    val activeChatDocument by vm.activeChatDocument.collectAsState()
    val interruptedCheckpoints by vm.interruptedCheckpoints.collectAsState()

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

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.triggerVoiceDictation()
    }

    var input by remember { mutableStateOf("") }
    var showTechDetails by remember { mutableStateOf(false) }
    var showCreateBotDialog by remember { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val selectedBot = bots.firstOrNull { it.id == selectedId } ?: bots.first()
    val selectedTheme = themes[selectedBot.id] ?: BotAvatarTheme()
    val accentColor = Color(selectedTheme.accentArgb)
    val selectedVisualState = visualStates[selectedBot.id] ?: "idle"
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

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF0C1018),
                modifier = Modifier.width(292.dp).fillMaxHeight(),
            ) {
                Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tus Bots", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFFF3F6FC))
                    Text("Elige un compañero o crea el tuyo", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8C9CB5))
                    HorizontalDivider(color = Color(0xFF1D2536))

                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(bots, key = { it.id }) { bot ->
                            val bTheme = themes[bot.id] ?: BotAvatarTheme()
                            val bAccent = Color(bTheme.accentArgb)
                            val isSelected = bot.id == selectedBot.id
                            val st = visualStates[bot.id] ?: "idle"
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) bAccent.copy(alpha = 0.16f) else Color(0xFF111723),
                                border = BorderStroke(1.dp, if (isSelected) bAccent.copy(alpha = 0.50f) else Color(0xFF1E2638)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        vm.selectBot(bot.id)
                                        scope.launch { drawerState.close() }
                                    },
                            ) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    ProceduralAvatar(
                                        config = vm.c.avatarConfig,
                                        state = st,
                                        theme = bTheme,
                                        seed = bot.avatarSeed,
                                        size = 34.dp,
                                        maxFps = 24,
                                        raySamples = 96,
                                        includeHalo = false,
                                        interactive = false,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("@${bot.name}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color(0xFFF3F6FC))
                                        Text(bot.role, style = MaterialTheme.typography.labelSmall, color = Color(0xFF8C9CB5), maxLines = 1)
                                    }
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(bAccent))
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            scope.launch { drawerState.close() }
                            showCreateBotDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Crear mi propio bot")
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch { drawerState.close() }
                            onNavigateTab(4)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Editar bots y modelos")
                    }
                    OutlinedButton(
                        onClick = {
                            vm.clearChatThread()
                            actionFeedback = "Conversación reiniciada"
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Nueva conversación")
                    }
                }
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp)) {
            // Minimalist Grok-Bot Top Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            ) {
                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                    Icon(Icons.Default.Menu, contentDescription = "Bots", tint = Color(0xFFE6ECF7))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { showTechDetails = !showTechDetails }
                        .padding(vertical = 6.dp),
                ) {
                    ProceduralAvatar(
                        config = vm.c.avatarConfig,
                        state = selectedVisualState,
                        theme = selectedTheme,
                        seed = selectedBot.avatarSeed,
                        size = 26.dp,
                        maxFps = 24,
                        raySamples = 96,
                        includeHalo = false,
                        interactive = false,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(selectedBot.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color(0xFFF3F6FC))
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = accentColor.copy(alpha = 0.16f),
                    ) {
                        Text(
                            if (busy) "● Pensando" else "● $modeBadge",
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                IconButton(onClick = { onNavigateTab(3) }) {
                    Icon(
                        Icons.Default.Computer,
                        contentDescription = "Computadora",
                        tint = if (busy) Color(0xFFA855F7) else Color(0xFF93A3BC),
                    )
                }
                IconButton(onClick = { showCreateBotDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Crear Bot", tint = accentColor)
                }
            }

            if (showTechDetails) {
                Text(
                    "Estado: $selectedVisualState · Slot: ${activeSlot.slotType.name} · RAM libre: ${profile.memory.availableRamMb} MB",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                )
            }

            // Interrupted Turn Recovery Banner
            for (cp in interruptedCheckpoints) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Text("Conversación pausada (${cp.botId})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Text(cp.pendingUserPrompt.take(120), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.resumeCheckpoint(cp) }) { Text("Continuar") }
                            OutlinedButton(onClick = { vm.dismissCheckpoint(cp.threadId) }) { Text("Descartar") }
                        }
                    }
                }
            }

            // Inline Human-in-the-Loop Approval Cards
            for (req in pendingApprovals) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("${req.botName} pide permiso", fontWeight = FontWeight.Bold)
                        Text("${req.summary} (${req.toolName})", style = MaterialTheme.typography.bodySmall)
                        Text(req.argumentsPreview.take(140), style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { vm.resolveApproval(req.id, ApprovalResolution.APPROVED_ONCE) }) {
                                Icon(Icons.Default.Check, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Permitir 1x")
                            }
                            OutlinedButton(onClick = { vm.resolveApproval(req.id, ApprovalResolution.APPROVED_REMEMBER_BOT) }) {
                                Text("Siempre")
                            }
                            OutlinedButton(onClick = { vm.resolveApproval(req.id, ApprovalResolution.DENIED) }) {
                                Icon(Icons.Default.Close, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Denegar")
                            }
                        }
                    }
                }
            }

            // Main Canvas: Centered Grok-Bot Hero when fresh, or clean Conversation Stream
            if (messages.size <= 1) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ProceduralAvatar(
                        config = vm.c.avatarConfig,
                        state = selectedVisualState,
                        theme = selectedTheme,
                        seed = selectedBot.avatarSeed,
                        size = 118.dp,
                        maxFps = profile.constraints.avatarMaxFps,
                        raySamples = profile.constraints.avatarRaySamples,
                        includeHalo = profile.constraints.allowAvatarHalo,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Hola, soy ${selectedBot.name}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFF3F6FC),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${selectedBot.role} · Pregúntame algo o elige una guía rápida:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MbColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    MbBadge(
                        text = "0% alucinación en PDFs, cálculos y herramientas",
                        color = MbColors.Success,
                    )
                    Spacer(Modifier.height(18.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        AssistChip(
                            onClick = { showCreateBotDialog = true },
                            label = { Text("Crear mi propio bot") },
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                        )
                        AssistChip(
                            onClick = { launchDocumentPicker() },
                            leadingIcon = {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp), tint = MbColors.Info)
                            },
                            label = { Text("Subir PDF / Documento") },
                        )
                        AssistChip(
                            onClick = { onNavigateTab(2) },
                            label = { Text("Crear imagen o voz") },
                        )
                        AssistChip(
                            onClick = { scope.launch { drawerState.open() } },
                            label = { Text("Ver todos los bots (${bots.size})") },
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(messages, key = { it.id }) { msg ->
                        val isUser = msg.isUser
                        val msgBotTheme = if (isUser) null else (themes[msg.senderId] ?: selectedTheme)
                        val msgAccent = msgBotTheme?.let { Color(it.accentArgb) }
                        val bubbleShape = if (isUser) {
                            RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)
                        } else {
                            RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)
                        }
                        val bubbleBg = if (isUser) accentColor.copy(alpha = 0.22f) else Color(0xFF111723)
                        val bubbleBorder = if (isUser) accentColor.copy(alpha = 0.48f) else (msgAccent ?: accentColor).copy(alpha = 0.25f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(bubbleShape)
                                    .background(bubbleBg)
                                    .border(1.dp, bubbleBorder, bubbleShape)
                                    .padding(12.dp)
                                    .fillMaxWidth(0.86f),
                            ) {
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            msg.senderName,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = msgAccent ?: Color(0xFFE6ECF7),
                                        )
                                        if (!isUser) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    Icons.Default.ContentCopy,
                                                    contentDescription = "Copiar respuesta",
                                                    tint = MbColors.TextMuted,
                                                    modifier = Modifier.size(15.dp).clickable {
                                                        clipboard.setText(AnnotatedString(msg.content))
                                                        actionFeedback = "Respuesta copiada al portapapeles"
                                                    },
                                                )
                                                Icon(
                                                    Icons.Default.BookmarkAdd,
                                                    contentDescription = "Guardar como nota local",
                                                    tint = MbColors.TextMuted,
                                                    modifier = Modifier.size(15.dp).clickable {
                                                        val saved = vm.saveReplyAsNote(msg.content, indexInRag = false)
                                                        actionFeedback = "Guardado en $saved"
                                                    },
                                                )
                                                Icon(
                                                    Icons.Default.Share,
                                                    contentDescription = "Compartir respuesta",
                                                    tint = MbColors.TextMuted,
                                                    modifier = Modifier.size(15.dp).clickable {
                                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_TEXT, msg.content)
                                                        }
                                                        context.startActivity(Intent.createChooser(sendIntent, "Compartir respuesta"))
                                                    },
                                                )
                                                Icon(
                                                    Icons.AutoMirrored.Filled.VolumeUp,
                                                    contentDescription = "Escuchar",
                                                    tint = MbColors.TextMuted,
                                                    modifier = Modifier.size(16.dp).clickable { vm.voiceController.speakReply(msg.content) },
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(msg.content, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFF1F5FB))
                                    if (msg.attachmentPaths.isNotEmpty()) {
                                        Spacer(Modifier.height(6.dp))
                                        for (att in msg.attachmentPaths) {
                                            val f = remember(att) { File(att) }
                                            val bmp = remember(att) { BitmapCodec.loadBitmap(f)?.asImageBitmap() }
                                            if (bmp != null) {
                                                Image(
                                                    bitmap = bmp,
                                                    contentDescription = f.name,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(170.dp)
                                                        .padding(bottom = 4.dp)
                                                        .clip(RoundedCornerShape(10.dp)),
                                                    contentScale = ContentScale.Crop,
                                                )
                                            } else {
                                                Text("Adjunto: ${f.name}", style = MaterialTheme.typography.labelSmall, color = accentColor)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            pendingImage?.let { file ->
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MbColors.SurfaceElevated,
                    border = BorderStroke(1.dp, MbColors.Info.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val previewBmp = remember(file.absolutePath) { BitmapCodec.loadBitmap(file)?.asImageBitmap() }
                            if (previewBmp != null) {
                                Image(
                                    bitmap = previewBmp,
                                    contentDescription = file.name,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                            Text(
                                "Imagen lista: ${file.name}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MbColors.TextPrimary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            IconButton(onClick = { vm.clearPendingChatImage() }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Quitar imagen", tint = MbColors.TextMuted)
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            AssistChip(
                                enabled = !busy,
                                onClick = { vm.analyzePendingImage("describe") },
                                label = { Text("¿Qué es esto?", style = MaterialTheme.typography.labelSmall) },
                            )
                            AssistChip(
                                enabled = !busy,
                                onClick = { vm.analyzePendingImage("ocr") },
                                label = { Text("Leer texto (OCR)", style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            }

            activeChatDocument?.let { doc ->
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MbColors.SurfaceElevated,
                    border = BorderStroke(1.dp, MbColors.Info.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Description, contentDescription = null, tint = MbColors.Info, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${doc.title} (${doc.format} · ${doc.totalPages}p)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { vm.clearActiveChatDocument() }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Quitar documento activo", tint = MbColors.TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            AssistChip(
                                enabled = !busy,
                                onClick = { vm.runChatDocumentAction("summary") },
                                label = { Text("Resumir", style = MaterialTheme.typography.labelSmall) },
                            )
                            AssistChip(
                                enabled = !busy,
                                onClick = { vm.runChatDocumentAction("keypoints") },
                                label = { Text("Puntos clave", style = MaterialTheme.typography.labelSmall) },
                            )
                            AssistChip(
                                enabled = !busy,
                                onClick = { vm.runChatDocumentAction("flashcards") },
                                label = { Text("Tarjetas", style = MaterialTheme.typography.labelSmall) },
                            )
                            AssistChip(
                                enabled = !busy,
                                onClick = { vm.runChatDocumentAction("quiz") },
                                label = { Text("Quiz", style = MaterialTheme.typography.labelSmall) },
                            )
                            AssistChip(
                                enabled = !busy,
                                onClick = {
                                    vm.exportBookStudyToPdf(doc.id)
                                    actionFeedback = "Exportando guía de estudio PDF en slides/..."
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(14.dp), tint = MbColors.Warning)
                                },
                                label = { Text("PDF", style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            }

            actionFeedback?.let { fb ->
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                ) {
                    Text(fb, style = MaterialTheme.typography.labelSmall, color = MbColors.Success, modifier = Modifier.weight(1f))
                    Text(
                        "OK",
                        style = MaterialTheme.typography.labelSmall,
                        color = MbColors.TextMuted,
                        modifier = Modifier.clickable { actionFeedback = null }.padding(horizontal = 6.dp),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Grok-style Floating Capsule Composer
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color(0xFF121826),
                border = BorderStroke(1.dp, Color(0xFF253046)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    IconButton(onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Default.Add, contentDescription = "Adjuntar foto", tint = Color(0xFF93A3BC))
                    }
                    IconButton(onClick = { launchDocumentPicker() }) {
                        Icon(Icons.Default.UploadFile, contentDescription = "Adjuntar documento PDF o texto", tint = MbColors.Info)
                    }
                    Box(modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 10.dp)) {
                        if (input.isEmpty()) {
                            Text("Pregunta lo que quieras...", color = Color(0xFF7D8DA6), style = MaterialTheme.typography.bodyMedium)
                        }
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            textStyle = TextStyle(color = Color(0xFFF3F6FC), fontSize = 15.sp),
                            cursorBrush = SolidColor(accentColor),
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    IconButton(onClick = {
                        if (vm.voiceController.hasMicPermission()) vm.triggerVoiceDictation()
                        else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }) {
                        Icon(Icons.Default.Mic, contentDescription = "Dictar", tint = Color(0xFF93A3BC))
                    }
                    val canSend = !busy && (input.isNotBlank() || pendingImage != null)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (canSend) accentColor else Color(0xFF1F283A))
                            .clickable(enabled = canSend) {
                                val toSend = input
                                input = ""
                                vm.sendMessage(toSend)
                            },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Enviar",
                            tint = if (canSend) Color.White else Color(0xFF6B7B93),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

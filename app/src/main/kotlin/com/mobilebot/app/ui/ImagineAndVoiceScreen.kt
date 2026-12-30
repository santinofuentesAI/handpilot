package com.mobilebot.app.ui

import android.Manifest
import android.app.Activity
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.app.voice.VoicePipelinePhase
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelModality
import kotlinx.coroutines.delay
import java.io.File

/**
 * Beginner-friendly Noir Craft creative studio:
 * - Tab 0: Create AI images offline with 1-tap starter ideas, 1-tap model install, preview, and cancel.
 * - Tab 1: Voice hub with two clean modes:
 *     0) Transcribir: live real-time speech-to-text with copy/edit/clear/send + downloadable voice models.
 *     1) Modo llamada: full local Spanish voice call (STT -> Local AI -> Spanish TTS loop).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImagineAndVoiceScreen(
    vm: MobileBotViewModel,
    onNavigateTab: (Int) -> Unit = {},
) {
    val profile by vm.deviceProfile.collectAsState()
    val imagineOut by vm.imagineOutput.collectAsState()
    val imagineProgText by vm.imagineProgressText.collectAsState()
    val imagineProgFrac by vm.imagineProgressFraction.collectAsState()
    val generatedFile by vm.imagineResultFile.collectAsState()
    val gallery by vm.galleryImages.collectAsState()
    val initImageFile by vm.imagineInitImage.collectAsState()
    val voiceTelemetry by vm.voiceTelemetry.collectAsState()
    val callState by vm.voiceCallState.collectAsState()
    val ttsAutoRead by vm.ttsAutoRead.collectAsState()
    val busy by vm.isBusy.collectAsState()
    val bots by vm.bots.collectAsState()
    val themes by vm.themes.collectAsState()
    val selectedId by vm.selectedBotId.collectAsState()
    val installedIds by vm.installedModelIds.collectAsState()
    val downloadProgress by vm.downloadProgress.collectAsState()
    val downloadStatus by vm.downloadStatus.collectAsState()

    val selectedBot = bots.firstOrNull { it.id == selectedId } ?: bots.first()
    val selectedTheme = themes[selectedBot.id] ?: BotAvatarTheme()

    val clipboard = LocalClipboardManager.current
    val diffusionModels = remember {
        ModelCatalog.defaultModels.filter {
            it.modality == ModelModality.IMAGE_DIFFUSION && it.id != "bk-sdm-tiny-q40"
        }
    }
    var showAdvancedImage by remember { mutableStateOf(false) }
    var showAdvancedVoice by remember { mutableStateOf(false) }
    var studioMode by remember { mutableIntStateOf(0) }
    var voiceSubMode by remember { mutableIntStateOf(0) } // 0 = Transcribir, 1 = Modo llamada
    var previewImageFile by remember { mutableStateOf<File?>(null) }
    var imagePendingDelete by remember { mutableStateOf<File?>(null) }
    var modelPendingDelete by remember { mutableStateOf<LocalModelSpec?>(null) }
    var voiceFeedback by remember { mutableStateOf<String?>(null) }
    var prompt by remember { mutableStateOf("") }
    var negativePrompt by remember { mutableStateOf("borroso, baja calidad, artefactos") }
    val defaultDiffSpec = remember(profile.constraints.tier) {
        ModelCatalog.recommendedDiffusionModel(profile.constraints.tier)
    }
    var modelId by remember { mutableStateOf(defaultDiffSpec.id) }
    var res by remember {
        mutableIntStateOf((defaultDiffSpec.recommendedResolution ?: 512).coerceAtMost(profile.constraints.maxImageResolution))
    }
    var steps by remember { mutableIntStateOf(defaultDiffSpec.recommendedSteps ?: 1) }
    var strength by remember { mutableFloatStateOf(0.65f) }
    var seedText by remember { mutableStateOf("42") }
    var preferApi by remember { mutableStateOf(false) }

    // Auto-select the fastest already-installed diffusion model so users who downloaded one can generate right away
    LaunchedEffect(installedIds) {
        if (modelId !in installedIds) {
            val speedOrder = listOf("sdxs-512-q80", "sd-turbo-q80", "tiny-sd-q4k", "sd15-q40")
            val installedFastest = diffusionModels
                .filter { it.id in installedIds }
                .minByOrNull { spec -> speedOrder.indexOf(spec.id).let { if (it < 0) 99 else it } }
            if (installedFastest != null) {
                modelId = installedFastest.id
                res = (installedFastest.recommendedResolution ?: 512).coerceAtMost(profile.constraints.maxImageResolution)
                steps = installedFastest.recommendedSteps ?: 1
            }
        }
    }

    val activeDiffSpec = diffusionModels.firstOrNull { it.id == modelId } ?: diffusionModels.first()
    val isDiffInstalled = activeDiffSpec.id in installedIds
    val activeDiffDl = downloadProgress[activeDiffSpec.id]
    val activeDiffStatus = downloadStatus[activeDiffSpec.id]

    val starterIdeas = remember {
        listOf(
            "Paisaje al atardecer" to "montañas nevadas al atardecer con lago cristalino, fotografía realista",
            "Logo minimalista" to "logo minimalista moderno blanco y negro sobre fondo oscuro, diseño limpio",
            "Gato astronauta" to "gato astronauta flotando en el espacio, iluminación cinematográfica",
            "Retrato estudio" to "retrato artístico con luz suave de estudio, fondo negro minimalista",
        )
    }

    val img2imgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) vm.setImagineInitImageUri(uri)
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.startLiveVoiceTranscription()
    }

    val callMicPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.startVoiceCall()
    }

    val systemVoiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty().trim()
            if (spoken.isNotBlank()) {
                vm.voiceController.applyExternalTranscript(spoken, autoSendToChat = false)
                voiceFeedback = "Transcripción del sistema lista"
            }
        }
    }

    // Automatically switch to Modo Llamada view if a call is active
    LaunchedEffect(callState.isActive) {
        if (callState.isActive) {
            voiceSubMode = 1
        }
    }

    previewImageFile?.let { file ->
        MbImagePreviewDialog(
            file = file,
            onDismiss = { previewImageFile = null },
            onSaveToGallery = { vm.saveImageToDeviceGallery(file) },
            onSendToChat = {
                vm.setPendingChatImageFile(file)
                onNavigateTab(0)
            },
            onDelete = { vm.deleteGeneratedImage(file) },
        )
    }

    imagePendingDelete?.let { file ->
        MbConfirmDialog(
            title = "Eliminar imagen",
            message = "¿Eliminar '${file.name}' de tus imágenes recientes?",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteGeneratedImage(file) },
            onDismiss = { imagePendingDelete = null },
        )
    }

    modelPendingDelete?.let { spec ->
        MbConfirmDialog(
            title = "Eliminar modelo",
            message = "¿Eliminar ${spec.displayName}? Se liberarán ~${spec.diskSizeMb} MB de espacio.",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteInstalledModel(spec) },
            onDismiss = { modelPendingDelete = null },
        )
    }

    val generatedBitmap = rememberAsyncImageBitmap(generatedFile)
    val initBitmap = rememberAsyncImageBitmap(initImageFile)

    val sa3InstalledGlobal by vm.sa3Installed.collectAsState()
    val savedMicroApps by vm.savedMicroApps.collectAsState()
    var activeMicroAppHtml by remember { mutableStateOf<String?>(null) }
    var activeLabScreen by remember { mutableStateOf<String?>(null) }
    val anyDiffInstalled = diffusionModels.any { it.id in installedIds }

    activeMicroAppHtml?.let { htmlSource ->
        InteractiveArtifactDialog(
            htmlSource = htmlSource,
            onDismiss = { activeMicroAppHtml = null },
        )
    }

    if (activeLabScreen != null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MbColors.Bg),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MbColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = { activeLabScreen = null },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Volver a Estudio",
                        tint = MbColors.TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    if (activeLabScreen == "playground") "Playground IA (ONNX)" else "Oficina Pixel Art",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MbColors.TextPrimary,
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeLabScreen) {
                    "playground" -> PlaygroundScreen(vm)
                    "office" -> PixelOfficeScreen(
                        vm = vm,
                        onSendToMainChat = { prompt ->
                            vm.sendMessage(prompt)
                            onNavigateTab(0)
                        },
                    )
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MbColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Estudio",
                    fontSize = 24.sp,
                    letterSpacing = (-0.5).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MbColors.TextPrimary,
                )
                Text(
                    "Imagen, voz y música 100% en tu celular",
                    fontSize = 12.5.sp,
                    color = MbColors.TextMuted,
                )
            }
            MbBadge("100% Offline", MbColors.Success)
        }

        // Clean mode switcher with live local readiness dot for each engine
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MbColors.Surface)
                .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val modes = listOf(
                Triple(0, "Imagen", anyDiffInstalled),
                Triple(1, "Voz", true),
                Triple(2, "Música", sa3InstalledGlobal),
                Triple(3, "Apps", savedMicroApps.isNotEmpty()),
                Triple(4, "Lab", true),
            )
            modes.forEach { (idx, label, ready) ->
                val active = studioMode == idx
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) MbColors.SurfaceElevated else Color.Transparent)
                        .border(
                            width = if (active) 0.5.dp else 0.dp,
                            color = if (active) MbColors.Border else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .mbClickable(pressedScale = 0.96f) { studioMode = idx }
                        .padding(vertical = 9.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (ready) MbColors.Success else MbColors.TextMuted.copy(alpha = 0.45f)),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        label,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) MbColors.TextPrimary else MbColors.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        if (studioMode == 4) {
            MbCard(containerColor = MbColors.Surface) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MbSectionHeader(
                        title = "Laboratorio IA local",
                        subtitle = "Modelos experimentales y equipo de agentes que corren directo en tu celular.",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MbColors.SurfaceElevated)
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp))
                            .mbClickable(pressedScale = 0.98f) { activeLabScreen = "playground" }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Playground IA (ONNX)",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            MbBadge("ONNX", MbColors.Success)
                        }
                        Text(
                            "Prueba modelos ligeros en CPU: GNM v4 Lite (3D), TripoSR 3D, Silero VAD y PP-OCRv6.",
                            fontSize = 12.5.sp,
                            color = MbColors.TextSecondary,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MbColors.SurfaceElevated)
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp))
                            .mbClickable(pressedScale = 0.98f) { activeLabScreen = "office" }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Oficina Pixel Art",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            MbBadge("6 bots", MbColors.Info)
                        }
                        Text(
                            "Delega una tarea y mira cómo 6 mini-agentes se coordinan, reintentan y revisan el resultado.",
                            fontSize = 12.5.sp,
                            color = MbColors.TextSecondary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(48.dp))
        } else if (studioMode == 3) {
            // =========================================================================
            // GALERÍA DE MICRO-APPS OFFLINE (guardadas desde el chat o plantillas)
            // =========================================================================
            val starterPrompts = remember {
                listOf(
                    "Snake" to "hazme un juego de snake",
                    "Tres en raya" to "hazme un juego de tres en raya",
                    "Calculadora" to "crea una calculadora",
                    "Científica" to "crea una calculadora científica",
                    "Lanzar moneda" to "lanzar una moneda animada",
                    "Visor 3D" to "crea un visor 3d",
                    "Pomodoro" to "crea un pomodoro",
                )
            }

            if (savedMicroApps.isEmpty()) {
                MbCard(containerColor = MbColors.Surface) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        MbSectionHeader(
                            title = "Tus Mini-Apps",
                            subtitle = "Pide un juego o herramienta en el chat y toca el icono de guardar para tenerla aquí sin internet.",
                        )
                        starterPrompts.chunked(2).forEach { pair ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                pair.forEach { (label, promptText) ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MbColors.SurfaceElevated)
                                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp))
                                            .mbClickable(pressedScale = 0.96f) {
                                                val built = MicroAppBuilder.buildBuiltInMicroApp(promptText)
                                                if (built != null) {
                                                    vm.saveMicroApp(built.title, built.html)
                                                    activeMicroAppHtml = built.html
                                                }
                                            }
                                            .padding(14.dp),
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                                            Text("Abrir y guardar", fontSize = 11.5.sp, color = MbColors.Success)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                MbCard(containerColor = MbColors.Surface) {
                    MbSectionHeader(
                        title = "Tus Mini-Apps (${savedMicroApps.size})",
                        subtitle = "Toca cualquiera para abrirla en pantalla completa sin internet.",
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        savedMicroApps.chunked(2).forEach { pair ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                pair.forEach { app ->
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MbColors.SurfaceElevated)
                                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp))
                                            .mbClickable(pressedScale = 0.96f) { activeMicroAppHtml = app.html }
                                            .padding(12.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                app.title,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MbColors.TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Icon(
                                                Icons.Outlined.Delete,
                                                contentDescription = "Eliminar mini-app",
                                                tint = MbColors.TextMuted,
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .mbClickable { vm.deleteMicroApp(app.id) },
                                            )
                                        }
                                        Text(
                                            "Offline · Abrir",
                                            fontSize = 11.5.sp,
                                            color = MbColors.Success,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        } else if (studioMode == 2) {
            // =========================================================================
            // MODO MÚSICA OFFLINE (sa3.cpp + Stable Audio 3 Small-Music Q4_K_M)
            // =========================================================================
            val sa3Installed by vm.sa3Installed.collectAsState()
            val sa3Downloading by vm.sa3Downloading.collectAsState()
            val sa3Status by vm.sa3Status.collectAsState()
            val musicFile by vm.generatedMusicFile.collectAsState()
            var musicPrompt by remember { mutableStateOf("upbeat electronic lofi beat with warm synth") }
            var musicDuration by remember { mutableIntStateOf(6) }
            var isPlaying by remember { mutableStateOf(false) }
            val mediaPlayer = remember { android.media.MediaPlayer() }

            androidx.compose.runtime.DisposableEffect(Unit) {
                onDispose {
                    runCatching {
                        if (mediaPlayer.isPlaying) mediaPlayer.stop()
                        mediaPlayer.release()
                    }
                }
            }

            MbCard(containerColor = MbColors.Surface) {
                MbSectionHeader(
                    title = "Música offline",
                    subtitle = "Describe un ritmo o ambiente y genera audio estéreo sin internet.",
                    trailing = {
                        MbBadge(
                            text = if (sa3Installed) "Listo" else "685 MB",
                            color = if (sa3Installed) MbColors.Success else MbColors.TextSecondary,
                        )
                    },
                )
                if (!sa3Installed) {
                    Text(
                        "Requiere una descarga única (685 MB) para componer pistas directamente en tu teléfono.",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = MbColors.TextSecondary,
                    )
                    MbPrimaryButton(
                        text = if (sa3Downloading) "Descargando..." else "Descargar motor de música",
                        enabled = !sa3Downloading,
                        onClick = { vm.downloadSa3MusicBundle() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "Lo-fi chill" to "warm lo-fi hip hop beat with soft vinyl crackle",
                            "Piano suave" to "calm minimal piano melody for studying",
                            "Synthwave" to "retro synthwave bassline with soft pads",
                        ).forEach { (label, preset) ->
                            MbPillChip(
                                text = label,
                                selected = musicPrompt == preset,
                                onClick = { musicPrompt = preset },
                            )
                        }
                    }
                    MbTextField(
                        value = musicPrompt,
                        onValueChange = { musicPrompt = it },
                        placeholder = "Describe el estilo, instrumento o ambiente...",
                        singleLine = false,
                        minLines = 2,
                        maxLines = 4,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(6, 10, 15).forEach { sec ->
                            MbPillChip(
                                text = "${sec}s",
                                selected = musicDuration == sec,
                                onClick = { musicDuration = sec },
                            )
                        }
                    }
                    MbPrimaryButton(
                        text = if (busy) "Generando audio..." else "Generar pista (${musicDuration}s)",
                        enabled = !busy && musicPrompt.isNotBlank(),
                        onClick = { vm.generateMusicTrack(musicPrompt, durationSec = musicDuration.toDouble()) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "¿Falló la descarga o el audio? Reparar archivos",
                        fontSize = 11.5.sp,
                        color = MbColors.TextMuted,
                        modifier = Modifier
                            .mbClickable { vm.repairSa3MusicBundle() }
                            .padding(vertical = 2.dp),
                    )
                }
                sa3Status?.let { st ->
                    Text(
                        st,
                        fontSize = 12.5.sp,
                        color = if (st.startsWith("Error")) MbColors.Danger else MbColors.Success,
                    )
                }
                musicFile?.takeIf { it.isFile }?.let { wav ->
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    var currentPosMs by remember(wav.absolutePath) { mutableIntStateOf(0) }
                    var totalDurMs by remember(wav.absolutePath) { mutableIntStateOf(musicDuration * 1000) }
                    var isPrepared by remember(wav.absolutePath) { mutableStateOf(false) }
                    var playError by remember(wav.absolutePath) { mutableStateOf<String?>(null) }
                    var savedNotice by remember(wav.absolutePath) { mutableStateOf<String?>(null) }

                    LaunchedEffect(isPlaying, wav.absolutePath) {
                        while (isPlaying) {
                            runCatching {
                                if (mediaPlayer.isPlaying) {
                                    currentPosMs = mediaPlayer.currentPosition
                                    if (mediaPlayer.duration > 0) totalDurMs = mediaPlayer.duration
                                }
                            }
                            delay(150L)
                        }
                    }

                    fun fmtMs(ms: Int): String {
                        val s = (ms / 1000).coerceAtLeast(0)
                        return "%02d:%02d".format(s / 60, s % 60)
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MbColors.SurfaceElevated)
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    wav.name,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MbColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${wav.length() / 1024} KB · 44.1 kHz WAV",
                                    fontSize = 11.sp,
                                    color = MbColors.TextMuted,
                                )
                            }
                            Text(
                                "${fmtMs(currentPosMs)} / ${fmtMs(totalDurMs)}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MbColors.TextSecondary,
                            )
                        }

                        Slider(
                            value = if (totalDurMs > 0) (currentPosMs.toFloat() / totalDurMs.toFloat()).coerceIn(0f, 1f) else 0f,
                            onValueChange = { frac ->
                                val target = (frac * totalDurMs).toInt()
                                currentPosMs = target
                                if (isPrepared) {
                                    runCatching { mediaPlayer.seekTo(target) }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            MbPrimaryButton(
                                text = if (isPlaying) "Pausar" else if (isPrepared && currentPosMs > 0) "Seguir" else "Reproducir",
                                onClick = {
                                    playError = null
                                    runCatching {
                                        if (isPlaying) {
                                            mediaPlayer.pause()
                                            isPlaying = false
                                        } else {
                                            if (!isPrepared) {
                                                mediaPlayer.reset()
                                                mediaPlayer.setAudioAttributes(
                                                    android.media.AudioAttributes.Builder()
                                                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                                        .build()
                                                )
                                                mediaPlayer.setDataSource(wav.absolutePath)
                                                mediaPlayer.setOnCompletionListener {
                                                    isPlaying = false
                                                    currentPosMs = 0
                                                    runCatching { mediaPlayer.seekTo(0) }
                                                }
                                                mediaPlayer.setOnErrorListener { _, what, extra ->
                                                    isPlaying = false
                                                    isPrepared = false
                                                    playError = "Error de reproducción ($what/$extra)"
                                                    true
                                                }
                                                mediaPlayer.prepare()
                                                totalDurMs = mediaPlayer.duration.coerceAtLeast(1000)
                                                isPrepared = true
                                            }
                                            mediaPlayer.start()
                                            isPlaying = true
                                        }
                                    }.onFailure { err ->
                                        isPlaying = false
                                        isPrepared = false
                                        playError = "No se pudo reproducir: ${err.message}"
                                    }
                                },
                                modifier = Modifier.weight(1.3f),
                            )
                            MbSecondaryButton(
                                text = "Detener",
                                onClick = {
                                    runCatching {
                                        if (mediaPlayer.isPlaying) mediaPlayer.stop()
                                        mediaPlayer.reset()
                                    }
                                    isPlaying = false
                                    isPrepared = false
                                    currentPosMs = 0
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            MbSecondaryButton(
                                text = if (savedNotice != null) "Guardado ✓" else "Guardar WAV",
                                onClick = {
                                    val saved = runCatching {
                                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                            val vals = android.content.ContentValues().apply {
                                                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, wav.name)
                                                put(android.provider.MediaStore.Downloads.MIME_TYPE, "audio/wav")
                                                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/HandPilot")
                                            }
                                            val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, vals)
                                            if (uri != null) {
                                                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                                                    wav.inputStream().use { inp -> inp.copyTo(out) }
                                                }
                                                "Descargas/HandPilot/${wav.name}"
                                            } else null
                                        } else null
                                    }.getOrNull()
                                    savedNotice = saved ?: "Guardado en app"
                                },
                                modifier = Modifier.weight(1f),
                            )
                            MbSecondaryButton(
                                text = "Borrar pista",
                                onClick = {
                                    runCatching {
                                        if (mediaPlayer.isPlaying) mediaPlayer.stop()
                                        mediaPlayer.reset()
                                    }
                                    isPlaying = false
                                    isPrepared = false
                                    currentPosMs = 0
                                    savedNotice = null
                                    playError = null
                                    vm.deleteGeneratedMusicTrack()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        playError?.let { msg ->
                            Text(msg, fontSize = 11.5.sp, color = MbColors.Danger)
                        }
                        savedNotice?.let { msg ->
                            Text("Exportado en $msg", fontSize = 11.5.sp, color = MbColors.Success)
                        }
                    }
                }
            }
        } else if (studioMode == 0) {
            if (!preferApi && !isDiffInstalled) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MbColors.Surface)
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(18.dp)),
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MbColors.TextPrimary,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Text(
                        "Crea imágenes sin internet",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-0.3).sp,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        "Descarga el motor una sola vez para generar imágenes privadas en tu teléfono.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MbColors.TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (activeDiffDl != null) {
                        LinearProgressIndicator(
                            progress = { activeDiffDl },
                            modifier = Modifier.fillMaxWidth(0.85f).height(4.dp).clip(RoundedCornerShape(999.dp)),
                            color = MbColors.PureWhite,
                            trackColor = MbColors.SurfaceSoft,
                        )
                        Text(
                            activeDiffStatus ?: "Descargando motor...",
                            fontSize = 12.sp,
                            color = MbColors.TextSecondary,
                        )
                        MbSecondaryButton(
                            text = "Cancelar descarga",
                            leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = { vm.cancelModelDownload(activeDiffSpec.id) },
                            modifier = Modifier.fillMaxWidth(0.8f),
                        )
                    } else {
                        MbPrimaryButton(
                            text = "Descargar motor (${activeDiffSpec.diskSizeMb} MB)",
                            leadingIcon = {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(17.dp))
                            },
                            onClick = { vm.downloadModel(activeDiffSpec) },
                            modifier = Modifier.fillMaxWidth(0.82f),
                        )
                    }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    starterIdeas.forEach { (label, ideaPrompt) ->
                        MbPillChip(
                            text = label,
                            selected = prompt == ideaPrompt,
                            onClick = { prompt = ideaPrompt },
                        )
                    }
                }

                MbCard(containerColor = MbColors.Surface) {
                    MbTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        placeholder = "Describe la imagen que quieres crear...",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 5,
                    )
                    if (busy) {
                        MbSecondaryButton(
                            text = "Cancelar generación",
                            leadingIcon = {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            },
                            onClick = { vm.cancelImagineGeneration() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        MbPrimaryButton(
                            text = "Crear imagen",
                            enabled = prompt.isNotBlank(),
                            leadingIcon = {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(17.dp))
                            },
                            onClick = {
                                vm.runImagineGeneration(
                                    prompt = prompt,
                                    negativePrompt = negativePrompt,
                                    resolution = res,
                                    steps = steps,
                                    strength = strength,
                                    seed = seedText.toLongOrNull() ?: 42L,
                                    modelId = modelId,
                                    preferRemoteApi = preferApi,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                var imageElapsedSec by remember { mutableIntStateOf(0) }
                var lastImageDurationSec by remember { mutableIntStateOf(0) }
                LaunchedEffect(busy) {
                    if (busy) {
                        imageElapsedSec = 0
                        while (busy) {
                            kotlinx.coroutines.delay(1000L)
                            imageElapsedSec += 1
                            lastImageDurationSec = imageElapsedSec
                        }
                    }
                }
                if (busy || (imagineProgText != null && imagineProgFrac < 1f)) {
                    val pct = if (imagineProgFrac > 0.01f) (imagineProgFrac * 100f).toInt().coerceIn(1, 99) else (imageElapsedSec * 3).coerceIn(2, 92)
                    val mm = imageElapsedSec / 60
                    val ss = imageElapsedSec % 60
                    val timerLabel = "%02d:%02d".format(mm, ss)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MbColors.SurfaceElevated)
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(18.dp))
                            .padding(20.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "$pct%",
                                fontSize = 42.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.PureWhite,
                            )
                            Text(
                                imagineProgText ?: "Creando tu imagen offline...",
                                fontSize = 13.sp,
                                color = MbColors.TextSecondary,
                            )
                            LinearProgressIndicator(
                                progress = { pct / 100f },
                                modifier = Modifier.fillMaxWidth(0.78f).height(5.dp).clip(RoundedCornerShape(999.dp)),
                                color = MbColors.Success,
                                trackColor = MbColors.SurfaceSoft,
                            )
                            Text(
                                "Tiempo: $timerLabel",
                                fontSize = 12.sp,
                                color = MbColors.TextMuted,
                            )
                        }
                    }
                }
                imagineOut?.let {
                    Text(
                        if (lastImageDurationSec > 0 && !it.startsWith("Error:")) "$it · ${lastImageDurationSec}s" else it,
                        fontSize = 12.5.sp,
                        color = if (it.startsWith("Error:")) MbColors.Danger else MbColors.Success,
                    )
                }

                if (generatedBitmap != null && generatedFile != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(16.dp))
                            .mbClickable(pressedScale = 0.98f) { previewImageFile = generatedFile },
                    ) {
                        Image(
                            bitmap = generatedBitmap,
                            contentDescription = "Imagen generada (toca para previsualizar)",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xB3000000))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text("Ver completa", fontSize = 11.sp, color = MbColors.PureWhite)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MbPrimaryButton(
                            text = "Descargar",
                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                            onClick = { vm.saveImageToDeviceGallery(generatedFile!!) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            MbSecondaryButton(
                                text = "Variación",
                                onClick = { vm.useGeneratedImageAsImg2Img(generatedFile!!) },
                                modifier = Modifier.weight(1f),
                            )
                            MbSecondaryButton(
                                text = "Al chat",
                                onClick = {
                                    vm.setPendingChatImageFile(generatedFile!!)
                                    onNavigateTab(0)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            }

            if (gallery.isNotEmpty()) {
                MbCard {
                    MbSectionHeader(
                        title = "Tus imágenes recientes (${gallery.size})",
                        subtitle = "Toca para previsualizar o × para eliminar.",
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(gallery, key = { it.absolutePath }) { imgFile ->
                            val thumb = rememberAsyncImageBitmap(imgFile)
                            if (thumb != null) {
                                Box(modifier = Modifier.size(76.dp)) {
                                    Image(
                                        bitmap = thumb,
                                        contentDescription = imgFile.name,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(14.dp))
                                            .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp))
                                            .mbClickable(pressedScale = 0.94f) {
                                                vm.selectGalleryImage(imgFile)
                                                previewImageFile = imgFile
                                            },
                                        contentScale = ContentScale.Crop,
                                    )
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xCC000000))
                                            .mbClickable(pressedScale = 0.88f) { imagePendingDelete = imgFile },
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Eliminar imagen",
                                            tint = MbColors.PureWhite,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collapsed advanced controls so beginners never feel overwhelmed
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.mbClickable { showAdvancedImage = !showAdvancedImage }.padding(vertical = 4.dp),
            ) {
                Text(
                    if (showAdvancedImage) "Ocultar opciones avanzadas" else "Opciones avanzadas (modelo, calidad, imagen base)",
                    fontSize = 13.sp,
                    color = MbColors.TextSecondary,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (showAdvancedImage) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MbColors.TextMuted,
                    modifier = Modifier.size(17.dp),
                )
            }

            if (showAdvancedImage) {
                MbCard {
                    Text("Motor de imagen", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = MbColors.TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        diffusionModels.forEach { spec ->
                            val ok = spec.id in installedIds
                            MbPillChip(
                                text = if (ok) "${spec.displayName.substringBefore(" (")} ✓" else spec.displayName.substringBefore(" ("),
                                selected = !preferApi && modelId == spec.id,
                                onClick = {
                                    preferApi = false
                                    modelId = spec.id
                                    res = spec.recommendedResolution ?: 384
                                    steps = spec.recommendedSteps ?: 12
                                },
                            )
                        }
                    }
                    MbTextField(
                        value = negativePrompt,
                        onValueChange = { negativePrompt = it },
                        placeholder = "Qué evitar en la imagen (negative prompt)",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MbPillChip(text = "256px", selected = res == 256, onClick = { res = 256 })
                        MbPillChip(text = "384px", selected = res == 384, onClick = { res = 384 })
                        if (profile.constraints.maxImageResolution >= 512) {
                            MbPillChip(text = "512px", selected = res == 512, onClick = { res = 512 })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MbSecondaryButton(
                            text = if (initImageFile == null) "Usar foto base" else "Cambiar foto base",
                            onClick = {
                                img2imgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        )
                        if (initImageFile != null) {
                            MbSecondaryButton(text = "Quitar", onClick = { vm.clearImagineInitImage() })
                        }
                    }
                    if (initBitmap != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Image(
                                bitmap = initBitmap,
                                contentDescription = "Base",
                                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop,
                            )
                            Column(Modifier.weight(1f)) {
                                Text("Cambio sobre la foto: ${(strength * 100).toInt()}%", fontSize = 12.sp, color = MbColors.TextSecondary)
                                Slider(value = strength, onValueChange = { strength = it }, valueRange = 0.15f..0.95f)
                            }
                        }
                    }
                }
            }
        } else {
            // Voice Sub-mode Switcher: Transcribir | Llamada | Reunión (Offline Minutes + Tasks + PDF)
            MbSegmentedToggle(
                options = listOf("Transcribir", "Llamada", "Reunión"),
                selectedIndex = voiceSubMode,
                onSelect = { next ->
                    if (next != 1 && callState.isActive) {
                        vm.endVoiceCall()
                    }
                    voiceSubMode = next
                },
            )

            if (voiceSubMode == 2) {
                // =========================================================================
                // MODO REUNIÓN / CLASE OFFLINE -> MINUTA + TAREAS + CALENDARIO + PDF
                // =========================================================================
                val mRecording by vm.meetingRecording.collectAsState()
                val mTitle by vm.meetingTitle.collectAsState()
                val mElapsedSec by vm.meetingElapsedSec.collectAsState()
                val mPartial by vm.meetingPartialText.collectAsState()
                val mSegments by vm.meetingSegments.collectAsState()
                val mMinutes by vm.meetingMinutes.collectAsState()
                val mStatus by vm.meetingStatus.collectAsState()
                var manualNote by remember { mutableStateOf("") }

                val mTimerLabel = remember(mElapsedSec) {
                    "%02d:%02d".format(mElapsedSec / 60L, mElapsedSec % 60L)
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MbCard(
                        containerColor = MbColors.SurfaceElevated,
                        borderColor = if (mRecording) MbColors.Danger.copy(alpha = 0.55f) else MbColors.Border,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "Notas de reunión",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MbColors.TextPrimary,
                                )
                                Text(
                                    "Graba o escribe lo hablado para sacar un resumen y tareas.",
                                    fontSize = 12.sp,
                                    color = MbColors.TextMuted,
                                )
                            }
                            MbBadge(
                                text = if (mRecording) "● $mTimerLabel" else "${mSegments.size} notas",
                                color = if (mRecording) MbColors.Danger else MbColors.Success,
                            )
                        }

                        MbTextField(
                            value = mTitle,
                            onValueChange = { vm.setMeetingTitle(it) },
                            placeholder = "Nombre (ej. Clase de Física, Junta lunes)",
                        )

                        // Single obvious primary action row
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (mRecording) {
                                MbPrimaryButton(
                                    text = "Detener grabación",
                                    onClick = { vm.stopMeetingCapture() },
                                    modifier = Modifier.weight(1f),
                                )
                                MbSecondaryButton(
                                    text = if (voiceTelemetry.isMicMuted) "Activar" else "Silenciar",
                                    onClick = { vm.toggleMicMute() },
                                )
                            } else {
                                MbPrimaryButton(
                                    text = if (mSegments.isEmpty()) "Grabar" else "Seguir grabando",
                                    onClick = {
                                        if (vm.voiceController.hasMicPermission()) {
                                            vm.startMeetingCapture(mTitle)
                                        } else {
                                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                if (mSegments.isNotEmpty()) {
                                    MbSecondaryButton(
                                        text = "Borrar",
                                        onClick = { vm.clearMeetingSession() },
                                    )
                                }
                            }
                        }

                        // Clear live transcript area
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MbColors.SurfaceSoft)
                                .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            when {
                                mPartial.isNotBlank() -> {
                                    Text(
                                        "Escuchando: $mPartial",
                                        fontSize = 13.sp,
                                        color = MbColors.Success,
                                    )
                                }
                                mSegments.isNotEmpty() -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        mSegments.takeLast(8).forEach { seg ->
                                            Text(
                                                "${seg.timestampLabel} · ${seg.text}",
                                                fontSize = 12.5.sp,
                                                color = MbColors.TextPrimary,
                                            )
                                        }
                                    }
                                }
                                mRecording -> {
                                    Text(
                                        "Habla cerca del micrófono… tu voz aparecerá aquí en texto.",
                                        fontSize = 12.5.sp,
                                        color = MbColors.TextSecondary,
                                    )
                                }
                                else -> {
                                    Text(
                                        "Aún no hay texto. Toca \"Grabar\" o agrega una nota abajo.",
                                        fontSize = 12.5.sp,
                                        color = MbColors.TextMuted,
                                    )
                                }
                            }
                        }

                        // Optional manual note row
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MbTextField(
                                value = manualNote,
                                onValueChange = { manualNote = it },
                                placeholder = "Escribir nota manual (opcional)",
                                modifier = Modifier.weight(1f),
                            )
                            MbSecondaryButton(
                                text = "Añadir",
                                onClick = {
                                    if (manualNote.isNotBlank()) {
                                        vm.addManualMeetingNote(manualNote)
                                        manualNote = ""
                                    }
                                },
                            )
                        }

                        if (mSegments.isNotEmpty()) {
                            MbPrimaryButton(
                                text = "Crear resumen y tareas",
                                onClick = { vm.generateMeetingMinutes() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        mStatus?.let { st ->
                            Text(
                                st,
                                fontSize = 12.sp,
                                color = if (st.contains("requerido", ignoreCase = true) || st.contains("error", ignoreCase = true)) {
                                    MbColors.Danger
                                } else {
                                    MbColors.Success
                                },
                            )
                        }
                    }

                    mMinutes?.let { rep ->
                        MbCard(containerColor = MbColors.SurfaceElevated, borderColor = MbColors.Success.copy(alpha = 0.45f)) {
                            MbSectionHeader(
                                title = rep.title,
                                subtitle = "Minuta lista (${rep.segmentCount} fragmentos · 100% local)",
                                trailing = { MbBadge("Lista ✓", MbColors.Success) },
                            )
                            Text("Resumen Ejecutivo", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MbColors.PureWhite)
                            rep.summaryBullets.forEach { b ->
                                Text("• $b", fontSize = 12.5.sp, color = MbColors.TextSecondary)
                            }
                            if (rep.decisions.isNotEmpty()) {
                                Text("Acuerdos y Decisiones", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MbColors.PureWhite)
                                rep.decisions.forEach { d ->
                                    Text("✓ $d", fontSize = 12.5.sp, color = MbColors.Success)
                                }
                            }
                            if (rep.actionItems.isNotEmpty()) {
                                Text("Tareas Detectadas", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MbColors.PureWhite)
                                rep.actionItems.forEach { item ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "• ${item.title} (${item.whenHint})",
                                            fontSize = 12.sp,
                                            color = MbColors.TextPrimary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        MbPillChip(
                                            text = "Agendar",
                                            selected = false,
                                            onClick = { vm.scheduleMeetingTask(item) },
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                MbPrimaryButton(
                                    text = "Guardar PDF en Descargas",
                                    onClick = { vm.exportMeetingMinutesPdf() },
                                    modifier = Modifier.weight(1f),
                                )
                                MbSecondaryButton(
                                    text = "Copiar MD",
                                    onClick = { clipboard.setText(AnnotatedString(rep.markdownReport)) },
                                )
                            }
                        }
                    }
                }
            } else if (voiceSubMode == 1) {
                // =========================================================================
                // MODO LLAMADA LOCAL EN ESPAÑOL (STT -> IA local -> TTS español en bucle)
                // =========================================================================
                var elapsedSec by remember(callState.isActive, callState.startedAtMs) { mutableLongStateOf(0L) }
                LaunchedEffect(callState.isActive, callState.startedAtMs) {
                    if (callState.isActive && callState.startedAtMs > 0L) {
                        while (true) {
                            elapsedSec = ((System.currentTimeMillis() - callState.startedAtMs) / 1000L).coerceAtLeast(0L)
                            delay(1000)
                        }
                    } else {
                        elapsedSec = 0L
                    }
                }
                val timerText = remember(elapsedSec) {
                    val m = elapsedSec / 60
                    val s = elapsedSec % 60
                    "%02d:%02d".format(m, s)
                }

                val callAvatarState = when (callState.phase) {
                    VoiceCallPhase.SPEAKING -> "speaking"
                    VoiceCallPhase.THINKING -> "thinking"
                    VoiceCallPhase.LISTENING -> if (callState.liveUserPartial.isNotBlank()) "dictating" else "listening"
                    VoiceCallPhase.MUTED -> "idle"
                    VoiceCallPhase.PAUSED_SILENCE -> "listening"
                    VoiceCallPhase.IDLE -> "happy"
                }

                val phaseLabel = when (callState.phase) {
                    VoiceCallPhase.LISTENING -> "Te escucho..."
                    VoiceCallPhase.THINKING -> "Pensando respuesta..."
                    VoiceCallPhase.SPEAKING -> "${selectedBot.name} hablando"
                    VoiceCallPhase.MUTED -> "Micrófono silenciado"
                    VoiceCallPhase.PAUSED_SILENCE -> "En pausa · toca para hablar"
                    VoiceCallPhase.IDLE -> "Llamada local con ${selectedBot.name}"
                }

                val phaseBadgeColor = when (callState.phase) {
                    VoiceCallPhase.LISTENING, VoiceCallPhase.SPEAKING -> MbColors.Success
                    VoiceCallPhase.THINKING -> MbColors.Warning
                    VoiceCallPhase.MUTED, VoiceCallPhase.PAUSED_SILENCE -> MbColors.TextSecondary
                    VoiceCallPhase.IDLE -> MbColors.TextSecondary
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Call Header Status Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (callState.isActive) MbColors.Success else MbColors.TextMuted),
                            )
                            Text(
                                if (callState.isActive) "En llamada · $timerText" else "Llamada en español",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                        }
                        MbBadge(
                            text = if (callState.isActive) "100% local · ES" else "Sin internet",
                            color = phaseBadgeColor,
                        )
                    }

                    // Large Live Luminous Avatar
                    ProceduralAvatar(
                        config = vm.c.avatarConfig,
                        state = callAvatarState,
                        theme = selectedTheme,
                        seed = selectedBot.avatarSeed,
                        size = 148.dp,
                        maxFps = profile.constraints.avatarMaxFps,
                        raySamples = profile.constraints.avatarRaySamples,
                        voiceAudioLevel = if (callState.isActive) voiceTelemetry.waveLevel else 0.0,
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            phaseLabel,
                            fontSize = 21.sp,
                            letterSpacing = (-0.5).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            callState.statusText,
                            fontSize = 12.5.sp,
                            color = MbColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }

                    // Tactile Phone Call Controls
                    if (!callState.isActive) {
                        MbPrimaryButton(
                            text = "Llamar a ${selectedBot.name}",
                            leadingIcon = {
                                Icon(Icons.Rounded.Call, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                if (vm.voiceController.hasMicPermission()) vm.startVoiceCall()
                                else callMicPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Simula una llamada real: tu celular transcribe tu voz al instante, la IA local entiende tu pregunta y te responde hablando en español.",
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = MbColors.TextMuted,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp),
                        ) {
                            // Left: Mute / Unmute Microphone
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(if (callState.isMuted) MbColors.PureWhite else MbColors.SurfaceElevated)
                                        .border(0.75.dp, MbColors.Border, CircleShape)
                                        .mbClickable(pressedScale = 0.92f) { vm.toggleVoiceCallMute() },
                                ) {
                                    Icon(
                                        if (callState.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                        contentDescription = if (callState.isMuted) "Activar micrófono" else "Silenciar micrófono",
                                        tint = if (callState.isMuted) MbColors.PureBlack else MbColors.TextPrimary,
                                        modifier = Modifier.size(23.dp),
                                    )
                                }
                                Text(
                                    if (callState.isMuted) "Silenciado" else "Micro",
                                    fontSize = 11.5.sp,
                                    color = MbColors.TextSecondary,
                                )
                            }

                            // Center: Talk / Interrupt Bot Speech (Barge-In)
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .background(MbColors.PureWhite)
                                        .mbClickable(pressedScale = 0.92f) { vm.interruptAndListenInCall() },
                                ) {
                                    Icon(
                                        Icons.Rounded.Mic,
                                        contentDescription = "Hablar ahora",
                                        tint = MbColors.PureBlack,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                                Text(
                                    if (callState.phase == VoiceCallPhase.SPEAKING) "Interrumpir" else "Hablar",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MbColors.TextPrimary,
                                )
                            }

                            // Right: Hang Up
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(MbColors.Danger)
                                        .mbClickable(pressedScale = 0.92f) { vm.endVoiceCall() },
                                ) {
                                    Icon(
                                        Icons.Rounded.CallEnd,
                                        contentDescription = "Colgar llamada",
                                        tint = MbColors.PureWhite,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                Text(
                                    "Colgar",
                                    fontSize = 11.5.sp,
                                    color = MbColors.Danger,
                                )
                            }
                        }
                    }

                    // Live Subtitles & Recent Turns Card
                    if (callState.liveUserPartial.isNotBlank() || callState.turns.isNotEmpty()) {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Conversación en vivo",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MbColors.TextPrimary,
                                )
                                Text(
                                    "Ver en el chat →",
                                    fontSize = 12.sp,
                                    color = MbColors.TextSecondary,
                                    modifier = Modifier.mbClickable { onNavigateTab(0) },
                                )
                            }

                            if (callState.liveUserPartial.isNotBlank()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MbColors.SurfaceSoft)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    Text("Tú (en vivo)", fontSize = 11.sp, color = MbColors.Success, fontWeight = FontWeight.SemiBold)
                                    Text("… ${callState.liveUserPartial}", fontSize = 14.sp, color = MbColors.TextPrimary)
                                }
                            }

                            callState.turns.takeLast(5).forEach { turn ->
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (turn.isUser) MbColors.SurfaceSoft else MbColors.Surface)
                                        .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                ) {
                                    Text(
                                        if (turn.isUser) "Tú" else selectedBot.name,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (turn.isUser) MbColors.TextSecondary else MbColors.Success,
                                    )
                                    Text(
                                        turn.text,
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                        color = MbColors.TextPrimary,
                                    )
                                }
                            }
                        }
                    }

                    // Quick 1-tap spoken prompts (great for testing or noisy environments)
                    MbCard(containerColor = MbColors.Surface) {
                        Text(
                            "Pruebas rápidas por voz (o háblale directo)",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MbColors.TextSecondary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                "Hola, ¿cómo estás?",
                                "¿Qué hora es?",
                                "Calcula 20% de 450",
                                "Cuéntame un chiste",
                                "¿Qué puedes hacer?",
                            ).forEach { sample ->
                                MbPillChip(
                                    text = sample,
                                    enabled = callState.phase != VoiceCallPhase.THINKING,
                                    onClick = { vm.sendCallPromptManually(sample) },
                                )
                            }
                        }
                    }
                }
            } else {
                // =========================================================================
                // MODO TRANSCRIBIR (Live Real-Time Dictation + Downloadable Voice Models)
                // =========================================================================
                val isVoiceRunning = voiceTelemetry.phase == VoicePipelinePhase.LISTENING ||
                    voiceTelemetry.phase == VoicePipelinePhase.SPEECH_ACTIVE ||
                    voiceTelemetry.phase == VoicePipelinePhase.TRANSCRIBING
                val avatarState = when (voiceTelemetry.phase) {
                    VoicePipelinePhase.SPEAKING -> "speaking"
                    VoicePipelinePhase.SPEECH_ACTIVE, VoicePipelinePhase.LISTENING -> "dictating"
                    VoicePipelinePhase.TRANSCRIBING -> "thinking"
                    else -> "listening"
                }

                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProceduralAvatar(
                        config = vm.c.avatarConfig,
                        state = avatarState,
                        theme = selectedTheme,
                        seed = selectedBot.avatarSeed,
                        size = 114.dp,
                        maxFps = profile.constraints.avatarMaxFps,
                        raySamples = profile.constraints.avatarRaySamples,
                        voiceAudioLevel = voiceTelemetry.waveLevel,
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (isVoiceRunning) "Escuchando en vivo..." else "Transcribir con ${selectedBot.name}",
                            fontSize = 20.sp,
                            letterSpacing = (-0.4).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        Text(
                            voiceTelemetry.statusText,
                            fontSize = 12.5.sp,
                            color = MbColors.TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }

                    // Huge central tactile mic circle -> live real-time transcription!
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(if (isVoiceRunning) MbColors.Danger else MbColors.PureWhite)
                                .border(0.75.dp, MbColors.Border, CircleShape)
                                .mbClickable(pressedScale = 0.92f) {
                                    if (isVoiceRunning) vm.stopVoiceMic()
                                    else if (vm.voiceController.hasMicPermission()) vm.startLiveVoiceTranscription()
                                    else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                        ) {
                            Icon(
                                if (isVoiceRunning) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = if (isVoiceRunning) "Detener transcripción" else "Iniciar transcripción",
                                tint = if (isVoiceRunning) MbColors.PureWhite else MbColors.PureBlack,
                                modifier = Modifier.size(29.dp),
                            )
                        }
                        // Quick shortcut straight into Call Mode + Mic Mute toggle
                        MbSecondaryButton(
                            text = if (voiceTelemetry.isMicMuted) "Activar micro" else "Silenciar micro",
                            onClick = { vm.toggleMicMute() },
                        )
                        MbSecondaryButton(
                            text = "Llamar al bot",
                            leadingIcon = {
                                Icon(Icons.Rounded.Call, contentDescription = null, tint = MbColors.Success, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                voiceSubMode = 1
                                if (vm.voiceController.hasMicPermission()) vm.startVoiceCall()
                                else callMicPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                        )
                    }
                    Text(
                        if (isVoiceRunning) "Toca para detener" else "Toca el micrófono para transcribir en vivo o llama al bot",
                        fontSize = 12.sp,
                        color = MbColors.TextSecondary,
                    )

                    // Live editable/copyable/clearable transcription workspace
                    MbCard(containerColor = MbColors.SurfaceElevated) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Transcripción en pantalla",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            if (voiceTelemetry.partialTranscript.isNotBlank()) {
                                MbBadge("En vivo", MbColors.Success)
                            }
                        }

                        if (voiceTelemetry.partialTranscript.isNotBlank()) {
                            Text(
                                "… ${voiceTelemetry.partialTranscript}",
                                fontSize = 14.sp,
                                color = MbColors.Success,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        MbTextField(
                            value = voiceTelemetry.lastTranscript,
                            onValueChange = { vm.updateVoiceTranscript(it) },
                            placeholder = "Lo que digas aparecerá aquí al instante. También puedes pegar o editar texto...",
                            singleLine = false,
                            minLines = 3,
                            maxLines = 6,
                        )

                        val fullLiveText = listOf(voiceTelemetry.lastTranscript, voiceTelemetry.partialTranscript)
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString(" ")

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            MbSecondaryButton(
                                text = "Copiar",
                                enabled = fullLiveText.isNotBlank(),
                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                                onClick = {
                                    clipboard.setText(AnnotatedString(fullLiveText))
                                    voiceFeedback = "Transcripción copiada al portapapeles"
                                },
                                modifier = Modifier.weight(1f),
                            )
                            MbSecondaryButton(
                                text = "Borrar",
                                enabled = fullLiveText.isNotBlank(),
                                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                                onClick = {
                                    vm.clearVoiceTranscript()
                                    voiceFeedback = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        MbPrimaryButton(
                            text = "Enviar al chat",
                            enabled = fullLiveText.isNotBlank(),
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(15.dp)) },
                            onClick = {
                                vm.sendMessage(fullLiveText)
                                vm.clearVoiceTranscript()
                                onNavigateTab(0)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        voiceFeedback?.let {
                            Text(it, fontSize = 12.sp, color = MbColors.Success)
                        }
                    }

                    MbCard(containerColor = MbColors.Surface) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Leer respuestas en voz alta", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                                Text("El bot responde hablando en el chat", fontSize = 12.sp, color = MbColors.TextSecondary)
                            }
                            Switch(checked = ttsAutoRead, onCheckedChange = { vm.setTtsAutoRead(it) })
                        }
                    }

                    // Active Voice Engine + System Dictation fallback (zero wasted unlinked downloads)
                    MbCard(containerColor = MbColors.Surface) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Motor de voz activo", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                                Text("Reconocimiento Android en español + VAD C++20 · sin descargas extra", fontSize = 12.sp, color = MbColors.TextSecondary)
                            }
                            MbBadge("Activo ✓", MbColors.Success)
                        }
                        MbSecondaryButton(
                            text = "Dictado del sistema (alternativo)",
                            leadingIcon = { Icon(Icons.Rounded.Mic, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                runCatching {
                                    systemVoiceLauncher.launch(vm.voiceController.buildSystemVoiceDialogIntent("Habla para transcribir"))
                                }.onFailure {
                                    voiceFeedback = "No hay app de dictado de voz del sistema instalada."
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Si el micrófono en segundo plano se pausa en tu teléfono, usa 'Dictado del sistema' para transcripción inmediata y estable.",
                            fontSize = 11.5.sp,
                            color = MbColors.TextMuted,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.mbClickable { showAdvancedVoice = !showAdvancedVoice },
                    ) {
                        Text(
                            if (showAdvancedVoice) "Ocultar opciones avanzadas" else "Modo manos libres VAD C++20",
                            fontSize = 12.5.sp,
                            color = MbColors.TextMuted,
                        )
                        Icon(
                            if (showAdvancedVoice) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MbColors.TextMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (showAdvancedVoice) {
                        MbCard {
                            Text(
                                "Estado: ${voiceTelemetry.phase.name} · Voz española lista: ${if (voiceTelemetry.ttsReady) "Sí" else "Cargando"}",
                                fontSize = 12.sp,
                                color = MbColors.TextSecondary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MbSecondaryButton(text = "Escucha continua VAD", onClick = {
                                    if (vm.voiceController.hasMicPermission()) vm.startVoiceMic()
                                    else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                })
                                if (voiceTelemetry.phase == VoicePipelinePhase.SPEAKING) {
                                    MbSecondaryButton(text = "Silenciar", onClick = { vm.interruptVoice() })
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(48.dp))
    }
}

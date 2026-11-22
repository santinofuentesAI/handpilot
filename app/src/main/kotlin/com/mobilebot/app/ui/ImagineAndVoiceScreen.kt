package com.mobilebot.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.app.media.BitmapCodec
import com.mobilebot.app.voice.VoicePipelinePhase
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelModality
import com.mobilebot.runtime.ResilientModelDownloader

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImagineAndVoiceScreen(vm: MobileBotViewModel) {
    val profile by vm.deviceProfile.collectAsState()
    val imagineOut by vm.imagineOutput.collectAsState()
    val imagineProgText by vm.imagineProgressText.collectAsState()
    val imagineProgFrac by vm.imagineProgressFraction.collectAsState()
    val generatedFile by vm.imagineResultFile.collectAsState()
    val gallery by vm.galleryImages.collectAsState()
    val initImageFile by vm.imagineInitImage.collectAsState()
    val voiceTelemetry by vm.voiceTelemetry.collectAsState()
    val ttsAutoRead by vm.ttsAutoRead.collectAsState()
    val busy by vm.isBusy.collectAsState()
    val bots by vm.bots.collectAsState()
    val themes by vm.themes.collectAsState()
    val selectedId by vm.selectedBotId.collectAsState()

    val selectedBot = bots.firstOrNull { it.id == selectedId } ?: bots.first()
    val selectedTheme = themes[selectedBot.id] ?: BotAvatarTheme()

    val diffusionModels = remember { ModelCatalog.defaultModels.filter { it.modality == ModelModality.IMAGE_DIFFUSION } }
    val downloadProgress by vm.downloadProgress.collectAsState()
    var showAdvancedImage by remember { mutableStateOf(false) }
    var showAdvancedVoice by remember { mutableStateOf(false) }
    var studioMode by remember { mutableIntStateOf(0) } // 0 = Imágenes, 1 = Voz Companion
    var prompt by remember { mutableStateOf("gato cyberpunk en el espacio con luces neon") }
    var negativePrompt by remember { mutableStateOf("borroso, baja calidad, artefactos") }
    var modelId by remember { mutableStateOf(ModelCatalog.recommendedDiffusionModel(profile.constraints.tier).id) }
    var res by remember { mutableIntStateOf(384) }
    var steps by remember { mutableIntStateOf(12) }
    var strength by remember { mutableFloatStateOf(0.65f) }
    var seedText by remember { mutableStateOf("42") }
    var preferApi by remember { mutableStateOf(false) }
    val activeDiffSpec = diffusionModels.firstOrNull { it.id == modelId } ?: diffusionModels.first()
    val isDiffInstalled = ResilientModelDownloader.isInstalled(vm.c.modelsDir, activeDiffSpec)
    val activeDiffDl = downloadProgress[activeDiffSpec.id]

    val img2imgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) vm.setImagineInitImageUri(uri)
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.startVoiceMic()
    }

    val generatedBitmap = remember(generatedFile?.absolutePath, generatedFile?.lastModified()) {
        generatedFile?.let { BitmapCodec.loadBitmap(it)?.asImageBitmap() }
    }
    val initBitmap = remember(initImageFile?.absolutePath) {
        initImageFile?.let { BitmapCodec.loadBitmap(it)?.asImageBitmap() }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MbSegmentedToggle(
            options = listOf("Imágenes IA", "Voz Companion"),
            selectedIndex = studioMode,
            onSelect = { studioMode = it },
            accentColor = Color(selectedTheme.accentArgb),
        )

        // Simple Real Imagine Studio Card (Grok Imagine Dark Studio)
        if (studioMode == 0) MbCard(
            containerColor = MbColors.Surface,
            borderColor = MbColors.Border,
        ) {
                MbSectionHeader(
                    title = "Generador de Imágenes IA Real (C++20 / API)",
                    subtitle = if (preferApi) "Modo Cloud: usa /images/generations con la API del bot"
                    else if (isDiffInstalled) "Listo Offline: ${activeDiffSpec.displayName} ✓"
                    else "Motor real: ${activeDiffSpec.displayName} (falta descargar ${activeDiffSpec.diskSizeMb} MB)",
                    trailing = {
                        MbBadge(
                            text = if (isDiffInstalled || preferApi) "Listo ✓" else "${activeDiffSpec.diskSizeMb} MB",
                            color = if (isDiffInstalled || preferApi) MbColors.Success else MbColors.Info,
                        )
                    },
                )
                if (!preferApi && activeDiffSpec.bestForTasks.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        activeDiffSpec.bestForTasks.forEach { tag ->
                            MbBadge(tag, Color(0xFF94A3B8))
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    diffusionModels.take(3).forEach { spec ->
                        val ok = ResilientModelDownloader.isInstalled(vm.c.modelsDir, spec)
                        FilterChip(
                            selected = !preferApi && modelId == spec.id,
                            onClick = {
                                preferApi = false
                                modelId = spec.id
                                res = spec.recommendedResolution ?: 384
                                steps = spec.recommendedSteps ?: 12
                            },
                            label = {
                                val badge = if (ok) " ✓" else " (${spec.diskSizeMb}MB)"
                                Text(spec.displayName.substringBefore(" (") + badge)
                            },
                        )
                    }
                    FilterChip(
                        selected = preferApi,
                        onClick = { preferApi = true },
                        label = { Text("API Remota HD") },
                    )
                }

                if (!preferApi && !isDiffInstalled) {
                    OutlinedButton(
                        onClick = { vm.downloadModel(activeDiffSpec) },
                        enabled = activeDiffDl == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (activeDiffDl != null) "Descargando ${activeDiffSpec.displayName.substringBefore(" (")}: ${(activeDiffDl * 100).toInt()}%"
                            else "Descargar ${activeDiffSpec.displayName.substringBefore(" (")} (${activeDiffSpec.diskSizeMb} MB · GGUF real)"
                        )
                    }
                    if (activeDiffDl != null) {
                        LinearProgressIndicator(progress = { activeDiffDl }, modifier = Modifier.fillMaxWidth())
                    }
                }

                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("Describe la imagen que quieres crear...") },
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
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
                    enabled = !busy && prompt.isNotBlank() && (preferApi || isDiffInstalled),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            busy -> "Creando imagen..."
                            !preferApi && !isDiffInstalled -> "Descarga un modelo o activa API Remota"
                            else -> "Crear Imagen Real"
                        }
                    )
                }

                if (imagineProgText != null && imagineProgFrac < 1f) {
                    Text(imagineProgText!!, style = MaterialTheme.typography.labelSmall)
                    LinearProgressIndicator(progress = { imagineProgFrac }, modifier = Modifier.fillMaxWidth())
                }
                imagineOut?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF00D2A0)) }

                if (generatedBitmap != null && generatedFile != null) {
                    Image(
                        bitmap = generatedBitmap,
                        contentDescription = "Imagen Generada",
                        modifier = Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.useGeneratedImageAsImg2Img(generatedFile!!) }) {
                            Text("Variar (img2img)")
                        }
                        OutlinedButton(onClick = { vm.setPendingChatImageFile(generatedFile!!) }) {
                            Text("Enviar al Chat")
                        }
                    }
                }

                if (gallery.isNotEmpty()) {
                    Text("Galería reciente (${gallery.size})", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(gallery, key = { it.absolutePath }) { imgFile ->
                            val thumb = remember(imgFile.absolutePath, imgFile.lastModified()) {
                                BitmapCodec.loadBitmap(imgFile)?.asImageBitmap()
                            }
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb,
                                    contentDescription = imgFile.name,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { vm.selectGalleryImage(imgFile) },
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }
                    }
                }

                TextButton(onClick = { showAdvancedImage = !showAdvancedImage }) {
                    Icon(if (showAdvancedImage) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAdvancedImage) "Ocultar Opciones Avanzadas" else "Opciones Avanzadas (Modelos GGUF, Seed, img2img)")
                }

                if (showAdvancedImage) {
                    Text(
                        "RAM libre: ${profile.memory.availableRamMb} MB · Límite equipo: ${profile.constraints.maxImageResolution}px",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        diffusionModels.forEach { spec ->
                            val ok = ResilientModelDownloader.isInstalled(vm.c.modelsDir, spec)
                            FilterChip(
                                selected = !preferApi && modelId == spec.id,
                                onClick = {
                                    preferApi = false
                                    modelId = spec.id
                                    res = spec.recommendedResolution ?: 384
                                    steps = spec.recommendedSteps ?: 12
                                },
                                label = { Text(if (ok) "${spec.displayName} ✓" else spec.displayName) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = negativePrompt,
                        onValueChange = { negativePrompt = it },
                        label = { Text("Negative prompt") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = res == 256, onClick = { res = 256; steps = 4 }, label = { Text("256px") })
                        FilterChip(selected = res == 384, onClick = { res = 384; steps = 4 }, label = { Text("384px") })
                        if (profile.constraints.maxImageResolution >= 512) {
                            FilterChip(selected = res == 512, onClick = { res = 512; steps = 6 }, label = { Text("512px") })
                        }
                        OutlinedTextField(
                            value = seedText,
                            onValueChange = { s -> seedText = s.filter { it.isDigit() }.take(9) },
                            label = { Text("Seed") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = {
                            img2imgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }) {
                            Text(if (initImageFile == null) "Subir base img2img" else "Cambiar base")
                        }
                        if (initImageFile != null) {
                            OutlinedButton(onClick = { vm.clearImagineInitImage() }) { Text("Quitar") }
                        }
                    }
                    if (initBitmap != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Image(
                                bitmap = initBitmap,
                                contentDescription = "Base img2img",
                                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop,
                            )
                            Column(Modifier.weight(1f)) {
                                Text("Fuerza img2img: ${(strength * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                                Slider(value = strength, onValueChange = { strength = it }, valueRange = 0.15f..0.95f)
                            }
                        }
                    }
                }
        }

        // Grok Voice Companion Stage Card
        if (studioMode == 1) Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0E131E)),
            border = BorderStroke(1.dp, Color(selectedTheme.accentArgb).copy(alpha = 0.36f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val isVoiceRunning = voiceTelemetry.phase != VoicePipelinePhase.IDLE &&
                voiceTelemetry.phase != VoicePipelinePhase.PERMISSION_REQUIRED
            val avatarState = when (voiceTelemetry.phase) {
                VoicePipelinePhase.SPEAKING -> "speaking"
                VoicePipelinePhase.SPEECH_ACTIVE, VoicePipelinePhase.LISTENING -> "dictating"
                VoicePipelinePhase.TRANSCRIBING -> "thinking"
                else -> "listening"
            }

            Column(
                Modifier.padding(14.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Modo Voz Companion · ${selectedBot.name}", fontWeight = FontWeight.SemiBold)
                ProceduralAvatar(
                    config = vm.c.avatarConfig,
                    state = avatarState,
                    theme = selectedTheme,
                    seed = selectedBot.avatarSeed,
                    size = 124.dp,
                    maxFps = profile.constraints.avatarMaxFps,
                    raySamples = profile.constraints.avatarRaySamples,
                    voiceAudioLevel = voiceTelemetry.waveLevel,
                )
                Text(voiceTelemetry.statusText, style = MaterialTheme.typography.bodySmall)
                if (voiceTelemetry.lastTranscript.isNotBlank()) {
                    Text("Dijiste: \"${voiceTelemetry.lastTranscript}\"", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Leer respuestas en voz alta", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = ttsAutoRead, onCheckedChange = { vm.setTtsAutoRead(it) })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (isVoiceRunning) vm.stopVoiceMic()
                        else if (vm.voiceController.hasMicPermission()) vm.startVoiceMic()
                        else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }) {
                        Text(if (isVoiceRunning) "Detener Mic" else "Hablar (Mic)")
                    }
                    OutlinedButton(onClick = {
                        if (vm.voiceController.hasMicPermission()) vm.triggerVoiceDictation()
                        else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }) {
                        Text("Dictado Rápido")
                    }
                }

                TextButton(onClick = { showAdvancedVoice = !showAdvancedVoice }) {
                    Icon(if (showAdvancedVoice) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAdvancedVoice) "Ocultar Diagnóstico Voz" else "Diagnóstico Técnico de Audio")
                }

                if (showAdvancedVoice) {
                    Text(
                        "Fase: ${voiceTelemetry.phase.name} · TTS: ${if (voiceTelemetry.ttsReady) "OK" else "..."} · Barge-ins: ${voiceTelemetry.bargeInCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.runDiagnosticVadPulse() }) { Text("Probar Tono VAD + WAV") }
                        if (voiceTelemetry.phase == VoicePipelinePhase.SPEAKING) {
                            OutlinedButton(onClick = { vm.interruptVoice() }) { Text("Callar TTS") }
                        }
                    }
                }
            }
        }
    }
}

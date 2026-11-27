package com.mobilebot.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.runtime.CompatibilityStatus
import com.mobilebot.runtime.DeviceTier
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelModality

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelHubScreen(vm: MobileBotViewModel) {
    val profile by vm.deviceProfile.collectAsState()
    val downloads by vm.downloadProgress.collectAsState()
    val downloadStatus by vm.downloadStatus.collectAsState()
    val downloadErrors by vm.downloadErrors.collectAsState()
    val installedIds by vm.installedModelIds.collectAsState()
    val customModels by vm.customModels.collectAsState()
    val isImportingCustom by vm.isImportingCustomModel.collectAsState()
    val customImportStatus by vm.customModelImportStatus.collectAsState()
    val hubFeedback by vm.modelHubFeedback.collectAsState()
    val bots by vm.bots.collectAsState()
    val selectedBotId by vm.selectedBotId.collectAsState()

    val activeBot = bots.firstOrNull { it.id == selectedBotId } ?: bots.firstOrNull()
    var kitTab by remember { mutableIntStateOf(0) } // 0 = Ultra Ligero, 1 = Recomendado, 2 = Personalizado
    var filterTab by remember { mutableIntStateOf(0) }
    var onlyCompatible by remember { mutableStateOf(true) }
    var pendingDeleteModel by remember { mutableStateOf<LocalModelSpec?>(null) }
    var showImportGguf by remember { mutableStateOf(false) }
    var customGgufName by remember { mutableStateOf("") }
    var customGgufUrl by remember { mutableStateOf("") }

    val ggufFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            vm.importLocalGgufModel(uri, customDisplayName = customGgufName)
            customGgufName = ""
        }
    }

    val starterModels = remember { ModelCatalog.defaultModels.filter { it.isBundledStarter } }
    val downloadableModels = remember(customModels) {
        // Hide unlinked Sherpa-ONNX voice bundles and incompatible BK-SDM-Tiny (outputs noise in sd.cpp)
        customModels + ModelCatalog.defaultModels.filterNot {
            it.isBundledStarter ||
                it.id == "bk-sdm-tiny-q40" ||
                it.modality == ModelModality.AUDIO_STT ||
                it.modality == ModelModality.AUDIO_TTS ||
                it.modality == ModelModality.AUDIO_VAD
        }
    }

    val ultraLightText = remember {
        ModelCatalog.defaultModels.firstOrNull { it.id == "qwen3-0.6b-q4km" }
            ?: ModelCatalog.recommendedTextModel(DeviceTier.TIER_ULTRA_LITE)
    }
    val recText = remember(profile.constraints.tier) { ModelCatalog.recommendedTextModel(profile.constraints.tier) }
    val recImg = remember(profile.constraints.tier) { ModelCatalog.recommendedDiffusionModel(profile.constraints.tier) }
    val ultraLightInstalled = ultraLightText.id in installedIds
    val recTextInstalled = recText.id in installedIds
    val recImgInstalled = recImg.id in installedIds

    var customSelectedIds by remember {
        mutableStateOf(setOf(ultraLightText.id))
    }

    pendingDeleteModel?.let { spec ->
        MbConfirmDialog(
            title = "Eliminar modelo",
            message = "¿Quieres borrar ${spec.displayName}? Se liberarán ~${spec.diskSizeMb} MB en tu teléfono.",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteInstalledModel(spec) },
            onDismiss = { pendingDeleteModel = null },
        )
    }

    val filteredDownloadables = remember(filterTab, onlyCompatible, downloadableModels, profile) {
        downloadableModels.filter { spec ->
            val modalityOk = when (filterTab) {
                1 -> spec.modality == ModelModality.TEXT_LLM || spec.modality == ModelModality.TEXT_EMBEDDING
                2 -> spec.modality == ModelModality.IMAGE_DIFFUSION
                3 -> spec.modality == ModelModality.AUDIO_STT ||
                    spec.modality == ModelModality.AUDIO_TTS ||
                    spec.modality == ModelModality.VISION_VLM
                else -> true
            }
            val ramOk = !onlyCompatible || ModelCatalog.evaluateCompatibility(spec, profile) != CompatibilityStatus.BLOCKED_OOM_RISK
            modalityOk && ramOk
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MbColors.Bg).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Minimal Monochrome Status Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Modelos locales",
                        fontSize = 22.sp,
                        letterSpacing = (-0.5).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    MbBadge("${installedIds.size} listos", MbColors.Success)
                }
                Text(
                    "Tu celular tiene ${profile.memory.totalRamMb} MB de RAM (${profile.memory.availableRamMb} MB libres) · Todo funciona sin internet.",
                    fontSize = 12.5.sp,
                    color = MbColors.TextSecondary,
                )
                hubFeedback?.let { fb ->
                    Spacer(Modifier.height(4.dp))
                    Text(fb, fontSize = 12.5.sp, color = MbColors.Success, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Global Active Downloads Banner with 1-tap Cancel All
        if (downloads.isNotEmpty()) {
            item(key = "active-downloads-banner") {
                val activeCount = downloads.size
                val avgProgress = downloads.values.average().toFloat().coerceIn(0f, 1f)
                val firstStatus = downloadStatus.values.firstOrNull { it.isNotBlank() }
                    ?: "Descargando en segundo plano..."
                MbCard(
                    containerColor = MbColors.SurfaceElevated,
                    borderColor = MbColors.PureWhite.copy(alpha = 0.25f),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                if (activeCount == 1) "1 descarga en curso" else "$activeCount descargas en curso",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            Text(firstStatus, fontSize = 12.sp, color = MbColors.TextSecondary)
                        }
                        Spacer(Modifier.width(8.dp))
                        MbSecondaryButton(
                            text = if (activeCount == 1) "Cancelar" else "Cancelar todo",
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = MbColors.TextPrimary,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            onClick = { vm.cancelAllDownloads() },
                        )
                    }
                    LinearProgressIndicator(
                        progress = { avgProgress },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                        color = MbColors.PureWhite,
                        trackColor = MbColors.SurfaceSoft,
                    )
                }
            }
        }

        // 3-Kit Beginner-Friendly Selector Card: Ultra Ligero · Recomendado · Personalizado
        item(key = "kits-card") {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                MbSectionHeader(
                    title = "Kits rápidos para empezar",
                    subtitle = "Elige el más ligero, el recomendado para tu celular o arma tu propio kit.",
                )
                MbSegmentedToggle(
                    options = listOf("Ultra Ligero", "Recomendado", "Personalizado"),
                    selectedIndex = kitTab,
                    onSelect = { kitTab = it },
                )

                when (kitTab) {
                    // 0: Ultra Ligero (smallest possible offline download)
                    0 -> {
                        val ultraProg = downloads[ultraLightText.id]
                        val ultraStatus = downloadStatus[ultraLightText.id]
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    ultraLightText.displayName.substringBefore(" ("),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MbColors.TextPrimary,
                                )
                                MbBadge("Solo ${ultraLightText.diskSizeMb} MB", MbColors.Success)
                            }
                            Text(
                                "La descarga más rápida y liviana de toda la app. Ideal para empezar en segundos con chat IA 100% sin internet y ocupar muy poco espacio.",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = MbColors.TextSecondary,
                            )
                            if (ultraProg != null) {
                                LinearProgressIndicator(
                                    progress = { ultraProg },
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                                    color = MbColors.PureWhite,
                                    trackColor = MbColors.SurfaceSoft,
                                )
                                if (!ultraStatus.isNullOrBlank()) {
                                    Text(ultraStatus, fontSize = 12.sp, color = MbColors.TextPrimary)
                                }
                                MbSecondaryButton(
                                    text = "Cancelar descarga",
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = { vm.cancelModelDownload(ultraLightText.id) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                MbPrimaryButton(
                                    text = if (ultraLightInstalled) {
                                        "Ultra Ligero listo · Activar ahora"
                                    } else {
                                        "Descargar Ultra Ligero (${ultraLightText.diskSizeMb} MB)"
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (ultraLightInstalled) Icons.Rounded.Check else Icons.Rounded.Bolt,
                                            contentDescription = null,
                                            tint = MbColors.PureBlack,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    },
                                    onClick = { vm.installUltraLightKit() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    // 1: Recomendado para tu teléfono
                    1 -> {
                        val bothInstalled = recTextInstalled && recImgInstalled
                        val textDownloading = downloads[recText.id] != null
                        val imgDownloading = downloads[recImg.id] != null
                        val anyDownloading = textDownloading || imgDownloading
                        val pendingMb = (if (recTextInstalled) 0 else recText.diskSizeMb) +
                            (if (recImgInstalled) 0 else recImg.diskSizeMb)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "${recText.displayName.substringBefore(" (")} + ${recImg.displayName.substringBefore(" (")}",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            Text(
                                "Elegido según la memoria de tu celular para tener chat IA y generación de imágenes sin internet.",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = MbColors.TextSecondary,
                            )
                            if (anyDownloading) {
                                MbSecondaryButton(
                                    text = "Cancelar descarga del kit",
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        vm.cancelModelDownload(recText.id)
                                        vm.cancelModelDownload(recImg.id)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                MbPrimaryButton(
                                    text = if (bothInstalled) {
                                        "Kit listo · Activar ahora"
                                    } else {
                                        "Instalar kit completo ($pendingMb MB)"
                                    },
                                    leadingIcon = {
                                        Icon(
                                            if (bothInstalled) Icons.Rounded.Check else Icons.Rounded.Download,
                                            contentDescription = null,
                                            tint = MbColors.PureBlack,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    },
                                    onClick = { vm.installRecommendedPack() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                MbSecondaryButton(
                                    text = when {
                                        textDownloading -> "Cancelar chat"
                                        recTextInstalled -> "Usar chat ✓"
                                        else -> "Solo chat (${recText.diskSizeMb} MB)"
                                    },
                                    onClick = {
                                        when {
                                            textDownloading -> vm.cancelModelDownload(recText.id)
                                            recTextInstalled -> vm.activateModelForCurrentBot(recText)
                                            else -> vm.downloadModel(recText, autoActivate = true)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                MbSecondaryButton(
                                    text = when {
                                        imgDownloading -> "Cancelar imagen"
                                        recImgInstalled -> "Imagen ✓"
                                        else -> "Solo imagen (${recImg.diskSizeMb} MB)"
                                    },
                                    onClick = {
                                        when {
                                            imgDownloading -> vm.cancelModelDownload(recImg.id)
                                            recImgInstalled -> vm.activateModelForCurrentBot(recImg)
                                            else -> vm.downloadModel(recImg)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    // 2: Personalizado — user picks exactly what to install
                    else -> {
                        val compatibleDownloadables = remember(downloadableModels, profile) {
                            downloadableModels.filter {
                                ModelCatalog.evaluateCompatibility(it, profile) != CompatibilityStatus.BLOCKED_OOM_RISK
                            }
                        }
                        val chatChoices = remember(compatibleDownloadables) {
                            compatibleDownloadables.filter { it.modality == ModelModality.TEXT_LLM }
                        }
                        val imageChoices = remember(compatibleDownloadables) {
                            compatibleDownloadables.filter { it.modality == ModelModality.IMAGE_DIFFUSION }
                        }
                        val voiceVisionChoices = remember(compatibleDownloadables) {
                            compatibleDownloadables.filter {
                                it.modality == ModelModality.AUDIO_STT ||
                                    it.modality == ModelModality.AUDIO_TTS ||
                                    it.modality == ModelModality.VISION_VLM
                            }
                        }
                        val selectedSpecs = downloadableModels.filter { it.id in customSelectedIds }
                        val pendingSpecs = selectedSpecs.filterNot { it.id in installedIds }
                        val pendingMb = pendingSpecs.sumOf { it.diskSizeMb }
                        val anyCustomDownloading = selectedSpecs.any { downloads[it.id] != null }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "Toca los modelos que quieras incluir en tu kit. Solo se descargará lo que aún no tengas.",
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp,
                                color = MbColors.TextSecondary,
                            )

                            CustomKitGroup(
                                label = "1. Chat IA (elige los que quieras)",
                                specs = chatChoices,
                                selectedIds = customSelectedIds,
                                installedIds = installedIds,
                                onToggle = { id ->
                                    customSelectedIds = if (id in customSelectedIds) customSelectedIds - id else customSelectedIds + id
                                },
                            )
                            CustomKitGroup(
                                label = "2. Crear imágenes",
                                specs = imageChoices,
                                selectedIds = customSelectedIds,
                                installedIds = installedIds,
                                onToggle = { id ->
                                    customSelectedIds = if (id in customSelectedIds) customSelectedIds - id else customSelectedIds + id
                                },
                            )
                            if (voiceVisionChoices.isNotEmpty()) {
                                CustomKitGroup(
                                    label = "3. Voz y visión (opcional)",
                                    specs = voiceVisionChoices,
                                    selectedIds = customSelectedIds,
                                    installedIds = installedIds,
                                    onToggle = { id ->
                                        customSelectedIds = if (id in customSelectedIds) customSelectedIds - id else customSelectedIds + id
                                    },
                                )
                            }

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (selectedSpecs.isEmpty()) "Ningún modelo elegido"
                                    else "${selectedSpecs.size} elegidos · Por descargar: $pendingMb MB",
                                    fontSize = 12.sp,
                                    color = MbColors.TextSecondary,
                                )
                                if (customSelectedIds.isNotEmpty()) {
                                    Text(
                                        "Limpiar",
                                        fontSize = 12.sp,
                                        color = MbColors.TextPrimary,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.mbClickable { customSelectedIds = emptySet() },
                                    )
                                }
                            }

                            if (anyCustomDownloading) {
                                MbSecondaryButton(
                                    text = "Cancelar mi kit",
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        selectedSpecs.forEach { vm.cancelModelDownload(it.id) }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                MbPrimaryButton(
                                    text = when {
                                        selectedSpecs.isEmpty() -> "Elige al menos 1 modelo"
                                        pendingSpecs.isEmpty() -> "Activar mi kit (ya instalado)"
                                        else -> "Instalar mi kit ($pendingMb MB)"
                                    },
                                    enabled = selectedSpecs.isNotEmpty(),
                                    leadingIcon = {
                                        Icon(
                                            if (pendingSpecs.isEmpty() && selectedSpecs.isNotEmpty()) Icons.Rounded.Check else Icons.Rounded.Download,
                                            contentDescription = null,
                                            tint = MbColors.PureBlack,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    },
                                    onClick = { vm.installCustomKit(selectedSpecs) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Import Own Custom GGUF Card (Local file streaming OR direct HTTPS Hugging Face URL)
        item(key = "import-custom-gguf-card") {
            MbCard(containerColor = MbColors.Surface) {
                Row(
                    Modifier.fillMaxWidth().mbClickable { showImportGguf = !showImportGguf },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Importar tu propio modelo (.gguf)",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        Text(
                            "Carga un archivo .gguf desde tu teléfono o pega un enlace HTTPS de Hugging Face.",
                            fontSize = 12.sp,
                            color = MbColors.TextSecondary,
                        )
                    }
                    Icon(
                        if (showImportGguf) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MbColors.TextMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }

                if (showImportGguf) {
                    MbTextField(
                        value = customGgufName,
                        onValueChange = { customGgufName = it },
                        placeholder = "Nombre para tu modelo (opcional)",
                    )
                    MbPrimaryButton(
                        text = if (isImportingCustom) "Importando GGUF..." else "Elegir archivo .gguf del teléfono",
                        enabled = !isImportingCustom,
                        leadingIcon = {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp))
                        },
                        onClick = { ggufFilePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MbTextField(
                        value = customGgufUrl,
                        onValueChange = { customGgufUrl = it },
                        placeholder = "O pega enlace HTTPS directo (https://huggingface.co/.../modelo.gguf)",
                    )
                    MbSecondaryButton(
                        text = "Descargar GGUF desde enlace HTTPS",
                        enabled = !isImportingCustom && customGgufUrl.isNotBlank(),
                        leadingIcon = {
                            Icon(Icons.Rounded.Link, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp))
                        },
                        onClick = {
                            vm.importCustomGgufFromUrl(customGgufUrl, customGgufName)
                            customGgufUrl = ""
                            customGgufName = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    customImportStatus?.let { st ->
                        Text(
                            st,
                            fontSize = 12.sp,
                            color = if (st.startsWith("Error") || st.startsWith("Bloqueado")) MbColors.Danger else MbColors.Success,
                        )
                    }
                }
            }
        }

        // Bundled Starter Row (Compact & Calm)
        item {
            MbSectionHeader(
                title = "Incluidos desde el inicio",
                subtitle = "Ya vienen dentro de la app, listos sin descargar nada.",
            )
        }
        items(starterModels, key = { it.id }) { spec ->
            MbCard(containerColor = MbColors.Surface, contentPadding = 14.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(spec.displayName.replace(" ✓", ""), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary, modifier = Modifier.weight(1f))
                    MbBadge("Incluido", MbColors.Success)
                }
                Text(spec.notes, style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
            }
        }

        // Category Filter + RAM Filter
        item {
            Spacer(Modifier.height(4.dp))
            MbSectionHeader(
                title = "Todos los modelos (${filteredDownloadables.size})",
                subtitle = "Descarga o borra cualquiera cuando quieras liberar espacio.",
            )
            Spacer(Modifier.height(8.dp))
            MbSegmentedToggle(
                options = listOf("Todos", "Chat", "Imágenes", "Voz/Visión"),
                selectedIndex = filterTab,
                onSelect = { filterTab = it },
            )
            Spacer(Modifier.height(8.dp))
            MbPillChip(
                text = "Mostrar solo compatibles con mi celular",
                selected = onlyCompatible,
                onClick = { onlyCompatible = !onlyCompatible },
            )
        }

        items(filteredDownloadables, key = { it.id }) { spec ->
            val compat = ModelCatalog.evaluateCompatibility(spec, profile)
            val badgeText = when (compat) {
                CompatibilityStatus.FLUID -> "Rápido en tu celular"
                CompatibilityStatus.SWAP_REQUIRED -> "Funciona bien"
                CompatibilityStatus.BLOCKED_OOM_RISK -> "Necesita más RAM"
            }
            val badgeColor = when (compat) {
                CompatibilityStatus.FLUID -> MbColors.Success
                CompatibilityStatus.SWAP_REQUIRED -> MbColors.Warning
                CompatibilityStatus.BLOCKED_OOM_RISK -> MbColors.Danger
            }
            val prog = downloads[spec.id]
            val statusLine = downloadStatus[spec.id]
            val errorLine = downloadErrors[spec.id]
            val isInstalled = spec.id in installedIds
            val isActiveForBot = activeBot?.brainConfig?.localModelId == spec.id

            MbCard(
                containerColor = if (isActiveForBot) MbColors.SurfaceElevated else MbColors.Surface,
                borderColor = when {
                    isActiveForBot -> MbColors.PureWhite.copy(alpha = 0.40f)
                    errorLine != null -> MbColors.Danger.copy(alpha = 0.45f)
                    else -> MbColors.Border
                },
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(spec.displayName, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        Text(
                            "${spec.diskSizeMb} MB descarga · usa ~${spec.estimatedPeakRamMb} MB RAM",
                            fontSize = 12.sp,
                            color = MbColors.TextMuted,
                        )
                    }

                    Spacer(Modifier.width(8.dp))

                    when {
                        prog != null -> {
                            MbSecondaryButton(
                                text = "Cancelar",
                                leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(15.dp)) },
                                onClick = { vm.cancelModelDownload(spec.id) },
                            )
                        }
                        isInstalled -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (spec.modality == ModelModality.TEXT_LLM) {
                                    if (isActiveForBot) {
                                        MbBadge("Activo", MbColors.Success)
                                    } else {
                                        MbPrimaryButton(text = "Activar", onClick = { vm.activateModelForCurrentBot(spec) })
                                    }
                                } else {
                                    MbBadge("Listo", MbColors.Success)
                                }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MbColors.SurfaceSoft)
                                        .mbClickable { pendingDeleteModel = spec },
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Borrar modelo", tint = MbColors.TextSecondary, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                        errorLine != null -> {
                            MbPrimaryButton(
                                text = "Reintentar",
                                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(15.dp)) },
                                onClick = { vm.downloadModel(spec, autoActivate = spec.modality == ModelModality.TEXT_LLM) },
                            )
                        }
                        else -> {
                            MbPrimaryButton(
                                text = if (compat == CompatibilityStatus.BLOCKED_OOM_RISK) "Muy pesado" else "Instalar",
                                enabled = compat != CompatibilityStatus.BLOCKED_OOM_RISK,
                                onClick = { vm.downloadModel(spec, autoActivate = spec.modality == ModelModality.TEXT_LLM) },
                            )
                        }
                    }
                }

                Text(spec.notes, style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)

                if (prog != null) {
                    LinearProgressIndicator(
                        progress = { prog },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                        color = MbColors.PureWhite,
                        trackColor = MbColors.SurfaceSoft,
                    )
                    if (!statusLine.isNullOrBlank()) {
                        Text(statusLine, fontSize = 12.sp, color = MbColors.TextPrimary, fontWeight = FontWeight.Medium)
                    }
                } else if (!errorLine.isNullOrBlank()) {
                    Text(errorLine, fontSize = 12.sp, color = MbColors.Danger)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MbBadge(
                        text = if (isActiveForBot) "Activo en ${activeBot?.name}" else if (isInstalled) "Instalado" else badgeText,
                        color = if (isInstalled) MbColors.Success else badgeColor,
                    )
                    spec.bestForTasks.take(2).forEach { task ->
                        MbBadge(task, MbColors.TextSecondary)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomKitGroup(
    label: String,
    specs: List<LocalModelSpec>,
    selectedIds: Set<String>,
    installedIds: Set<String>,
    onToggle: (String) -> Unit,
) {
    if (specs.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MbColors.TextPrimary,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            specs.forEach { spec ->
                val selected = spec.id in selectedIds
                val installed = spec.id in installedIds
                val shortName = spec.displayName.substringBefore(" (")
                val chipLabel = if (installed) "$shortName ✓" else "$shortName · ${spec.diskSizeMb} MB"
                MbPillChip(
                    text = chipLabel,
                    selected = selected,
                    onClick = { onToggle(spec.id) },
                )
            }
        }
    }
}

package com.mobilebot.app.ui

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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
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
    val hubFeedback by vm.modelHubFeedback.collectAsState()
    val bots by vm.bots.collectAsState()
    val selectedBotId by vm.selectedBotId.collectAsState()

    val activeBot = bots.firstOrNull { it.id == selectedBotId } ?: bots.firstOrNull()
    var filterTab by remember { mutableIntStateOf(0) }
    var onlyCompatible by remember { mutableStateOf(false) }
    var pendingDeleteModel by remember { mutableStateOf<LocalModelSpec?>(null) }

    pendingDeleteModel?.let { spec ->
        MbConfirmDialog(
            title = "Eliminar modelo",
            message = "¿Quieres borrar ${spec.displayName}? Se liberarán ~${spec.diskSizeMb} MB en tu teléfono.",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteInstalledModel(spec) },
            onDismiss = { pendingDeleteModel = null },
        )
    }

    val starterModels = remember { ModelCatalog.defaultModels.filter { it.isBundledStarter } }
    val downloadableModels = remember { ModelCatalog.defaultModels.filterNot { it.isBundledStarter } }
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

    val recText = remember(profile.constraints.tier) { ModelCatalog.recommendedTextModel(profile.constraints.tier) }
    val recImg = remember(profile.constraints.tier) { ModelCatalog.recommendedDiffusionModel(profile.constraints.tier) }
    val recTextInstalled = recText.id in installedIds
    val recImgInstalled = recImg.id in installedIds

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MbColors.Bg).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Minimal Monochrome Status Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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
                    "${profile.memory.totalRamMb} MB RAM · ${profile.memory.availableRamMb} MB libres · 100% offline",
                    fontSize = 12.5.sp,
                    color = MbColors.TextSecondary,
                )
                hubFeedback?.let { fb ->
                    Spacer(Modifier.height(4.dp))
                    Text(fb, fontSize = 12.5.sp, color = MbColors.Success, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Hero Recommended 1-Tap Pack Card
        item {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                MbSectionHeader(
                    title = "Pack recomendado",
                    subtitle = "${recText.displayName.substringBefore(" (")} + ${recImg.displayName.substringBefore(" (")}",
                )
                val bothInstalled = recTextInstalled && recImgInstalled
                val anyDownloading = downloads[recText.id] != null || downloads[recImg.id] != null
                MbPrimaryButton(
                    text = when {
                        bothInstalled -> "Pack listo · Activar ahora"
                        anyDownloading -> "Descargando pack..."
                        else -> "Instalar pack completo (${recText.diskSizeMb + recImg.diskSizeMb} MB)"
                    },
                    enabled = !anyDownloading,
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbSecondaryButton(
                        text = if (recTextInstalled) "Usar texto ✓" else "Texto (${recText.diskSizeMb} MB)",
                        enabled = downloads[recText.id] == null,
                        onClick = {
                            if (recTextInstalled) vm.activateModelForCurrentBot(recText)
                            else vm.downloadModel(recText, autoActivate = true)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    MbSecondaryButton(
                        text = if (recImgInstalled) "Imagen ✓" else "Imagen (${recImg.diskSizeMb} MB)",
                        enabled = downloads[recImg.id] == null,
                        onClick = {
                            if (recImgInstalled) vm.activateModelForCurrentBot(recImg)
                            else vm.downloadModel(recImg)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Bundled Starter Row (Compact & Calm)
        item {
            MbSectionHeader(
                title = "Incluidos de fábrica",
                subtitle = "Listos desde el primer segundo sin descargas.",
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
                title = "Catálogo de modelos (${filteredDownloadables.size})",
                subtitle = "Descarga los que necesites. Funcionan sin internet.",
            )
            Spacer(Modifier.height(8.dp))
            MbSegmentedToggle(
                options = listOf("Todos", "Texto", "Imágenes", "Visión/Voz"),
                selectedIndex = filterTab,
                onSelect = { filterTab = it },
            )
            Spacer(Modifier.height(8.dp))
            MbPillChip(
                text = "Solo compatibles con mi RAM",
                selected = onlyCompatible,
                onClick = { onlyCompatible = !onlyCompatible },
            )
        }

        items(filteredDownloadables, key = { it.id }) { spec ->
            val compat = ModelCatalog.evaluateCompatibility(spec, profile)
            val badgeText = when (compat) {
                CompatibilityStatus.FLUID -> "Rápido en tu celular"
                CompatibilityStatus.SWAP_REQUIRED -> "Funciona bien"
                CompatibilityStatus.BLOCKED_OOM_RISK -> "Necesita más memoria"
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
                            "${spec.quantization} · ${spec.diskSizeMb} MB · ~${spec.estimatedPeakRamMb} MB RAM",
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
                                text = if (compat == CompatibilityStatus.BLOCKED_OOM_RISK) "OOM" else "Instalar",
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

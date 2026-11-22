package com.mobilebot.app.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mobilebot.runtime.CompatibilityStatus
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
    var filterTab by remember { mutableIntStateOf(0) } // 0=Todos, 1=Texto, 2=Imágenes, 3=Voz/Visión
    var onlyCompatible by remember { mutableStateOf(false) }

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
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Overview & Device RAM Health Card
        item {
            MbCard(containerColor = MbColors.SurfaceElevated, borderColor = MbColors.Info.copy(alpha = 0.32f)) {
                MbSectionHeader(
                    title = "Centro Interactivo de Modelos",
                    subtitle = "Instala, cancela, activa o libera espacio en 1 toque. Todo corre 100% offline en tu teléfono.",
                    trailing = { MbBadge("${installedIds.size} listos", MbColors.Success) },
                )
                Text(
                    "Tu celular: ${profile.memory.totalRamMb} MB RAM total · ${profile.memory.availableRamMb} MB libres · Perfil ${profile.constraints.tier.name}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MbColors.Success,
                )
                hubFeedback?.let { fb ->
                    Text(fb, style = MaterialTheme.typography.bodySmall, color = MbColors.Info, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Recommended Real Starter Pack (Text + Real Image GGUF)
        item {
            MbCard(containerColor = MbColors.SurfaceSoft, borderColor = MbColors.Info.copy(alpha = 0.38f)) {
                MbSectionHeader(
                    title = "Pack Recomendado en 1 Toque",
                    subtitle = "El mejor balance de velocidad y 0% alucinación para tu equipo (${recText.displayName.substringBefore(" (")} + ${recImg.displayName.substringBefore(" (")}).",
                )
                val bothInstalled = recTextInstalled && recImgInstalled
                val anyDownloading = downloads[recText.id] != null || downloads[recImg.id] != null
                Button(
                    onClick = { vm.installRecommendedPack() },
                    enabled = !anyDownloading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        if (bothInstalled) Icons.Default.CheckCircle else Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            bothInstalled -> "Pack Completo Listo · Activar ahora"
                            anyDownloading -> "Descargando pack..."
                            else -> "Instalar Pack Completo (${recText.diskSizeMb + recImg.diskSizeMb} MB)"
                        }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            if (recTextInstalled) vm.activateModelForCurrentBot(recText)
                            else vm.downloadModel(recText, autoActivate = true)
                        },
                        enabled = downloads[recText.id] == null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (recTextInstalled) "Usar Texto ✓"
                            else "Solo Texto (${recText.diskSizeMb}MB)",
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            if (recImgInstalled) vm.activateModelForCurrentBot(recImg)
                            else vm.downloadModel(recImg)
                        },
                        enabled = downloads[recImg.id] == null,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (recImgInstalled) "Imagen Lista ✓"
                            else "Solo Imagen (${recImg.diskSizeMb}MB)",
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Bundled Starter Capabilities
        item {
            MbSectionHeader(
                title = "Integrados sin descarga (${starterModels.size})",
                subtitle = "Ya vienen incluidos y listos desde el primer segundo.",
            )
        }
        items(starterModels, key = { it.id }) { spec ->
            MbCard(containerColor = Color(0xFF0E1B1A), borderColor = MbColors.Success.copy(alpha = 0.28f)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(spec.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary, modifier = Modifier.weight(1f))
                        MbBadge("Incluido ✓", MbColors.Success)
                    }
                    Text(spec.notes, style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
                    if (spec.bestForTasks.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            spec.bestForTasks.forEach { tag -> MbBadge(tag, MbColors.Info) }
                        }
                    }
                }
            }
        }

        // Scalable Category Filter + Compatible Toggle
        item {
            MbSectionHeader(
                title = "Catálogo Neural Descargable (${filteredDownloadables.size})",
                subtitle = "Elige el modelo que quieras instalar según tarea y RAM.",
            )
            Spacer(Modifier.height(4.dp))
            MbSegmentedToggle(
                options = listOf("Todos", "Texto", "Imágenes", "Voz/Visión"),
                selectedIndex = filterTab,
                onSelect = { filterTab = it },
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = onlyCompatible,
                    onClick = { onlyCompatible = !onlyCompatible },
                    label = { Text("Solo compatibles con mi RAM") },
                )
            }
        }

        items(filteredDownloadables, key = { it.id }) { spec ->
            val compat = ModelCatalog.evaluateCompatibility(spec, profile)
            val badgeText = when (compat) {
                CompatibilityStatus.FLUID -> "Fluido en tu equipo"
                CompatibilityStatus.SWAP_REQUIRED -> "Swap seguro anti-OOM"
                CompatibilityStatus.BLOCKED_OOM_RISK -> "Excede RAM disponible"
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
                    isActiveForBot -> MbColors.Info.copy(alpha = 0.65f)
                    isInstalled -> MbColors.Success.copy(alpha = 0.45f)
                    errorLine != null -> MbColors.Danger.copy(alpha = 0.45f)
                    else -> MbColors.Border
                },
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(spec.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        Text(
                            "${spec.quantization} · ${spec.diskSizeMb} MB disco · ~${spec.estimatedPeakRamMb} MB RAM",
                            style = MaterialTheme.typography.labelSmall,
                            color = MbColors.TextMuted,
                        )
                    }

                    when {
                        prog != null -> {
                            OutlinedButton(onClick = { vm.cancelModelDownload(spec.id) }) {
                                Icon(Icons.Default.Close, contentDescription = "Cancelar", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cancelar")
                            }
                        }
                        isInstalled -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (spec.modality == ModelModality.TEXT_LLM) {
                                    Button(
                                        onClick = { vm.activateModelForCurrentBot(spec) },
                                        enabled = !isActiveForBot,
                                    ) {
                                        Text(if (isActiveForBot) "Activo ✓" else "Activar")
                                    }
                                } else {
                                    MbBadge("Listo ✓", MbColors.Success)
                                }
                                IconButton(onClick = { vm.deleteInstalledModel(spec) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Eliminar modelo", tint = MbColors.Danger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        errorLine != null -> {
                            Button(onClick = { vm.downloadModel(spec, autoActivate = spec.modality == ModelModality.TEXT_LLM) }) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Reintentar")
                            }
                        }
                        else -> {
                            Button(
                                onClick = { vm.downloadModel(spec, autoActivate = spec.modality == ModelModality.TEXT_LLM) },
                                enabled = compat != CompatibilityStatus.BLOCKED_OOM_RISK,
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (compat == CompatibilityStatus.BLOCKED_OOM_RISK) "OOM" else "Instalar")
                            }
                        }
                    }
                }

                Text(spec.notes, style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)

                if (prog != null) {
                    LinearProgressIndicator(
                        progress = { prog },
                        modifier = Modifier.fillMaxWidth(),
                        color = MbColors.Info,
                    )
                    if (!statusLine.isNullOrBlank()) {
                        Text(statusLine, style = MaterialTheme.typography.labelSmall, color = MbColors.Info, fontWeight = FontWeight.Medium)
                    }
                } else if (!errorLine.isNullOrBlank()) {
                    Text("Error: $errorLine", style = MaterialTheme.typography.labelSmall, color = MbColors.Danger)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MbBadge(
                        text = when {
                            isActiveForBot -> "Activo en @${activeBot?.name}"
                            isInstalled -> "Instalado ✓"
                            else -> badgeText
                        },
                        color = when {
                            isActiveForBot -> MbColors.Info
                            isInstalled -> MbColors.Success
                            else -> badgeColor
                        },
                    )
                    if (spec.reliabilityNote.isNotBlank()) {
                        MbBadge(spec.reliabilityNote, MbColors.Info)
                    }
                    spec.bestForTasks.forEach { task ->
                        MbBadge(task, Color(0xFF94A3B8))
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

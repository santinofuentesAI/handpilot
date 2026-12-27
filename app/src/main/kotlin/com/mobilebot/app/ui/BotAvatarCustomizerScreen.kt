package com.mobilebot.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.avatar.AvatarStateMachine
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.CustomShapeKind
import com.mobilebot.avatar.CustomShapeRecipe
import com.mobilebot.avatar.GlowConfig
import com.mobilebot.avatar.GlowMode
import com.mobilebot.avatar.GlowPresets
import com.mobilebot.avatar.ShapeLibrary
import kotlin.math.roundToInt

@Composable
fun BotAvatarCustomizerScreen(
    vm: MobileBotViewModel,
    onBack: () -> Unit,
) {
    val bots by vm.bots.collectAsState()
    val themes by vm.themes.collectAsState()
    val selectedId by vm.selectedBotId.collectAsState()
    val profile by vm.deviceProfile.collectAsState()

    val selectedBot = bots.firstOrNull { it.id == selectedId } ?: bots.first()
    val theme = themes[selectedBot.id] ?: BotAvatarTheme()
    val activeGlow = theme.glow ?: GlowPresets.BOT_BLUE

    var previewState by remember { mutableStateOf("idle") }
    var selectedGroupIdx by remember { mutableIntStateOf(0) }
    var voiceSimLevel by remember { mutableDoubleStateOf(0.0) }

    var customKind by remember { mutableStateOf(theme.customShape?.kind ?: CustomShapeKind.STAR) }
    var customSides by remember { mutableIntStateOf(theme.customShape?.sides ?: 5) }
    var customRoundness by remember { mutableFloatStateOf((theme.customShape?.roundness ?: 0.24).toFloat()) }
    var jsonImportInput by remember { mutableStateOf("") }
    var importFeedback by remember { mutableStateOf<String?>(null) }

    val stateGroups = remember(vm.c.avatarConfig) { AvatarStateMachine.groupedStates(vm.c.avatarConfig) }
    val shapeNames = remember(vm.c.avatarConfig) { vm.c.avatarConfig.shapeNames.toList() }
    val expressions = remember(vm.c.avatarConfig) { vm.c.avatarConfig.expressionNames.toList().sorted() }

    val glowPresetsList = listOf(
        "Bot Azul" to (GlowPresets.BOT_BLUE to 0xFF4F7CFF.toInt()),
        "Esmeralda" to (GlowPresets.CODER_EMERALD to 0xFF00B894.toInt()),
        "Amatista" to (GlowPresets.DESIGN_AMETHYST to 0xFF9B59B6.toInt()),
        "Ámbar" to (GlowPresets.SUNSET_AMBER to 0xFFF39C12.toInt()),
        "Cian Neón" to (
            GlowConfig(doubleArrayOf(0.85, 1.0, 1.0), doubleArrayOf(0.0, 0.82, 1.0), doubleArrayOf(0.02, 0.22, 0.35), 0.88, GlowMode.HALO)
                to 0xFF00D2FF.toInt()
            ),
        "Carmesí" to (
            GlowConfig(doubleArrayOf(1.0, 0.88, 0.90), doubleArrayOf(0.95, 0.20, 0.36), doubleArrayOf(0.32, 0.04, 0.10), 0.82, GlowMode.BREATH)
                to 0xFFFF4D6D.toInt()
            ),
        "Rosa Coral" to (
            GlowConfig(doubleArrayOf(1.0, 0.92, 0.96), doubleArrayOf(0.98, 0.42, 0.62), doubleArrayOf(0.30, 0.08, 0.18), 0.78, GlowMode.HALO)
                to 0xFFFF6B9D.toInt()
            ),
        "Dorado" to (
            GlowConfig(doubleArrayOf(1.0, 0.98, 0.85), doubleArrayOf(0.96, 0.78, 0.25), doubleArrayOf(0.35, 0.22, 0.04), 0.80, GlowMode.HALO)
                to 0xFFFFD166.toInt()
            ),
        "Obsidiana" to (GlowPresets.OBSIDIAN_FLAT to 0xFF607D8B.toInt()),
    )

    var colorLayer by remember { mutableIntStateOf(0) }
    val colorSwatches = listOf(
        0xFF4F7CFF.toInt(),
        0xFF00D09C.toInt(),
        0xFFB565FF.toInt(),
        0xFFFF9F43.toInt(),
        0xFF00D2FF.toInt(),
        0xFFFF4D6D.toInt(),
        0xFFFF6B9D.toInt(),
        0xFFFFD166.toInt(),
        0xFFE2E8F0.toInt(),
        0xFF1F2937.toInt(),
    )

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
            }
            Column(Modifier.weight(1f)) {
                Text("Estudio Personal (${selectedBot.name})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("25 siluetas + constructores custom + 53 estados + glow 49-stops", style = MaterialTheme.typography.labelSmall)
            }
        }

        // Live Interactive Stage
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(14.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProceduralAvatar(
                    config = vm.c.avatarConfig,
                    state = previewState,
                    theme = theme,
                    seed = selectedBot.avatarSeed,
                    size = 156.dp,
                    maxFps = profile.constraints.avatarMaxFps,
                    raySamples = profile.constraints.avatarRaySamples,
                    includeHalo = activeGlow.mode == GlowMode.HALO || activeGlow.mode == GlowMode.BREATH,
                    voiceAudioLevel = voiceSimLevel,
                    interactive = true,
                )
                Text(
                    "Cuerpo: ${theme.customShape?.id ?: theme.shapeName} · Modo Glow: ${activeGlow.mode.name} · Expr: ${theme.baseExpression}",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text("Toca para Poke/Rebote · Doble toque para Spin · Arrastra para Mirada", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        // Grouped 53 States Inspector
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("53 Estados de Ciclo de Vida (${stateGroups.sumOf { it.states.size }} totales)", fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(stateGroups.indices.toList()) { idx ->
                        val g = stateGroups[idx]
                        FilterChip(
                            selected = selectedGroupIdx == idx,
                            onClick = { selectedGroupIdx = idx },
                            label = { Text("${g.label} (${g.states.size})") },
                        )
                    }
                }
                val currentGroup = stateGroups.getOrNull(selectedGroupIdx)
                if (currentGroup != null) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(currentGroup.states) { st ->
                            FilterChip(
                                selected = previewState == st,
                                onClick = {
                                    previewState = st
                                    voiceSimLevel = if (st == "dictating" || st == "listening") 0.8 else 0.0
                                },
                                label = { Text(st) },
                            )
                        }
                    }
                }
            }
        }

        // All 25 Silhouettes Grid
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Catálogo Completo de ${shapeNames.size} Siluetas con `eyeMetrics`", fontWeight = FontWeight.SemiBold)
                val rows = shapeNames.chunked(4)
                for (rowShapes in rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (sh in rowShapes) {
                            val isSelected = theme.customShape == null && theme.shapeName == sh
                            Card(
                                border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                ),
                                modifier = Modifier.weight(1f).clickable {
                                    vm.updateBotTheme(
                                        selectedBot.id,
                                        theme.copy(shapeName = sh, customShape = null),
                                    )
                                },
                            ) {
                                Column(
                                    modifier = Modifier.padding(6.dp).fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    ProceduralAvatar(
                                        config = vm.c.avatarConfig,
                                        state = "idle",
                                        theme = theme.copy(shapeName = sh, customShape = null),
                                        seed = selectedBot.avatarSeed,
                                        size = 38.dp,
                                        maxFps = 4,
                                        raySamples = 64,
                                        includeHalo = false,
                                        interactive = false,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(sh, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        repeat(4 - rowShapes.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Glow Studio + Expressions
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Paleta Glow, Contraste & Expresión Base", fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(glowPresetsList) { (label, pair) ->
                        val (presetGlow, accent) = pair
                        FilterChip(
                            selected = theme.accentArgb == accent && activeGlow.mode == presetGlow.mode,
                            onClick = {
                                vm.updateBotTheme(
                                    selectedBot.id,
                                    theme.copy(glow = presetGlow, accentArgb = accent),
                                )
                            },
                            leadingIcon = {
                                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(accent)))
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlowMode.entries.forEach { mode ->
                        FilterChip(
                            selected = activeGlow.mode == mode,
                            onClick = {
                                vm.updateBotTheme(
                                    selectedBot.id,
                                    theme.copy(glow = activeGlow.copy(mode = mode)),
                                )
                            },
                            label = { Text(mode.name) },
                        )
                    }
                }
                Text("Intensidad Halo (${(activeGlow.halo * 100).roundToInt()}%)", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = activeGlow.halo.toFloat(),
                    onValueChange = { v ->
                        vm.updateBotTheme(
                            selectedBot.id,
                            theme.copy(glow = activeGlow.copy(halo = v.toDouble())),
                        )
                    },
                    valueRange = 0f..1f,
                )

                val layerTabs = listOf("Acento Chat", "Glow Medio", "Núcleo", "Borde/Halo", "Ojos", "Sólido")
                Text("Personalización RGB por Capa", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(layerTabs.indices.toList()) { idx ->
                        FilterChip(
                            selected = colorLayer == idx,
                            onClick = { colorLayer = idx },
                            label = { Text(layerTabs[idx]) },
                        )
                    }
                }

                val currentRgb = when (colorLayer) {
                    0 -> argbToNormalizedRgb(theme.accentArgb)
                    1 -> activeGlow.mid
                    2 -> activeGlow.inner
                    3 -> activeGlow.rim
                    4 -> argbToNormalizedRgb(theme.spotArgb)
                    else -> argbToNormalizedRgb(theme.inkArgb)
                }
                val currentHex = String.format(
                    "#%02X%02X%02X",
                    (currentRgb[0] * 255).roundToInt().coerceIn(0, 255),
                    (currentRgb[1] * 255).roundToInt().coerceIn(0, 255),
                    (currentRgb[2] * 255).roundToInt().coerceIn(0, 255),
                )
                val applyLayerRgb: (DoubleArray) -> Unit = { rgb ->
                    val argb = normalizedRgbToArgb(rgb)
                    when (colorLayer) {
                        0 -> vm.updateBotTheme(selectedBot.id, theme.copy(accentArgb = argb))
                        1 -> vm.updateBotTheme(selectedBot.id, theme.copy(glow = activeGlow.copy(mid = rgb)))
                        2 -> vm.updateBotTheme(selectedBot.id, theme.copy(glow = activeGlow.copy(inner = rgb)))
                        3 -> vm.updateBotTheme(selectedBot.id, theme.copy(glow = activeGlow.copy(rim = rgb)))
                        4 -> vm.updateBotTheme(selectedBot.id, theme.copy(spotArgb = argb, cutout = false))
                        else -> vm.updateBotTheme(selectedBot.id, theme.copy(inkArgb = argb))
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(colorSwatches) { sw ->
                        val swRgb = argbToNormalizedRgb(sw)
                        val isSelected = normalizedRgbToArgb(currentRgb) == sw
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(sw))
                                .clickable { applyLayerRgb(swRgb) },
                        ) {
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color.White),
                                )
                            }
                        }
                    }
                }

                Text(
                    "${layerTabs[colorLayer]} · $currentHex (R=${(currentRgb[0] * 255).roundToInt()}, G=${(currentRgb[1] * 255).roundToInt()}, B=${(currentRgb[2] * 255).roundToInt()})",
                    style = MaterialTheme.typography.labelSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = currentRgb[0].toFloat(),
                        onValueChange = { r -> applyLayerRgb(doubleArrayOf(r.toDouble(), currentRgb[1], currentRgb[2])) },
                        modifier = Modifier.weight(1f),
                    )
                    Slider(
                        value = currentRgb[1].toFloat(),
                        onValueChange = { g -> applyLayerRgb(doubleArrayOf(currentRgb[0], g.toDouble(), currentRgb[2])) },
                        modifier = Modifier.weight(1f),
                    )
                    Slider(
                        value = currentRgb[2].toFloat(),
                        onValueChange = { b -> applyLayerRgb(doubleArrayOf(currentRgb[0], currentRgb[1], b.toDouble())) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (colorLayer == 0) {
                    OutlinedButton(
                        onClick = {
                            val base = argbToNormalizedRgb(theme.accentArgb)
                            val bright = doubleArrayOf(
                                (base[0] * 0.45 + 0.55).coerceIn(0.0, 1.0),
                                (base[1] * 0.45 + 0.55).coerceIn(0.0, 1.0),
                                (base[2] * 0.45 + 0.55).coerceIn(0.0, 1.0),
                            )
                            val dark = doubleArrayOf(base[0] * 0.25, base[1] * 0.25, base[2] * 0.25)
                            vm.updateBotTheme(
                                selectedBot.id,
                                theme.copy(glow = activeGlow.copy(inner = bright, mid = base, rim = dark)),
                            )
                        },
                    ) {
                        Text("Armonizar Glow con el Acento")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (theme.cutout) "Ojos Recorte Transparente (Cutout)" else "Ojos Color Sólido Personalizado",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Switch(
                        checked = theme.cutout,
                        onCheckedChange = { c -> vm.updateBotTheme(selectedBot.id, theme.copy(cutout = c)) },
                    )
                }
                Text("Expresión base en reposo", style = MaterialTheme.typography.labelSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(expressions) { expr ->
                        FilterChip(
                            selected = theme.baseExpression == expr,
                            onClick = { vm.updateBotTheme(selectedBot.id, theme.copy(baseExpression = expr)) },
                            label = { Text(expr) },
                        )
                    }
                }
            }
        }

        // Custom Shape Constructor + JSON / SVG Recipe Importer
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Creador de Siluetas Personalizadas & Importador JSON/SVG", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(CustomShapeKind.POLYGON, CustomShapeKind.STAR, CustomShapeKind.SUPERELLIPSE).forEach { k ->
                        FilterChip(selected = customKind == k, onClick = { customKind = k }, label = { Text(k.name) })
                    }
                }
                Text("Lados / Puntas: $customSides · Suavizado: ${(customRoundness * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = customSides.toFloat(),
                        onValueChange = { customSides = it.roundToInt() },
                        valueRange = 3f..12f,
                        modifier = Modifier.weight(1f),
                    )
                    Slider(
                        value = customRoundness,
                        onValueChange = { customRoundness = it },
                        valueRange = 0.05f..0.45f,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val recipe = CustomShapeRecipe(
                            id = "custom_${customKind.name.lowercase()}_$customSides",
                            kind = customKind,
                            sides = customSides,
                            roundness = customRoundness.toDouble(),
                        )
                        vm.updateBotTheme(selectedBot.id, theme.copy(shapeName = recipe.id, customShape = recipe))
                    }) {
                        Text("Aplicar Silueta Generada")
                    }
                    OutlinedButton(onClick = {
                        vm.updateBotTheme(selectedBot.id, theme.copy(shapeName = "pixel_pingu", customShape = null))
                    }) {
                        Text("Resetear Esfera")
                    }
                }
                OutlinedTextField(
                    value = jsonImportInput,
                    onValueChange = { jsonImportInput = it },
                    label = { Text("Importar receta JSON o Path SVG (M x y ... Z)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        runCatching { ShapeLibrary.parseCustomShapeJson(jsonImportInput) }.fold(
                            onSuccess = { rec ->
                                vm.updateBotTheme(selectedBot.id, theme.copy(shapeName = rec.id, customShape = rec))
                                importFeedback = "Importada silueta '${rec.id}' correctamente."
                            },
                            onFailure = { err ->
                                importFeedback = "Error parseando receta: ${err.message}"
                            },
                        )
                    },
                    enabled = jsonImportInput.isNotBlank(),
                ) {
                    Text("Importar Receta Custom")
                }
                importFeedback?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

private fun argbToNormalizedRgb(argb: Int): DoubleArray = doubleArrayOf(
    ((argb ushr 16) and 0xFF) / 255.0,
    ((argb ushr 8) and 0xFF) / 255.0,
    (argb and 0xFF) / 255.0,
)

private fun normalizedRgbToArgb(rgb: DoubleArray): Int {
    val r = (rgb[0] * 255.0).roundToInt().coerceIn(0, 255)
    val g = (rgb[1] * 255.0).roundToInt().coerceIn(0, 255)
    val b = (rgb[2] * 255.0).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

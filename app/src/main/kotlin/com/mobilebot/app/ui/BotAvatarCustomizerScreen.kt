package com.mobilebot.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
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
import androidx.compose.ui.unit.sp
import com.mobilebot.app.avatar.CustomPixelPetRegistry
import com.mobilebot.app.avatar.PixelPetKind
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.CustomPixelPet
import com.mobilebot.avatar.GlowMode
import com.mobilebot.avatar.GlowPresets

/**
 * Clean Noir Craft Pixel Pet Appearance Studio:
 * - Pick built-in pixel pets (Pingu, Axo, Kinoko) or custom 16x16 pets.
 * - Create or edit any 16x16 pixel art directly via PixelPetEditorDialog (+ HPET1 share codes).
 * - Preview all 9 real pixel emotes/gestures in Spanish (Feliz, Pensando, Escuchando, etc.).
 * - Change accent color and save cleanly.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BotAvatarCustomizerScreen(
    vm: MobileBotViewModel,
    onBack: () -> Unit,
) {
    val bots by vm.bots.collectAsState()
    val themes by vm.themes.collectAsState()
    val selectedId by vm.selectedBotId.collectAsState()
    val profile by vm.deviceProfile.collectAsState()
    val customPets by CustomPixelPetRegistry.pets.collectAsState()

    val selectedBot = bots.firstOrNull { it.id == selectedId } ?: bots.first()
    val savedTheme = themes[selectedBot.id] ?: BotAvatarTheme(shapeName = "pixel_pingu")

    var draftTheme by remember(selectedBot.id) {
        mutableStateOf(
            if (savedTheme.shapeName.startsWith("pixel_") || savedTheme.shapeName.startsWith("custom_pet_")) {
                savedTheme.copy(customShape = null)
            } else {
                savedTheme.copy(shapeName = "pixel_pingu", customShape = null)
            }
        )
    }
    var previewState by remember { mutableStateOf("happy") }
    var voiceSimLevel by remember { mutableDoubleStateOf(0.0) }
    var editorTargetPet by remember { mutableStateOf<CustomPixelPet?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var savedNotice by remember { mutableStateOf(false) }

    val emoteOptions = remember {
        listOf(
            "idle" to "Normal",
            "happy" to "Feliz",
            "thinking" to "Pensando",
            "listening" to "Escuchando",
            "working" to "Trabajando",
            "sleeping" to "Dormido",
            "surprised" to "Sorpresa",
            "error" to "Error",
            "love" to "Cariño",
        )
    }

    val colorPalette = remember {
        listOf(
            "Esmeralda" to (0xFF10B981.toInt() to GlowPresets.CODER_EMERALD),
            "Azul" to (0xFF4F7CFF.toInt() to GlowPresets.BOT_BLUE),
            "Cian" to (0xFF00D2FF.toInt() to GlowPresets.BOT_BLUE),
            "Coral" to (0xFFFF6B9D.toInt() to GlowPresets.SUNSET_AMBER),
            "Carmesí" to (0xFFFF4D6D.toInt() to GlowPresets.SUNSET_AMBER),
            "Ámbar" to (0xFFF59E0B.toInt() to GlowPresets.SUNSET_AMBER),
            "Dorado" to (0xFFFFD166.toInt() to GlowPresets.SUNSET_AMBER),
            "Amatista" to (0xFFA855F7.toInt() to GlowPresets.DESIGN_AMETHYST),
            "Blanco" to (0xFFE4E4E7.toInt() to GlowPresets.OBSIDIAN_FLAT),
            "Pizarra" to (0xFF64748B.toInt() to GlowPresets.OBSIDIAN_FLAT),
        )
    }

    val activeCustomPet = remember(draftTheme.shapeName, customPets) {
        CustomPixelPetRegistry.findByShapeName(draftTheme.shapeName)
    }
    val activePetLabel = remember(draftTheme.shapeName, activeCustomPet) {
        activeCustomPet?.name
            ?: PixelPetKind.fromShapeName(draftTheme.shapeName)?.displayName
            ?: "Pingu"
    }

    if (showEditor) {
        val initial = editorTargetPet ?: CustomPixelPet.createBlankTemplate(
            id = "pet_${System.currentTimeMillis() % 100_000}",
            name = "Mi Mascota",
        )
        PixelPetEditorDialog(
            initialPet = initial,
            onDismiss = {
                showEditor = false
                editorTargetPet = null
            },
            onSaved = { created ->
                CustomPixelPetRegistry.upsert(created)
                draftTheme = draftTheme.copy(
                    shapeName = created.shapeId,
                    customShape = null,
                )
                savedNotice = false
                showEditor = false
                editorTargetPet = null
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MbColors.Bg),
    ) {
        // Clean back header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .mbClickable(pressedScale = 0.94f, onClick = onBack)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Volver",
                    tint = MbColors.TextPrimary,
                    modifier = Modifier.size(19.dp),
                )
                Text("Mis Bots", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = MbColors.TextSecondary)
            }
            Spacer(Modifier.width(6.dp))
            Text(
                "Apariencia · ${selectedBot.name}",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MbColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Live Pixel Pet Stage
            MbCard(containerColor = MbColors.Surface) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ProceduralAvatar(
                        config = vm.c.avatarConfig,
                        state = previewState,
                        theme = draftTheme,
                        seed = selectedBot.avatarSeed,
                        size = 156.dp,
                        maxFps = profile.constraints.avatarMaxFps,
                        raySamples = profile.constraints.avatarRaySamples,
                        includeHalo = false,
                        voiceAudioLevel = voiceSimLevel,
                        interactive = true,
                    )
                    Text(
                        text = activePetLabel,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        text = "Gesto: ${emoteOptions.firstOrNull { it.first == previewState }?.second ?: "Normal"} · Toca para interactuar",
                        fontSize = 12.sp,
                        color = MbColors.TextMuted,
                    )
                }
            }

            // Pixel Pet Selector + Custom 16x16 Editor
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "MASCOTA PIXEL",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                    color = MbColors.TextMuted,
                    modifier = Modifier.padding(start = 4.dp),
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(PixelPetKind.entries) { kind ->
                        val isSelected = draftTheme.shapeName == kind.shapeId
                        PixelPetChoiceTile(
                            title = kind.displayName,
                            subtitle = kind.tagline,
                            selected = isSelected,
                            preview = {
                                ProceduralAvatar(
                                    config = vm.c.avatarConfig,
                                    state = previewState,
                                    theme = draftTheme.copy(shapeName = kind.shapeId, customShape = null),
                                    seed = selectedBot.avatarSeed,
                                    size = 52.dp,
                                    maxFps = 6,
                                    raySamples = 32,
                                    includeHalo = false,
                                    interactive = false,
                                )
                            },
                            onClick = {
                                draftTheme = draftTheme.copy(shapeName = kind.shapeId, customShape = null)
                                savedNotice = false
                            },
                        )
                    }
                    items(customPets) { pet ->
                        val isSelected = draftTheme.shapeName == pet.shapeId
                        PixelPetChoiceTile(
                            title = pet.name,
                            subtitle = "Custom",
                            selected = isSelected,
                            preview = {
                                ProceduralAvatar(
                                    config = vm.c.avatarConfig,
                                    state = previewState,
                                    theme = draftTheme.copy(shapeName = pet.shapeId, customShape = null),
                                    seed = selectedBot.avatarSeed,
                                    size = 52.dp,
                                    maxFps = 6,
                                    raySamples = 32,
                                    includeHalo = false,
                                    interactive = false,
                                )
                            },
                            onClick = {
                                draftTheme = draftTheme.copy(shapeName = pet.shapeId, customShape = null)
                                savedNotice = false
                            },
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MbSecondaryButton(
                        text = if (activeCustomPet != null) "Editar mi Pixel Art" else "Crear Pixel Art 16×16",
                        leadingIcon = {
                            Icon(
                                if (activeCustomPet != null) Icons.Rounded.Brush else Icons.Rounded.Add,
                                contentDescription = null,
                                tint = MbColors.TextPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        onClick = {
                            editorTargetPet = activeCustomPet ?: CustomPixelPet.createBlankTemplate(
                                id = "pet_${System.currentTimeMillis() % 100_000}",
                                name = "Mi ${selectedBot.name}",
                            )
                            showEditor = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (activeCustomPet != null) {
                        MbSecondaryButton(
                            text = "Nuevo",
                            onClick = {
                                editorTargetPet = CustomPixelPet.createBlankTemplate(
                                    id = "pet_${System.currentTimeMillis() % 100_000}",
                                    name = "Nueva Mascota",
                                )
                                showEditor = true
                            },
                        )
                    }
                }
            }

            // Gestures / Emotes preview
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "GESTOS Y EMOCIONES",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                    color = MbColors.TextMuted,
                    modifier = Modifier.padding(start = 4.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    emoteOptions.forEach { (stateKey, label) ->
                        MbPillChip(
                            text = label,
                            selected = previewState == stateKey,
                            onClick = {
                                previewState = stateKey
                                voiceSimLevel = if (stateKey == "listening") 0.85 else 0.0
                            },
                        )
                    }
                }
            }

            // Accent Color Swatches
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "COLOR DE ACENTO",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                    color = MbColors.TextMuted,
                    modifier = Modifier.padding(start = 4.dp),
                )
                MbCard(containerColor = MbColors.Surface) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        colorPalette.forEach { (label, pair) ->
                            val (argb, glowPreset) = pair
                            val selected = draftTheme.accentArgb == argb
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) MbColors.SurfaceElevated else MbColors.Bg)
                                    .border(
                                        width = if (selected) 1.dp else 0.5.dp,
                                        color = if (selected) Color(argb) else MbColors.Border,
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                    .mbClickable(pressedScale = 0.94f) {
                                        draftTheme = draftTheme.copy(
                                            accentArgb = argb,
                                            glow = glowPreset,
                                        )
                                        savedNotice = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb)),
                                ) {
                                    if (selected) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = Color.Black,
                                            modifier = Modifier.size(11.dp),
                                        )
                                    }
                                }
                                Text(
                                    label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) MbColors.TextPrimary else MbColors.TextSecondary,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }

        // Fixed clean bottom save bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MbColors.Bg),
        ) {
            HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MbPrimaryButton(
                    text = if (savedNotice) "Apariencia guardada ✓" else "Guardar apariencia",
                    onClick = {
                        vm.updateBotTheme(selectedBot.id, draftTheme.copy(customShape = null))
                        savedNotice = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PixelPetChoiceTile(
    title: String,
    subtitle: String,
    selected: Boolean,
    preview: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .width(96.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) MbColors.SurfaceElevated else MbColors.Surface)
            .border(
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 0.75.dp,
                    color = if (selected) MbColors.PureWhite else MbColors.Border,
                ),
                shape = RoundedCornerShape(16.dp),
            )
            .mbClickable(pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
    ) {
        preview()
        Text(
            title,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MbColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle,
            fontSize = 10.5.sp,
            color = MbColors.TextMuted,
            maxLines = 1,
        )
    }
}

package com.mobilebot.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mobilebot.app.avatar.CustomPixelPetAvatar
import com.mobilebot.app.avatar.CustomPixelPetRegistry
import com.mobilebot.avatar.CustomPixelPet

/**
 * Clean Noir Craft 16x16 Pixel Pet Creator & Share-Code Dialog (`HPET1:...`).
 * Zero external assets; users can paint, preview live emotes, mirror horizontally,
 * export/import compact share codes, and immediately equip their pet on any bot.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PixelPetEditorDialog(
    initialPet: CustomPixelPet = CustomPixelPet.createBlankTemplate(
        id = "pet_${System.currentTimeMillis() % 100_000}",
        name = "Mi Mascota",
    ),
    onDismiss: () -> Unit,
    onSaved: (CustomPixelPet) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val gridSize = CustomPixelPet.GRID_SIZE
    val palette = remember { CustomPixelPet.DEFAULT_PALETTE }

    var name by remember { mutableStateOf(initialPet.name) }
    var selectedKey by remember { mutableStateOf("W") }
    var mirrorMode by remember { mutableStateOf(true) }
    var previewState by remember { mutableStateOf("listening") }
    var shareInput by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val grid = remember {
        mutableStateListOf<String>().apply {
            addAll(
                if (initialPet.rows.size == gridSize && initialPet.rows.all { it.length == gridSize }) {
                    initialPet.rows
                } else {
                    CustomPixelPet.createBlankTemplate().rows
                },
            )
        }
    }

    val currentPet = remember(name, grid.toList()) {
        CustomPixelPet(
            id = initialPet.id,
            name = name.ifBlank { "Mi Mascota" },
            tagline = "Creada por ti",
            rows = grid.toList(),
            paletteHex = palette,
            eyeY = initialPet.eyeY,
            leftEyeX = initialPet.leftEyeX,
            rightEyeX = initialPet.rightEyeX,
            mouthX = initialPet.mouthX,
            mouthY = initialPet.mouthY,
        )
    }

    fun paintCell(r: Int, c: Int) {
        val ch = selectedKey.first()
        val rowChars = grid[r].toCharArray()
        rowChars[c] = ch
        if (mirrorMode) {
            val mirrorCol = gridSize - 1 - c
            rowChars[mirrorCol] = ch
        }
        grid[r] = String(rowChars)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MbColors.Surface,
            border = BorderStroke(0.75.dp, MbColors.Border),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Crear mascota 16×16",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        "Cerrar",
                        fontSize = 13.sp,
                        color = MbColors.TextSecondary,
                        modifier = Modifier.mbClickable(onClick = onDismiss),
                    )
                }

                // Live Preview + Emote Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MbColors.Bg)
                        .border(0.75.dp, MbColors.Border, RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CustomPixelPetAvatar(
                        pet = currentPet,
                        state = previewState,
                        size = 76.dp,
                        interactive = true,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                        Text(
                            name.ifBlank { "Mi Mascota" },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(
                                "listening" to "Atenta",
                                "thinking" to "Pensar",
                                "happy" to "Feliz",
                                "sleeping" to "Siesta",
                            ).forEach { (st, lbl) ->
                                MbPillChip(
                                    text = lbl,
                                    selected = previewState == st,
                                    onClick = { previewState = st },
                                )
                            }
                        }
                    }
                }

                MbTextField(
                    value = name,
                    onValueChange = { name = it.take(20) },
                    placeholder = "Nombre de tu mascota",
                )

                // Palette + Eraser + Mirror toggle
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    palette.forEach { (k, hex) ->
                        val color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.White)
                        val selected = selectedKey == k
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selected) 2.5.dp else 0.75.dp,
                                    color = if (selected) MbColors.PureWhite else MbColors.Border,
                                    shape = CircleShape,
                                )
                                .clickable { selectedKey = k },
                        )
                    }
                    MbPillChip(
                        text = "Borrador",
                        selected = selectedKey == ".",
                        onClick = { selectedKey = "." },
                    )
                    MbPillChip(
                        text = if (mirrorMode) "Espejo ✓" else "Espejo",
                        selected = mirrorMode,
                        onClick = { mirrorMode = !mirrorMode },
                    )
                }

                // 16x16 Interactive Paint Grid
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MbColors.Bg)
                        .border(0.75.dp, MbColors.Border, RoundedCornerShape(14.dp))
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    for (r in 0 until gridSize) {
                        val rowStr = grid[r]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            for (c in 0 until gridSize) {
                                val ch = rowStr[c].toString()
                                val hex = palette[ch]
                                val cellColor = if (hex == null) {
                                    Color(0xFF101216)
                                } else {
                                    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.White)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .background(cellColor)
                                        .clickable { paintCell(r, c) },
                                )
                            }
                        }
                    }
                }

                // Share / Import Code Controls
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbSecondaryButton(
                        text = "Copiar código",
                        onClick = {
                            CustomPixelPet.encodeShareCode(currentPet)
                                .onSuccess { code ->
                                    clipboard.setText(AnnotatedString(code))
                                    statusMsg = "Código HPET1 copiado (${code.length} chars)."
                                }
                                .onFailure { statusMsg = "Error: ${it.message}" }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    MbSecondaryButton(
                        text = if (showImport) "Ocultar" else "Importar",
                        onClick = { showImport = !showImport },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (showImport) {
                    MbTextField(
                        value = shareInput,
                        onValueChange = { shareInput = it },
                        placeholder = "Pega un código HPET1:...",
                    )
                    MbSecondaryButton(
                        text = "Cargar código",
                        onClick = {
                            CustomPixelPet.decodeShareCode(shareInput)
                                .onSuccess { imported ->
                                    name = imported.name
                                    grid.clear()
                                    grid.addAll(imported.rows)
                                    statusMsg = "Mascota '${imported.name}' importada."
                                    showImport = false
                                }
                                .onFailure { statusMsg = "Código inválido: ${it.message}" }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                statusMsg?.let { msg ->
                    Text(msg, fontSize = 12.sp, color = MbColors.Success)
                }

                Spacer(Modifier.height(2.dp))
                MbPrimaryButton(
                    text = "Guardar y usar mascota",
                    onClick = {
                        CustomPixelPetRegistry.upsert(currentPet)
                            .onSuccess { valid -> onSaved(valid) }
                            .onFailure { statusMsg = "Error al guardar: ${it.message}" }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

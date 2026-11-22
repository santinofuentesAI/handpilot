package com.mobilebot.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.avatar.AvatarConfig
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.GlowConfig
import com.mobilebot.avatar.GlowMode
import com.mobilebot.avatar.GlowPresets

/**
 * Sleek Noir Craft custom bot creator modal with live centered avatar preview,
 * visual silhouette picker, and tactile monochrome controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateBotDialog(
    avatarConfig: AvatarConfig,
    onDismiss: () -> Unit,
    onCreate: (name: String, role: String, systemPrompt: String, accentArgb: Int, shapeName: String, glow: GlowConfig) -> Unit,
) {
    val templates = listOf(
        Triple("Tutor PDF", "Tutor de Estudio y Libros", "Resume mis documentos, cita páginas exactas y crea preguntas clave."),
        Triple("Programador", "Ingeniero de Software", "Escribe código limpio, explica errores paso a paso y sugiere pruebas."),
        Triple("Coach", "Coach de Productividad", "Organiza mis metas diarias con pasos accionables y claros."),
        Triple("Creativo", "Director de Arte e Ideas", "Propone ideas originales, guiones y prompts visuales detallados."),
        Triple("Idiomas", "Profesor de Idiomas", "Practica conversación conmigo, corrige gramática y explica con ejemplos."),
    )
    val paletteOptions = listOf(
        0xFF4F7CFF.toInt() to GlowPresets.GROK_BLUE,
        0xFF00D09C.toInt() to GlowPresets.CODER_EMERALD,
        0xFFB565FF.toInt() to GlowPresets.DESIGN_AMETHYST,
        0xFFFF9F43.toInt() to GlowPresets.SUNSET_AMBER,
        0xFF00D2FF.toInt() to GlowConfig(doubleArrayOf(0.85, 1.0, 1.0), doubleArrayOf(0.0, 0.82, 1.0), doubleArrayOf(0.02, 0.22, 0.35), 0.88, GlowMode.HALO),
        0xFFFF4D6D.toInt() to GlowConfig(doubleArrayOf(1.0, 0.88, 0.90), doubleArrayOf(0.95, 0.20, 0.36), doubleArrayOf(0.32, 0.04, 0.10), 0.82, GlowMode.BREATH),
        0xFFFFD166.toInt() to GlowConfig(doubleArrayOf(1.0, 0.98, 0.85), doubleArrayOf(0.96, 0.78, 0.25), doubleArrayOf(0.35, 0.22, 0.04), 0.80, GlowMode.HALO),
    )
    val shapes = remember(avatarConfig) {
        listOf(
            "sphere" to "Esfera",
            "squircle" to "Squircle",
            "gem" to "Gema",
            "hex" to "Hexágono",
            "cloud" to "Nube",
            "starFlower" to "Flor",
            "heartChubby" to "Corazón",
            "shield" to "Escudo",
        ).filter { it.first in avatarConfig.shapeNames }
    }

    var name by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("Asistente Personal") }
    var prompt by remember { mutableStateOf("Eres un asistente personal claro, preciso y útil en español.") }
    var selectedColorIdx by remember { mutableIntStateOf(0) }
    var selectedShape by remember { mutableStateOf(shapes.firstOrNull()?.first ?: "sphere") }

    val (accentArgb, glowCfg) = paletteOptions[selectedColorIdx]
    val previewTheme = BotAvatarTheme(shapeName = selectedShape, glow = glowCfg, accentArgb = accentArgb)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MbColors.Surface,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.75.dp, MbColors.Border, RoundedCornerShape(26.dp)),
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProceduralAvatar(
                        config = avatarConfig,
                        state = "happy",
                        theme = previewTheme,
                        seed = 42,
                        size = 64.dp,
                        maxFps = 24,
                        raySamples = 96,
                        interactive = false,
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            "Nuevo bot",
                            fontSize = 19.sp,
                            letterSpacing = (-0.4).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        Text(
                            "Personaliza nombre, forma y rol",
                            fontSize = 12.5.sp,
                            color = MbColors.TextSecondary,
                        )
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    templates.forEach { (shortLabel, tplRole, tplPrompt) ->
                        MbPillChip(
                            text = shortLabel,
                            selected = role == tplRole,
                            onClick = {
                                if (name.isBlank()) name = shortLabel.replace(" ", "")
                                role = tplRole
                                prompt = tplPrompt
                            },
                        )
                    }
                }

                MbTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "Nombre (ej. Nova, Coach)",
                )
                MbTextField(
                    value = role,
                    onValueChange = { role = it },
                    placeholder = "Especialidad o rol",
                )
                MbTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = "Instrucciones de respuesta",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                )

                Text("Color y forma", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MbColors.TextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(paletteOptions.indices.toList()) { idx ->
                        val c = paletteOptions[idx].first
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .mbClickable(pressedScale = 0.90f) { selectedColorIdx = idx },
                        ) {
                            if (selectedColorIdx == idx) {
                                Box(Modifier.align(Alignment.Center).size(10.dp).clip(CircleShape).background(Color.White))
                            }
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(shapes, key = { it.first }) { (shId, shLabel) ->
                        MbPillChip(
                            text = shLabel,
                            selected = selectedShape == shId,
                            leadingIcon = {
                                ProceduralAvatar(
                                    config = avatarConfig,
                                    state = "idle",
                                    theme = BotAvatarTheme(shapeName = shId, glow = glowCfg, accentArgb = accentArgb),
                                    seed = 7,
                                    size = 20.dp,
                                    maxFps = 12,
                                    raySamples = 96,
                                    includeHalo = false,
                                    interactive = false,
                                )
                            },
                            onClick = { selectedShape = shId },
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbSecondaryButton(
                        text = "Cancelar",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    MbPrimaryButton(
                        text = "Crear bot",
                        onClick = {
                            onCreate(
                                name.ifBlank { "MiBot" },
                                role,
                                prompt,
                                accentArgb,
                                selectedShape,
                                glowCfg,
                            )
                        },
                        modifier = Modifier.weight(1.3f),
                    )
                }
            }
        }
    }
}

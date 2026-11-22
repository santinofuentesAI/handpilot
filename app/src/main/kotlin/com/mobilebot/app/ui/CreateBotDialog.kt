package com.mobilebot.app.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.window.Dialog
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.avatar.AvatarConfig
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.GlowConfig
import com.mobilebot.avatar.GlowMode
import com.mobilebot.avatar.GlowPresets

/**
 * Guided custom bot creator dialog allowing users to craft their own specialized AI agent
 * (name, role, personality tone, accent color, and live avatar silhouette) directly from Chat or Settings.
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
    var selectedColorIdx by remember { mutableIntStateOf(4) }
    var selectedShape by remember { mutableStateOf(shapes.firstOrNull()?.first ?: "sphere") }

    val (accentArgb, glowCfg) = paletteOptions[selectedColorIdx]
    val previewTheme = BotAvatarTheme(shapeName = selectedShape, glow = glowCfg, accentArgb = accentArgb)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF101521),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(accentArgb).copy(alpha = 0.40f), RoundedCornerShape(22.dp)),
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProceduralAvatar(
                        config = avatarConfig,
                        state = "happy",
                        theme = previewTheme,
                        seed = 42,
                        size = 56.dp,
                        maxFps = 24,
                        raySamples = 96,
                        interactive = false,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Crea tu Propio Bot", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Personaliza nombre, especialidad y estilo", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
                    }
                }

                Text("Elige una base rápida (opcional):", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    templates.forEach { (shortLabel, tplRole, tplPrompt) ->
                        FilterChip(
                            selected = role == tplRole,
                            onClick = {
                                if (name.isBlank()) name = shortLabel.replace(" ", "")
                                role = tplRole
                                prompt = tplPrompt
                            },
                            label = { Text(shortLabel) },
                        )
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nombre de tu bot (ej. Nova, Coach)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = role,
                    onValueChange = { role = it },
                    label = { Text("Especialidad / Rol") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text("¿Cómo debe responder?") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("Color y Silueta:", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(paletteOptions.indices.toList()) { idx ->
                        val c = paletteOptions[idx].first
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .clickable { selectedColorIdx = idx },
                        ) {
                            if (selectedColorIdx == idx) {
                                Box(Modifier.align(Alignment.Center).size(10.dp).clip(CircleShape).background(Color.White))
                            }
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(shapes, key = { it.first }) { (shId, shLabel) ->
                        FilterChip(
                            selected = selectedShape == shId,
                            onClick = { selectedShape = shId },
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
                            label = { Text(shLabel) },
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) { Text("Cancelar") }
                    Spacer(Modifier.width(8.dp))
                    Button(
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
                        colors = ButtonDefaults.buttonColors(containerColor = Color(accentArgb)),
                    ) {
                        Text("Crear y Chatear", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

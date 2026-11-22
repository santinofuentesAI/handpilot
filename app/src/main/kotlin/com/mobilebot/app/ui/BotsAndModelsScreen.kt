package com.mobilebot.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.mutableDoubleStateOf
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
import com.mobilebot.agent.ApiProviderKind
import com.mobilebot.agent.BrainMode
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.GlowConfig
import com.mobilebot.avatar.GlowMode
import com.mobilebot.avatar.GlowPresets
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelModality
import com.mobilebot.security.PermissionDecision
import com.mobilebot.security.ToolCategory

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BotsAndModelsScreen(vm: MobileBotViewModel) {
    var openAvatarStudio by remember { mutableStateOf(false) }
    var showCreateBotDialog by remember { mutableStateOf(false) }
    if (openAvatarStudio) {
        BotAvatarCustomizerScreen(vm = vm, onBack = { openAvatarStudio = false })
        return
    }

    val bots by vm.bots.collectAsState()
    val themes by vm.themes.collectAsState()
    val selectedId by vm.selectedBotId.collectAsState()
    val profile by vm.deviceProfile.collectAsState()
    val configFeedback by vm.botConfigFeedback.collectAsState()

    val selectedBot = bots.firstOrNull { it.id == selectedId } ?: bots.first()
    val selectedTheme = themes[selectedBot.id] ?: BotAvatarTheme()

    var showAdvancedBot by remember { mutableStateOf(false) }
    var botName by remember(selectedBot.id) { mutableStateOf(selectedBot.name) }
    var botRole by remember(selectedBot.id) { mutableStateOf(selectedBot.role) }
    var systemPrompt by remember(selectedBot.id) { mutableStateOf(selectedBot.systemPrompt) }
    var newBotName by remember { mutableStateOf("") }

    var brainMode by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.mode) }
    var localModelId by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.localModelId) }
    var apiProvider by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.apiProvider) }
    var apiKey by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.apiKey) }
    var baseUrl by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.apiBaseUrl) }
    var apiModel by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.apiModel) }
    var temperature by remember(selectedBot.id) { mutableDoubleStateOf(selectedBot.brainConfig.temperature) }
    var maxTokens by remember(selectedBot.id) { mutableIntStateOf(selectedBot.brainConfig.maxTokens) }

    val favoriteShapes = remember(vm.c.avatarConfig) {
        listOf("sphere", "squircle", "hex", "cloud", "gem", "starFlower").filter { it in vm.c.avatarConfig.shapeNames }
    }
    val localTextModels = remember {
        ModelCatalog.defaultModels.filter { it.modality == ModelModality.TEXT_LLM || it.modality == ModelModality.VISION_VLM }
    }

    if (showCreateBotDialog) {
        CreateBotDialog(
            avatarConfig = vm.c.avatarConfig,
            onDismiss = { showCreateBotDialog = false },
            onCreate = { name, role, prompt, accent, shape, glow ->
                vm.createCustomBot(
                    name = name,
                    role = role,
                    systemPrompt = prompt,
                    accentArgb = accent,
                    shapeName = shape,
                    glowConfig = glow,
                )
                showCreateBotDialog = false
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Mis Agentes IA", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Button(onClick = { showCreateBotDialog = true }) {
                    Text("+ Crear Bot")
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                items(bots, key = { it.id }) { b ->
                    val bTheme = themes[b.id] ?: BotAvatarTheme()
                    FilterChip(
                        selected = b.id == selectedBot.id,
                        onClick = { vm.selectBot(b.id) },
                        leadingIcon = {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(bTheme.accentArgb)))
                        },
                        label = { Text("@${b.name}") },
                    )
                }
            }
            configFeedback?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF00B894))
            }
        }

        // Clean Instructions & Identity Editor + Quick Templates + Duplicate/Delete
        item {
            val quickTemplates = listOf(
                Triple("Claro y Directo", "Asistente Claro y Ágil", "Responde en español claro, directo y práctico con viñetas cortas."),
                Triple("Programador", "Ingeniero de Software", "Eres especialista en Kotlin, Python, C++ y arquitectura limpia. Da código verificable y conciso."),
                Triple("Tutor de Libros", "Tutor de Estudio PDF", "Cita páginas exactas de mis libros cargados, resume conceptos clave y sugiere preguntas de repaso."),
                Triple("Director Creativo", "Diseñador Visual", "Especialista en prompts fotográficos y dirección de arte con estilo coherente y detallado."),
            )
            Card(colors = CardDefaults.cardColors(containerColor = Color(selectedTheme.accentArgb).copy(alpha = 0.10f)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        ProceduralAvatar(
                            config = vm.c.avatarConfig,
                            state = "idle",
                            theme = selectedTheme,
                            seed = selectedBot.avatarSeed,
                            size = 54.dp,
                            maxFps = 24,
                            raySamples = 96,
                            interactive = false,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Editar @${selectedBot.name}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${selectedBot.role} · Color #${"%06X".format(selectedTheme.accentArgb and 0xFFFFFF)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(selectedTheme.accentArgb),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { openAvatarStudio = true }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Colores y Avatar")
                        }
                        OutlinedButton(onClick = { vm.duplicateBot(selectedBot.id) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Duplicar")
                        }
                        OutlinedButton(
                            onClick = { vm.deleteBot(selectedBot.id) },
                            enabled = selectedBot.id != "grok_lite" && bots.size > 1,
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Eliminar", modifier = Modifier.size(16.dp))
                        }
                    }
                    Text("Plantillas rápidas de personalidad:", style = MaterialTheme.typography.labelSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quickTemplates) { (label, roleTpl, promptTpl) ->
                            FilterChip(
                                selected = botRole == roleTpl,
                                onClick = {
                                    botRole = roleTpl
                                    systemPrompt = promptTpl
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = botName,
                        onValueChange = { botName = it },
                        label = { Text("Nombre") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = botRole,
                        onValueChange = { botRole = it },
                        label = { Text("¿En qué ayuda? (Rol)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = systemPrompt,
                        onValueChange = { systemPrompt = it },
                        label = { Text("Instrucciones (¿Cómo debe responder?)") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { vm.updateBotIdentityAndInstructions(selectedBot.id, botName, botRole, systemPrompt) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Guardar Instrucciones")
                    }
                }
            }
        }

        // Clean Brain Mode + API Key (Simple) + Advanced Knobs Collapsed
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cerebro e Inteligencia (${selectedBot.name})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = brainMode == BrainMode.LOCAL_ONLY,
                            onClick = { brainMode = BrainMode.LOCAL_ONLY },
                            label = { Text("100% Offline") },
                        )
                        FilterChip(
                            selected = brainMode == BrainMode.HYBRID_SMART,
                            onClick = { brainMode = BrainMode.HYBRID_SMART },
                            label = { Text("Híbrido (Recomendado)") },
                        )
                        FilterChip(
                            selected = brainMode == BrainMode.API_ONLY,
                            onClick = { brainMode = BrainMode.API_ONLY },
                            label = { Text("Solo API Cloud") },
                        )
                    }

                    if (brainMode != BrainMode.LOCAL_ONLY) {
                        Text("Conectar cuenta o API opcional:", style = MaterialTheme.typography.labelSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                ApiProviderKind.GOOGLE_GEMINI to "Gemini",
                                ApiProviderKind.XAI_GROK to "Grok (xAI)",
                                ApiProviderKind.OPENAI_COMPATIBLE to "ChatGPT",
                                ApiProviderKind.ANTHROPIC to "Claude",
                                ApiProviderKind.OLLAMA_LAN to "Ollama WiFi",
                            ).forEach { (p, label) ->
                                FilterChip(
                                    selected = apiProvider == p,
                                    onClick = {
                                        apiProvider = p
                                        when (p) {
                                            ApiProviderKind.XAI_GROK -> { baseUrl = "https://api.x.ai/v1"; apiModel = "grok-3-mini" }
                                            ApiProviderKind.OPENAI_COMPATIBLE -> { baseUrl = "https://api.openai.com/v1"; apiModel = "gpt-4o-mini" }
                                            ApiProviderKind.ANTHROPIC -> { baseUrl = "https://api.anthropic.com/v1"; apiModel = "claude-3-5-haiku-latest" }
                                            ApiProviderKind.GOOGLE_GEMINI -> { baseUrl = "https://generativelanguage.googleapis.com/v1beta"; apiModel = "gemini-2.5-flash" }
                                            ApiProviderKind.OLLAMA_LAN -> { baseUrl = "http://192.168.1.50:11434/v1"; apiModel = "gemma3:4b" }
                                        }
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("API Key (déjala vacía si usas Offline o Ollama)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    TextButton(onClick = { showAdvancedBot = !showAdvancedBot }) {
                        Icon(if (showAdvancedBot) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (showAdvancedBot) "Ocultar Opciones Avanzadas" else "Opciones Avanzadas (Modelo Local, URL, Temperatura)")
                    }

                    if (showAdvancedBot) {
                        val activeLocalSpec = localTextModels.firstOrNull { it.id == localModelId }
                        Text("Modelo Local asignado (SLM / VLM):", style = MaterialTheme.typography.labelSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            localTextModels.forEach { spec ->
                                FilterChip(
                                    selected = localModelId == spec.id,
                                    onClick = { localModelId = spec.id },
                                    label = { Text(spec.displayName) },
                                )
                            }
                        }
                        if (activeLocalSpec != null && (activeLocalSpec.bestForTasks.isNotEmpty() || activeLocalSpec.reliabilityNote.isNotBlank())) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (activeLocalSpec.reliabilityNote.isNotBlank()) {
                                    MbBadge(activeLocalSpec.reliabilityNote, MbColors.Success)
                                }
                                activeLocalSpec.bestForTasks.forEach { tag ->
                                    MbBadge(tag, MbColors.Info)
                                }
                            }
                        }
                        OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("API Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = apiModel, onValueChange = { apiModel = it }, label = { Text("Modelo API exacto") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text("Temperatura: ${"%.2f".format(temperature)} · Máx. tokens: $maxTokens", style = MaterialTheme.typography.labelSmall)
                        Slider(value = temperature.toFloat(), onValueChange = { temperature = it.toDouble() }, valueRange = 0f..1.5f)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(512, 1024, 2048).forEach { tk ->
                                FilterChip(selected = maxTokens == tk, onClick = { maxTokens = tk }, label = { Text("$tk tok") })
                            }
                        }
                        val allowFiles = selectedBot.policyConfig.categoryOverrides[ToolCategory.WORKSPACE_WRITE] != PermissionDecision.DENY
                        val allowWeb = selectedBot.policyConfig.categoryOverrides[ToolCategory.WEB_NAVIGATE] != PermissionDecision.DENY
                        val allowShellAuto = selectedBot.policyConfig.categoryOverrides[ToolCategory.SHELL_EXEC] == PermissionDecision.ALLOW
                        Text("Permisos de Herramientas del Agente:", style = MaterialTheme.typography.labelSmall)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Guardar archivos en workspace", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = allowFiles, onCheckedChange = { vm.updateBotPermissions(selectedBot.id, it, allowWeb, allowShellAuto) })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Búsqueda Web / DeepSearch", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = allowWeb, onCheckedChange = { vm.updateBotPermissions(selectedBot.id, allowFiles, it, allowShellAuto) })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("Terminal sin confirmar cada comando", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = allowShellAuto, onCheckedChange = { vm.updateBotPermissions(selectedBot.id, allowFiles, allowWeb, it) })
                        }
                    }

                    Button(
                        onClick = {
                            vm.updateBotApiConfig(
                                botId = selectedBot.id,
                                mode = brainMode,
                                provider = apiProvider,
                                apiKey = apiKey,
                                baseUrl = baseUrl,
                                model = apiModel,
                                localModelId = localModelId,
                                temperature = temperature,
                                maxTokens = maxTokens,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Guardar Cerebro y Modelo")
                    }
                }
            }
        }

        // Clean Personal Avatar Quick Picker + Instant Colors
        item {
            val quickColorPalettes = listOf(
                0xFF4F7CFF.toInt() to GlowPresets.GROK_BLUE,
                0xFF00B894.toInt() to GlowPresets.CODER_EMERALD,
                0xFF9B59B6.toInt() to GlowPresets.DESIGN_AMETHYST,
                0xFFF39C12.toInt() to GlowPresets.SUNSET_AMBER,
                0xFF00D2FF.toInt() to GlowConfig(doubleArrayOf(0.85, 1.0, 1.0), doubleArrayOf(0.0, 0.82, 1.0), doubleArrayOf(0.02, 0.22, 0.35), 0.88, GlowMode.HALO),
                0xFFFF4D6D.toInt() to GlowConfig(doubleArrayOf(1.0, 0.88, 0.90), doubleArrayOf(0.95, 0.20, 0.36), doubleArrayOf(0.32, 0.04, 0.10), 0.82, GlowMode.BREATH),
                0xFFFF6B9D.toInt() to GlowConfig(doubleArrayOf(1.0, 0.92, 0.96), doubleArrayOf(0.98, 0.42, 0.62), doubleArrayOf(0.30, 0.08, 0.18), 0.78, GlowMode.HALO),
                0xFF607D8B.toInt() to GlowPresets.OBSIDIAN_FLAT,
            )
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Apariencia Personal y Colores", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    ProceduralAvatar(
                        config = vm.c.avatarConfig,
                        state = "happy",
                        theme = selectedTheme,
                        seed = selectedBot.avatarSeed,
                        size = 96.dp,
                        maxFps = profile.constraints.avatarMaxFps,
                        raySamples = profile.constraints.avatarRaySamples,
                    )
                    Text("Colores rápidos (Acento en chat + Glow):", style = MaterialTheme.typography.labelSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(quickColorPalettes) { (accent, glowCfg) ->
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color(accent))
                                    .clickable {
                                        vm.updateBotTheme(
                                            selectedBot.id,
                                            selectedTheme.copy(glow = glowCfg, accentArgb = accent),
                                        )
                                    },
                            ) {
                                if (selectedTheme.accentArgb == accent) {
                                    Box(
                                        Modifier.align(Alignment.Center).size(10.dp).clip(CircleShape).background(Color.White)
                                    )
                                }
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(favoriteShapes) { sh ->
                            FilterChip(
                                selected = selectedTheme.shapeName == sh,
                                onClick = {
                                    vm.updateBotAvatarStyle(
                                        botId = selectedBot.id,
                                        shapeName = sh,
                                        glow = selectedTheme.glow ?: GlowConfig(doubleArrayOf(0.94, 0.95, 1.0), doubleArrayOf(0.5, 0.57, 0.72), doubleArrayOf(0.1, 0.12, 0.2), 0.75),
                                        accentArgb = selectedTheme.accentArgb,
                                    )
                                },
                                label = { Text(sh) },
                            )
                        }
                    }
                    OutlinedButton(onClick = { openAvatarStudio = true }) {
                        Text("Estudio Completo (RGB Núcleo/Borde/Ojos/25 Siluetas)")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

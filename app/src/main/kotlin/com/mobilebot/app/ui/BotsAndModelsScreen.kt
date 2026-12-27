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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.agent.ApiProviderKind
import com.mobilebot.agent.BrainMode
import com.mobilebot.app.avatar.CustomPixelPetRegistry
import com.mobilebot.app.avatar.PixelPetKind
import com.mobilebot.app.avatar.ProceduralAvatar
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelModality
import com.mobilebot.runtime.PerformanceProfile

/**
 * Simple, beginner-friendly Bot Manager in Noir Craft aesthetic:
 * - Pick or create a bot in 1 tap.
 * - Customize name, personality template, and visual avatar/color cleanly.
 * - Technical settings (local model selection, optional external API, temperature) are collapsed under Advanced.
 */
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
    val configFeedback by vm.botConfigFeedback.collectAsState()
    val installedIds by vm.installedModelIds.collectAsState()
    val customModels by vm.customModels.collectAsState()

    val selectedBot = bots.firstOrNull { it.id == selectedId } ?: bots.first()
    val selectedTheme = themes[selectedBot.id] ?: BotAvatarTheme()
    val clipboard = LocalClipboardManager.current
    var shareFeedback by remember { mutableStateOf<String?>(null) }

    var showAdvancedBot by remember { mutableStateOf(false) }
    var confirmDeleteBot by remember { mutableStateOf(false) }
    var botName by remember(selectedBot.id) { mutableStateOf(selectedBot.name) }
    var botRole by remember(selectedBot.id) { mutableStateOf(selectedBot.role) }
    var systemPrompt by remember(selectedBot.id) { mutableStateOf(selectedBot.systemPrompt) }

    var brainMode by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.mode) }
    var localModelId by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.localModelId) }
    var apiProvider by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.apiProvider) }
    var apiKey by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.apiKey) }
    var baseUrl by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.apiBaseUrl) }
    var apiModel by remember(selectedBot.id) { mutableStateOf(selectedBot.brainConfig.apiModel) }
    var temperature by remember(selectedBot.id) { mutableDoubleStateOf(selectedBot.brainConfig.temperature) }
    var maxTokens by remember(selectedBot.id) { mutableIntStateOf(selectedBot.brainConfig.maxTokens) }

    val localTextModels = remember(customModels) {
        (ModelCatalog.defaultModels + customModels).filter { it.modality == ModelModality.TEXT_LLM }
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

    if (confirmDeleteBot) {
        MbConfirmDialog(
            title = "Eliminar bot",
            message = "¿Eliminar a ${selectedBot.name} y todo su historial de chat independiente?",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteBot(selectedBot.id) },
            onDismiss = { confirmDeleteBot = false },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MbColors.Bg).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(
                        "Mis bots",
                        fontSize = 22.sp,
                        letterSpacing = (-0.5).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        "Personaliza cómo se ven y cómo te ayudan",
                        fontSize = 12.5.sp,
                        color = MbColors.TextSecondary,
                    )
                }
                MbPrimaryButton(
                    text = "Nuevo",
                    leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                    onClick = { showCreateBotDialog = true },
                )
            }
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(bots, key = { it.id }) { b ->
                    val bTheme = themes[b.id] ?: BotAvatarTheme()
                    MbPillChip(
                        text = b.name,
                        selected = b.id == selectedBot.id,
                        leadingIcon = {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(bTheme.accentArgb)))
                        },
                        onClick = { vm.selectBot(b.id) },
                    )
                }
            }
            configFeedback?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 12.5.sp, color = MbColors.Success)
            }
        }

        // Main Friendly Bot Identity & Style Card
        item {
            val quickTemplates = listOf(
                Triple("Claro y directo", "Asistente Claro y Ágil", "Responde en español claro, directo y práctico con viñetas cortas."),
                Triple("Tutor de libros", "Tutor de Estudio PDF", "Cita páginas exactas de mis libros cargados, resume conceptos clave y sugiere preguntas de repaso."),
                Triple("Programador", "Ingeniero de Software", "Eres especialista en Kotlin, Python y C++. Da código verificable y conciso."),
                Triple("Creativo", "Director Creativo", "Ayuda a idear textos, guiones y prompts visuales claros y originales."),
            )
            MbCard(containerColor = MbColors.SurfaceElevated) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    ProceduralAvatar(
                        config = vm.c.avatarConfig,
                        state = "idle",
                        theme = selectedTheme,
                        seed = selectedBot.avatarSeed,
                        size = 58.dp,
                        maxFps = 24,
                        raySamples = 96,
                        interactive = false,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(selectedBot.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        Text(selectedBot.role, fontSize = 12.5.sp, color = MbColors.TextSecondary)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbSecondaryButton(
                        text = "Apariencia",
                        leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(17.dp)) },
                        onClick = { openAvatarStudio = true },
                        modifier = Modifier.weight(1f),
                    )
                    MbSecondaryButton(
                        text = "Duplicar",
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp)) },
                        onClick = { vm.duplicateBot(selectedBot.id) },
                    )
                    if (selectedBot.id != "mobile_bot" && bots.size > 1) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MbColors.SurfaceSoft)
                                .mbClickable { confirmDeleteBot = true },
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Eliminar", tint = MbColors.TextSecondary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                MbSecondaryButton(
                    text = "Compartir ficha del asistente (A2A)",
                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        clipboard.setText(AnnotatedString(vm.exportBotAgentCardJson(selectedBot.id)))
                        shareFeedback = "Ficha de ${selectedBot.name} copiada al portapapeles (sin claves ni datos privados)"
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                shareFeedback?.let { msg ->
                    Text(msg, fontSize = 13.sp, color = MbColors.Success)
                }

                Text("Estilo rápido", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MbColors.TextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(quickTemplates) { (label, roleTpl, promptTpl) ->
                        MbPillChip(
                            text = label,
                            selected = botRole == roleTpl,
                            onClick = {
                                botRole = roleTpl
                                systemPrompt = promptTpl
                            },
                        )
                    }
                }

                MbTextField(value = botName, onValueChange = { botName = it }, placeholder = "Nombre del bot")
                MbTextField(value = botRole, onValueChange = { botRole = it }, placeholder = "¿En qué te ayuda?")
                MbTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    placeholder = "Cómo quieres que responda...",
                    singleLine = false,
                    minLines = 3,
                    maxLines = 5,
                )
                MbPrimaryButton(
                    text = "Guardar cambios",
                    onClick = { vm.updateBotIdentityAndInstructions(selectedBot.id, botName, botRole, systemPrompt) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 1-Tap Pocket Pet Mascot Selector (Axo / Pingu / Kinoko / Custom 16x16 / Orbe clásico)
        item {
            val customPets by CustomPixelPetRegistry.pets.collectAsState()
            var showPetEditor by remember { mutableStateOf(false) }
            if (showPetEditor) {
                PixelPetEditorDialog(
                    onDismiss = { showPetEditor = false },
                    onSaved = { created ->
                        vm.updateBotTheme(selectedBot.id, selectedTheme.copy(shapeName = created.shapeId))
                        showPetEditor = false
                    },
                )
            }
            MbCard {
                MbSectionHeader(
                    title = "Mascota",
                    subtitle = "Elige Axo, Pingu, Kinoko o dibuja/importa la tuya (16×16).",
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelPetKind.entries.forEach { pet ->
                        MbPillChip(
                            text = "${pet.displayName} · ${pet.tagline}",
                            selected = selectedTheme.shapeName.equals(pet.shapeId, ignoreCase = true),
                            onClick = {
                                vm.updateBotTheme(selectedBot.id, selectedTheme.copy(shapeName = pet.shapeId))
                            },
                        )
                    }
                    customPets.forEach { custom ->
                        MbPillChip(
                            text = custom.name,
                            selected = selectedTheme.shapeName == custom.shapeId,
                            onClick = {
                                vm.updateBotTheme(selectedBot.id, selectedTheme.copy(shapeName = custom.shapeId))
                            },
                        )
                    }
                    MbPillChip(
                        text = "+ Crear mascota",
                        selected = false,
                        onClick = { showPetEditor = true },
                    )
                    MbPillChip(
                        text = "Orbe clásico",
                        selected = PixelPetKind.fromShapeName(selectedTheme.shapeName) == null &&
                            CustomPixelPetRegistry.findByShapeName(selectedTheme.shapeName) == null,
                        onClick = {
                            vm.updateBotTheme(selectedBot.id, selectedTheme.copy(shapeName = "gem"))
                        },
                    )
                }
            }
        }

        // Simple 1-tap Performance Profile before technical settings
        item {
            MbCard {
                MbSectionHeader(
                    title = "Rendimiento",
                    subtitle = "Ajusta velocidad y fidelidad en un toque sin tocar parámetros técnicos.",
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PerformanceProfile.entries.forEach { profile ->
                        val isSelected = maxTokens == profile.maxOutputTokens
                        MbPillChip(
                            text = profile.label,
                            selected = isSelected,
                            onClick = {
                                maxTokens = profile.maxOutputTokens
                                temperature = profile.factualTemperature.toDouble()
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
                        )
                    }
                }
                val activeProfile = PerformanceProfile.entries.firstOrNull { it.maxOutputTokens == maxTokens }
                    ?: PerformanceProfile.BALANCED
                Text(
                    "${activeProfile.summary} (${activeProfile.maxOutputTokens} tok máx.)",
                    fontSize = 12.sp,
                    color = MbColors.TextMuted,
                )
            }
        }

        // Collapsed Technical Engine & Optional API Section
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.mbClickable { showAdvancedBot = !showAdvancedBot }.padding(vertical = 4.dp),
            ) {
                Text(
                    if (showAdvancedBot) "Ocultar opciones avanzadas" else "Opciones avanzadas (modelo local, API opcional)",
                    fontSize = 13.sp,
                    color = MbColors.TextSecondary,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (showAdvancedBot) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MbColors.TextMuted,
                    modifier = Modifier.size(17.dp),
                )
            }
        }

        if (showAdvancedBot) {
            item {
                MbCard {
                    MbSectionHeader(
                        title = "Modo de funcionamiento",
                        subtitle = "Por defecto corre 100% local en tu teléfono sin claves ni cuentas.",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MbPillChip(
                            text = "100% Local (Offline)",
                            selected = brainMode == BrainMode.LOCAL_ONLY,
                            onClick = { brainMode = BrainMode.LOCAL_ONLY },
                        )
                        MbPillChip(
                            text = "Híbrido (Opcional)",
                            selected = brainMode == BrainMode.HYBRID_SMART,
                            onClick = { brainMode = BrainMode.HYBRID_SMART },
                        )
                        MbPillChip(
                            text = "Solo API externa",
                            selected = brainMode == BrainMode.API_ONLY,
                            onClick = { brainMode = BrainMode.API_ONLY },
                        )
                    }

                    Text("Modelo de texto local (✓ = ya instalado)", fontSize = 12.sp, color = MbColors.TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        localTextModels.forEach { m ->
                            val ready = m.isBundledStarter || m.id in installedIds
                            val shortName = m.displayName.substringBefore(" (").replace(" ✓", "")
                            MbPillChip(
                                text = if (ready) "$shortName ✓" else shortName,
                                selected = localModelId == m.id,
                                onClick = { localModelId = m.id },
                            )
                        }
                    }

                    if (brainMode != BrainMode.LOCAL_ONLY) {
                        Text("Proveedor externo (opcional)", fontSize = 12.sp, color = MbColors.TextSecondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                ApiProviderKind.GOOGLE_GEMINI to "Gemini",
                                ApiProviderKind.OPENAI_COMPATIBLE to "OpenAI / Compatible",
                                ApiProviderKind.ANTHROPIC to "Claude",
                                ApiProviderKind.OLLAMA_LAN to "Ollama WiFi",
                            ).forEach { (p, label) ->
                                MbPillChip(
                                    text = label,
                                    selected = apiProvider == p,
                                    onClick = {
                                        apiProvider = p
                                        when (p) {
                                            ApiProviderKind.OPENAI_COMPATIBLE -> { baseUrl = "https://api.openai.com/v1"; apiModel = "gpt-4o-mini" }
                                            ApiProviderKind.ANTHROPIC -> { baseUrl = "https://api.anthropic.com/v1"; apiModel = "claude-3-5-haiku-latest" }
                                            ApiProviderKind.GOOGLE_GEMINI -> { baseUrl = "https://generativelanguage.googleapis.com/v1beta"; apiModel = "gemini-2.5-flash" }
                                            ApiProviderKind.OLLAMA_LAN -> { baseUrl = "http://192.168.1.50:11434/v1"; apiModel = "gemma3:4b" }
                                        }
                                    },
                                )
                            }
                            MbPillChip(
                                text = "LM Studio WiFi",
                                selected = apiProvider == ApiProviderKind.OPENAI_COMPATIBLE && baseUrl.contains(":1234"),
                                onClick = {
                                    apiProvider = ApiProviderKind.OPENAI_COMPATIBLE
                                    baseUrl = "http://192.168.1.50:1234/v1"
                                    apiModel = "local-model"
                                },
                            )
                        }
                        MbTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            placeholder = "API Key (opcional — déjala vacía para modo offline)",
                        )
                    }

                    Text("Creatividad: ${"%.2f".format(temperature)}", fontSize = 12.sp, color = MbColors.TextSecondary)
                    Slider(
                        value = temperature.toFloat(),
                        onValueChange = { temperature = it.toDouble() },
                        valueRange = 0.0f..1.2f,
                    )

                    MbPrimaryButton(
                        text = "Guardar motor",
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
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

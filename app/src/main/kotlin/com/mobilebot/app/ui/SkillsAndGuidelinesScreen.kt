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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.app.data.UserGuideline
import com.mobilebot.app.data.UserSkillEntry
import com.mobilebot.ecosystem.SkillManager
import com.mobilebot.security.PromptGuard

/**
 * Beginner-friendly Noir Craft OLED studio for creating and managing:
 * - Tab 0: Custom Skills (`SKILL.md` reusable workflows, automatically security-checked before saving)
 * - Tab 1: Custom Guidelines (permanent rules/preferences injected into every chat & voice call)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SkillsAndGuidelinesScreen(
    vm: MobileBotViewModel,
    onNavigateTab: (Int) -> Unit = {},
) {
    val skills by vm.userSkills.collectAsState()
    val guidelines by vm.customGuidelines.collectAsState()
    val feedback by vm.skillsFeedback.collectAsState()
    val bots by vm.bots.collectAsState()
    val selectedBotId by vm.selectedBotId.collectAsState()

    val activeBot = bots.firstOrNull { it.id == selectedBotId } ?: bots.first()
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Mis Skills, 1 = Mis Guidelines

    // Skill editor state
    var skillName by remember { mutableStateOf("") }
    var skillDesc by remember { mutableStateOf("") }
    var skillSteps by remember { mutableStateOf("") }
    var skillPendingDelete by remember { mutableStateOf<UserSkillEntry?>(null) }

    // Guideline editor state
    var editingGuidelineId by remember { mutableStateOf<String?>(null) }
    var guideTitle by remember { mutableStateOf("") }
    var guideRule by remember { mutableStateOf("") }
    var guideScopeAll by remember { mutableStateOf(true) }
    var guidelinePendingDelete by remember { mutableStateOf<UserGuideline?>(null) }

    skillPendingDelete?.let { entry ->
        MbConfirmDialog(
            title = "Eliminar skill",
            message = "¿Eliminar tu skill '${entry.name}' de este teléfono?",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteCustomSkill(entry.name) },
            onDismiss = { skillPendingDelete = null },
        )
    }

    guidelinePendingDelete?.let { g ->
        MbConfirmDialog(
            title = "Eliminar guideline",
            message = "¿Eliminar la regla '${g.title}'? Los bots dejarán de seguirla.",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteCustomGuideline(g.id) },
            onDismiss = { guidelinePendingDelete = null },
        )
    }

    val skillTemplates = remember {
        listOf(
            Triple(
                "correo-formal",
                "Redacta correos claros, educados y listos para enviar.",
                "1. Pide o detecta el destinatario y el objetivo del correo.\n2. Escribe un asunto breve y un cuerpo de máximo 2 párrafos.\n3. Agrega un cierre amable y profesional en español.",
            ),
            Triple(
                "resumen-clase",
                "Convierte apuntes o fotos de pizarrón en un resumen de estudio.",
                "1. Extrae las 5 ideas principales con palabras sencillas.\n2. Agrega 3 preguntas rápidas de repaso con su respuesta.\n3. Destaca fechas, fórmulas o conceptos clave.",
            ),
            Triple(
                "control-gastos",
                "Organiza gastos del día o semana y calcula el total con código.",
                "1. Separa cada gasto por categoría (comida, transporte, casa, otros).\n2. Usa la calculadora real para sumar el total y el porcentaje de cada categoría.\n3. Sugiere 1 ajuste práctico para ahorrar.",
            ),
            Triple(
                "plan-entrenamiento",
                "Crea rutinas cortas en casa según el tiempo disponible.",
                "1. Pregunta o adapta la rutina al tiempo disponible (15 a 45 min).\n2. Divide en calentamiento, ejercicios principales con series y estiramiento.\n3. Incluye consejos de postura y seguridad.",
            ),
        )
    }

    val guidelineTemplates = remember {
        listOf(
            "Corto y directo" to "Responde siempre en español claro y conciso (máximo 5 líneas o viñetas cortas), sin rodeos.",
            "Sin tecnicismos" to "Explica todo en lenguaje cotidiano y fácil de entender, con ejemplos de la vida diaria.",
            "Paso a paso" to "Cuando pida ayuda con una tarea, divídela siempre en pasos numerados del 1 al 5.",
            "Verificar cifras" to "Nunca estimes cálculos mentales: usa siempre código para calcular y muestra el resultado exacto.",
            "Privacidad estricta" to "Recuérdame si algún texto que pego contiene teléfonos, correos o claves antes de compartirlo.",
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MbColors.Bg).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Skills y Guidelines",
                        fontSize = 22.sp,
                        letterSpacing = (-0.5).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    MbBadge("${skills.count { it.enabled }} skills · ${guidelines.count { it.enabled }} reglas", MbColors.Success)
                }
                Text(
                    "Enséñale a MobileBot tus propios pasos repetibles (Skills) y reglas fijas de comportamiento (Guidelines).",
                    fontSize = 12.5.sp,
                    color = MbColors.TextSecondary,
                )
                MbSegmentedToggle(
                    options = listOf("Mis Skills (${skills.size})", "Mis Guidelines (${guidelines.size})"),
                    selectedIndex = activeTab,
                    onSelect = {
                        activeTab = it
                        vm.clearSkillsFeedback()
                    },
                )
                feedback?.let { (msg, isErr) ->
                    Text(
                        msg,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isErr) MbColors.Danger else MbColors.Success,
                    )
                }
            }
        }

        if (activeTab == 0) {
            // ==================== TAB 0: CREAR Y GESTIONAR SKILLS ====================
            item(key = "create-skill-card") {
                val liveSafety = remember(skillName, skillDesc, skillSteps) {
                    if (skillName.isBlank() && skillSteps.isBlank()) null
                    else SkillManager.validateSkillSafety(SkillManager.buildSkillMarkdown(skillName, skillDesc, skillSteps))
                }
                MbCard(containerColor = MbColors.SurfaceElevated) {
                    MbSectionHeader(
                        title = "Crear nueva Skill",
                        subtitle = "Un flujo con pasos que el bot recuerda y sigue cuando se lo pides. Se valida por seguridad antes de guardar.",
                        trailing = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MbColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                    )

                    Text("Ideas rápidas (toca para rellenar)", fontSize = 12.sp, color = MbColors.TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(skillTemplates) { (tplName, tplDesc, tplSteps) ->
                            MbPillChip(
                                text = tplName.replace("-", " "),
                                selected = skillName == tplName,
                                onClick = {
                                    skillName = tplName
                                    skillDesc = tplDesc
                                    skillSteps = tplSteps
                                    vm.clearSkillsFeedback()
                                },
                            )
                        }
                    }

                    MbTextField(
                        value = skillName,
                        onValueChange = { skillName = it },
                        placeholder = "Nombre corto (ej: correo-formal, resumen-clase)",
                    )
                    MbTextField(
                        value = skillDesc,
                        onValueChange = { skillDesc = it },
                        placeholder = "¿Cuándo usarla? (ej: Cuando te pida redactar un correo)",
                    )
                    MbTextField(
                        value = skillSteps,
                        onValueChange = { skillSteps = it },
                        placeholder = "Pasos que debe seguir el bot:\n1. ...\n2. ...\n3. ...",
                        singleLine = false,
                        minLines = 3,
                        maxLines = 6,
                    )

                    liveSafety?.let { report ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = if (report.isSafe) MbColors.Success else MbColors.Danger,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                if (report.isSafe) {
                                    "Revisión de seguridad: segura y libre de comandos peligrosos"
                                } else {
                                    "Bloqueada: ${report.warnings.joinToString("; ")}"
                                },
                                fontSize = 12.sp,
                                color = if (report.isSafe) MbColors.Success else MbColors.Danger,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MbPrimaryButton(
                            text = "Guardar Skill",
                            enabled = skillName.isNotBlank() && skillSteps.isNotBlank(),
                            leadingIcon = { Icon(Icons.Rounded.Check, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                vm.saveCustomSkill(skillName, skillDesc, skillSteps)
                                if (liveSafety?.isSafe != false) {
                                    skillName = ""
                                    skillDesc = ""
                                    skillSteps = ""
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (skillName.isNotBlank() || skillSteps.isNotBlank()) {
                            MbSecondaryButton(
                                text = "Limpiar",
                                onClick = {
                                    skillName = ""
                                    skillDesc = ""
                                    skillSteps = ""
                                },
                            )
                        }
                    }
                }
            }

            item {
                MbSectionHeader(
                    title = "Skills disponibles (${skills.size})",
                    subtitle = "Activa las que quieras que tus bots usen automáticamente o pruébalas directo en el chat.",
                )
            }

            items(skills, key = { it.name }) { entry ->
                MbCard(
                    containerColor = if (entry.enabled) MbColors.SurfaceElevated else MbColors.Surface,
                    borderColor = if (entry.enabled) MbColors.Border else MbColors.BorderSubtle,
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    entry.name,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MbColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                MbBadge(
                                    text = if (entry.isBuiltIn) "Incluida" else "Propia",
                                    color = if (entry.isBuiltIn) MbColors.TextSecondary else MbColors.Success,
                                )
                            }
                            Text(
                                entry.description,
                                fontSize = 12.5.sp,
                                color = MbColors.TextSecondary,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = entry.enabled,
                            onCheckedChange = { vm.toggleUserSkill(entry.name, it) },
                        )
                    }

                    Text(
                        entry.bodyMarkdown.take(180),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MbColors.TextMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MbSecondaryButton(
                            text = "Probar en chat",
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp)) },
                            onClick = {
                                vm.sendMessage("Usa mi skill ${entry.name}: ayúdame paso a paso.")
                                onNavigateTab(0)
                            },
                        )
                        if (!entry.isBuiltIn) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MbColors.SurfaceSoft)
                                    .border(0.5.dp, MbColors.Border, CircleShape)
                                    .mbClickable {
                                        skillName = entry.name
                                        skillDesc = entry.description
                                        skillSteps = entry.bodyMarkdown
                                    },
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Editar skill", tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MbColors.SurfaceSoft)
                                    .border(0.5.dp, MbColors.Border, CircleShape)
                                    .mbClickable { skillPendingDelete = entry },
                            ) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Eliminar skill", tint = MbColors.TextSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        } else {
            // ==================== TAB 1: CREAR Y GESTIONAR GUIDELINES ====================
            item(key = "create-guideline-card") {
                val liveCheck = remember(guideTitle, guideRule) {
                    if (guideTitle.isBlank() && guideRule.isBlank()) null
                    else PromptGuard.detectInjectionRisk("$guideTitle\n$guideRule")
                }
                MbCard(containerColor = MbColors.SurfaceElevated) {
                    MbSectionHeader(
                        title = if (editingGuidelineId == null) "Nueva Guideline (Regla fija)" else "Editando Guideline",
                        subtitle = "Las guidelines activas se aplican automáticamente en cada chat y llamada de voz.",
                    )

                    Text("Plantillas listas para usar", fontSize = 12.sp, color = MbColors.TextSecondary)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        guidelineTemplates.forEach { (tplTitle, tplRule) ->
                            MbPillChip(
                                text = tplTitle,
                                selected = guideTitle == tplTitle,
                                onClick = {
                                    editingGuidelineId = null
                                    guideTitle = tplTitle
                                    guideRule = tplRule
                                    vm.clearSkillsFeedback()
                                },
                            )
                        }
                    }

                    MbTextField(
                        value = guideTitle,
                        onValueChange = { guideTitle = it },
                        placeholder = "Nombre de la regla (ej: Respuestas breves, Tono formal)",
                    )
                    MbTextField(
                        value = guideRule,
                        onValueChange = { guideRule = it },
                        placeholder = "Qué debe hacer siempre tu bot (ej: Responde siempre con ejemplos sencillos y sin tecnicismos)",
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                    )

                    Text("¿A quién aplica?", fontSize = 12.sp, color = MbColors.TextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MbPillChip(
                            text = "Todos mis bots",
                            selected = guideScopeAll,
                            onClick = { guideScopeAll = true },
                        )
                        MbPillChip(
                            text = "Solo ${activeBot.name}",
                            selected = !guideScopeAll,
                            onClick = { guideScopeAll = false },
                        )
                    }

                    liveCheck?.let { check ->
                        val hasIssue = check.matchedSignals.isNotEmpty() || check.hasLeakedSecrets
                        if (hasIssue) {
                            Text(
                                if (check.hasLeakedSecrets) {
                                    "Privacidad: detectamos posibles claves o datos sensibles (${check.leakedSecretTypes.joinToString()})."
                                } else {
                                    "Seguridad: texto bloqueado por señal de riesgo (${check.matchedSignals.joinToString()})."
                                },
                                fontSize = 12.sp,
                                color = MbColors.Danger,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MbPrimaryButton(
                            text = if (editingGuidelineId == null) "Guardar Guideline" else "Actualizar",
                            enabled = guideTitle.isNotBlank() && guideRule.isNotBlank(),
                            leadingIcon = { Icon(Icons.Rounded.Check, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                val scope = if (guideScopeAll) "ALL" else activeBot.id
                                vm.saveCustomGuideline(guideTitle, guideRule, scope, editingGuidelineId)
                                val safe = liveCheck == null || (liveCheck.matchedSignals.isEmpty() && !liveCheck.hasLeakedSecrets)
                                if (safe) {
                                    editingGuidelineId = null
                                    guideTitle = ""
                                    guideRule = ""
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (editingGuidelineId != null || guideTitle.isNotBlank() || guideRule.isNotBlank()) {
                            MbSecondaryButton(
                                text = "Cancelar",
                                onClick = {
                                    editingGuidelineId = null
                                    guideTitle = ""
                                    guideRule = ""
                                },
                            )
                        }
                    }
                }
            }

            if (guidelines.isEmpty()) {
                item {
                    MbCard(containerColor = MbColors.Surface) {
                        Text(
                            "Aún no has creado guidelines propias.",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        Text(
                            "Toca cualquiera de las plantillas de arriba (como \"Corto y directo\" o \"Sin tecnicismos\") y pulsa Guardar para que tus bots sigan tus reglas al instante.",
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = MbColors.TextSecondary,
                        )
                    }
                }
            } else {
                item {
                    MbSectionHeader(
                        title = "Tus Guidelines guardadas (${guidelines.size})",
                        subtitle = "Activa o pausa cualquier regla cuando quieras.",
                    )
                }
                items(guidelines, key = { it.id }) { g ->
                    val scopeLabel = if (g.scopeBotId == "ALL") {
                        "Todos los bots"
                    } else {
                        bots.firstOrNull { it.id == g.scopeBotId }?.name?.let { "Solo $it" } ?: g.scopeBotId
                    }
                    MbCard(
                        containerColor = if (g.enabled) MbColors.SurfaceElevated else MbColors.Surface,
                        borderColor = if (g.enabled) MbColors.Border else MbColors.BorderSubtle,
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(g.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                                MbBadge(scopeLabel, if (g.enabled) MbColors.Success else MbColors.TextMuted)
                            }
                            Switch(
                                checked = g.enabled,
                                onCheckedChange = { vm.toggleCustomGuideline(g.id, it) },
                            )
                        }
                        Text(g.ruleText, fontSize = 13.sp, lineHeight = 19.sp, color = MbColors.TextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MbSecondaryButton(
                                text = "Editar",
                                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp)) },
                                onClick = {
                                    editingGuidelineId = g.id
                                    guideTitle = g.title
                                    guideRule = g.ruleText
                                    guideScopeAll = g.scopeBotId == "ALL"
                                },
                            )
                            MbSecondaryButton(
                                text = "Eliminar",
                                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MbColors.TextPrimary, modifier = Modifier.size(14.dp)) },
                                onClick = { guidelinePendingDelete = g },
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

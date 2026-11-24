package com.mobilebot.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.security.PromptGuard

/**
 * Clean Noir Craft OLED Privacy & Personal Preferences screen:
 * - Teaches the bot lasting preferences in plain Spanish.
 * - Lets beginners verify pasted text for leaked tokens/secrets before sharing.
 * - Shows remembered bot permissions with safe 1-tap revoke.
 * - Collapses technical developer logs (failure journal, versioned skills, audit log) cleanly.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LearningAndSecurityScreen(vm: MobileBotViewModel) {
    val rules by vm.c.instinctStore.rules.collectAsState()
    val journalEntries by vm.c.failureJournal.entries.collectAsState()
    val lessons by vm.c.reflectionEngine.lessons.collectAsState()
    val skillHistory by vm.c.skillPatcher.history.collectAsState()
    val auditEntries by vm.c.auditTrail.entries.collectAsState()
    val bots by vm.bots.collectAsState()
    val selectedBotId by vm.selectedBotId.collectAsState()

    val activeBot = bots.firstOrNull { it.id == selectedBotId } ?: bots.first()
    val pendingFailures = journalEntries.count { !it.reflected }

    var feedbackText by remember { mutableStateOf("") }
    var feedbackSavedNotice by remember { mutableStateOf<String?>(null) }
    var injectionTestInput by remember { mutableStateOf("") }
    var auditFilter by remember { mutableStateOf("ALL") }
    var showTechnicalLogs by remember { mutableStateOf(false) }
    var rulePendingForget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var toolPendingRevoke by remember { mutableStateOf<String?>(null) }

    val filteredAudit = auditEntries.filter {
        auditFilter == "ALL" || it.outcome == auditFilter
    }

    rulePendingForget?.let { (ruleId, ruleText) ->
        MbConfirmDialog(
            title = "Olvidar preferencia",
            message = "¿Quitar esta regla aprendida: \"${ruleText.take(100)}\"?",
            confirmText = "Olvidar",
            onConfirm = { vm.forgetRule(ruleId) },
            onDismiss = { rulePendingForget = null },
        )
    }

    toolPendingRevoke?.let { toolName ->
        MbConfirmDialog(
            title = "Revocar permiso",
            message = "¿Quitar el permiso automático de '$toolName' para ${activeBot.name}? Te volverá a pedir confirmación antes de usarlo.",
            confirmText = "Revocar",
            onConfirm = { vm.revokeBotToolApproval(activeBot.id, toolName) },
            onDismiss = { toolPendingRevoke = null },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MbColors.Bg).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = MbColors.Success.copy(alpha = 0.35f),
            ) {
                MbSectionHeader(
                    title = "Privacidad y aprendizaje local",
                    subtitle = "Tus preferencias, chats y registros viven solo dentro de tu celular. Nada se sube a la nube.",
                    trailing = { MbBadge(text = "100% Local", color = MbColors.Success) },
                )
            }
        }

        // Reflection & User Preference Card
        item {
            MbCard {
                MbSectionHeader(
                    title = "Enseñar preferencia al bot",
                    subtitle = "Indícale cómo prefieres que te responda y lo recordará en próximas conversaciones.",
                )
                MbTextField(
                    value = feedbackText,
                    onValueChange = {
                        feedbackText = it
                        feedbackSavedNotice = null
                    },
                    placeholder = "Ej: Responde siempre en español corto y con viñetas",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbPrimaryButton(
                        text = "Guardar preferencia",
                        enabled = feedbackText.isNotBlank(),
                        leadingIcon = { Icon(Icons.Rounded.Check, contentDescription = null, tint = MbColors.PureBlack, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            vm.recordUserCorrectionAndReflect(feedbackText)
                            feedbackText = ""
                            feedbackSavedNotice = "Preferencia guardada localmente."
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (pendingFailures > 0) {
                        MbSecondaryButton(
                            text = "Mejorar ($pendingFailures)",
                            onClick = { vm.runReflectionNow() },
                        )
                    }
                }
                feedbackSavedNotice?.let {
                    Text(it, fontSize = 12.sp, color = MbColors.Success)
                }
            }
        }

        // Active Learned Rules
        if (rules.isNotEmpty()) {
            item {
                MbSectionHeader(
                    title = "Lo que tu bot recuerda (${rules.size})",
                    subtitle = "Aprueba o borra cualquier preferencia cuando quieras.",
                )
            }
            items(rules, key = { it.id }) { rule ->
                MbCard(contentPadding = 14.dp) {
                    Text(rule.ruleText, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                    Text(
                        if (rule.approvedByUser) "Activa · recordada en tus chats" else "Sugerida · esperando tu aprobación",
                        fontSize = 12.sp,
                        color = if (rule.approvedByUser) MbColors.Success else MbColors.TextSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!rule.approvedByUser) {
                            MbPrimaryButton(text = "Aprobar", onClick = { vm.approveRule(rule.id) })
                        }
                        MbSecondaryButton(
                            text = "Olvidar",
                            onClick = { rulePendingForget = rule.id to rule.ruleText },
                        )
                    }
                }
            }
        }

        // Per-Bot Remembered Policy Overrides
        if (activeBot.policyConfig.toolOverrides.isNotEmpty()) {
            item {
                MbSectionHeader(
                    title = "Permisos guardados (${activeBot.name})",
                    subtitle = "Acciones que autorizaste recordar para este bot.",
                )
            }
            items(activeBot.policyConfig.toolOverrides.entries.toList(), key = { "${activeBot.id}:${it.key}" }) { (tool, decision) ->
                MbCard(contentPadding = 14.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tool, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                            Text("Estado: ${decision.name}", fontSize = 12.sp, color = MbColors.TextSecondary)
                        }
                        MbSecondaryButton(text = "Revocar", onClick = { toolPendingRevoke = tool })
                    }
                }
            }
        }

        // Prompt Guard & Secret Leak Checker
        item {
            val assessment = remember(injectionTestInput) {
                if (injectionTestInput.isBlank()) null else PromptGuard.detectInjectionRisk(injectionTestInput)
            }
            MbCard {
                MbSectionHeader(
                    title = "Revisor de seguridad y claves",
                    subtitle = "Pega cualquier texto para comprobar si contiene contraseñas, tokens o intentos de engaño.",
                    trailing = { Icon(Icons.Rounded.Shield, contentDescription = null, tint = MbColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                )
                MbTextField(
                    value = injectionTestInput,
                    onValueChange = { injectionTestInput = it },
                    placeholder = "Pega un texto para revisarlo (ej: Bearer sk-...)",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                )
                assessment?.let { a ->
                    MbBadge(
                        text = if (a.isHighRisk) {
                            "Alerta (${a.riskScore}/100): ${a.matchedSignals.joinToString()}"
                        } else {
                            "Texto seguro (${a.riskScore}/100)"
                        },
                        color = if (a.isHighRisk) MbColors.Danger else MbColors.Success,
                    )
                    Text(
                        "Vista segura redactada: ${PromptGuard.sanitizeForAudit(injectionTestInput)}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MbColors.TextSecondary,
                    )
                }
            }
        }

        // Collapsed Technical Logs & Diagnostics (Clean for Beginners, Accessible for Power Users)
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.mbClickable { showTechnicalLogs = !showTechnicalLogs }.padding(vertical = 4.dp),
            ) {
                Text(
                    if (showTechnicalLogs) "Ocultar registro técnico" else "Registro técnico y auditoría (${auditEntries.size} eventos)",
                    fontSize = 13.sp,
                    color = MbColors.TextSecondary,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (showTechnicalLogs) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MbColors.TextMuted,
                    modifier = Modifier.size(17.dp),
                )
            }
        }

        if (showTechnicalLogs) {
            if (journalEntries.isNotEmpty()) {
                item { MbSectionHeader(title = "Diario de eventos (${journalEntries.size})") }
                items(journalEntries.takeLast(6).reversed(), key = { it.id }) { fe ->
                    MbCard(contentPadding = 12.dp) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${fe.kind.name} · ${fe.toolName ?: fe.taskCategory}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            MbBadge(
                                text = if (fe.reflected) "Aplicado" else "Pendiente",
                                color = if (fe.reflected) MbColors.Success else MbColors.Warning,
                            )
                        }
                        Text(fe.symptom.take(180), style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
                        fe.correctionOrFix?.let { fix ->
                            Text("Ajuste: $fix", style = MaterialTheme.typography.labelSmall, color = MbColors.Success)
                        }
                    }
                }
            }

            if (lessons.isNotEmpty()) {
                item { MbSectionHeader(title = "Lecciones guardadas (${lessons.size})") }
                items(lessons.takeLast(6).reversed(), key = { it.id }) { lesson ->
                    MbCard(contentPadding = 12.dp) {
                        Text("${lesson.symptom} → ${lesson.fix}", style = MaterialTheme.typography.bodySmall, color = MbColors.TextPrimary)
                    }
                }
            }

            if (skillHistory.isNotEmpty()) {
                item { MbSectionHeader(title = "Skills versionadas (${skillHistory.size})") }
                items(skillHistory.entries.toList(), key = { it.key }) { (skillId, versions) ->
                    val current = versions.lastOrNull()
                    if (current != null) {
                        MbCard(contentPadding = 12.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("$skillId (v${current.version})", fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                                    Text("Motivo: ${current.reason}", style = MaterialTheme.typography.labelSmall, color = MbColors.TextSecondary)
                                }
                                if (versions.size > 1) {
                                    MbSecondaryButton(text = "Revertir", onClick = { vm.rollbackSkill(skillId) })
                                }
                            }
                        }
                    }
                }
            }

            item {
                MbSectionHeader(title = "Registro de herramientas (${filteredAudit.size})")
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL" to "Todos", "ALLOWED" to "Permitidos", "BLOCKED" to "Bloqueados", "SUCCESS" to "OK", "ERROR" to "Error").forEach { (code, label) ->
                        MbPillChip(text = label, selected = auditFilter == code, onClick = { auditFilter = code })
                    }
                }
            }
            items(filteredAudit.takeLast(15).reversed(), key = { it.id }) { entry ->
                MbCard(contentPadding = 12.dp) {
                    Text(
                        "${entry.toolName} · ${entry.outcome}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        entry.argumentsSanitized.take(150),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MbColors.TextSecondary,
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

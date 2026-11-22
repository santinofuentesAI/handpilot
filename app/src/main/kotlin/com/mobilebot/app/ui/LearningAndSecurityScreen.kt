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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.mobilebot.security.PromptGuard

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
    var injectionTestInput by remember { mutableStateOf("") }
    var auditFilter by remember { mutableStateOf("ALL") }

    val filteredAudit = auditEntries.filter {
        auditFilter == "ALL" || it.outcome == auditFilter
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = MbColors.Success.copy(alpha = 0.35f),
            ) {
                MbSectionHeader(
                    title = "Automejora & Privacidad Local",
                    subtitle = "Tus reglas, auditoría y memoria se guardan solo en SQLite dentro de tu teléfono.",
                    trailing = { MbBadge(text = "100% Local", color = MbColors.Success) },
                )
            }
        }

        // Reflection & User Correction Card
        item {
            MbCard {
                MbSectionHeader(
                    title = "Enseñar preferencia o corrección",
                    subtitle = "El bot recuerda cómo quieres que responda en futuras sesiones.",
                )
                OutlinedTextField(
                    value = feedbackText,
                    onValueChange = { feedbackText = it },
                    placeholder = { Text("Ej: Siempre responde tablas en Markdown compacto") },
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            vm.recordUserCorrectionAndReflect(feedbackText)
                            feedbackText = ""
                        },
                        enabled = feedbackText.isNotBlank(),
                    ) {
                        Text("Guardar Aprendizaje")
                    }
                    OutlinedButton(
                        onClick = { vm.runReflectionNow() },
                        enabled = pendingFailures > 0,
                    ) {
                        Text("Reflexionar ($pendingFailures pendientes)")
                    }
                }
            }
        }

        // Prompt Guard Injection Checker
        item {
            val assessment = remember(injectionTestInput) {
                if (injectionTestInput.isBlank()) null else PromptGuard.detectInjectionRisk(injectionTestInput)
            }
            MbCard {
                MbSectionHeader(
                    title = "Escudo PromptGuard",
                    subtitle = "Detecta prompt-injection y oculta tokens/secretos antes de guardar logs.",
                )
                OutlinedTextField(
                    value = injectionTestInput,
                    onValueChange = { injectionTestInput = it },
                    placeholder = { Text("Prueba texto no confiable o secreto Bearer sk-...") },
                    modifier = Modifier.fillMaxWidth(),
                )
                assessment?.let { a ->
                    MbBadge(
                        text = "Riesgo Injection: ${a.riskScore}/100 · ${a.matchedSignals.joinToString().ifBlank { "Seguro" }}",
                        color = if (a.isHighRisk) MbColors.Danger else MbColors.Success,
                    )
                    Text(
                        "Audit Redactado: ${PromptGuard.sanitizeForAudit(injectionTestInput)}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MbColors.TextSecondary,
                    )
                }
            }
        }

        // Per-Bot Remembered Policy Overrides
        if (activeBot.policyConfig.toolOverrides.isNotEmpty()) {
            item {
                MbSectionHeader(title = "Permisos Recordados (${activeBot.name})")
            }
            items(activeBot.policyConfig.toolOverrides.entries.toList(), key = { "${activeBot.id}:${it.key}" }) { (tool, decision) ->
                MbCard(contentPadding = 10.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tool, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                            Text("Regla guardada: ${decision.name}", style = MaterialTheme.typography.labelSmall, color = MbColors.TextSecondary)
                        }
                        OutlinedButton(onClick = { vm.revokeBotToolApproval(activeBot.id, tool) }) {
                            Text("Revocar")
                        }
                    }
                }
            }
        }

        // Failure Journal Entries
        item {
            MbSectionHeader(title = "Diario de Fallos y Takeovers (${journalEntries.size})")
        }
        items(journalEntries.takeLast(8).reversed(), key = { it.id }) { fe ->
            MbCard(contentPadding = 10.dp) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${fe.kind.name} · ${fe.toolName ?: fe.taskCategory}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MbColors.TextPrimary,
                    )
                    MbBadge(
                        text = if (fe.reflected) "Reflexionado" else "Pendiente",
                        color = if (fe.reflected) MbColors.Success else MbColors.Warning,
                    )
                }
                Text(fe.symptom.take(180), style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
                fe.correctionOrFix?.let { fix ->
                    Text("Fix: $fix", style = MaterialTheme.typography.labelSmall, color = MbColors.Success)
                }
            }
        }

        item {
            MbSectionHeader(title = "Reglas e Instintos (${rules.size})")
        }
        items(rules, key = { it.id }) { rule ->
            MbCard(contentPadding = 10.dp) {
                Text(rule.ruleText, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                Text(
                    "Confianza: ${"%.2f".format(rule.confidence)} · Evidencia: ${rule.evidenceCount} · ${if (rule.approvedByUser) "Activa" else "Pendiente"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MbColors.TextSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!rule.approvedByUser) {
                        Button(onClick = { vm.approveRule(rule.id) }) { Text("Aprobar") }
                    }
                    OutlinedButton(onClick = { vm.forgetRule(rule.id) }) { Text("Olvidar") }
                }
            }
        }

        item {
            MbSectionHeader(title = "Lecciones de Errores (${lessons.size})")
        }
        items(lessons.takeLast(8).reversed(), key = { it.id }) { lesson ->
            MbCard(contentPadding = 10.dp) {
                Text("${lesson.symptom} -> ${lesson.fix}", style = MaterialTheme.typography.bodySmall, color = MbColors.TextPrimary)
            }
        }

        item {
            MbSectionHeader(title = "Skills Versionadas (${skillHistory.size})")
        }
        items(skillHistory.entries.toList(), key = { it.key }) { (skillId, versions) ->
            val current = versions.lastOrNull()
            if (current != null) {
                MbCard(contentPadding = 10.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("$skillId (v${current.version})", fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                            Text("Motivo: ${current.reason}", style = MaterialTheme.typography.labelSmall, color = MbColors.TextSecondary)
                        }
                        if (versions.size > 1) {
                            OutlinedButton(onClick = { vm.rollbackSkill(skillId) }) { Text("Revertir") }
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            MbSectionHeader(title = "Audit Log Inmutable (${filteredAudit.size})")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("ALL", "ALLOWED", "BLOCKED", "SUCCESS", "ERROR").forEach { f ->
                    FilterChip(selected = auditFilter == f, onClick = { auditFilter = f }, label = { Text(f) })
                }
            }
        }
        items(filteredAudit.takeLast(20).reversed(), key = { it.id }) { entry ->
            MbCard(contentPadding = 10.dp) {
                Text(
                    "${entry.toolName} [${entry.outcome}] (${entry.decision}) · ${entry.taint.name}",
                    style = MaterialTheme.typography.labelMedium,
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
        item { Spacer(Modifier.height(20.dp)) }
    }
}

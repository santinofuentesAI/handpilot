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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.security.NetworkSafetyGuard
import com.mobilebot.security.PromptGuard

/**
 * Clean Noir Craft OLED Cybersecurity, Privacy & Personal Preferences Hub:
 * - Live local cybersecurity posture checklist (5 active defenses).
 * - Suspicious URL / Anti-Phishing / Anti-SSRF link checker.
 * - Text, Prompt-Injection, Hidden-Unicode, and Leaked-Secret scanner.
 * - Lasting user preferences & remembered bot permissions with safe revoke confirmations.
 * - Collapsible technical diagnostics for power users.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LearningAndSecurityScreen(vm: MobileBotViewModel) {
    val rules by vm.c.instinctStore.rules.collectAsState()
    val journalEntries by vm.c.failureJournal.entries.collectAsState()
    val lessons by vm.c.reflectionEngine.lessons.collectAsState()
    val skillHistory by vm.c.skillPatcher.history.collectAsState()
    val auditEntries by vm.c.auditTrail.entries.collectAsState()
    val auditIntegrity by vm.c.auditTrail.integrity.collectAsState()
    val personalMemories by vm.personalMemories.collectAsState()
    val bots by vm.bots.collectAsState()
    val selectedBotId by vm.selectedBotId.collectAsState()
    val profile by vm.deviceProfile.collectAsState()
    val zeroOutboundLocked by vm.zeroOutboundLocked.collectAsState()
    val trafficRadar by vm.trafficRadar.collectAsState()
    val neuralBenchReport by vm.neuralBenchReport.collectAsState()
    val clipboard = LocalClipboardManager.current

    val activeBot = bots.firstOrNull { it.id == selectedBotId } ?: bots.first()
    val pendingFailures = journalEntries.count { !it.reflected }

    var feedbackText by remember { mutableStateOf("") }
    var feedbackSavedNotice by remember { mutableStateOf<String?>(null) }
    var diagnosticCopiedNotice by remember { mutableStateOf(false) }
    var radarCopiedNotice by remember { mutableStateOf(false) }
    var benchCopiedNotice by remember { mutableStateOf(false) }
    var injectionTestInput by remember { mutableStateOf("") }
    var urlCheckInput by remember { mutableStateOf("") }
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
        // Live Cybersecurity Posture Card
        item {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = MbColors.Success.copy(alpha = 0.35f),
            ) {
                MbSectionHeader(
                    title = "Escudo de Ciberseguridad",
                    subtitle = "Tus datos, chats, PDFs y claves viven cifrados solo en este celular.",
                    trailing = { MbBadge(text = "7/7 Activo", color = MbColors.Success) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf(
                        "Almacenamiento cifrado local AndroidKeyStore AES-GCM (allowBackup desactivado)",
                        "Registro de auditoría encadenado con SHA-256 (detecta alteraciones)",
                        "Bóveda cifrada AndroidKeyStore AES-256 para tokens OAuth",
                        "Defensa anti-Prompt Injection y caracteres Unicode ocultos",
                        "Bloqueo anti-SSRF, HTTP inseguro y enlaces de phishing",
                        "Confirmación biométrica (huella/PIN) ligada al hash de argumentos",
                        "Aislamiento entre bots: un bot externo no puede activar acciones sin tu permiso",
                    ).forEach { check ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = MbColors.Success, modifier = Modifier.padding(top = 2.dp).size(16.dp))
                            Text(check, fontSize = 13.5.sp, lineHeight = 19.sp, color = MbColors.TextSecondary)
                        }
                    }
                }
            }
        }

        // HandPilot v0.1.17: Radar de Tráfico Zero-Leak (Firewall saliente activo + Cerrojo Offline Total)
        item {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = if (zeroOutboundLocked) MbColors.Warning.copy(alpha = 0.6f) else MbColors.Success.copy(alpha = 0.35f),
            ) {
                MbSectionHeader(
                    title = "Radar de Tráfico Zero-Leak",
                    subtitle = "Firewall saliente activo: audita y bloquea cualquier dominio desde este celular.",
                    trailing = {
                        MbBadge(
                            text = if (zeroOutboundLocked) "Cerrojo Offline" else "${trafficRadar.size} hosts",
                            color = if (zeroOutboundLocked) MbColors.Warning else MbColors.Success,
                        )
                    },
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Cerrojo Offline Total (Kill Switch)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        Text(
                            if (zeroOutboundLocked) "ACTIVO · 0 bytes salientes permitidos (ni búsqueda ni APIs)." else "Permite solo búsquedas y Stellar autorizados por ti.",
                            fontSize = 12.sp,
                            color = if (zeroOutboundLocked) MbColors.Warning else MbColors.TextSecondary,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = zeroOutboundLocked,
                        onCheckedChange = { vm.toggleZeroOutboundLock(it) },
                    )
                }
                if (trafficRadar.isEmpty()) {
                    Text(
                        "0 conexiones salientes registradas en esta sesión. Tu IA opera 100% local.",
                        fontSize = 12.5.sp,
                        color = MbColors.Success,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        trafficRadar.take(8).forEach { rec ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        rec.host,
                                        fontSize = 12.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (rec.userBlocked) MbColors.Danger else MbColors.TextPrimary,
                                    )
                                    Text(
                                        "${rec.category} · ok=${rec.allowedCount} · block=${rec.blockedCount}",
                                        fontSize = 11.sp,
                                        color = MbColors.TextMuted,
                                    )
                                }
                                MbPillChip(
                                    text = if (rec.userBlocked) "Permitir" else "Bloquear",
                                    selected = rec.userBlocked,
                                    onClick = {
                                        if (rec.userBlocked) vm.unblockRadarHost(rec.host) else vm.blockRadarHost(rec.host)
                                    },
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbSecondaryButton(
                        text = "Actualizar",
                        onClick = { vm.refreshTrafficRadar() },
                        modifier = Modifier.weight(1f),
                    )
                    MbSecondaryButton(
                        text = if (radarCopiedNotice) "Prueba copiada ✓" else "Copiar prueba",
                        onClick = {
                            clipboard.setText(AnnotatedString(vm.exportPrivacyRadarReport()))
                            radarCopiedNotice = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // HandPilot v0.1.17: Banco de Pruebas Neural (8 pruebas epistémicas, código, SSRF y hardware)
        item {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = MbColors.Border,
            ) {
                MbSectionHeader(
                    title = "Banco de Pruebas Neural",
                    subtitle = "Laboratorio on-device: evalúa anti-alucinación, analizador de código, anti-SSRF y velocidad.",
                    trailing = {
                        neuralBenchReport?.let { rep ->
                            MbBadge(
                                text = "Grado ${rep.grade} · ${rep.passedCount}/${rep.totalCount}",
                                color = if (rep.passedCount == rep.totalCount) MbColors.Success else MbColors.Warning,
                            )
                        }
                    },
                )
                neuralBenchReport?.let { rep ->
                    Text(
                        "RAM libre: ${rep.availableRamMb}/${rep.totalRamMb} MB · ${rep.cpuCores} núcleos · dotprod=${if (rep.supportsDotProd) "SÍ" else "NO"} · ${"%.1f".format(rep.measuredTokensPerSec)} tok/s · Bat ${rep.batteryPercent}%",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MbColors.TextSecondary,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        rep.checks.forEach { chk ->
                            Text(
                                "${if (chk.passed) "✓" else "✗"} [${chk.id}] ${chk.title} (${chk.latencyMs}ms)",
                                fontSize = 12.sp,
                                color = if (chk.passed) MbColors.TextPrimary else MbColors.Danger,
                            )
                        }
                    }
                } ?: Text(
                    "Ejecuta 8 pruebas deterministas en tu celular para certificar las defensas locales de HandPilot.",
                    fontSize = 12.5.sp,
                    color = MbColors.TextSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    MbPrimaryButton(
                        text = "Ejecutar Diagnóstico (8)",
                        onClick = {
                            benchCopiedNotice = false
                            vm.runNeuralBenchmarkLab()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (neuralBenchReport != null) {
                        MbSecondaryButton(
                            text = if (benchCopiedNotice) "Copiado ✓" else "Copiar",
                            onClick = {
                                neuralBenchReport?.let {
                                    clipboard.setText(AnnotatedString(it.toShareableText()))
                                    benchCopiedNotice = true
                                }
                            },
                        )
                    }
                }
            }
        }

        // Beginner-friendly Hardware Check Card
        item {
            val totalGb = "%.1f".format(profile.memory.totalRamMb / 1024f)
            val freeMb = profile.memory.availableRamMb
            val accelLabel = if (profile.cpu.hasArmDotProd) "Acelerada ✓" else "Estándar"
            val speedBadgeColor = if (freeMb >= 1800L) MbColors.Success else MbColors.Warning
            val plainTip = when {
                freeMb >= 2200L -> "Tienes buena memoria libre para chatear rápido o crear imágenes sin cerrar otras apps."
                freeMb >= 1200L -> "Ideal para respuestas rápidas con modelos ligeros (Bonsai 1.7B o Qwen 0.8B)."
                else -> "Memoria justa en este momento: cierra apps pesadas o usa un modelo ultra ligero para más fluidez."
            }
            MbCard {
                MbSectionHeader(
                    title = "Comprobar mi teléfono",
                    subtitle = "Estado fácil de entender para saber qué modelos corren mejor en tu equipo.",
                    trailing = { MbBadge(text = "${freeMb} MB libres", color = speedBadgeColor) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "• Memoria del equipo: $totalGb GB totales · $freeMb MB disponibles ahora",
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = MbColors.TextPrimary,
                    )
                    Text(
                        "• Velocidad de procesador ARM64: $accelLabel",
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = MbColors.TextSecondary,
                    )
                    Text(
                        plainTip,
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                        color = MbColors.TextSecondary,
                    )
                }
                Spacer(Modifier.height(4.dp))
                MbSecondaryButton(
                    text = if (diagnosticCopiedNotice) "Diagnóstico copiado al portapapeles ✓" else "Copiar diagnóstico",
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            tint = MbColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        clipboard.setText(AnnotatedString(vm.buildDeviceDiagnosticReport()))
                        diagnosticCopiedNotice = true
                    },
                )
            }
        }

        // Suspicious Link Checker (Anti-Phishing / Anti-SSRF)
        item {
            val urlVerdict = remember(urlCheckInput) {
                if (urlCheckInput.isBlank()) null else NetworkSafetyGuard.auditUrlForUser(urlCheckInput)
            }
            MbCard {
                MbSectionHeader(
                    title = "Verificador de enlaces",
                    subtitle = "Pega un enlace antes de abrirlo para detectar HTTP inseguro, phishing (xn--), credenciales ocultas o SSRF.",
                    trailing = { Icon(Icons.Rounded.Link, contentDescription = null, tint = MbColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                )
                MbTextField(
                    value = urlCheckInput,
                    onValueChange = { urlCheckInput = it },
                    placeholder = "Ej: https://ejemplo.com o enlace sospechoso...",
                )
                urlVerdict?.let { v ->
                    val badgeColor = when (v.level) {
                        "SAFE" -> MbColors.Success
                        "WARNING" -> MbColors.Warning
                        else -> MbColors.Danger
                    }
                    MbBadge(text = v.summary, color = badgeColor)
                    v.details.forEach { d ->
                        Text("• $d", fontSize = 12.sp, color = MbColors.TextSecondary)
                    }
                }
            }
        }

        // Prompt Guard, Hidden-Unicode & Secret Leak Checker
        item {
            val assessment = remember(injectionTestInput) {
                if (injectionTestInput.isBlank()) null else PromptGuard.detectInjectionRisk(injectionTestInput)
            }
            MbCard {
                MbSectionHeader(
                    title = "Revisor de textos y claves",
                    subtitle = "Detecta contraseñas, tokens, tarjetas, texto invisible oculto o intentos de manipulación antes de compartir.",
                    trailing = { Icon(Icons.Rounded.Shield, contentDescription = null, tint = MbColors.TextSecondary, modifier = Modifier.size(18.dp)) },
                )
                MbTextField(
                    value = injectionTestInput,
                    onValueChange = { injectionTestInput = it },
                    placeholder = "Pega un texto para revisarlo (ej: Bearer sk-..., tarjeta o prompt)",
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                )
                assessment?.let { a ->
                    val anyRisk = a.isHighRisk || a.matchedSignals.isNotEmpty() || a.hasLeakedSecrets
                    MbBadge(
                        text = when {
                            a.isHighRisk -> "Riesgo alto (${a.riskScore}/100): ${a.matchedSignals.joinToString()}"
                            a.hasLeakedSecrets -> "Datos sensibles detectados (${a.leakedSecretTypes.size})"
                            a.matchedSignals.isNotEmpty() -> "Señal sospechosa: ${a.matchedSignals.joinToString()}"
                            else -> "Texto limpio y seguro (0/100)"
                        },
                        color = if (anyRisk) MbColors.Danger else MbColors.Success,
                    )
                    if (a.hasLeakedSecrets) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            a.leakedSecretTypes.forEach { secretType ->
                                MbBadge(text = secretType, color = MbColors.Danger)
                            }
                        }
                    }
                    Text(
                        "Vista segura redactada: ${PromptGuard.sanitizeForAudit(injectionTestInput)}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MbColors.TextSecondary,
                    )
                }
            }
        }

        // Reflection & User Preference Card
        item {
            MbCard {
                MbSectionHeader(
                    title = "Enseñar preferencia rápida",
                    subtitle = "Indícale cómo prefieres que responda (o usa Skills y Reglas para control completo).",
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

        // Personal Encrypted Memory Vault ("Olvida = borrado real")
        if (personalMemories.isNotEmpty()) {
            item {
                MbSectionHeader(
                    title = "Memoria personal cifrada (${personalMemories.size})",
                    subtitle = "Cifrada con AndroidKeyStore AES-GCM en tu dispositivo. Puedes borrar cualquier dato al instante.",
                )
            }
            items(personalMemories, key = { "mem:${it.id}" }) { mem ->
                MbCard(contentPadding = 12.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(mem.fact, fontSize = 13.5.sp, color = MbColors.TextPrimary, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        MbSecondaryButton(text = "Olvidar", onClick = { vm.forgetPersonalMemoryById(mem.id) })
                    }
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
                item { MbSectionHeader(title = "Historial de skills (${skillHistory.size})") }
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
                val chainBadgeText = if (auditIntegrity.valid) {
                    "SHA-256 + HMAC Keystore (${auditIntegrity.verifiedCount} · MAC ${auditIntegrity.macVerifiedCount} · ${auditIntegrity.headHash.take(8)})"
                } else {
                    "Alerta: cadena/MAC alterada en índice #${auditIntegrity.brokenAtIndex}"
                }
                MbSectionHeader(
                    title = "Registro de herramientas (${filteredAudit.size})",
                    subtitle = chainBadgeText,
                    trailing = {
                        MbBadge(
                            text = if (auditIntegrity.valid) "Íntegra ✓" else "Alterada",
                            color = if (auditIntegrity.valid) MbColors.Success else MbColors.Danger,
                        )
                    },
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("ALL" to "Todos", "ALLOWED" to "Permitidos", "BLOCKED" to "Bloqueados", "SUCCESS" to "OK", "ERROR" to "Error").forEach { (code, label) ->
                        MbPillChip(text = label, selected = auditFilter == code, onClick = { auditFilter = code })
                    }
                }
            }
            items(filteredAudit.takeLast(15).reversed(), key = { it.id }) { entry ->
                MbCard(contentPadding = 12.dp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${entry.toolName} · ${entry.outcome}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (entry.biometricVerified) {
                                MbBadge(text = "Huella ✓", color = MbColors.Success)
                            }
                            if (entry.entryMac.isNotBlank()) {
                                MbBadge(text = "HMAC", color = MbColors.TextSecondary)
                            }
                        }
                    }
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

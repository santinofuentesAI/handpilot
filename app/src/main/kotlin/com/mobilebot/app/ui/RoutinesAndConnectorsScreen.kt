package com.mobilebot.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.app.platform.AndroidCalendarReader
import com.mobilebot.app.platform.RecentNotificationsStore
import com.mobilebot.ecosystem.McpServerConfig
import com.mobilebot.ecosystem.OAuthProvider
import com.mobilebot.ecosystem.RoutineSpec
import com.mobilebot.ecosystem.RoutineTriggerType

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutinesAndConnectorsScreen(vm: MobileBotViewModel) {
    val context = LocalContext.current
    val routines by vm.routines.collectAsState()
    val routineStatus by vm.routineStatus.collectAsState()
    val mcpServers by vm.mcpServers.collectAsState()
    val mcpSyncStatus by vm.mcpSyncStatus.collectAsState()
    val oauthConnected by vm.oauthConnected.collectAsState()
    val oauthFeedback by vm.oauthFeedback.collectAsState()
    val lastOAuthUrl by vm.lastOAuthUrl.collectAsState()
    val a11yNodes by vm.a11yNodes.collectAsState()
    val morningBriefing by vm.morningBriefing.collectAsState()

    var subTab by remember { mutableIntStateOf(0) }
    var routinePendingDelete by remember { mutableStateOf<RoutineSpec?>(null) }
    var mcpPendingDelete by remember { mutableStateOf<McpServerConfig?>(null) }

    routinePendingDelete?.let { spec ->
        MbConfirmDialog(
            title = "Eliminar rutina",
            message = "¿Eliminar la rutina '${spec.name}'? Dejará de ejecutarse automáticamente.",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteRoutine(spec.id) },
            onDismiss = { routinePendingDelete = null },
        )
    }

    mcpPendingDelete?.let { srv ->
        MbConfirmDialog(
            title = "Quitar servidor MCP",
            message = "¿Quitar '${srv.name}' (${srv.url}) de tus conectores?",
            confirmText = "Quitar",
            onConfirm = { vm.removeMcpServer(srv.id) },
            onDismiss = { mcpPendingDelete = null },
        )
    }

    Column(Modifier.fillMaxSize().background(MbColors.Bg)) {
        MbSegmentedToggle(
            options = listOf("Rutinas", "MCP", "OAuth", "Android", "Stellar"),
            selectedIndex = subTab,
            onSelect = { subTab = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )

        when (subTab) {
            0 -> {
                var rName by remember { mutableStateOf("Resumen Matutino") }
                var rPrompt by remember { mutableStateOf("Resume mis libros o últimas notas guardadas.") }
                var rType by remember { mutableStateOf(RoutineTriggerType.PERIODIC_WORKMANAGER) }
                var rInterval by remember { mutableStateOf("360") }
                var rKeyword by remember { mutableStateOf("urgente") }
                var rAlarmMin by remember { mutableStateOf("30") }

                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated, borderColor = MbColors.Success.copy(alpha = 0.35f)) {
                            MbSectionHeader(
                                title = "Resumen del día (Night Shift)",
                                subtitle = "Generado 100% en tu teléfono sin enviar ni publicar nada.",
                                trailing = { MbBadge(text = "Offline", color = MbColors.Success) },
                            )
                            Text(
                                morningBriefing.ifBlank { "Toca 'Actualizar ahora' para generar tu resumen con agenda, memoria personal y estado de seguridad." },
                                fontSize = 12.5.sp,
                                color = MbColors.TextSecondary,
                            )
                            MbSecondaryButton(
                                text = "Actualizar resumen ahora",
                                onClick = { vm.refreshMorningBriefingNow() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            MbSectionHeader(
                                title = "Rutinas automáticas locales",
                                subtitle = "Programa recordatorios, resúmenes o alertas en tu teléfono sin depender de servidores externos.",
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                MbPillChip(
                                    text = "Resumen Matutino",
                                    selected = rName == "Resumen Matutino",
                                    onClick = {
                                        rName = "Resumen Matutino"
                                        rPrompt = "Resume mis documentos recientes y crea una lista de 3 prioridades."
                                        rType = RoutineTriggerType.PERIODIC_WORKMANAGER
                                        rInterval = "720"
                                    },
                                )
                                MbPillChip(
                                    text = "Repaso en 1h",
                                    selected = rName == "Repaso de Estudio",
                                    onClick = {
                                        rName = "Repaso de Estudio"
                                        rPrompt = "Genera 3 preguntas de repaso de mi último PDF cargado."
                                        rType = RoutineTriggerType.EXACT_ALARM
                                        rAlarmMin = "60"
                                    },
                                )
                                MbPillChip(
                                    text = "Filtro Urgente",
                                    selected = rName == "Alerta Urgente",
                                    onClick = {
                                        rName = "Alerta Urgente"
                                        rPrompt = "Extrae la acción requerida de la notificación y guárdala en notas/pendientes.md"
                                        rType = RoutineTriggerType.NOTIFICATION_KEYWORD
                                        rKeyword = "urgente"
                                    },
                                )
                            }
                            MbTextField(value = rName, onValueChange = { rName = it }, placeholder = "Nombre de la rutina")
                            MbTextField(
                                value = rPrompt,
                                onValueChange = { rPrompt = it },
                                placeholder = "Qué debe hacer tu bot",
                                singleLine = false,
                                minLines = 2,
                                maxLines = 4,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                MbPillChip(text = "Periódica", selected = rType == RoutineTriggerType.PERIODIC_WORKMANAGER, onClick = { rType = RoutineTriggerType.PERIODIC_WORKMANAGER })
                                MbPillChip(text = "Alarma exacta", selected = rType == RoutineTriggerType.EXACT_ALARM, onClick = { rType = RoutineTriggerType.EXACT_ALARM })
                                MbPillChip(text = "Palabra en notificación", selected = rType == RoutineTriggerType.NOTIFICATION_KEYWORD, onClick = { rType = RoutineTriggerType.NOTIFICATION_KEYWORD })
                            }
                            when (rType) {
                                RoutineTriggerType.PERIODIC_WORKMANAGER -> MbTextField(value = rInterval, onValueChange = { rInterval = it }, placeholder = "Cada cuántos minutos (mínimo 15)")
                                RoutineTriggerType.EXACT_ALARM -> MbTextField(value = rAlarmMin, onValueChange = { rAlarmMin = it }, placeholder = "Ejecutar en cuántos minutos")
                                RoutineTriggerType.NOTIFICATION_KEYWORD -> MbTextField(value = rKeyword, onValueChange = { rKeyword = it }, placeholder = "Palabra clave en notificación entrante")
                            }
                            MbPrimaryButton(
                                text = "Guardar rutina",
                                enabled = rName.isNotBlank() && rPrompt.isNotBlank(),
                                onClick = {
                                    vm.addRoutine(
                                        name = rName,
                                        prompt = rPrompt,
                                        triggerType = rType,
                                        intervalMinutes = rInterval.toLongOrNull() ?: 360L,
                                        triggerKeyword = rKeyword,
                                        alarmDelayMinutes = rAlarmMin.toLongOrNull() ?: 30L,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            routineStatus?.let { Text(it, fontSize = 12.sp, color = MbColors.Success) }
                        }
                    }
                    items(routines, key = { it.id }) { spec ->
                        MbCard(contentPadding = 14.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(spec.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                                    Text("${spec.triggerType.name} · ${spec.botId}", fontSize = 11.5.sp, color = MbColors.TextSecondary)
                                }
                                Switch(checked = spec.enabled, onCheckedChange = { vm.toggleRoutine(spec.id, it) })
                            }
                            Text(spec.prompt, fontSize = 13.sp, color = MbColors.TextPrimary)
                            Text("Último resultado: ${spec.lastOutcome}", fontSize = 11.5.sp, color = MbColors.TextMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MbSecondaryButton(text = "Ejecutar ahora", onClick = { vm.runRoutineNow(spec) })
                                MbSecondaryButton(text = "Eliminar", onClick = { routinePendingDelete = spec })
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }

            1 -> {
                var srvName by remember { mutableStateOf("MCP Local / LAN") }
                var srvUrl by remember { mutableStateOf("http://192.168.1.50:8765/mcp") }
                var srvToken by remember { mutableStateOf("") }

                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            MbSectionHeader(
                                title = "Conectores MCP (opcional)",
                                subtitle = "Toda herramienta externa queda aislada como no confiable y pide tu aprobación antes de actuar.",
                                trailing = { MbBadge(text = "Aislado", color = MbColors.Success) },
                            )
                            MbTextField(value = srvName, onValueChange = { srvName = it }, placeholder = "Nombre del servidor")
                            MbTextField(value = srvUrl, onValueChange = { srvUrl = it }, placeholder = "Dirección URL (https://... o LAN)")
                            MbTextField(value = srvToken, onValueChange = { srvToken = it }, placeholder = "Token de acceso (opcional)")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                MbPrimaryButton(
                                    text = "Añadir MCP",
                                    enabled = srvName.isNotBlank() && srvUrl.isNotBlank(),
                                    onClick = { vm.addMcpServer(srvName, srvUrl, srvToken) },
                                    modifier = Modifier.weight(1f),
                                )
                                MbSecondaryButton(
                                    text = "Sincronizar",
                                    onClick = { vm.syncMcpToolsNow() },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            mcpSyncStatus?.let { Text(it, fontSize = 12.sp, color = MbColors.Success) }
                        }
                    }
                    items(mcpServers, key = { it.id }) { srv ->
                        MbCard(contentPadding = 14.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(srv.name, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                                    Text(srv.url, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MbColors.TextSecondary)
                                }
                                Switch(checked = srv.enabled, onCheckedChange = { vm.toggleMcpServer(srv.id, it) })
                            }
                            MbSecondaryButton(text = "Quitar servidor", onClick = { mcpPendingDelete = srv })
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }

            2 -> {
                var selectedProvider by remember { mutableStateOf(OAuthProvider.GITHUB) }
                var clientId by remember { mutableStateOf("") }
                var authCode by remember { mutableStateOf("") }
                var manualToken by remember { mutableStateOf("") }

                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            MbSectionHeader(
                                title = "Bóveda OAuth cifrada",
                                subtitle = "Tus tokens se cifran con AndroidKeyStore AES-256 solo dentro de tu celular.",
                                trailing = { MbBadge(text = "AES-256", color = MbColors.Success) },
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OAuthProvider.entries.forEach { p ->
                                    val isConn = oauthConnected[p] == true
                                    MbPillChip(
                                        text = "${p.name}${if (isConn) " ✓" else ""}",
                                        selected = selectedProvider == p,
                                        onClick = { selectedProvider = p },
                                    )
                                }
                            }
                            MbTextField(value = clientId, onValueChange = { clientId = it }, placeholder = "OAuth Client ID (opcional)")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MbPrimaryButton(
                                    text = "Iniciar PKCE",
                                    enabled = clientId.isNotBlank(),
                                    onClick = {
                                        val url = vm.buildOAuthPkceUrl(selectedProvider, clientId)
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    },
                                )
                                if (oauthConnected[selectedProvider] == true) {
                                    MbSecondaryButton(text = "Revocar", onClick = { vm.revokeOAuth(selectedProvider) })
                                }
                            }
                            lastOAuthUrl?.let {
                                Text("URL: ${it.take(90)}...", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MbColors.TextMuted)
                            }
                            MbTextField(value = authCode, onValueChange = { authCode = it }, placeholder = "Código de autorización recibido")
                            MbSecondaryButton(
                                text = "Guardar en bóveda Keystore",
                                enabled = authCode.isNotBlank() && clientId.isNotBlank(),
                                onClick = { vm.exchangeOAuthCode(selectedProvider, clientId, authCode) },
                            )

                            MbTextField(value = manualToken, onValueChange = { manualToken = it }, placeholder = "O pegar token personal (PAT / Bearer)")
                            MbSecondaryButton(
                                text = "Guardar token cifrado",
                                enabled = manualToken.isNotBlank(),
                                onClick = {
                                    vm.saveManualOAuthToken(selectedProvider, manualToken)
                                    manualToken = ""
                                },
                            )

                            oauthFeedback?.let { Text(it, fontSize = 12.sp, color = MbColors.Success) }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }

            3 -> {
                var a11yReport by remember { mutableStateOf("") }
                var calendarGranted by remember { mutableStateOf(AndroidCalendarReader.hasCalendarPermission(context)) }
                val recentNotifs by RecentNotificationsStore.items.collectAsState()
                val calendarPermLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) { granted ->
                    calendarGranted = granted
                }
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            MbSectionHeader(
                                title = "Permisos opcionales de Android",
                                subtitle = "MobileBot solo lee notificaciones, calendario o pantalla si tú lo activas. Toda acción sensible exige huella o aprobación.",
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                MbPrimaryButton(
                                    text = if (calendarGranted) "Calendario ✓" else "Dar Calendario",
                                    onClick = {
                                        if (!calendarGranted) {
                                            calendarPermLauncher.launch(Manifest.permission.READ_CALENDAR)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                MbSecondaryButton(
                                    text = "Notificaciones (${recentNotifs.size})",
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            MbSecondaryButton(
                                text = "Accesibilidad (leer pantalla)",
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            MbSecondaryButton(
                                text = "Inspeccionar elementos en pantalla",
                                onClick = { a11yReport = vm.refreshAccessibilityNodes() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (a11yReport.isNotBlank()) {
                                Text(a11yReport, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MbColors.TextSecondary)
                            }
                        }
                    }
                    items(a11yNodes) { node ->
                        MbCard(contentPadding = 12.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "[${node.refId}] ${node.className}: ${node.label.ifBlank { "(sin etiqueta)" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MbColors.TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                if (node.clickable) MbBadge(text = "Tocable", color = MbColors.Success)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }

            4 -> {
                StellarTestnetWalletTab(vm = vm)
            }
        }
    }
}

@Composable
private fun StellarTestnetWalletTab(vm: MobileBotViewModel) {
    val st by vm.stellarWalletState.collectAsState()
    val clipboard = LocalClipboardManager.current
    var importPubInput by remember { mutableStateOf("") }
    var importSecInput by remember { mutableStateOf("") }
    var showImportForm by remember { mutableStateOf(false) }
    var confirmDeleteWallet by remember { mutableStateOf(false) }
    var limitInput by remember(st.maxUsdcPerTx) { mutableStateOf(st.maxUsdcPerTx.toInt().toString()) }
    var receiveAmtInput by remember { mutableStateOf("5.00") }
    var receiveMemoInput by remember { mutableStateOf("Prueba HandPilot") }
    var generatedSep7Uri by remember { mutableStateOf<String?>(null) }
    var localNotice by remember { mutableStateOf<String?>(null) }

    if (confirmDeleteWallet) {
        MbConfirmDialog(
            title = "Eliminar wallet Testnet",
            message = "¿Quitar la wallet Stellar de este teléfono y borrar su clave de AndroidKeyStore?",
            confirmText = "Eliminar",
            onConfirm = { vm.deleteStellarTestnetWallet() },
            onDismiss = { confirmDeleteWallet = false },
        )
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = MbColors.Warning.copy(alpha = 0.45f),
            ) {
                MbSectionHeader(
                    title = "Stellar Testnet · USDC (Fase temprana)",
                    subtitle = "Conecta una wallet no-custodial en red de pruebas Testnet para consultar XLM/USDC, probar Friendbot y generar cobros SEP-0007 sin dinero real.",
                    trailing = { MbBadge(text = "TESTNET", color = MbColors.Warning) },
                )
                Text(
                    "• Tu clave privada (S...) nunca se envía al modelo de IA ni sale del dispositivo: se cifra localmente con AndroidKeyStore AES-256.\n" +
                        "• Los bots solo pueden leer saldo si tú lo permites o preparar borradores bajo confirmación con huella.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = MbColors.TextSecondary,
                )
            }
        }

        (localNotice ?: st.statusMessage)?.let { msg ->
            item {
                MbCard(containerColor = MbColors.SurfaceElevated) {
                    Text(msg, fontSize = 13.5.sp, color = MbColors.TextPrimary)
                }
            }
        }

        item {
            MbCard {
                MbSectionHeader(
                    title = "Mi Wallet Stellar",
                    subtitle = if (st.publicKey.isBlank()) "Crea una wallet en 1 toque o importa tu cuenta de Testnet." else "Cuenta activa lista para pruebas en Horizon Testnet.",
                    trailing = {
                        if (st.hasSecretInKeystore) {
                            MbBadge(text = "Keystore ✓", color = MbColors.Success)
                        } else if (st.publicKey.isNotBlank()) {
                            MbBadge(text = "Solo lectura", color = MbColors.TextSecondary)
                        }
                    },
                )
                if (st.publicKey.isBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MbPrimaryButton(
                            text = "Crear wallet",
                            onClick = { vm.createStellarTestnetWallet() },
                            enabled = !st.isLoading,
                            modifier = Modifier.weight(1f),
                        )
                        MbSecondaryButton(
                            text = if (showImportForm) "Ocultar" else "Importar G...",
                            onClick = { showImportForm = !showImportForm },
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Text(
                        st.publicKey,
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MbColors.TextPrimary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MbSecondaryButton(
                            text = "Copiar G...",
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, tint = MbColors.TextPrimary) },
                            onClick = {
                                clipboard.setText(AnnotatedString(st.publicKey))
                                localNotice = "Dirección pública Stellar copiada."
                            },
                            modifier = Modifier.weight(1f),
                        )
                        MbSecondaryButton(
                            text = "Eliminar",
                            onClick = { confirmDeleteWallet = true },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (showImportForm && st.publicKey.isBlank()) {
                    Spacer(Modifier.height(6.dp))
                    MbTextField(
                        value = importPubInput,
                        onValueChange = { importPubInput = it },
                        placeholder = "Clave pública (G... 56 caracteres)",
                    )
                    MbTextField(
                        value = importSecInput,
                        onValueChange = { importSecInput = it },
                        placeholder = "Clave secreta opcional (S... para firmar en el futuro)",
                    )
                    MbPrimaryButton(
                        text = "Guardar cuenta Testnet",
                        onClick = {
                            vm.importStellarTestnetKeys(importPubInput, importSecInput)
                            showImportForm = false
                        },
                    )
                }
            }
        }

        if (st.publicKey.isNotBlank()) {
            item {
                MbCard(containerColor = MbColors.SurfaceElevated) {
                    MbSectionHeader(
                        title = "Saldos en Vivo (Testnet)",
                        subtitle = "Issuer USDC Testnet: GBBD47…3ZLLFLA5",
                        trailing = {
                            MbBadge(
                                text = if (st.existsOnTestnet) "Activa" else "Sin fondear",
                                color = if (st.existsOnTestnet) MbColors.Success else MbColors.Warning,
                            )
                        },
                    )
                    Text("• XLM (Testnet): ${st.xlmBalance}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                    Text("• USDC (Testnet): ${st.usdcBalance}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                    Text(
                        "• Trustline USDC: ${if (st.hasUsdcTrustline) "Activa ✓" else "Pendiente (requiere 0.5 XLM de reserva en Stellar)"}",
                        fontSize = 13.sp,
                        color = MbColors.TextSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MbSecondaryButton(
                            text = "Actualizar",
                            leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MbColors.TextPrimary) },
                            onClick = { vm.refreshStellarTestnetBalances() },
                            enabled = !st.isLoading,
                            modifier = Modifier.weight(1f),
                        )
                        MbPrimaryButton(
                            text = "XLM gratis (Friendbot)",
                            onClick = { vm.fundStellarTestnetFaucet() },
                            enabled = !st.isLoading,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item {
                MbCard {
                    MbSectionHeader(
                        title = "Configuración y Cobro SEP-0007",
                        subtitle = "Controla qué pueden ver tus bots y genera enlaces de pago USDC en Testnet.",
                        trailing = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = MbColors.Success) },
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Permitir que los bots lean saldo", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary)
                            Text("Usado por la herramienta stellar_wallet_balance.", fontSize = 12.sp, color = MbColors.TextSecondary)
                        }
                        Switch(
                            checked = st.allowAgentRead,
                            onCheckedChange = { checked ->
                                val parsedLimit = limitInput.replace(',', '.').toDoubleOrNull() ?: st.maxUsdcPerTx
                                vm.updateStellarWalletSettings(parsedLimit, checked)
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MbTextField(
                            value = limitInput,
                            onValueChange = { limitInput = it },
                            placeholder = "Límite máx USDC",
                            modifier = Modifier.weight(1f),
                        )
                        MbSecondaryButton(
                            text = "Guardar límite",
                            onClick = {
                                val parsedLimit = limitInput.replace(',', '.').toDoubleOrNull()
                                if (parsedLimit == null) {
                                    localNotice = "Ingresa un monto numérico válido para el límite USDC."
                                } else {
                                    vm.updateStellarWalletSettings(parsedLimit, st.allowAgentRead)
                                }
                            },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MbTextField(
                            value = receiveAmtInput,
                            onValueChange = { receiveAmtInput = it },
                            placeholder = "Monto USDC",
                            modifier = Modifier.weight(1f),
                        )
                        MbTextField(
                            value = receiveMemoInput,
                            onValueChange = { receiveMemoInput = it },
                            placeholder = "Memo",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    MbPrimaryButton(
                        text = "Generar enlace de cobro USDC (SEP-0007)",
                        onClick = {
                            val amt = receiveAmtInput.replace(',', '.').toDoubleOrNull()
                            if (amt == null) {
                                localNotice = "Monto USDC inválido (ejemplo: 5.50)."
                            } else {
                                vm.buildStellarReceiveUri(amt, receiveMemoInput).fold(
                                    onSuccess = { uri ->
                                        generatedSep7Uri = uri
                                        clipboard.setText(AnnotatedString(uri))
                                        localNotice = "Enlace SEP-0007 generado y copiado."
                                    },
                                    onFailure = { err -> localNotice = err.message },
                                )
                            }
                        },
                    )
                    generatedSep7Uri?.let { uri ->
                        Text(uri, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = MbColors.TextSecondary)
                    }
                }
            }

            if (st.recentPayments.isNotEmpty()) {
                item {
                    MbCard {
                        MbSectionHeader(title = "Últimos movimientos (Testnet)")
                        st.recentPayments.forEach { p ->
                            Text(
                                "• ${p.amount} ${p.assetCode} (${p.type}) · ${p.createdAt.take(10)}",
                                fontSize = 13.sp,
                                color = MbColors.TextSecondary,
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

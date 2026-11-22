package com.mobilebot.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mobilebot.ecosystem.OAuthProvider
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

    var subTab by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        MbSegmentedToggle(
            options = listOf("Rutinas", "MCP", "OAuth", "Android"),
            selectedIndex = subTab,
            onSelect = { subTab = it },
            accentColor = MbColors.Info,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )

        when (subTab) {
            0 -> {
                var rName by remember { mutableStateOf("Resumen Matutino") }
                var rPrompt by remember { mutableStateOf("Resume mis libros RAG recientes o últimas notas del workspace.") }
                var rType by remember { mutableStateOf(RoutineTriggerType.PERIODIC_WORKMANAGER) }
                var rInterval by remember { mutableStateOf("360") }
                var rKeyword by remember { mutableStateOf("urgente") }
                var rAlarmMin by remember { mutableStateOf("30") }

                LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            MbSectionHeader(
                                title = "Rutinas Autónomas Locales",
                                subtitle = "Programa tareas en segundo plano con WorkManager, alarmas o palabras clave.",
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                AssistChip(
                                    onClick = {
                                        rName = "Resumen Matutino"
                                        rPrompt = "Resume mis documentos RAG recientes y crea una lista de 3 prioridades."
                                        rType = RoutineTriggerType.PERIODIC_WORKMANAGER
                                        rInterval = "720"
                                    },
                                    label = { Text("Resumen Matutino") },
                                )
                                AssistChip(
                                    onClick = {
                                        rName = "Repaso de Estudio"
                                        rPrompt = "Genera 3 preguntas de repaso de mi último PDF cargado."
                                        rType = RoutineTriggerType.EXACT_ALARM
                                        rAlarmMin = "60"
                                    },
                                    label = { Text("Repaso en 1h") },
                                )
                                AssistChip(
                                    onClick = {
                                        rName = "Alerta Urgente"
                                        rPrompt = "Extrae la acción requerida de la notificación y guárdala en notas/pendientes.md"
                                        rType = RoutineTriggerType.NOTIFICATION_KEYWORD
                                        rKeyword = "urgente"
                                    },
                                    label = { Text("Filtro Urgente") },
                                )
                            }
                            OutlinedTextField(value = rName, onValueChange = { rName = it }, label = { Text("Nombre de Rutina") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = rPrompt, onValueChange = { rPrompt = it }, label = { Text("Instrucción del bot") }, modifier = Modifier.fillMaxWidth())
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = rType == RoutineTriggerType.PERIODIC_WORKMANAGER, onClick = { rType = RoutineTriggerType.PERIODIC_WORKMANAGER }, label = { Text("Periódica") })
                                FilterChip(selected = rType == RoutineTriggerType.EXACT_ALARM, onClick = { rType = RoutineTriggerType.EXACT_ALARM }, label = { Text("Alarma Exacta") })
                                FilterChip(selected = rType == RoutineTriggerType.NOTIFICATION_KEYWORD, onClick = { rType = RoutineTriggerType.NOTIFICATION_KEYWORD }, label = { Text("Notif. Keyword") })
                            }
                            when (rType) {
                                RoutineTriggerType.PERIODIC_WORKMANAGER -> OutlinedTextField(value = rInterval, onValueChange = { rInterval = it }, label = { Text("Intervalo (minutos, min 15)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                RoutineTriggerType.EXACT_ALARM -> OutlinedTextField(value = rAlarmMin, onValueChange = { rAlarmMin = it }, label = { Text("Disparar en (minutos)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                RoutineTriggerType.NOTIFICATION_KEYWORD -> OutlinedTextField(value = rKeyword, onValueChange = { rKeyword = it }, label = { Text("Palabra clave en notificación entrante") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            }
                            Button(onClick = {
                                vm.addRoutine(
                                    name = rName,
                                    prompt = rPrompt,
                                    triggerType = rType,
                                    intervalMinutes = rInterval.toLongOrNull() ?: 360L,
                                    triggerKeyword = rKeyword,
                                    alarmDelayMinutes = rAlarmMin.toLongOrNull() ?: 30L,
                                )
                            }) {
                                Text("Guardar Rutina")
                            }
                            routineStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MbColors.Success) }
                        }
                    }
                    items(routines, key = { it.id }) { spec ->
                        MbCard(contentPadding = 12.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(spec.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MbColors.TextPrimary)
                                    Text("${spec.triggerType.name} · ${spec.botId}", style = MaterialTheme.typography.labelSmall, color = MbColors.TextSecondary)
                                }
                                Switch(checked = spec.enabled, onCheckedChange = { vm.toggleRoutine(spec.id, it) })
                            }
                            Text(spec.prompt, style = MaterialTheme.typography.bodySmall, color = MbColors.TextPrimary)
                            Text("Último resultado: ${spec.lastOutcome}", style = MaterialTheme.typography.labelSmall, color = MbColors.TextMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { vm.runRoutineNow(spec) }) { Text("Ejecutar ahora") }
                                OutlinedButton(onClick = { vm.deleteRoutine(spec.id) }) { Text("Eliminar") }
                            }
                        }
                    }
                }
            }

            1 -> {
                var srvName by remember { mutableStateOf("MCP Local / LAN") }
                var srvUrl by remember { mutableStateOf("http://192.168.1.50:8765/mcp") }
                var srvToken by remember { mutableStateOf("") }

                LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            MbSectionHeader(
                                title = "Conectores MCP (HTTP & SSE)",
                                subtitle = "Todas las herramientas MCP remotas quedan marcadas como UNTRUSTED_MCP y requieren tu aprobación.",
                                trailing = { MbBadge(text = "Seguro", color = MbColors.Info) },
                            )
                            OutlinedTextField(value = srvName, onValueChange = { srvName = it }, label = { Text("Nombre del Servidor") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = srvUrl, onValueChange = { srvUrl = it }, label = { Text("Endpoint URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = srvToken, onValueChange = { srvToken = it }, label = { Text("Bearer Token (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.addMcpServer(srvName, srvUrl, srvToken) }) { Text("Añadir MCP") }
                                OutlinedButton(onClick = { vm.syncMcpToolsNow() }) { Text("Sincronizar Tools") }
                            }
                            mcpSyncStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MbColors.Success) }
                        }
                    }
                    items(mcpServers, key = { it.id }) { srv ->
                        MbCard(contentPadding = 12.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(srv.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MbColors.TextPrimary)
                                    Text(srv.url, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MbColors.TextSecondary)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Switch(checked = srv.enabled, onCheckedChange = { vm.toggleMcpServer(srv.id, it) })
                                    OutlinedButton(onClick = { vm.removeMcpServer(srv.id) }) { Text("Quitar") }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                var selectedProvider by remember { mutableStateOf(OAuthProvider.GITHUB) }
                var clientId by remember { mutableStateOf("") }
                var authCode by remember { mutableStateOf("") }
                var manualToken by remember { mutableStateOf("") }

                LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            MbSectionHeader(
                                title = "Bóveda OAuth 2.0 PKCE",
                                subtitle = "Tokens cifrados con AndroidKeyStore AES-256 en tu dispositivo.",
                                trailing = { MbBadge(text = "AES-256", color = MbColors.Success) },
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OAuthProvider.entries.forEach { p ->
                                    val isConn = oauthConnected[p] == true
                                    FilterChip(
                                        selected = selectedProvider == p,
                                        onClick = { selectedProvider = p },
                                        label = { Text("${p.name}${if (isConn) " ✓" else ""}") },
                                    )
                                }
                            }
                            OutlinedTextField(value = clientId, onValueChange = { clientId = it }, label = { Text("OAuth Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = clientId.isNotBlank(), onClick = {
                                    val url = vm.buildOAuthPkceUrl(selectedProvider, clientId)
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }) {
                                    Text("Iniciar PKCE S256")
                                }
                                if (oauthConnected[selectedProvider] == true) {
                                    OutlinedButton(onClick = { vm.revokeOAuth(selectedProvider) }) { Text("Revocar") }
                                }
                            }
                            lastOAuthUrl?.let {
                                Text("Authorize URL: ${it.take(90)}...", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MbColors.TextMuted)
                            }
                            OutlinedTextField(value = authCode, onValueChange = { authCode = it }, label = { Text("Authorization Code recibido") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedButton(enabled = authCode.isNotBlank() && clientId.isNotBlank(), onClick = {
                                vm.exchangeOAuthCode(selectedProvider, clientId, authCode)
                            }) { Text("Canjear Code -> Token en Keystore") }

                            OutlinedTextField(value = manualToken, onValueChange = { manualToken = it }, label = { Text("O guardar Token PAT / Bearer directo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedButton(enabled = manualToken.isNotBlank(), onClick = {
                                vm.saveManualOAuthToken(selectedProvider, manualToken)
                                manualToken = ""
                            }) { Text("Guardar Token Cifrado") }

                            oauthFeedback?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MbColors.Success) }
                        }
                    }
                }
            }

            3 -> {
                var a11yReport by remember { mutableStateOf("") }
                LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        MbCard(containerColor = MbColors.SurfaceElevated) {
                            MbSectionHeader(
                                title = "Permisos Opt-In de Android",
                                subtitle = "MobileBot solo lee notificaciones o la pantalla si los activas explícitamente. Toda acción pasa por ApprovalBroker.",
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }) { Text("Abrir Accesibilidad") }
                                OutlinedButton(onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }) { Text("Notificaciones") }
                            }
                            OutlinedButton(onClick = { a11yReport = vm.refreshAccessibilityNodes() }) {
                                Text("Capturar Nodos UI Actuales")
                            }
                            if (a11yReport.isNotBlank()) {
                                Text(a11yReport, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MbColors.TextSecondary)
                            }
                        }
                    }
                    items(a11yNodes) { node ->
                        MbCard(contentPadding = 10.dp) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "[${node.refId}] ${node.className}: ${node.label.ifBlank { "(sin etiqueta)" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MbColors.TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                if (node.clickable) MbBadge(text = "CLICKABLE", color = MbColors.Success)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
}

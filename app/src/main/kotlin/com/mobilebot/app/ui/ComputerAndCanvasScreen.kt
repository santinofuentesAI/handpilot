package com.mobilebot.app.ui

import android.content.Intent
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mobilebot.sandbox.ShellTier
import kotlinx.coroutines.launch

@Composable
fun ComputerAndCanvasScreen(vm: MobileBotViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Presentaciones", "Archivos", "Avanzado")

    Column(modifier = Modifier.fillMaxSize().background(MbColors.Bg)) {
        MbSegmentedToggle(
            options = tabs,
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        when (tab) {
            0 -> CanvasSlidesTab(vm)
            1 -> WorkspaceFilesTab(vm)
            2 -> DeveloperSandboxHub(vm)
        }
    }
}

@Composable
private fun DeveloperSandboxHub(vm: MobileBotViewModel) {
    var devSection by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().background(MbColors.Bg)) {
        MbSegmentedToggle(
            options = listOf("Sandbox JS", "Navegador", "Estación LAN"),
            selectedIndex = devSection,
            onSelect = { devSection = it },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        when (devSection) {
            0 -> TerminalSandboxTab(vm)
            1 -> LiveBrowserTab(vm)
            else -> LanNeuralStationTab(vm)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanNeuralStationTab(vm: MobileBotViewModel) {
    val st by vm.lanStationStatus.collectAsState()
    val testResult by vm.lanTestResult.collectAsState()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var portInput by remember(st.port) { mutableStateOf(st.port.toString()) }
    var lanOnly by remember(st.restrictToLan) { mutableStateOf(st.restrictToLan) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = if (st.running) MbColors.Success.copy(alpha = 0.5f) else MbColors.Border,
            ) {
                MbSectionHeader(
                    title = "Estación Neural LAN (API OpenAI)",
                    subtitle = "Conecta tu laptop, VS Code o scripts al LLM de tu celular por Wi-Fi sin pagar APIs.",
                    trailing = {
                        MbBadge(
                            text = if (st.running) "Activo :${st.port}" else "Detenido",
                            color = if (st.running) MbColors.Success else MbColors.TextMuted,
                        )
                    },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MbTextField(
                        value = portInput,
                        onValueChange = { portInput = it.filter { ch -> ch.isDigit() }.take(5) },
                        placeholder = "Puerto (8080)",
                        modifier = Modifier.weight(1f),
                    )
                    if (st.running) {
                        MbSecondaryButton(
                            text = "Detener",
                            onClick = { vm.stopLanNeuralStation() },
                        )
                    } else {
                        MbPrimaryButton(
                            text = "Iniciar Servidor",
                            onClick = {
                                val port = portInput.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
                                vm.startLanNeuralStation(port = port, restrictToLan = lanOnly)
                            },
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Solo red local Wi-Fi (192.168/10/172/localhost)",
                        fontSize = 12.5.sp,
                        color = MbColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.Switch(
                        checked = lanOnly,
                        onCheckedChange = { lanOnly = it },
                    )
                }
                Text(
                    "Endpoint Base URL: ${st.baseUrlV1}\nModelo expuesto: ${st.modelId} · Peticiones atendidas: ${st.requestsServed}",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (st.running) MbColors.Success else MbColors.TextSecondary,
                )
                Text(
                    "Bearer Token: ${st.authToken}",
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MbColors.TextMuted,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MbSecondaryButton(
                        text = "Copiar URL + Token",
                        onClick = {
                            clipboard.setText(
                                androidx.compose.ui.text.AnnotatedString(
                                    "OPENAI_BASE_URL=${st.baseUrlV1}\nOPENAI_API_KEY=${st.authToken}\nMODEL=${st.modelId}",
                                ),
                            )
                        },
                    )
                    MbSecondaryButton(
                        text = "Copiar curl",
                        onClick = {
                            clipboard.setText(
                                androidx.compose.ui.text.AnnotatedString(
                                    """curl -s ${st.baseUrlV1}/chat/completions -H "Authorization: Bearer ${st.authToken}" -H "Content-Type: application/json" -d '{"model":"${st.modelId}","messages":[{"role":"user","content":"Hola desde mi PC"}]}'""",
                                ),
                            )
                        },
                    )
                    MbSecondaryButton(
                        text = "Rotar Token",
                        onClick = { vm.regenerateLanToken() },
                    )
                    MbPrimaryButton(
                        text = "Probar Loopback",
                        onClick = { vm.testLanStationLoopback() },
                        enabled = st.running,
                    )
                }
                testResult?.let { res ->
                    Text(
                        res,
                        fontSize = 12.sp,
                        color = if (res.startsWith("✓")) MbColors.Success else MbColors.Danger,
                    )
                }
                if (st.recentLogs.isNotEmpty()) {
                    Text(
                        "Registro LAN reciente:\n" + st.recentLogs.take(5).joinToString("\n") { "• $it" },
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MbColors.TextMuted,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkspaceFilesTab(vm: MobileBotViewModel) {
    val files by vm.workspaceFiles.collectAsState()
    val selectedPath by vm.selectedWorkspaceFile.collectAsState()
    val content by vm.selectedWorkspaceContent.collectAsState()
    val snapshots by vm.selectedWorkspaceSnapshots.collectAsState()
    val diffText by vm.selectedWorkspaceDiff.collectAsState()
    val ragStatus by vm.bookIngestStatus.collectAsState()
    val context = LocalContext.current

    var showHistory by remember { mutableStateOf(false) }
    var showDiff by remember { mutableStateOf(false) }
    var editableDraft by remember(selectedPath, content) { mutableStateOf(content.orEmpty()) }
    var newFileName by remember { mutableStateOf("notas/apuntes.md") }
    var pendingDeletePath by remember { mutableStateOf<String?>(null) }

    pendingDeletePath?.let { pathToDelete ->
        MbConfirmDialog(
            title = "Borrar archivo local",
            message = "¿Eliminar '$pathToDelete' de tus archivos locales? Esta acción no se puede deshacer.",
            confirmText = "Borrar",
            onConfirm = { vm.deleteWorkspaceFile(pathToDelete) },
            onDismiss = { pendingDeletePath = null },
        )
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MbCard(containerColor = MbColors.SurfaceElevated) {
            MbSectionHeader(
                title = "Mis Archivos Locales (${files.size})",
                subtitle = "Notas, PDFs y presentaciones guardadas 100% offline",
                trailing = {
                    OutlinedButton(onClick = { vm.refreshWorkspace() }) { Text("Refrescar") }
                },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newFileName,
                    onValueChange = { newFileName = it },
                    label = { Text("Nueva nota o archivo") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                )
                Button(onClick = { vm.saveWorkspaceFileEdit(newFileName, "# Nota creada en MobileBot\n") }) {
                    Text("Crear")
                }
            }
            ragStatus?.let { status ->
                Text(status, style = MaterialTheme.typography.labelSmall, color = MbColors.Success)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(0.42f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(files, key = { it.relativePath }) { entry ->
                val isSelected = selectedPath == entry.relativePath
                MbCard(
                    containerColor = if (isSelected) MbColors.Info.copy(alpha = 0.16f) else MbColors.Surface,
                    borderColor = if (isSelected) MbColors.Info.copy(alpha = 0.50f) else MbColors.Border,
                    cornerRadius = 12.dp,
                    contentPadding = 10.dp,
                    modifier = Modifier.clickable {
                        if (!entry.isDirectory) {
                            showDiff = false
                            vm.inspectWorkspaceFile(entry.relativePath)
                        }
                    },
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (entry.isDirectory) "[Carpeta] " else "") + entry.relativePath,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MbColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Text("${entry.sizeBytes} B", style = MaterialTheme.typography.labelSmall, color = MbColors.TextMuted)
                    }
                }
            }
        }

        selectedPath?.let { path ->
            val canIndexInRag = path.lowercase().let {
                it.endsWith(".md") || it.endsWith(".txt") || it.endsWith(".pdf") || it.endsWith(".epub")
            }
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                modifier = Modifier.weight(0.58f),
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(path, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = MbColors.TextPrimary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { vm.saveWorkspaceFileEdit(path, editableDraft) }) { Text("Guardar") }
                        if (canIndexInRag) {
                            OutlinedButton(onClick = { vm.ingestWorkspaceBook(path) }) {
                                Icon(Icons.Default.AutoStories, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Indexar en RAG")
                            }
                        }
                        if (editableDraft.isNotBlank()) {
                            OutlinedButton(onClick = {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, path)
                                    putExtra(Intent.EXTRA_TEXT, editableDraft)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Compartir archivo"))
                            }) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Compartir")
                            }
                        }
                        OutlinedButton(onClick = { pendingDeletePath = path }) { Text("Borrar") }
                    }
                    if (snapshots.isNotEmpty()) {
                        TextButton(onClick = { showHistory = !showHistory }) {
                            Icon(if (showHistory) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Historial de versiones (${snapshots.size} copias)")
                        }
                        if (showHistory) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { showDiff = !showDiff }) { Text(if (showDiff) "Ver Texto" else "Ver Diff") }
                                OutlinedButton(onClick = { vm.rollbackWorkspaceFile(path) }) { Text("Revertir") }
                            }
                        }
                    }
                    if (showDiff && diffText != null) {
                        Text(diffText!!, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MbColors.TextSecondary)
                    } else {
                        OutlinedTextField(
                            value = editableDraft,
                            onValueChange = { editableDraft = it },
                            modifier = Modifier.fillMaxWidth().height(130.dp),
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalSandboxTab(vm: MobileBotViewModel) {
    val output by vm.terminalOutput.collectAsState()
    val tier by vm.selectedShellTier.collectAsState()
    val compUrl by vm.companionUrl.collectAsState()
    val compToken by vm.companionToken.collectAsState()
    val compOnline by vm.companionOnline.collectAsState()

    val termuxInstalled = remember { vm.c.termuxBridge.isTermuxAvailable() }
    var cmd by remember { mutableStateOf("ls") }
    var urlDraft by remember(compUrl) { mutableStateOf(compUrl) }
    var tokenDraft by remember(compToken) { mutableStateOf(compToken) }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MbSectionHeader(
            title = "Terminal Multicapa",
            subtitle = "Builtin POSIX + JS Rhino | Termux | Companion PC",
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ShellTier.entries) { t ->
                val label = when (t) {
                    ShellTier.AUTO -> "Auto (Sandbox)"
                    ShellTier.BUILTIN -> "Builtin + JS"
                    ShellTier.TERMUX -> if (termuxInstalled) "Termux ✓" else "Termux (Off)"
                    ShellTier.COMPANION -> "Companion PC"
                }
                FilterChip(selected = tier == t, onClick = { vm.setShellTier(t) }, label = { Text(label) })
            }
        }

        if (tier == ShellTier.COMPANION) {
            MbCard(containerColor = MbColors.SurfaceElevated) {
                OutlinedTextField(value = urlDraft, onValueChange = { urlDraft = it }, label = { Text("URL Daemon (ej. http://100.x.x.x:8443)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = tokenDraft, onValueChange = { tokenDraft = it }, label = { Text("Bearer Token") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.updateCompanionConfig(urlDraft, tokenDraft) }) { Text("Guardar") }
                    OutlinedButton(onClick = { vm.updateCompanionConfig(urlDraft, tokenDraft); vm.pingCompanion() }) { Text("Ping") }
                    compOnline?.let { ok ->
                        MbBadge(
                            text = if (ok) "Online ✓" else "Sin respuesta",
                            color = if (ok) MbColors.Success else MbColors.Danger,
                        )
                    }
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ls", "find .", "js: fs.list().length + ' archivos'", "cat .memory/CUSTOM_RULES.md").forEach { preset ->
                item { FilterChip(selected = cmd == preset, onClick = { cmd = preset }, label = { Text(preset.take(26)) }) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = cmd, onValueChange = { cmd = it }, modifier = Modifier.weight(1f), singleLine = true)
            Button(onClick = { vm.runShellCommand(cmd) }) { Text("Ejecutar") }
        }
        MbCard(containerColor = MbColors.Surface, modifier = Modifier.weight(1f)) {
            Text(
                output,
                modifier = Modifier.verticalScroll(rememberScrollState()),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MbColors.TextPrimary,
            )
        }
    }
}

@Composable
private fun LiveBrowserTab(vm: MobileBotViewModel) {
    val snap by vm.c.mobileBrowser.snapshot.collectAsState()
    val recording by vm.c.teachRecorder.isRecording.collectAsState()
    val takeoverStatus by vm.takeoverStatus.collectAsState()
    val scope = rememberCoroutineScope()
    var urlInput by remember { mutableStateOf(snap.url) }

    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = urlInput, onValueChange = { urlInput = it }, modifier = Modifier.weight(1f), singleLine = true)
            Button(onClick = { scope.launch { vm.c.mobileBrowser.navigate(urlInput) } }) { Text("Ir") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = snap.isTakeoverActive, onClick = { vm.toggleBrowserTakeover() }, label = { Text(if (snap.isTakeoverActive) "Finalizar Control" else "Tomar Control") })
            FilterChip(
                selected = recording,
                onClick = {
                    if (!recording) vm.c.teachRecorder.startRecording()
                    else vm.finishTeachRecordingAndSave("web-skill")
                },
                label = { Text(if (recording) "Guardar Tarea" else "Grabar Tarea") },
            )
        }
        takeoverStatus?.let { msg -> Text(msg, style = MaterialTheme.typography.labelSmall, color = MbColors.Info) }
        if (snap.elements.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(snap.elements.take(15)) { el ->
                    FilterChip(selected = false, onClick = { scope.launch { vm.c.mobileBrowser.clickRef(el.refId) } }, label = { Text("[${el.refId}] ${el.label.ifBlank { el.tag }.take(18)}") })
                }
            }
        }
        AndroidView(
            factory = { ctx ->
                WebView(ctx).also { wv ->
                    vm.c.mobileBrowser.attachWebView(wv)
                    wv.loadUrl(urlInput)
                }
            },
            onRelease = { wv ->
                vm.c.mobileBrowser.detachWebView(wv)
                wv.stopLoading()
                wv.destroy()
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CanvasSlidesTab(vm: MobileBotViewModel) {
    val feedback by vm.slidesFeedback.collectAsState()
    var title by remember { mutableStateOf("Resumen MobileBot") }
    var bullets by remember {
        mutableStateOf(
            "Inferencia local 4GB RAM\nAvatares procedurales 202KB\nRAG local con citas de PDF\n---\nMotores Preinstalados\nChat & Imágenes 100% offline\nExportación dual PPTX y PDF"
        )
    }

    Column(
        Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MbCard(containerColor = MbColors.SurfaceElevated, borderColor = MbColors.Info.copy(alpha = 0.35f)) {
            MbSectionHeader(
                title = "Crear Presentación (.pptx / .pdf)",
                subtitle = "Elige una plantilla rápida o escribe 1 idea por línea (separa slides con ---)",
                trailing = { MbBadge(text = "Offline", color = MbColors.Success) },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AssistChip(
                    onClick = {
                        title = "Resumen Ejecutivo"
                        bullets = "Objetivo Principal\nProblema detectado y contexto\nPropuesta de solución en 3 pasos\n---\nResultados Esperados\nImpacto medible en tiempo y costo\nPróximos pasos inmediatos"
                    },
                    label = { Text("Resumen Ejecutivo") },
                )
                AssistChip(
                    onClick = {
                        title = "Guía de Estudio"
                        bullets = "Conceptos Fundamentales\nDefinición clave 1\nDefinición clave 2\n---\nPreguntas de Repaso\n¿Cómo se aplica en casos reales?\nResumen final para examen"
                    },
                    label = { Text("Guía de Estudio") },
                )
                AssistChip(
                    onClick = {
                        title = "Pitch de Producto"
                        bullets = "El Problema\nPrivacidad rota y costos mensuales de IA\n---\nLa Solución: IA 100% Local\nFunciona sin internet en tu teléfono\nLee PDFs con citas verificadas\n---\nModelo y Siguientes Pasos\nInstalación en 1 toque\nDescarga gratuita + Pack Pro"
                    },
                    label = { Text("Pitch de Producto") },
                )
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Título de la presentación") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = bullets,
                onValueChange = { bullets = it },
                label = { Text("Contenido (1 idea por línea, --- para nueva diapositiva)") },
                modifier = Modifier.fillMaxWidth().height(170.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.exportDemoSlides(title, bullets) }) { Text("Exportar .pptx") }
                OutlinedButton(onClick = { vm.exportDemoPdfSlides(title, bullets) }) { Text("Exportar .pdf") }
            }
            feedback?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MbColors.Success) }
        }
    }
}

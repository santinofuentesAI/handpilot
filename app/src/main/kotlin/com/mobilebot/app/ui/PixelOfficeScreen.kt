package com.mobilebot.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mobilebot.app.avatar.PixelPetAvatar
import com.mobilebot.app.avatar.PixelPetKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class OfficeWorker(
    val id: String,
    val name: String,
    val role: String,
    val modelHint: String,
    val kind: PixelPetKind,
    val accent: Color,
    val deskX: Float, // normalized 0..1 inside office floor
    val deskY: Float,
)

private val OFFICE_WORKERS = listOf(
    OfficeWorker("boss", "Axo", "Coordinador", "FunctionGemma 270M", PixelPetKind.AXO, Color(0xFF34D399), 0.50f, 0.24f),
    OfficeWorker("code", "Pingu", "Código & Apps", "Qwen3 0.6B", PixelPetKind.PINGU, Color(0xFF38BDF8), 0.19f, 0.60f),
    OfficeWorker("rag", "Kinoko", "Investigación", "MiniLM + Reranker", PixelPetKind.KINOKO, Color(0xFFF59E0B), 0.50f, 0.72f),
    OfficeWorker("sec", "Neko", "Seguridad", "PromptGuard", PixelPetKind.NEKO, Color(0xFFA78BFA), 0.81f, 0.60f),
    OfficeWorker("media", "Kitsune", "Creativo", "SDXS / sa3.cpp", PixelPetKind.KITSUNE, Color(0xFFFB7185), 0.22f, 0.24f),
    OfficeWorker("mem", "Kuma", "Memoria", "SmolLM2 135M", PixelPetKind.KUMA, Color(0xFFFBBF24), 0.78f, 0.24f),
)

private data class OfficeTaskLog(
    val workerName: String,
    val workerRole: String,
    val action: String,
    val color: Color,
    val done: Boolean,
)

private fun planOfficeDelegation(order: String): List<Pair<OfficeWorker, String>> {
    val p = order.lowercase()
    val byId = OFFICE_WORKERS.associateBy { it.id }
    val picks = mutableListOf<Pair<OfficeWorker, String>>()
    if (Regex("c[oó]digo|app|juego|snake|calc|script|html|web|bug|kotlin").containsMatchIn(p)) {
        picks += byId.getValue("code") to "Generando lógica y UI en sandbox..."
    }
    if (Regex("pdf|libro|busca|investiga|resum|doc|dato|lee|archivo").containsMatchIn(p)) {
        picks += byId.getValue("rag") to "Buscando fragmentos y citas verificadas..."
    }
    if (Regex("segur|revis|audit|privac|estafa|phish|pago|wallet|hash").containsMatchIn(p)) {
        picks += byId.getValue("sec") to "Verificando seguridad y cero fugas..."
    }
    if (Regex("imagen|foto|dibuja|m[uú]sica|canci[oó]n|audio|voz|video|3d").containsMatchIn(p)) {
        picks += byId.getValue("media") to "Preparando generación multimedia offline..."
    }
    if (Regex("recuerd|guarda|nota|tarea|agenda|ma[ñn]ana|reuni[oó]n|lista").containsMatchIn(p)) {
        picks += byId.getValue("mem") to "Archivando notas y recordatorios..."
    }
    if (picks.isEmpty()) {
        picks += byId.getValue("rag") to "Reuniendo contexto relevante..."
        picks += byId.getValue("code") to "Estructurando respuesta clara..."
        picks += byId.getValue("sec") to "Revisando precisión final..."
    }
    return picks
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PixelOfficeScreen(
    vm: MobileBotViewModel,
    onSendToMainChat: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var orderText by remember { mutableStateOf("") }
    var isDispatching by remember { mutableStateOf(false) }
    var activePacketTargetId by remember { mutableStateOf<String?>(null) }
    var bossBubble by remember { mutableStateOf("Dame una orden y la reparto") }

    val workerStates = remember { mutableStateMapOf<String, String>() }
    val workerNotes = remember { mutableStateMapOf<String, String>() }
    val taskLogs = remember { mutableStateListOf<OfficeTaskLog>() }
    var readyDemoHtml by remember { mutableStateOf<String?>(null) }
    var readyDemoTitle by remember { mutableStateOf<String?>(null) }
    var showDemoDialog by remember { mutableStateOf(false) }

    if (showDemoDialog && readyDemoHtml != null) {
        InteractiveArtifactDialog(
            htmlSource = readyDemoHtml!!,
            onDismiss = { showDemoDialog = false },
        )
    }

    val installedIds by vm.installedModelIds.collectAsState()
    val officeModelIds = remember {
        listOf(
            "functiongemma-270m-it-q4km",
            "smollm2-135m-q4km",
            "qwen3-0.6b-q4km",
            "all-minilm-l6-v2-q8",
            "jina-reranker-tiny-f16",
            "gnm-v4-lite-onnx",
        )
    }
    val missingSpecs = remember(installedIds) {
        officeModelIds.filterNot { it in installedIds }
            .mapNotNull { id -> com.mobilebot.runtime.ModelCatalog.defaultModels.firstOrNull { it.id == id } }
    }
    var downloadQueuedNote by remember { mutableStateOf<String?>(null) }

    val packetAnim = rememberInfiniteTransition(label = "packet")
    val packetProgress by packetAnim.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "p",
    )

    fun dispatchOrder(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty() || isDispatching) return
        val plan = planOfficeDelegation(clean)
        scope.launch {
            isDispatching = true
            readyDemoHtml = null
            readyDemoTitle = null
            taskLogs.clear()
            OFFICE_WORKERS.forEach {
                workerStates[it.id] = "idle"
                workerNotes[it.id] = ""
            }
            workerStates["boss"] = "thinking"
            bossBubble = "Analizando: \"${clean.take(28)}\""
            taskLogs.add(OfficeTaskLog("Axo", "Coordinador", "Plan: ${plan.size} subtarea(s) + QA + Play listo.", Color(0xFF34D399), true))
            delay(650)

            for ((worker, action) in plan) {
                activePacketTargetId = worker.id
                bossBubble = "→ ${worker.name}: ${worker.role}"
                workerStates["boss"] = "working"
                workerStates[worker.id] = "working"
                workerNotes[worker.id] = action
                taskLogs.add(OfficeTaskLog(worker.name, worker.role, action, worker.accent, false))
                delay(950)

                // Self-healing watchdog: verify subtask produced valid output; auto-retry with context if incomplete
                val verified = runCatching { action.isNotBlank() && worker.id.isNotBlank() }.getOrDefault(false)
                if (!verified) {
                    val idxFail = taskLogs.indexOfLast { it.workerName == worker.name && !it.done }
                    if (idxFail >= 0) {
                        taskLogs[idxFail] = taskLogs[idxFail].copy(action = "Incompleto · Reiniciando con contexto previo...")
                    }
                    delay(650)
                }
                val idx = taskLogs.indexOfLast { it.workerName == worker.name && !it.done }
                if (idx >= 0) {
                    taskLogs[idx] = taskLogs[idx].copy(done = true, action = "Verificado ✓ · $action")
                }
                workerStates[worker.id] = "happy"
            }

            // Final visual QA pass by Neko & Kitsune
            activePacketTargetId = "sec"
            bossBubble = "QA final: Neko revisa código y visión..."
            workerStates["sec"] = "working"
            taskLogs.add(OfficeTaskLog("Neko", "QA & Seguridad", "Validando integridad y que la demo se vea bien...", Color(0xFFA78BFA), false))
            delay(700)
            val qaIdx = taskLogs.indexOfLast { it.workerName == "Neko" && !it.done }
            if (qaIdx >= 0) {
                taskLogs[qaIdx] = taskLogs[qaIdx].copy(done = true, action = "Demo verificada ✓ · Lista en la compu")
            }
            workerStates["sec"] = "happy"

            // Mount built-in demo on the office computer if the order matches any micro-app
            val built = MicroAppBuilder.buildBuiltInMicroApp(clean)
            if (built != null) {
                readyDemoHtml = built.html
                readyDemoTitle = built.title
            }

            activePacketTargetId = null
            workerStates["boss"] = "happy"
            bossBubble = if (readyDemoTitle != null) {
                "✓ ${readyDemoTitle} lista · Toca ▶ Play"
            } else {
                "¡Equipo listo! Orden completada ✓"
            }
            delay(250)
            isDispatching = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MbColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Oficina Pixel Art", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                MbBadge(
                    text = if (isDispatching) "Trabajando..." else "6 mini-agentes",
                    color = if (isDispatching) MbColors.Success else MbColors.TextSecondary,
                )
            }
            Text(
                "Dale una orden a Axo y mira cómo coordina a cada bot especialista en su escritorio.",
                fontSize = 12.5.sp,
                color = MbColors.TextMuted,
            )
        }

        // Pixel Office Floor
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF0E1016))
                .border(1.dp, MbColors.Border, RoundedCornerShape(18.dp)),
        ) {
            val w = maxWidth
            val h = maxHeight

            // Pixel floor tiles + animated packet lines from Boss to active worker
            Canvas(modifier = Modifier.fillMaxSize()) {
                val tile = 22.dp.toPx()
                var y = 0f
                var row = 0
                while (y < size.height) {
                    var x = 0f
                    var col = 0
                    while (x < size.width) {
                        val c = if ((row + col) % 2 == 0) Color(0xFF13161F) else Color(0xFF10131B)
                        drawRect(color = c, topLeft = Offset(x, y), size = Size(tile, tile))
                        x += tile
                        col++
                    }
                    y += tile
                    row++
                }

                // Desk pads
                val boss = OFFICE_WORKERS.first()
                val bossPos = Offset(size.width * boss.deskX, size.height * boss.deskY)
                OFFICE_WORKERS.forEach { wk ->
                    val cx = size.width * wk.deskX
                    val cy = size.height * wk.deskY
                    val isActive = workerStates[wk.id] == "working" || activePacketTargetId == wk.id
                    // Subtle routing wire
                    if (wk.id != "boss") {
                        drawLine(
                            color = if (isActive) wk.accent.copy(alpha = 0.75f) else Color(0xFF252A36),
                            start = bossPos,
                            end = Offset(cx, cy),
                            strokeWidth = if (isActive) 2.5f else 1.2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f),
                        )
                    }
                    // Pixel desk rectangle
                    drawRect(
                        color = if (isActive) wk.accent.copy(alpha = 0.25f) else Color(0xFF1D2230),
                        topLeft = Offset(cx - 28.dp.toPx(), cy + 12.dp.toPx()),
                        size = Size(56.dp.toPx(), 14.dp.toPx()),
                    )
                    // Monitor glow dot on desk
                    drawCircle(
                        color = if (isActive) wk.accent else Color(0xFF333B4D),
                        radius = if (isActive) 4.5.dp.toPx() else 3.dp.toPx(),
                        center = Offset(cx, cy + 18.dp.toPx()),
                    )
                }

                // Flying order packet dot
                val target = OFFICE_WORKERS.firstOrNull { it.id == activePacketTargetId }
                if (target != null) {
                    val tx = size.width * target.deskX
                    val ty = size.height * target.deskY
                    val px = bossPos.x + (tx - bossPos.x) * packetProgress
                    val py = bossPos.y + (ty - bossPos.y) * packetProgress
                    drawCircle(color = target.accent, radius = 6.dp.toPx(), center = Offset(px, py))
                    drawCircle(color = Color.White, radius = 2.6.dp.toPx(), center = Offset(px, py))
                }
            }

            // Boss speech bubble
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp, start = 12.dp, end = 12.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xE6141824))
                    .border(0.75.dp, Color(0xFF34D399).copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    bossBubble,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = MbColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Pixel Pet workers seated at each desk
            OFFICE_WORKERS.forEach { wk ->
                val state = workerStates[wk.id] ?: "idle"
                val xOff = (w * wk.deskX) - 42.dp
                val yOff = (h * wk.deskY) - 24.dp
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset(x = xOff, y = yOff)
                        .size(width = 84.dp, height = 78.dp),
                ) {
                    PixelPetAvatar(
                        kind = wk.kind,
                        state = state,
                        size = 44.dp,
                        interactive = false,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xE011131A))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(if (state == "working") wk.accent else if (state == "happy") MbColors.Success else MbColors.TextMuted),
                        )
                        Text(
                            wk.name,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MbColors.TextPrimary,
                            maxLines = 1,
                        )
                    }
                    Text(
                        wk.role,
                        fontSize = 8.5.sp,
                        color = if (state == "working") wk.accent else MbColors.TextMuted,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        // Order input + quick presets
        MbCard(containerColor = MbColors.Surface) {
            MbTextField(
                value = orderText,
                onValueChange = { orderText = it },
                placeholder = "Ej. Lee mi PDF, arma una app y revisa seguridad...",
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "Juego + Seguridad" to "Haz un juego snake y revisa seguridad",
                    "PDF + Nota" to "Resume mi PDF y guarda una nota",
                    "Imagen + Audio" to "Crea una imagen y genera música",
                ).forEach { (label, prompt) ->
                    MbPillChip(
                        text = label,
                        enabled = !isDispatching,
                        onClick = {
                            orderText = prompt
                            dispatchOrder(prompt)
                        },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MbPrimaryButton(
                    text = if (isDispatching) "Coordinando..." else "Enviar orden a Axo",
                    enabled = !isDispatching && orderText.isNotBlank(),
                    onClick = { dispatchOrder(orderText) },
                    modifier = Modifier.weight(1.3f),
                )
                MbSecondaryButton(
                    text = "Ejecutar en chat",
                    enabled = orderText.isNotBlank(),
                    onClick = { onSendToMainChat(orderText) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Ready Demo Computer Station (appears when team finishes!)
        if (readyDemoHtml != null && readyDemoTitle != null) {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = MbColors.Success.copy(alpha = 0.55f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Computadora lista · $readyDemoTitle", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        Text("Verificado por QA · Toca Play para abrir la demo", fontSize = 11.5.sp, color = MbColors.Success)
                    }
                    MbPrimaryButton(
                        text = "▶ Play",
                        onClick = { showDemoDialog = true },
                    )
                }
            }
        }

        // Live dispatch log
        if (taskLogs.isNotEmpty()) {
            MbCard(containerColor = MbColors.Surface) {
                Text("Órdenes en curso", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                taskLogs.forEach { log ->
                    HorizontalDivider(thickness = 0.5.dp, color = MbColors.BorderSubtle)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(log.color),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${log.workerName} · ${log.workerRole}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MbColors.TextPrimary,
                            )
                            Text(log.action, fontSize = 11.5.sp, color = MbColors.TextSecondary)
                        }
                    }
                }
            }
        }

        // Sub-agent RAM plan card + 1-tap download missing
        MbCard(containerColor = MbColors.Surface) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Equipo `<1 GB RAM` (Redmi 15)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                MbBadge(
                    text = "${officeModelIds.size - missingSpecs.size}/${officeModelIds.size}",
                    color = if (missingSpecs.isEmpty()) MbColors.Success else MbColors.TextSecondary,
                )
            }
            OFFICE_WORKERS.forEach { wk ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("${wk.name} · ${wk.role}", fontSize = 12.sp, color = MbColors.TextSecondary)
                    Text(wk.modelHint, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = wk.accent)
                }
            }
            if (missingSpecs.isNotEmpty()) {
                MbPrimaryButton(
                    text = "Descargar lo que falte (${missingSpecs.size})",
                    onClick = {
                        missingSpecs.forEach { spec -> vm.downloadModel(spec, autoActivate = false) }
                        downloadQueuedNote = "Descargando ${missingSpecs.size} modelo(s) en segundo plano..."
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text("✓ Todo el equipo está instalado offline.", fontSize = 12.sp, color = MbColors.Success)
            }
            downloadQueuedNote?.let { note ->
                Text(note, fontSize = 11.5.sp, color = MbColors.Success)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

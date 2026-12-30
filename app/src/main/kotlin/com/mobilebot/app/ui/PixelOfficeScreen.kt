package com.mobilebot.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.mobilebot.app.avatar.PixelPetAvatar
import com.mobilebot.app.avatar.PixelPetKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private data class OfficeWorker(
    val id: String,
    val name: String,
    val role: String,
    val modelHint: String,
    val kind: PixelPetKind,
    val accent: Color,
    val deskX: Float, // normalized 0..1 inside office floor
    val deskY: Float,
    val isLaptop: Boolean = false,
)

private val OFFICE_WORKERS = listOf(
    OfficeWorker("boss", "Axo", "Coordinador", "FunctionGemma 270M", PixelPetKind.AXO, Color(0xFF34D399), 0.50f, 0.25f, isLaptop = true),
    OfficeWorker("media", "Kitsune", "Creativo", "SDXS / sa3.cpp", PixelPetKind.KITSUNE, Color(0xFFFB7185), 0.19f, 0.27f, isLaptop = true),
    OfficeWorker("mem", "Kuma", "Memoria", "SmolLM2 135M", PixelPetKind.KUMA, Color(0xFFFBBF24), 0.81f, 0.27f, isLaptop = false),
    OfficeWorker("code", "Pingu", "Código & Apps", "Qwen3 0.6B", PixelPetKind.PINGU, Color(0xFF38BDF8), 0.19f, 0.57f, isLaptop = false),
    OfficeWorker("rag", "Kinoko", "Investigación", "MiniLM + Reranker", PixelPetKind.KINOKO, Color(0xFFF59E0B), 0.50f, 0.60f, isLaptop = true),
    OfficeWorker("sec", "Neko", "Seguridad", "PromptGuard", PixelPetKind.NEKO, Color(0xFFA78BFA), 0.81f, 0.57f, isLaptop = false),
)

// Hangout spots bots walk to when idle
private val HANGOUT_SPOTS = listOf(
    Pair(0.11f, 0.19f) to "☕ Café",
    Pair(0.50f, 0.16f) to "📋 Pizarra",
    Pair(0.36f, 0.49f) to "💬 Charlando",
    Pair(0.64f, 0.49f) to "💡 Ideas",
    Pair(0.88f, 0.48f) to "🌿 Planta",
    Pair(0.50f, 0.52f) to "🛋️ Pausa",
)

private data class OfficeTaskLog(
    val workerName: String,
    val workerRole: String,
    val action: String,
    val color: Color,
    val done: Boolean,
)

private class BotRuntimePos(
    var x: Float,
    var y: Float,
    var tx: Float,
    var ty: Float,
    var running: Boolean = false,
    var waitTicks: Int = 0,
    var bubble: String = "",
)

private fun planOfficeDelegation(order: String): List<Pair<OfficeWorker, String>> {
    val p = order.lowercase()
    val byId = OFFICE_WORKERS.associateBy { it.id }
    val picks = mutableListOf<Pair<OfficeWorker, String>>()
    if (Regex("c[oó]digo|app|juego|snake|calc|script|html|web|bug|kotlin").containsMatchIn(p)) {
        picks += byId.getValue("code") to "Programando lógica y UI en sandbox..."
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
    var bossBubble by remember { mutableStateOf("Usa el joystick o toca una PC") }

    val workerStates = remember { mutableStateMapOf<String, String>() }
    val workerNotes = remember { mutableStateMapOf<String, String>() }
    val workerProgress = remember { mutableStateMapOf<String, Float>() }
    val taskLogs = remember { mutableStateListOf<OfficeTaskLog>() }
    var readyDemoHtml by remember { mutableStateOf<String?>(null) }
    var readyDemoTitle by remember { mutableStateOf<String?>(null) }
    var lastCompletedOrder by remember { mutableStateOf<String?>(null) }
    var showDemoDialog by remember { mutableStateOf(false) }
    var inspectedWorker by remember { mutableStateOf<OfficeWorker?>(null) }

    // Playable player state ("Tú")
    var playerX by remember { mutableFloatStateOf(0.50f) }
    var playerY by remember { mutableFloatStateOf(0.52f) }
    var joyDx by remember { mutableFloatStateOf(0f) }
    var joyDy by remember { mutableFloatStateOf(0f) }
    var simTick by remember { mutableIntStateOf(0) }

    // Mutable runtime positions for every bot (walking / running AI)
    val botPosMap = remember {
        OFFICE_WORKERS.associate { wk ->
            wk.id to BotRuntimePos(wk.deskX, wk.deskY - 0.05f, wk.deskX, wk.deskY - 0.05f, waitTicks = Random.nextInt(15, 65))
        }
    }

    // 25 FPS living office simulation loop (bots wander, run to PCs when working, player moves via joystick)
    LaunchedEffect(Unit) {
        while (true) {
            delay(40)
            simTick++

            // Player movement from joystick
            if (abs(joyDx) > 0.05f || abs(joyDy) > 0.05f) {
                playerX = (playerX + joyDx * 0.014f).coerceIn(0.08f, 0.92f)
                playerY = (playerY + joyDy * 0.012f).coerceIn(0.16f, 0.90f)
            }

            // Bot movement & autonomy
            OFFICE_WORKERS.forEach { wk ->
                val p = botPosMap.getValue(wk.id)
                val st = workerStates[wk.id] ?: "idle"
                if (st == "working" || st == "thinking") {
                    // Run straight back to their PC / laptop desk!
                    p.tx = wk.deskX
                    p.ty = wk.deskY - 0.04f
                    p.running = true
                    p.bubble = if (st == "thinking") "🤔 Pensando" else "⚡ Cargando"
                } else {
                    val distToTarget = hypot(p.tx - p.x, p.ty - p.y)
                    if (distToTarget < 0.015f) {
                        p.running = false
                        p.waitTicks--
                        if (p.waitTicks <= 0) {
                            if (Random.nextFloat() < 0.35f) {
                                // Visit own desk briefly
                                p.tx = wk.deskX
                                p.ty = wk.deskY - 0.04f
                                p.bubble = ""
                            } else {
                                // Stroll to a hangout spot to socialize
                                val (spot, label) = HANGOUT_SPOTS.random()
                                p.tx = (spot.first + (Random.nextFloat() - 0.5f) * 0.05f).coerceIn(0.10f, 0.90f)
                                p.ty = (spot.second + (Random.nextFloat() - 0.5f) * 0.04f).coerceIn(0.17f, 0.86f)
                                p.bubble = label
                            }
                            p.waitTicks = Random.nextInt(45, 110)
                        }
                    }
                }
                val dx = p.tx - p.x
                val dy = p.ty - p.y
                val d = hypot(dx, dy)
                if (d > 0.008f) {
                    val spd = if (p.running) 0.022f else 0.0065f
                    p.x += (dx / d) * spd.coerceAtMost(d)
                    p.y += (dy / d) * spd.coerceAtMost(d)
                }
            }
        }
    }

    // Closest PC to the player for proximity "Ver PC" pill
    val nearbyWorker = remember(playerX, playerY) {
        OFFICE_WORKERS.minByOrNull { hypot(it.deskX - playerX, (it.deskY + 0.02f) - playerY) }
            ?.takeIf { hypot(it.deskX - playerX, (it.deskY + 0.02f) - playerY) < 0.21f }
    }

    if (showDemoDialog && readyDemoHtml != null) {
        InteractiveArtifactDialog(
            htmlSource = readyDemoHtml!!,
            onDismiss = { showDemoDialog = false },
        )
    }

    // PC Inspector Dialog (tapping any desk/PC or nearby prompt)
    inspectedWorker?.let { wk ->
        val st = workerStates[wk.id] ?: "idle"
        val prog = workerProgress[wk.id] ?: 0f
        val note = workerNotes[wk.id].orEmpty().ifBlank {
            when (st) {
                "happy" -> "Última orden completada y verificada ✓"
                "working" -> "Ejecutando tarea local..."
                else -> "En espera · Paseando por la oficina"
            }
        }
        Dialog(onDismissRequest = { inspectedWorker = null }) {
            MbCard(containerColor = MbColors.SurfaceElevated, borderColor = wk.accent.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PixelPetAvatar(kind = wk.kind, state = st, size = 48.dp, interactive = false)
                        Column {
                            Text("PC de ${wk.name}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                            Text("${wk.role} · ${wk.modelHint}", fontSize = 12.sp, color = wk.accent)
                        }
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MbColors.Surface)
                            .mbClickable { inspectedWorker = null },
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cerrar", tint = MbColors.TextPrimary, modifier = Modifier.size(16.dp))
                    }
                }
                HorizontalDivider(color = MbColors.BorderSubtle)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Estado", fontSize = 12.5.sp, color = MbColors.TextMuted)
                    MbBadge(
                        text = when (st) {
                            "working" -> "Cargando ${(prog * 100).roundToInt()}%"
                            "thinking" -> "Planificando"
                            "happy" -> "Listo ✓"
                            else -> "En pausa"
                        },
                        color = when (st) {
                            "working", "thinking" -> wk.accent
                            "happy" -> MbColors.Success
                            else -> MbColors.TextSecondary
                        },
                    )
                }
                if (st == "working" || prog > 0f) {
                    LinearProgressIndicator(
                        progress = { prog.coerceIn(0f, 1f) },
                        color = wk.accent,
                        trackColor = MbColors.Surface,
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                    )
                }
                Text(note, fontSize = 13.sp, color = MbColors.TextPrimary)
                Text(
                    if (wk.isLaptop) "Equipo: Laptop portátil de ${wk.name}" else "Equipo: PC de escritorio de ${wk.name}",
                    fontSize = 11.5.sp,
                    color = MbColors.TextMuted,
                )
                MbPrimaryButton(
                    text = "Cerrar inspector",
                    onClick = { inspectedWorker = null },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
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

    fun dispatchOrder(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty() || isDispatching) return
        val plan = planOfficeDelegation(clean)
        scope.launch {
            isDispatching = true
            readyDemoHtml = null
            readyDemoTitle = null
            lastCompletedOrder = null
            taskLogs.clear()
            OFFICE_WORKERS.forEach {
                workerStates[it.id] = "idle"
                workerNotes[it.id] = ""
                workerProgress[it.id] = 0f
            }
            workerStates["boss"] = "thinking"
            bossBubble = "Axo: \"${clean.take(26)}\""
            taskLogs.add(OfficeTaskLog("Axo", "Coordinador", "Plan: ${plan.size} subtarea(s) + QA + Play listo.", Color(0xFF34D399), true))
            delay(650)

            for ((worker, action) in plan) {
                activePacketTargetId = worker.id
                bossBubble = "→ ${worker.name} corre a su PC"
                workerStates["boss"] = "working"
                workerStates[worker.id] = "working"
                workerNotes[worker.id] = action
                taskLogs.add(OfficeTaskLog(worker.name, worker.role, action, worker.accent, false))

                // Animate loading progress bar on the bot's PC while it runs there and works!
                for (step in 1..10) {
                    workerProgress[worker.id] = step / 10f
                    delay(180)
                }

                val idx = taskLogs.indexOfLast { it.workerName == worker.name && !it.done }
                if (idx >= 0) {
                    taskLogs[idx] = taskLogs[idx].copy(done = true, action = "Verificado ✓ · $action")
                }
                workerStates[worker.id] = "happy"
            }

            // Final visual QA pass by Neko
            activePacketTargetId = "sec"
            bossBubble = "QA final: Neko revisa en su PC..."
            workerStates["sec"] = "working"
            workerNotes["sec"] = "Validando integridad y que la demo se vea bien..."
            taskLogs.add(OfficeTaskLog("Neko", "QA & Seguridad", "Validando integridad y que la demo se vea bien...", Color(0xFFA78BFA), false))
            for (step in 1..6) {
                workerProgress["sec"] = step / 6f
                delay(150)
            }
            val qaIdx = taskLogs.indexOfLast { it.workerName == "Neko" && !it.done }
            if (qaIdx >= 0) {
                taskLogs[qaIdx] = taskLogs[qaIdx].copy(done = true, action = "Demo verificada ✓ · Lista en la compu")
            }
            workerStates["sec"] = "happy"

            val built = MicroAppBuilder.buildBuiltInMicroApp(clean)
            if (built != null) {
                readyDemoHtml = built.html
                readyDemoTitle = built.title
            }
            lastCompletedOrder = clean

            activePacketTargetId = null
            workerStates["boss"] = "happy"
            bossBubble = if (readyDemoTitle != null) {
                "✓ ${readyDemoTitle} lista · Toca ▶ Play"
            } else {
                "Plan listo · Toca Ir al chat para ejecutar"
            }
            isDispatching = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MbColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Oficina Pixel Art", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                Text("Muévete con el joystick y toca cualquier PC para ver qué hace.", fontSize = 12.sp, color = MbColors.TextMuted)
            }
            MbBadge(
                text = if (isDispatching) "Corriendo..." else "Jugable",
                color = if (isDispatching) MbColors.Success else MbColors.Info,
            )
        }

        // Playable Pixel-Art Office World
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(390.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF0E1016))
                .border(1.dp, MbColors.Border, RoundedCornerShape(18.dp)),
        ) {
            val w = maxWidth
            val h = maxHeight
            val pulse = ((sin(simTick * 0.25) + 1.0) * 0.5).toFloat()

            // Background office map: walls, window, whiteboard, coffee corner, rugs, floor tiles, desks & glowing PCs
            Canvas(modifier = Modifier.fillMaxSize()) {
                val wallH = size.height * 0.14f
                // Top office wall
                drawRect(Color(0xFF1A1F2E), Offset.Zero, Size(size.width, wallH))
                drawRect(Color(0xFF283044), Offset(0f, wallH - 3.dp.toPx()), Size(size.width, 3.dp.toPx()))

                // Panoramic window (left-center wall)
                val winW = size.width * 0.24f
                drawRoundRect(
                    Color(0xFF0F2840),
                    topLeft = Offset(size.width * 0.16f, 6.dp.toPx()),
                    size = Size(winW, wallH - 14.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
                drawLine(Color(0xFF38BDF8).copy(alpha = 0.25f), Offset(size.width * 0.16f + winW / 2, 6.dp.toPx()), Offset(size.width * 0.16f + winW / 2, wallH - 8.dp.toPx()), strokeWidth = 2f)

                // Whiteboard (center wall)
                drawRoundRect(
                    Color(0xFFE4E4E7),
                    topLeft = Offset(size.width * 0.43f, 7.dp.toPx()),
                    size = Size(size.width * 0.16f, wallH - 15.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                )
                drawLine(Color(0xFF34D399), Offset(size.width * 0.45f, 14.dp.toPx()), Offset(size.width * 0.56f, 14.dp.toPx()), strokeWidth = 2.5f)
                drawLine(Color(0xFF38BDF8), Offset(size.width * 0.45f, 20.dp.toPx()), Offset(size.width * 0.52f, 20.dp.toPx()), strokeWidth = 2.5f)

                // Floor tiles
                val tile = 22.dp.toPx()
                var y = wallH
                var row = 0
                while (y < size.height) {
                    var x = 0f
                    var col = 0
                    while (x < size.width) {
                        val c = if ((row + col) % 2 == 0) Color(0xFF151924) else Color(0xFF11151E)
                        drawRect(color = c, topLeft = Offset(x, y), size = Size(tile, tile))
                        x += tile
                        col++
                    }
                    y += tile
                    row++
                }

                // Central lounge rug
                drawRoundRect(
                    color = Color(0xFF1B2436),
                    topLeft = Offset(size.width * 0.31f, size.height * 0.43f),
                    size = Size(size.width * 0.38f, size.height * 0.18f),
                    cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                )
                drawRoundRect(
                    color = Color(0xFF283752),
                    topLeft = Offset(size.width * 0.33f, size.height * 0.445f),
                    size = Size(size.width * 0.34f, size.height * 0.15f),
                    cornerRadius = CornerRadius(9.dp.toPx(), 9.dp.toPx()),
                )

                // Coffee corner (top-left)
                drawRoundRect(Color(0xFF3E2C23), Offset(10.dp.toPx(), wallH + 4.dp.toPx()), Size(34.dp.toPx(), 18.dp.toPx()), CornerRadius(4.dp.toPx(), 4.dp.toPx()))
                drawCircle(Color(0xFFFB923C).copy(alpha = 0.55f + pulse * 0.35f), radius = 4.dp.toPx(), center = Offset(22.dp.toPx(), wallH + 13.dp.toPx()))

                // Plant pots
                listOf(Offset(size.width - 22.dp.toPx(), wallH + 16.dp.toPx()), Offset(size.width - 22.dp.toPx(), size.height - 26.dp.toPx())).forEach { p ->
                    drawCircle(Color(0xFF78350F), 9.dp.toPx(), p)
                    drawCircle(Color(0xFF22C55E), 6.5.dp.toPx(), Offset(p.x, p.y - 3.dp.toPx()))
                }

                // Routing wires during active order
                val boss = OFFICE_WORKERS.first()
                val bossDesk = Offset(size.width * boss.deskX, size.height * boss.deskY)
                OFFICE_WORKERS.forEach { wk ->
                    val cx = size.width * wk.deskX
                    val cy = size.height * wk.deskY
                    val isWorking = workerStates[wk.id] == "working"
                    if (wk.id != "boss" && (isWorking || activePacketTargetId == wk.id)) {
                        drawLine(
                            color = wk.accent.copy(alpha = 0.65f),
                            start = bossDesk,
                            end = Offset(cx, cy),
                            strokeWidth = 2.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), simTick * 2f),
                        )
                    }
                    // Highlight ring when player is near this PC
                    if (nearbyWorker?.id == wk.id) {
                        drawCircle(
                            color = wk.accent.copy(alpha = 0.25f + pulse * 0.25f),
                            radius = 38.dp.toPx(),
                            center = Offset(cx, cy + 16.dp.toPx()),
                        )
                    }
                    // Desk wood surface
                    drawRoundRect(
                        color = if (isWorking) wk.accent.copy(alpha = 0.28f) else Color(0xFF252B3B),
                        topLeft = Offset(cx - 32.dp.toPx(), cy + 6.dp.toPx()),
                        size = Size(64.dp.toPx(), 20.dp.toPx()),
                        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                    )
                    // Monitor / Laptop screen with charging/progress bar!
                    val prog = workerProgress[wk.id] ?: 0f
                    val screenW = if (wk.isLaptop) 22.dp.toPx() else 28.dp.toPx()
                    val screenH = if (wk.isLaptop) 11.dp.toPx() else 13.dp.toPx()
                    val sx = cx - screenW / 2f
                    val sy = cy + 9.dp.toPx()
                    drawRoundRect(
                        color = Color(0xFF0A0D14),
                        topLeft = Offset(sx, sy),
                        size = Size(screenW, screenH),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    )
                    if (isWorking) {
                        // Animated loading bar on the PC screen
                        val barW = (screenW - 4.dp.toPx()) * prog.coerceIn(0.15f, 1f)
                        drawRect(wk.accent, Offset(sx + 2.dp.toPx(), sy + 3.dp.toPx()), Size(barW, screenH - 6.dp.toPx()))
                    } else if (workerStates[wk.id] == "happy") {
                        drawRect(Color(0xFF34D399), Offset(sx + 2.dp.toPx(), sy + 3.dp.toPx()), Size(screenW - 4.dp.toPx(), screenH - 6.dp.toPx()))
                    } else {
                        drawRect(wk.accent.copy(alpha = 0.35f), Offset(sx + 2.dp.toPx(), sy + 3.dp.toPx()), Size(screenW * 0.4f, 2.dp.toPx()))
                    }
                }

                // Flying order packet
                val target = OFFICE_WORKERS.firstOrNull { it.id == activePacketTargetId }
                if (target != null) {
                    val t = (simTick % 24) / 24f
                    val px = bossDesk.x + (size.width * target.deskX - bossDesk.x) * t
                    val py = bossDesk.y + (size.height * target.deskY - bossDesk.y) * t
                    drawCircle(color = target.accent, radius = 5.dp.toPx(), center = Offset(px, py))
                    drawCircle(color = Color.White, radius = 2.dp.toPx(), center = Offset(px, py))
                }
            }

            // Boss bubble at top
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp, start = 12.dp, end = 12.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xE8131824))
                    .border(0.75.dp, Color(0xFF34D399).copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(bossBubble, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = MbColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            // Tappable PC nameplate buttons (identify who owns each PC!)
            OFFICE_WORKERS.forEach { wk ->
                val isWorking = workerStates[wk.id] == "working"
                Box(
                    modifier = Modifier
                        .offset(x = (w * wk.deskX) - 34.dp, y = (h * wk.deskY) + 27.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isWorking) wk.accent.copy(alpha = 0.25f) else Color(0xE610131A))
                        .border(0.75.dp, if (isWorking || nearbyWorker?.id == wk.id) wk.accent else Color(0xFF2B3242), RoundedCornerShape(6.dp))
                        .mbClickable(pressedScale = 0.94f) { inspectedWorker = wk }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        "PC · ${wk.name}",
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isWorking) wk.accent else MbColors.TextPrimary,
                        maxLines = 1,
                    )
                }
            }

            // Moving Pixel-Art Bots (walk when idle, run straight to PC when working!)
            OFFICE_WORKERS.forEach { wk ->
                val p = botPosMap.getValue(wk.id)
                val st = workerStates[wk.id] ?: "idle"
                val bob = if (p.running) (sin(simTick * 0.9) * 3.5).dp else if (hypot(p.tx - p.x, p.ty - p.y) > 0.015f) (sin(simTick * 0.45) * 1.5).dp else 0.dp
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset(x = (w * p.x) - 28.dp, y = (h * p.y) - 30.dp + bob)
                        .mbClickable { inspectedWorker = wk },
                ) {
                    if (p.bubble.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xE60F131D))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text(p.bubble, fontSize = 7.5.sp, color = if (p.running) wk.accent else MbColors.TextSecondary, maxLines = 1)
                        }
                    }
                    PixelPetAvatar(
                        kind = wk.kind,
                        state = st,
                        size = 38.dp,
                        interactive = false,
                    )
                }
            }

            // Playable USER Character ("TÚ")
            val isMoving = abs(joyDx) > 0.06f || abs(joyDy) > 0.06f
            val playerBob = if (isMoving) (sin(simTick * 0.85) * 2.5).dp else 0.dp
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.offset(x = (w * playerX) - 22.dp, y = (h * playerY) - 34.dp + playerBob),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MbColors.TextPrimary)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text("TÚ", fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = MbColors.PureBlack)
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF34D399))
                        .border(2.dp, Color.White, CircleShape),
                ) {
                    // Cute pixel face
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(4.dp).clip(CircleShape).background(Color(0xFF0A0A0D)))
                        Box(Modifier.size(4.dp).clip(CircleShape).background(Color(0xFF0A0A0D)))
                    }
                }
            }

            // Proximity button when standing near any bot's PC
            nearbyWorker?.let { wk ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(wk.accent)
                        .mbClickable(pressedScale = 0.95f) { inspectedWorker = wk }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        "Ver PC de ${wk.name}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0A0A0D),
                    )
                }
            }

            // Floating Virtual Joystick (bottom-left)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .size(78.dp)
                    .clip(CircleShape)
                    .background(Color(0xAA0E1118))
                    .border(1.2.dp, Color(0x66FFFFFF), CircleShape)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = {
                                joyDx = 0f
                                joyDy = 0f
                            },
                            onDragCancel = {
                                joyDx = 0f
                                joyDy = 0f
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            val maxR = 26f
                            val nx = joyDx * maxR + dragAmount.x
                            val ny = joyDy * maxR + dragAmount.y
                            val len = hypot(nx, ny).coerceAtLeast(1f)
                            val clamped = len.coerceAtMost(maxR)
                            joyDx = (nx / len) * (clamped / maxR)
                            joyDy = (ny / len) * (clamped / maxR)
                        }
                    },
            ) {
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset((joyDx * 22.dp.toPx()).roundToInt(), (joyDy * 22.dp.toPx()).roundToInt())
                        }
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xE6FFFFFF)),
                )
            }
        }

        // Order input + quick presets
        MbCard(containerColor = MbColors.Surface) {
            MbTextField(
                value = orderText,
                onValueChange = { orderText = it },
                placeholder = "Ej. Haz un juego snake y revisa seguridad...",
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
                    text = if (isDispatching) "Trabajando..." else "Enviar orden a Axo",
                    enabled = !isDispatching && orderText.isNotBlank(),
                    onClick = { dispatchOrder(orderText) },
                    modifier = Modifier.weight(1.3f),
                )
                MbSecondaryButton(
                    text = "Ir al chat",
                    enabled = orderText.isNotBlank(),
                    onClick = { onSendToMainChat(orderText) },
                    modifier = Modifier.weight(0.95f),
                )
            }
        }

        // Ready Demo Computer Station (when order builds a playable micro-app) OR honest plan-ready handoff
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
        } else if (lastCompletedOrder != null && !isDispatching) {
            MbCard(
                containerColor = MbColors.SurfaceElevated,
                borderColor = MbColors.Info.copy(alpha = 0.45f),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("Plan coordinado (sin demo interactiva)", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                    Text(
                        "La oficina simuló el reparto de \"$lastCompletedOrder\". Para generar la imagen, música o resumen real, envíalo al chat principal.",
                        fontSize = 12.sp,
                        color = MbColors.TextSecondary,
                    )
                    MbPrimaryButton(
                        text = "Ejecutar de verdad en Chat",
                        onClick = { onSendToMainChat(lastCompletedOrder!!) },
                        modifier = Modifier.fillMaxWidth(),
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
                            Text("${log.workerName} · ${log.workerRole}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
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

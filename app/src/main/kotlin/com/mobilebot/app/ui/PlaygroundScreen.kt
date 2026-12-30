package com.mobilebot.app.ui

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private data class PlaygroundItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: String,
    val sizeLabel: String,
    val accent: Color,
    val fileName: String,
    val downloadUrl: String,
    val isOnnx: Boolean = true,
    val opens3dViewer: Boolean = false,
)

private val PLAYGROUND_ITEMS = listOf(
    PlaygroundItem(
        id = "gnm_v4_lite",
        title = "GNM v4 Lite (Foto → 3D Head)",
        subtitle = "729 landmarks + 383 expresiones faciales + rotación 3D (~30 fps CPU).",
        category = "3D",
        sizeLabel = "31.8 MB",
        accent = Color(0xFF34D399),
        fileName = "landmarks.onnx",
        downloadUrl = "https://huggingface.co/sayakaaiart/gnm-v4-lite/resolve/main/landmarks.onnx",
        opens3dViewer = true,
    ),
    PlaygroundItem(
        id = "silero_vad",
        title = "Silero VAD (Detector de voz)",
        subtitle = "Detecta si alguien está hablando en tiempo real (ideal para Reunión).",
        category = "Audio",
        sizeLabel = "2.1 MB",
        accent = Color(0xFF38BDF8),
        fileName = "silero_vad.onnx",
        downloadUrl = "https://huggingface.co/istupakov/silero-vad-onnx/resolve/main/silero_vad.onnx",
    ),
    PlaygroundItem(
        id = "pp_ocr_det",
        title = "PP-OCRv6 Mobile (Detector)",
        subtitle = "Ubica líneas de texto en fotos de recibos, apuntes y documentos.",
        category = "OCR",
        sizeLabel = "9.4 MB",
        accent = Color(0xFFF59E0B),
        fileName = "ppocr_det.onnx",
        downloadUrl = "https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx/resolve/main/inference.onnx",
    ),
    PlaygroundItem(
        id = "pp_ocr_rec",
        title = "PP-OCRv6 Mobile (Lectura)",
        subtitle = "Reconoce texto impreso y manuscrito en español/inglés con alta precisión.",
        category = "OCR",
        sizeLabel = "20.2 MB",
        accent = Color(0xFFFBBF24),
        fileName = "ppocr_rec.onnx",
        downloadUrl = "https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/main/inference.onnx",
    ),
    PlaygroundItem(
        id = "triposr_3d",
        title = "TripoSR 3D (Foto → Malla 3D)",
        subtitle = "Reconstrucción 3D de objetos en formato GGUF compacto.",
        category = "3D",
        sizeLabel = "231 MB",
        accent = Color(0xFFA78BFA),
        fileName = "triposr-q4_k.gguf",
        downloadUrl = "https://huggingface.co/oxide-lab/TripoSR-GGUF/resolve/main/triposr-q4_k.gguf",
        isOnnx = false,
        opens3dViewer = true,
    ),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaygroundScreen(vm: MobileBotViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val baseDir = remember { File(ctx.filesDir, "models/playground").apply { mkdirs() } }

    val statusMap = remember { mutableStateMapOf<String, String>() }
    val busyMap = remember { mutableStateMapOf<String, Boolean>() }
    var selectedCategory by remember { mutableStateOf("Todos") }
    var active3dHtml by remember { mutableStateOf<String?>(null) }

    var gnmResult by remember { mutableStateOf<GnmLandmarkResult?>(null) }
    var ocrDetResult by remember { mutableStateOf<OcrDetResult?>(null) }
    var sileroResult by remember { mutableStateOf<SileroVadResult?>(null) }

    fun fileFor(item: PlaygroundItem): File = File(File(baseDir, item.id), item.fileName)

    val gnmPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val item = PLAYGROUND_ITEMS.first { it.id == "gnm_v4_lite" }
        scope.launch {
            busyMap[item.id] = true
            statusMap[item.id] = "Detectando 729 landmarks en CPU..."
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = PlaygroundRunners.loadBitmap(ctx, uri, maxSide = 640)
                        ?: error("No se pudo leer la foto.")
                    PlaygroundRunners.runGnmLandmarks(fileFor(item), bmp)
                }
            }
            res.fold(
                onSuccess = { out ->
                    gnmResult = out
                    statusMap[item.id] = "${out.pointCount} landmarks · ${out.avgConfidencePct}% conf · ${out.inferenceMs} ms"
                },
                onFailure = { e -> statusMap[item.id] = "Error GNM: ${e.message}" },
            )
            busyMap[item.id] = false
        }
    }

    val ocrPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val item = PLAYGROUND_ITEMS.first { it.id == "pp_ocr_det" }
        scope.launch {
            busyMap[item.id] = true
            statusMap[item.id] = "Buscando líneas de texto en CPU..."
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = PlaygroundRunners.loadBitmap(ctx, uri, maxSide = 640)
                        ?: error("No se pudo leer la foto.")
                    PlaygroundRunners.runOcrDetector(fileFor(item), bmp)
                }
            }
            res.fold(
                onSuccess = { out ->
                    ocrDetResult = out
                    statusMap[item.id] = "Texto detectado: ${out.activeCellsPct}% del área · ${out.inferenceMs} ms"
                },
                onFailure = { e -> statusMap[item.id] = "Error OCR: ${e.message}" },
            )
            busyMap[item.id] = false
        }
    }

    fun launchSileroVad() {
        val item = PLAYGROUND_ITEMS.first { it.id == "silero_vad" }
        if (busyMap[item.id] == true) return
        scope.launch {
            busyMap[item.id] = true
            statusMap[item.id] = "Escuchando 3 s de micrófono..."
            val res = withContext(Dispatchers.IO) {
                runCatching { PlaygroundRunners.recordAndRunSileroVad(ctx, fileFor(item), durationMs = 3000) }
            }
            res.fold(
                onSuccess = { out ->
                    sileroResult = out
                    statusMap[item.id] = "Voz detectada: ${out.speechRatioPct}% · pico ${out.peakPct}% · ${out.totalMs} ms"
                },
                onFailure = { e -> statusMap[item.id] = "Error VAD: ${e.message}" },
            )
            busyMap[item.id] = false
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) launchSileroVad()
        else statusMap["silero_vad"] = "Error: permiso de micrófono denegado."
    }

    active3dHtml?.let { html ->
        InteractiveArtifactDialog(
            htmlSource = html,
            onDismiss = { active3dHtml = null },
        )
    }

    fun downloadItem(item: PlaygroundItem) {
        if (busyMap[item.id] == true) return
        scope.launch {
            busyMap[item.id] = true
            statusMap[item.id] = "Descargando ${item.sizeLabel}..."
            val dest = fileFor(item)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    dest.parentFile?.mkdirs()
                    val tmp = File(dest.parentFile, "${dest.name}.part")
                    val conn = (URL(item.downloadUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "HandPilot/1.0")
                    }
                    try {
                        val total = conn.contentLengthLong
                        var read = 0L
                        conn.inputStream.use { inp ->
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                var lastTick = 0L
                                while (true) {
                                    val n = inp.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    read += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastTick > 350) {
                                        lastTick = now
                                        val mb = read / 1048576.0
                                        statusMap[item.id] = if (total > 0) {
                                            "Descargando: ${"%.1f".format(mb)} / ${"%.1f".format(total / 1048576.0)} MB"
                                        } else {
                                            "Descargando: ${"%.1f".format(mb)} MB"
                                        }
                                    }
                                }
                            }
                        }
                        if (dest.exists()) dest.delete()
                        check(tmp.renameTo(dest)) { "No se pudo guardar ${dest.name}" }
                        dest
                    } finally {
                        conn.disconnect()
                    }
                }
            }
            result.fold(
                onSuccess = { f -> statusMap[item.id] = "Listo ✓ (${f.length() / 1048576} MB)" },
                onFailure = { e -> statusMap[item.id] = "Error: ${e.message}" },
            )
            busyMap[item.id] = false
        }
    }

    fun inspectOnnxItem(item: PlaygroundItem) {
        val f = fileFor(item)
        if (!f.exists() || f.length() < 1024L) {
            statusMap[item.id] = "Descárgalo primero para probarlo."
            return
        }
        if (busyMap[item.id] == true) return
        scope.launch {
            busyMap[item.id] = true
            statusMap[item.id] = "Cargando en ONNX Runtime CPU..."
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val t0 = System.currentTimeMillis()
                    val env = OrtEnvironment.getEnvironment()
                    val opts = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(2)
                    }
                    env.createSession(f.absolutePath, opts).use { session ->
                        val ms = System.currentTimeMillis() - t0
                        val ins = session.inputInfo.entries.take(2).joinToString(", ") { (k, _) -> k }
                        val outs = session.outputInfo.entries.take(2).joinToString(", ") { (k, _) -> k }
                        "ONNX OK en ${ms} ms · in=[$ins] · out=[$outs]"
                    }
                }.getOrElse { e -> "Error ONNX: ${e.message}" }
            }
            statusMap[item.id] = msg
            busyMap[item.id] = false
        }
    }

    val categories = listOf("Todos", "3D", "OCR", "Audio")
    val visible = remember(selectedCategory) {
        if (selectedCategory == "Todos") PLAYGROUND_ITEMS
        else PLAYGROUND_ITEMS.filter { it.category == selectedCategory }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MbColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Playground IA (ONNX)", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                MbBadge("ONNX Runtime CPU", MbColors.Success)
            }
            Text(
                "Descarga y prueba micro-modelos reales aquí mismo con tus fotos y micrófono.",
                fontSize = 12.5.sp,
                color = MbColors.TextMuted,
            )
        }

        // Quick launcher for the built-in 3D viewer
        MbCard(containerColor = MbColors.SurfaceElevated) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Visor 3D Offline", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                    Text("Gira 360°, zoom, wireframe y carga archivos .OBJ", fontSize = 11.5.sp, color = MbColors.TextMuted)
                }
                MbPrimaryButton(
                    text = "Abrir 3D",
                    onClick = {
                        MicroAppBuilder.buildBuiltInMicroApp("crea un visor 3d")?.let {
                            active3dHtml = it.html
                        }
                    },
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            categories.forEach { cat ->
                MbPillChip(
                    text = cat,
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                )
            }
        }

        visible.forEach { item ->
            val exists = fileFor(item).let { it.exists() && it.length() > 1024L }
            val busy = busyMap[item.id] == true
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MbColors.Surface)
                    .border(0.75.dp, if (exists) item.accent.copy(alpha = 0.45f) else MbColors.BorderSubtle, RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                        Text(item.subtitle, fontSize = 12.sp, color = MbColors.TextSecondary)
                    }
                    MbBadge(item.sizeLabel, if (exists) MbColors.Success else item.accent)
                }

                statusMap[item.id]?.let { st ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MbColors.SurfaceSoft)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            st,
                            fontSize = 11.5.sp,
                            color = if (st.startsWith("Error")) MbColors.Danger else MbColors.Success,
                        )
                    }
                }

                // Inline live result preview per model
                if (item.id == "gnm_v4_lite") {
                    gnmResult?.let { out ->
                        Image(
                            bitmap = out.previewBitmap.asImageBitmap(),
                            contentDescription = "729 landmarks faciales detectados",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0A0A0D))
                                .border(0.75.dp, item.accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                        )
                    }
                }
                if (item.id == "pp_ocr_det") {
                    ocrDetResult?.let { out ->
                        Image(
                            bitmap = out.heatmapBitmap.asImageBitmap(),
                            contentDescription = "Regiones de texto detectadas por PP-OCRv6",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0A0A0D))
                                .border(0.75.dp, item.accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                        )
                    }
                }
                if (item.id == "silero_vad") {
                    sileroResult?.let { out ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0A0A0D))
                                .border(0.75.dp, item.accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().height(56.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                out.probabilities.take(48).forEach { p ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(p.coerceIn(0.08f, 1f))
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(if (p >= 0.45f) Color(0xFF34D399) else Color(0xFF334155)),
                                    )
                                }
                            }
                            Text(
                                "Verde = voz humana · Gris = silencio (${out.probabilities.size} bloques de 32 ms)",
                                fontSize = 10.5.sp,
                                color = MbColors.TextMuted,
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!exists) {
                        MbPrimaryButton(
                            text = if (busy) "Descargando..." else "Descargar",
                            enabled = !busy,
                            onClick = { downloadItem(item) },
                        )
                    } else {
                        when (item.id) {
                            "gnm_v4_lite" -> MbPrimaryButton(
                                text = if (busy) "Analizando..." else "Elegir foto y probar",
                                enabled = !busy,
                                onClick = {
                                    gnmPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            )
                            "silero_vad" -> MbPrimaryButton(
                                text = if (busy) "Grabando 3 s..." else "Grabar 3 s y detectar",
                                enabled = !busy,
                                onClick = {
                                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                        launchSileroVad()
                                    } else {
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                            )
                            "pp_ocr_det" -> MbPrimaryButton(
                                text = if (busy) "Analizando..." else "Elegir foto y probar",
                                enabled = !busy,
                                onClick = {
                                    ocrPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            )
                            else -> if (item.isOnnx) {
                                MbPrimaryButton(
                                    text = if (busy) "Probando..." else "Probar en ONNX",
                                    enabled = !busy,
                                    onClick = { inspectOnnxItem(item) },
                                )
                            }
                        }
                        if (item.isOnnx && item.id in setOf("gnm_v4_lite", "silero_vad", "pp_ocr_det")) {
                            MbSecondaryButton(
                                text = "Info ONNX",
                                enabled = !busy,
                                onClick = { inspectOnnxItem(item) },
                            )
                        }
                        MbSecondaryButton(
                            text = "Borrar",
                            enabled = !busy,
                            onClick = {
                                runCatching { fileFor(item).delete() }
                                if (item.id == "gnm_v4_lite") gnmResult = null
                                if (item.id == "pp_ocr_det") ocrDetResult = null
                                if (item.id == "silero_vad") sileroResult = null
                                statusMap[item.id] = "Eliminado."
                            },
                        )
                    }
                    if (item.opens3dViewer) {
                        val isGnmWithScan = item.id == "gnm_v4_lite" && gnmResult != null
                        MbSecondaryButton(
                            text = if (isGnmWithScan) "Ver MI cara en 3D" else "Abrir Visor 3D",
                            onClick = {
                                if (isGnmWithScan) {
                                    active3dHtml = PlaygroundRunners.build3dLandmarkViewerHtml(gnmResult!!)
                                } else {
                                    MicroAppBuilder.buildBuiltInMicroApp("crea un visor 3d")?.let {
                                        active3dHtml = it.html
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

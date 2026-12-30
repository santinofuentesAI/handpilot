package com.mobilebot.app.ui

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.PointF
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.FaceDetector
import android.media.MediaRecorder
import android.net.Uri
import androidx.core.content.ContextCompat
import java.io.File
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class GnmLandmarkResult(
    val previewBitmap: Bitmap,
    val pointCount: Int,
    val avgConfidencePct: Int,
    val inferenceMs: Long,
    val normalizedPoints: List<Triple<Float, Float, Float>>, // (x, y, z) in ~[-1, 1]
    val confidences: List<Float>,
    val pointColors: List<Int>, // real RGB color sampled from the user's photo
    val triangles: List<Triple<Int, Int, Int>>, // clean Delaunay mesh over the landmarks
    val croppedToFace: Boolean,
)

data class SileroVadResult(
    val probabilities: List<Float>,
    val speechRatioPct: Int,
    val peakPct: Int,
    val totalMs: Long,
)

data class OcrDetResult(
    val heatmapBitmap: Bitmap,
    val activeCellsPct: Int,
    val inferenceMs: Long,
)

object PlaygroundRunners {

    fun loadBitmap(ctx: Context, uri: Uri, maxSide: Int = 640): Bitmap? = runCatching {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
        val scale = maxSide.toFloat() / max(raw.width, raw.height).coerceAtLeast(1)
        if (scale < 1f) {
            Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
        } else {
            raw
        }
    }.getOrNull()

    fun centerCropSquare(src: Bitmap, size: Int): Bitmap {
        val side = min(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val cropped = Bitmap.createBitmap(src, x, y, side, side)
        return Bitmap.createScaledBitmap(cropped, size, size, true)
    }

    private fun cropAroundFace(src: Bitmap, targetSize: Int): Pair<Bitmap, Boolean> {
        val evenW = (src.width / 2) * 2
        val evenH = (src.height / 2) * 2
        val rgb565 = runCatching {
            val base = if (evenW != src.width || evenH != src.height) Bitmap.createBitmap(src, 0, 0, evenW, evenH) else src
            base.copy(Bitmap.Config.RGB_565, false)
        }.getOrNull()
        if (rgb565 != null) {
            val faces = arrayOfNulls<FaceDetector.Face>(3)
            val found = runCatching { FaceDetector(rgb565.width, rgb565.height, 3).findFaces(rgb565, faces) }.getOrDefault(0)
            val best = faces.filterNotNull().maxByOrNull { it.eyesDistance() * it.confidence() }
            if (found > 0 && best != null && best.eyesDistance() >= 18f) {
                val mid = PointF()
                best.getMidPoint(mid)
                val side = (best.eyesDistance() * 3.1f).toInt().coerceIn(64, min(src.width, src.height))
                val cx = mid.x.toInt()
                val cy = (mid.y + best.eyesDistance() * 0.35f).toInt()
                val left = (cx - side / 2).coerceIn(0, (src.width - side).coerceAtLeast(0))
                val top = (cy - side / 2).coerceIn(0, (src.height - side).coerceAtLeast(0))
                val actualSide = min(side, min(src.width - left, src.height - top)).coerceAtLeast(1)
                val cropped = Bitmap.createBitmap(src, left, top, actualSide, actualSide)
                return Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true) to true
            }
        }
        return centerCropSquare(src, targetSize) to false
    }

    /**
     * Runs real GNM v4 Lite (`landmarks.onnx`) inference on a photo and draws the 729 predicted
     * facial landmarks directly on top of the cropped photo.
     */
    fun runGnmLandmarks(modelFile: File, source: Bitmap): GnmLandmarkResult {
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
        env.createSession(modelFile.absolutePath, opts).use { session ->
            val inputEntry = session.inputInfo.entries.first()
            val inputName = inputEntry.key
            val tensorInfo = inputEntry.value.info as? TensorInfo
            val shape = tensorInfo?.shape ?: longArrayOf(1, 256, 256, 3)
            val isNchw = shape.size == 4 && shape[1] == 3L
            val targetH = (if (isNchw) shape.getOrNull(2) else shape.getOrNull(1))?.takeIf { it > 0 }?.toInt() ?: 256
            val targetW = (if (isNchw) shape.getOrNull(3) else shape.getOrNull(2))?.takeIf { it > 0 }?.toInt() ?: targetH
            val isUint8 = tensorInfo?.type == OnnxJavaType.UINT8

            val (crop, croppedToFace) = cropAroundFace(source, max(targetW, targetH))
            val scaled = if (crop.width != targetW || crop.height != targetH) {
                Bitmap.createScaledBitmap(crop, targetW, targetH, true)
            } else {
                crop
            }
            val pixels = IntArray(targetW * targetH)
            scaled.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)

            val inputShape = if (isNchw) longArrayOf(1, 3, targetH.toLong(), targetW.toLong()) else longArrayOf(1, targetH.toLong(), targetW.toLong(), 3)
            val inputTensor = if (isUint8) {
                val buf = ByteBuffer.allocateDirect(targetW * targetH * 3)
                if (isNchw) {
                    for (c in 0 until 3) {
                        for (p in pixels) {
                            val v = when (c) {
                                0 -> (p shr 16) and 0xFF
                                1 -> (p shr 8) and 0xFF
                                else -> p and 0xFF
                            }
                            buf.put(v.toByte())
                        }
                    }
                } else {
                    for (p in pixels) {
                        buf.put(((p shr 16) and 0xFF).toByte())
                        buf.put(((p shr 8) and 0xFF).toByte())
                        buf.put((p and 0xFF).toByte())
                    }
                }
                buf.rewind()
                OnnxTensor.createTensor(env, buf, inputShape, OnnxJavaType.UINT8)
            } else {
                val floats = FloatArray(targetW * targetH * 3)
                if (isNchw) {
                    val plane = targetW * targetH
                    for (i in pixels.indices) {
                        val p = pixels[i]
                        floats[i] = ((p shr 16) and 0xFF).toFloat()
                        floats[plane + i] = ((p shr 8) and 0xFF).toFloat()
                        floats[plane * 2 + i] = (p and 0xFF).toFloat()
                    }
                } else {
                    var idx = 0
                    for (p in pixels) {
                        floats[idx++] = ((p shr 16) and 0xFF).toFloat()
                        floats[idx++] = ((p shr 8) and 0xFF).toFloat()
                        floats[idx++] = (p and 0xFF).toFloat()
                    }
                }
                OnnxTensor.createTensor(env, FloatBuffer.wrap(floats), inputShape)
            }

            val t0 = System.currentTimeMillis()
            val outPreview = scaled.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(outPreview)
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.argb(220, 52, 211, 153)
                style = Paint.Style.FILL
            }
            val lowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.argb(200, 251, 191, 36)
                style = Paint.Style.FILL
            }

            var pointCount = 0
            var confSum = 0f
            val inferenceMs: Long
            val rawPts = ArrayList<Pair<Float, Float>>()
            val confList = ArrayList<Float>()

            inputTensor.use { tensor ->
                session.run(mapOf(inputName to tensor)).use { results ->
                    inferenceMs = System.currentTimeMillis() - t0
                    val ptsRaw = results.get("landmarks_pixel").orElse(results[0]).value
                    val varRaw = results.get("landmarks_variances").orElse(null)?.value
                    val pts = extractPoints2D(ptsRaw)
                    val vars = extractVariances(varRaw)
                    pointCount = pts.size
                    val radius = (targetW / 235f).coerceIn(1.0f, 1.8f)
                    for (i in pts.indices) {
                        val (px, py) = pts[i]
                        val sigma = if (i < vars.size) sqrt(max(vars[i], 0f)) / targetW else 0.02f
                        val conf = (1f - sigma * 8f).coerceIn(0f, 1f)
                        confSum += conf
                        rawPts.add(px to py)
                        confList.add(conf)
                        if (conf >= 0.40f) {
                            canvas.drawCircle(
                                px.coerceIn(0f, targetW.toFloat()),
                                py.coerceIn(0f, targetH.toFloat()),
                                radius,
                                if (conf >= 0.72f) dotPaint else lowPaint,
                            )
                        }
                    }
                }
            }
            val highConfPts = rawPts.indices.filter { confList[it] >= 0.55f }
            val usedIndices = if (highConfPts.size >= 40) highConfPts else rawPts.indices.toList()
            val xs = usedIndices.map { rawPts[it].first }
            val ys = usedIndices.map { rawPts[it].second }
            val cx = if (xs.isNotEmpty()) xs.average().toFloat() else targetW / 2f
            val cy = if (ys.isNotEmpty()) ys.average().toFloat() else targetH / 2f
            val span = max(
                (xs.maxOrNull() ?: targetW.toFloat()) - (xs.minOrNull() ?: 0f),
                (ys.maxOrNull() ?: targetH.toFloat()) - (ys.minOrNull() ?: 0f),
            ).coerceAtLeast(1f) * 0.55f

            val normPoints = rawPts.map { (px, py) ->
                val nx = ((px - cx) / span).coerceIn(-1.4f, 1.4f)
                val ny = (-(py - cy) / span).coerceIn(-1.4f, 1.4f)
                // Anatomical 3D facial relief: dome + cheeks + nose bridge/tip + brow + slight eye sockets
                val r2 = nx * nx * 1.15f + ny * ny * 0.85f
                val baseDome = (1.0f - r2 * 0.58f).coerceAtLeast(0f) * 0.78f
                val noseBridge = 0.24f * exp(-((nx * nx) / 0.028f + ((ny - 0.05f) * (ny - 0.05f)) / 0.13f))
                val noseTip = 0.14f * exp(-((nx * nx) / 0.018f + ((ny + 0.10f) * (ny + 0.10f)) / 0.018f))
                val browRidge = 0.08f * exp(-(((ny - 0.28f) * (ny - 0.28f)) / 0.020f)) * exp(-(nx * nx) / 0.30f)
                val leftSocket = -0.09f * exp(-(((nx + 0.30f) * (nx + 0.30f)) / 0.025f + ((ny - 0.16f) * (ny - 0.16f)) / 0.016f))
                val rightSocket = -0.09f * exp(-(((nx - 0.30f) * (nx - 0.30f)) / 0.025f + ((ny - 0.16f) * (ny - 0.16f)) / 0.016f))
                val cheekbones = 0.07f * (
                    exp(-(((nx + 0.42f) * (nx + 0.42f)) / 0.045f + ((ny + 0.06f) * (ny + 0.06f)) / 0.035f)) +
                        exp(-(((nx - 0.42f) * (nx - 0.42f)) / 0.045f + ((ny + 0.06f) * (ny + 0.06f)) / 0.035f))
                    )
                val lips = 0.07f * exp(-((nx * nx) / 0.048f + ((ny + 0.32f) * (ny + 0.32f)) / 0.014f))
                val chin = 0.06f * exp(-((nx * nx) / 0.045f + ((ny + 0.56f) * (ny + 0.56f)) / 0.025f))
                val nz = baseDome + noseBridge + noseTip + browRidge + leftSocket + rightSocket + cheekbones + lips + chin - 0.28f
                Triple(nx, ny, nz)
            }

            // Sample real RGB face texture color (3x3 average) from the photo for every landmark
            val pointColors = rawPts.map { (px, py) ->
                val ix = px.toInt().coerceIn(0, targetW - 1)
                val iy = py.toInt().coerceIn(0, targetH - 1)
                var rs = 0; var gs = 0; var bs = 0; var cnt = 0
                for (dy in -1..1) {
                    val yy = (iy + dy).coerceIn(0, targetH - 1)
                    for (dx in -1..1) {
                        val xx = (ix + dx).coerceIn(0, targetW - 1)
                        val p = pixels[yy * targetW + xx]
                        rs += (p shr 16) and 0xFF
                        gs += (p shr 8) and 0xFF
                        bs += p and 0xFF
                        cnt++
                    }
                }
                AndroidColor.rgb(rs / cnt, gs / cnt, bs / cnt)
            }

            val triangles = triangulateFaceMesh(normPoints, confList)
            val avgConf = if (pointCount > 0) ((confSum / pointCount) * 100f).toInt() else 0
            return GnmLandmarkResult(outPreview, pointCount, avgConf, inferenceMs, normPoints, confList, pointColors, triangles, croppedToFace)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractPoints2D(raw: Any?): List<Pair<Float, Float>> {
        if (raw == null) return emptyList()
        return runCatching {
            val outer = raw as Array<*>
            val batch = outer.firstOrNull() as? Array<FloatArray> ?: return emptyList()
            batch.mapNotNull { row -> if (row.size >= 2) row[0] to row[1] else null }
        }.getOrDefault(emptyList())
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractVariances(raw: Any?): FloatArray {
        if (raw == null) return FloatArray(0)
        return runCatching {
            val outer = raw as Array<*>
            when (val batch = outer.firstOrNull()) {
                is Array<*> -> FloatArray(batch.size) { i ->
                    when (val el = batch[i]) {
                        is FloatArray -> el.firstOrNull() ?: 0f
                        is Float -> el
                        else -> 0f
                    }
                }
                is FloatArray -> batch
                else -> FloatArray(0)
            }
        }.getOrDefault(FloatArray(0))
    }

    /**
     * Records ~3 seconds of 16 kHz mono audio and runs real Silero VAD ONNX inference per chunk.
     */
    @SuppressLint("MissingPermission")
    fun recordAndRunSileroVad(ctx: Context, modelFile: File, durationMs: Int = 3000): SileroVadResult {
        check(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        ) { "Activa el permiso de micrófono para probar Silero VAD." }

        val sampleRate = 16000
        val chunkSize = 512
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(chunkSize * 4)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf,
        )
        val totalChunks = (durationMs * sampleRate) / (1000 * chunkSize)
        val pcmBuffer = ShortArray(chunkSize)
        val chunks = ArrayList<FloatArray>(totalChunks)
        try {
            recorder.startRecording()
            repeat(totalChunks) {
                var read = 0
                while (read < chunkSize) {
                    val n = recorder.read(pcmBuffer, read, chunkSize - read)
                    if (n <= 0) break
                    read += n
                }
                val f = FloatArray(chunkSize)
                for (i in 0 until read) f[i] = pcmBuffer[i] / 32768f
                chunks.add(f)
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }

        val t0 = System.currentTimeMillis()
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(1) }
        val probs = ArrayList<Float>(chunks.size)
        env.createSession(modelFile.absolutePath, opts).use { session ->
            val inputNames = session.inputInfo.keys
            val hasSr = "sr" in inputNames
            var state = FloatArray(2 * 1 * 128)
            val contextTail = FloatArray(64)
            for (chunk in chunks) {
                val framed = FloatArray(contextTail.size + chunk.size)
                System.arraycopy(contextTail, 0, framed, 0, contextTail.size)
                System.arraycopy(chunk, 0, framed, contextTail.size, chunk.size)
                System.arraycopy(chunk, chunk.size - contextTail.size, contextTail, 0, contextTail.size)

                val feeds = HashMap<String, OnnxTensor>()
                val inTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(framed), longArrayOf(1, framed.size.toLong()))
                val stateTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(state), longArrayOf(2, 1, 128))
                feeds["input"] = inTensor
                feeds["state"] = stateTensor
                val srTensor = if (hasSr) OnnxTensor.createTensor(env, LongBuffer.wrap(longArrayOf(sampleRate.toLong())), longArrayOf(1)) else null
                if (srTensor != null) feeds["sr"] = srTensor
                try {
                    session.run(feeds).use { res ->
                        val outVal = res.get("output").orElse(res[0]).value
                        val prob = when (outVal) {
                            is Array<*> -> (outVal.firstOrNull() as? FloatArray)?.firstOrNull() ?: 0f
                            is FloatArray -> outVal.firstOrNull() ?: 0f
                            else -> 0f
                        }.coerceIn(0f, 1f)
                        probs.add(prob)
                        val nextState = res.get("stateN").orElse(null)?.value
                        if (nextState != null) {
                            state = flattenState(nextState, state)
                        }
                    }
                } finally {
                    inTensor.close()
                    stateTensor.close()
                    srTensor?.close()
                }
            }
        }
        val speechCount = probs.count { it >= 0.45f }
        val ratio = if (probs.isNotEmpty()) (speechCount * 100) / probs.size else 0
        val peak = ((probs.maxOrNull() ?: 0f) * 100f).toInt()
        return SileroVadResult(probs, ratio, peak, System.currentTimeMillis() - t0)
    }

    private fun flattenState(raw: Any, fallback: FloatArray): FloatArray {
        val out = FloatArray(fallback.size)
        var pos = 0
        fun walk(obj: Any?) {
            when (obj) {
                is FloatArray -> for (v in obj) if (pos < out.size) out[pos++] = v
                is Array<*> -> for (el in obj) walk(el)
            }
        }
        walk(raw)
        return if (pos == out.size) out else fallback
    }

    /**
     * Runs real PP-OCRv6 Mobile detector ONNX inference and overlays detected text regions.
     */
    fun runOcrDetector(modelFile: File, source: Bitmap): OcrDetResult {
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
        env.createSession(modelFile.absolutePath, opts).use { session ->
            val targetH = 320
            val targetW = 320
            val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
            val pixels = IntArray(targetW * targetH)
            scaled.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)

            val plane = targetW * targetH
            val floats = FloatArray(plane * 3)
            val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
            val std = floatArrayOf(0.229f, 0.224f, 0.225f)
            for (i in pixels.indices) {
                val p = pixels[i]
                floats[i] = (((p shr 16) and 0xFF) / 255f - mean[0]) / std[0]
                floats[plane + i] = (((p shr 8) and 0xFF) / 255f - mean[1]) / std[1]
                floats[plane * 2 + i] = ((p and 0xFF) / 255f - mean[2]) / std[2]
            }

            val inputName = session.inputInfo.keys.first()
            val t0 = System.currentTimeMillis()
            val preview = scaled.copy(Bitmap.Config.ARGB_8888, true)
            var active = 0
            var total = 0
            val inferenceMs: Long
            OnnxTensor.createTensor(env, FloatBuffer.wrap(floats), longArrayOf(1, 3, targetH.toLong(), targetW.toLong())).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { res ->
                    inferenceMs = System.currentTimeMillis() - t0
                    val map = extract2DProbMap(res[0].value)
                    val h = map.size
                    val w = map.firstOrNull()?.size ?: 0
                    if (h > 0 && w > 0) {
                        val canvas = Canvas(preview)
                        val paint = Paint().apply { style = Paint.Style.FILL }
                        val stepY = max(1, h / 80)
                        val stepX = max(1, w / 80)
                        val cellW = targetW.toFloat() / w * stepX
                        val cellH = targetH.toFloat() / h * stepY
                        for (y in 0 until h step stepY) {
                            for (x in 0 until w step stepX) {
                                total++
                                val v = map[y][x].coerceIn(0f, 1f)
                                if (v >= 0.30f) {
                                    active++
                                    paint.color = AndroidColor.argb((v * 150).toInt().coerceIn(40, 170), 245, 158, 11)
                                    val px = x.toFloat() / w * targetW
                                    val py = y.toFloat() / h * targetH
                                    canvas.drawRect(px, py, px + cellW, py + cellH, paint)
                                }
                            }
                        }
                    }
                }
            }
            val pct = if (total > 0) (active * 100) / total else 0
            return OcrDetResult(preview, pct, inferenceMs)
        }
    }

    /**
     * Pure-Kotlin Bowyer-Watson 2D Delaunay triangulation over high-confidence facial landmarks,
     * pruning long outlier edges so we get a clean, solid 3D face mesh without cross-face artifacts.
     */
    private fun triangulateFaceMesh(
        pts: List<Triple<Float, Float, Float>>,
        confs: List<Float>,
    ): List<Triple<Int, Int, Int>> {
        val indices = pts.indices.filter { confs.getOrElse(it) { 0f } >= 0.45f }
        if (indices.size < 3) return emptyList()

        // Coordinates array including 3 super-triangle vertices at the end
        val xs = DoubleArray(indices.size + 3)
        val ys = DoubleArray(indices.size + 3)
        val orig = IntArray(indices.size)
        for (k in indices.indices) {
            val i = indices[k]
            xs[k] = pts[i].first.toDouble()
            ys[k] = pts[i].second.toDouble()
            orig[k] = i
        }
        val n = indices.size
        xs[n] = -10.0; ys[n] = -10.0
        xs[n + 1] = 10.0; ys[n + 1] = -10.0
        xs[n + 2] = 0.0; ys[n + 2] = 10.0

        data class Tri(val a: Int, val b: Int, val c: Int)

        fun inCircumcircle(t: Tri, px: Double, py: Double): Boolean {
            val ax = xs[t.a] - px; val ay = ys[t.a] - py
            val bx = xs[t.b] - px; val by = ys[t.b] - py
            val cx = xs[t.c] - px; val cy = ys[t.c] - py
            val det = (ax * ax + ay * ay) * (bx * cy - cx * by) -
                (bx * bx + by * by) * (ax * cy - cx * ay) +
                (cx * cx + cy * cy) * (ax * by - bx * ay)
            val orient = (xs[t.b] - xs[t.a]) * (ys[t.c] - ys[t.a]) - (ys[t.b] - ys[t.a]) * (xs[t.c] - xs[t.a])
            return if (orient > 0.0) det > 0.0 else det < 0.0
        }

        val tris = ArrayList<Tri>()
        tris.add(Tri(n, n + 1, n + 2))

        for (p in 0 until n) {
            val px = xs[p]; val py = ys[p]
            val bad = ArrayList<Tri>()
            for (t in tris) {
                if (inCircumcircle(t, px, py)) bad.add(t)
            }
            val edgeCounts = HashMap<Long, Int>()
            fun addEdge(u: Int, v: Int) {
                val lo = min(u, v).toLong()
                val hi = max(u, v).toLong()
                val key = (lo shl 20) or hi
                edgeCounts[key] = (edgeCounts[key] ?: 0) + 1
            }
            for (t in bad) {
                addEdge(t.a, t.b)
                addEdge(t.b, t.c)
                addEdge(t.c, t.a)
            }
            tris.removeAll(bad.toSet())
            for ((key, count) in edgeCounts) {
                if (count == 1) {
                    val u = (key shr 20).toInt()
                    val v = (key and 0xFFFFFL).toInt()
                    tris.add(Tri(u, v, p))
                }
            }
        }

        val maxEdgeSq = 0.29 * 0.29 // filter out long outer convex-hull bridges
        val out = ArrayList<Triple<Int, Int, Int>>(tris.size)
        for (t in tris) {
            if (t.a >= n || t.b >= n || t.c >= n) continue
            val d1 = (xs[t.a] - xs[t.b]) * (xs[t.a] - xs[t.b]) + (ys[t.a] - ys[t.b]) * (ys[t.a] - ys[t.b])
            val d2 = (xs[t.b] - xs[t.c]) * (xs[t.b] - xs[t.c]) + (ys[t.b] - ys[t.c]) * (ys[t.b] - ys[t.c])
            val d3 = (xs[t.c] - xs[t.a]) * (xs[t.c] - xs[t.a]) + (ys[t.c] - ys[t.a]) * (ys[t.c] - ys[t.a])
            if (d1 <= maxEdgeSq && d2 <= maxEdgeSq && d3 <= maxEdgeSq) {
                out.add(Triple(orig[t.a], orig[t.b], orig[t.c]))
            }
        }
        return out
    }

    fun build3dLandmarkViewerHtml(result: GnmLandmarkResult): String {
        val ptsJson = result.normalizedPoints.indices.joinToString(",") { i ->
            val (x, y, z) = result.normalizedPoints[i]
            val c = result.confidences.getOrElse(i) { 0.8f }
            val col = result.pointColors.getOrElse(i) { AndroidColor.rgb(52, 211, 153) }
            val r = (col shr 16) and 0xFF
            val g = (col shr 8) and 0xFF
            val b = col and 0xFF
            "[${"%.3f".format(java.util.Locale.US, x)},${"%.3f".format(java.util.Locale.US, y)},${"%.3f".format(java.util.Locale.US, z)},${"%.2f".format(java.util.Locale.US, c)},$r,$g,$b]"
        }
        val trisJson = result.triangles.joinToString(",") { (a, b, c) -> "[$a,$b,$c]" }
        return """
<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no" />
<style>
  * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
  html, body { margin:0; padding:0; width:100%; height:100%; background:#0a0a0d; color:#f4f4f5; font-family:system-ui,-apple-system,sans-serif; overflow:hidden; }
  .wrap { display:flex; flex-direction:column; width:100%; height:100%; padding:10px; gap:8px; }
  .top { display:flex; align-items:center; justify-content:space-between; gap:8px; }
  .title { font-size:14px; font-weight:600; }
  .badge { font-size:10.5px; padding:3px 8px; border-radius:99px; background:#102920; color:#34d399; border:1px solid #1f5c45; white-space:nowrap; }
  .modes { display:flex; gap:6px; background:#13161c; border:1px solid #232833; border-radius:12px; padding:4px; }
  .modes button { flex:1; border:none; background:transparent; color:#a1a1aa; border-radius:8px; padding:8px 6px; font-size:12px; font-weight:600; }
  .modes button.on { background:#222733; color:#34d399; box-shadow:inset 0 0 0 1px #1f5c45; }
  canvas { flex:1; width:100%; border-radius:14px; background:radial-gradient(circle at 50% 42%, #191e29 0%, #0b0d12 78%); border:1px solid #222630; touch-action:none; }
  .bar { display:flex; gap:6px; align-items:center; }
  .bar button { background:#181b22; color:#f4f4f5; border:1px solid #2b3140; border-radius:10px; padding:8px 10px; font-size:11.5px; font-weight:500; }
  .bar button.on { background:#102920; color:#34d399; border-color:#1f5c45; }
  input[type=range] { flex:1; min-width:70px; accent-color:#34d399; }
</style>
</head>
<body>
<div class="wrap">
  <div class="top">
    <div class="title">Rostro 3D · GNM v4 Lite</div>
    <div class="badge">${result.pointCount} pts · ${result.triangles.size} tri</div>
  </div>
  <div class="modes">
    <button id="mTex" class="on">Textura + 3D</button>
    <button id="mMesh">Solo modelo 3D</button>
    <button id="mPts">Solo puntos</button>
  </div>
  <canvas id="c"></canvas>
  <div class="bar">
    <button id="spin" class="on">Auto-giro</button>
    <button id="wire">Alambre</button>
    <button id="reset">Centrar</button>
    <input id="zoom" type="range" min="1.3" max="4.0" step="0.05" value="2.35" />
  </div>
</div>
<script>
const PTS = [$ptsJson];
const TRIS = [$trisJson];
const canvas = document.getElementById('c');
const ctx = canvas.getContext('2d');
let rx = -0.06, ry = 0.22, zoom = 2.35, autoSpin = true, showWire = false;
let mode = 'tex'; // 'tex' | 'mesh' | 'pts'
let dragging = false, lx = 0, ly = 0;

function resize() {
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const r = canvas.getBoundingClientRect();
  canvas.width = Math.max(1, r.width * dpr);
  canvas.height = Math.max(1, r.height * dpr);
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
}
window.addEventListener('resize', resize); resize();

canvas.addEventListener('pointerdown', e => { dragging = true; autoSpin = false; spinBtn.classList.remove('on'); lx = e.clientX; ly = e.clientY; });
window.addEventListener('pointerup', () => dragging = false);
window.addEventListener('pointermove', e => {
  if (!dragging) return;
  ry += (e.clientX - lx) * 0.008;
  rx = Math.max(-1.25, Math.min(1.25, rx + (e.clientY - ly) * 0.008));
  lx = e.clientX; ly = e.clientY;
});

const mTex = document.getElementById('mTex');
const mMesh = document.getElementById('mMesh');
const mPts = document.getElementById('mPts');
function setMode(m) {
  mode = m;
  mTex.classList.toggle('on', m === 'tex');
  mMesh.classList.toggle('on', m === 'mesh');
  mPts.classList.toggle('on', m === 'pts');
}
mTex.onclick = () => setMode('tex');
mMesh.onclick = () => setMode('mesh');
mPts.onclick = () => setMode('pts');

const spinBtn = document.getElementById('spin');
const wireBtn = document.getElementById('wire');
const resetBtn = document.getElementById('reset');
const zoomIn = document.getElementById('zoom');
spinBtn.onclick = () => { autoSpin = !autoSpin; spinBtn.classList.toggle('on', autoSpin); };
wireBtn.onclick = () => { showWire = !showWire; wireBtn.classList.toggle('on', showWire); };
resetBtn.onclick = () => { rx = -0.06; ry = 0.0; zoom = 2.35; zoomIn.value = zoom; };
zoomIn.oninput = () => zoom = parseFloat(zoomIn.value);

function transformPt(p, w, h) {
  const cy = Math.cos(ry), sy = Math.sin(ry);
  const cx = Math.cos(rx), sx = Math.sin(rx);
  let x = p[0] * cy + p[2] * sy;
  let z = -p[0] * sy + p[2] * cy;
  let y = p[1] * cx - z * sx;
  z = p[1] * sx + z * cx;
  const dist = zoom + 0.65;
  const s = (Math.min(w, h) * 0.94) / Math.max(0.5, dist - z);
  return { sx: w * 0.5 + x * s, sy: h * 0.5 - y * s, x: x, y: y, z: z, c: p[3], r: p[4], g: p[5], b: p[6] };
}

// Normalized directional light from upper front-left
const LX = -0.35, LY = 0.42, LZ = 0.84;

function draw() {
  const rect = canvas.getBoundingClientRect();
  const w = rect.width, h = rect.height;
  ctx.clearRect(0, 0, w, h);
  if (autoSpin) ry += 0.008;

  const tpts = new Array(PTS.length);
  for (let i = 0; i < PTS.length; i++) tpts[i] = transformPt(PTS[i], w, h);

  if (mode === 'pts') {
    const sorted = tpts.filter(p => p.c >= 0.38).sort((a, b) => a.z - b.z);
    for (let i = 0; i < sorted.length; i++) {
      const p = sorted[i];
      const t = Math.max(0, Math.min(1, (p.z + 0.8) / 1.6));
      const rad = 1.4 + t * 2.1;
      ctx.fillStyle = p.c >= 0.72
        ? 'rgba(' + Math.round(45 + t * 80) + ',' + Math.round(190 + t * 65) + ',' + Math.round(140 + t * 60) + ',' + (0.55 + t * 0.45).toFixed(2) + ')'
        : 'rgba(251,191,36,' + (0.45 + t * 0.45).toFixed(2) + ')';
      ctx.beginPath();
      ctx.arc(p.sx, p.sy, rad, 0, Math.PI * 2);
      ctx.fill();
    }
    requestAnimationFrame(draw);
    return;
  }

  // Build sortable triangle list with flat/Lambert shading
  const faces = new Array(TRIS.length);
  for (let i = 0; i < TRIS.length; i++) {
    const tri = TRIS[i];
    const a = tpts[tri[0]], b = tpts[tri[1]], c = tpts[tri[2]];
    const ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z;
    const vx = c.x - a.x, vy = c.y - a.y, vz = c.z - a.z;
    let nx = uy * vz - uz * vy;
    let ny = uz * vx - ux * vz;
    let nz = ux * vy - uy * vx;
    if (nz < 0) { nx = -nx; ny = -ny; nz = -nz; }
    const len = Math.hypot(nx, ny, nz) || 1;
    nx /= len; ny /= len; nz /= len;
    const diff = Math.max(0, nx * LX + ny * LY + nz * LZ);
    const shade = 0.42 + diff * 0.68;
    const depth = (a.z + b.z + c.z) / 3;
    faces[i] = { a, b, c, depth, shade };
  }
  faces.sort((p, q) => p.depth - q.depth);

  for (let i = 0; i < faces.length; i++) {
    const f = faces[i];
    const a = f.a, b = f.b, c = f.c;
    const s = f.shade;
    let cr, cg, cb;
    if (mode === 'tex') {
      cr = Math.min(255, Math.round(((a.r + b.r + c.r) / 3) * (0.58 + s * 0.50)));
      cg = Math.min(255, Math.round(((a.g + b.g + c.g) / 3) * (0.58 + s * 0.50)));
      cb = Math.min(255, Math.round(((a.b + b.b + c.b) / 3) * (0.58 + s * 0.50)));
    } else {
      cr = Math.min(255, Math.round(145 * s + 16));
      cg = Math.min(255, Math.round(170 * s + 22));
      cb = Math.min(255, Math.round(188 * s + 28));
    }
    ctx.fillStyle = 'rgb(' + cr + ',' + cg + ',' + cb + ')';
    ctx.beginPath();
    ctx.moveTo(a.sx, a.sy);
    ctx.lineTo(b.sx, b.sy);
    ctx.lineTo(c.sx, c.sy);
    ctx.closePath();
    ctx.fill();
    if (showWire) {
      ctx.strokeStyle = mode === 'tex' ? 'rgba(255,255,255,0.16)' : 'rgba(52,211,153,0.34)';
      ctx.lineWidth = 0.6;
      ctx.stroke();
    } else {
      // Hairline seam fill to prevent antialiasing cracks between triangles
      ctx.strokeStyle = ctx.fillStyle;
      ctx.lineWidth = 0.7;
      ctx.stroke();
    }
  }
  requestAnimationFrame(draw);
}
draw();
</script>
</body>
</html>
        """.trimIndent()
    }

    private fun extract2DProbMap(raw: Any?): Array<FloatArray> {
        if (raw == null) return emptyArray()
        return runCatching {
            var cur: Any? = raw
            while (cur is Array<*> && cur.firstOrNull() is Array<*> && (cur.firstOrNull() as Array<*>).firstOrNull() is Array<*>) {
                cur = cur.firstOrNull()
            }
            if (cur is Array<*> && cur.firstOrNull() is Array<*>) {
                cur = cur.firstOrNull()
            }
            @Suppress("UNCHECKED_CAST")
            (cur as? Array<FloatArray>) ?: emptyArray()
        }.getOrDefault(emptyArray())
    }
}

package com.mobilebot.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.mobilebot.agent.OcrExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

data class ImportedImageFiles(
    val pngFile: File,
    val ppmFile: File,
    val width: Int,
    val height: Int,
)

/**
 * Decodes PNG/JPEG/WEBP and binary P6 PPM images into Android [Bitmap]s, and prepares resized
 * dual `.png` + `.ppm` copies inside the workspace for local `img2img`, OCR, and multimodal VLM/API.
 */
object BitmapCodec {

    fun loadBitmap(file: File, maxSidePx: Int = 1280): Bitmap? {
        if (!file.isFile || file.length() <= 0L) return null
        if (file.extension.equals("ppm", ignoreCase = true)) {
            return decodeP6Ppm(file)
        }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxSidePx)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    fun importUriToWorkspaceImage(
        context: Context,
        uri: Uri,
        destDir: File,
        maxSidePx: Int = 512,
    ): ImportedImageFiles? {
        if (!destDir.exists()) destDir.mkdirs()
        // Two-pass bounds + inSampleSize decode so 12-50 MP phone camera photos never OOM 4 GB phones!
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxSidePx.coerceAtLeast(512))
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val maxDim = max(decoded.width, decoded.height).coerceAtLeast(1)
        val scale = if (maxDim > maxSidePx) maxSidePx.toFloat() / maxDim.toFloat() else 1f
        val dstW = (decoded.width * scale).roundToInt().coerceAtLeast(16)
        val dstH = (decoded.height * scale).roundToInt().coerceAtLeast(16)
        val resized = if (dstW != decoded.width || dstH != decoded.height) {
            Bitmap.createScaledBitmap(decoded, dstW, dstH, true)
        } else {
            decoded
        }

        val stamp = System.currentTimeMillis()
        val pngFile = File(destDir, "ref_$stamp.png")
        val ppmFile = File(destDir, "ref_$stamp.ppm")

        FileOutputStream(pngFile).use { out ->
            resized.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        writeBitmapAsP6Ppm(resized, ppmFile)
        if (resized !== decoded) decoded.recycle()
        return ImportedImageFiles(pngFile = pngFile, ppmFile = ppmFile, width = dstW, height = dstH)
    }

    private fun computeSampleSize(srcW: Int, srcH: Int, reqMaxSide: Int): Int {
        if (srcW <= 0 || srcH <= 0 || reqMaxSide <= 0) return 1
        var sample = 1
        val maxSide = max(srcW, srcH)
        while ((maxSide / sample) > reqMaxSide * 2) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    fun ensurePpmForImg2Img(sourceFile: File, scratchDir: File): File? {
        if (sourceFile.extension.equals("ppm", ignoreCase = true)) return sourceFile
        val bmp = loadBitmap(sourceFile) ?: return null
        if (!scratchDir.exists()) scratchDir.mkdirs()
        val outPpm = File(scratchDir, "${sourceFile.nameWithoutExtension}.ppm")
        writeBitmapAsP6Ppm(bmp, outPpm)
        bmp.recycle()
        return outPpm
    }

    fun writeBitmapAsP6Ppm(bitmap: Bitmap, outPpm: File) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val rgb = ByteArray(w * h * 3)
        for (i in pixels.indices) {
            val c = pixels[i]
            val o = i * 3
            rgb[o] = ((c shr 16) and 0xFF).toByte()
            rgb[o + 1] = ((c shr 8) and 0xFF).toByte()
            rgb[o + 2] = (c and 0xFF).toByte()
        }
        outPpm.parentFile?.mkdirs()
        outPpm.outputStream().buffered().use { out ->
            out.write("P6\n$w $h\n255\n".toByteArray(Charsets.US_ASCII))
            out.write(rgb)
        }
    }

    private fun decodeP6Ppm(file: File): Bitmap? {
        val raw = runCatching { file.readBytes() }.getOrNull() ?: return null
        var idx = 0
        fun skipWsAndComments() {
            while (idx < raw.size) {
                val c = raw[idx].toInt().toChar()
                if (c == '#') {
                    while (idx < raw.size && raw[idx].toInt().toChar() != '\n') idx++
                } else if (c.isWhitespace()) {
                    idx++
                } else {
                    break
                }
            }
        }
        fun nextToken(): String {
            skipWsAndComments()
            val sb = StringBuilder()
            while (idx < raw.size && !raw[idx].toInt().toChar().isWhitespace()) {
                sb.append(raw[idx].toInt().toChar())
                idx++
            }
            return sb.toString()
        }

        if (nextToken() != "P6") return null
        val w = nextToken().toIntOrNull() ?: return null
        val h = nextToken().toIntOrNull() ?: return null
        val maxVal = nextToken().toIntOrNull() ?: return null
        if (w <= 0 || h <= 0 || maxVal != 255 || idx >= raw.size) return null
        idx++
        val expected = w * h * 3
        if (idx + expected > raw.size) return null

        val pixels = IntArray(w * h)
        for (i in pixels.indices) {
            val o = idx + i * 3
            val r = raw[o].toInt() and 0xFF
            val g = raw[o + 1].toInt() and 0xFF
            val b = raw[o + 2].toInt() and 0xFF
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}

/**
 * Offline Android OCR + visual inspection analyzer powered by bundled ML Kit Latin Text Recognition
 * plus local pixel luminance/color telemetry.
 */
class AndroidVisionOcr(private val context: Context) : OcrExtractor {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun extractText(imageFile: File): Result<String> = withContext(Dispatchers.Default) {
        runCatching {
            val bitmap = BitmapCodec.loadBitmap(imageFile)
                ?: error("No se pudo decodificar la imagen ${imageFile.name}")
            val image = InputImage.fromBitmap(bitmap, 0)
            val text = awaitTaskText(image)
            bitmap.recycle()
            text.trim()
        }
    }

    private fun countFacesOffline(bmp: android.graphics.Bitmap): Int = runCatching {
        val scaledW = bmp.width.coerceAtMost(640).let { if (it % 2 == 0) it else it - 1 }.coerceAtLeast(2)
        val scaledH = (bmp.height * scaledW / bmp.width.coerceAtLeast(1)).coerceAtLeast(2)
        val rgb565 = android.graphics.Bitmap.createScaledBitmap(bmp, scaledW, scaledH, true)
            .copy(android.graphics.Bitmap.Config.RGB_565, false)
        val maxFaces = 8
        val faces = arrayOfNulls<android.media.FaceDetector.Face>(maxFaces)
        val found = android.media.FaceDetector(rgb565.width, rgb565.height, maxFaces).findFaces(rgb565, faces)
        rgb565.recycle()
        faces.take(found).count { (it?.confidence() ?: 0f) >= 0.45f }
    }.getOrDefault(0)

    suspend fun inspectImage(imageFile: File): String = withContext(Dispatchers.Default) {
        val bmp = BitmapCodec.loadBitmap(imageFile)
            ?: return@withContext "No se pudo abrir la imagen ${imageFile.name}"
        val w = bmp.width
        val h = bmp.height
        val faceCount = countFacesOffline(bmp)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var samples = 0
        val stepX = (w / 16).coerceAtLeast(1)
        val stepY = (h / 16).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val c = bmp.getPixel(x, y)
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
                samples++
                x += stepX
            }
            y += stepY
        }
        bmp.recycle()
        val avgR = if (samples > 0) rSum / samples else 0
        val avgG = if (samples > 0) gSum / samples else 0
        val avgB = if (samples > 0) bSum / samples else 0
        val labels = labelImage(imageFile)
        val ocr = extractText(imageFile).getOrNull().orEmpty()
        buildString {
            appendLine("Análisis visual local (Google ML Kit 100% offline):")
            if (faceCount > 0) {
                appendLine("- Personas/rostros detectados: $faceCount")
            }
            appendLine("• Archivo: ${imageFile.name} (${w}x${h}px)")
            if (labels.isNotEmpty()) {
                val topLabels = labels.take(6).joinToString(", ") { (name, conf) ->
                    "$name (${(conf * 100).roundToInt()}%)"
                }
                appendLine("• Elementos detectados: $topLabels")
            } else {
                appendLine("• Elementos detectados: sin etiquetas con alta confianza (prueba con SmolVLM o Gemma 3 Multimodal en Ajustes → Modelos).")
            }
            val lum = (0.299 * avgR + 0.587 * avgG + 0.114 * avgB).roundToInt()
            val lightLabel = when {
                lum < 70 -> "oscura / nocturna"
                lum > 185 -> "muy iluminada / clara"
                else -> "iluminación equilibrada"
            }
            appendLine("• Luz y tono: $lightLabel · RGB medio ($avgR, $avgG, $avgB)")
            if (ocr.isNotBlank()) {
                appendLine("• Texto OCR encontrado:")
                appendLine(ocr.take(800))
            } else {
                appendLine("• Texto OCR: sin texto legible detectado.")
            }
        }.trim()
    }

    suspend fun labelImage(imageFile: File): List<Pair<String, Float>> = withContext(Dispatchers.Default) {
        val bmp = BitmapCodec.loadBitmap(imageFile) ?: return@withContext emptyList()
        try {
            val image = InputImage.fromBitmap(bmp, 0)
            val labeler = ImageLabeling.getClient(
                ImageLabelerOptions.Builder()
                    .setConfidenceThreshold(0.55f)
                    .build()
            )
            suspendCancellableCoroutine { cont ->
                labeler.process(image)
                    .addOnSuccessListener { results ->
                        val mapped = results.sortedByDescending { it.confidence }
                            .map { it.text to it.confidence }
                        if (cont.isActive) cont.resume(mapped)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(emptyList())
                    }
            }
        } finally {
            bmp.recycle()
        }
    }

    private suspend fun awaitTaskText(image: InputImage): String =
        suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (cont.isActive) cont.resume(visionText.text)
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume("")
                }
        }
}

package com.mobilebot.agent

import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.HeavySlotType
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelSlotOrchestrator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.Deflater

data class EncodedImagePayload(
    val mimeType: String,
    val base64Data: String,
)

/**
 * Zero-dependency image payload encoder supporting PNG/JPEG/WEBP directly and binary P6 PPM -> PNG conversion.
 */
object ImagePayloadEncoder {

    fun encodeForMultimodalApi(file: File): EncodedImagePayload? {
        if (!file.isFile || file.length() <= 0L) return null
        val ext = file.extension.lowercase()
        return when (ext) {
            "png" -> EncodedImagePayload("image/png", Base64.getEncoder().encodeToString(file.readBytes()))
            "jpg", "jpeg" -> EncodedImagePayload("image/jpeg", Base64.getEncoder().encodeToString(file.readBytes()))
            "webp" -> EncodedImagePayload("image/webp", Base64.getEncoder().encodeToString(file.readBytes()))
            "ppm" -> {
                val pngBytes = ppmToPngBytes(file) ?: return null
                EncodedImagePayload("image/png", Base64.getEncoder().encodeToString(pngBytes))
            }
            else -> null
        }
    }

    fun writePpmAsPng(ppmFile: File, pngOut: File): Boolean {
        val bytes = ppmToPngBytes(ppmFile) ?: return false
        pngOut.parentFile?.mkdirs()
        pngOut.writeBytes(bytes)
        return true
    }

    fun ppmToPngBytes(ppmFile: File): ByteArray? {
        val raw = runCatching { ppmFile.readBytes() }.getOrNull() ?: return null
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
        if (w <= 0 || h <= 0 || maxVal != 255) return null
        if (idx >= raw.size) return null
        idx++ // Consume single whitespace separator before binary RGB bytes
        val expected = w * h * 3
        if (idx + expected > raw.size) return null

        return encodeRgb24ToPng(raw, idx, w, h)
    }

    fun encodeRgb24ToPng(rgb: ByteArray, offset: Int, width: Int, height: Int): ByteArray {
        val scanlines = ByteArray(height * (1 + width * 3))
        val rowBytes = width * 3
        for (y in 0 until height) {
            val dstRow = y * (1 + rowBytes)
            scanlines[dstRow] = 0 // Filter type 0 (None)
            System.arraycopy(rgb, offset + y * rowBytes, scanlines, dstRow + 1, rowBytes)
        }

        val compressed = ByteArrayOutputStream()
        val deflater = Deflater()
        deflater.setInput(scanlines)
        deflater.finish()
        val buf = ByteArray(4096)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            compressed.write(buf, 0, n)
        }
        deflater.end()

        val out = ByteArrayOutputStream()
        val dos = DataOutputStream(out)
        dos.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { h ->
                h.writeInt(width)
                h.writeInt(height)
                h.writeByte(8) // Bit depth
                h.writeByte(2) // Color type 2: Truecolor RGB
                h.writeByte(0) // Compression
                h.writeByte(0) // Filter
                h.writeByte(0) // Interlace
            }
        }.toByteArray()
        writePngChunk(dos, "IHDR", ihdr)
        writePngChunk(dos, "IDAT", compressed.toByteArray())
        writePngChunk(dos, "IEND", ByteArray(0))
        dos.flush()
        return out.toByteArray()
    }

    private fun writePngChunk(dos: DataOutputStream, type: String, data: ByteArray) {
        dos.writeInt(data.size)
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        dos.write(typeBytes)
        dos.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        dos.writeInt(crc.value.toInt())
    }
}

interface OcrExtractor {
    suspend fun extractText(imageFile: File): Result<String>
}

interface LocalDiffusionBridge {
    fun generateImage(
        spec: LocalModelSpec,
        prompt: String,
        negativePrompt: String,
        initImagePath: String?,
        outputFile: File,
        width: Int,
        height: Int,
        steps: Int,
        cfgScale: Float,
        strength: Float,
        seed: Long,
        onStep: (Int, Int) -> Unit,
    ): Boolean
}

data class ImageGenerationRequest(
    val prompt: String,
    val negativePrompt: String = "",
    val width: Int = 384,
    val height: Int = 384,
    val steps: Int = 4,
    val cfgScale: Float = 1.5f,
    val strength: Float = 0.65f,
    val seed: Long = 42L,
    val initImagePath: String? = null,
    val preferredModelId: String? = null,
    val preferRemoteApi: Boolean = false,
    val brainConfig: BotBrainConfig = BotBrainConfig(),
)

sealed interface ImageGenerationEvent {
    data class Progress(val step: Int, val totalSteps: Int, val status: String) : ImageGenerationEvent
    data class Completed(
        val outputFile: File,
        val backendUsed: String,
        val width: Int,
        val height: Int,
    ) : ImageGenerationEvent
    data class Failed(val error: Throwable) : ImageGenerationEvent
}

/**
 * Unified local + remote API image generator (`txt2img` and `img2img`) enforcing Single-Heavy-Slot
 * mutual exclusion on low-RAM phones while supporting optional OpenAI/xAI `/images/generations`.
 */
class HybridImageGenerator(
    private val localDiffusion: LocalDiffusionBridge,
    private val orchestrator: ModelSlotOrchestrator,
    private val profiler: DeviceProfiler,
    private val outputDir: File,
    private val httpClient: OkHttpClient = OkHttpClient(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    fun generate(request: ImageGenerationRequest): Flow<ImageGenerationEvent> = channelFlow {
        if (!outputDir.exists()) outputDir.mkdirs()

        val canUseApi = request.preferRemoteApi &&
            (request.brainConfig.apiKey.isNotBlank() || request.brainConfig.apiProvider == ApiProviderKind.OLLAMA_LAN)

        if (canUseApi) {
            send(ImageGenerationEvent.Progress(0, 1, "Generando vía API (${request.brainConfig.apiProvider.name})..."))
            val apiResult = runCatching { generateViaApi(request) }
            apiResult.fold(
                onSuccess = { outFile ->
                    send(ImageGenerationEvent.Completed(outFile, "api:${request.brainConfig.apiProvider.name}", request.width, request.height))
                },
                onFailure = { err -> send(ImageGenerationEvent.Failed(err)) },
            )
            return@channelFlow
        }

        val profile = profiler.snapshotProfile()
        val safeSize = request.width.coerceAtMost(profile.constraints.maxImageResolution)
        val safeHeight = request.height.coerceAtMost(profile.constraints.maxImageResolution)
        val spec = request.preferredModelId?.let { id ->
            ModelCatalog.defaultModels.firstOrNull { it.id == id }
        } ?: ModelCatalog.recommendedDiffusionModel(profile.constraints.tier)

        send(ImageGenerationEvent.Progress(0, request.steps, "Liberando LLM y reservando slot ${spec.displayName}..."))

        val outCandidate = File(outputDir, "studio_${System.currentTimeMillis()}.png")
        val slotRes = orchestrator.withSlot(HeavySlotType.IMAGE_DIFFUSION, spec) {
            localDiffusion.generateImage(
                spec = spec,
                prompt = request.prompt,
                negativePrompt = request.negativePrompt,
                initImagePath = request.initImagePath,
                outputFile = outCandidate,
                width = safeSize,
                height = safeHeight,
                steps = request.steps,
                cfgScale = request.cfgScale,
                strength = request.strength,
                seed = request.seed,
            ) { s, total ->
                trySend(ImageGenerationEvent.Progress(s, total, "Paso $s/$total (${safeSize}x$safeHeight, VAE tiling)"))
            }
        }

        slotRes.fold(
            onSuccess = { ok ->
                if (!ok) {
                    outCandidate.delete()
                    send(
                        ImageGenerationEvent.Failed(
                            IllegalStateException(
                                "Falta descargar el modelo real ${spec.displayName} (${spec.diskSizeMb} MB) en Modelos o activar API Remota."
                            )
                        )
                    )
                } else {
                    val isAlreadyPng = outCandidate.isFile && outCandidate.length() > 8L &&
                        outCandidate.inputStream().use { ins ->
                            val hdr = ByteArray(4)
                            ins.read(hdr) == 4 && hdr[0] == 0x89.toByte() && hdr[1] == 'P'.code.toByte()
                        }
                    val finalFile = if (isAlreadyPng) {
                        outCandidate
                    } else {
                        val tmpPpm = File(outputDir, "${outCandidate.nameWithoutExtension}.ppm")
                        outCandidate.renameTo(tmpPpm)
                        val converted = File(outputDir, "${outCandidate.nameWithoutExtension}.png")
                        if (ImagePayloadEncoder.writePpmAsPng(tmpPpm, converted)) {
                            tmpPpm.delete()
                            converted
                        } else {
                            tmpPpm
                        }
                    }
                    send(ImageGenerationEvent.Completed(finalFile, "local:${spec.id}", safeSize, safeHeight))
                }
            },
            onFailure = { err -> send(ImageGenerationEvent.Failed(err)) },
        )
    }.flowOn(Dispatchers.Default)

    private fun generateViaApi(request: ImageGenerationRequest): File {
        val baseUrl = request.brainConfig.apiBaseUrl.trimEnd('/')
        val bodyObj = buildJsonObject {
            put("model", if (request.brainConfig.apiProvider == ApiProviderKind.XAI_GROK) "grok-2-image" else "gpt-image-1")
            put("prompt", request.prompt)
            put("n", 1)
            put("response_format", "b64_json")
        }
        val req = Request.Builder()
            .url("$baseUrl/images/generations")
            .apply {
                if (request.brainConfig.apiKey.isNotBlank()) {
                    header("Authorization", "Bearer ${request.brainConfig.apiKey}")
                }
            }
            .post(bodyObj.toString().toRequestBody(jsonMedia))
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            check(resp.isSuccessful) { "Image API HTTP ${resp.code}: $raw" }
            val root = json.parseToJsonElement(raw).jsonObject
            val item = root["data"]!!.jsonArray[0].jsonObject
            val b64 = item["b64_json"]?.jsonPrimitive?.content
            val outFile = File(outputDir, "api_${System.currentTimeMillis()}.png")
            if (!b64.isNullOrBlank()) {
                outFile.writeBytes(Base64.getDecoder().decode(b64))
                return outFile
            }
            val url = item["url"]?.jsonPrimitive?.content ?: error("La respuesta de API no incluyó b64_json ni url")
            httpClient.newCall(Request.Builder().url(url).build()).execute().use { dl ->
                check(dl.isSuccessful) { "Error descargando imagen generada: HTTP ${dl.code}" }
                outFile.writeBytes(dl.body?.bytes() ?: error("Cuerpo vacío"))
            }
            return outFile
        }
    }
}

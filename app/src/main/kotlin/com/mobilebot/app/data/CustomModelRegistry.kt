package com.mobilebot.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.mobilebot.runtime.DeviceTier
import com.mobilebot.runtime.HeavySlotType
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.ModelCatalog
import com.mobilebot.runtime.ModelModality
import com.mobilebot.security.NetworkSafetyGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * Persists user-imported custom GGUF models (from local device storage OR direct HTTPS HuggingFace URLs)
 * in SQLite `kv_settings` and streams large GGUF files in 64 KB chunks so 4–8 GB phones never OOM.
 */
class CustomModelRegistry(
    private val db: MobileBotSqliteStores,
    private val modelsDir: File,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _customModels = MutableStateFlow<List<LocalModelSpec>>(loadPersisted())
    val customModels: StateFlow<List<LocalModelSpec>> = _customModels.asStateFlow()

    fun allModels(): List<LocalModelSpec> = ModelCatalog.defaultModels + _customModels.value

    fun findById(modelId: String): LocalModelSpec? = allModels().firstOrNull { it.id == modelId }

    private fun loadPersisted(): List<LocalModelSpec> {
        val raw = db.getSetting(KEY_CUSTOM_MODELS, "")
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<LocalModelSpec>>(raw) }.getOrDefault(emptyList())
    }

    private fun persist(list: List<LocalModelSpec>) {
        _customModels.value = list
        db.setSetting(KEY_CUSTOM_MODELS, json.encodeToString(list))
    }

    /**
     * Streams a local `.gguf` file from a content URI in 64 KB chunks directly to `modelsDir`,
     * verifying the 4-byte `GGUF` magic header before committing atomically.
     */
    suspend fun importLocalGgufUri(
        context: Context,
        uri: Uri,
        customDisplayName: String = "",
        onProgress: (copiedMb: Long, totalMb: Long) -> Unit = { _, _ -> },
    ): Result<LocalModelSpec> = withContext(Dispatchers.IO) {
        runCatching {
            if (!modelsDir.exists()) modelsDir.mkdirs()
            val (origName, declaredBytes) = queryUriNameAndSize(context, uri)
            val baseName = customDisplayName.trim().ifBlank {
                origName.removeSuffix(".gguf").removeSuffix(".GGUF").ifBlank { "modelo_local" }
            }
            val safeSlug = baseName.lowercase()
                .replace(Regex("[^a-z0-9_-]+"), "-")
                .trim('-', '_')
                .take(36)
                .ifBlank { "custom" }
            val modelId = "custom-$safeSlug-${System.currentTimeMillis() % 10_000}"

            val partFile = File(modelsDir, "$modelId.bin.part")
            val finalFile = File(modelsDir, "$modelId.bin")
            val buffer = ByteArray(64 * 1024) // 64 KB constant RAM footprint
            var totalBytes = 0L
            var headerChecked = false

            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(partFile).use { output ->
                        var lastReportedMb = -1L
                        val totalMb = (declaredBytes / (1024L * 1024L)).coerceAtLeast(1L)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (!headerChecked) {
                                headerChecked = true
                                require(
                                    read >= 4 &&
                                        buffer[0] == 'G'.code.toByte() &&
                                        buffer[1] == 'G'.code.toByte() &&
                                        buffer[2] == 'U'.code.toByte() &&
                                        buffer[3] == 'F'.code.toByte()
                                ) {
                                    "El archivo seleccionado no es un modelo GGUF válido (falta cabecera GGUF)."
                                }
                            }
                            output.write(buffer, 0, read)
                            totalBytes += read
                            val copiedMb = totalBytes / (1024L * 1024L)
                            if (copiedMb != lastReportedMb) {
                                lastReportedMb = copiedMb
                                onProgress(copiedMb, totalMb)
                            }
                        }
                        output.flush()
                    }
                } ?: error("No se pudo abrir el archivo seleccionado.")

                require(headerChecked && totalBytes >= 1024L) {
                    "Archivo vacío o demasiado pequeño para ser un modelo GGUF."
                }
                if (finalFile.exists()) finalFile.delete()
                check(partFile.renameTo(finalFile)) { "No se pudo finalizar el guardado del archivo GGUF." }
            } catch (err: Throwable) {
                partFile.delete()
                throw err
            }

            val sizeMb = (totalBytes / (1024L * 1024L)).coerceAtLeast(1L)
            val quant = detectQuantization(origName)
            val estimatedRamMb = (sizeMb * 1.45 + 320.0).toLong().coerceAtLeast(450L)
            val minTier = when {
                estimatedRamMb <= 1400L -> DeviceTier.TIER_ULTRA_LITE
                estimatedRamMb <= 2600L -> DeviceTier.TIER_BALANCED
                else -> DeviceTier.TIER_PERFORMANCE
            }
            val spec = LocalModelSpec(
                id = modelId,
                displayName = "$baseName (GGUF propio)",
                modality = ModelModality.TEXT_LLM,
                slotType = HeavySlotType.TEXT_LLM,
                quantization = quant,
                diskSizeMb = sizeMb,
                estimatedPeakRamMb = estimatedRamMb,
                minTier = minTier,
                supportsToolCalling = true,
                downloadUrl = "local://${finalFile.name}",
                notes = "Importado desde tu teléfono ($origName · $sizeMb MB). Corre 100% offline con llama.cpp.",
                bestForTasks = listOf("Modelo propio", "100% offline"),
            )
            persist(listOf(spec) + _customModels.value.filterNot { it.id == spec.id })
            spec
        }
    }

    /**
     * Registers a user-provided direct HTTPS `.gguf` URL (e.g. from Hugging Face) after strict
     * anti-SSRF / HTTPS validation via [NetworkSafetyGuard].
     */
    fun registerCustomGgufUrl(
        rawUrl: String,
        customDisplayName: String = "",
        estimatedSizeMb: Long = 600L,
    ): Result<LocalModelSpec> = runCatching {
        val cleanUrl = rawUrl.trim()
        val uri = NetworkSafetyGuard.validateUrl(
            rawUrl = cleanUrl,
            allowHttp = false,
            allowPrivateLan = false,
            allowLoopback = false,
        ).getOrThrow()

        val path = uri.path.orEmpty()
        require(path.lowercase().contains(".gguf")) {
            "El enlace debe apuntar directamente a un archivo .gguf (ej: https://huggingface.co/.../resolve/main/modelo.gguf)."
        }

        val fileName = path.substringAfterLast('/').ifBlank { "modelo_gguf" }
        val baseName = customDisplayName.trim().ifBlank {
            fileName.removeSuffix(".gguf").removeSuffix(".GGUF").take(42)
        }
        val safeSlug = baseName.lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-', '_')
            .take(36)
            .ifBlank { "hf-gguf" }
        val modelId = "custom-$safeSlug-${System.currentTimeMillis() % 10_000}"
        val sizeMb = estimatedSizeMb.coerceIn(50L, 12_000L)
        val estRam = (sizeMb * 1.45 + 320.0).toLong()
        val quant = detectQuantization(fileName)

        val spec = LocalModelSpec(
            id = modelId,
            displayName = "$baseName (Enlace GGUF)",
            modality = ModelModality.TEXT_LLM,
            slotType = HeavySlotType.TEXT_LLM,
            quantization = quant,
            diskSizeMb = sizeMb,
            estimatedPeakRamMb = estRam,
            minTier = if (estRam <= 1400L) DeviceTier.TIER_ULTRA_LITE else DeviceTier.TIER_BALANCED,
            supportsToolCalling = true,
            downloadUrl = cleanUrl,
            notes = "Modelo GGUF añadido por enlace seguro HTTPS (${uri.host}).",
            bestForTasks = listOf("Modelo propio", "Hugging Face"),
        )
        persist(listOf(spec) + _customModels.value.filterNot { it.id == spec.id })
        spec
    }

    fun removeCustomModel(modelId: String) {
        if (!modelId.startsWith("custom-")) return
        File(modelsDir, "$modelId.bin").delete()
        File(modelsDir, "$modelId.bin.part").delete()
        persist(_customModels.value.filterNot { it.id == modelId })
    }

    private fun queryUriNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "modelo.gguf"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    private fun detectQuantization(fileName: String): String {
        val rx = Regex("(?i)(IQ[1-4]_[A-Z0-9]+|Q[2-8]_[0-9A-Z_]+|F16|BF16)")
        return rx.find(fileName)?.value?.uppercase() ?: "GGUF"
    }

    companion object {
        private const val KEY_CUSTOM_MODELS = "custom_gguf_models_json"
    }
}

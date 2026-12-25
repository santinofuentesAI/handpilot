package com.mobilebot.app.nativebridge

import com.mobilebot.agent.LocalDiffusionBridge
import com.mobilebot.agent.LocalLlamaBridge
import com.mobilebot.agent.LocalVisionBridge
import com.mobilebot.agent.StarterLocalAssistant
import com.mobilebot.llama.NativeLlamaEngine
import com.mobilebot.runtime.HeavySlotType
import com.mobilebot.runtime.LocalModelSpec
import com.mobilebot.runtime.NativeModelHandle
import com.mobilebot.runtime.NativeModelLoader
import com.mobilebot.runtime.ResilientModelDownloader
import com.mobilebot.runtime.RuntimeConstraints
import java.io.File

data class VadFrameStats(
    val rms: Float,
    val zeroCrossingRate: Float,
    val speechDetected: Boolean,
    val noiseFloor: Float,
)

/**
 * Invoked directly from C++ (`jni_bridge.cpp`) on each denoising step.
 */
fun interface DiffusionStepCallback {
    fun onStep(step: Int, total: Int)
}

/**
 * JNI gateway to `libmobilebot_engines.so` (`native-engines/src/jni_bridge.cpp`).
 * Coordinates native C++20 LLM, Multimodal VLM, Tiled Diffusion (`txt2img` & `img2img`),
 * and Audio VAD / Sherpa-ONNX STT + TTS inside [NativeModelLoader].
 */
class NativeEngineBridge(
    private val modelsDir: File,
    private val snapshotsDir: File,
) : NativeModelLoader, LocalDiffusionBridge {

    companion object {
        private const val TAG = "NativeEngineBridge"

        private fun supportsArm64DotprodFp16(): Boolean {
            if (!android.os.Build.SUPPORTED_ABIS.firstOrNull().equals("arm64-v8a", ignoreCase = true)) {
                return false
            }
            return runCatching {
                val cpuInfo = File("/proc/cpuinfo").readText().lowercase()
                val hasDotprod = Regex("\\basimddp\\b").containsMatchIn(cpuInfo)
                val hasFp16 = Regex("\\bfphp\\b").containsMatchIn(cpuInfo) &&
                    Regex("\\basimdhp\\b").containsMatchIn(cpuInfo)
                hasDotprod && hasFp16
            }.getOrDefault(false)
        }

        init {
            val loadedFast = if (supportsArm64DotprodFp16()) {
                runCatching {
                    System.loadLibrary("mobilebot_engines_v82")
                    android.util.Log.i(TAG, "Loaded ARMv8.2-A dotprod+fp16 diffusion/audio engine (mobilebot_engines_v82)")
                    true
                }.getOrDefault(false)
            } else {
                false
            }
            if (!loadedFast) {
                System.loadLibrary("mobilebot_engines")
                android.util.Log.i(TAG, "Loaded universal baseline diffusion/audio engine (mobilebot_engines)")
            }
        }
    }

    private var hostPtr: Long = nativeCreateHost()
    private val llamaEngine = NativeLlamaEngine()
    @Volatile
    private var lastInferenceThreads: Int = 4
    @Volatile
    private var lastLocalDiffusionError: String? = null

    val isRealLlamaAvailable: Boolean get() = llamaEngine.isAvailable

    fun cancelLlmGeneration() {
        llamaEngine.cancel()
    }

    fun cancelDiffusion() {
        if (hostPtr != 0L) nativeCancelDiffusion(hostPtr)
    }

    override fun lastDiffusionError(): String? {
        val local = lastLocalDiffusionError?.takeIf { it.isNotBlank() }
        if (local != null) return local
        return if (hostPtr != 0L) nativeGetLastDiffusionError(hostPtr).takeIf { it.isNotBlank() } else null
    }

    private external fun nativeCreateHost(): Long
    private external fun nativeDestroyHost(ptr: Long)
    private external fun nativeLoadLlm(ptr: Long, modelPath: String, ctxTokens: Int, threads: Int): Boolean
    private external fun nativeUnloadLlm(ptr: Long)
    private external fun nativeSaveSnapshot(ptr: Long, path: String): Boolean
    private external fun nativeGenerateLlm(ptr: Long, prompt: String, gbnf: String, maxTokens: Int, temp: Float): String

    private external fun nativeLoadVlm(ptr: Long, modelPath: String, mmprojPath: String, ctxTokens: Int, threads: Int): Boolean
    private external fun nativeUnloadVlm(ptr: Long)
    private external fun nativeGenerateVlm(ptr: Long, prompt: String, imagePath: String, maxTokens: Int, temp: Float): String

    private external fun nativeRunDiffusion(
        ptr: Long,
        modelPath: String,
        prompt: String,
        negativePrompt: String,
        initImagePath: String,
        outPath: String,
        width: Int,
        height: Int,
        steps: Int,
        cfgScale: Float,
        strength: Float,
        seed: Long,
        threads: Int,
        stepCallback: DiffusionStepCallback?,
    ): Boolean
    private external fun nativeCancelDiffusion(ptr: Long)
    private external fun nativeGetLastDiffusionError(ptr: Long): String

    private external fun nativeComputeVadRms(ptr: Long, pcm16: ShortArray, threshold: Float): Float
    private external fun nativeAnalyzeVadFrame(ptr: Long, pcm16: ShortArray, threshold: Float): FloatArray
    private external fun nativeWriteWavPcm16(outPath: String, pcm16: ShortArray, sampleRateHz: Int): Boolean
    private external fun nativeInitAudioPipeline(ptr: Long, sttDir: String, ttsDir: String, vadPath: String): Boolean
    private external fun nativeTranscribePcm16(ptr: Long, pcm16: ShortArray, sampleRateHz: Int): String
    private external fun nativeSynthesizeTtsWav(ptr: Long, text: String, outWavPath: String, speed: Float): Boolean

    override suspend fun load(spec: LocalModelSpec, constraints: RuntimeConstraints): NativeModelHandle {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        if (!snapshotsDir.exists()) snapshotsDir.mkdirs()
        lastInferenceThreads = constraints.inferenceThreads.coerceIn(1, 8)
        val installed = ResilientModelDownloader.resolveInstalledPath(modelsDir, spec)
            ?: File(modelsDir, "${spec.id}.bin")
        val companion = ResilientModelDownloader.resolveCompanionPath(modelsDir, spec)

        return when (spec.slotType) {
            HeavySlotType.TEXT_LLM -> {
                val useRealGguf = !spec.isBundledStarter &&
                    installed.isFile &&
                    installed.length() > 1024L &&
                    installed.extension != "starter" &&
                    llamaEngine.isAvailable
                val snapFile = File(snapshotsDir, "${spec.id}.kv")
                val snapMetaFile = File(snapshotsDir, "${spec.id}.kv.meta")
                val expectedMeta = "${installed.length()}:${constraints.defaultContextTokens}"
                val loadedRealLlama = if (useRealGguf) {
                    val ok = llamaEngine.loadModel(
                        modelPath = installed.absolutePath,
                        ctxTokens = constraints.defaultContextTokens,
                        threads = constraints.inferenceThreads,
                    )
                    if (ok && snapFile.isFile && snapFile.length() > 1024L && snapMetaFile.isFile) {
                        val savedMeta = runCatching { snapMetaFile.readText().trim() }.getOrDefault("")
                        if (savedMeta == expectedMeta) {
                            val restored = runCatching { llamaEngine.restoreSnapshot(snapFile.absolutePath) }.getOrDefault(false)
                            if (!restored) {
                                runCatching { snapFile.delete() }
                                runCatching { snapMetaFile.delete() }
                            }
                        } else {
                            // Model file or context size changed: discard stale KV snapshot safely
                            runCatching { snapFile.delete() }
                            runCatching { snapMetaFile.delete() }
                        }
                    }
                    ok
                } else {
                    false
                }
                object : LocalLlamaBridge {
                    override val modelId = spec.id
                    override val slotType = spec.slotType
                    override val estimatedRamMb = spec.estimatedPeakRamMb

                    override suspend fun saveSnapshotIfSupported(): Boolean {
                        if (!loadedRealLlama) return false
                        return runCatching {
                            val tmpSnap = File(snapshotsDir, "${spec.id}.kv.tmp")
                            val saved = llamaEngine.saveSnapshot(tmpSnap.absolutePath)
                            if (saved && tmpSnap.isFile && tmpSnap.length() > 1024L) {
                                if (snapFile.exists()) snapFile.delete()
                                val moved = tmpSnap.renameTo(snapFile)
                                if (moved) {
                                    snapMetaFile.writeText(expectedMeta)
                                    true
                                } else {
                                    tmpSnap.delete()
                                    false
                                }
                            } else {
                                runCatching { tmpSnap.delete() }
                                false
                            }
                        }.getOrDefault(false)
                    }

                    override suspend fun unload() {
                        if (loadedRealLlama) llamaEngine.unloadModel()
                    }

                    override fun generateTokens(
                        prompt: String,
                        gbnfGrammar: String?,
                        maxTokens: Int,
                        temperature: Float,
                        onToken: (String) -> Unit,
                    ): String {
                        if (loadedRealLlama) {
                            val raw = llamaEngine.generate(
                                prompt = prompt,
                                gbnfGrammar = "",
                                maxTokens = maxTokens,
                                temperature = temperature,
                                onToken = onToken,
                            )
                            val cleaned = stripReasoningTags(raw).ifBlank { raw.trim() }
                            if (cleaned.isNotBlank()) return cleaned
                        }
                        val fallback = StarterLocalAssistant.generateReply(prompt)
                        onToken(fallback)
                        return fallback
                    }
                }
            }

            HeavySlotType.VISION_VLM -> {
                val useRealVlm = !spec.isBundledStarter && installed.isFile && installed.extension != "starter"
                val loaded = if (useRealVlm) {
                    nativeLoadVlm(
                        hostPtr,
                        installed.absolutePath,
                        companion?.absolutePath.orEmpty(),
                        constraints.defaultContextTokens,
                        constraints.inferenceThreads,
                    )
                } else {
                    false
                }
                object : LocalVisionBridge {
                    override val modelId = spec.id
                    override val slotType = spec.slotType
                    override val estimatedRamMb = spec.estimatedPeakRamMb
                    override suspend fun saveSnapshotIfSupported(): Boolean = false
                    override suspend fun unload() {
                        if (loaded) nativeUnloadVlm(hostPtr)
                    }

                    override fun describeImage(prompt: String, imagePath: String, maxTokens: Int, temperature: Float): String {
                        return if (loaded) {
                            nativeGenerateVlm(hostPtr, prompt, imagePath, maxTokens, temperature)
                        } else {
                            "Análisis visual offline (ML Kit OCR Preinstalado):\n$prompt"
                        }
                    }
                }
            }

            HeavySlotType.IMAGE_DIFFUSION -> object : NativeModelHandle {
                override val modelId = spec.id
                override val slotType = spec.slotType
                override val estimatedRamMb = spec.estimatedPeakRamMb
                override suspend fun saveSnapshotIfSupported(): Boolean = false
                override suspend fun unload() {}
            }

            HeavySlotType.AUDIO_PIPELINE, HeavySlotType.NONE -> object : NativeModelHandle {
                override val modelId = spec.id
                override val slotType = spec.slotType
                override val estimatedRamMb = spec.estimatedPeakRamMb
                override suspend fun saveSnapshotIfSupported(): Boolean = false
                override suspend fun unload() {}
            }
        }
    }

    override fun generateImage(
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
    ): Boolean {
        outputFile.parentFile?.mkdirs()
        lastLocalDiffusionError = null
        val modelFile = ResilientModelDownloader.resolveInstalledPath(modelsDir, spec)
        if (modelFile == null || !modelFile.isFile || modelFile.length() < 1024L || modelFile.extension == "starter") {
            lastLocalDiffusionError = "Falta descargar el modelo real ${spec.displayName} (${spec.diskSizeMb} MB) en Modelos."
            return false
        }
        // Enforce strict Single-Heavy-Slot anti-OOM rule: free llama.cpp RAM before allocating sd.cpp
        llamaEngine.unloadModel()
        val callback = DiffusionStepCallback { s, total -> onStep(s, total) }
        return nativeRunDiffusion(
            ptr = hostPtr,
            modelPath = modelFile.absolutePath,
            prompt = prompt,
            negativePrompt = negativePrompt,
            initImagePath = initImagePath.orEmpty(),
            outPath = outputFile.absolutePath,
            width = width,
            height = height,
            steps = steps,
            cfgScale = cfgScale,
            strength = strength,
            seed = seed,
            threads = lastInferenceThreads,
            stepCallback = callback,
        )
    }

    private fun stripReasoningTags(text: String): String {
        val noClosed = text.replace(Regex("(?s)<think>.*?</think>"), "")
        val idxOpen = noClosed.indexOf("<think>")
        return (if (idxOpen >= 0) noClosed.substring(0, idxOpen) else noClosed).trim()
    }

    fun generateLocalImage(
        spec: LocalModelSpec,
        prompt: String,
        outputFile: File,
        width: Int,
        height: Int,
        steps: Int,
    ): Boolean = generateImage(
        spec = spec,
        prompt = prompt,
        negativePrompt = "",
        initImagePath = null,
        outputFile = outputFile,
        width = width,
        height = height,
        steps = steps,
        cfgScale = 1.5f,
        strength = 0.65f,
        seed = 42L,
    ) { _, _ -> }

    fun computeVadEnergy(pcm16: ShortArray, threshold: Float = 0.025f): Float =
        nativeComputeVadRms(hostPtr, pcm16, threshold)

    fun analyzeVadFrame(pcm16: ShortArray, threshold: Float = 0.022f): VadFrameStats {
        val raw = nativeAnalyzeVadFrame(hostPtr, pcm16, threshold)
        return VadFrameStats(
            rms = raw.getOrElse(0) { 0f },
            zeroCrossingRate = raw.getOrElse(1) { 0f },
            speechDetected = raw.getOrElse(2) { 0f } >= 0.5f,
            noiseFloor = raw.getOrElse(3) { 0.01f },
        )
    }

    fun writeWavPcm16(outFile: File, pcm16: ShortArray, sampleRateHz: Int = 16000): Boolean {
        outFile.parentFile?.mkdirs()
        return nativeWriteWavPcm16(outFile.absolutePath, pcm16, sampleRateHz)
    }

    fun initAudioPipeline(sttDir: File?, ttsDir: File?, vadFile: File?): Boolean =
        nativeInitAudioPipeline(
            hostPtr,
            sttDir?.absolutePath.orEmpty(),
            ttsDir?.absolutePath.orEmpty(),
            vadFile?.absolutePath.orEmpty(),
        )

    fun transcribePcm16(pcm16: ShortArray, sampleRateHz: Int = 16000): String =
        nativeTranscribePcm16(hostPtr, pcm16, sampleRateHz)

    fun synthesizeTtsWav(text: String, outWav: File, speed: Float = 1.0f): Boolean {
        outWav.parentFile?.mkdirs()
        return nativeSynthesizeTtsWav(hostPtr, text, outWav.absolutePath, speed)
    }

    fun destroy() {
        llamaEngine.destroy()
        if (hostPtr != 0L) {
            nativeDestroyHost(hostPtr)
            hostPtr = 0L
        }
    }
}

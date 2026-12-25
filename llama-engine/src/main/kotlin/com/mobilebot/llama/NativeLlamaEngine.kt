package com.mobilebot.llama

import android.os.Build
import android.util.Log
import java.io.File

fun interface LlamaTokenCallback {
    fun onToken(piece: String)
}

data class LlamaRunMetrics(
    val ttftMs: Double = 0.0,
    val tokensPerSec: Double = 0.0,
    val cachedPrefixTokens: Int = 0,
)

/**
 * Isolated JNI wrapper around upstream `llama.cpp` (`libmobilebot_llama.so`).
 * All static ggml/llama symbols are hidden with `-Wl,--exclude-libs,ALL` so this module
 * coexists cleanly alongside `stable-diffusion.cpp` inside the same Android process.
 */
class NativeLlamaEngine {

    private var hostPtr: Long = if (libraryLoaded) nativeCreate() else 0L

    val isAvailable: Boolean get() = libraryLoaded && hostPtr != 0L

    fun loadModel(modelPath: String, ctxTokens: Int, threads: Int): Boolean {
        if (!isAvailable) return false
        return nativeLoadModel(hostPtr, modelPath, ctxTokens, threads)
    }

    fun unloadModel() {
        if (isAvailable) nativeUnloadModel(hostPtr)
    }

    fun saveSnapshot(path: String): Boolean {
        if (!isAvailable) return false
        return nativeSaveSnapshot(hostPtr, path)
    }

    fun restoreSnapshot(path: String): Boolean {
        if (!isAvailable) return false
        return nativeRestoreSnapshot(hostPtr, path)
    }

    fun getLastMetrics(): LlamaRunMetrics {
        if (!isAvailable) return LlamaRunMetrics()
        val raw = nativeGetLastMetrics(hostPtr) ?: return LlamaRunMetrics()
        if (raw.size < 3) return LlamaRunMetrics()
        return LlamaRunMetrics(
            ttftMs = raw[0],
            tokensPerSec = raw[1],
            cachedPrefixTokens = raw[2].toInt().coerceAtLeast(0),
        )
    }

    fun cancel() {
        if (isAvailable) nativeCancel(hostPtr)
    }

    fun generate(
        prompt: String,
        gbnfGrammar: String = "",
        maxTokens: Int = 512,
        temperature: Float = 0.35f,
        onToken: ((String) -> Unit)? = null,
    ): String {
        if (!isAvailable) return ""
        val cb = onToken?.let { fn -> LlamaTokenCallback { piece -> fn(piece) } }
        return nativeGenerate(hostPtr, prompt, gbnfGrammar, maxTokens, temperature, cb)
    }

    fun destroy() {
        if (hostPtr != 0L) {
            nativeDestroy(hostPtr)
            hostPtr = 0L
        }
    }

    private external fun nativeCreate(): Long
    private external fun nativeDestroy(ptr: Long)
    private external fun nativeLoadModel(ptr: Long, modelPath: String, ctxTokens: Int, threads: Int): Boolean
    private external fun nativeUnloadModel(ptr: Long)
    private external fun nativeSaveSnapshot(ptr: Long, path: String): Boolean
    private external fun nativeRestoreSnapshot(ptr: Long, path: String): Boolean
    private external fun nativeGetLastMetrics(ptr: Long): DoubleArray?
    private external fun nativeCancel(ptr: Long)
    private external fun nativeGenerate(
        ptr: Long,
        prompt: String,
        gbnfGrammar: String,
        maxTokens: Int,
        temperature: Float,
        tokenCallback: LlamaTokenCallback?,
    ): String

    companion object {
        private const val TAG = "NativeLlamaEngine"

        private fun supportsArm64DotprodFp16(): Boolean {
            if (!Build.SUPPORTED_ABIS.firstOrNull().equals("arm64-v8a", ignoreCase = true)) {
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

        private val libraryLoaded: Boolean = run {
            if (supportsArm64DotprodFp16()) {
                val fastLoaded = runCatching {
                    System.loadLibrary("mobilebot_llama_v82")
                    Log.i(TAG, "Loaded ARMv8.2-A dotprod+fp16 llama backend (mobilebot_llama_v82)")
                    true
                }.getOrDefault(false)
                if (fastLoaded) return@run true
            }
            runCatching {
                System.loadLibrary("mobilebot_llama")
                Log.i(TAG, "Loaded universal baseline llama backend (mobilebot_llama)")
                true
            }.getOrDefault(false)
        }
    }
}

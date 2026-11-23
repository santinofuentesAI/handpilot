package com.mobilebot.llama

fun interface LlamaTokenCallback {
    fun onToken(piece: String)
}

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
        private val libraryLoaded: Boolean = runCatching {
            System.loadLibrary("mobilebot_llama")
            true
        }.getOrDefault(false)
    }
}

package com.mobilebot.sa3

import java.io.File

object Sa3MusicBridge {
    private val loaded: Boolean = runCatching {
        System.loadLibrary("mobilebot_sa3")
        true
    }.getOrDefault(false)

    fun isAvailable(): Boolean = loaded

    fun generateMusicWav(
        modelsDir: File,
        prompt: String,
        durationSec: Double = 6.0,
        steps: Int = 12,
        seed: Long = 42L,
        threads: Int = 4,
        outWavFile: File,
    ): Result<File> = runCatching {
        require(loaded) { "Librería nativa libmobilebot_sa3.so no disponible en este dispositivo." }
        val tok = File(modelsDir, "t5gemma-b-b-ul2-v1.0-vocab.gguf")
        val t5 = File(modelsDir, "t5gemma-b-b-ul2-encoder-0.3B-v1.0-Q8_0.gguf")
        val cond = File(modelsDir, "stable-audio-3-small-music-conditioner-v1.0-F32.gguf")
        val dit = File(modelsDir, "stable-audio-3-small-music-dit-0.5B-v1.0-Q4_K_M.gguf")
        val same = File(modelsDir, "stable-audio-3-small-music-same-s-v1.0-Q4_K_M.gguf")
        listOf(tok, t5, cond, dit, same).forEach { f ->
            require(f.isFile && f.length() > 0L) { "Falta archivo de música: ${f.name}" }
        }
        outWavFile.parentFile?.mkdirs()
        val err = nativeGenerateMusicWav(
            tokPath = tok.absolutePath,
            t5Path = t5.absolutePath,
            condPath = cond.absolutePath,
            ditPath = dit.absolutePath,
            samePath = same.absolutePath,
            prompt = prompt,
            durationSec = durationSec,
            steps = steps,
            seed = seed,
            threads = threads,
            outWavPath = outWavFile.absolutePath,
        )
        require(err == null) { err ?: "Error generando música." }
        require(outWavFile.isFile && outWavFile.length() > 44L) { "Archivo WAV generado vacío." }
        outWavFile
    }

    private external fun nativeGenerateMusicWav(
        tokPath: String,
        t5Path: String,
        condPath: String,
        ditPath: String,
        samePath: String,
        prompt: String,
        durationSec: Double,
        steps: Int,
        seed: Long,
        threads: Int,
        outWavPath: String,
    ): String?
}

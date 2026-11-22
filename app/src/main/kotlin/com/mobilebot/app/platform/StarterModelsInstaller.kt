package com.mobilebot.app.platform

import android.content.Context
import java.io.File

/**
 * Unpacks lightweight bundled starter model manifests and quick-start study guide from APK assets
 * into [modelsDir] so starter offline capabilities work immediately on first launch.
 */
object StarterModelsInstaller {

    private val starterFiles = listOf(
        "starter-mini-chat.starter",
        "starter-ocr-vision.starter",
        "starter-voice-dsp.starter",
    )

    fun ensureStarterModels(context: Context, modelsDir: File) {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        for (name in starterFiles) {
            val out = File(modelsDir, name)
            if (out.isFile && out.length() > 0L) continue
            runCatching {
                context.assets.open("starter_models/$name").use { input ->
                    out.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    fun copySampleStudyGuide(context: Context, libraryDir: File): File? {
        if (!libraryDir.exists()) libraryDir.mkdirs()
        val dest = File(libraryDir, "Guia_Rapida_MobileBot.md")
        return runCatching {
            context.assets.open("starter_models/Guia_Rapida_MobileBot.md").use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            dest
        }.getOrNull()
    }
}

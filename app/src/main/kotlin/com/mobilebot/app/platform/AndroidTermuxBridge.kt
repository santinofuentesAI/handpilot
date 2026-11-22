package com.mobilebot.app.platform

import android.content.Context
import android.content.Intent
import com.mobilebot.sandbox.ShellResult
import com.mobilebot.sandbox.TermuxBridge
import java.io.File

/**
 * Integrates optional Termux (`com.termux.RUN_COMMAND`) execution when Termux is installed
 * alongside MobileBot, targeting commands seamlessly at the workspace directory.
 */
class AndroidTermuxBridge(private val context: Context) : TermuxBridge {

    override fun isTermuxAvailable(): Boolean =
        runCatching {
            context.packageManager.getPackageInfo("com.termux", 0)
            true
        }.getOrDefault(false)

    override suspend fun runCommand(command: String, workingDir: String): ShellResult {
        if (!isTermuxAvailable()) {
            return ShellResult(127, "", "Termux (com.termux) no está instalado en este teléfono.", "termux")
        }
        return runCatching {
            val outFile = File(workingDir, ".termux_last_out.txt")
            val wrapped = "($command) > '${outFile.absolutePath}' 2>&1"
            val intent = Intent("com.termux.RUN_COMMAND").apply {
                setClassName("com.termux", "com.termux.app.RunCommandService")
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/sh")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", wrapped))
                putExtra("com.termux.RUN_COMMAND_WORKDIR", workingDir)
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            }
            context.startService(intent)
            ShellResult(
                exitCode = 0,
                stdout = "Comando enviado a Termux (RUN_COMMAND). Verifica salida en .termux_last_out.txt tras finalizar.",
                stderr = "",
                backendUsed = "termux",
            )
        }.getOrElse { err ->
            ShellResult(
                exitCode = 1,
                stdout = "",
                stderr = "No se pudo invocar Termux RUN_COMMAND (habilita allow-external-apps=true en ~/.termux/termux.properties): ${err.message}",
                backendUsed = "termux",
            )
        }
    }
}

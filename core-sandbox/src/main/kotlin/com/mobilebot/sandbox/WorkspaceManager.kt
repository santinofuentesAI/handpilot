package com.mobilebot.sandbox

import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class FileEntryInfo(
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
)

@Serializable
data class FileSnapshotInfo(
    val snapshotName: String,
    val targetRelativePath: String,
    val sizeBytes: Long,
    val createdAtMs: Long,
)

/**
 * Account-scoped persistent sandbox filesystem shared across all bots.
 * Enforces canonical path confinement so bots cannot escape [workspaceRoot],
 * saves pre-overwrite backup snapshots, computes line diffs, and supports 1-tap rollback.
 */
class WorkspaceManager(
    val workspaceRoot: File,
    private val snapshotsRoot: File = File(workspaceRoot.parentFile, ".snapshots"),
) {
    init {
        if (!workspaceRoot.exists()) workspaceRoot.mkdirs()
        if (!snapshotsRoot.exists()) snapshotsRoot.mkdirs()
    }

    fun resolveSafe(relativePath: String): File {
        require('\u0000' !in relativePath) { "Ruta inválida: contiene caracteres nulos." }
        val clean = relativePath.trimStart('/')
        val candidate = if (clean.isEmpty()) workspaceRoot else File(workspaceRoot, clean)
        val rootCanon = workspaceRoot.canonicalFile
        val targetCanon = candidate.canonicalFile
        val rootPath = rootCanon.path
        val targetPath = targetCanon.path
        require(targetPath == rootPath || targetPath.startsWith("$rootPath${File.separator}")) {
            "Acceso denegado fuera del workspace: $relativePath"
        }
        return targetCanon
    }

    fun list(relativeDir: String = "", recursive: Boolean = false): List<FileEntryInfo> {
        val dir = resolveSafe(relativeDir)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val rootLen = workspaceRoot.canonicalPath.length
        val rawFiles = if (recursive) {
            dir.walkTopDown().filter { it != dir }.toList()
        } else {
            dir.listFiles().orEmpty().toList()
        }
        return rawFiles
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.canonicalPath.lowercase() })
            .map { f ->
                val rel = f.canonicalPath.drop(rootLen).trimStart(File.separatorChar)
                FileEntryInfo(rel, f.isDirectory, if (f.isFile) f.length() else 0L, f.lastModified())
            }
    }

    fun readText(relativePath: String, maxBytes: Int = 128 * 1024): String {
        val file = resolveSafe(relativePath)
        require(file.exists() && file.isFile) { "Archivo no encontrado: $relativePath" }
        val bytes = file.readBytes()
        return if (bytes.size <= maxBytes) {
            bytes.toString(Charsets.UTF_8)
        } else {
            bytes.copyOfRange(0, maxBytes).toString(Charsets.UTF_8) + "\n...[truncado ${bytes.size - maxBytes} bytes]"
        }
    }

    fun writeText(relativePath: String, content: String, maxBytes: Int = 2 * 1024 * 1024): FileEntryInfo {
        val utf8 = content.toByteArray(Charsets.UTF_8)
        require(utf8.size <= maxBytes) {
            "Archivo demasiado grande (${utf8.size} bytes; límite seguro: $maxBytes bytes)."
        }
        val file = resolveSafe(relativePath)
        file.parentFile?.mkdirs()
        if (file.exists() && file.isFile) {
            saveSnapshotOf(file)
        }
        file.writeBytes(utf8)
        return FileEntryInfo(relativePath.trimStart('/'), false, file.length(), file.lastModified())
    }

    fun delete(relativePath: String): Boolean {
        val file = resolveSafe(relativePath)
        require(file != workspaceRoot.canonicalFile) { "No se puede borrar la raíz del workspace." }
        if (file.isFile) saveSnapshotOf(file)
        return if (file.isDirectory) file.deleteRecursively() else file.delete()
    }

    fun listSnapshots(relativePath: String): List<FileSnapshotInfo> {
        val target = resolveSafe(relativePath)
        val suffix = "_${encodeRelKey(relativePath)}"
        val legacySuffix = "_${target.name}.bak"
        return snapshotsRoot.listFiles().orEmpty()
            .filter { it.isFile && (it.name.endsWith(suffix) || it.name.endsWith(legacySuffix)) }
            .sortedByDescending { it.lastModified() }
            .map { snap ->
                FileSnapshotInfo(
                    snapshotName = snap.name,
                    targetRelativePath = relativePath.trimStart('/'),
                    sizeBytes = snap.length(),
                    createdAtMs = snap.lastModified(),
                )
            }
    }

    fun diffAgainstLatestSnapshot(relativePath: String): String {
        val latest = listSnapshots(relativePath).firstOrNull()
            ?: return "Sin snapshots previos para $relativePath."
        val snapFile = File(snapshotsRoot, latest.snapshotName)
        val oldLines = snapFile.readText(Charsets.UTF_8).lines()
        val target = resolveSafe(relativePath)
        val newLines = if (target.isFile) target.readText(Charsets.UTF_8).lines() else emptyList()
        return computeLineDiff(oldLines, newLines, "--- snapshot/${latest.snapshotName}", "+++ $relativePath")
    }

    fun rollbackToSnapshot(relativePath: String, snapshotName: String? = null): FileEntryInfo {
        val chosen = if (snapshotName != null) {
            listSnapshots(relativePath).firstOrNull { it.snapshotName == snapshotName }
                ?: error("Snapshot no encontrado: $snapshotName")
        } else {
            listSnapshots(relativePath).firstOrNull()
                ?: error("No existen snapshots para revertir $relativePath")
        }
        val snapFile = File(snapshotsRoot, chosen.snapshotName)
        val restored = snapFile.readText(Charsets.UTF_8)
        return writeText(relativePath, restored)
    }

    private fun saveSnapshotOf(file: File) {
        val rel = file.canonicalPath.drop(workspaceRoot.canonicalPath.length).trimStart(File.separatorChar)
        val encoded = encodeRelKey(rel)
        val ts = System.currentTimeMillis()
        val snap = File(snapshotsRoot, "${ts}_${encoded}")
        snap.parentFile?.mkdirs()
        file.copyTo(snap, overwrite = true)
    }

    private fun encodeRelKey(rel: String): String =
        rel.trimStart('/').replace('/', '_').replace('\\', '_') + ".bak"

    companion object {
        fun computeLineDiff(oldLines: List<String>, newLines: List<String>, headerOld: String, headerNew: String): String =
            buildString {
                appendLine(headerOld)
                appendLine(headerNew)
                val maxN = maxOf(oldLines.size, newLines.size)
                var changes = 0
                for (i in 0 until maxN) {
                    val o = oldLines.getOrNull(i)
                    val n = newLines.getOrNull(i)
                    when {
                        o == n -> Unit
                        o == null && n != null -> { appendLine("+L${i + 1}: $n"); changes++ }
                        o != null && n == null -> { appendLine("-L${i + 1}: $o"); changes++ }
                        else -> {
                            appendLine("-L${i + 1}: $o")
                            appendLine("+L${i + 1}: $n")
                            changes++
                        }
                    }
                }
                if (changes == 0) appendLine("(sin diferencias)")
            }.trimEnd()
    }
}

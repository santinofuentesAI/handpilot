package com.mobilebot.agent

import java.io.File
import java.util.UUID

/**
 * Lightweight reversible snapshot store ("Deshacer") for local file edits executed by agents.
 * Keeps bounded in-memory or disk-backed backups so phone actions remain safely undoable.
 */
data class ActionSnapshot(
    val id: String,
    val label: String,
    val targetPath: String,
    val existedBefore: Boolean,
    val backupPath: String?,
    val createdAtMs: Long,
)

class ActionSnapshotStore(
    private val backupDir: File,
    private val maxSnapshots: Int = 20,
) {
    private val history = ArrayDeque<ActionSnapshot>()

    @Synchronized
    fun captureBeforeWrite(targetFile: File, label: String): ActionSnapshot {
        backupDir.mkdirs()
        val id = UUID.randomUUID().toString().take(8)
        val existed = targetFile.exists() && targetFile.isFile
        val backupPath = if (existed) {
            val backupFile = File(backupDir, "$id.bak")
            targetFile.copyTo(backupFile, overwrite = true)
            backupFile.absolutePath
        } else {
            null
        }
        val snap = ActionSnapshot(
            id = id,
            label = label.ifBlank { "Cambio en ${targetFile.name}" },
            targetPath = targetFile.absolutePath,
            existedBefore = existed,
            backupPath = backupPath,
            createdAtMs = System.currentTimeMillis(),
        )
        history.addFirst(snap)
        while (history.size > maxSnapshots) {
            val evicted = history.removeLast()
            evicted.backupPath?.let { runCatching { File(it).delete() } }
        }
        return snap
    }

    @Synchronized
    fun listSnapshots(): List<ActionSnapshot> = history.toList()

    @Synchronized
    fun rollback(snapshotId: String): Result<String> {
        val snap = history.firstOrNull { it.id == snapshotId }
            ?: return Result.failure(IllegalArgumentException("No existe el respaldo $snapshotId"))
        return runCatching {
            val target = File(snap.targetPath)
            if (snap.existedBefore) {
                val backup = snap.backupPath?.let(::File)
                    ?: error("Archivo de respaldo no disponible")
                check(backup.exists()) { "Respaldo eliminado del almacenamiento" }
                target.parentFile?.mkdirs()
                backup.copyTo(target, overwrite = true)
                backup.delete()
                history.remove(snap)
                "Restaurado: ${target.name}"
            } else {
                if (target.exists()) target.delete()
                history.remove(snap)
                "Revertida creación de: ${target.name}"
            }
        }
    }
}

package com.mobilebot.runtime

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class TaskStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
}

@Serializable
data class QueuedTask(
    val id: String = UUID.randomUUID().toString(),
    val kind: String,
    val payload: String,
    val status: TaskStatus = TaskStatus.PENDING,
    val completedSteps: List<String> = emptyList(),
    val checkpointData: String = "",
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = createdAtMs,
)

/**
 * Crash-safe FIFO persistent task queue for Android background resilience (Doze / LMK).
 * Persists every state transition and step checkpoint to disk so interrupted tasks resume
 * from their last completed step without duplicating side effects.
 */
class PersistentTaskQueue(
    private val backingFile: File? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val tasks = linkedMapOf<String, QueuedTask>()

    init {
        if (backingFile != null && backingFile.exists()) {
            loadFromDisk()
        }
    }

    @Synchronized
    fun enqueue(kind: String, payload: String, id: String = UUID.randomUUID().toString()): QueuedTask {
        tasks[id]?.let { existing -> return existing }
        val now = clockMs()
        val task = QueuedTask(
            id = id,
            kind = kind,
            payload = payload,
            status = TaskStatus.PENDING,
            createdAtMs = now,
            updatedAtMs = now,
        )
        tasks[id] = task
        persist()
        return task
    }

    @Synchronized
    fun dequeueNextPending(): QueuedTask? {
        val next = tasks.values.firstOrNull { it.status == TaskStatus.PENDING } ?: return null
        val updated = next.copy(
            status = TaskStatus.RUNNING,
            attempts = next.attempts + 1,
            updatedAtMs = clockMs(),
        )
        tasks[next.id] = updated
        persist()
        return updated
    }

    @Synchronized
    fun recordCheckpoint(taskId: String, completedStep: String, checkpointData: String = ""): QueuedTask? {
        val cur = tasks[taskId] ?: return null
        val steps = if (completedStep in cur.completedSteps) cur.completedSteps else cur.completedSteps + completedStep
        val updated = cur.copy(
            completedSteps = steps,
            checkpointData = checkpointData.ifEmpty { cur.checkpointData },
            updatedAtMs = clockMs(),
        )
        tasks[taskId] = updated
        persist()
        return updated
    }

    @Synchronized
    fun markCompleted(taskId: String): QueuedTask? {
        val cur = tasks[taskId] ?: return null
        val updated = cur.copy(status = TaskStatus.COMPLETED, lastError = null, updatedAtMs = clockMs())
        tasks[taskId] = updated
        persist()
        return updated
    }

    @Synchronized
    fun markFailed(taskId: String, error: String): QueuedTask? {
        val cur = tasks[taskId] ?: return null
        val updated = cur.copy(status = TaskStatus.FAILED, lastError = error.take(300), updatedAtMs = clockMs())
        tasks[taskId] = updated
        persist()
        return updated
    }

    /**
     * Resets any task left in RUNNING after an OS process kill back to PENDING while
     * preserving completedSteps and checkpointData so execution resumes cleanly.
     */
    @Synchronized
    fun recoverInterruptedTasks(): Int {
        var recovered = 0
        val now = clockMs()
        for ((id, task) in tasks.entries.toList()) {
            if (task.status == TaskStatus.RUNNING) {
                tasks[id] = task.copy(status = TaskStatus.PENDING, updatedAtMs = now)
                recovered++
            }
        }
        if (recovered > 0) persist()
        return recovered
    }

    @Synchronized
    fun snapshot(): List<QueuedTask> = tasks.values.toList()

    private fun persist() {
        val file = backingFile ?: return
        file.parentFile?.mkdirs()
        val content = tasks.values.joinToString("\n") { json.encodeToString(it) }
        file.writeText(if (content.isEmpty()) "" else "$content\n")
    }

    private fun loadFromDisk() {
        val file = backingFile ?: return
        file.readLines()
            .filter { it.isNotBlank() }
            .forEach { line ->
                val task = json.decodeFromString<QueuedTask>(line)
                tasks[task.id] = task
            }
    }
}

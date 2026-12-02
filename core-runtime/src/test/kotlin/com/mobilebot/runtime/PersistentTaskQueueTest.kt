package com.mobilebot.runtime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import kotlin.io.path.createTempDirectory

class PersistentTaskQueueTest {

    @Test
    fun `recovers interrupted RUNNING task with checkpoints intact across process restart`() {
        val dir = createTempDirectory("handpilot-queue").toFile()
        val queueFile = dir.resolve("tasks.jsonl")
        var now = 1000L

        val queue = PersistentTaskQueue(backingFile = queueFile, clockMs = { now++ })
        val t1 = queue.enqueue(kind = "INDEX_BOOK", payload = "books/kotlin.pdf", id = "task-1")
        queue.enqueue(kind = "EXPORT_NOTES", payload = "notes/summary.md", id = "task-2")

        val running = queue.dequeueNextPending()
        assertNotNull(running)
        assertEquals(t1.id, running!!.id)
        queue.recordCheckpoint(t1.id, completedStep = "extract_pages_1_100", checkpointData = "page=100")

        // Simulate OS process kill & restart
        val restarted = PersistentTaskQueue(backingFile = queueFile, clockMs = { now++ })
        val recoveredCount = restarted.recoverInterruptedTasks()
        assertEquals(1, recoveredCount)

        val resumed = restarted.dequeueNextPending()
        assertNotNull(resumed)
        assertEquals("task-1", resumed!!.id)
        assertEquals(listOf("extract_pages_1_100"), resumed.completedSteps)
        assertEquals("page=100", resumed.checkpointData)
        assertEquals(2, resumed.attempts)

        restarted.markCompleted("task-1")
        val next = restarted.dequeueNextPending()
        assertEquals("task-2", next?.id)

        dir.deleteRecursively()
    }
}

package com.mobilebot.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.createTempDirectory

class HashChainedAuditLogTest {

    @Test
    fun `chains entries with SHA-256, redacts secrets, and verifies across disk reload`() {
        val dir = createTempDirectory("handpilot-audit").toFile()
        val logFile = dir.resolve("audit.jsonl")
        var tick = 1000L

        val log = HashChainedAuditLog(backingFile = logFile, clockMs = { tick++ })
        log.append(
            actor = "agent-1",
            action = "tool_exec",
            target = "api.example.com",
            outcome = "ALLOWED",
            detail = "Authorization: Bearer sk-supersecret999999",
        )
        log.append(
            actor = "user",
            action = "biometric_approve",
            target = "send_message",
            outcome = "APPROVED",
            detail = "to=+50688887777",
        )

        val verifyInMem = log.verifyChain()
        assertTrue(verifyInMem.valid)
        assertEquals(2, verifyInMem.entriesChecked)
        assertFalse(logFile.readText().contains("supersecret999999"))
        assertTrue(logFile.readText().contains("***REDACTED***"))

        val reloaded = HashChainedAuditLog(backingFile = logFile)
        val verifyDisk = reloaded.verifyChain()
        assertTrue(verifyDisk.valid)
        assertEquals(2, verifyDisk.entriesChecked)

        dir.deleteRecursively()
    }

    @Test
    fun `detects tampering when a persisted line is modified or deleted`() {
        val dir = createTempDirectory("handpilot-audit-tamper").toFile()
        val logFile = dir.resolve("audit.jsonl")
        var tick = 5000L

        val log = HashChainedAuditLog(backingFile = logFile, clockMs = { tick++ })
        log.append("agent", "read_pdf", "notes.pdf", "ALLOWED")
        log.append("agent", "shell_exec", "rm -rf /", "DENIED")
        log.append("agent", "summarize", "notes.pdf", "ALLOWED")

        val lines = logFile.readLines().toMutableList()
        lines[1] = lines[1].replace("\"DENIED\"", "\"ALLOWED\"")
        logFile.writeText(lines.joinToString("\n") + "\n")

        val tampered = HashChainedAuditLog(backingFile = logFile)
        val res = tampered.verifyChain()
        assertFalse(res.valid)
        assertEquals(1L, res.brokenAtSeq)

        dir.deleteRecursively()
    }
}

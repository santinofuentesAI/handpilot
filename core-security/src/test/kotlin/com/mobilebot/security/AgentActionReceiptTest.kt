package com.mobilebot.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class AgentActionReceiptTest {

    @Test
    fun `builds valid SHA-256 hash chain across restarts and detects tampering`() {
        val dir = Files.createTempDirectory("hp_receipt_test").toFile()
        try {
            val file = File(dir, "receipts.json")
            val ledger = AgentActionReceiptLedger(file)
            ledger.record("file_write", "notas.md", "Creado borrador inicial", timestampMs = 1000L)
            ledger.record("file_write", "presupuesto.csv", "Actualizado total 1250", timestampMs = 2000L)
            ledger.record("file_rollback", "notas.md", "Revertido borrador", timestampMs = 3000L)

            assertTrue(ledger.verifyChain())
            assertEquals(3, ledger.listReceipts().size)

            // Reload from disk and verify chain stays intact
            val reloaded = AgentActionReceiptLedger(file)
            assertTrue(reloaded.verifyChain())
            assertEquals(ledger.latestHash(), reloaded.latestHash())

            // Tamper with a single field on disk and verify chain detection triggers
            val tampered = file.readText(Charsets.UTF_8).replace("1250", "9999")
            file.writeText(tampered, Charsets.UTF_8)
            val afterTamper = AgentActionReceiptLedger(file)
            assertFalse(afterTamper.verifyChain(), "Tampered receipt chain must fail verification")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `recovers cleanly from corrupt ledger file`() {
        val dir = Files.createTempDirectory("hp_receipt_corrupt").toFile()
        try {
            val file = File(dir, "receipts.json").apply { writeText("{{{broken") }
            val ledger = AgentActionReceiptLedger(file)
            assertEquals(0, ledger.listReceipts().size)
            assertTrue(ledger.verifyChain())
            ledger.record("file_write", "a.txt", "ok")
            assertTrue(ledger.verifyChain())
        } finally {
            dir.deleteRecursively()
        }
    }
}

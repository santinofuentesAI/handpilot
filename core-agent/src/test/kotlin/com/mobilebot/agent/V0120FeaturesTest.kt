package com.mobilebot.agent

import com.mobilebot.runtime.CpuCapabilities
import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.DeviceTier
import com.mobilebot.runtime.MemorySnapshot
import com.mobilebot.runtime.PerformanceProfile
import com.mobilebot.runtime.ThermalStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class V0120FeaturesTest {

    @Test
    fun `HistoryCompressor keeps facts preferences Stellar keys and saves tokens on 20 turns`() {
        val turns = (1..20).map { i ->
            when (i) {
                1 -> "user" to "Me llamo Santino y prefiero respuestas breves."
                2 -> "user" to "Mi wallet de pruebas es GBX4R7ABCDEF1234567890K92P con saldo \$1250."
                3 -> "user" to "Revisa el archivo /workspace/proyecto/roadmap.md cuando puedas."
                else -> if (i % 2 == 1) {
                    "user" to "Turno largo número $i con explicación adicional de contexto para probar la compresión real en un celular de gama baja."
                } else {
                    "assistant" to "Respuesta extensa número $i con varios detalles técnicos repetitivos que normalmente saturarían la ventana de contexto."
                }
            }
        }
        val res = HistoryCompressor.compress(turns, tokenBudget = 320, minRecentTurns = 4)
        assertTrue(res.compressedTurnCount >= 10)
        assertTrue(res.estimatedTokensSaved > 0)
        assertTrue(res.keptRecent.size >= 4)
        assertTrue("Santino" in res.memorySummary)
        assertTrue("\$1250" in res.memorySummary || "GBX4R7ABCDEF1234567890K92P" in res.memorySummary)
        assertTrue(res.memorySummary.startsWith("[Memoria de sesión"))
    }

    @Test
    fun `ActionSnapshotStore handles chained create overwrite delete and 3 reverse rollbacks safely`() {
        val dir = Files.createTempDirectory("hp_v0120_snap").toFile()
        try {
            val target = File(dir, "plan.md")
            val store = ActionSnapshotStore(File(dir, "backups"))

            // 1. Create
            val s1 = store.captureBeforeWrite(target, "Crear plan.md")
            target.writeText("v1")

            // 2. Overwrite
            val s2 = store.captureBeforeWrite(target, "Editar plan.md")
            target.writeText("v2")

            // 3. Delete
            val s3 = store.captureBeforeWrite(target, "Borrar plan.md")
            assertTrue(target.delete())

            // Rollback #3 -> restores v2
            assertTrue(store.rollback(s3.id).isSuccess)
            assertEquals("v2", target.readText())

            // Rollback #2 -> restores v1
            assertTrue(store.rollback(s2.id).isSuccess)
            assertEquals("v1", target.readText())

            // Rollback #1 -> removes newly created file
            assertTrue(store.rollback(s1.id).isSuccess)
            assertTrue(!target.exists())

            // Re-rolling an already rolled back snapshot fails gracefully (never throws)
            assertTrue(store.rollback(s1.id).isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `DeviceProfiler applyProfile enforces safe limits on 4GB thermal-hot phone vs 8GB cool phone`() {
        val lowEnd = DeviceProfiler.computeConstraints(
            tier = DeviceTier.TIER_ULTRA_LITE,
            memory = MemorySnapshot(totalRamMb = 4096L, availableRamMb = 1800L),
            cpu = CpuCapabilities(8, hasArmDotProd = true, hasArmI8mm = false, hasFp16 = true, hasVulkan = false),
            thermal = ThermalStatus.SEVERE,
        )
        val saving = lowEnd.applyProfile(PerformanceProfile.SAVING)
        val qualityClamped = lowEnd.applyProfile(PerformanceProfile.QUALITY)
        assertEquals(1536, saving.defaultContextTokens)
        assertEquals(2, saving.inferenceThreads)
        assertEquals(2048, qualityClamped.defaultContextTokens)

        val flagship = DeviceProfiler.computeConstraints(
            tier = DeviceTier.TIER_PERFORMANCE,
            memory = MemorySnapshot(totalRamMb = 8192L, availableRamMb = 4500L),
            cpu = CpuCapabilities(8, hasArmDotProd = true, hasArmI8mm = true, hasFp16 = true, hasVulkan = true),
            thermal = ThermalStatus.NONE,
        )
        assertEquals(3072, flagship.applyProfile(PerformanceProfile.QUALITY).defaultContextTokens)
    }

    @Test
    fun `UnifiedMemorySearch merges documents chat messages and action snapshots with citations`() {
        val dir = Files.createTempDirectory("hp_v0120_unified").toFile()
        try {
            val idx = LocalMemoryIndex(File(dir, "mem.json"))
            idx.indexDocument("contrato.pdf", listOf(2 to "La fianza acordada es de 900 dólares."))
            val target = File(dir, "fianza_resumen.md").apply { writeText("Resumen") }
            val store = ActionSnapshotStore(File(dir, "backups"))
            val snap = store.captureBeforeWrite(target, "Crear resumen de fianza")

            val hits = UnifiedMemorySearch.searchAll(
                query = "fianza",
                localIndex = idx,
                recentMessages = listOf("user" to "Recuérdame pagar la fianza este viernes."),
                snapshots = listOf(snap),
            )
            assertTrue(hits.any { it.kind == "documento" && it.citation.contains("contrato.pdf · pág. 2") })
            assertTrue(hits.any { it.kind == "chat" && it.citation.contains("chat · tú") })
            assertTrue(hits.any { it.kind == "acción" && it.citation.contains("acción ·") })
            val report = UnifiedMemorySearch.formatReport(
                query = "fianza",
                localIndex = idx,
                recentMessages = listOf("user" to "Recuérdame pagar la fianza este viernes."),
                snapshots = listOf(snap),
            )
            assertTrue(report.contains("Memoria unificada"))
        } finally {
            dir.deleteRecursively()
        }
    }
}

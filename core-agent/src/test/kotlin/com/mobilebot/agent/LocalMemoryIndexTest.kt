package com.mobilebot.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class LocalMemoryIndexTest {

    @Test
    fun `indexes Spanish pages with accents and returns ranked citations across restarts`() {
        val dir = Files.createTempDirectory("hp_local_mem_test").toFile()
        try {
            val store = File(dir, "memory_index.json")
            val index = LocalMemoryIndex(store)
            index.indexDocument(
                sourceName = "contrato_alquiler.pdf",
                pages = listOf(
                    1 to "Cláusula primera: duración de 12 meses con renovación automática.",
                    3 to "Cláusula de fianza: se entrega un depósito de garantía de 850 dólares.",
                ),
            )
            index.indexDocument(
                sourceName = "recetas.txt",
                pages = listOf(1 to "Para la pasta hervir agua con sal durante 9 minutos."),
            )

            // Reload from disk to verify atomic persistence
            val reloaded = LocalMemoryIndex(store)
            assertEquals(2, reloaded.documentCount())

            val hits = reloaded.search("clausula fianza garantia")
            assertTrue(hits.isNotEmpty())
            assertEquals("contrato_alquiler.pdf", hits.first().sourceName)
            assertEquals(3, hits.first().pageNumber)
            val summary = reloaded.formatSearchSummary("fianza")
            assertTrue(summary.contains("[contrato_alquiler.pdf · pág. 3]"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `recovers gracefully from corrupt index file`() {
        val dir = Files.createTempDirectory("hp_local_mem_corrupt").toFile()
        try {
            val store = File(dir, "memory_index.json").apply { writeText("{corrupt json") }
            val index = LocalMemoryIndex(store)
            assertEquals(0, index.documentCount())
            index.indexSingleText("nota.md", "Recordatorio importante de revisión médica.")
            assertEquals(1, index.search("medica").size)
        } finally {
            dir.deleteRecursively()
        }
    }
}

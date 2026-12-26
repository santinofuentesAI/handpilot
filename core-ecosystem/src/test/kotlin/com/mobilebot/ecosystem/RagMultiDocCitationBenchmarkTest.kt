package com.mobilebot.ecosystem

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Multi-document RAG citation & abstention benchmark over 4 synthetic multi-page docs
 * with numbers, contradictions across docs, and unanswerable questions.
 * Writes reproducible metrics to benchmarks/rag_multidoc_citations.json.
 */
class RagMultiDocCitationBenchmarkTest {

    private data class RagCase(
        val query: String,
        val expectedBookTitle: String?,
        val expectedPage: String?,
        val expectedKeyword: String?,
        val unanswerable: Boolean = false,
    )

    @Test
    fun `evaluate Recall@1 Recall@3 citation accuracy and abstention across 4 documents`() = runBlocking {
        val memory = MemoryEngine()
        val rag = BookRagEngine(memoryEngine = memory)

        val doc1 = IndexedBook(
            title = "Presupuesto 2026",
            filePath = "/docs/presupuesto_2026.pdf",
            format = "PDF",
            totalPages = 3,
            chunkCount = 0,
            scopeId = "bench",
        )
        memory.ingestBookPages(
            doc1,
            listOf(
                "Página 1" to "El presupuesto aprobado para infraestructura en la nube durante el Q1 2026 es de 42000 dólares. El responsable financiero es Elena Mora.",
                "Página 2" to "Para desarrollo móvil Android se asignaron 18500 dólares con prioridad en inferencia local GGUF y optimización ARM64.",
                "Página 3" to "El gasto de viajes corporativos quedó congelado hasta octubre 2026 salvo aprobación de dirección general.",
            ),
        )

        val doc2 = IndexedBook(
            title = "Anexo Revisión Presupuesto",
            filePath = "/docs/anexo_presupuesto.pdf",
            format = "PDF",
            totalPages = 2,
            chunkCount = 0,
            scopeId = "bench",
        )
        memory.ingestBookPages(
            doc2,
            listOf(
                "Página 1" to "Actualización Q2 2026: el presupuesto de infraestructura en la nube se redujo de 42000 a 31000 dólares tras migrar inferencia al dispositivo.",
                "Página 2" to "El fondo de contingencia para auditorías de seguridad externa aumentó a 9000 dólares.",
            ),
        )

        val doc3 = IndexedBook(
            title = "Política de Garantías",
            filePath = "/docs/garantias.pdf",
            format = "PDF",
            totalPages = 2,
            chunkCount = 0,
            scopeId = "bench",
        )
        memory.ingestBookPages(
            doc3,
            listOf(
                "Página 1" to "Los reembolsos completos aplican dentro de los primeros 30 días calendario posteriores a la compra con comprobante fiscal.",
                "Página 2" to "El soporte técnico prioritario responde en un máximo de 4 horas hábiles de lunes a viernes.",
            ),
        )

        val doc4 = IndexedBook(
            title = "Arquitectura HandPilot",
            filePath = "/docs/arquitectura.md",
            format = "MD",
            totalPages = 2,
            chunkCount = 0,
            scopeId = "bench",
        )
        memory.ingestBookPages(
            doc4,
            listOf(
                "Página 1" to "El motor llama.cpp corre bajo la política de un solo slot pesado en RAM para evitar cierres OOM en celulares de 4 GB.",
                "Página 2" to "Las micro-apps HTML5 generadas en el chat se ejecutan en un WebView aislado sin acceso a red ni archivos locales.",
            ),
        )

        val cases = listOf(
            RagCase("presupuesto aprobado infraestructura nube Q1 Elena Mora", "Presupuesto 2026", "Página 1", "42000"),
            RagCase("desarrollo móvil Android GGUF ARM64 dólares", "Presupuesto 2026", "Página 2", "18500"),
            RagCase("viajes corporativos congelado octubre", "Presupuesto 2026", "Página 3", "octubre"),
            RagCase("actualización Q2 redujo presupuesto nube 31000", "Anexo Revisión Presupuesto", "Página 1", "31000"),
            RagCase("fondo contingencia auditorías seguridad externa", "Anexo Revisión Presupuesto", "Página 2", "9000"),
            RagCase("reembolsos completos 30 días comprobante", "Política de Garantías", "Página 1", "30 días"),
            RagCase("soporte técnico prioritario 4 horas hábiles", "Política de Garantías", "Página 2", "4 horas"),
            RagCase("slot pesado RAM OOM celulares 4 GB llama", "Arquitectura HandPilot", "Página 1", "OOM"),
            RagCase("micro-apps HTML5 WebView aislado sin acceso red", "Arquitectura HandPilot", "Página 2", "WebView"),
            // Unanswerable queries
            RagCase("receta tradicional de paella valenciana con mariscos", null, null, null, unanswerable = true),
            RagCase("pronóstico meteorológico en Tokio para diciembre 2031", null, null, null, unanswerable = true),
            RagCase("alineación titular del mundial de fútbol 1974", null, null, null, unanswerable = true),
        )

        val answerable = cases.filter { !it.unanswerable }
        val unanswerable = cases.filter { it.unanswerable }

        var recall1 = 0
        var recall3 = 0
        var exactPageCitations = 0
        var properAbstentions = 0

        for (c in answerable) {
            val hits = memory.searchWithScores(c.query, "bench", topK = 3)
            val ans = rag.askBooks(c.query, scopeId = "bench", topK = 3)
            val matchAt1 = hits.firstOrNull()?.let {
                it.chunk.sourcePath == c.expectedBookTitle && it.chunk.pageLabel == c.expectedPage
            } == true
            val matchAt3 = hits.any {
                it.chunk.sourcePath == c.expectedBookTitle && it.chunk.pageLabel == c.expectedPage
            }
            val validCitation = ans.citations.any {
                it.bookTitle == c.expectedBookTitle &&
                    it.pageLabel == c.expectedPage &&
                    (c.expectedKeyword == null || it.excerpt.contains(c.expectedKeyword, ignoreCase = true))
            }
            if (matchAt1) recall1++
            if (matchAt3) recall3++
            if (validCitation) exactPageCitations++
        }

        for (c in unanswerable) {
            val hits = memory.searchWithScores(c.query, "bench", topK = 3)
            val topScore = hits.firstOrNull()?.combinedScore ?: 0.0
            if (hits.isEmpty() || topScore < 0.25) {
                properAbstentions++
            }
        }

        val outDir = File("../benchmarks").apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"benchmark\": \"rag_multidoc_citations\",")
            appendLine("  \"documents\": 4,")
            appendLine("  \"total_pages\": 9,")
            appendLine("  \"answerable_queries\": ${answerable.size},")
            appendLine("  \"unanswerable_queries\": ${unanswerable.size},")
            appendLine("  \"recall_at_1\": $recall1,")
            appendLine("  \"recall_at_1_pct\": ${"%.1f".format(java.util.Locale.US, recall1 * 100.0 / answerable.size)},")
            appendLine("  \"recall_at_3\": $recall3,")
            appendLine("  \"recall_at_3_pct\": ${"%.1f".format(java.util.Locale.US, recall3 * 100.0 / answerable.size)},")
            appendLine("  \"exact_page_citation_hits\": $exactPageCitations,")
            appendLine("  \"exact_page_citation_pct\": ${"%.1f".format(java.util.Locale.US, exactPageCitations * 100.0 / answerable.size)},")
            appendLine("  \"proper_abstentions\": $properAbstentions,")
            appendLine("  \"abstention_pct\": ${"%.1f".format(java.util.Locale.US, properAbstentions * 100.0 / unanswerable.size)}")
            appendLine("}")
        }
        File(outDir, "rag_multidoc_citations.json").writeText(json)

        println("=== RAG MULTI-DOC CITATION BENCHMARK ===")
        println("Recall@1: $recall1/${answerable.size} | Recall@3: $recall3/${answerable.size}")
        println("Exact [Doc · Page] Citations: $exactPageCitations/${answerable.size}")
        println("Abstentions on unanswerable: $properAbstentions/${unanswerable.size}")

        assertTrue(recall3 == answerable.size, "Expected 100% Recall@3 on answerable queries, got $recall3/${answerable.size}")
        assertTrue(exactPageCitations >= answerable.size - 1, "Expected valid citations, got $exactPageCitations/${answerable.size}")
        assertTrue(properAbstentions == unanswerable.size, "Expected all unanswerable queries to abstain, got $properAbstentions/${unanswerable.size}")
    }
}

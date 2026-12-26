package com.mobilebot.agent

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Held-out blind benchmark for HandPilot's deterministic PreLlmIntentRouter across
 * 60 natural prompts in 3 splits: es-419 (20), voseo (20), and en (20).
 * Writes reproducible metrics to benchmarks/blind_tool_calling_es.json.
 */
class BlindToolCallingEsBenchmarkTest {

    private data class Case(val split: String, val prompt: String, val expected: IntentRoute)

    private val blindCases = listOf(
        // === Split 1: es-419 (20 prompts) ===
        Case("es-419", "Resume las conclusiones del informe.pdf", IntentRoute.DOCUMENT_RAG),
        Case("es-419", "Crea tarjetas de estudio sobre el capítulo 3 de biologia.epub", IntentRoute.DOCUMENT_RAG),
        Case("es-419", "Hazme un quiz del libro de historia", IntentRoute.DOCUMENT_RAG),
        Case("es-419", "¿Qué cita aparece en contrato.pdf sobre la garantía?", IntentRoute.DOCUMENT_RAG),
        Case("es-419", "Calcula cuánto es el 18% de 1450", IntentRoute.SANDBOX_COMPUTE),
        Case("es-419", "¿Cuánto da 325 * 48 + 120?", IntentRoute.SANDBOX_COMPUTE),
        Case("es-419", "Necesito sacar el porcentaje de descuento de 800 a 640", IntentRoute.SANDBOX_COMPUTE),
        Case("es-419", "Evalúa en javascript el interés compuesto de 1000 al 5%", IntentRoute.SANDBOX_COMPUTE),
        Case("es-419", "Agenda una reunión con Ana mañana a las 3:30 pm", IntentRoute.ROUTINE_SCHEDULE),
        Case("es-419", "Pon un recordatorio hoy a las 19:00 para pagar la luz", IntentRoute.ROUTINE_SCHEDULE),
        Case("es-419", "Crea una rutina diaria de repaso a las 8:00 am", IntentRoute.ROUTINE_SCHEDULE),
        Case("es-419", "Revisa mi calendario para pasado mañana", IntentRoute.ROUTINE_SCHEDULE),
        Case("es-419", "Guarda esta nota en notas/lista.md", IntentRoute.FILE_WORKSPACE),
        Case("es-419", "Lee el archivo config.json de mi workspace", IntentRoute.FILE_WORKSPACE),
        Case("es-419", "Haz rollback del último cambio en proyecto/app.kt", IntentRoute.FILE_WORKSPACE),
        Case("es-419", "Muéstrame el diff del archivo datos.csv", IntentRoute.FILE_WORKSPACE),
        Case("es-419", "Genera una imagen de un bosque con niebla al amanecer", IntentRoute.MEDIA_VISION),
        Case("es-419", "Escanea el texto OCR de esta foto de un recibo", IntentRoute.MEDIA_VISION),
        Case("es-419", "Dibuja un logo minimalista en blanco y negro", IntentRoute.MEDIA_VISION),
        Case("es-419", "Hola, ¿cómo estuvo la filosofía estoica en Roma?", IntentRoute.GENERAL_CHAT),

        // === Split 2: voseo (20 prompts) ===
        Case("voseo", "Resumime lo más importante de tesis.pdf", IntentRoute.DOCUMENT_RAG),
        Case("voseo", "Haceme un quiz con el libro de economía", IntentRoute.DOCUMENT_RAG),
        Case("voseo", "Sacame flashcards del apunte de redes", IntentRoute.DOCUMENT_RAG),
        Case("voseo", "Buscame la cita sobre costos en presupuesto.pdf", IntentRoute.DOCUMENT_RAG),
        Case("voseo", "Calculame cuánto es 15% de 24000", IntentRoute.SANDBOX_COMPUTE),
        Case("voseo", "Decime cuánto da 980 / 7", IntentRoute.SANDBOX_COMPUTE),
        Case("voseo", "Sacá el impuesto de 13% sobre 55000", IntentRoute.SANDBOX_COMPUTE),
        Case("voseo", "Evaluá 250 * 16 - 400", IntentRoute.SANDBOX_COMPUTE),
        Case("voseo", "Agendame dentista para mañana a las 10 am", IntentRoute.ROUTINE_SCHEDULE),
        Case("voseo", "Poneme una alarma hoy a las 06:45", IntentRoute.ROUTINE_SCHEDULE),
        Case("voseo", "Recordame comprar café mañana", IntentRoute.ROUTINE_SCHEDULE),
        Case("voseo", "Armame una rutina de lectura en el calendario", IntentRoute.ROUTINE_SCHEDULE),
        Case("voseo", "Guardame este resumen en apuntes/semana.md", IntentRoute.FILE_WORKSPACE),
        Case("voseo", "Leeme el archivo tareas.txt", IntentRoute.FILE_WORKSPACE),
        Case("voseo", "Fijate el diff de notas.md en el workspace", IntentRoute.FILE_WORKSPACE),
        Case("voseo", "Creá una nota rápida en ideas/app.txt", IntentRoute.FILE_WORKSPACE),
        Case("voseo", "Generame una imagen de un café estilo editorial", IntentRoute.MEDIA_VISION),
        Case("voseo", "Escaneame esta foto con OCR porfa", IntentRoute.MEDIA_VISION),
        Case("voseo", "Dibujame una montaña minimalista de noche", IntentRoute.MEDIA_VISION),
        Case("voseo", "Che, contame por qué el cielo se ve azul al atardecer", IntentRoute.GENERAL_CHAT),

        // === Split 3: en (20 prompts) ===
        Case("en", "Summarize key points from architecture.pdf", IntentRoute.DOCUMENT_RAG),
        Case("en", "Create flashcards from chapter 2 of biology.epub", IntentRoute.DOCUMENT_RAG),
        Case("en", "Cite the section about refunds in policy.pdf", IntentRoute.DOCUMENT_RAG),
        Case("en", "Build a short quiz from my networking book", IntentRoute.DOCUMENT_RAG),
        Case("en", "Calculate 22% tax on 480", IntentRoute.SANDBOX_COMPUTE),
        Case("en", "What is 144 * 25 + 600?", IntentRoute.SANDBOX_COMPUTE),
        Case("en", "Compute the percent change from 50 to 65", IntentRoute.SANDBOX_COMPUTE),
        Case("en", "Run javascript eval for compound math on 2000", IntentRoute.SANDBOX_COMPUTE),
        Case("en", "Schedule a call with Maya tomorrow at 2:15 pm", IntentRoute.ROUTINE_SCHEDULE),
        Case("en", "Set a reminder today at 18:00 to stretch", IntentRoute.ROUTINE_SCHEDULE),
        Case("en", "Add a morning study routine to my calendar", IntentRoute.ROUTINE_SCHEDULE),
        Case("en", "Check my schedule for the day after tomorrow", IntentRoute.ROUTINE_SCHEDULE),
        Case("en", "Save this checklist to docs/plan.md", IntentRoute.FILE_WORKSPACE),
        Case("en", "Read the file settings.json from workspace", IntentRoute.FILE_WORKSPACE),
        Case("en", "Show diff for notes/draft.txt", IntentRoute.FILE_WORKSPACE),
        Case("en", "Rollback my last note edit in journal.md", IntentRoute.FILE_WORKSPACE),
        Case("en", "Generate an image of a minimal dark desk setup", IntentRoute.MEDIA_VISION),
        Case("en", "Scan OCR text from this receipt photo", IntentRoute.MEDIA_VISION),
        Case("en", "Draw a clean monochrome geometric owl", IntentRoute.MEDIA_VISION),
        Case("en", "Explain briefly how tides work on Earth", IntentRoute.GENERAL_CHAT),
    )

    @Test
    fun `run 60-case held-out multilingual routing benchmark and export JSON`() {
        val router = PreLlmIntentRouter()
        val resultsBySplit = linkedMapOf<String, Pair<Int, Int>>()
        val misses = mutableListOf<String>()

        var totalCorrect = 0
        for (c in blindCases) {
            val plan = router.route(c.prompt)
            val ok = plan.route == c.expected
            val (hits, total) = resultsBySplit[c.split] ?: (0 to 0)
            resultsBySplit[c.split] = (hits + if (ok) 1 else 0) to (total + 1)
            if (ok) {
                totalCorrect++
            } else {
                misses.add("${c.split} | expected=${c.expected} got=${plan.route} | ${c.prompt}")
            }
        }

        val outDir = File("../benchmarks").apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"benchmark\": \"blind_tool_calling_es_en\",")
            appendLine("  \"total_cases\": ${blindCases.size},")
            appendLine("  \"total_correct\": $totalCorrect,")
            appendLine("  \"overall_accuracy_pct\": ${"%.1f".format(java.util.Locale.US, totalCorrect * 100.0 / blindCases.size)},")
            appendLine("  \"splits\": {")
            val entries = resultsBySplit.entries.toList()
            entries.forEachIndexed { idx, (split, pair) ->
                val pct = "%.1f".format(java.util.Locale.US, pair.first * 100.0 / pair.second)
                val comma = if (idx < entries.lastIndex) "," else ""
                appendLine("    \"$split\": { \"correct\": ${pair.first}, \"total\": ${pair.second}, \"accuracy_pct\": $pct }$comma")
            }
            appendLine("  },")
            appendLine("  \"misses\": [")
            misses.forEachIndexed { idx, m ->
                val escaped = m.replace("\\", "\\\\").replace("\"", "\\\"")
                val comma = if (idx < misses.lastIndex) "," else ""
                appendLine("    \"$escaped\"$comma")
            }
            appendLine("  ]")
            appendLine("}")
        }
        File(outDir, "blind_tool_calling_es.json").writeText(json)

        println("=== BLIND TOOL-CALLING BENCHMARK (n=${blindCases.size}) ===")
        println("Overall: $totalCorrect/${blindCases.size} (${"%.1f".format(totalCorrect * 100.0 / blindCases.size)}%)")
        resultsBySplit.forEach { (s, p) ->
            println("  $s: ${p.first}/${p.second} (${"%.1f".format(p.first * 100.0 / p.second)}%)")
        }
        if (misses.isNotEmpty()) {
            println("Misses:")
            misses.forEach { println("  - $it") }
        }

        // Honest floor check (never hardcode to game 100%)
        assertTrue(totalCorrect >= 48, "Expected at least 48/60 (80%) routing accuracy, got $totalCorrect/60")
    }
}

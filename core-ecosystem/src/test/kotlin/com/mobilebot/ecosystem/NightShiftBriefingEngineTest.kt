package com.mobilebot.ecosystem

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NightShiftBriefingEngineTest {

    @Test
    fun `summarizes overnight runs, failures needing attention, upcoming tasks, and indexed docs`() {
        val now = 1_700_000_000_000L
        val engine = NightShiftBriefingEngine(clockMs = { now })

        val routines = listOf(
            RoutineSpec(
                id = "r1",
                name = "Backup Notas",
                prompt = "Respaldar notas",
                lastRunAtMs = now - 3_600_000L,
                lastOutcome = "14 notas respaldadas correctamente",
            ),
            RoutineSpec(
                id = "r2",
                name = "Sync Calendario",
                prompt = "Sincronizar",
                lastRunAtMs = now - 7_200_000L,
                lastOutcome = "Error: sin red local",
            ),
            RoutineSpec(
                id = "r3",
                name = "Recordatorio Médico",
                prompt = "Cita",
                exactTriggerAtMs = now + 7_200_000L,
                enabled = true,
            ),
        )

        val briefing = engine.generate(
            routines = routines,
            indexedDocumentTitles = listOf("Contrato.pdf", "Guia_Kotlin.epub"),
        )

        assertEquals(1, briefing.completedOvernightCount)
        assertEquals(1, briefing.attentionNeededCount)
        assertEquals(1, briefing.upcomingCount)
        assertEquals(2, briefing.indexedDocsCount)
        assertTrue(briefing.markdownSummary.contains("Backup Notas"))
        assertTrue(briefing.markdownSummary.contains("Requieren atención (1)"))
        assertTrue(briefing.markdownSummary.contains("Recordatorio Médico"))
        assertTrue(briefing.markdownSummary.contains("Contrato.pdf"))
    }
}

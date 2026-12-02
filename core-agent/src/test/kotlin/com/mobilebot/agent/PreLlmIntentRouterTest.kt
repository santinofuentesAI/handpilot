package com.mobilebot.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PreLlmIntentRouterTest {

    @Test
    fun `routes bilingual scheduling prompt and normalizes relative date and 24h time`() {
        val router = PreLlmIntentRouter()
        val plan = router.route("Agenda un recordatorio para mañana a las 7:30 pm")

        assertEquals(IntentRoute.ROUTINE_SCHEDULE, plan.route)
        assertEquals(listOf(1), plan.entities.relativeDateOffsetsDays)
        assertEquals(listOf("19:30"), plan.entities.normalizedTimes24h)
        assertTrue(plan.groundingHintBlock.contains("route=ROUTINE_SCHEDULE"))
        assertTrue(plan.groundingHintBlock.contains("times24h=19:30"))
    }

    @Test
    fun `routes document RAG and compute prompts with deterministic entities`() {
        val router = PreLlmIntentRouter()

        val docPlan = router.route("Resume docs/architecture.pdf con citas por página")
        assertEquals(IntentRoute.DOCUMENT_RAG, docPlan.route)
        assertTrue(docPlan.entities.filePaths.contains("docs/architecture.pdf"))

        val calcPlan = router.route("Calcula el 15% de 2400")
        assertEquals(IntentRoute.SANDBOX_COMPUTE, calcPlan.route)
        assertEquals(listOf("15%"), calcPlan.entities.percentages)
        assertTrue(calcPlan.entities.numbers.contains("2400"))
    }
}

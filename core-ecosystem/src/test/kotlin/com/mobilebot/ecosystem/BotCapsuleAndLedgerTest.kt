package com.mobilebot.ecosystem

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BotCapsuleAndLedgerTest {

    @Test
    fun `BotCapsuleCodec exports sealed hbot, redacts secrets, and rejects tampered capsules`() {
        val raw = BotCapsuleCodec.exportCapsule(
            BotCapsulePayload(
                name = "Auditor Finanzas",
                role = "Revisor OCR y Stellar",
                systemPrompt = "Usa clave sk-1234567890abcdefghijklmnop para pruebas",
                avatarShape = "SHIELD",
                allowedTools = listOf("ocr_image", "stellar_code_witness_audit"),
                learnedRules = listOf("Nunca inventar saldos"),
            )
        )
        assertTrue("[REDACTED_API_KEY]" in raw)
        val restored = BotCapsuleCodec.importCapsule(raw).getOrThrow()
        assertEquals("Auditor Finanzas", restored.name)
        assertEquals("SHIELD", restored.avatarShape)

        val tampered = raw.replace("Auditor Finanzas", "Bot Malicioso")
        assertTrue(BotCapsuleCodec.importCapsule(tampered).isFailure)
    }

    @Test
    fun `ExpenseLedgerParser extracts OCR totals and splits USDC in exact stroops`() {
        val ocr = """
            CAFE CENTRAL SAN JOSE
            2x Espresso         $6.00
            1x Sandwich         $8.50
            TOTAL A PAGAR:     $14.50
        """.trimIndent()
        val entry = ExpenseLedgerParser.parseReceiptFromOcr(ocr)
        assertEquals("CAFE CENTRAL SAN JOSE", entry.merchant)
        assertEquals(14.50, entry.amount, 0.001)
        assertEquals("USD", entry.currency)
        assertEquals(64, entry.evidenceSha256.length)

        val splitStroops = ExpenseLedgerParser.splitAmountStroopsPerPerson(15.0, 3)
        assertEquals(50_000_000L, splitStroops)
    }

    @Test
    fun `A11yMacroRecorder captures semantic steps and stops cleanly`() {
        val rec = A11yMacroRecorder()
        rec.startRecording("Revisar saldo bancario")
        rec.captureStep("CLICK", "n4", "Botón Saldos", "android.widget.Button")
        rec.captureStep("READ", "n9", "Resumen de cuenta", "android.widget.TextView")
        val routine = rec.stopAndBuild()!!
        assertEquals(2, routine.steps.size)
        assertEquals("CLICK", routine.steps[0].action)
        assertEquals("Botón Saldos", routine.steps[0].semanticLabel)
    }
}

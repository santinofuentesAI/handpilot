package com.mobilebot.avatar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CustomPixelPetTest {

    @Test
    fun `round-trips valid 16x16 pet through compact HPET1 share code`() {
        val pet = CustomPixelPet.createBlankTemplate(id = "slime_01", name = "Slime")
        val code = CustomPixelPet.encodeShareCode(pet).getOrThrow()
        assertTrue(code.startsWith("HPET1:"))
        assertTrue(code.length < 1500, "Share code should remain compact for QR/clipboard: ${code.length}")

        val decoded = CustomPixelPet.decodeShareCode(code).getOrThrow()
        assertEquals("slime_01", decoded.id)
        assertEquals("Slime", decoded.name)
        assertEquals("custom_pet_slime_01", decoded.shapeId)
        assertEquals(16, decoded.rows.size)
        assertTrue(decoded.rows.all { it.length == 16 })
    }

    @Test
    fun `rejects malformed dimensions invalid hex colors and garbage share codes`() {
        val badRows = CustomPixelPet.createBlankTemplate().copy(rows = listOf("...."))
        assertTrue(badRows.validate().isFailure)

        val badHex = CustomPixelPet.createBlankTemplate().copy(
            paletteHex = mapOf("O" to "javascript:alert(1)"),
        )
        assertTrue(badHex.validate().isFailure)

        val badChar = CustomPixelPet.createBlankTemplate().copy(
            rows = List(16) { "XXXXXXXXXXXXXXXX" },
        )
        assertTrue(badChar.validate().isFailure)

        assertTrue(CustomPixelPet.decodeShareCode("not_a_pet_code").isFailure)
        assertTrue(CustomPixelPet.decodeShareCode("HPET1:!!!corrupt!!!").isFailure)
        assertTrue(CustomPixelPet.decodeShareCode("HPET1:" + "A".repeat(5000)).isFailure)
    }
}

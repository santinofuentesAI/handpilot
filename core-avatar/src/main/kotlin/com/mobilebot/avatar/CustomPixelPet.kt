package com.mobilebot.avatar

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * Community-shareable 16x16 custom pixel-art mascot definition.
 *
 * Designed for zero-dependency Jetpack Compose rendering and safe sharing via compact
 * `HPET1:<base64url>` codes (typically < 650 bytes). Strictly validates dimensions,
 * palette hex codes, and eye/mouth coordinates to prevent malformed imports or crashes.
 */
@Serializable
data class CustomPixelPet(
    val id: String,
    val name: String,
    val tagline: String = "Personalizada",
    val rows: List<String>,
    val paletteHex: Map<String, String>,
    val eyeY: Int = 6,
    val leftEyeX: Int = 5,
    val rightEyeX: Int = 10,
    val mouthX: Int = 7,
    val mouthY: Int = 8,
) {
    val shapeId: String get() = "$SHAPE_PREFIX$id"

    fun validate(): Result<CustomPixelPet> = runCatching {
        val cleanId = id.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")
        require(cleanId.isNotEmpty() && cleanId.length <= 24) { "ID inválido." }
        val cleanName = name.trim().take(20)
        require(cleanName.isNotEmpty()) { "Nombre vacío." }
        require(rows.size == GRID_SIZE) { "El lienzo debe tener exactamente $GRID_SIZE filas." }
        require(rows.all { it.length == GRID_SIZE }) { "Cada fila debe tener exactamente $GRID_SIZE columnas." }
        require(paletteHex.size <= MAX_COLORS) { "Máximo $MAX_COLORS colores por mascota." }

        val cleanPalette = linkedMapOf<String, String>()
        for ((k, v) in paletteHex) {
            require(k.length == 1 && k[0] != '.') { "Clave de paleta inválida: '$k'." }
            val hex = v.trim().uppercase()
            require(HEX_REGEX.matches(hex)) { "Color inválido: '$v'." }
            cleanPalette[k] = hex
        }
        val allowedChars = cleanPalette.keys + "."
        for (r in rows) {
            for (ch in r) {
                require(ch.toString() in allowedChars) { "Carácter no definido en paleta: '$ch'." }
            }
        }
        copy(
            id = cleanId,
            name = cleanName,
            tagline = tagline.trim().ifBlank { "Personalizada" }.take(20),
            paletteHex = cleanPalette,
            eyeY = eyeY.coerceIn(2, GRID_SIZE - 5),
            leftEyeX = leftEyeX.coerceIn(2, GRID_SIZE - 6),
            rightEyeX = rightEyeX.coerceIn(5, GRID_SIZE - 3),
            mouthX = mouthX.coerceIn(3, GRID_SIZE - 4),
            mouthY = mouthY.coerceIn(4, GRID_SIZE - 3),
        )
    }

    companion object {
        const val GRID_SIZE = 16
        const val MAX_COLORS = 10
        const val SHAPE_PREFIX = "custom_pet_"
        const val SHARE_PREFIX = "HPET1:"
        const val MAX_SHARE_CODE_LENGTH = 4096

        private val HEX_REGEX = Regex("^#[0-9A-F]{6}$")
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        val DEFAULT_PALETTE: LinkedHashMap<String, String> = linkedMapOf(
            "O" to "#14171D", // Outline ink
            "W" to "#F4F1EA", // Cream
            "S" to "#8B929E", // Slate
            "M" to "#34D399", // Emerald
            "A" to "#F59E0B", // Amber
            "R" to "#D96459", // Terracotta
            "P" to "#F4B4C2", // Soft pink
            "B" to "#60A5FA", // Calm blue
        )

        fun createBlankTemplate(id: String = "mi_pet", name: String = "Mi Mascota"): CustomPixelPet =
            CustomPixelPet(
                id = id,
                name = name,
                tagline = "Creada por ti",
                rows = listOf(
                    "................",
                    ".....OOOOOO.....",
                    "....OWWWWWWO....",
                    "...OWWWWWWWWO...",
                    "..OWWWWWWWWWWO..",
                    "..OWWWWWWWWWWO..",
                    "..OWWWWWWWWWWO..",
                    "..OWWWWWWWWWWO..",
                    "..OWWWWWWWWWWO..",
                    "..OWWWWWWWWWWO..",
                    "...OWMMMMMMWO...",
                    "...OWWWWWWWWO...",
                    "....OWWWWWWO....",
                    ".....OO..OO.....",
                    "................",
                    "................",
                ),
                paletteHex = DEFAULT_PALETTE,
                eyeY = 5,
                leftEyeX = 5,
                rightEyeX = 10,
                mouthX = 7,
                mouthY = 8,
            )

        fun encodeShareCode(pet: CustomPixelPet): Result<String> = pet.validate().mapCatching { valid ->
            val raw = json.encodeToString(valid).toByteArray(Charsets.UTF_8)
            val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
            val code = "$SHARE_PREFIX$b64"
            require(code.length <= MAX_SHARE_CODE_LENGTH) { "Código demasiado largo." }
            code
        }

        fun decodeShareCode(rawCode: String): Result<CustomPixelPet> = runCatching {
            val trimmed = rawCode.trim()
            require(trimmed.startsWith(SHARE_PREFIX)) { "El código debe empezar con $SHARE_PREFIX" }
            require(trimmed.length <= MAX_SHARE_CODE_LENGTH) { "Código demasiado grande o inválido." }
            val b64 = trimmed.removePrefix(SHARE_PREFIX)
            val decoded = Base64.getUrlDecoder().decode(b64).toString(Charsets.UTF_8)
            val parsed = json.decodeFromString<CustomPixelPet>(decoded)
            parsed.validate().getOrThrow()
        }

        fun extractIdFromShape(shapeName: String): String? =
            if (shapeName.startsWith(SHAPE_PREFIX)) shapeName.removePrefix(SHAPE_PREFIX).takeIf { it.isNotBlank() } else null
    }
}

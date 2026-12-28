package com.mobilebot.app.avatar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mobilebot.avatar.CustomPixelPet
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Native Jetpack Compose pixel-art mascot engine (0 MB extra assets, 0 GPU shader cost).
 *
 * Replaces the generic glowing orb with 3 distinct, mathematically centered Pocket Pets:
 * - `pixel_axo`    — Axo (Ajolote pastel con branquias coral)
 * - `pixel_pingu`  — Pingu (Pingüino pizarra con bufanda esmeralda)
 * - `pixel_kinoko` — Kinoko (Hongo espíritu terracota con hojita salvia)
 *
 * Supports 9 emotes/states: idle (with natural blink), listening (voice-reactive),
 * thinking, working/searching, happy/finished, sleeping, surprised, error/sad, and love (poke).
 */
enum class PixelPetKind(val shapeId: String, val displayName: String, val tagline: String) {
    AXO("pixel_axo", "Axo", "Ajolote"),
    PINGU("pixel_pingu", "Pingu", "Pingüino"),
    KINOKO("pixel_kinoko", "Kinoko", "Hongo"),
    NEKO("pixel_neko", "Neko", "Gato"),
    KITSUNE("pixel_kitsune", "Kitsune", "Zorro"),
    KUMA("pixel_kuma", "Kuma", "Oso"),
    ;

    companion object {
        fun fromShapeName(shapeName: String): PixelPetKind? =
            entries.firstOrNull { it.shapeId.equals(shapeName, ignoreCase = true) }
    }
}

enum class PixelPetEmote {
    IDLE,
    LISTENING,
    THINKING,
    WORKING,
    HAPPY,
    SLEEPING,
    SURPRISED,
    ERROR,
    LOVE,
}

enum class PixelPetAccessory {
    NONE,
    GLASSES,
    HEADPHONES,
    SHIELD,
    NIGHTCAP,
}

private data class PxRect(val x: Int, val y: Int, val w: Int, val h: Int, val color: Color)

private data class PetSpec(
    val rows: List<String>,
    val palette: Map<Char, Color>,
    val eyeY: Int,
    val leftEyeX: Int,
    val rightEyeX: Int,
    val mouthX: Int,
    val mouthY: Int,
    val darkInk: Color,
    val softInk: Color,
    val blushColor: Color,
)

private val AXO_SPEC = PetSpec(
    rows = listOf(
        "......OOOOOOOO......",
        ".....OPPPPPPPPO.....",
        ".GG.OPPPPPPPPPPO.GG.",
        "GGG.OPPPPPPPPPPO.GGG",
        ".G..OPPPPPPPPPPO..G.",
        ".GG.OPPPPPPPPPPO.GG.",
        "GGG.OPPPPPPPPPPO.GGG",
        "....OppPPPPPPppO....",
        ".....OOOWWWWOOO.....",
        "....OPPPWWWWPPPO....",
        "....OPPPWWWWPPPO....",
        "....OppWWWWWWppO....",
        ".....OOPPO.OPPO.....",
        ".....OOOO..OOOO.....",
    ),
    palette = mapOf(
        'O' to Color(0xFF1A1318),
        'P' to Color(0xFFF4B4C2),
        'p' to Color(0xFFE08FA2),
        'G' to Color(0xFFDF5D7D),
        'W' to Color(0xFFFDE8EC),
    ),
    eyeY = 4,
    leftEyeX = 7,
    rightEyeX = 12,
    mouthX = 9,
    mouthY = 6,
    darkInk = Color(0xFF141115),
    softInk = Color(0xFF8B6A76),
    blushColor = Color(0xFFDF5D7D),
)

private val PINGU_SPEC = PetSpec(
    rows = listOf(
        ".....OOOOOO.....",
        "....ODDDDDDO....",
        "...ODDDDDDDDO...",
        "...ODWWDDWWDO...",
        "..ODWWWWWWWWDO..",
        "..ODWWWWWWWWDO..",
        "..ODWWWYYWWWDO..",
        "..OOOMMMMMMOOO..",
        ".OdOMMMMMMMMOdO.",
        ".OdOWWWWWmMMOdO.",
        ".OdOWWWWWWmMOdO.",
        ".OdOWWWWWWWWOdO.",
        "..OdOwwwwwwOdO..",
        "...OODDDDDDOO...",
        "....OYY..YYO....",
        "....Oyy..yyO....",
    ),
    palette = mapOf(
        'O' to Color(0xFF0D0F13),
        'D' to Color(0xFF343D4D),
        'd' to Color(0xFF252C38),
        'W' to Color(0xFFF4F3EF),
        'w' to Color(0xFFD9D6CE),
        'Y' to Color(0xFFF59E0B),
        'y' to Color(0xFFB45309),
        'M' to Color(0xFF34D399),
        'm' to Color(0xFF1F8A64),
    ),
    eyeY = 4,
    leftEyeX = 5,
    rightEyeX = 10,
    mouthX = 7,
    mouthY = 6,
    darkInk = Color(0xFF0D0F13),
    softInk = Color(0xFF6B7280),
    blushColor = Color(0xFFFB7185),
)

private val KINOKO_SPEC = PetSpec(
    rows = listOf(
        "........G.......",
        ".......GG.......",
        "....OOOOOOOO....",
        "..OORRRRRRRROO..",
        ".ORRCCRRRRCCRRO.",
        ".ORRCCRRRRCCRRO.",
        "ORRRRRRRRRRRRRRO",
        "OrrRRRRCCRrrrRrO",
        ".OOrrrrrrrrrrOO.",
        "...OCCCCCCCCO...",
        "...OCCCCCCCCO...",
        "...OCCCCCCCCO...",
        "...OcCCCCCCcO...",
        "....OOcOOcOO....",
        ".....OO..OO.....",
    ),
    palette = mapOf(
        'O' to Color(0xFF1A1414),
        'R' to Color(0xFFD96459),
        'r' to Color(0xFFB3473D),
        'C' to Color(0xFFF5EFE6),
        'c' to Color(0xFFD8CFC2),
        'G' to Color(0xFF68B684),
    ),
    eyeY = 10,
    leftEyeX = 5,
    rightEyeX = 10,
    mouthX = 7,
    mouthY = 11,
    darkInk = Color(0xFF1A1414),
    softInk = Color(0xFF8C7A72),
    blushColor = Color(0xFFD96459),
)

private fun mapStateToEmote(state: String, isPoked: Boolean): PixelPetEmote {
    if (isPoked) return PixelPetEmote.LOVE
    val s = state.lowercase()
    return when {
        s.contains("sleep") || s.contains("rest") -> PixelPetEmote.SLEEPING
        s.contains("error") || s.contains("fail") || s.contains("sad") -> PixelPetEmote.ERROR
        s.contains("surpris") || s.contains("alert") || s.contains("warn") -> PixelPetEmote.SURPRISED
        s.contains("search") || s.contains("work") || s.contains("tool") || s.contains("run") -> PixelPetEmote.WORKING
        s.contains("think") || s.contains("plan") -> PixelPetEmote.THINKING
        s.contains("listen") || s.contains("voice") || s.contains("mic") || s.contains("speak") -> PixelPetEmote.LISTENING
        s.contains("happy") || s.contains("finish") || s.contains("done") || s.contains("success") -> PixelPetEmote.HAPPY
        s.contains("love") || s.contains("poke") -> PixelPetEmote.LOVE
        else -> PixelPetEmote.IDLE
    }
}

private val NEKO_SPEC = PetSpec(
    rows = listOf(
        "...OO........OO.....",
        "..OBBO......OBBO....",
        "..OBpBOOOOOOBpBO....",
        "..OBBBBBBBBBBBBO....",
        "..OBBBBBBBBBBBBO....",
        "..OBBBBBBBBBBBBO....",
        "..OBBBBBBBBBBBBO....",
        "..ObBBBBBBBBBBbO....",
        "...OOOGGGGGGGOO.....",
        "...OBBWWWWWWBBO.....",
        "...OBBWWWWWWBBO.....",
        "...ObbWWWWWWbbO.....",
        "....OOBBO.OBBO......",
        "....OOOO..OOOO......",
    ),
    palette = mapOf(
        'O' to Color(0xFF15161B),
        'B' to Color(0xFFCBD5E1),
        'b' to Color(0xFF94A3B8),
        'p' to Color(0xFFF4A4B8),
        'W' to Color(0xFFF8FAFC),
        'G' to Color(0xFF10B981),
    ),
    eyeY = 4,
    leftEyeX = 6,
    rightEyeX = 11,
    mouthX = 8,
    mouthY = 6,
    darkInk = Color(0xFF111318),
    softInk = Color(0xFF64748B),
    blushColor = Color(0xFFF4A4B8),
)

private val KITSUNE_SPEC = PetSpec(
    rows = listOf(
        "..OO..........OO....",
        ".ORRO........ORRO...",
        ".ORwROOOOOOORwRO....",
        "..ORRRRRRRRRRRRO....",
        "..ORRRRRRRRRRRRO....",
        "..ORRWWWWWWWWRRO....",
        "..ORrWWWWWWWWrRO....",
        "...OrWWWWWWWWrO.....",
        "....OOOWWWWOOO......",
        "...ORRRWWWWWRRO..WO.",
        "...ORRRWWWWWRRO.RWO.",
        "...OrrWWWWWWrrO.RRO.",
        "....OORRO.ORRO..OO..",
        "....OOOO..OOOO......",
    ),
    palette = mapOf(
        'O' to Color(0xFF1D1410),
        'R' to Color(0xFFEA7A3F),
        'r' to Color(0xFFC85B27),
        'W' to Color(0xFFFFF3E4),
        'w' to Color(0xFFFDE0C1),
    ),
    eyeY = 4,
    leftEyeX = 6,
    rightEyeX = 11,
    mouthX = 8,
    mouthY = 6,
    darkInk = Color(0xFF1A120E),
    softInk = Color(0xFF8C5338),
    blushColor = Color(0xFFE16A5A),
)

private val KUMA_SPEC = PetSpec(
    rows = listOf(
        "...OOO......OOO.....",
        "..OBMBOOOOOOBMBO....",
        "..OBBBBBBBBBBBBO....",
        "..OBBBBBBBBBBBBO....",
        "..OBBBBBBBBBBBBO....",
        "..OBBBWWWWWWBBBO....",
        "..OBbbWWWWWWbbBO....",
        "...ObbWWWWWWbbO.....",
        "....OOOWWWWOOO......",
        "...OBBBWWWWBBBO.....",
        "...OBBBWWWWBBBO.....",
        "...ObbWWWWWWbbO.....",
        "....OOBBO.OBBO......",
        "....OOOO..OOOO......",
    ),
    palette = mapOf(
        'O' to Color(0xFF1B1410),
        'B' to Color(0xFF9E6B47),
        'b' to Color(0xFF7B4F32),
        'M' to Color(0xFFD5A983),
        'W' to Color(0xFFF5E6D3),
    ),
    eyeY = 4,
    leftEyeX = 6,
    rightEyeX = 11,
    mouthX = 8,
    mouthY = 6,
    darkInk = Color(0xFF1A120C),
    softInk = Color(0xFF6B4B36),
    blushColor = Color(0xFFDF7E72),
)

private fun specFor(kind: PixelPetKind): PetSpec = when (kind) {
    PixelPetKind.AXO -> AXO_SPEC
    PixelPetKind.PINGU -> PINGU_SPEC
    PixelPetKind.KINOKO -> KINOKO_SPEC
    PixelPetKind.NEKO -> NEKO_SPEC
    PixelPetKind.KITSUNE -> KITSUNE_SPEC
    PixelPetKind.KUMA -> KUMA_SPEC
}

/**
 * Lightweight persisted registry for user-created / community-imported 16x16 pixel pets.
 * Accessible from any Compose screen rendering `ProceduralAvatar`.
 */
object CustomPixelPetRegistry {
    private val json = Json { ignoreUnknownKeys = true }
    private val _pets = MutableStateFlow<List<CustomPixelPet>>(emptyList())
    val pets: StateFlow<List<CustomPixelPet>> = _pets.asStateFlow()
    @Volatile private var backingFile: File? = null

    fun init(file: File) {
        backingFile = file
        if (!file.isFile || file.length() == 0L) return
        runCatching {
            val loaded = json.decodeFromString<List<CustomPixelPet>>(file.readText(Charsets.UTF_8))
                .mapNotNull { it.validate().getOrNull() }
            _pets.value = loaded
        }.onFailure {
            runCatching { file.delete() }
        }
    }

    fun upsert(pet: CustomPixelPet): Result<CustomPixelPet> = pet.validate().onSuccess { valid ->
        val next = _pets.value.filterNot { it.id == valid.id } + valid
        _pets.value = next.takeLast(24)
        persistAtomically()
    }

    fun findByShapeName(shapeName: String): CustomPixelPet? {
        val id = CustomPixelPet.extractIdFromShape(shapeName) ?: return null
        return _pets.value.firstOrNull { it.id == id }
    }

    private fun persistAtomically() {
        val f = backingFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(json.encodeToString(_pets.value), Charsets.UTF_8)
            if (f.exists()) f.delete()
            if (!tmp.renameTo(f)) {
                tmp.copyTo(f, overwrite = true)
                tmp.delete()
            }
        }
    }
}

private fun parseHexColor(hex: String, fallback: Color = Color(0xFFF4F1EA)): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)

private fun specFromCustom(pet: CustomPixelPet): PetSpec = PetSpec(
    rows = pet.rows,
    palette = pet.paletteHex.mapNotNull { (k, v) ->
        k.firstOrNull()?.let { ch -> ch to parseHexColor(v) }
    }.toMap(),
    eyeY = pet.eyeY,
    leftEyeX = pet.leftEyeX,
    rightEyeX = pet.rightEyeX,
    mouthX = pet.mouthX,
    mouthY = pet.mouthY,
    darkInk = Color(0xFF101216),
    softInk = Color(0xFF6B7280),
    blushColor = Color(0xFFDF5D7D),
)

@Composable
fun CustomPixelPetAvatar(
    pet: CustomPixelPet,
    state: String,
    size: Dp = 96.dp,
    voiceAudioLevel: Double = 0.0,
    interactive: Boolean = true,
    onPoke: (() -> Unit)? = null,
    accessory: PixelPetAccessory = PixelPetAccessory.NONE,
    thermalHot: Boolean = false,
    lowBattery: Boolean = false,
    tokensPerSec: Double = 0.0,
    modifier: Modifier = Modifier,
) {
    val spec = remember(pet) { specFromCustom(pet) }
    PixelPetCanvas(
        cacheKey = pet.shapeId,
        spec = spec,
        state = state,
        size = size,
        voiceAudioLevel = voiceAudioLevel,
        interactive = interactive,
        onPoke = onPoke,
        accessory = accessory,
        thermalHot = thermalHot,
        lowBattery = lowBattery,
        tokensPerSec = tokensPerSec,
        modifier = modifier,
    )
}

private fun shiftColorKeepingTone(base: Color, accent: Color): Color {
    val r = base.red
    val g = base.green
    val b = base.blue
    val lum = 0.299f * r + 0.587f * g + 0.114f * b
    // Keep crisp dark outlines dark
    if (lum < 0.07f) return base
    // Softly tint bright highlights/belly so contrast stays rich
    if (lum > 0.86f) {
        return Color(
            red = (base.red * 0.80f + accent.red * 0.20f).coerceIn(0f, 1f),
            green = (base.green * 0.80f + accent.green * 0.20f).coerceIn(0f, 1f),
            blue = (base.blue * 0.80f + accent.blue * 0.20f).coerceIn(0f, 1f),
            alpha = base.alpha,
        )
    }
    // Map midtones & shadows across luminance shades of the chosen accent color
    val factor = (lum / 0.62f).coerceIn(0.38f, 1.32f)
    return Color(
        red = (accent.red * factor).coerceIn(0f, 1f),
        green = (accent.green * factor).coerceIn(0f, 1f),
        blue = (accent.blue * factor).coerceIn(0f, 1f),
        alpha = base.alpha,
    )
}

private fun applyTonalTint(spec: PetSpec, accent: Color?): PetSpec {
    if (accent == null) return spec
    return spec.copy(
        palette = spec.palette.mapValues { (_, color) -> shiftColorKeepingTone(color, accent) },
    )
}

@Composable
fun PixelPetAvatar(
    kind: PixelPetKind,
    state: String,
    size: Dp = 96.dp,
    voiceAudioLevel: Double = 0.0,
    interactive: Boolean = true,
    onPoke: (() -> Unit)? = null,
    accessory: PixelPetAccessory = PixelPetAccessory.NONE,
    thermalHot: Boolean = false,
    lowBattery: Boolean = false,
    tokensPerSec: Double = 0.0,
    tintColor: Color? = null,
    modifier: Modifier = Modifier,
) {
    val spec = remember(kind, tintColor) { applyTonalTint(specFor(kind), tintColor) }
    PixelPetCanvas(
        cacheKey = "${kind.shapeId}_${tintColor?.hashCode() ?: 0}",
        spec = spec,
        state = state,
        size = size,
        voiceAudioLevel = voiceAudioLevel,
        interactive = interactive,
        onPoke = onPoke,
        accessory = accessory,
        thermalHot = thermalHot,
        lowBattery = lowBattery,
        tokensPerSec = tokensPerSec,
        modifier = modifier,
    )
}

@Composable
private fun PixelPetCanvas(
    cacheKey: String,
    spec: PetSpec,
    state: String,
    size: Dp = 96.dp,
    voiceAudioLevel: Double = 0.0,
    interactive: Boolean = true,
    onPoke: (() -> Unit)? = null,
    accessory: PixelPetAccessory = PixelPetAccessory.NONE,
    thermalHot: Boolean = false,
    lowBattery: Boolean = false,
    tokensPerSec: Double = 0.0,
    modifier: Modifier = Modifier,
) {
    val isCompact = size < 48.dp
    var clockMs by remember { mutableLongStateOf(0L) }
    var pokedUntilMs by remember { mutableLongStateOf(0L) }

    // Lightweight stepped frame loop (gentle on low-end CPUs)
    LaunchedEffect(cacheKey, state, isCompact, thermalHot, lowBattery) {
        if (isCompact && (state == "idle" || state == "finished") && !thermalHot && !lowBattery) return@LaunchedEffect
        val stepDelayMs = when {
            isCompact -> 140L
            thermalHot -> 110L // Slow animation slightly when device is warm
            else -> 66L
        }
        while (isActive) {
            withFrameNanos { nanos ->
                clockMs = nanos / 1_000_000L
            }
            delay(stepDelayMs)
        }
    }

    val isPoked = clockMs > 0L && clockMs < pokedUntilMs
    val baseEmote = mapStateToEmote(state, isPoked)
    val emote = if (!isPoked && lowBattery && baseEmote == PixelPetEmote.IDLE) {
        PixelPetEmote.SLEEPING
    } else {
        baseEmote
    }

    val gestureMod = if (interactive) {
        Modifier.pointerInput(cacheKey) {
            detectTapGestures(
                onTap = {
                    pokedUntilMs = clockMs + 900L
                    onPoke?.invoke()
                },
            )
        }
    } else {
        Modifier
    }

    Canvas(modifier = modifier.size(size).then(gestureMod)) {
        val sec = clockMs / 1000.0
        val speedFactor = if (emote == PixelPetEmote.WORKING && tokensPerSec > 0.5) {
            (tokensPerSec / 6.0).coerceIn(0.8, 2.2)
        } else {
            1.0
        }
        val phase = when (emote) {
            PixelPetEmote.HAPPY, PixelPetEmote.LOVE -> floor((sec * 4.0) % 2.0).toInt()
            PixelPetEmote.WORKING -> floor((sec * 3.0 * speedFactor) % 2.0).toInt()
            PixelPetEmote.SLEEPING -> floor((sec * 0.9) % 2.0).toInt()
            else -> floor((sec * 1.4) % 2.0).toInt()
        }
        val blinkNow = !isCompact && emote == PixelPetEmote.IDLE && (sec % 4.6) > 4.42
        val voiceBump = if (emote == PixelPetEmote.LISTENING) (voiceAudioLevel.coerceIn(0.0, 1.0) * 0.08f).toFloat() else 0f

        val offsetYFraction = when {
            isPoked -> 0.02f
            emote == PixelPetEmote.HAPPY || emote == PixelPetEmote.LOVE -> if (phase == 1) -0.08f else 0f
            emote == PixelPetEmote.LISTENING -> if (phase == 1) -0.03f else 0f
            emote == PixelPetEmote.SLEEPING -> 0.02f
            else -> if (phase == 1) -0.025f else 0f
        }
        val scaleX = if (isPoked) 1.08f else 1f + voiceBump
        val scaleY = when {
            isPoked -> 0.90f
            emote == PixelPetEmote.SLEEPING && phase == 1 -> 0.96f
            else -> 1f + voiceBump
        }

        // Subtle pixel floor shadow
        if (!isCompact) {
            val shadowW = this.size.width * 0.56f
            val shadowH = this.size.height * 0.06f
            drawOval(
                color = Color.White.copy(alpha = 0.07f),
                topLeft = Offset((this.size.width - shadowW) * 0.5f, this.size.height * 0.87f),
                size = Size(shadowW, shadowH),
            )
        }

        val extras = buildEmotePixels(spec, emote, phase, blinkNow, isCompact) +
            buildAccessoryPixels(spec, accessory, phase, thermalHot, lowBattery, isCompact)
        withTransform({
            translate(top = this.size.height * offsetYFraction)
            scale(scaleX, scaleY, pivot = Offset(this.size.width * 0.5f, this.size.height * 0.82f))
        }) {
            drawCenteredSprite(spec.rows, spec.palette, extras, showPadding = !isCompact)
        }
    }
}

private fun buildAccessoryPixels(
    spec: PetSpec,
    accessory: PixelPetAccessory,
    phase: Int,
    thermalHot: Boolean,
    lowBattery: Boolean,
    isCompact: Boolean,
): List<PxRect> {
    if (isCompact) return emptyList()
    val out = mutableListOf<PxRect>()
    val pxW = spec.rows.firstOrNull()?.length ?: return emptyList()
    val lx = spec.leftEyeX
    val rx = spec.rightEyeX
    val ey = spec.eyeY

    when (accessory) {
        PixelPetAccessory.GLASSES -> {
            val frame = Color(0xFF94A3B8)
            out += PxRect((lx - 1).coerceAtLeast(0), ey - 1, 3, 1, frame)
            out += PxRect((rx - 1).coerceAtLeast(0), ey - 1, 3, 1, frame)
            out += PxRect(lx + 2, ey, (rx - lx - 3).coerceAtLeast(1), 1, frame)
            out += PxRect((lx - 1).coerceAtLeast(0), ey + 2, 3, 1, frame)
            out += PxRect((rx - 1).coerceAtLeast(0), ey + 2, 3, 1, frame)
        }
        PixelPetAccessory.HEADPHONES -> {
            val band = Color(0xFF34D399)
            val cup = Color(0xFF1F2937)
            val pad = Color(0xFF10B981)
            out += PxRect((lx - 1).coerceAtLeast(0), (ey - 3).coerceAtLeast(0), (rx - lx + 3).coerceAtMost(pxW), 1, band)
            out += PxRect((lx - 3).coerceAtLeast(0), ey - 1, 2, 3, cup)
            out += PxRect((lx - 2).coerceAtLeast(0), ey, 1, 1, pad)
            out += PxRect((rx + 2).coerceAtMost(pxW - 2), ey - 1, 2, 3, cup)
            out += PxRect((rx + 2).coerceAtMost(pxW - 1), ey, 1, 1, pad)
        }
        PixelPetAccessory.SHIELD -> {
            val rim = Color(0xFF34D399)
            val fill = Color(0xFF065F46)
            val sx = (pxW - 4).coerceAtLeast(0)
            val sy = (spec.rows.size - 5).coerceAtLeast(0)
            out += PxRect(sx, sy, 3, 1, rim)
            out += PxRect(sx, sy + 1, 3, 2, fill)
            out += PxRect(sx + 1, sy + 1, 1, 1, rim)
            out += PxRect(sx + 1, sy + 3, 1, 1, rim)
        }
        PixelPetAccessory.NIGHTCAP -> {
            val cap = Color(0xFF6366F1)
            val trim = Color(0xFFF3F4F6)
            val cy = (ey - 4).coerceAtLeast(-2)
            out += PxRect(lx, cy + 1, (rx - lx + 1).coerceAtLeast(3), 1, trim)
            out += PxRect(lx + 1, cy, (rx - lx - 1).coerceAtLeast(2), 1, cap)
            out += PxRect(rx, cy - 1, 1, 1, trim)
        }
        PixelPetAccessory.NONE -> Unit
    }

    // Hardware reactions
    if (thermalHot) {
        val sweatY = ey + if (phase == 1) 1 else 0
        out += PxRect((rx + 2).coerceAtMost(pxW - 1), sweatY, 1, 2, Color(0xFF60A5FA))
        out += PxRect((rx + 2).coerceAtMost(pxW - 1), sweatY + 2, 1, 1, Color(0xFF93C5FD))
    } else if (lowBattery) {
        out += PxRect(1, 0, 2, 1, Color(0xFFEF4444))
    }
    return out
}

private fun buildEmotePixels(
    spec: PetSpec,
    emote: PixelPetEmote,
    phase: Int,
    blinkNow: Boolean,
    isCompact: Boolean,
): List<PxRect> {
    val out = mutableListOf<PxRect>()
    val lx = spec.leftEyeX
    val rx = spec.rightEyeX
    val ey = spec.eyeY
    val mx = spec.mouthX
    val my = spec.mouthY
    val ink = spec.darkInk
    val soft = spec.softInk
    val blush = spec.blushColor
    val amber = Color(0xFFF59E0B)
    val mint = Color(0xFF34D399)
    val drop = Color(0xFF60A5FA)
    val white = Color(0xFFF3F4F6)
    val pxW = spec.rows.first().length

    if (blinkNow || emote == PixelPetEmote.SLEEPING) {
        out += PxRect(lx - 1, ey + 1, 2, 1, soft)
        out += PxRect(rx, ey + 1, 2, 1, soft)
        if (!isCompact && emote == PixelPetEmote.SLEEPING) {
            val zy = if (phase == 1) -2 else -1
            out += PxRect(pxW - 3, zy, 2, 1, soft)
            out += PxRect(pxW - 2, zy + 1, 1, 1, soft)
            out += PxRect(pxW - 3, zy + 2, 2, 1, soft)
        }
        return out
    }

    when (emote) {
        PixelPetEmote.IDLE, PixelPetEmote.LISTENING -> {
            out += PxRect(lx, ey, 1, 2, ink)
            out += PxRect(rx, ey, 1, 2, ink)
            out += PxRect(mx, my, 2, 1, soft)
            if (emote == PixelPetEmote.LISTENING && !isCompact) {
                val dotC = if (phase == 1) mint else mint.copy(alpha = 0.55f)
                out += PxRect(pxW - 2, 0, 1, 1, dotC)
            }
        }
        PixelPetEmote.THINKING -> {
            out += PxRect(lx, ey, 1, 2, ink)
            out += PxRect(rx, ey - 1, 1, 2, ink)
            out += PxRect(mx, my, 2, 1, soft)
            if (!isCompact) {
                out += PxRect(pxW - 3, 0, 1, 1, white.copy(alpha = if (phase == 0) 1f else 0.4f))
                out += PxRect(pxW - 1, -1, 1, 1, white.copy(alpha = if (phase == 1) 1f else 0.4f))
            }
        }
        PixelPetEmote.WORKING -> {
            // Focused eyes + subtle emerald scan dot
            out += PxRect(lx, ey, 2, 1, ink)
            out += PxRect(rx - 1, ey, 2, 1, ink)
            out += PxRect(mx, my, 2, 1, ink)
            if (!isCompact) {
                val scanX = if (phase == 0) mx - 2 else mx + 2
                out += PxRect(scanX.coerceIn(1, pxW - 2), -1, 2, 1, mint)
            }
        }
        PixelPetEmote.HAPPY -> {
            out += PxRect(lx - 1, ey + 1, 1, 1, ink)
            out += PxRect(lx, ey, 1, 1, ink)
            out += PxRect(lx + 1, ey + 1, 1, 1, ink)
            out += PxRect(rx - 1, ey + 1, 1, 1, ink)
            out += PxRect(rx, ey, 1, 1, ink)
            out += PxRect(rx + 1, ey + 1, 1, 1, ink)
            out += PxRect(mx, my, 2, 1, blush)
            if (!isCompact) {
                out += PxRect(1, if (phase == 1) -1 else 0, 1, 1, amber)
                out += PxRect(pxW - 2, if (phase == 1) 0 else -1, 1, 1, mint)
            }
        }
        PixelPetEmote.LOVE -> {
            out += PxRect(lx - 1, ey + 1, 1, 1, ink)
            out += PxRect(lx, ey, 1, 1, ink)
            out += PxRect(lx + 1, ey + 1, 1, 1, ink)
            out += PxRect(rx - 1, ey + 1, 1, 1, ink)
            out += PxRect(rx, ey, 1, 1, ink)
            out += PxRect(rx + 1, ey + 1, 1, 1, ink)
            out += PxRect(mx, my, 2, 1, blush)
            if (!isCompact) {
                val hy = if (phase == 1) -3 else -2
                // Tiny 3x3 pixel heart
                out += PxRect(pxW - 4, hy, 1, 1, blush)
                out += PxRect(pxW - 2, hy, 1, 1, blush)
                out += PxRect(pxW - 4, hy + 1, 3, 1, blush)
                out += PxRect(pxW - 3, hy + 2, 1, 1, blush)
            }
        }
        PixelPetEmote.SURPRISED -> {
            out += PxRect(lx, ey - 1, 1, 3, ink)
            out += PxRect(rx, ey - 1, 1, 3, ink)
            out += PxRect(mx, my, 2, 2, ink)
            if (!isCompact) {
                out += PxRect(mx, -2, 1, 2, amber)
                out += PxRect(mx, 1, 1, 1, amber)
            }
        }
        PixelPetEmote.ERROR -> {
            out += PxRect(lx, ey, 1, 2, ink)
            out += PxRect(rx, ey, 1, 2, ink)
            out += PxRect(mx - 1, my + 1, 4, 1, soft)
            if (!isCompact) {
                val dy = ey + 2 + (if (phase == 1) 1 else 0)
                out += PxRect(pxW - 4, dy, 1, 2, drop)
            }
        }
        PixelPetEmote.SLEEPING -> Unit
    }
    return out
}

private fun DrawScope.drawCenteredSprite(
    rows: List<String>,
    palette: Map<Char, Color>,
    extras: List<PxRect>,
    showPadding: Boolean,
) {
    var minX = Int.MAX_VALUE
    var minY = Int.MAX_VALUE
    var maxX = Int.MIN_VALUE
    var maxY = Int.MIN_VALUE

    for (y in rows.indices) {
        val r = rows[y]
        for (x in r.indices) {
            if (palette[r[x]] == null) continue
            minX = min(minX, x)
            maxX = max(maxX, x)
            minY = min(minY, y)
            maxY = max(maxY, y)
        }
    }
    for (p in extras) {
        minX = min(minX, p.x)
        maxX = max(maxX, p.x + p.w - 1)
        minY = min(minY, p.y)
        maxY = max(maxY, p.y + p.h - 1)
    }
    if (minX > maxX || minY > maxY) return

    val bw = (maxX - minX + 1).toFloat()
    val bh = (maxY - minY + 1).toFloat()
    val pad = if (showPadding) 2f else 0.5f
    val side = max(bw, bh) + pad * 2f
    val cell = min(size.width, size.height) / side
    val ox = (size.width - bw * cell) * 0.5f - minX * cell
    val oy = (size.height - bh * cell) * 0.5f - minY * cell
    val eps = 0.04f // prevents hairline seams between adjacent pixels

    for (y in rows.indices) {
        val r = rows[y]
        for (x in r.indices) {
            val c = palette[r[x]] ?: continue
            drawRect(
                color = c,
                topLeft = Offset(ox + x * cell, oy + y * cell),
                size = Size(cell + eps, cell + eps),
            )
        }
    }
    for (p in extras) {
        drawRect(
            color = p.color,
            topLeft = Offset(ox + p.x * cell, oy + p.y * cell),
            size = Size(p.w * cell + eps, p.h * cell + eps),
        )
    }
}

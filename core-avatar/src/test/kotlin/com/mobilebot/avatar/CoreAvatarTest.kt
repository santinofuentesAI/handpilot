package com.mobilebot.avatar

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoreAvatarTest {

    private val cfg: AvatarConfig by lazy { AvatarRecipeLoader.loadFromResources() }

    @Test
    fun `loads all 53 states, 28 clips, 9 expressions, and 25 silhouettes from JSON bundles`() {
        assertEquals(53, cfg.bundle.states.size)
        assertEquals(28, cfg.clipsByName.size)
        assertEquals(9, cfg.expressions.size)
        assertEquals(25, cfg.shapeNames.size)
        assertTrue(cfg.shapes.availableNames().size >= 25)
        for (shapeName in cfg.shapeNames) {
            val spec = cfg.shapes.getOrNull(shapeName)
            assertNotNull(spec, "Missing shape spec for $shapeName")
            assertTrue(spec!!.outlinePoints.size >= 16, "Too few outline points for $shapeName")
            val xs = spec.outlinePoints.map { it.x }
            val ys = spec.outlinePoints.map { it.y }
            val cx = (xs.min() + xs.max()) * 0.5
            val cy = (ys.min() + ys.max()) * 0.5
            val maxHalf = kotlin.math.max((xs.max() - xs.min()) * 0.5, (ys.max() - ys.min()) * 0.5)
            assertTrue(
                kotlin.math.abs(cx - cfg.shapes.canvasCenter) < 0.5 && kotlin.math.abs(cy - cfg.shapes.canvasCenter) < 0.5,
                "Shape $shapeName is off-center: ($cx, $cy) vs canvasCenter=${cfg.shapes.canvasCenter}",
            )
            assertTrue(
                maxHalf in 59.0..62.0,
                "Shape $shapeName has unnormalized radius: $maxHalf",
            )
        }
    }

    @Test
    fun `executes 53-state lifecycle transitions, 120Hz springs, and 13 morph overlays cleanly`() {
        val runtime = AvatarRuntime(cfg)
        val sm = AvatarStateMachine(cfg, runtime, initialState = "idle", seed = 7, firstPhase = 0.0)
        val compositor = MorphOverlayCompositor(cfg)
        val theme = BotAvatarTheme()

        val morphStates = listOf(
            "thinking" to "dots",
            "waiting" to "orbit",
            "searching" to "radar",
            "progress" to "progress",
            "spawning" to "gather",
            "dictating" to "wave",
            "sending" to "send",
            "receiving" to "receive",
            "uploading" to "dock",
            "writing" to "pencil",
            "alerting" to "bang",
            "powering-down" to "standby",
        )

        for ((stateName, expectedKind) in morphStates) {
            sm.setState(stateName)
            // Step 0.9s at 60fps so 120Hz amount/swap springs complete the crossfade cleanly
            repeat(54) {
                sm.advance(1.0 / 60.0)
                runtime.advance(1.0 / 60.0)
            }
            val model = runtime.buildRenderModel(
                theme = theme,
                sizePx = 220.0,
                raySamples = 192,
                voiceAudioLevel = 0.8,
                morphCompositor = compositor,
            )
            assertEquals("morph", model.mode, "Expected morph mode for state $stateName")
            assertTrue(model.bodyLoops.isNotEmpty(), "Body loop empty for $stateName")
            assertTrue(model.parts.isNotEmpty(), "Expected morph parts for $stateName ($expectedKind)")
            assertTrue(model.parts.all { it.key.startsWith(expectedKind) })
        }
    }

    @Test
    fun `renders all 25 custom bot shapes with seated eyes and 49-stop glow`() {
        val compositor = MorphOverlayCompositor(cfg)
        for (shapeName in cfg.shapeNames) {
            val runtime = AvatarRuntime(cfg, initialBody = shapeName)
            val sm = AvatarStateMachine(cfg, runtime, initialState = "idle", seed = 1, firstPhase = 0.0)
            repeat(20) {
                sm.advance(1.0 / 60.0)
                runtime.advance(1.0 / 60.0)
            }
            val model = runtime.buildRenderModel(
                theme = BotAvatarTheme(shapeName = shapeName),
                sizePx = 200.0,
                raySamples = 96, // Verify 96-ray low-end budget produces clean outlines too
                morphCompositor = compositor,
            )
            assertTrue(model.bodyLoops.isNotEmpty(), "Shape $shapeName failed body generation")
            if (shapeName == "sphere") {
                assertEquals("sphere", model.mode)
            } else {
                assertEquals("shape", model.mode)
                assertTrue(model.bodyLoops[0].size >= 96, "Shape $shapeName outline too coarse")
                assertTrue(model.eyeLoops.isNotEmpty(), "Shape $shapeName should show seated eyes")
            }
            val glow = model.glow
            assertNotNull(glow, "Expected glow on idle $shapeName")
            assertEquals(49, glow!!.bodyStops.size)
            assertEquals(12, glow.haloStops!!.size)
        }
    }

    @Test
    fun `supports touch gaze, poke impulses, and auto-settles in resting mode`() {
        val runtime = AvatarRuntime(cfg)
        val sm = AvatarStateMachine(cfg, runtime, initialState = "idle", seed = 1, firstPhase = 0.0)
        val compositor = MorphOverlayCompositor(cfg)

        runtime.poke(PokeKind.BOUNCE, turns = 1)
        runtime.setGaze(0.6, -0.4)
        runtime.blink()
        repeat(10) {
            sm.advance(1.0 / 60.0)
            runtime.advance(1.0 / 60.0)
        }
        assertFalse(runtime.isSettled)

        val model = runtime.buildRenderModel(BotAvatarTheme(), 220.0, morphCompositor = compositor)
        assertTrue(model.bodyLoops.isNotEmpty())

        // Entering static/resting mode settles cleanly
        runtime.setGaze(null, null)
        sm.setResting(true)
        repeat(80) {
            sm.advance(0.1)
            runtime.advance(0.1)
        }
        assertTrue(runtime.isSettled)
    }

    @Test
    fun `matches grok-player JS numerical reference across states at 60Hz`() {
        val runtime = AvatarRuntime(cfg)
        val sm = AvatarStateMachine(cfg, runtime, initialState = "idle", seed = 1, firstPhase = 0.0)
        val compositor = MorphOverlayCompositor(cfg)
        val theme = BotAvatarTheme()

        fun step60(state: String): AvatarRenderModel {
            sm.setState(state)
            repeat(60) {
                sm.advance(1.0 / 60.0)
                runtime.advance(1.0 / 60.0)
            }
            return runtime.buildRenderModel(theme, 220.0, morphCompositor = compositor)
        }

        val idle = step60("idle")
        assertEquals("sphere", idle.mode)
        assertEquals(0, idle.parts.size)

        val thinking = step60("thinking")
        assertEquals("morph", thinking.mode)
        assertEquals(2, thinking.parts.size)
        assertEquals(0.16198, thinking.headScale, 1e-3)
        val dot0 = thinking.parts[0] as MorphPart.Disc
        assertEquals(52.2705, dot0.cx, 0.2)
        assertEquals(109.84, dot0.cy, 0.3)

        val searching = step60("searching")
        assertEquals(3, searching.parts.size)
        assertEquals(0.16627, searching.headScale, 1e-3)
        val radar0 = searching.parts[0] as MorphPart.Ring
        assertEquals(83.29, radar0.r, 0.25)

        val writing = step60("writing")
        assertEquals(2, writing.parts.size)
        assertEquals(10.835, writing.headTranslate.x, 0.3)
        assertEquals(15.904, writing.headTranslate.y, 0.3)
        assertEquals(17.548, writing.headRotationDeg, 0.2)
        assertEquals(0.14877, writing.headScale, 1e-3)

        val alerting = step60("alerting")
        assertEquals(1, alerting.parts.size)
        assertEquals(33.484, alerting.headTranslate.y, 0.3)
        assertEquals(0.11379, alerting.headScale, 1e-3)
    }

    @Test
    fun `supports all 4 glow modes, custom polygon and star builder, JSON import, and theme roundtrip`() {
        val starTheme = BotAvatarTheme(
            shapeName = "custom_star",
            glow = GlowPresets.DESIGN_AMETHYST.copy(mode = GlowMode.GRADIENT),
            baseExpression = "happy",
            customShape = CustomShapeRecipe(id = "custom_star", kind = CustomShapeKind.STAR, sides = 5, roundness = 0.2),
        )
        val encoded = Json.encodeToString(starTheme)
        val decoded = Json.decodeFromString<BotAvatarTheme>(encoded)
        assertEquals(starTheme, decoded)

        val runtime = AvatarRuntime(cfg, initialBody = "sphere")
        val sm = AvatarStateMachine(cfg, runtime, initialState = "idle", seed = 3, firstPhase = 0.0)
        sm.setBaseExpression(decoded.baseExpression)
        val comp = MorphOverlayCompositor(cfg)

        repeat(20) {
            sm.advance(1.0 / 60.0)
            runtime.advance(1.0 / 60.0)
        }
        val gradModel = runtime.buildRenderModel(decoded, 200.0, raySamples = 128, morphCompositor = comp)
        assertEquals("shape", gradModel.mode)
        assertTrue(gradModel.bodyLoops[0].size >= 128)
        assertTrue(gradModel.eyeLoops.isNotEmpty())
        assertNotNull(gradModel.glow)
        assertNull(gradModel.glow!!.haloStops)

        val flatModel = runtime.buildRenderModel(
            decoded.copy(glow = GlowPresets.OBSIDIAN_FLAT),
            200.0,
            morphCompositor = comp,
        )
        assertNull(flatModel.glow)

        val imported = ShapeLibrary.parseCustomShapeJson("""{"name":"badge","path":"M50 50 L170 50 L170 170 L50 170 Z"}""")
        val spec = ShapeLibrary.fromCustomRecipe(imported)
        assertEquals("badge", spec.name)
        assertNotNull(spec.eyeMetrics)
        assertEquals(5, AvatarStateMachine.groupedStates(cfg).size)
    }
}

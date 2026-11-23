package com.mobilebot.avatar

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import kotlin.math.PI

@Serializable
data class Vec2(val x: Double, val y: Double)

@Serializable
data class Vec3(val x: Double, val y: Double, val z: Double)

@Serializable
data class ClipWorkArea(val start: Double = 0.0, val end: Double = 0.0)

@Serializable
data class ClipInspectSpec(val bias: Double? = null, val follow: Boolean? = null)

@Serializable
data class RawKeyframe(
    val t: Double,
    val v: JsonElement,
    val ease: List<Double>? = null,
    val cut: Boolean? = null,
)

@Serializable
data class RawClip(
    val name: String,
    val duration: Double,
    val body: String? = "sphere",
    val squashAnchor: Double = 0.0,
    val workArea: ClipWorkArea? = null,
    val inspect: ClipInspectSpec? = null,
    val tracks: Map<String, List<RawKeyframe>> = emptyMap(),
)

@Serializable
data class StateDefinition(
    val clips: List<String> = emptyList(),
    val compactClips: List<String>? = null,
    val face: String? = null,
    val morph: String? = null,
    val next: String? = null,
    val holdSeconds: Double? = null,
)

@Serializable
data class LifecycleGroup(
    val label: String,
    val states: List<String>,
)

@Serializable
data class RawEyeDescriptor(
    val off: List<Double>,
    val tilt: Double = 0.0,
    val wid: Double = 0.0,
    val lidY: Double = 1.0,
    val oval: List<Double> = listOf(0.0, 0.0),
    val ovalMix: Double = 0.0,
    val pts: List<List<Double>> = emptyList(),
    val path: List<Double>? = null,
)

@Serializable
data class EyeBasis(
    val M: List<Double>,
    val T: List<Double>,
    val C: List<Double>,
)

@Serializable
data class EyesConfig(
    val basis: List<EyeBasis>,
    val mirror: List<Boolean>,
    val baseEulerDeg: List<Double>,
    val spineSamples: Int = 21,
    val pathSegments: Int = 18,
    val defaultWidth: Double = 0.26,
    val happyWidth: Double = 0.1305,
)

@Serializable
data class ShapeEyeMetrics(
    val width: Double,
    val height: Double,
    val gap: Double,
    val shiftY: Double,
)

@Serializable
data class ShapesRegistry(
    val names: List<String>,
    val eyeMetrics: Map<String, ShapeEyeMetrics> = emptyMap(),
    val aliases: Map<String, String> = emptyMap(),
)

@Serializable
data class DurationsConfig(
    val blink: Double = 0.26,
    val morph: Double = 0.28,
    val lidMorph: Double = 0.35,
    val blinkClose: Double = 0.07083333333333333,
    val blinkHold: Double = 0.03333333333333333,
    val blinkOvershoot: Double = 1.06,
)

@Serializable
data class EaseConfig(
    val nr: List<Double>,
    val tb: List<Double>,
    val dx: List<Double>,
    val vx: List<Double>,
)

@Serializable
data class GazeConfig(
    val Yb: Double = 0.14,
    val Zb: Double = 0.55,
    val Qb: Map<String, Double> = emptyMap(),
    val Jb: Double = 2.0,
    val rxSphere: Double = 14.0,
    val rySphere: Double = 18.0,
    val rxShape: Double = 19.0,
    val ryShape: Double = 26.0,
    val pxSphere: Double = 0.03,
    val pySphere: Double = 0.024,
    val pxShape: Double = 0.07,
    val pyShape: Double = 0.055,
)

@Serializable
data class RuntimeConfig(
    val zoomDefault: Double = 0.6,
    val lookDuration: Double = 0.5,
    val maxAdvance: Double = 0.1,
    val bodySpringFreq: Double = 10.0,
    val bodyWeightEps: Double = 0.0001,
    val morphHideEyes: Double = 0.5,
    val gazeSnap: Double = 0.001,
    val restClipDuration: Double = 10.0,
)

@Serializable
data class EyesConstantsConfig(
    val Eb: Double = 0.03,
    val Pb: Double = 0.6,
    val Ab: Double = 0.42,
    val Ib: Double = 20.0,
)

@Serializable
data class MorphConstantsConfig(
    val stateMap: Map<String, String>,
    val kindZoom: Map<String, Double>,
    val baseRadius: Map<String, Double>,
    val weightsFull: Double = 0.62,
    val canvasCenter: Double = 114.2705,
    val markOffset: Double = 114.5,
    val discR: Double = 22.0,
    val dotsGap: Double = 62.0,
    val liftAmp: Double = 9.0,
    val liftPeriodMs: Double = 1400.0,
    val liftBoost: Double = 1.02,
    val sendPeriodMs: Double = 1500.0,
    val receivePeriodMs: Double = 1700.0,
    val pencilPeriodMs: Double = 2500.0,
    val pencilDrawFrac: Double = 0.68,
    val pencilTrailMs: Double = 1700.0,
    val trailMinStep: Double = 2.4,
    val trailSampleMsPerFrame: Double = 120.0,
    val progressShotMs: Double = 2500.0,
    val gatherShotMs: Double = 2000.0,
    val waveOffsets: List<Double> = listOf(-2.0, -1.0, 1.0, 2.0),
    val zoomFloor: Double = 0.84,
    val zoomFloorAmt: Double = 0.22,
)

@Serializable
data class RawConstants(
    val durations: DurationsConfig,
    val ease: EaseConfig,
    val gaze: GazeConfig,
    val runtime: RuntimeConfig,
    val eyes: EyesConstantsConfig,
    val morph: MorphConstantsConfig,
)

@Serializable
data class AliasesConfig(
    val tracks: Map<String, String> = emptyMap(),
)

@Serializable
data class AvatarRecipesBundle(
    val clips: List<RawClip>,
    val states: Map<String, StateDefinition>,
    val lifecycleGroups: List<LifecycleGroup>,
    val expressions: Map<String, List<RawEyeDescriptor>>,
    val expressionNames: List<String>,
    val expressionAliases: Map<String, String>,
    val blinkBlockingExpressions: List<String>,
    val shapes: ShapesRegistry,
    val eyes: EyesConfig,
    val aliases: AliasesConfig,
    val constants: RawConstants,
)

@Serializable
data class RawShapeEntry(
    val name: String,
    val engine: String = "",
    val seat: String = "wrap",
    val size: Double? = null,
    val concave: Boolean = false,
    val path: String = "",
)

@Serializable
data class ShapeDataBundle(
    val canvasCenter: Double = 114.2705,
    val shapeCount: Int = 0,
    val shapes: List<RawShapeEntry> = emptyList(),
)

data class NumericKeyframe(
    val t: Double,
    val v: DoubleArray,
    val ease: DoubleArray,
)

data class ExpressionEvent(
    val t: Double,
    val name: String,
    val isThroughBlink: Boolean,
)

data class NormalizedClip(
    val name: String,
    val duration: Double,
    val body: String?,
    val squashAnchor: Double,
    val restTime: Double,
    val inspectBias: Double?,
    val inspectFollow: Boolean?,
    val position: List<NumericKeyframe>,
    val rotation: List<NumericKeyframe>,
    val squash: List<NumericKeyframe>,
    val zoom: List<NumericKeyframe>,
    val lids: List<NumericKeyframe>,
    val expression: List<ExpressionEvent>,
)

data class AvatarConfig(
    val bundle: AvatarRecipesBundle,
    val shapes: ShapeLibrary,
    val clipsByName: Map<String, NormalizedClip>,
    val expressions: Map<String, List<EyeDescriptor>>,
    val blinkBlocking: Set<String>,
    val expressionNames: Set<String>,
    val expressionAliases: Map<String, String>,
    val trackAliases: Map<String, String>,
    val shapeAliases: Map<String, String>,
    val shapeNames: Set<String>,
    val restClip: NormalizedClip,
    val circleRing96: List<Vec2>,
    val pencilBarPath: String,
    val bangBarPath: String,
) {
    val c: RawConstants get() = bundle.constants
    val m: MorphConstantsConfig get() = c.morph
    val xCenter: Double get() = m.canvasCenter
    val baseEulerDeg: DoubleArray = bundle.eyes.baseEulerDeg.toDoubleArray()
    val eyeBasis: List<EyeBasis> get() = bundle.eyes.basis
    val eyeMirror: List<Boolean> get() = bundle.eyes.mirror
    val defaultEyeWidth: Double get() = bundle.eyes.defaultWidth
    val spineSamples: Int get() = bundle.eyes.spineSamples
    val pathSegments: Int get() = bundle.eyes.pathSegments

    val morphShotSet: Set<String> = setOf("progress", "spawning")
    val morphShotSeconds: Map<String, Double> = mapOf("progress" to 2.5, "spawning" to 2.0)

    fun normalizeBodyName(name: String): String {
        val mapped = shapeAliases[name] ?: name
        return if (mapped in shapeNames) mapped else "sphere"
    }

    fun normalizeExpression(name: String): String {
        val clean = name.trim().lowercase()
        val mapped = expressionAliases[clean] ?: clean
        return if (mapped in expressionNames) mapped else "neutral"
    }

    fun allowsBlinkOverride(exprName: String): Boolean {
        if (exprName in blinkBlocking) return false
        val eyes = expressions[exprName] ?: return true
        return eyes.none { it.isOval }
    }

    fun isBlinkBlocking(exprName: String): Boolean = exprName in blinkBlocking

    fun clipByName(name: String): NormalizedClip =
        clipsByName[name] ?: error("No motion recipe named $name")
}

object AvatarRecipeLoader {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun loadFromResources(
        recipesStream: InputStream = AvatarRecipeLoader::class.java
            .getResourceAsStream("/avatar/avatar-recipes.json")
            ?: error("Missing /avatar/avatar-recipes.json"),
        shapesStream: InputStream = AvatarRecipeLoader::class.java
            .getResourceAsStream("/avatar/shape-data.json")
            ?: error("Missing /avatar/shape-data.json"),
    ): AvatarConfig {
        val recipesText = recipesStream.bufferedReader().use { it.readText() }
        val shapesText = shapesStream.bufferedReader().use { it.readText() }
        return fromJsonStrings(recipesText, shapesText)
    }

    fun fromJsonStrings(recipesJson: String, shapesJson: String): AvatarConfig {
        val bundle = json.decodeFromString<AvatarRecipesBundle>(recipesJson)
        val shapeData = json.decodeFromString<ShapeDataBundle>(shapesJson)
        val shapeLib = ShapeLibrary.fromBundle(shapeData, bundle.shapes)

        val easeDefault = bundle.constants.ease.nr.toDoubleArray()
        val trackAliases = bundle.aliases.tracks
        val exprNames = bundle.expressionNames.toSet()
        val exprAliases = bundle.expressionAliases

        fun normalizeExpr(raw: String): String {
            val clean = raw.trim().lowercase()
            val mapped = exprAliases[clean] ?: clean
            return if (mapped in exprNames) mapped else "neutral"
        }

        val normalizedExpressions = bundle.expressions.mapValues { (_, list) ->
            list.map { raw ->
                EyeDescriptor(
                    off = Vec2(raw.off[0], raw.off[1]),
                    tilt = raw.tilt,
                    wid = raw.wid,
                    lidY = raw.lidY,
                    oval = Vec2(raw.oval.getOrElse(0) { 0.0 }, raw.oval.getOrElse(1) { 0.0 }),
                    ovalMix = raw.ovalMix,
                    pts = raw.pts.map { Vec2(it[0], it[1]) },
                    path = raw.path?.toDoubleArray(),
                    fillRing = null,
                )
            }
        }

        val shapeNames = bundle.shapes.names.toSet()
        val shapeAliases = bundle.shapes.aliases
        val blinkDur = bundle.constants.durations.blink

        val clipsByName = bundle.clips.associate { raw ->
            val remapped = mutableMapOf<String, List<RawKeyframe>>()
            for ((k, list) in raw.tracks) {
                val canonical = trackAliases[k] ?: continue
                remapped[canonical] = list
            }

            fun numericTrack(key: String): List<NumericKeyframe> =
                (remapped[key] ?: emptyList()).map { kf ->
                    val vals = if (kf.v is JsonArray) {
                        kf.v.map { it.jsonPrimitive.double }.toDoubleArray()
                    } else {
                        doubleArrayOf()
                    }
                    val ease = if (kf.ease != null && kf.ease.size == 4) kf.ease.toDoubleArray() else easeDefault
                    NumericKeyframe(kf.t, vals, ease)
                }

            val lids = numericTrack("lids").toMutableList()
            val exprEvents = mutableListOf<ExpressionEvent>()
            var hasBlinks = false

            for (kf in remapped["expression"].orEmpty()) {
                val prim = kf.v as? JsonPrimitive
                val strVal = if (prim != null && prim.isString) prim.content else null
                if (strVal == "blink") {
                    hasBlinks = true
                    lids += NumericKeyframe(kf.t, doubleArrayOf(0.0), easeDefault)
                    lids += NumericKeyframe(kf.t + blinkDur * 0.45, doubleArrayOf(1.0), easeDefault)
                    lids += NumericKeyframe(kf.t + blinkDur, doubleArrayOf(0.0), easeDefault)
                } else {
                    val exprName = if (strVal != null) normalizeExpr(strVal) else "neutral"
                    exprEvents += ExpressionEvent(kf.t, exprName, isThroughBlink = kf.cut == false)
                }
            }
            if (hasBlinks) lids.sortBy { it.t }

            val rawBody = raw.body ?: "sphere"
            val mappedBody = shapeAliases[rawBody] ?: rawBody
            val bodyName = if (mappedBody in shapeNames) mappedBody else "sphere"

            raw.name to NormalizedClip(
                name = raw.name,
                duration = raw.duration,
                body = bodyName,
                squashAnchor = raw.squashAnchor,
                restTime = raw.workArea?.start ?: 0.0,
                inspectBias = raw.inspect?.bias?.takeIf { it.isFinite() }?.coerceIn(-1.0, 1.0),
                inspectFollow = raw.inspect?.follow,
                position = numericTrack("position"),
                rotation = numericTrack("rotation"),
                squash = numericTrack("squash"),
                zoom = numericTrack("zoom"),
                lids = lids,
                expression = exprEvents,
            )
        }

        val baseEuler = bundle.eyes.baseEulerDeg.toDoubleArray()
        val restClip = NormalizedClip(
            name = "rest",
            duration = bundle.constants.runtime.restClipDuration,
            body = null,
            squashAnchor = 0.0,
            restTime = 0.0,
            inspectBias = null,
            inspectFollow = null,
            position = emptyList(),
            rotation = listOf(NumericKeyframe(0.0, baseEuler, easeDefault)),
            squash = emptyList(),
            zoom = emptyList(),
            lids = emptyList(),
            expression = emptyList(),
        )

        val x = bundle.constants.morph.canvasCenter
        val ring96 = List(96) { idx ->
            val a = idx.toDouble() / 96.0 * (2.0 * PI)
            Vec2(x + kotlin.math.cos(a) * x, x + kotlin.math.sin(a) * x)
        }

        return AvatarConfig(
            bundle = bundle,
            shapes = shapeLib,
            clipsByName = clipsByName,
            expressions = normalizedExpressions,
            blinkBlocking = bundle.blinkBlockingExpressions.toSet(),
            expressionNames = exprNames,
            expressionAliases = exprAliases,
            trackAliases = trackAliases,
            shapeAliases = shapeAliases,
            shapeNames = shapeNames,
            restClip = restClip,
            circleRing96 = ring96,
            pencilBarPath = buildRoundedBarPath(30.0, 88.0, x),
            bangBarPath = buildBangBarPath(30.0, 17.0, 96.0, x),
        )
    }

    private fun buildRoundedBarPath(w: Double, h: Double, center: Double): String {
        val r = w / 2.0
        val top = center - h / 2.0 + r
        val bot = center + h / 2.0 - r
        return "M${center - r} ${top}A$r $r 0 0 1 ${center + r} ${top}L${center + r} ${bot}A$r $r 0 0 1 ${center - r} ${bot}Z"
    }

    private fun buildBangBarPath(topW: Double, botW: Double, h: Double, center: Double): String {
        val rTop = topW / 2.0
        val rBot = botW / 2.0
        val top = center - h / 2.0
        val bot = center + h / 2.0
        return "M${center - rTop} ${top + rTop}A$rTop $rTop 0 0 1 ${center + rTop} ${top + rTop}" +
            "L${center + rBot} ${bot - rBot}A$rBot $rBot 0 0 1 ${center - rBot} ${bot - rBot}Z"
    }
}

package com.mobilebot.avatar

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
enum class CustomShapeKind {
    POLYGON,
    STAR,
    SUPERELLIPSE,
    IMPORTED_PATH,
}

@Serializable
data class CustomShapeRecipe(
    val id: String = "custom",
    val kind: CustomShapeKind = CustomShapeKind.POLYGON,
    val sides: Int = 6,
    val roundness: Double = 0.25,
    val innerRatio: Double = 0.56,
    val exponent: Double = 2.8,
    val rawSvgPath: String = "",
)

data class AvatarShapeSpec(
    val name: String,
    val seat: String,
    val concave: Boolean,
    val outlinePoints: List<Vec2>,
    val eyeMetrics: ShapeEyeMetrics?,
)

/**
 * Holds all 25 MobileBot body silhouettes from `shape-data.json` plus procedural geometry builders
 * (`Catmull-Rom`, rounded polygons, superellipses, circle unions) so bots can customize or import shapes.
 */
class ShapeLibrary(
    val canvasCenter: Double,
    val shapesByName: Map<String, AvatarShapeSpec>,
) {
    fun getOrNull(name: String): AvatarShapeSpec? = shapesByName[name]

    fun availableNames(): List<String> = shapesByName.keys.toList()

    companion object {
        private val NUMBER_REGEX = Regex("-?\\d*\\.?\\d+(?:[eE][-+]?\\d+)?")

        fun fromBundle(shapeData: ShapeDataBundle, registry: ShapesRegistry): ShapeLibrary {
            val center = shapeData.canvasCenter
            val specs = LinkedHashMap<String, AvatarShapeSpec>()

            // Ensure "sphere" always exists as a crisp 192-point base circle.
            val circleRadius = 60.72
            val sphereRing = List(192) { idx ->
                val a = idx.toDouble() / 192.0 * AvatarMath.TAU
                Vec2(center + cos(a) * circleRadius, center + sin(a) * circleRadius)
            }
            specs["sphere"] = AvatarShapeSpec(
                name = "sphere",
                seat = "sphere",
                concave = false,
                outlinePoints = sphereRing,
                eyeMetrics = null,
            )

            val canonicalFromShapeData = mapOf(
                "blob" to "sphere",
                "heart" to "heartChubby",
                "star" to "star6",
                "flower" to "starFlower",
            )

            val registryNameSet = registry.names.toSet()
            for (entry in shapeData.shapes) {
                val canonicalName = canonicalFromShapeData[entry.name]
                    ?: if (entry.name in registryNameSet) entry.name else (registry.aliases[entry.name] ?: entry.name)
                val points = if (canonicalName == "sphere") {
                    sphereRing
                } else {
                    val parsed = parsePolylineRing(entry.path)
                    if (parsed.isEmpty()) sphereRing else centerAndNormalizeRing(parsed, center, circleRadius)
                }
                specs[canonicalName] = AvatarShapeSpec(
                    name = canonicalName,
                    seat = entry.seat,
                    concave = entry.concave,
                    outlinePoints = points,
                    eyeMetrics = registry.eyeMetrics[canonicalName],
                )
            }

            return ShapeLibrary(canvasCenter = center, shapesByName = specs)
        }

        /**
         * Extracts the outer contour ring from `shape-data.json` polygon paths (`M x y x y ... Z`).
         * Stops before any inner cutout subpath (`Z M ...`) if present.
         */
        fun parsePolylineRing(pathData: String): List<Vec2> {
            if (pathData.isBlank()) return emptyList()
            val primarySubpath = pathData.substringBefore('Z').substringBefore('z')
            val nums = NUMBER_REGEX.findAll(primarySubpath).mapNotNull { it.value.toDoubleOrNull() }.toList()
            val pts = ArrayList<Vec2>(nums.size / 2)
            var i = 0
            while (i + 1 < nums.size) {
                pts += Vec2(nums[i], nums[i + 1])
                i += 2
            }
            return pts
        }

        /**
         * Recenters a parsed polygon ring onto ([targetCenter], [targetCenter]) and normalizes its
         * max half-extent to [targetRadius] so every shape aligns cleanly with centered eyes and glow.
         */
        fun centerAndNormalizeRing(
            points: List<Vec2>,
            targetCenter: Double,
            targetRadius: Double = 60.72,
        ): List<Vec2> {
            if (points.size < 3) return points
            var minX = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            for (p in points) {
                if (p.x < minX) minX = p.x
                if (p.x > maxX) maxX = p.x
                if (p.y < minY) minY = p.y
                if (p.y > maxY) maxY = p.y
            }
            val cx = (minX + maxX) * 0.5
            val cy = (minY + maxY) * 0.5
            val maxHalf = max((maxX - minX) * 0.5, (maxY - minY) * 0.5).coerceAtLeast(1e-3)
            val scale = targetRadius / maxHalf
            return points.map { p ->
                Vec2(
                    targetCenter + (p.x - cx) * scale,
                    targetCenter + (p.y - cy) * scale,
                )
            }
        }

        // ---- Procedural shape generators (ported from `lib-shapes.js`) ----

        fun catmullRomRing(points: List<Vec2>, subdivisionsPerEdge: Int = 6): List<Vec2> {
            val n = points.size
            if (n < 3) return points
            val out = ArrayList<Vec2>(n * subdivisionsPerEdge)
            for (i in 0 until n) {
                val p0 = points[(i - 1 + n) % n]
                val p1 = points[i]
                val p2 = points[(i + 1) % n]
                val p3 = points[(i + 2) % n]
                val c1x = p1.x + (p2.x - p0.x) / 6.0
                val c1y = p1.y + (p2.y - p0.y) / 6.0
                val c2x = p2.x - (p3.x - p1.x) / 6.0
                val c2y = p2.y - (p3.y - p1.y) / 6.0
                for (s in 0 until subdivisionsPerEdge) {
                    val t = s.toDouble() / subdivisionsPerEdge
                    val u = 1.0 - t
                    val x = u * u * u * p1.x + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * p2.x
                    val y = u * u * u * p1.y + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * p2.y
                    out += Vec2(x, y)
                }
            }
            return out
        }

        fun superellipse(center: Double, rx: Double, ry: Double, exponent: Double, samples: Int = 128): List<Vec2> {
            val raw = List(samples) { idx ->
                val t = idx.toDouble() / samples * AvatarMath.TAU
                val c = cos(t)
                val s = sin(t)
                Vec2(
                    center + sign(c) * abs(c).pow(2.0 / exponent) * rx,
                    center + sign(s) * abs(s).pow(2.0 / exponent) * ry,
                )
            }
            return raw
        }

        fun circleUnion(center: Double, circles: List<Vec3>, samples: Int = 160): List<Vec2> =
            List(samples) { idx ->
                val a = idx.toDouble() / samples * AvatarMath.TAU
                val c = cos(a)
                val s = sin(a)
                var best = 0.0
                for (circle in circles) {
                    val u = circle.x - center
                    val v = circle.y - center
                    val d = c * u + s * v
                    val disc = d * d - (u * u + v * v) + circle.z * circle.z
                    if (disc > 0.0) {
                        val hit = d + sqrt(disc)
                        if (hit > best) best = hit
                    }
                }
                Vec2(center + c * best, center + s * best)
            }

        /**
         * Rounded regular/irregular N-gon (`ac` primitive from `lib-shapes.js`).
         */
        fun roundedPolygon(
            center: Double,
            sides: Int,
            radius: Double = 60.72,
            roundness: Double = 0.25,
            subdivisionsPerEdge: Int = 10,
        ): List<Vec2> {
            val n = sides.coerceIn(3, 16)
            val cornerBlend = roundness.coerceIn(0.02, 0.48)
            val vertices = List(n) { i ->
                val a = -PI / 2.0 + i.toDouble() / n * AvatarMath.TAU
                Vec2(center + cos(a) * radius, center + sin(a) * radius)
            }
            return subdivideRoundedRing(vertices, cornerBlend, subdivisionsPerEdge)
        }

        /**
         * Symmetrical multi-pointed star polygon (`star` generator).
         */
        fun starPolygon(
            center: Double,
            pointsCount: Int,
            outerRadius: Double = 64.0,
            innerRadius: Double = 36.0,
            roundness: Double = 0.2,
        ): List<Vec2> {
            val spikes = pointsCount.coerceIn(3, 12)
            val total = spikes * 2
            val vertices = List(total) { i ->
                val a = -PI / 2.0 + i.toDouble() / total * AvatarMath.TAU
                val r = if (i % 2 == 0) outerRadius else innerRadius
                Vec2(center + cos(a) * r, center + sin(a) * r)
            }
            return subdivideRoundedRing(vertices, roundness.coerceIn(0.02, 0.45), 6)
        }

        private fun subdivideRoundedRing(
            vertices: List<Vec2>,
            cornerBlend: Double,
            samplesPerCorner: Int,
        ): List<Vec2> {
            val n = vertices.size
            val out = ArrayList<Vec2>(n * (samplesPerCorner + 1))
            for (i in 0 until n) {
                val prev = vertices[(i - 1 + n) % n]
                val curr = vertices[i]
                val next = vertices[(i + 1) % n]
                val a = Vec2(curr.x + (prev.x - curr.x) * cornerBlend, curr.y + (prev.y - curr.y) * cornerBlend)
                val b = Vec2(curr.x + (next.x - curr.x) * cornerBlend, curr.y + (next.y - curr.y) * cornerBlend)
                for (s in 0..samplesPerCorner) {
                    val t = s.toDouble() / samplesPerCorner
                    val u = 1.0 - t
                    out += Vec2(
                        u * u * a.x + 2.0 * u * t * curr.x + t * t * b.x,
                        u * u * a.y + 2.0 * u * t * curr.y + t * t * b.y,
                    )
                }
            }
            return out
        }

        fun computeBoundingEyeMetrics(outline: List<Vec2>, canvasCenter: Double): ShapeEyeMetrics {
            if (outline.isEmpty()) return ShapeEyeMetrics(0.62, 0.62, 0.28, 0.0)
            var minX = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            for (p in outline) {
                if (p.x < minX) minX = p.x
                if (p.x > maxX) maxX = p.x
                if (p.y < minY) minY = p.y
                if (p.y > maxY) maxY = p.y
            }
            val diameter = 121.44
            val w = ((maxX - minX) / diameter).coerceIn(0.45, 0.95)
            val h = ((maxY - minY) / diameter).coerceIn(0.45, 0.95)
            val shiftY = (((minY + maxY) * 0.5 - canvasCenter) / diameter).coerceIn(-0.18, 0.18)
            return ShapeEyeMetrics(width = w, height = h, gap = 0.28, shiftY = shiftY)
        }

        private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

        fun fromCustomRecipe(recipe: CustomShapeRecipe, canvasCenter: Double = 114.2705): AvatarShapeSpec {
            val outline = when (recipe.kind) {
                CustomShapeKind.POLYGON -> roundedPolygon(canvasCenter, recipe.sides, 60.72, recipe.roundness)
                CustomShapeKind.STAR -> starPolygon(canvasCenter, recipe.sides, 64.0, (64.0 * recipe.innerRatio).coerceIn(20.0, 56.0), recipe.roundness)
                CustomShapeKind.SUPERELLIPSE -> superellipse(canvasCenter, 60.72, 60.72, recipe.exponent.coerceIn(1.2, 6.0))
                CustomShapeKind.IMPORTED_PATH -> {
                    val parsed = parsePolylineRing(recipe.rawSvgPath)
                    if (parsed.size >= 8) parsed else roundedPolygon(canvasCenter, recipe.sides, 60.72, recipe.roundness)
                }
            }
            return AvatarShapeSpec(
                name = recipe.id,
                seat = "custom",
                concave = recipe.kind == CustomShapeKind.STAR,
                outlinePoints = outline,
                eyeMetrics = computeBoundingEyeMetrics(outline, canvasCenter),
            )
        }

        fun parseCustomShapeJson(rawJson: String, canvasCenter: Double = 114.2705): CustomShapeRecipe {
            val trimmed = rawJson.trim()
            if (trimmed.startsWith("M", ignoreCase = true)) {
                return CustomShapeRecipe(id = "imported_path", kind = CustomShapeKind.IMPORTED_PATH, rawSvgPath = trimmed)
            }
            val obj = lenientJson.parseToJsonElement(trimmed).jsonObject
            return if ("path" in obj && "kind" !in obj) {
                val entry = lenientJson.decodeFromString<RawShapeEntry>(trimmed)
                CustomShapeRecipe(
                    id = entry.name.ifBlank { "imported_shape" },
                    kind = CustomShapeKind.IMPORTED_PATH,
                    rawSvgPath = entry.path,
                )
            } else {
                lenientJson.decodeFromString<CustomShapeRecipe>(trimmed)
            }
        }
    }
}

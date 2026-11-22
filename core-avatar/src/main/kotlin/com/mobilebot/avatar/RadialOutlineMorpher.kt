package com.mobilebot.avatar

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@Serializable
enum class GlowMode {
    FLAT,
    GRADIENT,
    HALO,
    BREATH,
}

@Serializable
data class GlowConfig(
    val inner: DoubleArray,
    val mid: DoubleArray,
    val rim: DoubleArray,
    val halo: Double = 0.0,
    val mode: GlowMode = if (halo > 0.0) GlowMode.HALO else GlowMode.GRADIENT,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is GlowConfig) return false
        return inner.contentEquals(other.inner) &&
            mid.contentEquals(other.mid) &&
            rim.contentEquals(other.rim) &&
            halo == other.halo &&
            mode == other.mode
    }

    override fun hashCode(): Int {
        var result = inner.contentHashCode()
        result = 31 * result + mid.contentHashCode()
        result = 31 * result + rim.contentHashCode()
        result = 31 * result + halo.hashCode()
        result = 31 * result + mode.hashCode()
        return result
    }
}

object GlowPresets {
    val GROK_BLUE = GlowConfig(
        inner = doubleArrayOf(0.94, 0.95, 1.0),
        mid = doubleArrayOf(0.45, 0.58, 0.92),
        rim = doubleArrayOf(0.10, 0.14, 0.28),
        halo = 0.80,
        mode = GlowMode.HALO,
    )
    val CODER_EMERALD = GlowConfig(
        inner = doubleArrayOf(0.88, 1.0, 0.96),
        mid = doubleArrayOf(0.18, 0.72, 0.60),
        rim = doubleArrayOf(0.05, 0.18, 0.16),
        halo = 0.75,
        mode = GlowMode.HALO,
    )
    val DESIGN_AMETHYST = GlowConfig(
        inner = doubleArrayOf(0.98, 0.90, 1.0),
        mid = doubleArrayOf(0.68, 0.36, 0.85),
        rim = doubleArrayOf(0.18, 0.08, 0.25),
        halo = 0.85,
        mode = GlowMode.BREATH,
    )
    val SUNSET_AMBER = GlowConfig(
        inner = doubleArrayOf(1.0, 0.96, 0.88),
        mid = doubleArrayOf(0.95, 0.56, 0.22),
        rim = doubleArrayOf(0.32, 0.11, 0.05),
        halo = 0.72,
        mode = GlowMode.GRADIENT,
    )
    val OBSIDIAN_FLAT = GlowConfig(
        inner = doubleArrayOf(0.16, 0.18, 0.24),
        mid = doubleArrayOf(0.12, 0.13, 0.18),
        rim = doubleArrayOf(0.07, 0.08, 0.12),
        halo = 0.0,
        mode = GlowMode.FLAT,
    )
}

data class GradientStopSpec(
    val offset: Float,
    val argb: Int,
)

data class GlowRenderSpec(
    val center: Vec2,
    val radiusX: Double,
    val radiusY: Double,
    val bodyStops: List<GradientStopSpec>,
    val haloStops: List<GradientStopSpec>?,
    val haloScale: Double,
)

/**
 * Generates pseudo-3D radial fill (49 stops) and optional breathing outer halo (`TT` / `AT`).
 */
object GlowCalculator {
    private const val BODY_STEPS = 48
    private const val HALO_STEPS = 11
    private const val HALO_RATIO = 0.055

    fun compute(
        glow: GlowConfig,
        midT: Double,
        center: Vec2,
        radius: Double,
        squash: Vec2,
        includeHalo: Boolean = true,
    ): GlowRenderSpec? {
        if (glow.mode == GlowMode.FLAT) return null
        val breathScale = if (glow.mode == GlowMode.BREATH) 0.72 + 0.28 * midT else 1.0
        val effectiveHalo = glow.halo * breathScale
        val midStop = 0.42 + 0.16 * midT
        val bodyStops = ArrayList<GradientStopSpec>(BODY_STEPS + 1)
        for (i in 0..BODY_STEPS) {
            val l = 1.0 - (1.0 - i.toDouble() / BODY_STEPS).pow(2.0)
            val rgb = sampleGlowColor(glow, midStop, l)
            bodyStops += GradientStopSpec(l.toFloat(), rgbToArgb(rgb[0], rgb[1], rgb[2], 1.0))
        }

        val showHalo = includeHalo && effectiveHalo > 0.0 && (glow.mode == GlowMode.HALO || glow.mode == GlowMode.BREATH)
        val haloStops = if (showHalo) {
            val list = ArrayList<GradientStopSpec>(HALO_STEPS + 1)
            for (i in 0..HALO_STEPS) {
                val l = HALO_RATIO * i / HALO_STEPS
                val alpha = min(1.0, effectiveHalo * (1.0 - AvatarMath.smoothstepRange(0.0, HALO_RATIO, l)))
                val offset = (1.0 + l) / (1.0 + HALO_RATIO)
                list += GradientStopSpec(
                    offset.toFloat(),
                    rgbToArgb(glow.rim[0], glow.rim[1], glow.rim[2], alpha),
                )
            }
            list
        } else {
            null
        }

        return GlowRenderSpec(
            center = center,
            radiusX = abs(squash.x) * radius,
            radiusY = abs(squash.y) * radius,
            bodyStops = bodyStops,
            haloStops = haloStops,
            haloScale = 1.0 + HALO_RATIO * (if (glow.mode == GlowMode.BREATH) (0.95 + 0.25 * midT) else 1.0),
        )
    }

    private fun sampleGlowColor(glow: GlowConfig, midStop: Double, t: Double): DoubleArray {
        val r = AvatarMath.smoothstepRange(0.12, midStop, t)
        val o = AvatarMath.smoothstepRange(midStop, 0.93, t)
        val rimDarken = 0.9 + 0.1 * max(0.0, 1.0 - t * t).pow(0.225)
        return DoubleArray(3) { c ->
            val midMix = glow.inner[c] + (glow.mid[c] - glow.inner[c]) * r
            (midMix + (glow.rim[c] - midMix) * o) * rimDarken
        }
    }

    fun rgbToArgb(r: Double, g: Double, b: Double, a: Double): Int {
        val ai = (AvatarMath.clamp(a, 0.0, 1.0) * 255.0).roundToInt()
        val ri = (AvatarMath.clamp(r, 0.0, 1.0) * 255.0).roundToInt()
        val gi = (AvatarMath.clamp(g, 0.0, 1.0) * 255.0).roundToInt()
        val bi = (AvatarMath.clamp(b, 0.0, 1.0) * 255.0).roundToInt()
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    private fun abs(v: Double): Double = kotlin.math.abs(v)
}

/**
 * Radial star-outline sampler & interpolator (`gM` / `kM` / `Th` / `SM`) supporting 192 or 96 ray budgets.
 */
object RadialOutlineMorpher {
    private const val ANGLE_BUCKETS = 720
    private const val EPS_PARALLEL = 1e-12
    private const val EPS_RAY = 1e-9
    private const val EPS_DEDUP = 1e-7

    private val baseAngles192 = uniformAngles(192)
    private val baseAngles96 = uniformAngles(96)

    fun uniformAngles(count: Int): DoubleArray =
        DoubleArray(count) { idx -> idx.toDouble() / count * AvatarMath.TAU }

    fun baseAnglesForCount(rayCount: Int): DoubleArray = when (rayCount) {
        96 -> baseAngles96
        192 -> baseAngles192
        else -> uniformAngles(rayCount)
    }

    fun angleFrom(center: Vec2, x: Double, y: Double): Double {
        val a = atan2(y - center.y, x - center.x)
        return if (a < 0.0) a + AvatarMath.TAU else a
    }

    fun ellipseRing(center: Vec2, rx: Double, ry: Double, count: Int): List<Vec2> =
        List(count) { idx ->
            val a = idx.toDouble() / count * AvatarMath.TAU
            val c = cos(a)
            val s = sin(a)
            val rad = if (rx == 0.0 || ry == 0.0) 0.0 else 1.0 / hypot(c / rx, s / ry)
            Vec2(center.x + c * rad, center.y + s * rad)
        }

    fun buildAngleTable(baseAngles: DoubleArray, rings: List<List<Vec2>>, center: Vec2): DoubleArray {
        val all = ArrayList<Double>(baseAngles.size + rings.sumOf { it.size })
        for (a in baseAngles) all += a
        for (ring in rings) {
            for (p in ring) all += angleFrom(center, p.x, p.y)
        }
        all.sort()
        val deduped = ArrayList<Double>(all.size)
        for (a in all) {
            if (deduped.isEmpty() || a - deduped.last() > EPS_DEDUP) {
                deduped += a
            }
        }
        return deduped.toDoubleArray()
    }

    /**
     * Resamples a polygon outline along [angles] using 720 spatial angle buckets (`gM`).
     */
    fun resampleByRays(rings: List<List<Vec2>>, center: Vec2, angles: DoubleArray): List<Vec2> {
        val buckets = Array(ANGLE_BUCKETS) { ArrayList<Pair<Vec2, Vec2>>() }
        for (ring in rings) {
            val n = ring.size
            for (i in 0 until n) {
                val p1 = ring[i]
                val p2 = ring[(i + 1) % n]
                val a1 = angleFrom(center, p1.x, p1.y)
                var da = angleFrom(center, p2.x, p2.y) - a1
                if (da > PI) da -= AvatarMath.TAU
                if (da < -PI) da += AvatarMath.TAU
                val lo = floor((if (da < 0.0) a1 + da else a1) / AvatarMath.TAU * ANGLE_BUCKETS).toInt() - 1
                val hi = floor((if (da < 0.0) a1 else a1 + da) / AvatarMath.TAU * ANGLE_BUCKETS).toInt() + 1
                for (b in lo..hi) {
                    val idx = ((b % ANGLE_BUCKETS) + ANGLE_BUCKETS) % ANGLE_BUCKETS
                    buckets[idx] += p1 to p2
                }
            }
        }

        val radii = DoubleArray(angles.size) { idx ->
            val rayAngle = angles[idx]
            val dx = cos(rayAngle)
            val dy = sin(rayAngle)
            val bucketIdx = floor(rayAngle / AvatarMath.TAU * ANGLE_BUCKETS).toInt() % ANGLE_BUCKETS
            var best = Double.NaN
            for ((p1, p2) in buckets[bucketIdx]) {
                val sx = p2.x - p1.x
                val sy = p2.y - p1.y
                val det = dx * sy - dy * sx
                if (kotlin.math.abs(det) < EPS_PARALLEL) continue
                val ox = p1.x - center.x
                val oy = p1.y - center.y
                val dist = (ox * sy - oy * sx) / det
                val segT = (ox * dy - oy * dx) / det
                if (dist >= 0.0 && segT >= -EPS_RAY && segT <= 1.0 + EPS_RAY && !(dist <= best)) {
                    best = dist
                }
            }
            best
        }

        fillNanRadii(radii)
        return List(angles.size) { idx ->
            val r = radii[idx]
            val a = angles[idx]
            Vec2(center.x + cos(a) * r, center.y + sin(a) * r)
        }
    }

    /**
     * Star-resamples an arbitrary point loop around [center] along [angles] (`kM`).
     */
    fun resampleStar(ring: List<Vec2>, center: Vec2, angles: DoubleArray): List<Vec2> {
        if (ring.isEmpty()) return emptyList()
        data class PolarPt(val angle: Double, val reach: Double)
        val sorted = ring.map { PolarPt(angleFrom(center, it.x, it.y), hypot(it.x - center.x, it.y - center.y)) }
            .sortedBy { it.angle }
        val n = sorted.size
        return List(angles.size) { idx ->
            val targetAngle = angles[idx]
            var nextIdx = sorted.indexOfFirst { it.angle >= targetAngle }
            if (nextIdx < 0) nextIdx = 0
            val pNext = sorted[nextIdx]
            val pPrev = sorted[(nextIdx - 1 + n) % n]
            val span = (pNext.angle - pPrev.angle + AvatarMath.TAU) % AvatarMath.TAU
            val reach = if (span == 0.0) {
                pNext.reach
            } else {
                val t = ((targetAngle - pPrev.angle + AvatarMath.TAU) % AvatarMath.TAU) / span
                pPrev.reach + (pNext.reach - pPrev.reach) * t
            }
            Vec2(center.x + cos(targetAngle) * reach, center.y + sin(targetAngle) * reach)
        }
    }

    fun blendWeighted(weightedOutlines: List<Pair<List<Vec2>, Double>>): List<Vec2> {
        if (weightedOutlines.isEmpty()) return emptyList()
        val totalWeight = weightedOutlines.sumOf { it.second }
        val first = weightedOutlines[0].first
        if (totalWeight == 0.0) return first
        return List(first.size) { idx ->
            var sx = 0.0
            var sy = 0.0
            for ((pts, w) in weightedOutlines) {
                sx += pts[idx].x * w
                sy += pts[idx].y * w
            }
            Vec2(sx / totalWeight, sy / totalWeight)
        }
    }

    fun lerpOutlines(from: List<Vec2>, to: List<Vec2>, t: Double): List<Vec2> =
        List(min(from.size, to.size)) { i -> AvatarMath.lerpVec2(from[i], to[i], t) }

    private fun fillNanRadii(radii: DoubleArray) {
        val valid = ArrayList<Int>(radii.size)
        for (i in radii.indices) {
            if (!radii[i].isNaN()) valid += i
        }
        if (valid.isEmpty()) {
            radii.fill(0.0)
            return
        }
        val n = radii.size
        for (i in radii.indices) {
            if (!radii[i].isNaN()) continue
            val next = valid.firstOrNull { it > i } ?: (valid.first() + n)
            val prev = valid.lastOrNull { it < i } ?: (valid.last() - n)
            val t = (i - prev).toDouble() / (next - prev).toDouble()
            val prevIdx = ((prev % n) + n) % n
            val nextIdx = next % n
            radii[i] = radii[prevIdx] * (1.0 - t) + radii[nextIdx] * t
        }
    }
}

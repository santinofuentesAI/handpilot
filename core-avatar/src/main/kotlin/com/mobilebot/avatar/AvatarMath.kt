package com.mobilebot.avatar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

object AvatarMath {
    const val TAU: Double = PI * 2.0
    const val DEG: Double = PI / 180.0
    const val SPRING_DT: Double = 1.0 / 120.0

    fun clamp(v: Double, lo: Double, hi: Double): Double = min(hi, max(lo, v))
    fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t
    fun lerpVec2(a: Vec2, b: Vec2, t: Double): Vec2 = Vec2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    fun distSq(a: Vec2, b: Vec2): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        return dx * dx + dy * dy
    }

    fun smoothstep01(e: Double): Double {
        val t = clamp(e, 0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    fun smoothstepRange(a: Double, b: Double, v: Double): Double {
        val t = clamp((v - a) / (b - a), 0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    fun easeInOutCubic(t: Double): Double =
        if (t < 0.5) 4.0 * t * t * t else 1.0 - (-2.0 * t + 2.0).pow(3.0) / 2.0

    fun easeOutCubic(t: Double): Double = 1.0 - (1.0 - t).pow(3.0)

    fun easeOutBack(t: Double): Double =
        1.0 + 2.70158 * (t - 1.0).pow(3.0) + 1.70158 * (t - 1.0).pow(2.0)

    fun fract(v: Double): Double = ((v % 1.0) + 1.0) % 1.0

    fun wrapAngleSigned(a: Double): Double = a - TAU * round(a / TAU)

    fun wrapAnglePositive(a: Double): Double {
        val t = a % TAU
        return if (t < 0.0) t + TAU else t
    }

    fun sinSquaredWindow(t: Double, t0: Double, t1: Double): Double {
        if (t <= t0 || t >= t1) return 0.0
        val s = sin(PI * (t - t0) / (t1 - t0))
        return s * s
    }

    fun pointToSegmentDistance(p: Vec2, a: Vec2, b: Vec2): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        val proj = if (lenSq > 0.0) clamp(((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq, 0.0, 1.0) else 0.0
        val rx = (p.x - a.x) - dx * proj
        val ry = (p.y - a.y) - dy * proj
        return sqrt(rx * rx + ry * ry)
    }

    private fun bezierSample(u: Double, c1: Double, c2: Double): Double {
        val r = 1.0 - u
        return 3.0 * r * r * u * c1 + 3.0 * r * u * u * c2 + u * u * u
    }

    private fun bezierSlope(u: Double, c1: Double, c2: Double): Double {
        val r = 1.0 - u
        return 3.0 * r * r * c1 + 6.0 * r * u * (c2 - c1) + 3.0 * u * u * (1.0 - c2)
    }

    /**
     * Newton-Raphson solver for cubic-bezier easing curves (supports overshoot outside [0, 1]).
     */
    fun solveCubicBezier(xTarget: Double, ease: DoubleArray): Double {
        val x1 = ease[0]
        val y1 = ease[1]
        val x2 = ease[2]
        val y2 = ease[3]
        var u = xTarget
        for (iter in 0 until 8) {
            val err = bezierSample(u, x1, x2) - xTarget
            val slope = bezierSlope(u, x1, x2)
            if (abs(err) < 1e-6 || abs(slope) < 1e-6) break
            u = clamp(u - err / slope, 0.0, 1.0)
        }
        return bezierSample(u, y1, y2)
    }

    /**
     * Mulberry32 seeded PRNG matching `tc()` in the procedural avatar engine.
     */
    fun seededPrng(seed: Int): () -> Double {
        var s = seed
        return {
            s += 0x6D2B79F5
            var t = (s xor (s ushr 15)) * (s or 1)
            t = t xor (t + (t xor (t ushr 7)) * (t or 61))
            ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
        }
    }

    fun <T> shuffleAvoidingRepeat(items: List<T>, rng: () -> Double, previous: T?): MutableList<T> {
        val copy = items.toMutableList()
        for (i in copy.size - 1 downTo 1) {
            val j = floor(rng() * (i + 1)).toInt()
            val tmp = copy[i]
            copy[i] = copy[j]
            copy[j] = tmp
        }
        if (previous != null) {
            val firstNonRepeat = copy.indexOfFirst { it != previous }
            if (firstNonRepeat > 0) {
                val tmp = copy[0]
                copy[0] = copy[firstNonRepeat]
                copy[firstNonRepeat] = tmp
            }
        }
        return copy
    }

    // ---- Quaternions & 3x3 Rotation ----

    fun quatMul(a: DoubleArray, b: DoubleArray): DoubleArray = doubleArrayOf(
        a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
        a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
        a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
        a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0],
    )

    fun axisAngleQuat(ax: Double, ay: Double, az: Double, rad: Double): DoubleArray {
        val s = sin(rad / 2.0)
        return doubleArrayOf(cos(rad / 2.0), ax * s, ay * s, az * s)
    }

    /** Euler radians (rx, ry, rz) -> quaternion `Qz * Qy * Qx`. */
    fun eulerToQuat(rx: Double, ry: Double, rz: Double): DoubleArray =
        quatMul(
            axisAngleQuat(0.0, 0.0, 1.0, rz),
            quatMul(axisAngleQuat(0.0, 1.0, 0.0, ry), axisAngleQuat(1.0, 0.0, 0.0, rx)),
        )

    fun quatToMat3(q: DoubleArray): DoubleArray {
        val w = q[0]
        val x = q[1]
        val y = q[2]
        val z = q[3]
        return doubleArrayOf(
            1.0 - 2.0 * (y * y + z * z), 2.0 * (x * y - w * z), 2.0 * (x * z + w * y),
            2.0 * (x * y + w * z), 1.0 - 2.0 * (x * x + z * z), 2.0 * (y * z - w * x),
            2.0 * (x * z - w * y), 2.0 * (y * z + w * x), 1.0 - 2.0 * (x * x + y * y),
        )
    }

    fun mat3MulVec(m: DoubleArray, v: List<Double>): DoubleArray = doubleArrayOf(
        m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
        m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
        m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
    )

    fun springSubsteps(dt: Double): Int = max(1, kotlin.math.ceil(dt / SPRING_DT).toInt())
}

/**
 * Critically/custom-damped 120 Hz semi-implicit Euler spring (`Eo`).
 */
data class SpringState(
    var x: Double = 0.0,
    var v: Double = 0.0,
    var target: Double = 0.0,
) {
    fun step(omega: Double, zeta: Double, dt: Double) {
        v += (-2.0 * zeta * omega * v - omega * omega * (x - target)) * dt
        x += v * dt
        if (!x.isFinite() || !v.isFinite()) {
            x = target
            v = 0.0
        }
    }

    fun stepSubstepped(omega: Double, zeta: Double, totalDt: Double) {
        val steps = AvatarMath.springSubsteps(totalDt)
        val subDt = totalDt / steps
        repeat(steps) { step(omega, zeta, subDt) }
    }

    fun snapToTarget() {
        x = target
        v = 0.0
    }
}

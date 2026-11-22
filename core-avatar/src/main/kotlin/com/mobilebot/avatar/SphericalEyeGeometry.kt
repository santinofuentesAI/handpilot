package com.mobilebot.avatar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class EyeDescriptor(
    val off: Vec2,
    val tilt: Double,
    val wid: Double,
    val lidY: Double,
    val oval: Vec2,
    val ovalMix: Double,
    val pts: List<Vec2>,
    val path: DoubleArray?,
    val fillRing: List<Vec2>?,
) {
    val isOval: Boolean get() = oval.x > 1e-4 && oval.y > 1e-4
}

sealed interface PathSeg {
    val to: Vec2

    data class Line(override val to: Vec2) : PathSeg
    data class Arc(override val to: Vec2, val radii: Vec2, val sweep: Double) : PathSeg
}

/**
 * Facial expression & blink machine (`Bb` / `createFace`), plus SDF eye contour tracer (`sT`/`cT`/`UM`)
 * and 3D sphere projection + squash/cutout geometry (`ST`/`RM`/`$M`/`OM`).
 */
class FaceMachine(private val cfg: AvatarConfig) {
    private enum class TransitionKind { MORPH, LID_MORPH, BLINK }
    private enum class MorphPath { OVAL, SPINE, STADIUM }

    private data class ActiveTransition(
        val kind: TransitionKind,
        val path: MorphPath,
        val fromInspect: Double,
        val toName: String,
        val from: List<EyeDescriptor>,
        val to: List<EyeDescriptor>,
        var t: Double,
        val dur: Double,
        var isHeld: Boolean = false,
    )

    var name: String = "neutral"
        private set

    private var settledEyes: List<EyeDescriptor> =
        cfg.expressions.getValue("neutral").map { it.copy(ovalMix = 0.0) }
    private var settledInspect: Double = 0.0
    private var active: ActiveTransition? = null

    val isMorphing: Boolean
        get() = active != null && active?.kind != TransitionKind.BLINK && active?.isHeld != true

    fun currentEyes(): List<EyeDescriptor> {
        val tr = active ?: return settledEyes
        return when (tr.kind) {
            TransitionKind.BLINK -> tr.from
            TransitionKind.MORPH -> {
                val u = AvatarMath.solveCubicBezier(AvatarMath.clamp(tr.t / tr.dur, 0.0, 1.0), cfg.c.ease.tb.toDoubleArray())
                List(2) { idx ->
                    when (tr.path) {
                        MorphPath.OVAL -> SphericalEyeGeometry.lerpOval(tr.from[idx], tr.to[idx], u, cfg)
                        MorphPath.SPINE -> SphericalEyeGeometry.lerpSpine(tr.from[idx], tr.to[idx], u, cfg)
                        MorphPath.STADIUM -> SphericalEyeGeometry.lerpStadium(tr.from[idx], tr.to[idx], u, cfg)
                    }
                }
            }
            TransitionKind.LID_MORPH -> {
                val f = min(tr.t / tr.dur, 1.0)
                val (u1, u2) = phaseWindow(isBlink = false, tr.dur)
                when {
                    f < u1 -> tr.from.map { SphericalEyeGeometry.applyLidClosure(it, AvatarMath.smoothstep01(f / u1), cfg) }
                    f <= u2 -> tr.to.map { it.copy(wid = 0.0, oval = Vec2(0.0, 0.0)) }
                    else -> {
                        val openAmt = openOvershoot((f - u2) / max(1e-6, 1.0 - u2))
                        tr.to.map { SphericalEyeGeometry.applyLidClosure(it, 1.0 - openAmt, cfg) }
                    }
                }
            }
        }
    }

    fun inspectWeight(): Double {
        val tr = active ?: return settledInspect
        if (tr.kind == TransitionKind.BLINK) return tr.fromInspect
        val fromW = tr.fromInspect
        val toW = if (tr.toName == "inspecting") 1.0 else 0.0
        if (tr.kind == TransitionKind.MORPH) {
            val u = AvatarMath.solveCubicBezier(AvatarMath.clamp(tr.t / tr.dur, 0.0, 1.0), cfg.c.ease.tb.toDoubleArray())
            return fromW + (toW - fromW) * u
        }
        val f = min(tr.t / tr.dur, 1.0)
        val (u1, u2) = phaseWindow(isBlink = false, tr.dur)
        return when {
            f <= u1 -> fromW
            f < u2 -> 0.0
            else -> toW
        }
    }

    fun blinkAmount(): Double? {
        val tr = active
        if (tr == null || tr.kind != TransitionKind.BLINK || tr.isHeld) return null
        val f = min(tr.t / tr.dur, 1.0)
        val (u1, u2) = phaseWindow(isBlink = true, tr.dur)
        val amt = when {
            f < u1 -> AvatarMath.smoothstep01(f / u1)
            f <= u2 -> 1.0
            else -> 1.0 - AvatarMath.smoothstep01((f - u2) / max(1e-6, 1.0 - u2))
        }
        return AvatarMath.clamp(amt, 0.0, 1.0)
    }

    fun morph(targetName: String) {
        val from = currentEyes().map { it.copy(ovalMix = 0.0) }
        val to = cfg.expressions[targetName] ?: cfg.expressions.getValue("neutral")
        val hasArcOrSleepy = from.any { SphericalEyeGeometry.hasCurvedSpine(it) } ||
            to.any { SphericalEyeGeometry.hasCurvedSpine(it) } ||
            name == "sleepy" || targetName == "sleepy"
        val path = when {
            !from.any { SphericalEyeGeometry.hasCurvedSpine(it) } &&
                !to.any { SphericalEyeGeometry.hasCurvedSpine(it) } &&
                (from.any { it.isOval } || to.any { it.isOval }) -> MorphPath.OVAL
            hasArcOrSleepy -> MorphPath.SPINE
            else -> MorphPath.STADIUM
        }
        active = ActiveTransition(
            kind = TransitionKind.MORPH,
            path = path,
            fromInspect = inspectWeight(),
            toName = targetName,
            from = from,
            to = to,
            t = 0.0,
            dur = cfg.c.durations.morph,
        )
        name = targetName
    }

    fun lidMorph(targetName: String) {
        val from = currentEyes().map { it.copy(ovalMix = 0.0) }
        val to = cfg.expressions[targetName] ?: cfg.expressions.getValue("neutral")
        active = ActiveTransition(
            kind = TransitionKind.LID_MORPH,
            path = MorphPath.STADIUM,
            fromInspect = inspectWeight(),
            toName = targetName,
            from = from,
            to = to,
            t = 0.0,
            dur = cfg.c.durations.lidMorph,
        )
        name = targetName
    }

    fun blink() {
        val tr = active
        if (tr != null && !tr.isHeld) return
        active = ActiveTransition(
            kind = TransitionKind.BLINK,
            path = MorphPath.STADIUM,
            fromInspect = settledInspect,
            toName = name,
            from = settledEyes.map { it.copy(ovalMix = 0.0) },
            to = cfg.expressions[name] ?: settledEyes,
            t = 0.0,
            dur = cfg.c.durations.blink,
        )
    }

    fun play(event: ExpressionEvent) {
        if (event.name == name && (active == null || active?.toName == event.name)) return
        if (event.isThroughBlink && !cfg.isBlinkBlocking(event.name) && !cfg.isBlinkBlocking(name)) {
            lidMorph(event.name)
        } else {
            morph(event.name)
        }
    }

    fun step(dt: Double) {
        val tr = active ?: return
        if (!tr.isHeld) advanceTransition(tr, tr.t + dt)
    }

    fun release() {
        active?.let { it.isHeld = false }
    }

    fun seek(events: List<ExpressionEvent>, targetTime: Double) {
        name = "neutral"
        settledEyes = cfg.expressions.getValue("neutral").map { it.copy(ovalMix = 0.0) }
        settledInspect = 0.0
        active = null
        var prevTime = 0.0
        for (ev in events) {
            if (ev.t > targetTime + 1e-9) break
            active?.let { advanceTransition(it, ev.t - prevTime) }
            play(ev)
            prevTime = ev.t
        }
        active?.let { advanceTransition(it, targetTime - prevTime) }
        active?.isHeld = true
    }

    private fun advanceTransition(tr: ActiveTransition, nextT: Double) {
        if (nextT >= tr.dur) {
            settledEyes = tr.to.map { it.copy(ovalMix = 0.0) }
            settledInspect = if (tr.toName == "inspecting") 1.0 else 0.0
            active = null
        } else if (nextT < 0.0) {
            active = null
        } else {
            tr.t = nextT
        }
    }

    private fun phaseWindow(isBlink: Boolean, dur: Double): Pair<Double, Double> {
        val d = cfg.c.durations
        val frac = min(0.28, (if (isBlink) d.blinkClose else d.blinkHold) / max(dur, 0.05))
        val u1 = (1.0 - frac) * 0.42
        return u1 to (u1 + frac)
    }

    private fun openOvershoot(u: Double): Double {
        val t = AvatarMath.clamp(u, 0.0, 1.0)
        val over = cfg.c.durations.blinkOvershoot
        return if (t < 0.7) {
            val k = t / 0.7
            (1.0 - (1.0 - k) * (1.0 - k)) * over
        } else {
            over + (1.0 - over) * AvatarMath.smoothstep01((t - 0.7) / 0.3)
        }
    }
}

/**
 * Pure geometry helpers for EyeDescriptor interpolation, SDF contour extraction (`cT` / `UM`),
 * 3D sphere projection (`ST` / `RM`), and body cutout (`OM`).
 */
object SphericalEyeGeometry {
    private const val SDF_SUBDIV_LIMIT = 24
    private const val SDF_MAX_PTS = 20_000
    private const val BRENT_ITERS = 60
    private const val MARCH_ITERS = 256
    private const val CACHE_MAX_ENTRIES = 512

    private val contourCache = object : LinkedHashMap<String, List<List<Vec2>>>(CACHE_MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<List<Vec2>>>?): Boolean =
            size > CACHE_MAX_ENTRIES
    }

    fun buildEyeFromBox(w: Double, h: Double, tiltDeg: Double, off: Vec2, tiltRad: Double, cfg: AvatarConfig): EyeDescriptor {
        val halfSpan = max(0.0, (h - w) / 2.0)
        val rad = tiltDeg * AvatarMath.DEG
        val sx = sin(rad) * halfSpan
        val cy = cos(rad) * halfSpan
        val path = buildCubicPathFromQuad(Vec2(-sx, -cy), Vec2(0.0, 0.0), Vec2(sx, cy), isArc = false, cfg.pathSegments)
        return EyeDescriptor(
            off = off,
            tilt = tiltRad,
            wid = w / 2.0,
            lidY = 1.0,
            oval = Vec2(0.0, 0.0),
            ovalMix = 0.0,
            pts = sampleCubicSpine(path, cfg.spineSamples),
            path = path,
            fillRing = null,
        )
    }

    fun buildBoxedEye(w: Double, h: Double, cx: Double, cy: Double, cfg: AvatarConfig): EyeDescriptor {
        val cw = max(w, 1e-4)
        val ch = max(h, cw)
        return if (h >= w) {
            buildEyeFromBox(cw, ch, 0.0, Vec2(cx, cy), 0.0, cfg)
        } else {
            buildEyeFromBox(max(h, 1e-4), max(w, h), 0.0, Vec2(cx, cy), PI / 2.0, cfg)
        }
    }

    fun hasCurvedSpine(e: EyeDescriptor): Boolean {
        if (e.isOval || e.pts.size < 3) return false
        val p0 = e.pts.first()
        val p1 = e.pts.last()
        val dx = p1.x - p0.x
        val dy = p1.y - p0.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-8) return false
        var maxDev = 0.0
        for (p in e.pts) {
            val proj = ((p.x - p0.x) * dx + (p.y - p0.y) * dy) / lenSq
            val d = hypot(p.x - (p0.x + proj * dx), p.y - (p0.y + proj * dy))
            if (d > maxDev) maxDev = d
        }
        return maxDev > max(0.012, e.wid * 0.2)
    }

    private data class EllipseParams(val cx: Double, val cy: Double, val ang: Double, val halfLen: Double, val halfW: Double)

    private fun toEllipseParams(e: EyeDescriptor): EllipseParams {
        if (e.isOval) {
            return EllipseParams(e.off.x, e.off.y, if (e.oval.x >= e.oval.y) PI / 2.0 else 0.0, max(e.oval.x, e.oval.y), min(e.oval.x, e.oval.y))
        }
        if (e.pts.size < 2) return EllipseParams(e.off.x, e.off.y, e.tilt, e.wid, e.wid)
        val p0 = e.pts.first()
        val p1 = e.pts.last()
        return EllipseParams(
            cx = e.off.x + (p0.x + p1.x) / 2.0,
            cy = e.off.y + (p0.y + p1.y) / 2.0,
            ang = atan2(p1.x - p0.x, p1.y - p0.y) + e.tilt,
            halfLen = hypot(p1.x - p0.x, p1.y - p0.y) / 2.0 + e.wid,
            halfW = e.wid,
        )
    }

    private fun wrapHalfPi(fromAng: Double, toAng: Double): Double {
        var d = toAng - fromAng
        while (d > PI / 2.0) d -= PI
        while (d < -PI / 2.0) d += PI
        return d
    }

    fun lerpOval(a: EyeDescriptor, b: EyeDescriptor, t: Double, cfg: AvatarConfig): EyeDescriptor {
        if (t <= 1e-4) return a.copy(ovalMix = 0.0)
        if (t >= 0.995) return b.copy(ovalMix = 0.0)
        val ea = toEllipseParams(a)
        val eb = toEllipseParams(b)
        val bIsOval = b.isOval
        val easeMix = if (bIsOval) 1.0 - (1.0 - t).pow(3.0) else t * t * t
        val ang = ea.ang + wrapHalfPi(ea.ang, eb.ang) * t
        val hLen = max(ea.halfLen + (eb.halfLen - ea.halfLen) * t, 1e-4)
        val hW = max(ea.halfW + (eb.halfW - ea.halfW) * t, 1e-4)
        val mix = (if (a.isOval) 1.0 else 0.0) + ((if (bIsOval) 1.0 else 0.0) - (if (a.isOval) 1.0 else 0.0)) * easeMix
        val cx = ea.cx + (eb.cx - ea.cx) * t
        val cy = ea.cy + (eb.cy - ea.cy) * t
        val base = buildEyeFromBox(2 * hW, 2 * hLen, 0.0, Vec2(cx, cy), ang, cfg)
        val showOval = mix > 1e-4
        return base.copy(
            oval = if (showOval) Vec2(hW, hLen) else base.oval,
            ovalMix = if (showOval) mix else 0.0,
        )
    }

    fun lerpStadium(a: EyeDescriptor, b: EyeDescriptor, t: Double, cfg: AvatarConfig): EyeDescriptor {
        if (t >= 1.0 - 1e-4) return b.copy(ovalMix = 0.0)
        val ea = toEllipseParams(a)
        val eb = toEllipseParams(b)
        val ang = ea.ang + wrapHalfPi(ea.ang, eb.ang) * t
        val hw = max(1e-4, ea.halfW + (eb.halfW - ea.halfW) * t)
        val seg = max(0.0, ea.halfLen - ea.halfW) * (1.0 - t) + max(0.0, eb.halfLen - eb.halfW) * t
        val cx = ea.cx + (eb.cx - ea.cx) * t
        val cy = ea.cy + (eb.cy - ea.cy) * t
        return buildEyeFromBox(2 * hw, 2 * (seg + hw), ang / AvatarMath.DEG, Vec2(cx, cy), 0.0, cfg)
    }

    fun lerpSpine(a: EyeDescriptor, b: EyeDescriptor, t: Double, cfg: AvatarConfig): EyeDescriptor {
        val off = AvatarMath.lerpVec2(a.off, b.off, t)
        val tilt = AvatarMath.lerp(a.tilt, b.tilt, t)
        val wid = AvatarMath.lerp(a.wid, b.wid, t)
        val lidY = AvatarMath.lerp(a.lidY, b.lidY, t)
        val oval = AvatarMath.lerpVec2(a.oval, b.oval, t)
        if (a.path != null && b.path != null && a.path.size == b.path.size) {
            val blended = DoubleArray(a.path.size) { i -> AvatarMath.lerp(a.path[i], b.path[i], t) }
            return EyeDescriptor(off, tilt, wid, lidY, oval, 0.0, sampleCubicSpine(blended, cfg.spineSamples), blended, null)
        }
        val count = max(max(a.pts.size, b.pts.size), 2)
        val pts = List(count) { i ->
            AvatarMath.lerpVec2(resamplePoint(a.pts, i, count), resamplePoint(b.pts, i, count), t)
        }
        return EyeDescriptor(off, tilt, wid, lidY, oval, 0.0, pts, null, null)
    }

    /** Applies lid squeeze (`rl`) for blinking / lids track. */
    fun squeezeLids(eye: EyeDescriptor, amount: Double, cfg: AvatarConfig): EyeDescriptor {
        if (amount <= 0.0) return eye
        val n = min(1.0, amount)
        val bbox = boundingBox(eye, cfg.defaultEyeWidth)
        val w = max(bbox.w, 1e-4)
        val h = max(bbox.h, w)
        val closedH = w * cfg.c.eyes.Ab
        return buildBoxedEye(w, h + (closedH - h) * n, bbox.cx, bbox.cy, cfg)
    }

    /** Applies vertical lid compression during `lidMorph` (`ol`). */
    fun applyLidClosure(eye: EyeDescriptor, amount: Double, cfg: AvatarConfig): EyeDescriptor {
        if (amount == 0.0) return eye
        val norm = normalizeVerticalSpine(eye)
        val ratio = max(cfg.c.eyes.Eb, 1.0 - amount)
        val pivot = verticalPivot(norm, cfg) * (1.0 - ratio)
        val c = cos(-norm.tilt)
        val s = sin(-norm.tilt)
        return norm.copy(
            off = Vec2(norm.off.x - s * pivot, norm.off.y + c * pivot),
            lidY = norm.lidY * ratio,
        )
    }

    fun applyInspectWeight(
        eyes: List<EyeDescriptor>,
        inspectWeight: Double,
        bias: Double,
        isFollowingTurn: Boolean,
        yawDeg: Double,
        cfg: AvatarConfig,
    ): List<EyeDescriptor> {
        if (inspectWeight < 0.001) return eyes
        val effBias = if (isFollowingTurn) AvatarMath.clamp(yawDeg / cfg.c.eyes.Ib, -1.0, 1.0) else bias
        val inspectEyes = cfg.expressions.getValue("inspecting")
        val wL = max(1e-4, inspectEyes[0].wid)
        val wR = max(1e-4, inspectEyes[1].wid)
        val u = (1.0 + effBias) / 2.0
        fun scaleEye(eye: EyeDescriptor, ratio: Double): EyeDescriptor {
            val scale = 1.0 + (ratio - 1.0) * inspectWeight
            return eye.copy(
                ovalMix = 0.0,
                wid = eye.wid * scale,
                pts = eye.pts.map { Vec2(it.x * scale, it.y * scale) },
            )
        }
        return listOf(scaleEye(eyes[0], (wR / wL).pow(u)), scaleEye(eyes[1], (wL / wR).pow(u)))
    }

    // ---- 3D Sphere Projection + Squash & Body Cutout ----

    fun projectEyesOnSphere(
        eyes: List<EyeDescriptor>?,
        quat: DoubleArray,
        squash: Vec2,
        pixelRadius: Double,
        cfg: AvatarConfig,
    ): List<List<PathSeg>> {
        if (eyes == null) return emptyList()
        val rot = AvatarMath.quatToMat3(quat)
        val absSq = Vec2(abs(squash.x), abs(squash.y))
        val needsSquashClip = absSq.x < 1.0 || absSq.y < 1.0
        val out = ArrayList<List<PathSeg>>()
        eyes.forEachIndexed { idx, eye ->
            val rings = projectSingleEye(eye, cfg.eyeBasis[idx], cfg.eyeMirror[idx], rot, pixelRadius)
            for (ring in rings) {
                val clipped = if (needsSquashClip) clipRingToEllipse(ring, absSq) else ring
                if (clipped != null) out += clipped
            }
        }
        return out
    }

    fun buildSphereBodyAndEyesCutout(
        squashAbs: Vec2,
        eyeRings: List<List<PathSeg>>,
    ): Pair<List<List<PathSeg>>, List<List<PathSeg>>> {
        val horizonSegs = mutableListOf<Pair<Double, Double>>()
        val horizonPts = mutableListOf<Vec2>()
        val horizonToKeys = mutableSetOf<String>()
        val nonCutoutEyes = mutableListOf<List<PathSeg>>()
        val reversedArcs = mutableListOf<SubArc>()

        fun isBodyArc(seg: PathSeg): Boolean =
            seg is PathSeg.Arc && seg.radii.x == squashAbs.x && seg.radii.y == squashAbs.y

        for (ring in eyeRings) {
            val firstHorizon = ring.indexOfFirst { isBodyArc(it) }
            if (firstHorizon < 0) {
                nonCutoutEyes += ring
                continue
            }
            var start = ring[firstHorizon].to
            var buf = mutableListOf<PathSeg>()
            var segStart = start
            for (step in 1..ring.size) {
                val seg = ring[(firstHorizon + step) % ring.size]
                if (seg is PathSeg.Arc && seg.radii.x == squashAbs.x && seg.radii.y == squashAbs.y) {
                    horizonSegs += atan2(segStart.y, segStart.x) to seg.sweep
                    horizonPts += segStart
                    horizonPts += seg.to
                    horizonToKeys += "${seg.to.x} ${seg.to.y}"
                    if (buf.isNotEmpty()) {
                        reversedArcs += reverseSubchain(start, buf)
                        buf = mutableListOf()
                    }
                    start = seg.to
                } else {
                    buf += seg
                }
                segStart = seg.to
            }
        }

        if (horizonSegs.isEmpty()) {
            val fullBody = listOf(fullEllipseLoop(squashAbs, 1.0))
            return fullBody to nonCutoutEyes
        }

        val complementArcs = buildComplementArcs(squashAbs, horizonSegs, horizonPts, horizonToKeys)
        val mergedBody = stitchSubchains(reversedArcs + complementArcs) + nonCutoutEyes
        return mergedBody to emptyList()
    }

    fun fullEllipseLoop(radii: Vec2, dir: Double): List<PathSeg> = listOf(
        PathSeg.Arc(Vec2(-radii.x, 0.0), radii, dir * PI),
        PathSeg.Arc(Vec2(radii.x, 0.0), radii, dir * PI),
    )

    fun subdividePathSegsToPoints(ring: List<PathSeg>, stepRad: Double = PI / 48.0): List<Vec2> {
        if (ring.isEmpty()) return emptyList()
        val pts = ArrayList<Vec2>(ring.size * 2)
        var prev = ring.last().to
        for (seg in ring) {
            if (seg is PathSeg.Arc) {
                val a0 = atan2(prev.y, prev.x)
                val n = max(1, ceil(abs(seg.sweep) / stepRad).toInt())
                for (i in 1 until n) {
                    pts += pointOnEllipse(seg.radii, a0 + seg.sweep * i / n)
                }
            }
            pts += seg.to
            prev = seg.to
        }
        return pts
    }

    /**
     * Computes eye polygon rings in unit [-1, 1] avatar coordinates for non-sphere shapes
     * using `ShapeEyeMetrics` (`width`, `height`, `gap`, `shiftY`) so all 25 silhouettes show seated eyes.
     */
    fun projectEyesForCustomShape(
        eyes: List<EyeDescriptor>?,
        metrics: ShapeEyeMetrics,
        pixelRadius: Double,
    ): List<List<Vec2>> {
        if (eyes == null) return emptyList()
        val out = ArrayList<List<Vec2>>(eyes.size)
        val halfGap = metrics.gap * 0.5
        eyes.forEachIndexed { idx, eye ->
            val contourLoops = extractSdfContours(eye, pixelRadius * max(1.0, eye.lidY))
            val signX = if (idx == 0) -1.0 else 1.0
            val c = cos(eye.tilt)
            val s = sin(eye.tilt)
            for (loop in contourLoops) {
                out += loop.map { pt ->
                    val lx = eye.off.x + c * pt.x + s * (pt.y * eye.lidY)
                    val ly = eye.off.y - s * pt.x + c * (pt.y * eye.lidY)
                    Vec2(signX * halfGap + lx * 0.9, -metrics.shiftY + ly * 0.9)
                }
            }
        }
        return out
    }

    // ---- Private SDF & Spherical Helpers ----

    private fun projectSingleEye(
        eye: EyeDescriptor,
        basis: EyeBasis,
        mirrorX: Boolean,
        rot: DoubleArray,
        pixelRadius: Double,
    ): List<List<PathSeg>> {
        val loops = extractSdfContours(eye, pixelRadius * max(1.0, eye.lidY))
        if (loops.isEmpty()) return emptyList()

        val mVec = AvatarMath.mat3MulVec(rot, basis.M)
        val cVec = AvatarMath.mat3MulVec(rot, basis.C)
        val tVec = AvatarMath.mat3MulVec(rot, basis.T)
        val refAng = atan2(mVec[1], mVec[0])
        val cosTilt = cos(eye.tilt)
        val sinTilt = sin(eye.tilt)

        fun mapPoint(p: Vec2): DoubleArray {
            val wy = p.y * eye.lidY
            val sx = eye.off.x + cosTilt * p.x + sinTilt * wy
            val sy = eye.off.y - sinTilt * p.x + cosTilt * wy
            val v = sqrt(sx * sx + sy * sy)
            val k = if (v > 1e-12) sin(v) / v else 1.0
            val cv = cos(v)
            return doubleArrayOf(
                cv * mVec[0] + k * (sx * cVec[0] + sy * tVec[0]),
                cv * mVec[1] + k * (sx * cVec[1] + sy * tVec[1]),
                cv * mVec[2] + k * (sx * cVec[2] + sy * tVec[2]),
            )
        }

        val projected = ArrayList<List<PathSeg>>()
        for (loop in loops) {
            val pts3d = loop.map(::mapPoint).let { if (mirrorX) it.asReversed() else it }
            val clipped = clipFrontHemisphere(pts3d, refAng)
            if (clipped != null) projected += clipped
        }
        return projected
    }

    private fun clipFrontHemisphere(pts3d: List<DoubleArray>, refAng: Double): List<PathSeg>? {
        val n = pts3d.size
        var entryIdx = -1
        for (i in 0 until n) {
            if (pts3d[i][2] <= 0.0 && pts3d[(i + 1) % n][2] > 0.0) {
                entryIdx = i
                break
            }
        }
        if (entryIdx < 0) {
            if (n == 0 || pts3d[0][2] <= 0.0) return null
            return pts3d.map { PathSeg.Line(Vec2(it[0], it[1])) }
        }
        val out = ArrayList<PathSeg>()
        var firstEntryPt = Vec2(1.0, 0.0)
        var exitPt: Vec2? = null
        for (step in 0 until n) {
            val a = pts3d[(entryIdx + step) % n]
            val b = pts3d[(entryIdx + step + 1) % n]
            val aIn = a[2] > 0.0
            val bIn = b[2] > 0.0
            when {
                aIn && bIn -> out += PathSeg.Line(Vec2(b[0], b[1]))
                aIn -> {
                    val hp = horizonCrossing(a, b)
                    exitPt = hp
                    out += PathSeg.Line(hp)
                }
                bIn -> {
                    val hp = horizonCrossing(a, b)
                    val prevExit = exitPt
                    if (prevExit == null) {
                        firstEntryPt = hp
                    } else {
                        out += horizonArc(prevExit, hp, refAng)
                    }
                    out += PathSeg.Line(Vec2(b[0], b[1]))
                }
            }
        }
        exitPt?.let { out += horizonArc(it, firstEntryPt, refAng) }
        return out
    }

    private fun horizonCrossing(a: DoubleArray, b: DoubleArray): Vec2 {
        val t = a[2] / (a[2] - b[2])
        val x = a[0] + (b[0] - a[0]) * t
        val y = a[1] + (b[1] - a[1]) * t
        val len = sqrt(x * x + y * y).coerceAtLeast(1e-12)
        return Vec2(x / len, y / len)
    }

    private fun horizonArc(from: Vec2, to: Vec2, refAng: Double): PathSeg.Arc {
        val sweep = AvatarMath.wrapAngleSigned(atan2(to.y, to.x) - refAng) -
            AvatarMath.wrapAngleSigned(atan2(from.y, from.x) - refAng)
        return PathSeg.Arc(to, Vec2(1.0, 1.0), sweep)
    }

    private data class SplitSeg(val from: Vec2, val seg: PathSeg, val sweep: Double, val isInside: Boolean)

    private fun clipRingToEllipse(ring: List<PathSeg>, radii: Vec2): List<PathSeg>? {
        val invRx2 = 1.0 / (radii.x * radii.x)
        val invRy2 = 1.0 / (radii.y * radii.y)
        fun eval(p: Vec2) = invRx2 * p.x * p.x + invRy2 * p.y * p.y - 1.0

        val split = mutableListOf<SplitSeg>()
        var prev = ring.last().to
        for (seg in ring) {
            if (seg is PathSeg.Line) {
                val hits = lineEllipseHits(prev, seg.to, invRx2, invRy2)
                var cur = prev
                for (i in 0..hits.size) {
                    val t0 = if (i == 0) 0.0 else hits[i - 1]
                    val t1 = if (i == hits.size) 1.0 else hits[i]
                    val next = if (i == hits.size) seg.to else AvatarMath.lerpVec2(prev, seg.to, t1)
                    val sweep = atan2(cur.x * next.y - cur.y * next.x, cur.x * next.x + cur.y * next.y)
                    val mid = AvatarMath.lerpVec2(prev, seg.to, (t0 + t1) * 0.5)
                    split += SplitSeg(cur, PathSeg.Line(next), sweep, eval(mid) < 0.0)
                    cur = next
                }
            } else if (seg is PathSeg.Arc) {
                val r = seg.radii.x
                val a0 = atan2(prev.y, prev.x)
                val hits = circleEllipseHits(r, a0, seg.sweep, invRx2, invRy2)
                var cur = prev
                for (i in 0..hits.size) {
                    val t0 = if (i == 0) 0.0 else hits[i - 1]
                    val t1 = if (i == hits.size) 1.0 else hits[i]
                    val ang = a0 + seg.sweep * t1
                    val next = if (i == hits.size) seg.to else Vec2(r * cos(ang), r * sin(ang))
                    val midAng = a0 + seg.sweep * (t0 + t1) * 0.5
                    val sw = seg.sweep * (t1 - t0)
                    val inside = eval(Vec2(r * cos(midAng), r * sin(midAng))) < 0.0
                    split += SplitSeg(cur, PathSeg.Arc(next, seg.radii, sw), sw, inside)
                    cur = next
                }
            }
            prev = seg.to
        }

        if (split.all { it.isInside }) return ring
        val startIdx = split.indices.firstOrNull { idx ->
            split[idx].isInside && !split[(idx + split.size - 1) % split.size].isInside
        }
        if (startIdx == null) {
            val totalSweep = split.sumOf { it.sweep }
            return if (abs(totalSweep) > PI) fullEllipseLoop(radii, if (totalSweep > 0.0) 1.0 else -1.0) else null
        }

        val out = mutableListOf<PathSeg>()
        var outsideFrom: Vec2? = null
        var outsideSweep = 0.0
        for (i in split.indices) {
            val item = split[(startIdx + i) % split.size]
            if (item.isInside) {
                if (outsideFrom != null) {
                    out += PathSeg.Arc(item.from, radii, outsideSweep)
                    outsideFrom = null
                }
                out += item.seg
            } else {
                if (outsideFrom == null) {
                    outsideFrom = item.from
                    outsideSweep = 0.0
                }
                outsideSweep += item.sweep
            }
        }
        if (outsideFrom != null) {
            out += PathSeg.Arc(split[startIdx].from, radii, outsideSweep)
        }
        return out
    }

    private fun lineEllipseHits(a: Vec2, b: Vec2, invRx2: Double, invRy2: Double): List<Double> {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val qA = invRx2 * dx * dx + invRy2 * dy * dy
        val qB = invRx2 * a.x * dx + invRy2 * a.y * dy
        val qC = invRx2 * a.x * a.x + invRy2 * a.y * a.y - 1.0
        val disc = qB * qB - qA * qC
        if (qA == 0.0 || disc <= 0.0) return emptyList()
        val sq = sqrt(disc)
        val q = -(qB + if (qB < 0.0) -sq else sq)
        return listOf(q / qA, qC / q).filter { it > 0.0 && it < 1.0 }.sorted()
    }

    private fun circleEllipseHits(r: Double, a0: Double, sweep: Double, invRx2: Double, invRy2: Double): List<Double> {
        if (invRx2 == invRy2 || sweep == 0.0) return emptyList()
        val s = (1.0 / (r * r) - invRy2) / (invRx2 - invRy2)
        if (s <= 0.0 || s >= 1.0) return emptyList()
        val base = acos(sqrt(s))
        val hits = mutableListOf<Double>()
        for (cand in doubleArrayOf(base, -base, PI - base, PI + base)) {
            val u = (if (sweep > 0.0) AvatarMath.wrapAnglePositive(cand - a0) else AvatarMath.wrapAnglePositive(a0 - cand)) / abs(sweep)
            if (u > 0.0 && u < 1.0) hits += u
        }
        return hits.sorted()
    }

    private data class SubArc(val from: Vec2, val to: Vec2, val segs: List<PathSeg>)

    private fun reverseSubchain(from: Vec2, segs: List<PathSeg>): SubArc {
        val pts = listOf(from) + segs.map { it.to }
        val revSegs = segs.mapIndexed { i, seg ->
            val target = pts[i]
            when (seg) {
                is PathSeg.Line -> PathSeg.Line(target)
                is PathSeg.Arc -> seg.copy(to = target, sweep = -seg.sweep)
            }
        }.asReversed()
        return SubArc(pts.last(), from, revSegs)
    }

    private fun buildComplementArcs(
        radii: Vec2,
        horizonSegs: List<Pair<Double, Double>>,
        pts: List<Vec2>,
        toKeys: Set<String>,
    ): List<SubArc> {
        val sorted = pts.map { it to AvatarMath.wrapAnglePositive(atan2(it.y, it.x)) }.sortedBy { it.second }
        val out = mutableListOf<SubArc>()
        for (i in sorted.indices) {
            val (p1, a1) = sorted[i]
            val (p2, a2) = sorted[(i + 1) % sorted.size]
            val span = if (i + 1 < sorted.size) a2 - a1 else a2 + AvatarMath.TAU - a1
            if (span <= 0.0) continue
            val midA = a1 + span * 0.5
            var winding = 0
            for ((fromA, sw) in horizonSegs) {
                val inside = (if (sw > 0.0) AvatarMath.wrapAnglePositive(midA - fromA) else AvatarMath.wrapAnglePositive(fromA - midA)) < abs(sw)
                if (inside) winding += if (sw > 0.0) 1 else -1
            }
            if (winding != 0) continue
            val k1 = "${p1.x} ${p1.y}"
            val k2 = "${p2.x} ${p2.y}"
            if (k1 !in toKeys && k2 in toKeys) {
                out += SubArc(p2, p1, listOf(PathSeg.Arc(p1, radii, -span)))
            } else {
                out += SubArc(p1, p2, listOf(PathSeg.Arc(p2, radii, span)))
            }
        }
        return out
    }

    private fun stitchSubchains(chains: List<SubArc>): List<List<PathSeg>> {
        val byStart = HashMap<String, MutableList<SubArc>>()
        fun key(p: Vec2) = "${p.x} ${p.y}"
        for (c in chains) byStart.getOrPut(key(c.from)) { mutableListOf() }.add(c)
        val used = HashSet<SubArc>()
        val result = mutableListOf<List<PathSeg>>()
        for (start in chains) {
            if (start in used) continue
            val combined = mutableListOf<PathSeg>()
            var cur: SubArc? = start
            while (cur != null && cur !in used) {
                used += cur
                combined += cur.segs
                cur = byStart[key(cur.to)]?.firstOrNull { it !in used }
            }
            if (combined.isNotEmpty()) result += combined
        }
        return result
    }

    private fun pointOnEllipse(radii: Vec2, ang: Double): Vec2 {
        val c = cos(ang)
        val s = sin(ang)
        val r = 1.0 / sqrt((c * c) / (radii.x * radii.x) + (s * s) / (radii.y * radii.y))
        return Vec2(r * c, r * s)
    }

    // ---- SDF Contour Extraction (with Bounded LRU Cache) ----

    private data class SdfField(
        val segs: DoubleArray,
        val halfWidth: Double,
        val rx: Double,
        val ry: Double,
        val ellipseMix: Double,
    ) {
        fun eval(x: Double, y: Double): Double {
            var minSq = 1e12
            var i = 0
            while (i < segs.size) {
                val sx = x - segs[i]
                val sy = y - segs[i + 1]
                val dx = segs[i + 2]
                val dy = segs[i + 3]
                val invLenSq = segs[i + 4]
                val u = ((sx * dx + sy * dy) * invLenSq).coerceIn(0.0, 1.0)
                val px = sx - dx * u
                val py = sy - dy * u
                val dSq = px * px + py * py
                if (dSq < minSq) minSq = dSq
                i += 5
            }
            val stadium = sqrt(minSq) - halfWidth
            if (ellipseMix == 0.0) return stadium
            val ex = x / rx
            val ey = y / ry
            val ellipse = (sqrt(ex * ex + ey * ey) - 1.0) * min(rx, ry)
            return stadium * (1.0 - ellipseMix) + ellipse * ellipseMix
        }
    }

    fun extractSdfContours(eye: EyeDescriptor, pixelScale: Double): List<List<Vec2>> {
        val level = min(16, max(0, ceil(ln(max(pixelScale, 1.0)) / ln(2.0)).toInt()))
        val key = buildString {
            append(level).append('|').append(eye.wid).append('|')
            append(eye.oval.x).append(',').append(eye.oval.y).append('|')
            append(eye.ovalMix).append('|')
            for (p in eye.pts) append(p.x).append(',').append(p.y).append(';')
        }
        synchronized(contourCache) {
            contourCache[key]?.let { return it }
        }
        val sdf = buildSdfField(eye)
        val dev = 0.02 / 2.0.pow(level.toDouble())
        val loops = traceSdfContours(sdf, dev)
        synchronized(contourCache) {
            contourCache[key] = loops
        }
        return loops
    }

    private fun buildSdfField(eye: EyeDescriptor): SdfField {
        val rx = eye.oval.x
        val ry = eye.oval.y
        val mix = if (rx > 1e-5 && ry > 1e-5) {
            if (eye.ovalMix > 1e-4) min(1.0, eye.ovalMix) else AvatarMath.smoothstepRange(0.0, 0.08, min(rx, ry))
        } else 0.0
        val segCount = max(0, eye.pts.size - 1)
        val segs = DoubleArray(segCount * 5)
        for (i in 0 until segCount) {
            val a = eye.pts[i]
            val b = eye.pts[i + 1]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val l2 = dx * dx + dy * dy
            segs[i * 5] = a.x
            segs[i * 5 + 1] = a.y
            segs[i * 5 + 2] = dx
            segs[i * 5 + 3] = dy
            segs[i * 5 + 4] = if (l2 > 0.0) 1.0 / l2 else 0.0
        }
        return SdfField(segs, if (eye.wid > 0.0) eye.wid else -1.0, rx, ry, mix)
    }

    private fun traceSdfContours(sdf: SdfField, deviation: Double): List<List<Vec2>> {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var minR = Double.POSITIVE_INFINITY

        val hw = sdf.halfWidth
        if (hw > 0.0 && sdf.ellipseMix < 1.0 && sdf.segs.isNotEmpty()) {
            var i = 0
            while (i < sdf.segs.size) {
                val x0 = sdf.segs[i]
                val y0 = sdf.segs[i + 1]
                val x1 = x0 + sdf.segs[i + 2]
                val y1 = y0 + sdf.segs[i + 3]
                minX = min(minX, min(x0, x1) - hw)
                minY = min(minY, min(y0, y1) - hw)
                maxX = max(maxX, max(x0, x1) + hw)
                maxY = max(maxY, max(y0, y1) + hw)
                i += 5
            }
            minR = hw
        }
        if (sdf.ellipseMix > 0.0) {
            minX = min(minX, -sdf.rx)
            minY = min(minY, -sdf.ry)
            maxX = max(maxX, sdf.rx)
            maxY = max(maxY, sdf.ry)
            minR = min(minR, min(sdf.rx, sdf.ry))
        }
        if (!(maxX > minX && maxY > minY)) return emptyList()

        val step = max(min(0.015, minR / 3.0), max(maxX - minX, maxY - minY) / 400.0)
        val x0 = minX - 2.0 * step
        val y0 = minY - 2.0 * step
        val nx = ceil((maxX - minX) / step).toInt() + 4
        val ny = ceil((maxY - minY) / step).toInt() + 4
        val edgeTol = sqrt(4.0 * deviation)
        val rootTol = deviation * 0.001
        val reach = step * hypot(nx.toDouble(), ny.toDouble())

        val cols = nx + 1
        val grid = DoubleArray(cols * (ny + 1))
        for (row in 0..ny) {
            for (col in 0..nx) {
                grid[row * cols + col] = sdf.eval(x0 + col * step, y0 + row * step)
            }
        }

        val edgeCount = 2 * cols * (ny + 1)
        val nextEdge = IntArray(edgeCount) { -1 }
        val edgePointCache = HashMap<Int, Vec2>()

        fun edgeVertex(edgeId: Int): Vec2 = edgePointCache.getOrPut(edgeId) {
            val cell = edgeId ushr 1
            val neighbor = if ((edgeId and 1) != 0) cell + cols else cell + 1
            val ax = x0 + (cell % cols) * step
            val ay = y0 + (cell / cols) * step
            val bx = x0 + (neighbor % cols) * step
            val by = y0 + (neighbor / cols) * step
            val t = brentRoot(sdf, ax, ay, grid[cell], bx, by, grid[neighbor], rootTol)
            Vec2(ax + (bx - ax) * t, ay + (by - ay) * t)
        }

        val corners = IntArray(4)
        val cellEdges = IntArray(4)
        val crossEdges = IntArray(4)
        val crossInside = BooleanArray(4)

        for (row in 0 until ny) {
            for (col in 0 until nx) {
                val base = row * cols + col
                corners[0] = base
                corners[1] = base + 1
                corners[2] = base + 1 + cols
                corners[3] = base + cols
                cellEdges[0] = 2 * base
                cellEdges[1] = 2 * (base + 1) + 1
                cellEdges[2] = 2 * (base + cols)
                cellEdges[3] = 2 * base + 1

                var crossLen = 0
                for (k in 0 until 4) {
                    val inA = grid[corners[k]] < 0.0
                    val inB = grid[corners[(k + 1) and 3]] < 0.0
                    if (inA != inB) {
                        crossEdges[crossLen] = cellEdges[k]
                        crossInside[crossLen] = inA
                        crossLen++
                    }
                }
                if (crossLen == 2) {
                    val fromIdx = if (crossInside[0]) 0 else 1
                    nextEdge[crossEdges[fromIdx]] = crossEdges[1 - fromIdx]
                } else if (crossLen == 4) {
                    val centerIn = sdf.eval(x0 + (col + 0.5) * step, y0 + (row + 0.5) * step) < 0.0
                    val offset = if (centerIn) 1 else 3
                    for (k in 0 until 4) {
                        if (crossInside[k]) nextEdge[crossEdges[k]] = crossEdges[(k + offset) and 3]
                    }
                }
            }
        }

        val visited = BooleanArray(edgeCount)
        val loops = mutableListOf<List<Vec2>>()
        for (start in 0 until edgeCount) {
            if (nextEdge[start] < 0 || visited[start]) continue
            val rawLoop = mutableListOf<Vec2>()
            var cur = start
            while (cur >= 0 && !visited[cur]) {
                visited[cur] = true
                rawLoop += edgeVertex(cur)
                cur = nextEdge[cur]
            }
            if (cur == start && rawLoop.size >= 3) {
                val dense = subdivideLoop(sdf, rawLoop, deviation, edgeTol, rootTol, reach)
                val simplified = simplifyLoop(dense, deviation, edgeTol)
                if (simplified.size >= 3) loops += simplified
            }
        }
        return loops
    }

    private fun brentRoot(
        sdf: SdfField,
        ax: Double, ay: Double, fa: Double,
        bx: Double, by: Double, fb: Double,
        rootTol: Double,
    ): Double {
        var lo = 0.0
        var fLo = fa
        var hi = 1.0
        var fHi = fb
        var side = 0
        var t = 0.0
        for (i in 0 until BRENT_ITERS) {
            if (fHi == fLo) break
            t = (lo * fHi - hi * fLo) / (fHi - fLo)
            val valMid = sdf.eval(ax + (bx - ax) * t, ay + (by - ay) * t)
            if (abs(valMid) <= rootTol || hi - lo <= 1e-15) break
            if ((valMid < 0.0) == (fHi < 0.0)) {
                hi = t
                fHi = valMid
                if (side == -1) fLo /= 2.0
                side = -1
            } else {
                lo = t
                fLo = valMid
                if (side == 1) fHi /= 2.0
                side = 1
            }
        }
        return t
    }

    private fun subdivideLoop(
        sdf: SdfField,
        loop: List<Vec2>,
        deviation: Double,
        edgeTol: Double,
        rootTol: Double,
        reach: Double,
    ): List<Vec2> {
        val out = ArrayList<Vec2>(loop.size * 2)
        fun refine(a: Vec2, b: Vec2, depth: Int) {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val dist = sqrt(dx * dx + dy * dy)
            if (dist == 0.0 || depth >= SDF_SUBDIV_LIMIT || out.size >= SDF_MAX_PTS) return
            val mx = (a.x + b.x) * 0.5
            val my = (a.y + b.y) * 0.5
            val mv = sdf.eval(mx, my)
            if (!mv.isFinite()) return
            val dir = if (mv > 0.0) 1.0 else -1.0
            val nx = (-dy / dist) * dir
            val ny = (dx / dist) * dir
            val hit = marchNormal(sdf, mx, my, mv, nx, ny, rootTol, reach) ?: return
            if (hit <= deviation * 0.5 && dist <= edgeTol) return
            val midPt = if (mv > 0.0) curvatureAdjustedPoint(sdf, mx, my, mv, nx, ny, hit, rootTol, reach) else Vec2(mx + nx * hit, my + ny * hit)
            refine(a, midPt, depth + 1)
            out += midPt
            refine(midPt, b, depth + 1)
        }

        for (i in loop.indices) {
            val a = loop[i]
            val b = loop[(i + 1) % loop.size]
            if (a != b) {
                out += a
                refine(a, b, 0)
            }
        }
        return out
    }

    private fun curvatureAdjustedPoint(
        sdf: SdfField,
        mx: Double, my: Double, mv: Double,
        nx: Double, ny: Double, dist: Double,
        rootTol: Double, reach: Double,
    ): Vec2 {
        val fallback = Vec2(mx + nx * dist, my + ny * dist)
        val eps = dist * 0.001
        val gx = sdf.eval(mx + eps, my) - sdf.eval(mx - eps, my)
        val gy = sdf.eval(mx, my + eps) - sdf.eval(mx, my - eps)
        val gLen = sqrt(gx * gx + gy * gy)
        if (gLen == 0.0) return fallback
        val signFlip = if (gx * ny - gy * nx < 0.0) -1.0 else 1.0
        val tx = (-gy / gLen) * signFlip
        val ty = (gx / gLen) * signFlip
        val cosAngle = tx * nx + ty * ny
        if (cosAngle < 0.2) return fallback
        val hit = marchNormal(sdf, mx, my, mv, tx, ty, rootTol, reach)
        return if (hit == null || hit * cosAngle <= dist) fallback else Vec2(mx + tx * hit, my + ty * hit)
    }

    private fun marchNormal(
        sdf: SdfField,
        ox: Double, oy: Double, f0: Double,
        dx: Double, dy: Double,
        rootTol: Double, reach: Double,
    ): Double? {
        if (f0 == 0.0) return 0.0
        var dist = 0.0
        var fPrev = f0
        for (i in 0 until MARCH_ITERS) {
            val next = dist + max(abs(fPrev), rootTol)
            if (next > reach) return null
            val px = ox + dx * next
            val py = oy + dy * next
            val fNext = sdf.eval(px, py)
            if ((fNext < 0.0) != (f0 < 0.0)) {
                val frac = brentRoot(sdf, ox + dx * dist, oy + dy * dist, fPrev, px, py, fNext, rootTol)
                return dist + (next - dist) * frac
            }
            dist = next
            fPrev = fNext
        }
        return null
    }

    private fun simplifyLoop(pts: List<Vec2>, deviation: Double, edgeTol: Double): List<Vec2> {
        val n = pts.size
        if (n < 4) return pts
        val keep = BooleanArray(n)
        var farIdx = 0
        var farDist = -1.0
        for (i in 1 until n) {
            val d = AvatarMath.distSq(pts[0], pts[i])
            if (d > farDist) {
                farDist = d
                farIdx = i
            }
        }
        keep[0] = true
        keep[farIdx] = true

        fun dp(a: Int, b: Int) {
            if (b - a < 2) return
            val pa = pts[a]
            val pb = pts[b % n]
            var bestD = -1.0
            var bestIdx = a
            for (k in (a + 1) until b) {
                val d = AvatarMath.pointToSegmentDistance(pts[k], pa, pb)
                if (d > bestD) {
                    bestD = d
                    bestIdx = k
                }
            }
            val splitNeeded = bestD > deviation * 0.5 || sqrt(AvatarMath.distSq(pa, pb)) > edgeTol
            if (splitNeeded) {
                val pivot = if (bestD > deviation * 0.5) bestIdx else (a + b) ushr 1
                keep[pivot] = true
                dp(a, pivot)
                dp(pivot, b)
            }
        }

        dp(0, farIdx)
        dp(farIdx, n)
        return pts.filterIndexed { idx, _ -> keep[idx] }
    }

    // ---- Low-level Path / Spine Utilities ----

    private fun buildCubicPathFromQuad(p0: Vec2, p1: Vec2, p2: Vec2, isArc: Boolean, segLen: Int): DoubleArray {
        val arr = DoubleArray(segLen)
        fun setAnchor(i: Int, p: Vec2) { arr[i * 6] = p.x; arr[i * 6 + 1] = p.y }
        fun setIn(i: Int, p: Vec2) { arr[i * 6 + 2] = p.x - arr[i * 6]; arr[i * 6 + 3] = p.y - arr[i * 6 + 1] }
        fun setOut(i: Int, p: Vec2) { arr[i * 6 + 4] = p.x - arr[i * 6]; arr[i * 6 + 5] = p.y - arr[i * 6 + 1] }

        if (isArc) {
            val d = 2.0 * (p0.x * (p1.y - p2.y) + p1.x * (p2.y - p0.y) + p2.x * (p0.y - p1.y))
            if (abs(d) > 1e-9) {
                val p0s = p0.x * p0.x + p0.y * p0.y
                val p1s = p1.x * p1.x + p1.y * p1.y
                val p2s = p2.x * p2.x + p2.y * p2.y
                val cx = (p0s * (p1.y - p2.y) + p1s * (p2.y - p0.y) + p2s * (p0.y - p1.y)) / d
                val cy = (p0s * (p2.x - p1.x) + p1s * (p0.x - p2.x) + p2s * (p1.x - p0.x)) / d
                val rad = hypot(p0.x - cx, p0.y - cy)
                val a0 = atan2(p0.y - cy, p0.x - cx)
                val a2 = atan2(p2.y - cy, p2.x - cx)
                val a1 = atan2(p1.y - cy, p1.x - cx)
                val span = (a2 - a0 + AvatarMath.TAU) % AvatarMath.TAU
                val sweep = if (((a1 - a0 + AvatarMath.TAU) % AvatarMath.TAU) <= span) span else span - AvatarMath.TAU
                val half = sweep * 0.5
                val k = (4.0 / 3.0) * tan(half / 4.0) * rad
                val angs = doubleArrayOf(a0, a0 + half, a0 + sweep)
                for (i in 0..2) {
                    val pt = Vec2(cx + rad * cos(angs[i]), cy + rad * sin(angs[i]))
                    val tx = -sin(angs[i])
                    val ty = cos(angs[i])
                    setAnchor(i, pt)
                    if (i > 0) setIn(i, Vec2(pt.x - k * tx, pt.y - k * ty))
                    if (i < 2) setOut(i, Vec2(pt.x + k * tx, pt.y + k * ty))
                }
                return arr
            }
        }
        val m0 = Vec2((p0.x + p1.x) * 0.5, (p0.y + p1.y) * 0.5)
        val m1 = Vec2((p1.x + p2.x) * 0.5, (p1.y + p2.y) * 0.5)
        val mid = Vec2((m0.x + m1.x) * 0.5, (m0.y + m1.y) * 0.5)
        setAnchor(0, p0)
        setAnchor(1, mid)
        setAnchor(2, p2)
        setOut(0, Vec2(p0.x + (2.0 / 3.0) * (m0.x - p0.x), p0.y + (2.0 / 3.0) * (m0.y - p0.y)))
        setIn(1, Vec2(mid.x - (2.0 / 3.0) * (m0.x - mid.x), mid.y - (2.0 / 3.0) * (m0.y - mid.y)))
        setOut(1, Vec2(mid.x + (2.0 / 3.0) * (m1.x - mid.x), mid.y + (2.0 / 3.0) * (m1.y - mid.y)))
        setIn(2, Vec2(p2.x + (2.0 / 3.0) * (m1.x - p2.x), p2.y + (2.0 / 3.0) * (m1.y - p2.y)))
        return arr
    }

    private fun sampleCubicSpine(arr: DoubleArray, samples: Int): List<Vec2> {
        val half = (samples + 1) ushr 1
        val out = ArrayList<Vec2>(samples)
        fun anchor(i: Int) = Vec2(arr[i * 6], arr[i * 6 + 1])
        fun handle(i: Int, isIn: Boolean): Vec2 {
            val off = if (isIn) 2 else 4
            return Vec2(arr[i * 6] + arr[i * 6 + off], arr[i * 6 + 1] + arr[i * 6 + off + 1])
        }
        fun evalSeg(p0: Vec2, p1: Vec2, p2: Vec2, p3: Vec2, startIdx: Int) {
            for (k in startIdx until half) {
                val u = k.toDouble() / (half - 1)
                val r = 1.0 - u
                val b0 = r * r * r
                val b1 = 3 * r * r * u
                val b2 = 3 * r * u * u
                val b3 = u * u * u
                out += Vec2(
                    b0 * p0.x + b1 * p1.x + b2 * p2.x + b3 * p3.x,
                    b0 * p0.y + b1 * p1.y + b2 * p2.y + b3 * p3.y,
                )
            }
        }
        evalSeg(anchor(0), handle(0, false), handle(1, true), anchor(1), 0)
        evalSeg(anchor(1), handle(1, false), handle(2, true), anchor(2), 1)
        return out
    }

    private fun resamplePoint(pts: List<Vec2>, idx: Int, total: Int): Vec2 {
        if (pts.isEmpty()) return Vec2(0.0, 0.0)
        if (pts.size == 1 || total <= 1) return pts[0]
        val pos = idx.toDouble() / (total - 1) * (pts.size - 1)
        val lo = min(pos.toInt(), pts.size - 2)
        return AvatarMath.lerpVec2(pts[lo], pts[lo + 1], pos - lo)
    }

    private data class EyeBBox(val w: Double, val h: Double, val cx: Double, val cy: Double)

    private fun boundingBox(eye: EyeDescriptor, fallbackW: Double): EyeBBox {
        val raw = when {
            eye.isOval -> Triple(2.0 * eye.oval.x, 2.0 * eye.oval.y * eye.lidY, Triple(eye.tilt / AvatarMath.DEG, eye.off.x, eye.off.y))
            eye.pts.size >= 2 -> {
                val a = eye.pts.first()
                val b = eye.pts.last()
                val dx = b.x - a.x
                val dy = b.y - a.y
                val w = 2.0 * eye.wid
                val h = (hypot(dx, dy) + w) * eye.lidY
                val tiltDeg = atan2(dx, dy) / AvatarMath.DEG + eye.tilt / AvatarMath.DEG
                Triple(w, h, Triple(tiltDeg, eye.off.x + (a.x + b.x) * 0.5, eye.off.y + (a.y + b.y) * 0.5 * eye.lidY))
            }
            else -> return EyeBBox(fallbackW, 0.57, eye.off.x, eye.off.y)
        }
        val (width, height, rest) = raw
        val (tiltDeg, cx, cy) = rest
        if (width <= 0.0 && !eye.isOval) return EyeBBox(fallbackW, 0.57, eye.off.x, eye.off.y)
        val rad = tiltDeg * AvatarMath.DEG
        val ac = abs(cos(rad))
        val as_ = abs(sin(rad))
        return EyeBBox(width * ac + height * as_, width * as_ + height * ac, cx, cy)
    }

    private fun normalizeVerticalSpine(eye: EyeDescriptor): EyeDescriptor {
        if (eye.pts.size < 2) return eye
        val a = eye.pts.first()
        val b = eye.pts.last()
        val dx = b.x - a.x
        val dy = b.y - a.y
        if (abs(dy) < abs(dx)) return eye
        val ang = atan2(dx, dy)
        if (abs(ang) < 1e-5) return eye
        val c = cos(ang)
        val s = sin(ang)
        return eye.copy(
            tilt = eye.tilt + ang,
            pts = eye.pts.map { Vec2(it.x * c - it.y * s, it.x * s + it.y * c) },
        )
    }

    private fun verticalPivot(eye: EyeDescriptor, cfg: AvatarConfig): Double {
        var minY = 1e9
        var maxY = -1e9
        if (eye.isOval) {
            minY = -eye.oval.y
            maxY = eye.oval.y
        } else {
            for (p in eye.pts) {
                if (p.y < minY) minY = p.y
                if (p.y > maxY) maxY = p.y
            }
            minY -= eye.wid
            maxY += eye.wid
        }
        return minY + (1.0 - cfg.c.eyes.Pb) * (maxY - minY)
    }
}

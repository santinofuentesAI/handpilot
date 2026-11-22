package com.mobilebot.avatar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

sealed interface MorphPart {
    val key: String
    val opacity: Double

    data class Disc(
        override val key: String,
        val cx: Double,
        val cy: Double,
        val r: Double,
        override val opacity: Double,
    ) : MorphPart

    data class Ring(
        override val key: String,
        val cx: Double,
        val cy: Double,
        val r: Double,
        val width: Double,
        override val opacity: Double,
        val arcFraction: Double? = null,
        val arcStartDeg: Double = -90.0,
    ) : MorphPart

    data class Shape(
        override val key: String,
        val pathData: String,
        val translateX: Double = 0.0,
        val translateY: Double = 0.0,
        val rotateDeg: Double = 0.0,
        val pivotX: Double = 0.0,
        val pivotY: Double = 0.0,
        val scale: Double = 1.0,
        val centerOrigin: Double = 0.0,
        override val opacity: Double,
    ) : MorphPart

    data class Stroke(
        override val key: String,
        val points: List<Vec2>,
        val width: Double,
        override val opacity: Double,
    ) : MorphPart
}

data class MorphClock(
    val stateTime: Double,
    val shotTime: Double,
)

data class MorphSnapshot(
    val amount: Double,
    val spin: Double,
    val kind: String?,
    val outgoing: String?,
    val swap: Double,
    val clock: MorphClock,
    val outgoingClock: MorphClock,
    val isReducedMotion: Boolean,
    val isSettled: Boolean,
)

data class MorphCoreTransform(
    val scale: Double,
    val dx: Double,
    val dy: Double,
    val rotation: Double,
    val opacity: Double,
    val round: Double,
    val ring: List<Vec2>,
)

data class MorphComposition(
    val core: MorphCoreTransform,
    val isFaceVisible: Boolean,
    val zoom: Double,
    val parts: List<MorphPart>,
)

/**
 * Ambient morph spring driver (`createMorphBehavior` / `cx`):
 * Manages 120 Hz springs for `amount`, `swap`, and `spin` plus shot-based re-triggers.
 */
class MorphBehavior(
    private val cfg: AvatarConfig,
    private val isReducedMotion: Boolean = false,
    seed: Int = 2654435769.toInt(),
) {
    private val rng = AvatarMath.seededPrng(seed)
    private val sAmount = SpringState(0.0, 0.0, 0.0)
    private val sSwap = SpringState(1.0, 0.0, 1.0)
    private val sSpin = SpringState(0.0, 0.0, 0.0)

    var targetState: String? = null
        private set
    private var prevTarget: String? = null
    private var currentKind: String? = null
    private var outgoingKind: String? = null
    private var shotCoolDown: Boolean = false
    private var coolStart: Double = 0.0
    private var spinTarget: Double = 0.0
    private var spinDir: Double = 1.0
    private var prevActive: Boolean = false
    private var elapsed: Double = 0.0
    private var stateStart: Double = 0.0
    private var shotStart: Double = 0.0
    private var outStateStart: Double = 0.0
    private var outShotStart: Double = 0.0

    fun set(stateName: String?) {
        targetState = stateName
    }

    fun advance(dtRaw: Double) {
        val dt = if (dtRaw > 0.0) min(dtRaw, 0.1) else 0.0
        elapsed += dt
        evaluateTargets()
        sAmount.stepSubstepped(14.0, 1.0, dt)
        sSwap.stepSubstepped(11.0, 1.0, dt)
        sSpin.stepSubstepped(14.0, 1.0, dt)
        if (isReducedMotion) {
            sSwap.x = 1.0
            sSpin.x = sSpin.target
            sAmount.x = sAmount.target
        }
    }

    fun settle() {
        evaluateTargets()
        sAmount.snapToTarget()
        sSwap.snapToTarget()
        sSpin.snapToTarget()
        evaluateTargets()
    }

    fun snapshot(): MorphSnapshot = MorphSnapshot(
        amount = AvatarMath.clamp(sAmount.x, 0.0, 1.0),
        spin = sSpin.x,
        kind = currentKind,
        outgoing = outgoingKind,
        swap = AvatarMath.clamp(sSwap.x, 0.0, 1.0),
        clock = MorphClock(elapsed - stateStart, elapsed - shotStart),
        outgoingClock = MorphClock(elapsed - outStateStart, elapsed - outShotStart),
        isReducedMotion = isReducedMotion,
        isSettled = abs(sAmount.x - sAmount.target) < 0.001 &&
            abs(sSpin.target - sSpin.x) < 0.01 &&
            sSwap.x > 0.996,
    )

    private fun evaluateTargets() {
        val nextKind = targetState?.let { cfg.m.stateMap[it] }
        val prevShot = shotStart
        if (targetState != prevTarget) {
            prevTarget = targetState
            if (targetState != null) {
                shotStart = elapsed
                shotCoolDown = false
            }
        }
        var active = nextKind != null
        val tState = targetState
        if (tState != null && tState in cfg.morphShotSet) {
            val shotWindow = cfg.morphShotSeconds[tState] ?: 2.5
            if (!shotCoolDown && elapsed - shotStart > shotWindow) {
                shotCoolDown = true
                coolStart = elapsed
            } else if (shotCoolDown && elapsed - coolStart > 1.5) {
                shotCoolDown = false
                shotStart = elapsed
            }
            active = !shotCoolDown
        }
        sAmount.target = if (active) 1.0 else 0.0
        if (nextKind != null && nextKind != currentKind) {
            if (currentKind != null && sAmount.x > 0.02) {
                outgoingKind = currentKind
                outStateStart = stateStart
                outShotStart = prevShot
                sSwap.x = if (isReducedMotion) 1.0 else 0.0
            } else {
                outgoingKind = null
                sSwap.x = 1.0
            }
            sSwap.v = 0.0
            sSwap.target = 1.0
            currentKind = nextKind
            stateStart = elapsed
        }
        if (nextKind == null && sAmount.x < 0.004) {
            currentKind = null
            outgoingKind = null
        }
        if (sSwap.x > 0.996) outgoingKind = null
        if (active != prevActive) {
            if (active && !isReducedMotion) {
                spinDir = if (rng() < 0.5) 1.0 else -1.0
            }
            if (!isReducedMotion) {
                spinTarget += PI * spinDir
                sSpin.target = spinTarget
            }
            prevActive = active
        }
    }
}

/**
 * Generates all 13 procedural morph overlays (`dots`, `orbit`, `radar`, `progress`, `gather`,
 * `wave`, `send`, `receive`, `dock`, `ball`, `pencil`, `bang`, `standby`) + audio-reactive modulation.
 */
class MorphOverlayCompositor(private val cfg: AvatarConfig) {
    private val x = cfg.xCenter
    private val pencilTrail: List<Pair<Double, Vec2>> = precomputePencilTrail()

    private fun precomputePencilTrail(): List<Pair<Double, Vec2>> {
        val m = cfg.m
        val pts = mutableListOf<Pair<Double, Vec2>>()
        for (ms in 0 until m.pencilTrailMs.toInt()) {
            val pt = pencilNib(ms.toDouble())
            val prev = pts.lastOrNull()?.second
            if (prev == null || hypot(pt.x - prev.x, pt.y - prev.y) > m.trailMinStep) {
                pts += ms.toDouble() to pt
            }
        }
        return pts
    }

    fun compose(snap: MorphSnapshot, displaySizePx: Double, voiceAudioLevel: Double = 0.0): MorphComposition {
        val m = cfg.m
        val kind = snap.kind
        val amt = AvatarMath.clamp(snap.amount, 0.0, 1.0)
        val swap = AvatarMath.clamp(snap.swap, 0.0, 1.0)
        val outKind = if (swap < 0.999) snap.outgoing else null

        fun weightFor(k: String): Double = when (k) {
            kind -> amt * swap
            outKind -> amt * (1.0 - swap)
            else -> 0.0
        }

        fun clockFor(k: String): MorphClock = if (k == kind) snap.clock else snap.outgoingClock

        val roundT = AvatarMath.clamp(amt / m.weightsFull, 0.0, 1.0)
        val rKind = kind?.let { m.baseRadius[it] } ?: 19.0
        val rOut = outKind?.let { m.baseRadius[it] } ?: rKind
        val baseR = rKind * swap + rOut * (1.0 - swap)

        val dotsW = weightFor("dots")
        val hasDots = kind == "dots" || outKind == "dots"
        val dotsMotion = if (hasDots) dotsLiftPopTone(clockFor("dots"), 1.0, amt, snap.isReducedMotion) else Triple(0.0, 1.0, 1.0)
        var corePop = if (hasDots) 1.0 + (dotsMotion.second - 1.0) * (dotsW / max(amt, 0.001)) else 1.0

        val recvW = weightFor("receive")
        if (recvW > 0.004) {
            val phase = AvatarMath.fract(clockFor("receive").stateTime * 1000.0 / m.receivePeriodMs)
            val u = AvatarMath.clamp((phase - 0.58) / 0.34, 0.0, 1.0)
            corePop *= 1.0 + 0.11 * sin(u * PI) * recvW
        }

        val sendW = weightFor("send")
        if (sendW > 0.004) {
            val phase = AvatarMath.fract(clockFor("send").stateTime * 1000.0 / m.sendPeriodMs)
            val recoil = if (phase < 0.18) -0.06 * sin(phase / 0.18 * PI) else 0.0
            val snapBack = if (phase in 0.18..0.42) 0.05 * sin((phase - 0.18) / 0.24 * PI) else 0.0
            corePop *= 1.0 + (recoil + snapBack) * sendW
        }

        val bangW = weightFor("bang")
        if (bangW > 0.004) {
            corePop *= 1.0 + 0.04 * exp(-(clockFor("bang").stateTime % 2.2) * 5.5) * bangW
        }

        var dx = 0.0
        var dy = 0.0
        var rot = 0.0
        val penW = weightFor("pencil")
        if (penW > 0.004) {
            val p = pencilPose(clockFor("pencil").stateTime * 1000.0)
            dx += p.x * penW
            dy += (p.y + p.wig * 0.5) * penW
            rot += p.rot * penW
        }
        if (bangW > 0.004) dy += 58.0 * bangW
        val ballW = weightFor("ball")
        if (ballW > 0.004) dy += bounceHeight(clockFor("ball").stateTime) * ballW

        val standbyW = weightFor("standby")
        val standbyAlpha = if (standbyW > 0.0) {
            (0.28 + 0.2 * sin(clockFor("standby").stateTime * 1000.0 * 0.0016)) * standbyW
        } else 0.0

        val coreScale = (1.0 - amt) + (baseR / x * corePop) * amt
        val core = MorphCoreTransform(
            scale = coreScale,
            dx = dx * amt,
            dy = -dotsMotion.first * dotsW + dy * amt,
            rotation = rot * amt,
            opacity = (1.0 - (1.0 - dotsMotion.third) * dotsW) * (1.0 - standbyAlpha),
            round = AvatarMath.easeInOutCubic(roundT),
            ring = cfg.circleRing96,
        )

        val smallDamp = 1.0 - AvatarMath.smoothstep01(AvatarMath.clamp((displaySizePx - 44.0) / 90.0, 0.0, 1.0))
        val targetZoom = kind?.let { m.kindZoom[it] } ?: 1.0
        val outZoom = outKind?.let { m.kindZoom[it] } ?: targetZoom
        val zoom = 1.0 + (targetZoom * swap + outZoom * (1.0 - swap) - 1.0) * amt * smallDamp

        val parts = mutableListOf<MorphPart>()
        for (k in listOf(outKind, kind)) {
            if (k == null) continue
            val w = weightFor(k)
            if (w > 0.004) {
                parts += generateParts(k, w, clockFor(k), baseR, snap.isReducedMotion, voiceAudioLevel)
            }
        }

        return MorphComposition(
            core = core,
            isFaceVisible = amt < 0.5,
            zoom = zoom,
            parts = parts.filter { it.opacity > 0.0 },
        )
    }

    private fun generateParts(
        kind: String,
        w: Double,
        clock: MorphClock,
        baseR: Double,
        reduced: Boolean,
        voiceAudioLevel: Double,
    ): List<MorphPart> {
        val m = cfg.m
        return when (kind) {
            "dots" -> {
                val xs = doubleArrayOf(x - m.dotsGap, x + m.dotsGap)
                (0..1).mapNotNull { s ->
                    val u = AvatarMath.clamp((w - s * 0.12) / (1.0 - s * 0.12), 0.0, 1.0)
                    if (u <= 0.004) return@mapNotNull null
                    val easeC = AvatarMath.easeOutCubic(u)
                    val easeB = AvatarMath.easeOutBack(u)
                    val (lift, pop, tone) = dotsLiftPopTone(clock, if (s == 0) 0.0 else 2.0, w, reduced)
                    MorphPart.Disc("dots.$s", x + (xs[s] - x) * easeB, x - lift, m.discR * easeC * pop * m.liftBoost, easeC * tone)
                }
            }
            "orbit" -> {
                val easeC = AvatarMath.easeOutCubic(w)
                val rad = 52.0 * AvatarMath.easeOutBack(w)
                val angle0 = clock.stateTime * 1000.0 * 0.0017
                List(5) { idx ->
                    val a = angle0 + idx * AvatarMath.TAU / 5.0
                    val c = cos(a)
                    val l = 0.5 + 0.5 * AvatarMath.clamp(c, 0.0, 1.0)
                    MorphPart.Disc(
                        key = "orbit.$idx",
                        cx = x + rad * sin(a),
                        cy = x - rad * 0.42 * c,
                        r = max(12.0 * l * easeC, 0.3),
                        opacity = AvatarMath.clamp((c + 0.4) / 0.6, 0.18, 1.0) * easeC,
                    )
                }
            }
            "radar" -> {
                val easeC = AvatarMath.easeOutCubic(w)
                List(3) { idx ->
                    val phase = AvatarMath.fract(clock.stateTime * 1000.0 / 1300.0 + idx / 3.0)
                    MorphPart.Ring(
                        key = "radar.$idx",
                        cx = x,
                        cy = x,
                        r = baseR + (104.0 - baseR) * phase,
                        width = 3.4 * (1.0 - phase * 0.55),
                        opacity = easeC * (1.0 - phase) * 0.9,
                    )
                }
            }
            "progress" -> {
                val easeC = AvatarMath.easeOutCubic(w)
                val r = 62.0 * AvatarMath.easeOutBack(w)
                val frac = AvatarMath.clamp(AvatarMath.clamp(clock.shotTime * 1000.0 / m.progressShotMs, 0.0, 1.0) / 0.85, 0.0, 1.0)
                val track = MorphPart.Ring("progress.track", x, x, r, 5.0, easeC * 0.16)
                if (frac <= 0.0) listOf(track) else listOf(track, MorphPart.Ring("progress.arc", x, x, r, 5.0, easeC, frac, -90.0))
            }
            "gather" -> {
                val easeC = AvatarMath.easeOutCubic(w)
                (0 until 5).mapNotNull { idx ->
                    val s = AvatarMath.clamp((clock.shotTime * 1000.0 / m.gatherShotMs - idx * 0.09) / 0.62, 0.0, 1.0)
                    if (s >= 1.0) return@mapNotNull null
                    val u = 1.0 - (1.0 - s).pow(3.0)
                    val ang = idx * 2.4 + s * 2.2
                    val dist = 96.0 * (1.0 - u)
                    MorphPart.Disc("gather.$idx", x + dist * cos(ang), x + dist * sin(ang) * 0.8, 9.0 * (0.5 + 0.5 * u) * easeC, easeC * AvatarMath.clamp(s * 5.0, 0.0, 1.0) * (1.0 - u * 0.25))
                }
            }
            "wave" -> {
                val tMs = clock.stateTime * 1000.0
                val audioGain = 1.0 + AvatarMath.clamp(voiceAudioLevel, 0.0, 1.0) * 0.65
                m.waveOffsets.mapNotNull { offset ->
                    val u = AvatarMath.clamp((w - abs(offset) * 0.1) / (1.0 - abs(offset) * 0.1), 0.0, 1.0)
                    if (u <= 0.004) return@mapNotNull null
                    val easeB = AvatarMath.easeOutBack(u)
                    val amp = (0.42 + 0.29 * sin(tMs * 0.0021) * sin(tMs * 0.0034) + 0.29 * sin(tMs * 0.0013 + 1.7)) *
                        (0.55 + 0.45 * sin(tMs * 0.012 - abs(offset) * 1.05)) * audioGain
                    val rad = (7.0 + 9.0 * AvatarMath.clamp(amp, 0.08, 1.25)) * AvatarMath.easeOutCubic(u)
                    val lift = 6.0 * AvatarMath.clamp(amp, 0.0, 1.25) * u
                    MorphPart.Disc("wave.$offset", x + offset * 44.0 * easeB, x - lift, rad, u)
                }
            }
            "send" -> {
                val easeC = AvatarMath.easeOutCubic(w)
                val phase = AvatarMath.fract(clock.stateTime * 1000.0 / m.sendPeriodMs)
                val out = mutableListOf<MorphPart>()
                val p1 = AvatarMath.clamp((phase - 0.18) / 0.55, 0.0, 1.0)
                val s1 = p1 * p1 * (0.4 + 0.6 * p1)
                if (p1 > 0.0 && p1 < 1.0) {
                    val d = 108.0 * s1
                    out += MorphPart.Disc("send.packet", x + 0.74 * d, x - 0.62 * d, 10.0 * (1.0 - s1 * 0.55) * easeC, easeC * (1.0 - s1 * s1))
                }
                val p2 = AvatarMath.clamp((phase - 0.26) / 0.55, 0.0, 1.0)
                val s2 = p2 * p2 * (0.4 + 0.6 * p2)
                if (p1 > 0.0 && p2 > 0.0 && p2 < 1.0) {
                    val d = 108.0 * s2
                    out += MorphPart.Disc("send.streak", x + 0.74 * d, x - 0.62 * d, 5.0 * (1.0 - s2 * 0.6) * easeC, easeC * 0.3 * (1.0 - s2))
                }
                val ringP = AvatarMath.clamp((phase - 0.18) / 0.3, 0.0, 1.0)
                if (ringP > 0.0 && ringP < 1.0) {
                    out += MorphPart.Ring("send.launch", x, x, 20.0 + 34.0 * AvatarMath.easeOutCubic(ringP), 2.8 * (1.0 - ringP), easeC * (1.0 - ringP) * 0.8)
                }
                out
            }
            "receive" -> {
                val easeC = AvatarMath.easeOutCubic(w)
                val tMs = clock.stateTime * 1000.0
                val ang = -PI * 1.25 + AvatarMath.seededPrng(floor(tMs / m.receivePeriodMs).toInt())() * PI * 1.5
                val phase = AvatarMath.fract(tMs / m.receivePeriodMs)
                val u = AvatarMath.clamp(phase / 0.6, 0.0, 1.0)
                val travel = 1.0 - (1.0 - u).pow(3.0)
                val c = cos(ang)
                val s = sin(ang)
                val d = 108.0 * (1.0 - travel)
                val out = mutableListOf<MorphPart>()
                if (u < 1.0) {
                    val arcOff = 18.0 * sin(u * PI) * (1.0 - travel * 0.7)
                    out += MorphPart.Disc("receive.packet", x + c * d - s * arcOff, x + s * d + c * arcOff, 3.5 + 6.5 * travel, easeC * AvatarMath.clamp(u * 3.5, 0.0, 1.0) * (0.3 + 0.7 * travel))
                }
                val ringP = AvatarMath.clamp((phase - 0.58) / 0.32, 0.0, 1.0)
                if (ringP > 0.0 && ringP < 1.0) {
                    out += MorphPart.Ring("receive.absorb", x, x, 20.0 + 26.0 * AvatarMath.easeOutCubic(ringP), 2.8 * (1.0 - ringP), easeC * (1.0 - ringP) * 0.8)
                }
                out
            }
            "dock" -> {
                val easeC = AvatarMath.easeOutCubic(w)
                val tMs = clock.stateTime * 1000.0
                (0..1).mapNotNull { idx ->
                    val s = AvatarMath.clamp((clock.stateTime - (0.2 + idx * 1.3)) / 0.9, 0.0, 1.0)
                    if (s <= 0.0) return@mapNotNull null
                    val u = 1.0 - (1.0 - s).pow(3.0)
                    val a = tMs * 0.0011 + idx * PI
                    val tx = x + 42.0 * sin(a)
                    val ty = x + 42.0 * 0.5 * cos(a) + sin(tMs * 0.003 + idx) * 2.0
                    val sx = x - 120.0 + idx * 30.0
                    val sy = x + 95.0
                    MorphPart.Disc("dock.$idx", sx + (tx - sx) * u, sy + (ty - sy) * u, (7.0 + 3.0 * u) * easeC, easeC * AvatarMath.clamp(s * 4.0, 0.0, 1.0))
                }
            }
            "pencil" -> {
                val tMs = clock.stateTime * 1000.0
                val p = pencilPose(tMs)
                val rad = (p.rot - 90.0) * AvatarMath.DEG
                val px = x + (p.x + cos(rad) * 68.0) * w
                val py = x + (p.y + p.wig * 0.15 + sin(rad) * 68.0) * w
                val out = mutableListOf<MorphPart>(
                    MorphPart.Shape(
                        key = "pencil.shaft",
                        pathData = cfg.pencilBarPath,
                        translateX = px,
                        translateY = py,
                        rotateDeg = p.rot * w,
                        scale = AvatarMath.easeOutCubic(w),
                        centerOrigin = x,
                        opacity = AvatarMath.clamp(w * 1.6 - 0.3, 0.0, 1.0),
                    )
                )
                val inkPts = activePencilTrail(tMs)
                if (inkPts.size >= 2) {
                    out += MorphPart.Stroke("pencil.ink", inkPts, 6.0, AvatarMath.clamp(w * 1.2, 0.0, 1.0))
                }
                out
            }
            "bang" -> {
                val r = AvatarMath.easeOutCubic(AvatarMath.clamp(w * 1.1, 0.0, 1.0))
                val decay = exp(-(clock.stateTime % 2.2) * 5.5)
                val wobble = sin(clock.stateTime * 42.0) * 2.2 * decay
                listOf(
                    MorphPart.Shape(
                        key = "bang.bar",
                        pathData = cfg.bangBarPath,
                        translateX = x,
                        translateY = x - 26.0 - (1.0 - r) * 70.0,
                        rotateDeg = wobble,
                        pivotX = x,
                        pivotY = x - 74.0,
                        scale = AvatarMath.clamp(w * 1.2, 0.0, 1.0),
                        centerOrigin = x,
                        opacity = AvatarMath.clamp(w * 1.5 - 0.2, 0.0, 1.0),
                    )
                )
            }
            "standby" -> {
                val pulse = 0.5 + 0.5 * sin(clock.stateTime * 1000.0 * 0.0016)
                listOf(MorphPart.Disc("standby.halo", x, x, 26.0 + 7.0 * pulse, AvatarMath.easeOutCubic(w) * (0.06 + 0.1 * pulse)))
            }
            else -> emptyList()
        }
    }

    private fun dotsLiftPopTone(clock: MorphClock, staggerIdx: Double, amount: Double, reduced: Boolean): Triple<Double, Double, Double> {
        val m = cfg.m
        val phase = AvatarMath.fract(clock.stateTime * 1000.0 / m.liftPeriodMs + 0.119)
        val d = abs(phase - staggerIdx / 3.0)
        val dist = min(d, 1.0 - d)
        val g = if (reduced) 1.0 else exp(-(dist * dist) / (2.0 * 0.15 * 0.15))
        val active = if (reduced) 0.0 else 1.0
        val lift = g * m.liftAmp * amount * active
        val pop = 1.0 + active * (m.zoomFloor + m.zoomFloorAmt * g - 1.0)
        val tone = 1.0 - active * 0.5 * (1.0 - g)
        return Triple(lift, pop, tone)
    }

    private fun bounceHeight(t: Double): Double {
        val g = 1082.2060353798126
        val h0 = 40.0
        val tDrop = sqrt(2.0 * h0 / g)
        if (t < tDrop) return 0.5 * g * t * t
        val u = AvatarMath.fract((t - tDrop) / 0.62)
        return h0 - 208.0 * u * (1.0 - u)
    }

    private data class PencilPose(val x: Double, val y: Double, val wig: Double, val rot: Double)

    private fun pencilPose(tMs: Double): PencilPose {
        val m = cfg.m
        val phase = AvatarMath.fract(tMs / m.pencilPeriodMs)
        return if (phase < m.pencilDrawFrac) {
            val u = phase / m.pencilDrawFrac
            val s = u * u * (3.0 - 2.0 * u)
            val env = AvatarMath.clamp(u / 0.08, 0.0, 1.0) * AvatarMath.clamp((1.0 - u) / 0.08, 0.0, 1.0)
            PencilPose(-54.0 + 118.0 * s, 26.0, sin(u * 24.0) * 3.2 * env, 17.0 + sin(tMs * 6e-4))
        } else {
            val u = AvatarMath.easeInOutCubic((phase - m.pencilDrawFrac) / (1.0 - m.pencilDrawFrac))
            PencilPose(64.0 - 118.0 * u, 26.0 - 20.0 * sin(u * PI), 0.0, 17.0 - 2.0 * sin(u * PI) + sin(tMs * 6e-4))
        }
    }

    private fun pencilNib(tMs: Double): Vec2 {
        val p = pencilPose(tMs)
        return Vec2(x + p.x, x + p.y + p.wig + 19.0)
    }

    private fun activePencilTrail(tMs: Double): List<Vec2> {
        val m = cfg.m
        val curMs = AvatarMath.fract(tMs / m.pencilPeriodMs) * m.pencilPeriodMs
        val cap = min(curMs, m.pencilTrailMs)
        val filtered = pencilTrail.filter { it.first <= cap }
        val lastAt = filtered.lastOrNull()?.first ?: cap
        val combined = buildList {
            for (item in filtered) add(item.second)
            if (cap > lastAt) add(pencilNib(cap))
        }
        val slice64 = if (combined.size > 64) combined.subList(combined.size - 64, combined.size) else combined
        return if (curMs < m.pencilTrailMs) {
            slice64
        } else {
            val drop = floor((curMs - m.pencilTrailMs) / 1000.0 * m.trailSampleMsPerFrame).toInt().coerceIn(0, slice64.size)
            slice64.drop(drop)
        }
    }
}

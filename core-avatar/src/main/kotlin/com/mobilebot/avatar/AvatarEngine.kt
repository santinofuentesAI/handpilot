package com.mobilebot.avatar

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Serializable
data class BotAvatarTheme(
    val shapeName: String = "sphere",
    val inkArgb: Int = 0xFF111318.toInt(),
    val spotArgb: Int = 0xFFFFFFFF.toInt(),
    val cutout: Boolean = true,
    val glow: GlowConfig? = GlowPresets.GROK_BLUE,
    val accentArgb: Int = 0xFF4F7CFF.toInt(),
    val baseExpression: String = "neutral",
    val customShape: CustomShapeRecipe? = null,
)

data class AvatarRenderModel(
    val mode: String,
    val sizePx: Double,
    val center: Vec2,
    val bodyLoops: List<List<Vec2>>,
    val eyeLoops: List<List<Vec2>>,
    val glow: GlowRenderSpec?,
    val inkArgb: Int,
    val spotArgb: Int,
    val cutout: Boolean,
    val headTranslate: Vec2,
    val headRotationDeg: Double,
    val headScale: Double,
    val headOpacity: Double,
    val parts: List<MorphPart>,
    val markScale: Double,
    val zoom: Double,
)

enum class PokeKind { SPIN, BOUNCE, NOD }

enum class LookDirection(val rot: DoubleArray, val pos: DoubleArray) {
    LEFT(doubleArrayOf(0.0, -20.0, 0.0), doubleArrayOf(-0.1, 0.0)),
    RIGHT(doubleArrayOf(0.0, 20.0, 0.0), doubleArrayOf(0.1, 0.0)),
    UP(doubleArrayOf(-20.0, 0.0, 0.0), doubleArrayOf(0.0, 0.1)),
    DOWN(doubleArrayOf(20.0, 0.0, 0.0), doubleArrayOf(0.0, -0.1)),
    CENTER(doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0)),
}

/**
 * Low-level runtime executing clip interpolation, bridge clips, blink queue, gaze, pokes,
 * body crossfade springs, and morph behavior (`createRuntime` / `Yf`).
 */
class AvatarRuntime(
    private val cfg: AvatarConfig,
    zoomMul: Double = 1.0,
    isGazeAlways: Boolean = false,
    isReducedMotion: Boolean = false,
    initialBody: String? = null,
) {
    private val zoomMulClamped = AvatarMath.clamp(zoomMul, 0.2, 3.0)
    private val face = FaceMachine(cfg)
    private val morphBehavior = MorphBehavior(cfg, isReducedMotion = isReducedMotion)
    private val bodySpring = SpringState(1.0, 0.0, 1.0)

    private var activeBody: String = initialBody ?: "sphere"
    private var bodyLocked: Boolean = initialBody != null
    private var fadingBodies: List<Pair<String, Double>> = emptyList()

    private var rot = cfg.baseEulerDeg.copyOf()
    private var pos = doubleArrayOf(0.0, 0.0)
    private var squash = doubleArrayOf(1.0, 1.0)
    private var squashAnchor = 0.0
    private var zoom = cfg.c.runtime.zoomDefault * zoomMulClamped
    private var inspectBias = -1.0
    private var inspectFollow = true
    private var morphBaseRot: DoubleArray? = null

    private data class LookTween(var t: Double, val fromRot: DoubleArray, val toRot: DoubleArray, val fromPos: DoubleArray, val toPos: DoubleArray)
    private data class ActivePoke(val kind: PokeKind, var t: Double, val turns: Int)
    private data class LoadedClip(val clip: NormalizedClip, val name: String, val isPlaying: Boolean, val phase: Double, val isRest: Boolean)

    private var lookTween: LookTween? = null
    private var gazeHeld = false
    private var gazeAlways = isGazeAlways
    private var gazeTargetX = 0.0
    private var gazeTargetY = 0.0
    private var gazeCurrX = 0.0
    private var gazeCurrY = 0.0
    private var gazeHold = 0.0

    private var currentClip: NormalizedClip = cfg.restClip
    private var playhead = 0.0
    var isPlaying: Boolean = false
        private set
    private var loopable = true
    private var paused = false
    private var activeGoal: LoadedClip? = null
    private var pendingClip: LoadedClip? = null
    private var totalElapsed = 0.0
    var loopCount: Int = 0
        private set
    private var heldFace: String? = null
    private var pendingExprChange: (() -> Unit)? = null
    private var forceHideLids = false
    private var activePokes = mutableListOf<ActivePoke>()
    private var glowConfig: GlowConfig? = null

    val duration: Double get() = currentClip.duration
    val time: Double get() = playhead
    val faceName: String get() = face.name

    val isSettled: Boolean
        get() {
            val gazeSettled = paused || (gazeHold == (if (gazeHeld) 1.0 else 0.0) &&
                (!gazeHeld || (gazeCurrX == gazeTargetX && gazeCurrY == gazeTargetY)))
            return !isPlaying && activePokes.isEmpty() && fadingBodies.isEmpty() &&
                lookTween == null && pendingExprChange == null &&
                !face.isMorphing && face.blinkAmount() == null &&
                morphBehavior.snapshot().isSettled && gazeSettled
        }

    fun load(clip: NormalizedClip, playing: Boolean = true, transition: String = "bridge", phase: Double = 0.0) {
        val loaded = LoadedClip(clip, clip.name, playing, AvatarMath.clamp(phase, 0.0, 1.0) % 1.0, isRest = false)
        if (transition == "bridge" && activeGoal != null && (pendingClip != null || activeGoal?.name != clip.name)) {
            startBridge(loaded)
        } else {
            activateImmediate(loaded)
        }
    }

    fun play() {
        paused = false
        isPlaying = true
    }

    fun pause() {
        paused = true
        isPlaying = false
    }

    fun stop() {
        isPlaying = false
        seek(0.0)
    }

    fun rest() {
        paused = false
        val restGoal = LoadedClip(cfg.restClip, "rest", isPlaying = false, phase = 0.0, isRest = true)
        if (pendingClip == null && (activeGoal == null || activeGoal?.name == "rest")) {
            if (activeGoal == null) activateImmediate(restGoal)
            return
        }
        startBridge(restGoal)
    }

    fun seek(t: Double) {
        playhead = t
        lookTween = null
        pendingExprChange = null
        sampleTracks()
        face.seek(currentClip.expression, t)
        heldFace?.let { face.seek(listOf(ExpressionEvent(0.0, it, isThroughBlink = false)), 0.0) }
    }

    fun setBody(shapeName: String, instant: Boolean = false) {
        bodyLocked = true
        if (instant) {
            activeBody = shapeName
            fadingBodies = emptyList()
            bodySpring.x = 1.0
            bodySpring.v = 0.0
            return
        }
        if (shapeName != activeBody) {
            fadingBodies = blendedBodyWeights()
            activeBody = shapeName
            bodySpring.x = 0.0
            bodySpring.v = 0.0
            bodySpring.target = 1.0
        }
    }

    fun setMorph(stateName: String?, instant: Boolean = false) {
        morphBehavior.set(stateName)
        if (instant) morphBehavior.settle()
    }

    fun holdFace(exprName: String?) {
        if (exprName == heldFace) return
        heldFace = exprName
        enqueueExpr {
            val fallback = if (pendingClip == null) expressionAt(currentClip.expression, playhead) else expressionAt(pendingClip!!.clip.expression, 0.0)
            val target = exprName ?: fallback
            if (target != face.name) face.morph(target)
        }
    }

    fun setExpression(exprName: String, throughBlink: Boolean = false) {
        enqueueExpr {
            if (throughBlink && !cfg.isBlinkBlocking(exprName) && !cfg.isBlinkBlocking(face.name)) {
                face.lidMorph(exprName)
            } else {
                face.morph(exprName)
            }
        }
    }

    fun poke(kind: PokeKind, turns: Int = 1) {
        activePokes += ActivePoke(kind, 0.0, max(1, turns))
    }

    fun blink() {
        face.blink()
    }

    fun setGaze(gx: Double?, gy: Double?) {
        if (gx == null || gy == null) {
            gazeHeld = false
            return
        }
        val cx = AvatarMath.clamp(gx, -1.0, 1.0)
        val cy = AvatarMath.clamp(gy, -1.0, 1.0)
        if (gazeHold == 0.0) {
            gazeCurrX = cx
            gazeCurrY = cy
        }
        gazeHeld = true
        gazeTargetX = cx
        gazeTargetY = cy
    }

    fun setGazeAlways(always: Boolean) {
        gazeAlways = always
    }

    fun look(dir: LookDirection) {
        lookTween = LookTween(0.0, rot.copyOf(), dir.rot.copyOf(), pos.copyOf(), dir.pos.copyOf())
    }

    fun setGlow(glow: GlowConfig?) {
        glowConfig = glow
    }

    fun advance(rawDt: Double) {
        stepGaze()
        val dt = min(rawDt, cfg.c.runtime.maxAdvance)
        val morphFreeze = 1.0 - morphBehavior.snapshot().amount
        if (isPlaying) advanceClip(dt * morphFreeze)
        stepLook(dt)
        face.step(dt)
        pendingExprChange?.let { cb ->
            if ((face.blinkAmount() ?: effectiveLids()) == 0.0) {
                pendingExprChange = null
                cb()
            }
        }
        updateHideLids()
        stepBodyCrossfade(dt)
        activePokes = activePokes
            .map { it.copy(t = it.t + dt) }
            .filter { it.t < pokeDuration(it) }
            .toMutableList()
        morphBehavior.advance(dt)
        val snap = morphBehavior.snapshot()
        morphBaseRot = if (snap.amount > 0.0 || !snap.isSettled) {
            morphBaseRot ?: doubleArrayOf(round360(rot[0]), round360(rot[1]), round360(rot[2]))
        } else {
            null
        }
        totalElapsed += rawDt
    }

    fun buildRenderModel(
        theme: BotAvatarTheme,
        sizePx: Double,
        raySamples: Int = 192,
        includeHalo: Boolean = true,
        voiceAudioLevel: Double = 0.0,
        morphCompositor: MorphOverlayCompositor,
    ): AvatarRenderModel {
        val gOffset = if (gazeAlways && isPlaying && !paused) computeGazeDelta(activeBody, gazeCurrX, gazeCurrY) else null
        val gMul = cfg.c.gaze.Zb * gazeHold
        val pokeDelta = computePokes()
        val rawRot = doubleArrayOf(
            rot[0] + (gOffset?.rx ?: 0.0) * gMul + pokeDelta.pitch,
            rot[1] + (gOffset?.ry ?: 0.0) * gMul + pokeDelta.yaw,
            rot[2],
        )
        val rawPos = Vec2(
            pos[0] + (gOffset?.px ?: 0.0) * gMul,
            pos[1] + (gOffset?.py ?: 0.0) * gMul + pokeDelta.lift,
        )
        val rawSquash = Vec2(squash[0] * pokeDelta.sqX, squash[1] * pokeDelta.sqY)
        val inspectW = face.inspectWeight()
        val morphSnap = morphBehavior.snapshot()
        val morphActiveWeight = 1.0 - morphSnap.amount
        val spinDeg = morphSnap.spin % AvatarMath.TAU / AvatarMath.DEG
        val anchorRot = morphBaseRot ?: doubleArrayOf(0.0, 0.0, 0.0)
        fun blendRot(idx: Int) = anchorRot[idx] + (rawRot[idx] - anchorRot[idx]) * morphActiveWeight
        val yawDeg = blendRot(1)
        val quat = AvatarMath.eulerToQuat(blendRot(0) * AvatarMath.DEG, (yawDeg + spinDeg) * AvatarMath.DEG, blendRot(2) * AvatarMath.DEG)
        val finalPos = if (morphActiveWeight == 1.0) rawPos else Vec2(rawPos.x * morphActiveWeight, rawPos.y * morphActiveWeight)
        val finalSquash = if (morphActiveWeight == 1.0) rawSquash else Vec2(1.0 + (rawSquash.x - 1.0) * morphActiveWeight, 1.0 + (rawSquash.y - 1.0) * morphActiveWeight)

        val eyes = if (morphSnap.amount >= cfg.c.runtime.morphHideEyes) null else computeEyeDescriptors(yawDeg, inspectW)
        val activeGlow = glowConfig ?: theme.glow
        val midT = 0.5 + 0.5 * sin(totalElapsed * 1000.0 / 860.0)

        val bodies = blendedBodyWeights()
        val isCustomBody = theme.customShape != null
        val isPureSphere = !isCustomBody && morphSnap.kind == null && morphSnap.isSettled && bodies.size == 1 && bodies[0].first == "sphere"

        val radius = zoom * sizePx * 0.5
        val center = Vec2(
            sizePx * 0.5 + radius * finalPos.x,
            sizePx * 0.5 - radius * (squashAnchor * (1.0 - finalSquash.y) + finalPos.y),
        )
        val absRadius = abs(radius)
        val absSq = Vec2(abs(finalSquash.x), abs(finalSquash.y))

        if (isPureSphere) {
            if (absRadius <= 0.0 || absSq.x <= 0.0 || absSq.y <= 0.0) {
                return AvatarRenderModel("sphere", sizePx, center, emptyList(), emptyList(), null, theme.inkArgb, theme.spotArgb, theme.cutout, Vec2(0.0, 0.0), 0.0, 1.0, 1.0, emptyList(), 1.0, 1.0)
            }
            val eyeSegs = SphericalEyeGeometry.projectEyesOnSphere(eyes, quat, finalSquash, absRadius, cfg)
            val (bodySegs, extraEyeSegs) = if (theme.cutout) {
                SphericalEyeGeometry.buildSphereBodyAndEyesCutout(absSq, eyeSegs)
            } else {
                listOf(SphericalEyeGeometry.fullEllipseLoop(absSq, 1.0)) to eyeSegs
            }
            fun toScreen(ring: List<PathSeg>) = SphericalEyeGeometry.subdividePathSegsToPoints(ring).map { pt ->
                Vec2(center.x + pt.x * radius, center.y - pt.y * radius)
            }
            val glowSpec = activeGlow?.let { GlowCalculator.compute(it, midT, center, absRadius, absSq, includeHalo) }
            return AvatarRenderModel(
                mode = "sphere",
                sizePx = sizePx,
                center = center,
                bodyLoops = bodySegs.map(::toScreen),
                eyeLoops = extraEyeSegs.map(::toScreen),
                glow = glowSpec,
                inkArgb = theme.inkArgb,
                spotArgb = theme.spotArgb,
                cutout = theme.cutout,
                headTranslate = Vec2(0.0, 0.0),
                headRotationDeg = 0.0,
                headScale = 1.0,
                headOpacity = 1.0,
                parts = emptyList(),
                markScale = 1.0,
                zoom = 1.0,
            )
        }

        // Custom body silhouette(s) +/or morph target outline interpolation
        val customSpec = theme.customShape?.let { ShapeLibrary.fromCustomRecipe(it, cfg.shapes.canvasCenter) }
        val shapeSpecs = if (customSpec != null) {
            val scaleToScreen = absRadius / 60.72
            val cxDesign = cfg.shapes.canvasCenter
            val mappedBody = customSpec.outlinePoints.map { p ->
                Vec2(
                    center.x + (p.x - cxDesign) * scaleToScreen * absSq.x,
                    center.y + (p.y - cxDesign) * scaleToScreen * absSq.y,
                )
            }
            listOf(Triple(mappedBody, 1.0, customSpec))
        } else {
            bodies.map { (shapeName, weight) ->
                val spec = cfg.shapes.getOrNull(shapeName) ?: cfg.shapes.getOrNull("sphere")!!
                val ringDesign = spec.outlinePoints
                val scaleToScreen = absRadius / 60.72
                val cxDesign = cfg.shapes.canvasCenter
                val mappedBody = ringDesign.map { p ->
                    Vec2(
                        center.x + (p.x - cxDesign) * scaleToScreen * absSq.x,
                        center.y + (p.y - cxDesign) * scaleToScreen * absSq.y,
                    )
                }
                Triple(mappedBody, weight, spec)
            }
        }

        val allRings = shapeSpecs.map { it.first }
        val baseAngles = RadialOutlineMorpher.baseAnglesForCount(raySamples)
        val angleTable = RadialOutlineMorpher.buildAngleTable(baseAngles, allRings, center)
        val blendedOutline = RadialOutlineMorpher.blendWeighted(
            shapeSpecs.map { (ring, w, _) ->
                RadialOutlineMorpher.resampleByRays(listOf(ring), center, angleTable) to w
            }
        )

        val morphComp = if (morphSnap.kind == null && morphSnap.isSettled) null else morphCompositor.compose(morphSnap, sizePx, voiceAudioLevel)
        val finalBodyLoop = if (morphComp == null || morphComp.core.round == 0.0) {
            blendedOutline
        } else {
            val scaleFactor = absRadius / cfg.xCenter
            val targetScreen = morphComp.core.ring.map { pt ->
                Vec2(center.x + (pt.x - cfg.xCenter) * scaleFactor, center.y + (pt.y - cfg.xCenter) * scaleFactor)
            }
            val resampledTarget = RadialOutlineMorpher.resampleStar(targetScreen, center, angleTable)
            RadialOutlineMorpher.lerpOutlines(blendedOutline, resampledTarget, morphComp.core.round)
        }

        val primarySpec = shapeSpecs.maxByOrNull { it.second }?.third
        val eyeLoopsScreen = if (eyes == null) {
            emptyList()
        } else if (primarySpec?.eyeMetrics != null) {
            SphericalEyeGeometry.projectEyesForCustomShape(eyes, primarySpec.eyeMetrics, absRadius).map { loop ->
                loop.map { p -> Vec2(center.x + p.x * radius, center.y - p.y * radius) }
            }
        } else {
            SphericalEyeGeometry.projectEyesOnSphere(eyes, quat, finalSquash, absRadius, cfg).map { segs ->
                SphericalEyeGeometry.subdividePathSegsToPoints(segs).map { p -> Vec2(center.x + p.x * radius, center.y - p.y * radius) }
            }
        }

        val markScale = cfg.c.runtime.zoomDefault * sizePx * 0.5 / cfg.xCenter
        val headT = morphComp?.let {
            val s = 1.0 - morphSnap.amount
            val k = if (morphSnap.amount > 0.0) (it.core.scale - s) / morphSnap.amount else 0.0
            Triple(
                Vec2(it.core.dx * markScale, it.core.dy * markScale),
                it.core.rotation,
                Pair(s + k * (cfg.c.runtime.zoomDefault / zoom) * morphSnap.amount, it.core.opacity),
            )
        }
        val glowSpec = if (morphComp == null && activeGlow != null) {
            GlowCalculator.compute(activeGlow, midT, center, absRadius, absSq, includeHalo)
        } else null

        return AvatarRenderModel(
            mode = if (morphComp == null) "shape" else "morph",
            sizePx = sizePx,
            center = center,
            bodyLoops = listOf(finalBodyLoop),
            eyeLoops = eyeLoopsScreen,
            glow = glowSpec,
            inkArgb = theme.inkArgb,
            spotArgb = theme.spotArgb,
            cutout = theme.cutout,
            headTranslate = headT?.first ?: Vec2(0.0, 0.0),
            headRotationDeg = headT?.second ?: 0.0,
            headScale = headT?.third?.first ?: 1.0,
            headOpacity = headT?.third?.second ?: 1.0,
            parts = morphComp?.parts ?: emptyList(),
            markScale = markScale,
            zoom = morphComp?.zoom ?: 1.0,
        )
    }

    // ---- Private Runtime Internals ----

    private fun activateImmediate(loaded: LoadedClip) {
        pendingClip = null
        applyClipHeader(loaded.clip)
        activeGoal = loaded
        loopable = true
        if (!loaded.isPlaying) {
            seek(0.0)
            if (loaded.isRest) gazeHold = 0.0
            return
        }
        isPlaying = true
        if (loaded.phase > 0.0) seek(loaded.phase * loaded.clip.duration)
        face.release()
        if (loaded.phase <= 0.0) triggerExprEvents(-1e-9, 0.0)
    }

    private fun startBridge(goal: LoadedClip) {
        val from = captureRestState()
        val to = sampleClipRestFrame(goal.clip)
        pendingClip = goal
        applyClipHeader(buildBridgeClip(from, to))
        loopable = false
        isPlaying = true
        if (heldFace == null && from.expr != to.expr) {
            enqueueExpr { face.morph(to.expr) }
        }
    }

    private fun applyClipHeader(clip: NormalizedClip) {
        isPlaying = false
        currentClip = clip
        playhead = 0.0
        squashAnchor = clip.squashAnchor
        if (clip.body != null && !bodyLocked) activeBody = clip.body
        inspectBias = clip.inspectBias ?: inspectBias
        inspectFollow = clip.inspectFollow ?: inspectFollow
    }

    private fun sampleTracks() {
        evalTrack(currentClip.position, playhead)?.let { pos = doubleArrayOf(it[0], it[1]) } ?: run { pos = doubleArrayOf(0.0, 0.0) }
        evalTrack(currentClip.rotation, playhead)?.let { rot = doubleArrayOf(it[0], it[1], it[2]) } ?: run { rot = doubleArrayOf(0.0, 0.0, 0.0) }
        evalTrack(currentClip.squash, playhead)?.let { squash = doubleArrayOf(it[0], it[1]) } ?: run { squash = doubleArrayOf(1.0, 1.0) }
        evalTrack(currentClip.zoom, playhead)?.let { zoom = AvatarMath.clamp(it[0], 0.25, 2.5) * zoomMulClamped }
    }

    private fun evalTrack(kfs: List<NumericKeyframe>, t: Double): DoubleArray? {
        if (kfs.isEmpty()) return null
        if (t <= kfs.first().t) return kfs.first().v
        if (t >= kfs.last().t) return kfs.last().v
        var i = 0
        while (i < kfs.size - 2 && kfs[i + 1].t <= t) i++
        val a = kfs[i]
        val b = kfs[i + 1]
        val u = (t - a.t) / max(b.t - a.t, 1e-9)
        val eased = AvatarMath.solveCubicBezier(u, a.ease)
        return DoubleArray(a.v.size) { k -> a.v[k] + (b.v[k] - a.v[k]) * eased }
    }

    private fun advanceClip(dt: Double) {
        val prev = playhead
        var next = prev + dt
        if (next >= currentClip.duration) {
            triggerExprEvents(prev, currentClip.duration)
            if (loopable) {
                loopCount += 1
                val goal = activeGoal
                if (pendingClip == null && goal != null && !isRestCompatible(captureRestState(), sampleClipRestFrame(goal.clip))) {
                    startBridge(goal.copy(isPlaying = true, phase = 0.0, isRest = false))
                    return
                }
                next -= currentClip.duration
                if (next >= currentClip.duration) next = 0.0
                triggerExprEvents(-1e-9, next)
                playhead = next
            } else {
                playhead = currentClip.duration
                isPlaying = false
                pendingClip?.let { activateImmediate(it) }
            }
        } else {
            triggerExprEvents(prev, next)
            playhead = next
        }
        lookTween = null
        sampleTracks()
    }

    private fun triggerExprEvents(t0: Double, t1: Double) {
        if (heldFace != null) return
        for (ev in currentClip.expression) {
            if (ev.t > t0 && ev.t <= t1) enqueueExpr { face.play(ev) }
        }
    }

    private fun enqueueExpr(action: () -> Unit) {
        if ((face.blinkAmount() ?: effectiveLids()) > 0.0) {
            pendingExprChange = action
        } else {
            action()
            updateHideLids()
        }
    }

    private fun rawLids(): Double = evalTrack(currentClip.lids, playhead)?.getOrNull(0)?.let { AvatarMath.clamp(it, 0.0, 1.0) } ?: 0.0
    private fun effectiveLids(): Double = if (forceHideLids) 0.0 else rawLids()

    private fun updateHideLids() {
        if (!cfg.allowsBlinkOverride(face.name) || face.isMorphing) {
            forceHideLids = true
        } else if (forceHideLids && rawLids() == 0.0) {
            forceHideLids = false
        }
    }

    private fun computeEyeDescriptors(yawDeg: Double, inspectWeight: Double): List<EyeDescriptor> {
        val inspected = SphericalEyeGeometry.applyInspectWeight(
            eyes = face.currentEyes(),
            inspectWeight = inspectWeight,
            bias = inspectBias,
            isFollowingTurn = inspectFollow,
            yawDeg = yawDeg,
            cfg = cfg,
        )
        val blinkAmt = face.blinkAmount() ?: effectiveLids()
        return if (blinkAmt <= 1e-4) inspected else inspected.map { SphericalEyeGeometry.squeezeLids(it, blinkAmt, cfg) }
    }

    private fun stepGaze() {
        if (paused || (!gazeHeld && gazeHold == 0.0)) return
        val y = cfg.c.gaze.Yb
        val snap = cfg.c.runtime.gazeSnap
        fun approach(c: Double, t: Double): Double {
            val n = c + (t - c) * y
            return if (abs(t - n) < snap) t else n
        }
        gazeCurrX = approach(gazeCurrX, gazeTargetX)
        gazeCurrY = approach(gazeCurrY, gazeTargetY)
        gazeHold = approach(gazeHold, if (gazeHeld) 1.0 else 0.0)
        if (isPlaying) return
        sampleTracks()
        val delta = computeGazeDelta(activeBody, gazeCurrX, gazeCurrY)
        rot = doubleArrayOf(
            rot[0] + (delta.rx - rot[0]) * gazeHold,
            rot[1] + (delta.ry - rot[1]) * gazeHold,
            rot[2] * (1.0 - gazeHold),
        )
        pos = doubleArrayOf(
            pos[0] + (delta.px - pos[0]) * gazeHold,
            pos[1] + (delta.py - pos[1]) * gazeHold,
        )
    }

    private data class GazeDelta(val rx: Double, val ry: Double, val px: Double, val py: Double)

    private fun computeGazeDelta(body: String, gx: Double, gy: Double): GazeDelta {
        val g = cfg.c.gaze
        val isCustom = body != "sphere"
        val mul = g.Qb[body] ?: 1.0
        return GazeDelta(
            rx = -(if (isCustom) g.rxShape else g.rxSphere) * mul * gy,
            ry = (if (isCustom) g.ryShape else g.rySphere) * mul * gx,
            px = (if (isCustom) g.pxShape else g.pxSphere) * gx,
            py = (if (isCustom) g.pyShape else g.pySphere) * gy,
        )
    }

    private fun stepLook(dt: Double) {
        val lk = lookTween ?: return
        lk.t += dt
        val u = min(lk.t / cfg.c.runtime.lookDuration, 1.0)
        val eased = AvatarMath.solveCubicBezier(u, cfg.c.ease.vx.toDoubleArray())
        rot = DoubleArray(3) { i -> lk.fromRot[i] + (lk.toRot[i] - lk.fromRot[i]) * eased }
        pos = DoubleArray(2) { i -> lk.fromPos[i] + (lk.toPos[i] - lk.fromPos[i]) * eased }
        if (u >= 1.0) {
            rot = lk.toRot
            pos = lk.toPos
            lookTween = null
        }
    }

    private fun stepBodyCrossfade(dt: Double) {
        if (fadingBodies.isEmpty()) return
        bodySpring.stepSubstepped(cfg.c.runtime.bodySpringFreq, 1.0, dt)
        if (abs(bodySpring.x - 1.0) < 0.001 && abs(bodySpring.v) < 0.01) {
            bodySpring.x = 1.0
            bodySpring.v = 0.0
            fadingBodies = emptyList()
        }
    }

    private fun blendedBodyWeights(): List<Pair<String, Double>> {
        if (fadingBodies.isEmpty()) return listOf(activeBody to 1.0)
        val blend = AvatarMath.easeInOutCubic(AvatarMath.clamp(bodySpring.x, 0.0, 1.0))
        val map = LinkedHashMap<String, Double>()
        for ((b, w) in fadingBodies) map[b] = (map[b] ?: 0.0) + w * (1.0 - blend)
        map[activeBody] = (map[activeBody] ?: 0.0) + blend
        val filtered = map.entries.filter { it.value > cfg.c.runtime.bodyWeightEps }
        val total = filtered.sumOf { it.value }.coerceAtLeast(1e-9)
        return filtered.map { it.key to (it.value / total) }
    }

    private data class RestFrame(val rot: DoubleArray, val pos: DoubleArray, val scl: DoubleArray, val zoom: Double, val lids: Double, val expr: String, val squashAnchor: Double)

    private fun captureRestState(): RestFrame = RestFrame(
        rot.copyOf(), pos.copyOf(), squash.copyOf(), zoom / zoomMulClamped, effectiveLids(), face.name, squashAnchor
    )

    private fun sampleClipRestFrame(clip: NormalizedClip): RestFrame {
        val t = clip.restTime
        var expr = "neutral"
        var found = false
        for (ev in clip.expression) {
            if (!found) {
                expr = ev.name
                found = true
            }
            if (ev.t <= t + 1e-9) expr = ev.name
        }
        return RestFrame(
            rot = evalTrack(clip.rotation, t) ?: doubleArrayOf(0.0, 0.0, 0.0),
            pos = evalTrack(clip.position, t) ?: doubleArrayOf(0.0, 0.0),
            scl = evalTrack(clip.squash, t) ?: doubleArrayOf(1.0, 1.0),
            zoom = evalTrack(clip.zoom, t)?.getOrNull(0) ?: cfg.c.runtime.zoomDefault,
            lids = evalTrack(clip.lids, t)?.getOrNull(0)?.let { AvatarMath.clamp(it, 0.0, 1.0) } ?: 0.0,
            expr = expr,
            squashAnchor = clip.squashAnchor,
        )
    }

    private fun isRestCompatible(a: RestFrame, b: RestFrame): Boolean {
        fun degDiff(x: Double, y: Double) = abs(((x - y) % 360.0 + 540.0) % 360.0 - 180.0)
        return degDiff(a.rot[0], b.rot[0]) < 4.0 &&
            degDiff(a.rot[1], b.rot[1]) < 4.0 &&
            degDiff(a.rot[2], b.rot[2]) < 4.0 &&
            abs(a.pos[0] - b.pos[0]) < 0.015 &&
            abs(a.pos[1] - b.pos[1]) < 0.015 &&
            abs(a.scl[0] - b.scl[0]) < 0.02 &&
            abs(a.scl[1] - b.scl[1]) < 0.02 &&
            abs(a.zoom - b.zoom) < 0.02 &&
            abs(a.lids - b.lids) < 0.05
    }

    private fun buildBridgeClip(from: RestFrame, to: RestFrame): NormalizedClip {
        val dur = cfg.c.durations.lidMorph
        val eFrom = cfg.c.ease.dx.toDoubleArray()
        val eTo = cfg.c.ease.nr.toDoubleArray()
        fun kfs(a: DoubleArray, b: DoubleArray) = listOf(NumericKeyframe(0.0, a, eFrom), NumericKeyframe(dur, b, eTo))
        val alignedRot = DoubleArray(3) { i -> to.rot[i] + 360.0 * kotlin.math.round((from.rot[i] - to.rot[i]) / 360.0) }
        return NormalizedClip(
            name = "bridge",
            duration = dur,
            body = null,
            squashAnchor = from.squashAnchor,
            restTime = 0.0,
            inspectBias = null,
            inspectFollow = null,
            position = kfs(from.pos, to.pos),
            rotation = kfs(from.rot, alignedRot),
            squash = kfs(from.scl, to.scl),
            zoom = kfs(doubleArrayOf(from.zoom), doubleArrayOf(to.zoom)),
            lids = if (from.lids == 0.0 && to.lids == 0.0) emptyList() else kfs(doubleArrayOf(from.lids), doubleArrayOf(to.lids)),
            expression = emptyList(),
        )
    }

    private fun expressionAt(events: List<ExpressionEvent>, t: Double): String {
        var name = "neutral"
        for (ev in events) {
            if (ev.t > t + 1e-9) break
            name = ev.name
        }
        return name
    }

    private fun pokeDuration(p: ActivePoke): Double = when (p.kind) {
        PokeKind.SPIN -> 0.9 + 0.4 * (p.turns - 1)
        PokeKind.BOUNCE -> 0.62
        PokeKind.NOD -> 0.5
    }

    private data class PokeDelta(val pitch: Double, val yaw: Double, val lift: Double, val sqX: Double, val sqY: Double)

    private fun computePokes(): PokeDelta {
        var pitch = 0.0
        var yaw = 0.0
        var lift = 0.0
        var sqX = 1.0
        var sqY = 1.0
        for (p in activePokes) {
            val u = min(1.0, p.t / pokeDuration(p))
            when (p.kind) {
                PokeKind.SPIN -> yaw += 180.0 * p.turns * (1.0 - cos(PI * u))
                PokeKind.NOD -> pitch += 16.0 * AvatarMath.sinSquaredWindow(u, 0.0, 1.0)
                PokeKind.BOUNCE -> {
                    val squashPhase = AvatarMath.sinSquaredWindow(u, 0.0, 0.18) + AvatarMath.sinSquaredWindow(u, 0.82, 1.0)
                    val stretchPhase = AvatarMath.sinSquaredWindow(u, 0.18, 0.82)
                    lift += 0.3 * sin(PI * AvatarMath.clamp((u - 0.14) / 0.72, 0.0, 1.0))
                    sqX *= 1.0 + 0.08 * squashPhase - 0.04 * stretchPhase
                    sqY *= 1.0 - 0.1 * squashPhase + 0.06 * stretchPhase
                }
            }
        }
        return PokeDelta(pitch, yaw, lift, sqX, sqY)
    }

    private fun round360(deg: Double): Double = 360.0 * kotlin.math.round(deg / 360.0)
}

/**
 * High-level 53-state machine (`createStateMachine` / `Nx`) mapping agent lifecycle events
 * to clips, morphs, auto-transitions (`blocked -> drowsy`, `finished -> idle`), and seeded shuffling.
 */
class AvatarStateMachine(
    private val cfg: AvatarConfig,
    val runtime: AvatarRuntime,
    initialState: String = "idle",
    seed: Int = 1,
    isCompact: Boolean = false,
    isResting: Boolean = false,
    private val firstPhase: Double? = null,
) {
    private val rng = AvatarMath.seededPrng(seed)
    private val decks = HashMap<List<String>, MutableList<String>>()
    private var compact = isCompact
    private var resting = isResting
    private var emphasis = false
    private var hasPlayedOnce = isResting
    private var stateElapsed = 0.0
    private var sequentialIdx = 0
    private var lastLoopCount = runtime.loopCount

    var state: String = initialState
        private set
    var currentClipName: String? = null
        private set
    private var stateDef: StateDefinition = cfg.bundle.states[initialState]
        ?: cfg.bundle.states.getValue("idle")

    init {
        if (resting) runtime.rest()
        enterState(initialState)
    }

    fun setState(nextState: String) {
        if (nextState != state && nextState in cfg.bundle.states) {
            enterState(nextState)
        }
    }

    fun setCompact(value: Boolean) { compact = value }

    fun setEmphasis(value: Boolean) {
        if (value != emphasis) {
            emphasis = value
            applyHeldFace()
        }
    }

    fun setResting(value: Boolean) {
        if (value != resting) {
            resting = value
            if (!resting) {
                startNextClip()
            } else {
                runtime.rest()
                currentClipName = null
            }
        }
    }

    fun advance(dt: Double) {
        if (resting) return
        stateElapsed += dt
        val next = stateDef.next
        val hold = stateDef.holdSeconds
        if (next != null && hold != null && stateElapsed >= hold) {
            enterState(next)
            return
        }
        if (runtime.loopCount != lastLoopCount) {
            val clips = activeClipPool()
            if (next != null && hold == null) {
                sequentialIdx += 1
                if (sequentialIdx >= clips.size) {
                    enterState(next)
                    return
                }
            }
            startNextClip()
        }
    }

    private fun enterState(target: String) {
        state = target
        stateDef = cfg.bundle.states[target] ?: cfg.bundle.states.getValue("idle")
        stateElapsed = 0.0
        sequentialIdx = 0
        runtime.setMorph(stateDef.morph)
        applyHeldFace()
        if (!resting) startNextClip()
    }

    private fun applyHeldFace() {
        val chosen = stateDef.face ?: if (emphasis) "surprised" else baseExpression?.takeIf { it != "neutral" }
        runtime.holdFace(chosen)
    }

    private var baseExpression: String? = null

    fun setBaseExpression(expr: String) {
        baseExpression = cfg.normalizeExpression(expr)
        applyHeldFace()
    }

    companion object {
        fun groupedStates(cfg: AvatarConfig): List<LifecycleGroup> = cfg.bundle.lifecycleGroups
    }

    private fun activeClipPool(): List<String> =
        if (compact && stateDef.compactClips != null) stateDef.compactClips!! else stateDef.clips

    private fun startNextClip() {
        val clips = activeClipPool()
        val isSeq = stateDef.next != null && stateDef.holdSeconds == null
        val clipName = if (isSeq) {
            clips.getOrNull(sequentialIdx)
        } else {
            val deck = decks.getOrPut(clips) { mutableListOf() }
            if (deck.isEmpty()) deck.addAll(AvatarMath.shuffleAvoidingRepeat(clips, rng, currentClipName))
            deck.removeFirstOrNull()
        }
        lastLoopCount = runtime.loopCount
        if (clipName == null || clipName == currentClipName) return
        val phaseZero = hasPlayedOnce || isSeq
        val phase = if (phaseZero) 0.0 else (firstPhase ?: rng())
        runtime.load(cfg.clipByName(clipName), playing = true, transition = "bridge", phase = phase)
        hasPlayedOnce = true
        currentClipName = clipName
        lastLoopCount = runtime.loopCount
    }
}

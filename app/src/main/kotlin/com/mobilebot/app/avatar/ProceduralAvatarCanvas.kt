package com.mobilebot.app.avatar

import android.graphics.Matrix
import android.graphics.Path as AndroidPath
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mobilebot.avatar.AvatarConfig
import com.mobilebot.avatar.AvatarRenderModel
import com.mobilebot.avatar.AvatarRuntime
import com.mobilebot.avatar.AvatarStateMachine
import com.mobilebot.avatar.BotAvatarTheme
import com.mobilebot.avatar.MorphOverlayCompositor
import com.mobilebot.avatar.MorphPart
import com.mobilebot.avatar.PokeKind
import com.mobilebot.avatar.Vec2
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.max
import kotlin.math.min

/**
 * Zero-dependency Compose procedural vector renderer for MobileBot personal avatars.
 * Supports all 53 states, 25 shapes, spherical pseudo-3D eyes, 49-stop glow, touch gaze/poke,
 * audio-reactive voice wave modulation, and adaptive FPS/ray scaling for 4 GB phones.
 */
@Composable
fun ProceduralAvatar(
    config: AvatarConfig,
    state: String,
    theme: BotAvatarTheme,
    seed: Int = 1,
    size: Dp = 96.dp,
    maxFps: Int = 60,
    raySamples: Int = 192,
    includeHalo: Boolean = true,
    voiceAudioLevel: Double = 0.0,
    interactive: Boolean = true,
    onPoke: (() -> Unit)? = null,
    petAccessory: PixelPetAccessory = PixelPetAccessory.NONE,
    thermalHot: Boolean = false,
    lowBattery: Boolean = false,
    tokensPerSec: Double = 0.0,
    modifier: Modifier = Modifier,
) {
    val pixelPetKind = PixelPetKind.fromShapeName(theme.shapeName)
    if (pixelPetKind != null) {
        PixelPetAvatar(
            kind = pixelPetKind,
            state = state,
            size = size,
            voiceAudioLevel = voiceAudioLevel,
            interactive = interactive,
            onPoke = onPoke,
            accessory = petAccessory,
            thermalHot = thermalHot,
            lowBattery = lowBattery,
            tokensPerSec = tokensPerSec,
            tintColor = if (theme.accentArgb != 0 && theme.accentArgb != 0xFF4F7CFF.toInt()) Color(theme.accentArgb) else null,
            modifier = modifier,
        )
        return
    }
    val customPet = CustomPixelPetRegistry.findByShapeName(theme.shapeName)
    if (customPet != null) {
        CustomPixelPetAvatar(
            pet = customPet,
            state = state,
            size = size,
            voiceAudioLevel = voiceAudioLevel,
            interactive = interactive,
            onPoke = onPoke,
            accessory = petAccessory,
            thermalHot = thermalHot,
            lowBattery = lowBattery,
            tokensPerSec = tokensPerSec,
            modifier = modifier,
        )
        return
    }
    val sizePx = with(LocalDensity.current) { size.toPx().toDouble() }
    val isCompact = size < 48.dp
    val compositor = remember(config) { MorphOverlayCompositor(config) }
    val runtime = remember(config, theme.shapeName) {
        AvatarRuntime(config, isGazeAlways = interactive, initialBody = theme.shapeName)
    }
    val stateMachine = remember(runtime, seed) {
        AvatarStateMachine(config, runtime, initialState = state, seed = seed, isCompact = isCompact)
    }

    LaunchedEffect(theme.shapeName, theme.customShape) {
        runtime.setBody(theme.shapeName)
    }
    LaunchedEffect(theme.baseExpression) {
        stateMachine.setBaseExpression(theme.baseExpression)
    }
    LaunchedEffect(state) {
        stateMachine.setState(state)
    }
    LaunchedEffect(isCompact) {
        stateMachine.setCompact(isCompact)
    }

    var frameTick by remember { mutableLongStateOf(0L) }
    val clampedMaxFps = maxFps.coerceIn(1, 30)
    val frameStepNs = 1_000_000_000L / clampedMaxFps
    val isStaticCompact = !interactive && isCompact && (state == "idle" || state == "finished")

    LaunchedEffect(state, theme.shapeName, clampedMaxFps, isStaticCompact) {
        if (isStaticCompact) {
            // Static message badge avatar: advance once to settle geometry, then stay at 0% CPU.
            stateMachine.advance(0.016)
            runtime.advance(0.016)
            frameTick = frameTick + 1L
            return@LaunchedEffect
        }
        val isLowActivityState = state == "idle" || state == "finished"
        val idleStepMs = if (isLowActivityState) max(66L, 1000L / clampedMaxFps) else 0L
        var lastNs = 0L
        var lastDrawNs = 0L
        while (isActive) {
            if (isLowActivityState && !runtime.isPlaying) {
                delay(idleStepMs)
                val dt = idleStepMs / 1000.0
                stateMachine.advance(dt)
                runtime.advance(dt)
                frameTick = frameTick + 1L
                lastNs = 0L
                continue
            }
            withFrameNanos { nowNs ->
                if (lastNs == 0L) {
                    lastNs = nowNs
                    lastDrawNs = nowNs
                    frameTick = nowNs
                    return@withFrameNanos
                }
                val dt = ((nowNs - lastNs) / 1_000_000_000.0).coerceIn(0.0, 0.1)
                lastNs = nowNs
                stateMachine.advance(dt)
                runtime.advance(dt)
                if (nowNs - lastDrawNs >= frameStepNs) {
                    lastDrawNs = nowNs
                    frameTick = nowNs
                }
            }
        }
    }

    val gestureMod = if (interactive) {
        Modifier
            .pointerInput(runtime) {
                detectTapGestures(
                    onTap = {
                        runtime.poke(PokeKind.BOUNCE)
                        runtime.blink()
                        onPoke?.invoke()
                    },
                    onDoubleTap = {
                        runtime.poke(PokeKind.SPIN, turns = 1)
                    },
                )
            }
            .pointerInput(runtime, sizePx) {
                detectDragGestures(
                    onDragEnd = { runtime.setGaze(null, null) },
                    onDragCancel = { runtime.setGaze(null, null) },
                    onDrag = { change, _ ->
                        val nx = ((change.position.x / sizePx) - 0.5) * 2.0
                        val ny = -((change.position.y / sizePx) - 0.5) * 2.0
                        runtime.setGaze(nx, ny)
                    },
                )
            }
    } else {
        Modifier
    }

    val paintPool = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val haloPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val bodyPath = remember { AndroidPath() }
    val eyesPath = remember { AndroidPath() }
    val cutoutPath = remember { AndroidPath() }
    val partPath = remember { AndroidPath() }

    Canvas(
        modifier = modifier
            .size(size)
            .then(gestureMod),
    ) {
        // Trigger redraw when frameTick updates
        @Suppress("UNUSED_EXPRESSION")
        frameTick

        val model = runtime.buildRenderModel(
            theme = theme,
            sizePx = this.size.minDimension.toDouble(),
            raySamples = if (isCompact) min(raySamples, 64) else raySamples,
            includeHalo = includeHalo && !isCompact,
            voiceAudioLevel = voiceAudioLevel,
            morphCompositor = compositor,
        )

        drawAvatarModel(
            model = model,
            config = config,
            bodyPath = bodyPath,
            eyesPath = eyesPath,
            cutoutPath = cutoutPath,
            partPath = partPath,
            paint = paintPool,
            haloPaint = haloPaint,
        )
    }
}

private fun DrawScope.drawAvatarModel(
    model: AvatarRenderModel,
    config: AvatarConfig,
    bodyPath: AndroidPath,
    eyesPath: AndroidPath,
    cutoutPath: AndroidPath,
    partPath: AndroidPath,
    paint: android.graphics.Paint,
    haloPaint: android.graphics.Paint,
) {
    val zoomScale = model.zoom.toFloat()
    val zoomPivot = (model.sizePx * 0.5 + (config.m.markOffset - config.xCenter) * model.markScale).toFloat()

    withTransform({
        if (zoomScale != 1f) {
            scale(zoomScale, zoomScale, androidx.compose.ui.geometry.Offset(zoomPivot, zoomPivot))
        }
    }) {
        // 1. Draw morph overlay parts behind/around head
        if (model.parts.isNotEmpty()) {
            val ms = model.markScale.toFloat()
            val half = (model.sizePx * 0.5).toFloat()
            val xc = (-config.xCenter).toFloat()
            withTransform({
                translate(half, half)
                scale(ms, ms, androidx.compose.ui.geometry.Offset.Zero)
                translate(xc, xc)
            }) {
                drawMorphParts(model.parts, Color(model.inkArgb), partPath)
            }
        }

        // 2. Draw head group (body + eyes + glow)
        withTransform({
            val cx = model.center.x.toFloat()
            val cy = model.center.y.toFloat()
            val tx = model.headTranslate.x.toFloat()
            val ty = model.headTranslate.y.toFloat()
            if (tx != 0f || ty != 0f || model.headRotationDeg != 0.0 || model.headScale != 1.0) {
                translate(cx + tx, cy + ty)
                rotate(model.headRotationDeg.toFloat(), androidx.compose.ui.geometry.Offset.Zero)
                scale(model.headScale.toFloat(), model.headScale.toFloat(), androidx.compose.ui.geometry.Offset.Zero)
                translate(-cx, -cy)
            }
        }) {
            buildPolygonPath(model.bodyLoops, bodyPath)
            buildPolygonPath(model.eyeLoops, eyesPath)

            val glow = model.glow
            if (glow != null && glow.haloStops != null && glow.haloStops!!.isNotEmpty()) {
                val rMax = (max(glow.radiusX, glow.radiusY) * glow.haloScale).toFloat().coerceAtLeast(1f)
                val colors = glow.haloStops!!.map { it.argb }.toIntArray()
                val offsets = glow.haloStops!!.map { it.offset }.toFloatArray()
                val shader = RadialGradient(
                    glow.center.x.toFloat(),
                    glow.center.y.toFloat(),
                    rMax,
                    colors,
                    offsets,
                    Shader.TileMode.CLAMP,
                )
                if (glow.radiusX > 0 && glow.radiusY > 0 && glow.radiusX != glow.radiusY) {
                    val m = Matrix()
                    m.setScale(1f, (glow.radiusY / glow.radiusX).toFloat(), glow.center.x.toFloat(), glow.center.y.toFloat())
                    shader.setLocalMatrix(m)
                }
                haloPaint.shader = shader
                haloPaint.style = android.graphics.Paint.Style.FILL
                val ringPath = AndroidPath().apply {
                    addOval(
                        (glow.center.x - glow.radiusX * glow.haloScale).toFloat(),
                        (glow.center.y - glow.radiusY * glow.haloScale).toFloat(),
                        (glow.center.x + glow.radiusX * glow.haloScale).toFloat(),
                        (glow.center.y + glow.radiusY * glow.haloScale).toFloat(),
                        AndroidPath.Direction.CW,
                    )
                    op(bodyPath, AndroidPath.Op.DIFFERENCE)
                }
                drawIntoCanvas { canvas -> canvas.nativeCanvas.drawPath(ringPath, haloPaint) }
            }

            if (model.cutout && model.eyeLoops.isNotEmpty()) {
                cutoutPath.set(bodyPath)
                cutoutPath.op(eyesPath, AndroidPath.Op.DIFFERENCE)
            } else {
                cutoutPath.set(bodyPath)
            }

            paint.style = android.graphics.Paint.Style.FILL
            paint.alpha = (model.headOpacity * 255).toInt().coerceIn(0, 255)
            if (glow != null && glow.bodyStops.isNotEmpty()) {
                val rMain = max(glow.radiusX, glow.radiusY).toFloat().coerceAtLeast(1f)
                val shader = RadialGradient(
                    glow.center.x.toFloat(),
                    glow.center.y.toFloat(),
                    rMain,
                    glow.bodyStops.map { it.argb }.toIntArray(),
                    glow.bodyStops.map { it.offset }.toFloatArray(),
                    Shader.TileMode.CLAMP,
                )
                if (glow.radiusX > 0 && glow.radiusY > 0 && glow.radiusX != glow.radiusY) {
                    val m = Matrix()
                    m.setScale(1f, (glow.radiusY / glow.radiusX).toFloat(), glow.center.x.toFloat(), glow.center.y.toFloat())
                    shader.setLocalMatrix(m)
                }
                paint.shader = shader
            } else {
                paint.shader = null
                paint.color = model.inkArgb
                paint.alpha = (model.headOpacity * 255).toInt().coerceIn(0, 255)
            }

            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawPath(cutoutPath, paint)
            }

            if (!model.cutout && model.eyeLoops.isNotEmpty()) {
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.save()
                    canvas.nativeCanvas.clipPath(bodyPath)
                    paint.shader = null
                    paint.color = model.spotArgb
                    paint.alpha = (model.headOpacity * 255).toInt().coerceIn(0, 255)
                    canvas.nativeCanvas.drawPath(eyesPath, paint)
                    canvas.nativeCanvas.restore()
                }
            }
        }
    }
}

private fun DrawScope.drawMorphParts(parts: List<MorphPart>, ink: Color, scratchPath: AndroidPath) {
    for (p in parts) {
        val alphaColor = ink.copy(alpha = p.opacity.toFloat().coerceIn(0f, 1f))
        when (p) {
            is MorphPart.Disc -> {
                drawCircle(
                    color = alphaColor,
                    radius = p.r.toFloat(),
                    center = androidx.compose.ui.geometry.Offset(p.cx.toFloat(), p.cy.toFloat()),
                )
            }
            is MorphPart.Ring -> {
                val r = p.r.toFloat()
                val stroke = Stroke(width = p.width.toFloat(), cap = StrokeCap.Round)
                if (p.arcFraction != null) {
                    drawArc(
                        color = alphaColor,
                        startAngle = p.arcStartDeg.toFloat(),
                        sweepAngle = (360.0 * p.arcFraction!!).toFloat(),
                        useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset((p.cx - r).toFloat(), (p.cy - r).toFloat()),
                        size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
                        style = stroke,
                    )
                } else {
                    drawCircle(
                        color = alphaColor,
                        radius = r,
                        center = androidx.compose.ui.geometry.Offset(p.cx.toFloat(), p.cy.toFloat()),
                        style = stroke,
                    )
                }
            }
            is MorphPart.Stroke -> {
                if (p.points.size >= 2) {
                    val path = Path().apply {
                        moveTo(p.points[0].x.toFloat(), p.points[0].y.toFloat())
                        for (i in 1 until p.points.size) {
                            lineTo(p.points[i].x.toFloat(), p.points[i].y.toFloat())
                        }
                    }
                    drawPath(
                        path = path,
                        color = alphaColor,
                        style = Stroke(width = p.width.toFloat(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
            is MorphPart.Shape -> {
                val c = p.centerOrigin.toFloat()
                withTransform({
                    if (p.pivotX != 0.0 || p.pivotY != 0.0) {
                        rotate(p.rotateDeg.toFloat(), androidx.compose.ui.geometry.Offset(p.pivotX.toFloat(), p.pivotY.toFloat()))
                        translate(p.translateX.toFloat(), p.translateY.toFloat())
                        scale(p.scale.toFloat(), p.scale.toFloat(), androidx.compose.ui.geometry.Offset.Zero)
                        translate(-c, -c)
                    } else {
                        translate(p.translateX.toFloat(), p.translateY.toFloat())
                        rotate(p.rotateDeg.toFloat(), androidx.compose.ui.geometry.Offset.Zero)
                        scale(p.scale.toFloat(), p.scale.toFloat(), androidx.compose.ui.geometry.Offset.Zero)
                        translate(-c, -c)
                    }
                }) {
                    // Render pill / rounded bar directly around centerOrigin
                    val w = if (p.key == "pencil.shaft") 30f else 26f
                    val h = if (p.key == "pencil.shaft") 88f else 92f
                    drawRoundRect(
                        color = alphaColor,
                        topLeft = androidx.compose.ui.geometry.Offset(c - w / 2f, c - h / 2f),
                        size = androidx.compose.ui.geometry.Size(w, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f, w / 2f),
                    )
                }
            }
        }
    }
}

private fun buildPolygonPath(loops: List<List<Vec2>>, out: AndroidPath) {
    out.reset()
    out.fillType = AndroidPath.FillType.EVEN_ODD
    for (loop in loops) {
        if (loop.isEmpty()) continue
        out.moveTo(loop[0].x.toFloat(), loop[0].y.toFloat())
        for (i in 1 until loop.size) {
            out.lineTo(loop[i].x.toFloat(), loop[i].y.toFloat())
        }
        out.close()
    }
}

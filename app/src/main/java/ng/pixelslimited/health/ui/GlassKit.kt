package ng.pixelslimited.health.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy


private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

private class GlowMotion(val x: () -> Float, val y: () -> Float)

private class Impulse { var ix = 0f; var iy = 0f; var act = 0f }

/**
 * Where the glow sits, as an offset in -1.2..1.2 on each axis, made of three layers:
 *  - tilt (gravity sensor, fused from gyroscope + accelerometer): glides on a quick 250 ms ease-in-ease-out;
 *  - shake and rotation (linear acceleration + gyroscope): kicks a springy, lively overshoot that settles back;
 *  - idle wandering: random targets eased between over 2-4 s, fading out while the phone is moving and back in when still.
 * Stays calm (idle drift only) when the phone lacks the sensors.
 */
@Composable
private fun rememberGlowMotion(): GlowMotion {
    val ctx = LocalContext.current
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }
    val idleX = remember { Animatable(0f) }
    val idleY = remember { Animatable(0f) }
    val kickX = remember { mutableStateOf(0f) }
    val kickY = remember { mutableStateOf(0f) }
    val activity = remember { mutableStateOf(0f) }
    val imp = remember { Impulse() }
    var tx by remember { mutableStateOf(0f) }
    var ty by remember { mutableStateOf(0f) }
    DisposableEffect(ctx) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val grav = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val lin = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val v = e.values
                when (e.sensor.type) {
                    Sensor.TYPE_LINEAR_ACCELERATION -> {
                        imp.ix += -v[0] * 0.02f
                        imp.iy += v[1] * 0.02f
                        imp.act = maxOf(imp.act, (kotlin.math.abs(v[0]) + kotlin.math.abs(v[1]) + kotlin.math.abs(v[2])) / 6f)
                    }
                    Sensor.TYPE_GYROSCOPE -> {
                        imp.ix += (v[1] - v[2]) * 0.03f
                        imp.iy += v[0] * 0.03f
                        imp.act = maxOf(imp.act, (kotlin.math.abs(v[0]) + kotlin.math.abs(v[1]) + kotlin.math.abs(v[2])) / 1.5f)
                    }
                    else -> {
                        val nx = (-v[0] / 6f).coerceIn(-1f, 1f)
                        val ny = ((v[2] / 9.81f) * 1.6f - 0.5f).coerceIn(-1f, 1f)
                        if (kotlin.math.abs(nx - tx) > 0.01f) tx = nx
                        if (kotlin.math.abs(ny - ty) > 0.01f) ty = ny
                    }
                }
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        listOfNotNull(grav, lin, gyro).forEach { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { sm.unregisterListener(l) }
    }
    LaunchedEffect(tx) { tiltX.animateTo(tx, tween(250, easing = EaseInOut)) }
    LaunchedEffect(ty) { tiltY.animateTo(ty, tween(250, easing = EaseInOut)) }
    LaunchedEffect(Unit) {
        val r = kotlin.random.Random(System.nanoTime())
        coroutineScope {
            while (true) {
                val d = r.nextInt(2200, 4200)
                launch { idleY.animateTo(r.nextFloat() * 1.6f - 0.8f, tween(d, easing = EaseInOut)) }
                idleX.animateTo(r.nextFloat() * 1.6f - 0.8f, tween(d, easing = EaseInOut))
            }
        }
    }
    LaunchedEffect(Unit) {
        var px = 0f; var py = 0f; var vx = 0f; var vy = 0f
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceAtMost(0.033f)
                last = t
                vx += imp.ix; vy += imp.iy
                imp.ix = 0f; imp.iy = 0f
                vx += (-140f * px - 9f * vx) * dt
                vy += (-140f * py - 9f * vy) * dt
                px = (px + vx * dt).coerceIn(-1.2f, 1.2f)
                py = (py + vy * dt).coerceIn(-1.2f, 1.2f)
                imp.act = (imp.act - dt * 0.5f).coerceIn(0f, 1f)
                kickX.value = px; kickY.value = py
                activity.value = imp.act
            }
        }
    }
    return remember {
        GlowMotion(
            x = { (tiltX.value + kickX.value + idleX.value * (1f - activity.value)).coerceIn(-1.4f, 1.4f) },
            y = { (tiltY.value + kickY.value + idleY.value * (1f - activity.value)).coerceIn(-1.4f, 1.4f) },
        )
    }
}

/** The captured colour glow behind the app; glass panels refract it. Null means flat. */
val LocalGlassBackdrop = compositionLocalOf<LayerBackdrop?> { null }

/** Puts a soft colour glow in its own captured layer behind [content], the same arrangement as Usrah, so glass panels have something to bend. */
@Composable
fun GlassHost(page: Color, accent: Color, content: @Composable () -> Unit) {
    val bd = rememberLayerBackdrop()
    val dark = page.luminance() < 0.5f
    val motion = rememberGlowMotion()
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().layerBackdrop(bd).background(page).drawBehind {
                fun blob(c: Color, x: Float, y: Float, r: Float, a: Float) = drawRect(
                    Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = 0f)), center = Offset(size.width * x, size.height * y), radius = size.width * r),
                )
                val tx = motion.x()
                val ty = motion.y()
                blob(accent, 0.05f + tx * 0.45f, 0.05f + ty * 0.30f, 1.0f, if (dark) 0.30f else 0.34f)
                blob(accent, 1.0f + tx * 0.35f, 0.55f + ty * 0.25f, 0.9f, if (dark) 0.22f else 0.20f)
                blob(if (dark) Color(0xFF3A4540) else Color(0xFFD9D2BF), 0.15f, 1.0f, 0.8f, if (dark) 0.18f else 0.30f)
            },
        )
        CompositionLocalProvider(LocalGlassBackdrop provides bd) { content() }
    }
}

/**
 * Liquid glass in the iOS 27 manner: a clear, layered pane whose rim bends the light (lens with colour fringing),
 * lifted by a soft shadow and a specular edge. Touching it presses it in with a springy bounce and a light follows the
 * finger. Android 13+ gets the lens, Android 12 blur only, older phones the plain translucent fill.
 * [interactive] is false for buttons, which already scale on press.
 */
fun Modifier.glassPanel(shape: Shape, interactive: Boolean = true, backdrop: Backdrop? = null, tint: Color? = null): Modifier = composed {
    val backdrop = backdrop ?: LocalGlassBackdrop.current
    if (backdrop == null) {
        this.clip(shape).background(Color.White.copy(alpha = 0.12f))
    } else {
        var pressed by remember { mutableStateOf(false) }
        var down by remember { mutableStateOf(false) }
        var drag by remember { mutableStateOf(Offset.Zero) }
        var touch by remember { mutableStateOf(Offset.Unspecified) }
        val wave = rememberGlassWave()
        val waveScope = rememberCoroutineScope()
        val lean by animateFloatAsState(drag.x, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "glassLean")
        val scale by animateFloatAsState(
            if (pressed) 1.045f else 1f,
            spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMediumLow), label = "glassScale",
        )
        val glow by animateFloatAsState(if (down) 1f else 0f, tween(if (down) 120 else 320), label = "glassGlow")
        val clear = 0.6f
        val dark = androidx.compose.material3.MaterialTheme.colorScheme.background.luminance() < 0.5f
        this
            .then(
                if (!interactive) Modifier else Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        down = true
                        pressed = true
                        touch = first.position
                        if (wave != null) waveScope.launch { wave.start(first.position) }
                        drag = Offset.Zero
                        do {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val c = ev.changes.firstOrNull() ?: break
                            touch = c.position
                            drag = c.position - first.position
                            // Dragging (scrolling) is not a press: the panel lets go of the squeeze, but the light keeps following
                            // the finger and the panel leans a little the way it swipes.
                            if (drag.getDistance() > viewConfiguration.touchSlop) pressed = false
                        } while (ev.changes.any { it.pressed })
                        pressed = false
                        down = false
                        drag = Offset.Zero
                    }
                },
            )
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    blur(lerp(7f, 1f, clear).dp.toPx())
                    val s = this.shape
                    if (s is CornerBasedShape) {
                        val r = minOf(
                            s.topStart.toPx(size, this), s.topEnd.toPx(size, this),
                            s.bottomStart.toPx(size, this), s.bottomEnd.toPx(size, this),
                            size.minDimension / 2f,
                        )
                        lens(
                            refractionHeight = minOf(r, 18.dp.toPx()),
                            refractionAmount = minOf(r * 2f, 36.dp.toPx()),
                            depthEffect = true,
                            chromaticAberration = true,
                        )
                    }
                    glassWave(wave)
                },
                layerBlock = if (!interactive) null else ({ scaleX = scale; scaleY = scale; translationX = (lean * 0.07f).coerceIn(-16f, 16f) }),
                onDrawSurface = {
                    drawRect(Color.White.copy(alpha = if (dark) lerp(0.20f, 0.03f, clear) else lerp(0.60f, 0.16f, clear)))
                    if (tint != null) drawRect(tint)
                    if (glow > 0.01f && touch != Offset.Unspecified) {
                        drawRect(
                            Brush.radialGradient(
                                listOf(Color.White.copy(alpha = 0.32f * glow), Color.Transparent),
                                center = touch, radius = size.maxDimension * 0.7f,
                            ),
                        )
                    }
                },
            )
            .clip(shape)
    }
}


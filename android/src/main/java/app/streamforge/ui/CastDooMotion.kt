package app.streamforge.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Named feedback moments. Each one has its own custom haptic pattern and synthesized sound. */
enum class CastDooCue { Tap, Select, Toggle, Success, Warning, Error, GoLive, EndLive, Record }

/**
 * Custom haptics + synthesized UI sounds (no audio assets needed).
 * Sounds use the sonification usage and are muted while live/recording so they can never leak into a stream.
 */
object CastDooFeedback {
    private const val PREFS = "streamforge_studio"
    private const val SAMPLE_RATE = 22050

    @Volatile var hapticsEnabled = true
    @Volatile var soundsEnabled = true
    /** Set true while streaming or recording: sounds are silenced. */
    @Volatile var muted = false

    private var vibrator: Vibrator? = null
    private val tracks = HashMap<CastDooCue, AudioTrack>()
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var initialised = false

    @Synchronized
    fun init(context: Context) {
        if (initialised) return
        initialised = true
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        hapticsEnabled = prefs.getBoolean("ui_haptics", true)
        soundsEnabled = prefs.getBoolean("ui_sounds", true)
        vibrator = runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
        // Build each short-lived UI sound only when requested. Eagerly creating
        // every AudioTrack on the first tap can overlap with Party/WebRTC startup.
    }

    fun setPreferences(context: Context, haptics: Boolean, sounds: Boolean) {
        hapticsEnabled = haptics
        soundsEnabled = sounds
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("ui_haptics", haptics).putBoolean("ui_sounds", sounds).apply()
    }

    fun perform(context: Context, cue: CastDooCue) {
        init(context)
        if (hapticsEnabled) haptic(cue)
        if (soundsEnabled && !muted) sound(cue)
    }

    // ---- haptics -------------------------------------------------------------------------

    private fun haptic(cue: CastDooCue) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            val effect: VibrationEffect = when (cue) {
                CastDooCue.Tap ->
                    if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                    else VibrationEffect.createOneShot(8, 70)
                CastDooCue.Select ->
                    if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                    else VibrationEffect.createOneShot(14, 120)
                CastDooCue.Toggle -> wave(v, longArrayOf(0, 10, 40, 14), intArrayOf(0, 90, 0, 160))
                CastDooCue.Success -> wave(v, longArrayOf(0, 12, 60, 18), intArrayOf(0, 120, 0, 220))
                CastDooCue.Warning -> wave(v, longArrayOf(0, 30, 50, 30), intArrayOf(0, 200, 0, 200))
                CastDooCue.Error -> wave(v, longArrayOf(0, 40, 40, 40, 40, 60), intArrayOf(0, 255, 0, 255, 0, 255))
                CastDooCue.GoLive -> wave(v, longArrayOf(0, 20, 60, 20, 60, 70), intArrayOf(0, 120, 0, 180, 0, 255))
                CastDooCue.EndLive -> wave(v, longArrayOf(0, 60, 50, 25), intArrayOf(0, 200, 0, 120))
                CastDooCue.Record -> wave(v, longArrayOf(0, 15, 70, 35), intArrayOf(0, 140, 0, 230))
            }
            v.vibrate(effect)
        }
    }

    private fun wave(v: Vibrator, timings: LongArray, amplitudes: IntArray): VibrationEffect =
        if (v.hasAmplitudeControl()) VibrationEffect.createWaveform(timings, amplitudes, -1)
        else VibrationEffect.createWaveform(timings, -1)

    // ---- sounds --------------------------------------------------------------------------

    /** (frequency Hz, duration ms) notes for each cue, plus a master gain. */
    private fun score(cue: CastDooCue): Pair<List<Pair<Double, Int>>, Float> = when (cue) {
        CastDooCue.Tap -> listOf(1800.0 to 16) to 0.18f
        CastDooCue.Select -> listOf(880.0 to 38) to 0.28f
        CastDooCue.Toggle -> listOf(660.0 to 30, 990.0 to 46) to 0.28f
        CastDooCue.Success -> listOf(660.0 to 70, 880.0 to 70, 1320.0 to 150) to 0.3f
        CastDooCue.Warning -> listOf(520.0 to 90, 520.0 to 90) to 0.32f
        CastDooCue.Error -> listOf(300.0 to 120, 220.0 to 220) to 0.34f
        CastDooCue.GoLive -> listOf(523.0 to 80, 659.0 to 80, 784.0 to 80, 1047.0 to 240) to 0.34f
        CastDooCue.EndLive -> listOf(784.0 to 80, 587.0 to 80, 392.0 to 220) to 0.32f
        CastDooCue.Record -> listOf(988.0 to 60, 1319.0 to 170) to 0.3f
    }

    private fun synth(cue: CastDooCue): ShortArray {
        val (notes, gain) = score(cue)
        val out = ArrayList<Short>()
        for ((freq, ms) in notes) {
            val n = SAMPLE_RATE * ms / 1000
            for (i in 0 until n) {
                val t = i.toDouble() / SAMPLE_RATE
                val attack = (i / (SAMPLE_RATE * 0.004)).coerceAtMost(1.0)
                val decay = exp(-5.0 * i / n)
                val tone = sin(2.0 * PI * freq * t) + 0.35 * sin(2.0 * PI * freq * 2.0 * t)
                out.add((tone / 1.35 * attack * decay * gain * Short.MAX_VALUE).toInt().toShort())
            }
        }
        return out.toShortArray()
    }

    @Synchronized
    private fun trackFor(cue: CastDooCue): AudioTrack? {
        tracks[cue]?.let { return it }
        val pcm = synth(cue)
        if (pcm.isEmpty()) return null
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        tracks[cue] = track
        return track
    }

    private fun sound(cue: CastDooCue) {
        worker.execute {
            runCatching {
                val track = trackFor(cue) ?: return@runCatching
                track.stop()
                track.setPlaybackHeadPosition(0)
                track.play()
            }
        }
    }
}

// ---- motion helpers ----------------------------------------------------------------------

/** True when the user turned system animations off; we then skip decorative motion. */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/** Staggered fade + rise + scale-in the first time an element appears. */
@Composable
fun Modifier.castDooEntrance(index: Int = 0): Modifier {
    val reduced = rememberReducedMotion()
    var shown by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) {
        if (!shown) {
            delay((index * 45L).coerceAtMost(360L))
            shown = true
        }
    }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "castdoo-entrance"
    )
    return this.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * 28.dp.toPx()
        val s = 0.96f + 0.04f * progress
        scaleX = s
        scaleY = s
    }
}

/** Springy press-scale + custom haptic/sound feedback for anything tappable. */
@Composable
fun Modifier.castDooPress(
    enabled: Boolean = true,
    cue: CastDooCue = CastDooCue.Tap,
    onClick: () -> Unit
): Modifier {
    val context = LocalContext.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "castdoo-press"
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(interactionSource = source, indication = null, enabled = enabled) {
            CastDooFeedback.perform(context, cue)
            onClick()
        }
}

// ---- spatial UI --------------------------------------------------------------------------

/** Device tilt in roughly -1..1 on each axis, relative to how the phone is currently held. */
val LocalSpatialTilt = compositionLocalOf<State<Offset>> { mutableStateOf(Offset.Zero) }

/** Provides [LocalSpatialTilt] from the accelerometer while the screen is visible. */
@Composable
fun ProvideSpatialTilt(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val reduced = rememberReducedMotion()
    val tilt = remember { mutableStateOf(Offset.Zero) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, reduced) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var baseX = 0f
        var baseY = 0f
        var smoothX = 0f
        var smoothY = 0f
        var primed = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values[0]
                val y = event.values[1]
                if (!primed) { baseX = x; baseY = y; primed = true }
                // The baseline slowly follows the user's grip, so only deliberate tilts move the UI.
                baseX += (x - baseX) * 0.01f
                baseY += (y - baseY) * 0.01f
                val targetX = ((x - baseX) / 4f).coerceIn(-1f, 1f)
                val targetY = ((y - baseY) / 4f).coerceIn(-1f, 1f)
                smoothX += (targetX - smoothX) * 0.12f
                smoothY += (targetY - smoothY) * 0.12f
                tilt.value = Offset(-smoothX, smoothY)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        var registered = false
        fun start() {
            if (!registered && !reduced && manager != null && sensor != null) {
                registered = manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        }
        fun stop() {
            if (registered) { manager?.unregisterListener(listener); registered = false }
            primed = false
            tilt.value = Offset.Zero
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> start()
                Lifecycle.Event.ON_PAUSE -> stop()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stop()
        }
    }
    CompositionLocalProvider(LocalSpatialTilt provides tilt, content = content)
}

/**
 * Parallax layer: higher [depth] floats further toward the viewer and shifts/rotates a little more
 * as the phone tilts. Reads the tilt inside the draw phase, so it never triggers recomposition.
 */
@Composable
fun Modifier.spatialLayer(depth: Float = 1f): Modifier {
    val tilt = LocalSpatialTilt.current
    return this.graphicsLayer {
        val t = tilt.value
        translationX = t.x * depth * 6.dp.toPx()
        translationY = t.y * depth * 6.dp.toPx()
        rotationY = t.x * depth * 2.2f
        rotationX = -t.y * depth * 2.2f
        cameraDistance = 18f * density
    }
}

/** Glass-card tilt that leans toward the finger while pressed and springs back on release. */
@Composable
fun Modifier.castDooTouchTilt(maxDegrees: Float = 5f): Modifier {
    var width by remember { mutableFloatStateOf(1f) }
    var height by remember { mutableFloatStateOf(1f) }
    var targetX by remember { mutableFloatStateOf(0f) }
    var targetY by remember { mutableFloatStateOf(0f) }
    val rx by animateFloatAsState(targetY, spring(dampingRatio = 0.6f, stiffness = 300f), label = "tilt-x")
    val ry by animateFloatAsState(targetX, spring(dampingRatio = 0.6f, stiffness = 300f), label = "tilt-y")
    return this
        .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f); height = it.height.toFloat().coerceAtLeast(1f) }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var position = down.position
                targetX = ((position.x / width) - 0.5f) * 2f * maxDegrees
                targetY = -((position.y / height) - 0.5f) * 2f * maxDegrees
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    position = change.position
                    targetX = ((position.x / width) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f * maxDegrees
                    targetY = -((position.y / height) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f * maxDegrees
                }
                targetX = 0f
                targetY = 0f
            }
        }
        .graphicsLayer {
            rotationX = rx
            rotationY = ry
            cameraDistance = 16f * density
        }
}

// ---- backdrop + wordmark -----------------------------------------------------------------

/** Graphite-grey canvas with slowly drifting pink, blue and lilac glows that react to tilt. */
@Composable
fun CastDooBackdrop(modifier: Modifier = Modifier, base: Color = CastDooPalette.LightBackground, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotion()
    val tilt = LocalSpatialTilt.current
    val transition = rememberInfiniteTransition(label = "castdoo-backdrop")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift"
    )
    val phase = if (reduced) 0.5f else drift
    Box(
        modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(base)
                if (base == Color(0xFF000000)) return@drawBehind
                val t = tilt.value
                val w = size.width
                val h = size.height
                // Oversized radial fields overlap into a soft atmospheric fog, not hard light spots.
                val r = maxOf(w, h) * 1.12f
                fun glow(color: Color, alpha: Float, cx: Float, cy: Float, radius: Float) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)),
                            center = Offset(cx, cy),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(cx, cy)
                    )
                }
                glow(CastDooPalette.GlowBlue, 0.48f, w * (0.88f - 0.24f * phase) + t.x * 52f, h * (0.12f + 0.12f * phase) + t.y * 42f, r * 1.02f)
                glow(CastDooPalette.GlowPink, 0.13f, w * (0.12f + 0.22f * phase) - t.x * 58f, h * (0.88f - 0.10f * phase) - t.y * 52f, r * 1.04f)
                glow(CastDooPalette.GlowLilac, 0.10f, w * (0.50f + 0.08f * (phase - 0.5f)) + t.x * 28f, h * 0.50f + t.y * 28f, r * 0.86f)
            }
    ) { content() }
}

/**
 * CastDoo's text-based wordmark: "Cast" in ink, "Doo" in a flowing blue → lilac → pink gradient,
 * with a swoosh underline. Replaces the old image logo everywhere.
 */
@Composable
fun CastDooWordmark(modifier: Modifier = Modifier, fontSize: TextUnit = 26.sp, animated: Boolean = true) {
    val reduced = rememberReducedMotion()
    val transition = rememberInfiniteTransition(label = "castdoo-wordmark")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Reverse),
        label = "shift"
    )
    val phase = if (animated && !reduced) shift else 0.3f
    val span = fontSize.value * 3.2f
    val brush = Brush.linearGradient(
        colors = listOf(CastDooPalette.AccentAlt, CastDooPalette.Accent, CastDooPalette.AccentPink, CastDooPalette.Accent),
        start = Offset(phase * span, 0f),
        end = Offset(phase * span + span, fontSize.value)
    )
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = CastDooPalette.Text)) { append("Cast") }
        withStyle(SpanStyle(brush = brush)) { append("Doo") }
    }
    BasicText(
        text = text,
        style = TextStyle(
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            fontStyle = FontStyle.Italic,
            letterSpacing = (-0.04f * fontSize.value).sp
        ),
        modifier = modifier.drawBehind {
            val y = size.height + 1.dp.toPx()
            val path = Path().apply {
                moveTo(size.width * 0.02f, y)
                quadraticBezierTo(size.width * 0.5f, y + 5.dp.toPx(), size.width * 0.98f, y - 2.dp.toPx())
            }
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(
                    listOf(CastDooPalette.AccentAlt, CastDooPalette.Accent, CastDooPalette.AccentPink)
                ),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    )
}

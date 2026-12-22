package io.frontierlabs.namaz

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.frontierlabs.namaz.core.*
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun QiblaGuide(
    city: City, lang: Lang, bearing: Double, distance: Double,
    canReturn: Boolean, onReturn: () -> Unit,
) {
    val s = LocalStr.current
    val now = rememberTicker(30_000,city.zone)
    val time = now.atZone(city.zone).toInstant().toEpochMilli()
    val shadow = remember(time, city) { Qibla.sunAt(time, city).shadowBearing() }
    val reference = remember(time, city) { shadow ?: Qibla.sunsetAzimuth(time, city.lat) }
    var alignment by remember(city, shadow != null) { mutableStateOf<Qibla.Alignment?>(null) }
    val yaw = rememberRelativeYaw()
    val start = alignment
    val tracking = start?.initialYaw != null
    val feedback = LocalHapticFeedback.current
    val heading = start?.heading(yaw)
    val turn = heading?.let { Qibla.turnFrom(it, bearing) }
    val facing = tracking && yaw != null && turn != null && abs(turn) <= 5
    LaunchedEffect(facing) {
        if (facing) feedback.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    // The phone can move while the app is paused. Never reuse a lost reference.
    LifecycleResumeEffect(Unit) { onPauseOrDispose { alignment = null } }
    LaunchedEffect(tracking, yaw == null) {
        if (tracking && yaw == null) alignment = null
    }
    BackHandler(enabled = start != null || canReturn) {
        if (start == null) onReturn() else alignment = null
    }

    val prompt = when {
        start == null -> if (shadow != null) s.pointShadow else s.pointSunset
        facing -> s.facingQibla
        tracking -> s.followArrow
        else -> s.fixedArrow
    }
    val direction = when {
        turn == null || abs(turn) < 0.5 || facing -> ""
        turn > 0 -> "${s.turnRight} ${Math.round(turn)}°"
        else -> "${s.turnLeft} ${Math.round(-turn)}°"
    }
    val scroll = rememberScrollState()
    LaunchedEffect(start) {
        scroll.scrollTo(0)
        // Relative yaw drifts with time. Ask for a fresh reference after a minute.
        if (tracking) {
            delay(60_000)
            alignment = null
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("${s.qiblaFrom} ${Strings.cityName(lang, city.name)}", color = GREEN,
            fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text(prompt, textAlign = TextAlign.Center, fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold, color = if (facing) GREEN else INK)
        Spacer(Modifier.height(12.dp))
        if (heading == null) {
            AlignmentPicture(shadow != null, prompt)
            Text(s.holdFlat, fontSize = 14.sp, textAlign = TextAlign.Center, color = MUTED)
        } else {
            CompassDial(heading.toFloat(), bearing.toFloat(), facing, simpleArrow = true)
            if (facing) Glyph(R.drawable.ic_check, 28, GREEN)
            else Text(direction, color = GOLD, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.widthIn(max = 380.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = {
                    alignment = if (start == null) Qibla.Alignment(reference, yaw) else null
                },
                modifier = Modifier.weight(1f).heightIn(min = 54.dp), shape = R16,
            ) {
                Glyph(if (start == null) R.drawable.ic_check else R.drawable.ic_update, 21)
                Spacer(Modifier.width(10.dp))
                Text(if (start == null) s.linedUp else s.alignAgain, fontSize = 16.sp)
            }
            GuideVoice(lang, prompt, if (start == null) "${s.holdFlat} $prompt" else "$prompt $direction")
        }
        Spacer(Modifier.height(10.dp))
        FinderButton(lang)
        if (canReturn) TextButton(onClick = onReturn) {
            Glyph(R.drawable.ic_qibla, 19)
            Spacer(Modifier.width(8.dp))
            Text(s.backToCompass)
        }
        Spacer(Modifier.height(12.dp))
        Text("${Math.round(bearing)}° ${s.fromTrueNorth}  ·  ${Math.round(distance)} ${s.kmToMakkah}",
            fontSize = 12.sp, color = MUTED, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Footer()
    }
}

// Game rotation is relative and does not need a magnetometer. Only use it
// for a short turn after the person has supplied a real-world direction.
@Composable
private fun rememberRelativeYaw(): Double? {
    val context = LocalContext.current
    var yaw by remember { mutableStateOf<Double?>(null) }
    val manager = remember(context) { context.getSystemService(SensorManager::class.java) }
    val sensor = remember(manager) { manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) }
    if (manager == null || sensor == null) return null
    var lastSample by remember { mutableLongStateOf(0L) }
    LifecycleResumeEffect(manager) {
        val listener = object : SensorEventListener {
            val rotation = FloatArray(9)
            val angles = FloatArray(3)
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                SensorManager.getOrientation(rotation, angles)
                val degrees = Math.toDegrees(angles[0].toDouble())
                if (degrees.isFinite()) {
                    yaw = (degrees + 360.0) % 360.0
                    lastSample = SystemClock.elapsedRealtime()
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onPauseOrDispose {
            manager.unregisterListener(listener)
            yaw = null
        }
    }
    LaunchedEffect(sensor) {
        while (true) {
            delay(500)
            if (SystemClock.elapsedRealtime() - lastSample > 1000) yaw = null
        }
    }
    return yaw
}

// Offer speech only with an installed voice in the selected language.
@Composable
internal fun GuideVoice(lang: Lang, step: String, message: String) {
    val context = LocalContext.current.applicationContext
    var speaker by remember(lang) { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(lang) {
        var disposed = false
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (!disposed && status == TextToSpeech.SUCCESS) {
                val tts = engine ?: return@TextToSpeech
                val voice = tts.voices?.firstOrNull {
                    it.locale.language == lang.code && !it.isNetworkConnectionRequired &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                }
                if (voice != null && tts.setVoice(voice) == TextToSpeech.SUCCESS) speaker = tts
            }
        }
        onDispose {
            disposed = true
            engine.stop()
            engine.shutdown()
        }
    }
    val tts = speaker ?: return
    var listen by remember { mutableStateOf(false) }
    LifecycleResumeEffect(tts) {
        onPauseOrDispose {
            listen = false
            tts.stop()
        }
    }
    // Repeat on step changes only, not on every sensor reading.
    LaunchedEffect(step) {
        if (listen) tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "guide")
    }
    FilledTonalIconButton(
        onClick = {
            listen = true
            tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "guide")
        },
        modifier = Modifier.size(54.dp),
    ) { Glyph(R.drawable.ic_speaker, 25, GREEN, LocalStr.current.listen) }
}

// A top-down view. The phone and the shadow point in the same direction.
// Keep physical directions fixed when the surrounding layout switches to Urdu.
@Composable
private fun AlignmentPicture(shadow: Boolean, description: String) {
    val pulse = rememberInfiniteTransition(label = "align")
    val phase by pulse.animateFloat(0f, 1f, infiniteRepeatable(
        tween(1300, easing = LinearEasing)), label = "chevrons")
    val line = GREEN
    val face = CARD
    val accent = GOLD
    val tint = ACTIVE
    Canvas(Modifier.widthIn(max = 306.dp).fillMaxWidth().aspectRatio(1.12f)
        .semantics { contentDescription = description }) {
        val scale = size.width / 320f
        withTransform({ scale(scale, scale, Offset.Zero) }) {
            val center = Offset(160f, 142f)
            drawCircle(tint, 134f, center)
            drawCircle(line.copy(alpha = .23f), 134f, center, style = Stroke(1.4f))
            val sun = Offset(160f, if (shadow) 241f else 64f)
            drawCircle(Color(0xFFFFB748).copy(alpha = .17f), 34f, sun)
            repeat(12) {
                rotate(it * 30f, sun) {
                    drawLine(accent, sun - Offset(0f, 23f), sun - Offset(0f, 29f), 2.8f, StrokeCap.Round)
                }
            }
            drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFD477), Color(0xFFEC8526)),
                sun.y - 18, sun.y + 18), 18f, sun)
            if (shadow) {
                // Long human shadow with the head furthest from the sun.
                val shade = line.copy(alpha = .42f)
                drawCircle(shade, 12f, Offset(160f, 36f))
                drawPath(Path().apply {
                    moveTo(154f, 48f); lineTo(166f, 48f); lineTo(183f, 55f)
                    lineTo(193f, 89f); lineTo(186f, 92f); lineTo(174f, 66f)
                    lineTo(174f, 98f); lineTo(184f, 141f); lineTo(174f, 141f)
                    lineTo(160f, 102f); lineTo(146f, 141f); lineTo(136f, 141f)
                    lineTo(146f, 98f); lineTo(146f, 66f); lineTo(134f, 92f)
                    lineTo(127f, 89f); lineTo(137f, 55f); close()
                }, shade)
            } else {
                drawRect(tint, Offset(121f, 64f), Size(78f, 38f))
                drawLine(accent, Offset(78f, 64f), Offset(242f, 64f), 3f, StrokeCap.Round)
                drawLine(accent, Offset(134f, 73f), Offset(186f, 73f), 2f, StrokeCap.Round)
                drawLine(accent, Offset(147f, 82f), Offset(173f, 82f), 2f, StrokeCap.Round)
            }
            val top = if (shadow) 118f else 149f
            val phone = Offset(132f, top)
            drawRoundRect(face, phone, Size(56f, 91f), CornerRadius(11f))
            drawRoundRect(line, phone, Size(56f, 91f), CornerRadius(11f), style = Stroke(3.5f))
            drawLine(line, Offset(154f, top+7), Offset(166f, top+7), 3f, StrokeCap.Round)
            drawLine(line, Offset(150f, top+83), Offset(170f, top+83), 2f, StrokeCap.Round)
            drawLine(line, Offset(160f, top+65), Offset(160f, top+27), 5f, StrokeCap.Round)
            for (side in listOf(-1, 1)) {
                drawLine(line, Offset(160f, top+26), Offset(160f+side*13, top+40), 5f, StrokeCap.Round)
                for (i in 0..2) {
                    val travel = (phase + i / 3f) % 1f
                    val y = top - 14 - 42 * travel
                    drawLine(line.copy(alpha = 1f - abs(2f*travel - 1f)), Offset(160f, y),
                        Offset(160f+side*10, y+8), 4f, StrokeCap.Round)
                }
            }
        }
    }
}

package app.solar.tv

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Voice Listening Overlay — centered full-screen cinematic dimming card with a pulsing coral halo,
 * 9 live amplitude waveform bars (from SpeechRecognizer RMS), a 28 sp live transcript, and
 * focusable D-pad Cancel / Send buttons. Back cancels (handled by MainActivity's BackHandler).
 */
@Composable
fun VoiceOverlay(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val ctx = LocalContext.current

    var partial by remember { mutableStateOf("") }
    var finalText by remember { mutableStateOf("") }
    var amplitude by remember { mutableFloatStateOf(0f) }
    var listening by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val voice = remember { SolarVoiceRecognizer(ctx) }

    val start: () -> Unit = {
        if (!voice.isAvailable()) {
            message = ctx.getString(R.string.listening_unavailable)
            listening = false
        } else {
            partial = ""
            finalText = ""
            message = null
            listening = true
            voice.start()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            start()
        } else {
            message = ctx.getString(R.string.listening_permission_needed)
            listening = false
        }
    }

    DisposableEffect(Unit) {
        voice.onPartial = { partial = it }
        voice.onAmplitude = { amplitude = it }
        voice.onResult = { finalText = it; partial = it }
        voice.onListening = { listening = true }
        voice.onEnd = { listening = false; amplitude = 0f }
        voice.onError = { code ->
            listening = false
            if (code != "no_match" && code != "timeout") message = ctx.getString(R.string.listening_unavailable)
        }
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) start() else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        onDispose {
            voice.cancel()
        }
    }

    val transcript = (if (finalText.isNotBlank()) finalText else partial).trim()

    Box(
        modifier = Modifier.fillMaxSize().background(SolarColors.Scrim),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(720.dp)
                .clip(RoundedCornerShape(34.dp))
                .background(SolarColors.Surface)
                .padding(horizontal = 44.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BasicText(
                text = if (ui.voiceTarget == VoiceTarget.NEW_TASK) stringResource(R.string.tasks_new_title) else stringResource(R.string.listening_title),
                style = TextStyle(color = SolarColors.Coral, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            )

            PulseEmblem(listening = listening)

            // 9 live amplitude waveform bars
            WaveformBars(amplitude = amplitude, active = listening || transcript.isNotEmpty())

            // Live transcript (28 sp, RTL-safe for any input language)
            Box(Modifier.height(96.dp), contentAlignment = Alignment.Center) {
                ContentText(
                    text = when {
                        transcript.isNotEmpty() -> transcript
                        message != null -> message!!
                        else -> stringResource(R.string.listening_hint)
                    },
                    modifier = Modifier.width(620.dp),
                    fontSize = 28.sp,
                    lineHeight = 35.sp,
                    color = if (transcript.isEmpty()) SolarColors.Muted else SolarColors.Text,
                    fontWeight = if (transcript.isEmpty()) FontWeight.Normal else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 3
                )
            }

            // D-pad Cancel / Send
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                TvChip(
                    tag = "voice_cancel",
                    label = stringResource(R.string.action_cancel),
                    iconRes = R.drawable.solar_close_linear,
                    height = 54.dp,
                    fontSize = 18.sp
                ) {
                    voice.cancel()
                    vm.closeVoice()
                }
                TvChip(
                    tag = "voice_send",
                    label = stringResource(R.string.action_send),
                    iconRes = R.drawable.solar_check_linear,
                    primary = true,
                    height = 54.dp,
                    fontSize = 18.sp
                ) {
                    if (transcript.isNotEmpty()) {
                        voice.cancel()
                        vm.submitInput(transcript)
                    }
                }
            }
        }
    }
}

@Composable
private fun PulseEmblem(listening: Boolean) {
    val transition = rememberInfiniteTransition(label = "voicePulse")
    val p by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseP"
    )
    Box(modifier = Modifier.size(132.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.31f
            if (listening) {
                for (i in 0..1) {
                    val phase = (p + i * 0.5f) % 1f
                    val r = baseR + phase * size.minDimension * 0.19f
                    val alpha = (1f - phase) * (1f - phase) * 0.6f
                    drawCircle(
                        color = SolarColors.Coral.copy(alpha = alpha),
                        radius = r,
                        center = center,
                        style = Stroke(width = 2.2.dp.toPx())
                    )
                }
            }
            drawCircle(
                color = SolarColors.Coral.copy(alpha = if (listening) 0.18f else 0.08f),
                radius = baseR + 4.dp.toPx(),
                center = center
            )
        }
        SolarEmblem(size = 84.dp, state = SolarState.LISTENING, animateEyes = true, animateSmile = listening)
    }
}

/** 9 coral amplitude bars driven by SpeechRecognizer RMS. */
@Composable
private fun WaveformBars(amplitude: Float, active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "wave9")
    val p by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "waveP"
    )
    Canvas(modifier.size(width = 270.dp, height = 40.dp)) {
        val bars = 9
        val gap = 7.dp.toPx()
        val barW = 5.dp.toPx()
        val totalW = bars * barW + (bars - 1) * gap
        val startX = (size.width - totalW) / 2f
        val centerY = size.height / 2f
        val amp = if (active) amplitude.coerceIn(0f, 1f) else 0f
        for (i in 0 until bars) {
            val osc = 0.35f + 0.65f * abs(sin((p * 2f * PI.toFloat()) + i * 0.72f))
            val h = (4.dp.toPx() + amp * osc * 34.dp.toPx()).coerceAtMost(size.height)
            val x = startX + i * (barW + gap)
            drawRoundRect(
                color = SolarColors.Coral.copy(alpha = 0.55f + 0.45f * amp),
                topLeft = Offset(x, centerY - h / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

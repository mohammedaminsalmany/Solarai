package app.solar.wear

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun VoiceScreen(nav: NavHostController, vm: SolarViewModel) {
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
        if (granted) start() else {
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

    val send: () -> Unit = {
        val text = transcript
        if (text.isNotEmpty()) {
            voice.cancel()
            when (ui.voiceTarget) {
                VoiceTarget.NEW_TASK -> {
                    vm.addTask(text, fromVoice = true)
                    nav.popBackStack()
                }
                VoiceTarget.ACTIVE_CHAT -> {
                    vm.sendMessage(text)
                    nav.popBackStack()
                }
                VoiceTarget.NEW_CHAT -> {
                    vm.startNewChat()
                    vm.sendMessage(text)
                    nav.navigate("chat") {
                        popUpTo("home")
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(SolarColors.Bg)) {
        // Top title (below the curved TimeText)
        Column(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (listening) stringResource(R.string.listening_title) else stringResource(R.string.voice_ask),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text
            )
            if (ui.voiceTarget == VoiceTarget.NEW_TASK) {
                Text(text = "New task", fontSize = 9.5.sp, color = SolarColors.Coral)
            }
        }

        // Pulse ring + Solar emblem (still frame, blinking eyes)
        PulseEmblem(
            listening = listening,
            modifier = Modifier.align(Alignment.Center).offset(y = (-36).dp)
        )

        // Live amplitude waveform: 7 coral bars
        WaveformBars(
            amplitude = amplitude,
            active = listening || transcript.isNotEmpty(),
            modifier = Modifier.align(Alignment.Center).offset(y = 20.dp)
        )

        // Live partial transcript (RTL-safe for any input language)
        ContentText(
            text = transcript.ifEmpty { message ?: stringResource(R.string.listening_hint) },
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = 44.dp)
                .fillMaxWidth(0.84f),
            fontSize = 12.sp,
            lineHeight = 15.sp,
            color = if (transcript.isEmpty()) SolarColors.Muted else SolarColors.Text,
            fontWeight = if (transcript.isEmpty()) FontWeight.Normal else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2
        )

        // Cancel (×) and Send (✓) circular touch buttons, 50 dp
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircleButton(
                iconRes = R.drawable.solar_close_linear,
                contentDescription = stringResource(R.string.action_cancel),
                size = 50.dp,
                container = SolarColors.SurfaceHigh,
                contentColor = SolarColors.Text
            ) {
                voice.cancel()
                nav.popBackStack()
            }
            CircleButton(
                iconRes = R.drawable.solar_check_linear,
                contentDescription = stringResource(R.string.action_send),
                size = 50.dp,
                container = SolarColors.Coral,
                contentColor = SolarColors.OnCoral,
                enabled = transcript.isNotEmpty()
            ) { send() }
        }
        TimeText(modifier = Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun PulseEmblem(listening: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "voice")
    val p by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseP"
    )
    Box(modifier = modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.30f
            if (listening) {
                for (i in 0..1) {
                    val phase = (p + i * 0.5f) % 1f
                    val r = baseR + phase * size.minDimension * 0.19f
                    val alpha = (1f - phase) * (1f - phase) * 0.55f
                    drawCircle(
                        color = SolarColors.Coral.copy(alpha = alpha),
                        radius = r,
                        center = center,
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                }
            }
            drawCircle(color = SolarColors.Coral.copy(alpha = if (listening) 0.16f else 0.08f), radius = baseR + 3.dp.toPx(), center = center)
        }
        SolarFaceEmblem(size = 48.dp, animateEyes = true, animateSmile = listening)
    }
}

@Composable
private fun WaveformBars(amplitude: Float, active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "wave")
    val p by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "waveP"
    )
    Canvas(modifier.size(width = 124.dp, height = 16.dp)) {
        val bars = 7
        val gap = 4.dp.toPx()
        val barW = 3.dp.toPx()
        val totalW = bars * barW + (bars - 1) * gap
        val startX = (size.width - totalW) / 2f
        val centerY = size.height / 2f
        val amp = if (active) amplitude.coerceIn(0f, 1f) else 0f
        for (i in 0 until bars) {
            val osc = 0.35f + 0.65f * abs(sin((p * 2f * PI.toFloat()) + i * 0.85f))
            val h = (2.5.dp.toPx() + amp * osc * 13.dp.toPx()).coerceAtMost(size.height)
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

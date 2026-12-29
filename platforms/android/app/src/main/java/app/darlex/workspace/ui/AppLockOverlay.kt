package app.darlex.workspace.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.darlex.workspace.AppLockCore
import app.darlex.workspace.AppLockStore
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import kotlin.math.roundToInt

/**
 * Solar 2.9.0 — App lock keypad overlay.
 *
 * Flat Solar-styled full-screen lock screen shown on launch / resume after the chosen lock
 * timeout while App lock is enabled: coral PIN dots, ASCII numeric pad (0-9), Del (backspace),
 * a subtle shake on a wrong PIN and inline "Wrong PIN. Try again." text — ZERO toast popups.
 * The PIN is verified against the salted SHA-256 hash in app-private SharedPreferences
 * ([AppLockStore]); the entered digits are never stored. When "Use device screen lock" is on,
 * Android's own confirm-credential screen is offered as an alternative.
 */
@Composable
fun AppLockOverlay(vm: DarlexViewModel, ui: DarlexUiState, modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val store = remember(ctx) { AppLockStore(ctx) }
    val settings = ui.store.settings
    var entered by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var shakeTick by remember { mutableIntStateOf(0) }
    val shakeOffset = remember { Animatable(0f) }

    LaunchedEffect(shakeTick) {
        if (shakeTick > 0) {
            val points = listOf(-22f, 22f, -16f, 16f, -8f, 8f, 0f)
            for (p in points) {
                shakeOffset.animateTo(p, tween(45))
            }
            shakeOffset.snapTo(0f)
        }
    }

    val submit: (String) -> Unit = { candidate ->
        if (AppLockCore.isComplete(candidate)) {
            if (store.verify(candidate)) {
                entered = ""
                wrong = false
                vm.unlockApp()
            } else {
                entered = ""
                wrong = true
                shakeTick++
            }
        }
    }
    val tapDigit: (String) -> Unit = { digit ->
        val next = AppLockCore.appendDigit(entered, digit)
        entered = next
        wrong = false
        if (AppLockCore.isComplete(next)) submit(next)
    }

    val deviceLockLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            entered = ""
            wrong = false
            vm.unlockApp()
        }
    }
    val startDeviceLock: () -> Unit = {
        try {
            val km = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val intent = km?.createConfirmDeviceCredentialIntent("Unlock Solar", "Confirm it is you to open Solar")
            if (intent != null) deviceLockLauncher.launch(intent)
            else vm.notify("Set up a screen lock on this device first.", "warn")
        } catch (_: Throwable) {
            vm.notify("Device screen lock isn't available.", "warn")
        }
    }

    Box(
        modifier = modifier
            .background(Color(pal.bg))
            .pointerInput(Unit) { detectTapGestures { /* consume taps behind the lock */ } },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 28.dp)
        ) {
            SolarIconBadge(DarlexIcons.HouseLock, size = 56.dp, iconSize = 28.dp, radius = 18.dp)
            Spacer(Modifier.height(14.dp))
            Text("Solar is locked", color = Color(pal.text), fontSize = fsp(19f), fontWeight = FontWeight.Bold)
            Text("Enter your 4-digit PIN", color = Color(pal.textMuted), fontSize = fsp(12.5f))
            Spacer(Modifier.height(20.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
            ) {
                for (i in 0 until AppLockCore.PIN_LENGTH) {
                    val filled = i < entered.length
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(if (filled) Color(pal.accent) else Color(pal.bgTertiary), CircleShape)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (wrong) "Wrong PIN. Try again." else AppLockCore.pinState(entered.length),
                color = if (wrong) Color(pal.danger) else Color(pal.textMuted),
                fontSize = fsp(11.5f),
                fontWeight = if (wrong) FontWeight.SemiBold else FontWeight.Normal
            )
            Spacer(Modifier.height(18.dp))

            val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "Del")
            for (row in keys.chunked(3)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(vertical = 5.dp)
                ) {
                    for (k in row) {
                        when (k) {
                            "" -> Spacer(Modifier.size(68.dp))
                            "Del" -> LockKeypadKey("Del") {
                                entered = AppLockCore.backspace(entered)
                                wrong = false
                            }
                            else -> LockKeypadKey(k) { tapDigit(k) }
                        }
                    }
                }
            }

            if (settings.appLock.deviceCredential) {
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = startDeviceLock) {
                    Text("Use device screen lock", color = Color(pal.accent), fontWeight = FontWeight.SemiBold, fontSize = fsp(12.8f))
                }
            }
        }
    }
}

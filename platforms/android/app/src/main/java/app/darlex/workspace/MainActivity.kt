package app.darlex.workspace

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset
import app.darlex.workspace.ui.DarlexRoot
import app.darlex.workspace.ui.SolarMotion

/**
 * Solar 3.3.0 — app-wide container transitions used by the root in DrawerAndBars.kt.
 *
 *  - Top-level tabs (Chat · News · Ideas · Tasks) cross-fade with a small directional horizontal
 *    slide that follows tab order (left ↔ right).
 *  - The full-screen Settings layer (Settings + every Settings sub-page: Memory, Call assistant,
 *    Search, Saved, Stats, …) pushes in from the right and pops back out to the right; inner
 *    Settings → sub-page navigation pushes / pops by depth the same way.
 *  - The Internal In-App Browser slides in from the right and back out to the right.
 */
object SolarNavMotion {
    /** Directional cross-fade + slide between two top-level tabs. */
    fun tabTransition(initialTab: String, targetTab: String): ContentTransform {
        val dir = SolarMotion.tabDirection(initialTab, targetTab)
        val slide = tween<IntOffset>(SolarMotion.SLIDE_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        return (fadeIn(tween(SolarMotion.FADE_MS)) +
            slideInHorizontally(slide) { w -> (w * SolarMotion.TAB_SLIDE_FRACTION * dir).toInt() }) togetherWith
            (fadeOut(tween(SolarMotion.FADE_MS)) +
                slideOutHorizontally(slide) { w -> -(w * SolarMotion.TAB_SLIDE_FRACTION * dir).toInt() })
    }

    /** Push in from the right / pop back out to the right for the Settings layer and sub-pages. */
    fun settingsLayerTransition(initial: String?, target: String?): ContentTransform {
        val slide = tween<IntOffset>(SolarMotion.SLIDE_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        val fadeInSpec = tween<Float>(SolarMotion.FADE_MS)
        val fadeOutSpec = tween<Float>(SolarMotion.FADE_MS)
        return when {
            target == null -> fadeIn(fadeInSpec) togetherWith
                (slideOutHorizontally(slide) { it } + fadeOut(fadeOutSpec))
            initial == null -> (slideInHorizontally(slide) { it } + fadeIn(fadeInSpec)) togetherWith
                fadeOut(fadeOutSpec)
            SolarMotion.settingsLayerDepth(target) >= SolarMotion.settingsLayerDepth(initial) ->
                (slideInHorizontally(slide) { it } + fadeIn(fadeInSpec)) togetherWith
                    (slideOutHorizontally(slide) { -it / 4 } + fadeOut(fadeOutSpec))
            else ->
                (slideInHorizontally(slide) { -it / 4 } + fadeIn(fadeInSpec)) togetherWith
                    (slideOutHorizontally(slide) { it } + fadeOut(fadeOutSpec))
        }
    }

    /** Right-edge push for the Internal In-App Browser (in) and back to the right (out). */
    fun inAppBrowserTransition(opening: Boolean): ContentTransform {
        val slide = tween<IntOffset>(SolarMotion.SLIDE_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        val fadeInSpec = tween<Float>(SolarMotion.FADE_MS)
        val fadeOutSpec = tween<Float>(SolarMotion.FADE_MS)
        return if (opening) {
            (slideInHorizontally(slide) { it } + fadeIn(fadeInSpec)) togetherWith fadeOut(fadeOutSpec)
        } else {
            fadeIn(fadeInSpec) togetherWith (slideOutHorizontally(slide) { it } + fadeOut(fadeOutSpec))
        }
    }
}

class MainActivity : ComponentActivity() {
    // v2.8.1 — English-only UI: the Activity's resources configuration is locked to en-US + LTR
    // before anything is inflated, so Compose and Android never use the phone's locale digits.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleLock.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LocaleLock.applyProcessDefault()
        // v2.9.4 — a fresh launch (no saved instance state) is a cold start: the ViewModel's
        // init then opens a new, empty chat. A recreated Activity (rotation / process restore)
        // keeps savedInstanceState != null and preserves the active conversation.
        DarlexViewModel.freshActivityLaunch = savedInstanceState == null
        // v3.0.0 — launcher long-press shortcuts and home screen widgets route through the same
        // explicit quick-action intents.
        handleQuickActionIntent(intent)
        // v2.9.3 — the keyboard must stay closed until the user taps the message field:
        // stateAlwaysHidden prevents Android from auto-showing the IME on launch / resume.
        try {
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        } catch (_: Throwable) {}
        try {
            enableEdgeToEdge()
        } catch (_: Throwable) {}
        try {
            setContent { DarlexRoot() }
        } catch (t: Throwable) {
            try {
                val log = "Time: ${java.util.Date()}\nUI setup error:\n${android.util.Log.getStackTraceString(t)}"
                DataStore.writeCrash(filesDir, log)
            } catch (_: Throwable) {}
            try {
                setContent {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color(0xFF0A0A0C)).padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "Solar couldn't start the interface",
                                color = Color(0xFFECECF1),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Reopen the app to see the crash log. Details were saved to last_crash.txt.",
                                color = Color(0xFF9A9AA8),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            } catch (_: Throwable) {}
        }
    }

    override fun onResume() {
        super.onResume()
        // v2.9.3 — returning from background, a settings sub-page or a dialog never re-opens
        // the keyboard by itself.
        try {
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        } catch (_: Throwable) {}
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        try { setIntent(intent) } catch (_: Throwable) {}
        // v3.0.0 — quick action from a launcher shortcut or a home screen widget while open.
        handleQuickActionIntent(intent)
    }

    /** v3.0.0 — hands a shortcut / widget quick action (New chat, News, Voice, Photo) to the UI. */
    private fun handleQuickActionIntent(intent: android.content.Intent?) {
        try {
            val action = intent?.action
            if (QuickActions.isKnown(action)) QuickActionBridge.deliver(action)
        } catch (_: Throwable) {
        }
    }

    override fun onPause() {
        super.onPause()
        // v2.9.3 — leaving the app drops input focus so the IME does not pop back on return.
        try {
            currentFocus?.clearFocus()
        } catch (_: Throwable) {}
    }
}

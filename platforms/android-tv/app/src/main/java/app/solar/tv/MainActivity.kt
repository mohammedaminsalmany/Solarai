package app.solar.tv

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } catch (_: Exception) {}

        setContent {
            SolarTvTheme {
                SolarTvApp()
            }
        }
    }
}

@Composable
private fun SolarTvApp() {
    val vm: SolarViewModel = viewModel()
    val ui by vm.ui.collectAsState()
    val memory = remember { TvFocusMemory() }
    val focusTick: () -> Unit = remember { { vm.focusTick() } }

    val overlayKey = when {
        ui.voiceOpen -> "VOICE"
        ui.typeOpen -> "TYPE"
        ui.headlineDetail != null -> "HEADLINE"
        else -> ui.tab.name
    }

    val fallbacks = when (overlayKey) {
        "VOICE" -> listOf("voice_send", "voice_cancel")
        "TYPE" -> listOf("type_field", "type_send")
        "HEADLINE" -> listOf("headline_read", "headline_close")
        "HOME" -> listOf("home_ask")
        "CHAT" -> listOf("chat_followup", "chat_new")
        "HEADLINES" -> listOf("headline_cat_0", "headlines_refresh")
        "MARKETS" -> listOf("markets_refresh", "market_quote_0")
        "WEATHER" -> listOf("weather_change_city")
        "TASKS" -> listOf("tasks_add_voice")
        "HISTORY" -> listOf("history_newchat", "history_item_0")
        "SETTINGS" -> listOf("settings_autoread")
        else -> emptyList()
    }

    CompositionLocalProvider(LocalTvFocusMemory provides memory, LocalFocusTick provides focusTick) {
        BackHandler(enabled = ui.voiceOpen || ui.typeOpen || ui.headlineDetail != null || ui.tab != TvTab.HOME) {
            vm.homeFromBack()
        }

        // Focus choreography: restore the last focused element per screen / overlay (retry briefly
        // while the new screen's focusables register), falling back to the screen's default element.
        LaunchedEffect(overlayKey) {
            memory.setScreen(overlayKey)
            var ok = false
            repeat(5) {
                if (!ok) {
                    delay(90)
                    ok = memory.restore(overlayKey, fallbacks)
                }
            }
            if (!ok && (overlayKey == "VOICE" || overlayKey == "TYPE" || overlayKey == "HEADLINE")) {
                memory.restore("OVERLAY_FALLBACK", listOf("rail_${ui.tab.name}"))
            }
        }

        Box(Modifier.fillMaxSize().background(SolarColors.Bg)) {
            TvScreenScaffold(current = ui.tab, onSelect = { tab -> vm.go(tab) }) {
                when (ui.tab) {
                    TvTab.HOME -> HomeScreen(vm)
                    TvTab.CHAT -> ChatScreen(vm)
                    TvTab.HEADLINES -> HeadlinesScreen(vm)
                    TvTab.MARKETS -> MarketsScreen(vm)
                    TvTab.WEATHER -> WeatherScreen(vm)
                    TvTab.TASKS -> TasksScreen(vm)
                    TvTab.HISTORY -> HistoryScreen(vm)
                    TvTab.SETTINGS -> SettingsScreen(vm)
                }
            }
            // Full-screen overlays sit above the rail (dimmed scrim, cinematic centre card).
            if (ui.voiceOpen) VoiceOverlay(vm)
            if (ui.typeOpen) TypeOverlay(vm)
            if (ui.headlineDetail != null) HeadlineModal(vm)
        }
    }
}

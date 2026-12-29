package app.solar.wear

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val pendingAction = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            SolarTheme {
                val vm: SolarViewModel = viewModel()
                val navController = rememberSwipeDismissableNavController()
                val action by pendingAction.collectAsState()

                LaunchedEffect(action) {
                    when (action) {
                        ACTION_VOICE -> {
                            vm.setVoiceTarget(VoiceTarget.NEW_CHAT)
                            navController.navigate("voice") { launchSingleTop = true }
                        }
                        ACTION_WEATHER -> navController.navigate("weather") { launchSingleTop = true }
                        ACTION_TASKS -> navController.navigate("tasks") { launchSingleTop = true }
                    }
                    pendingAction.value = null
                }

                SwipeDismissableNavHost(navController = navController, startDestination = "home") {
                    composable("home") { HomeScreen(navController, vm) }
                    composable("voice") { VoiceScreen(navController, vm) }
                    composable("chat") { ChatScreen(navController, vm) }
                    composable("type") { TypeScreen(navController, vm) }
                    composable("weather") { WeatherScreen(navController, vm) }
                    composable("headlines") { HeadlinesScreen(navController, vm) }
                    composable("headline") { HeadlineDetailScreen(navController, vm) }
                    composable("markets") { MarketsScreen(vm) }
                    composable("tasks") { TasksScreen(navController, vm) }
                    composable("history") { HistoryScreen(navController, vm) }
                    composable("settings") { SettingsScreen(vm) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val action = intent?.getStringExtra(EXTRA_SOLAR_ACTION) ?: return
        if (action.isNotBlank()) pendingAction.value = action
    }

    companion object {
        const val EXTRA_SOLAR_ACTION = "solar_action"
        const val ACTION_VOICE = "voice"
        const val ACTION_WEATHER = "weather"
        const val ACTION_TASKS = "tasks"
    }
}

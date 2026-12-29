package app.solar.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.navigation.NavHostController
import java.util.Calendar

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(nav: NavHostController, vm: SolarViewModel) {
    val state = rememberScalingLazyListState()
    val round = LocalConfiguration.current.isScreenRound
    val greeting = remember { SolarFormat.greetingForHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }

    Box(Modifier.fillMaxSize().background(SolarColors.Bg)) {
        ScalingLazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 26.dp, bottom = 14.dp,
                start = if (round) 16.dp else 10.dp,
                end = if (round) 16.dp else 10.dp
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Compact Solar character header: still frame, gently blinking eyes + smile
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SolarFaceEmblem(size = 34.dp, animateEyes = true, animateSmile = true)
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = greeting,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SolarColors.Text
                        )
                        Text(
                            text = stringResource(R.string.home_greeting),
                            fontSize = 10.5.sp,
                            color = SolarColors.Muted
                        )
                    }
                }
            }
            // Primary coral Voice Ask button (52 dp touch target)
            item {
                Button(
                    onClick = {
                        vm.setVoiceTarget(VoiceTarget.NEW_CHAT)
                        nav.navigate("voice") { launchSingleTop = true }
                    },
                    modifier = Modifier.fillMaxWidth(0.88f).height(52.dp),
                    shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = SolarColors.Coral,
                        contentColor = SolarColors.OnCoral
                    )
                ) {
                    Icon(
                        painter = painterResource(R.drawable.solar_microphone_linear),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = SolarColors.OnCoral
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.voice_ask),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SolarColors.OnCoral
                    )
                }
            }
            // Secondary compact pills: Type + History
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SolarCompactChip(
                        label = stringResource(R.string.label_type),
                        iconRes = R.drawable.solar_keyboard_linear,
                        dense = true
                    ) {
                        vm.setTypeMode(TypeMode.CHAT)
                        nav.navigate("type") { launchSingleTop = true }
                    }
                    SolarCompactChip(
                        label = stringResource(R.string.label_history),
                        iconRes = R.drawable.solar_history_linear,
                        dense = true
                    ) {
                        nav.navigate("history") { launchSingleTop = true }
                    }
                }
            }
            // Glanceable shortcut chips in a 2-column Wear grid
            item {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ShortcutChip(
                        label = stringResource(R.string.chip_weather),
                        iconRes = R.drawable.solar_sun_linear,
                        modifier = Modifier.weight(1f)
                    ) { nav.navigate("weather") { launchSingleTop = true } }
                    ShortcutChip(
                        label = stringResource(R.string.chip_headlines),
                        iconRes = R.drawable.solar_tab_news_linear,
                        modifier = Modifier.weight(1f)
                    ) { nav.navigate("headlines") { launchSingleTop = true } }
                    ShortcutChip(
                        label = stringResource(R.string.chip_markets),
                        iconRes = R.drawable.solar_chart_2_linear,
                        modifier = Modifier.weight(1f)
                    ) { nav.navigate("markets") { launchSingleTop = true } }
                    ShortcutChip(
                        label = stringResource(R.string.chip_tasks),
                        iconRes = R.drawable.solar_tab_tasks_linear,
                        modifier = Modifier.weight(1f)
                    ) { nav.navigate("tasks") { launchSingleTop = true } }
                    ShortcutChip(
                        label = stringResource(R.string.chip_settings),
                        iconRes = R.drawable.solar_settings_linear,
                        modifier = Modifier.weight(1f)
                    ) { nav.navigate("settings") { launchSingleTop = true } }
                }
            }
        }
        TimeText(modifier = Modifier.align(Alignment.TopCenter))
        PositionIndicator(state, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun ShortcutChip(
    label: String,
    iconRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    SolarCompactChip(
        label = label,
        iconRes = iconRes,
        modifier = modifier,
        dense = true,
        onClick = onClick
    )
}

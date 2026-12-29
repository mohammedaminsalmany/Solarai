package app.solar.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Text
import androidx.navigation.NavHostController

@Composable
fun HistoryScreen(nav: NavHostController, vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()

    WearScreen {
        item {
            Text(
                text = stringResource(R.string.history_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text
            )
        }
        if (ui.conversations.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.history_empty),
                    fontSize = 12.sp,
                    color = SolarColors.Muted,
                    textAlign = TextAlign.Center
                )
            }
        }
        items(ui.conversations, key = { it.id }) { c ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(SolarColors.Surface)
                        .clickable {
                            vm.openConversation(c.id)
                            nav.navigate("chat") {
                                popUpTo("home")
                                launchSingleTop = true
                            }
                        }
                        .padding(horizontal = 11.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = c.title,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SolarColors.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = "${c.messages.size} messages \u00B7 ${SolarFormat.relativeTime(c.updatedAt)}",
                        fontSize = 9.5.sp,
                        color = SolarColors.Muted,
                        maxLines = 1,
                        textAlign = TextAlign.Start
                    )
                }
                CircleButton(
                    iconRes = R.drawable.solar_trash_bin_minimalistic_linear,
                    contentDescription = stringResource(R.string.history_delete),
                    size = 48.dp,
                    container = SolarColors.SurfaceHigh,
                    contentColor = SolarColors.Red
                ) { vm.deleteConversation(c.id) }
            }
        }
    }
}

package app.solar.xr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Center SpatialPanel tab: History — saved conversations, resume in Chat or delete. */
@Composable
fun HistoryPanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val convs = ui.conversations

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(SpatialTokens.MinTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = stringResource(R.string.history_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(
                text = "${convs.size} conversations",
                style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp)
            )
            Spacer(Modifier.weight(1f))
            SpatialChip(
                tag = "history_newchat",
                label = stringResource(R.string.action_new_chat),
                iconRes = R.drawable.solar_chat_round_plus_linear,
                primary = true,
                height = SpatialTokens.MinTarget,
                fontSize = 14.sp,
                pad = 16.dp
            ) {
                vm.click()
                vm.startNewChat()
                vm.go(SolarTab.CHAT)
            }
        }

        Spacer(Modifier.height(8.dp))

        if (convs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .glassSurface(RoundedCornerShape(SpatialTokens.CardCorner), SolarColors.GlassHigh, elevation = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SolarEmblem(size = 64.dp, state = SolarState.IDLE, animateEyes = true, animateSmile = true)
                    BasicText(
                        text = stringResource(R.string.history_empty),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 16.sp)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items = convs, key = { it.id }) { c ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(92.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpatialFocusable(
                            tag = "history_item_${c.id}",
                            onClick = { vm.openConversation(c.id) },
                            modifier = Modifier.weight(1f).height(92.dp),
                            shape = RoundedCornerShape(18.dp),
                            backgroundColor = SolarColors.GlassHigh,
                            focusedBackgroundColor = SolarColors.GlassFocus,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            content = { _ ->
                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        BasicText(
                                            text = c.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                            style = TextStyle(color = SolarColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                        )
                                        BasicText(
                                            text = SolarFormat.relativeTime(c.updatedAt),
                                            modifier = Modifier.padding(start = 8.dp),
                                            style = TextStyle(color = SolarColors.Muted, fontSize = 12.sp)
                                        )
                                    }
                                    BasicText(
                                        text = "${c.messages.size} messages \u00B7 " + SolarFormat.timeShort(c.updatedAt),
                                        style = TextStyle(color = SolarColors.Dim, fontSize = 12.sp)
                                    )
                                    val preview = (c.messages.lastOrNull { it.role == "assistant" } ?: c.messages.lastOrNull())?.content ?: ""
                                    BasicText(
                                        text = preview,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp, lineHeight = 17.sp)
                                    )
                                }
                            }
                        )
                        SpatialFocusable(
                            tag = "history_delete_${c.id}",
                            onClick = { vm.deleteConversation(c.id) },
                            modifier = Modifier.width(72.dp).height(92.dp),
                            shape = RoundedCornerShape(18.dp),
                            backgroundColor = SolarColors.GlassHigh,
                            focusedBackgroundColor = SolarColors.RedBg,
                            contentPadding = PaddingValues(4.dp),
                            contentAlignment = Alignment.Center,
                            content = { active ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    IconImage(R.drawable.solar_trash_bin_minimalistic_linear, 22.dp, if (active) SolarColors.Red else SolarColors.Muted)
                                    BasicText(
                                        text = stringResource(R.string.history_delete),
                                        maxLines = 1,
                                        style = TextStyle(
                                            color = if (active) SolarColors.Red else SolarColors.Muted,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

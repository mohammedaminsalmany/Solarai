package app.solar.tv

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
import androidx.tv.foundation.ExperimentalTvFoundationApi
import androidx.tv.foundation.lazy.grid.TvGridCells
import androidx.tv.foundation.lazy.grid.TvLazyVerticalGrid
import androidx.tv.foundation.lazy.grid.items

@OptIn(ExperimentalTvFoundationApi::class)
@Composable
fun HistoryScreen(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val convs = ui.conversations

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(46.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = stringResource(R.string.history_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(
                text = convs.size.toString() + " conversations",
                style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp)
            )
            Spacer(Modifier.weight(1f))
            TvChip(
                tag = "history_newchat",
                label = stringResource(R.string.action_new_chat),
                iconRes = R.drawable.solar_chat_round_plus_linear,
                primary = true,
                height = 44.dp,
                fontSize = 15.sp
            ) {
                vm.click()
                vm.startNewChat()
                vm.go(TvTab.CHAT)
            }
        }

        Spacer(Modifier.height(12.dp))

        if (convs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(SolarColors.Surface),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SolarEmblem(size = 70.dp, state = SolarState.IDLE, animateEyes = true, animateSmile = true)
                    BasicText(
                        text = stringResource(R.string.history_empty),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 18.sp)
                    )
                }
            }
        } else {
            TvLazyVerticalGrid(
                columns = TvGridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(count = convs.size, key = { convs[it].id }) { index ->
                    val c = convs[index]
                    Row(
                        modifier = Modifier.fillMaxWidth().height(104.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvFocusable(
                            tag = "history_item_$index",
                            onClick = { vm.openConversation(c.id) },
                            modifier = Modifier.weight(1f).height(104.dp),
                            shape = RoundedCornerShape(18.dp),
                            backgroundColor = SolarColors.Surface,
                            focusedBackgroundColor = SolarColors.SurfaceFocus,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            content = { _ ->
                                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                            style = TextStyle(color = SolarColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                        )
                                        BasicText(
                                            text = SolarFormat.relativeTime(c.updatedAt),
                                            modifier = Modifier.padding(start = 8.dp),
                                            style = TextStyle(color = SolarColors.Muted, fontSize = 12.sp)
                                        )
                                    }
                                    BasicText(
                                        text = c.messages.size.toString() + " messages \u00B7 " + SolarFormat.timeShort(c.updatedAt),
                                        style = TextStyle(color = SolarColors.Dim, fontSize = 12.sp)
                                    )
                                    val preview = (c.messages.lastOrNull { it.role == "assistant" } ?: c.messages.lastOrNull())?.content ?: ""
                                    BasicText(
                                        text = preview,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp, lineHeight = 17.sp)
                                    )
                                }
                            }
                        )
                        TvFocusable(
                            tag = "history_delete_$index",
                            onClick = { vm.deleteConversation(c.id) },
                            modifier = Modifier.width(74.dp).height(104.dp),
                            shape = RoundedCornerShape(18.dp),
                            backgroundColor = SolarColors.Surface,
                            focusedBackgroundColor = SolarColors.RedBg,
                            contentPadding = PaddingValues(6.dp),
                            contentAlignment = Alignment.Center,
                            content = { focused ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    IconImage(R.drawable.solar_trash_bin_minimalistic_linear, 24.dp, if (focused) SolarColors.Red else SolarColors.Muted)
                                    BasicText(
                                        text = stringResource(R.string.history_delete),
                                        maxLines = 1,
                                        style = TextStyle(
                                            color = if (focused) SolarColors.Red else SolarColors.Muted,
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

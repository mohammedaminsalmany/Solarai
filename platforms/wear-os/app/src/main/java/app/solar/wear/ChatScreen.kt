package app.solar.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.navigation.NavHostController
import androidx.compose.ui.res.painterResource

@Composable
fun ChatScreen(nav: NavHostController, vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val round = LocalConfiguration.current.isScreenRound
    val conv = ui.conversations.firstOrNull { it.id == ui.activeConversationId }
    val messages = conv?.messages ?: emptyList()
    val listState = rememberScalingLazyListState()
    val lastAssistant = messages.lastOrNull { it.role == "assistant" }
    val footerIndex = messages.size + if (messages.isEmpty()) 1 else 0

    LaunchedEffect(messages.size, ui.chatStatus, ui.chatError) {
        try {
            listState.animateScrollToItem(footerIndex.coerceAtLeast(0))
        } catch (_: Exception) {}
    }

    Box(Modifier.fillMaxSize().background(SolarColors.Bg)) {
        ScalingLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 40.dp, bottom = 30.dp,
                start = if (round) 14.dp else 8.dp,
                end = if (round) 14.dp else 8.dp
            ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SolarPoseImage(R.drawable.solar_pose_acorn, 66.dp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.chat_empty),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SolarColors.Text,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            items(messages, key = { it.id }) { m ->
                val isLastAssistant = m.role == "assistant" && m.id == messages.lastOrNull()?.id
                ChatMessageCard(
                    m = m,
                    revealChars = if (isLastAssistant) ui.revealChars else -1,
                    speaking = ui.speakingId == m.id
                )
            }
            item {
                ChatFooter(ui, messages, lastAssistant, vm, nav)
            }
        }

        TimeText(modifier = Modifier.align(Alignment.TopCenter))
        PositionIndicator(listState, Modifier.align(Alignment.CenterEnd))

        val statusText = when (ui.chatStatus) {
            ChatStatus.THINKING -> stringResource(R.string.status_thinking)
            ChatStatus.SEARCHING -> stringResource(R.string.status_searching)
            ChatStatus.WRITING -> stringResource(R.string.status_writing)
            ChatStatus.IDLE -> ""
        }
        if (statusText.isNotEmpty()) {
            Row(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 26.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(SolarColors.Coral))
                Spacer(Modifier.width(5.dp))
                Text(text = statusText, fontSize = 10.5.sp, color = SolarColors.Coral, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun ChatMessageCard(m: ChatMessage, revealChars: Int, speaking: Boolean) {
    if (m.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier
                    .widthIn(max = 186.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SolarColors.UserBubble)
                    .padding(horizontal = 11.dp, vertical = 8.dp)
            ) {
                ContentText(
                    text = m.content,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    color = SolarColors.Text,
                    textAlign = TextAlign.Start
                )
            }
        }
        return
    }
    val shown = if (revealChars >= 0) m.content.take(revealChars) else m.content
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (m.reasoning.isNotBlank()) {
            ThoughtChip(m.reasoning, m.thinkMs)
            Spacer(Modifier.height(4.dp))
        }
        if (shown.isNotBlank()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SolarColors.Surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                ContentText(
                    text = shown,
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp,
                    color = SolarColors.Text,
                    textAlign = TextAlign.Start
                )
            }
            if (speaking) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.action_read) + " \u25B6",
                    fontSize = 9.5.sp,
                    color = SolarColors.Coral
                )
            }
        }
    }
}

@Composable
private fun ThoughtChip(reasoning: String, thinkMs: Long) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(SolarColors.SurfaceHigh)
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.solar_bolt_linear),
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = SolarColors.Coral
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = stringResource(R.string.thought_for, SolarFormat.thoughtSeconds(thinkMs)),
                fontSize = 10.5.sp,
                color = SolarColors.Muted
            )
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SolarColors.SurfaceHigh.copy(alpha = 0.6f))
                    .padding(10.dp)
            ) {
                ContentText(
                    text = reasoning,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    color = SolarColors.Muted,
                    textAlign = TextAlign.Start
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatFooter(
    ui: SolarUiState,
    messages: List<ChatMessage>,
    lastAssistant: ChatMessage?,
    vm: SolarViewModel,
    nav: NavHostController
) {
    val last = messages.lastOrNull()
    val busy = ui.chatStatus == ChatStatus.THINKING ||
        ui.chatStatus == ChatStatus.SEARCHING ||
        (ui.chatStatus == ChatStatus.WRITING && ui.revealChars == 0)

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (busy) {
            Spacer(Modifier.height(4.dp))
            TypingDotsPill()
            Spacer(Modifier.height(4.dp))
        }
        if (ui.chatError) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SolarColors.Surface)
                    .padding(12.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.chat_error_unreachable),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = SolarColors.Text,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    SolarCompactChip(
                        label = stringResource(R.string.chat_error_retry),
                        iconRes = R.drawable.solar_refresh_linear,
                        primary = true
                    ) { vm.regenerate() }
                }
            }
        }
        if (!busy && !ui.chatError && ui.chatStatus == ChatStatus.IDLE && last != null && last.role == "assistant" && lastAssistant != null) {
            Spacer(Modifier.height(6.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SolarCompactChip(
                    label = stringResource(R.string.action_followup),
                    iconRes = R.drawable.solar_microphone_linear
                ) {
                    vm.setVoiceTarget(VoiceTarget.ACTIVE_CHAT)
                    nav.navigate("voice") { launchSingleTop = true }
                }
                val speaking = ui.speakingId == lastAssistant.id
                SolarCompactChip(
                    label = stringResource(if (speaking) R.string.action_stop_reading else R.string.action_read),
                    iconRes = R.drawable.solar_volume_loud_linear
                ) { vm.speak(lastAssistant.id, lastAssistant.content) }
                SolarCompactChip(
                    label = stringResource(R.string.action_regenerate),
                    iconRes = R.drawable.solar_refresh_linear
                ) { vm.regenerate() }
                SolarCompactChip(
                    label = stringResource(R.string.action_new_chat),
                    iconRes = R.drawable.solar_chat_round_plus_linear
                ) {
                    vm.startNewChat()
                    val popped = nav.popBackStack("home", inclusive = false)
                    if (!popped) nav.navigate("home") { launchSingleTop = true }
                }
            }
        }
    }
}

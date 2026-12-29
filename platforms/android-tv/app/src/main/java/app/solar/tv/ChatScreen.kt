package app.solar.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.foundation.ExperimentalTvFoundationApi
import androidx.tv.foundation.lazy.list.TvLazyColumn
import androidx.tv.foundation.lazy.list.items
import androidx.tv.foundation.lazy.list.rememberTvLazyListState

@OptIn(ExperimentalTvFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val conv = ui.conversations.firstOrNull { it.id == ui.activeConversationId }
    val messages = conv?.messages ?: emptyList()
    val listState = rememberTvLazyListState()
    val lastAssistant = messages.lastOrNull { it.role == "assistant" }
    val last = messages.lastOrNull()

    val busy = ui.chatStatus == ChatStatus.THINKING ||
        ui.chatStatus == ChatStatus.SEARCHING ||
        (ui.chatStatus == ChatStatus.WRITING && ui.revealChars == 0)

    val statusText = when (ui.chatStatus) {
        ChatStatus.THINKING -> stringResource(R.string.status_thinking)
        ChatStatus.SEARCHING -> stringResource(R.string.status_searching)
        ChatStatus.WRITING -> stringResource(R.string.status_writing)
        ChatStatus.IDLE -> ""
    }

    val state = when (ui.chatStatus) {
        ChatStatus.IDLE -> SolarState.IDLE
        ChatStatus.THINKING -> SolarState.THINKING
        ChatStatus.SEARCHING -> SolarState.SEARCHING
        ChatStatus.WRITING -> SolarState.WRITING
    }

    LaunchedEffect(messages.size, ui.chatStatus) {
        if (messages.isNotEmpty()) {
            try {
                listState.animateScrollToItem(messages.size - 1)
            } catch (_: Exception) {}
        }
    }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        // ---------- Conversation stream (left / center) ----------
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(
                modifier = Modifier.fillMaxWidth().height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                BasicText(
                    text = stringResource(R.string.chat_title),
                    style = TextStyle(color = SolarColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                )
                if (statusText.isNotEmpty()) {
                    StatusCapsule(text = statusText)
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (messages.isEmpty()) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SolarEmblem(size = 78.dp, state = SolarState.IDLE, animateEyes = true, animateSmile = true)
                        BasicText(
                            text = stringResource(R.string.chat_empty),
                            style = TextStyle(color = SolarColors.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        )
                        BasicText(
                            text = stringResource(R.string.chat_empty_hint),
                            style = TextStyle(color = SolarColors.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
                        )
                    }
                } else {
                    TvLazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(count = messages.size, key = { messages[it].id }) { index ->
                            val m = messages[index]
                            ChatMessageRow(
                                m = m,
                                revealChars = if (m.id == last?.id) ui.revealChars else -1,
                                speaking = ui.speakingId == m.id
                            )
                        }
                    }
                }
            }

            // Dots-only typing pill while Solar is working
            if (busy) {
                Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                    TypingDotsPill()
                }
            }

            // Network error card
            if (ui.chatError) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(SolarColors.Surface)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    BasicText(
                        text = stringResource(R.string.chat_error_unreachable),
                        modifier = Modifier.weight(1f),
                        style = TextStyle(color = SolarColors.Text, fontSize = 15.sp, lineHeight = 20.sp)
                    )
                    TvChip(
                        tag = "chat_retry",
                        label = stringResource(R.string.chat_error_retry),
                        iconRes = R.drawable.solar_refresh_linear,
                        primary = true,
                        height = 44.dp,
                        fontSize = 15.sp
                    ) { vm.regenerate() }
                }
                Spacer(Modifier.height(8.dp))
            }

            // ---------- Focusable D-pad action bar underneath the reply ----------
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                TvChip(
                    tag = "chat_followup",
                    label = stringResource(R.string.action_followup),
                    iconRes = R.drawable.solar_microphone_linear,
                    primary = true,
                    height = 46.dp,
                    fontSize = 15.sp,
                    pad = 16.dp
                ) { vm.openVoice(VoiceTarget.ACTIVE_CHAT) }

                TvChip(
                    tag = "chat_type",
                    label = stringResource(R.string.action_type),
                    iconRes = R.drawable.solar_keyboard_linear,
                    height = 46.dp,
                    fontSize = 15.sp,
                    pad = 16.dp
                ) { vm.openType(TypeMode.CHAT) }

                if (lastAssistant != null && !busy) {
                    val speaking = ui.speakingId == lastAssistant.id
                    TvChip(
                        tag = "chat_read",
                        label = stringResource(if (speaking) R.string.action_stop_reading else R.string.action_read),
                        iconRes = if (speaking) R.drawable.solar_stop_linear else R.drawable.solar_volume_loud_linear,
                        height = 46.dp,
                        fontSize = 15.sp,
                        pad = 16.dp
                    ) { vm.speak(lastAssistant.id, lastAssistant.content) }
                }

                if (messages.isNotEmpty() && !busy) {
                    TvChip(
                        tag = "chat_regen",
                        label = stringResource(R.string.action_regenerate),
                        iconRes = R.drawable.solar_refresh_linear,
                        height = 46.dp,
                        fontSize = 15.sp,
                        pad = 16.dp
                    ) { vm.regenerate() }
                }

                TvChip(
                    tag = "chat_new",
                    label = stringResource(R.string.action_new_chat),
                    iconRes = R.drawable.solar_chat_round_plus_linear,
                    height = 46.dp,
                    fontSize = 15.sp,
                    pad = 16.dp
                ) {
                    vm.click()
                    vm.startNewChat()
                }
            }
        }

        // ---------- Right presence panel ----------
        Column(
            modifier = Modifier
                .width(168.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(24.dp))
                .background(SolarColors.Surface)
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SolarEmblem(
                size = 72.dp,
                state = state,
                animateEyes = true,
                animateSmile = busy || ui.speakingId != null
            )
            BasicText(
                text = "Solar",
                style = TextStyle(color = SolarColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            )
            val stateLabel = when (state) {
                SolarState.IDLE -> if (ui.speakingId != null) "Reading aloud" else "Ready"
                SolarState.THINKING -> "Thinking\u2026"
                SolarState.SEARCHING -> "Searching\u2026"
                SolarState.WRITING -> "Writing\u2026"
                SolarState.LISTENING -> "Listening\u2026"
            }
            BasicText(
                text = stateLabel,
                style = TextStyle(color = SolarColors.Coral, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(SolarColors.Outline))
            if (conv != null) {
                BasicText(
                    text = conv.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = SolarColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 17.sp, textAlign = TextAlign.Center)
                )
                BasicText(
                    text = messages.size.toString() + " messages",
                    style = TextStyle(color = SolarColors.Muted, fontSize = 11.sp)
                )
            }
            BasicText(
                text = "Read Aloud speaks replies in English through the TV speaker.",
                style = TextStyle(color = SolarColors.Muted, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)
            )
        }
    }
}

@Composable
private fun ChatMessageRow(m: ChatMessage, revealChars: Int, speaking: Boolean) {
    if (m.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier
                    .widthIn(max = 380.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(SolarColors.UserBubble)
                    .padding(horizontal = 18.dp, vertical = 13.dp)
            ) {
                ContentText(
                    text = m.content,
                    fontSize = 19.sp,
                    lineHeight = 26.sp,
                    color = SolarColors.Text,
                    textAlign = TextAlign.Start
                )
            }
        }
        return
    }
    val shown = if (revealChars >= 0) m.content.take(revealChars) else m.content
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (m.reasoning.isNotBlank()) {
            ThoughtChip(messageId = m.id, reasoning = m.reasoning, thinkMs = m.thinkMs)
        }
        if (shown.isNotBlank()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(SolarColors.Surface)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                ContentText(
                    text = shown,
                    fontSize = 19.sp,
                    lineHeight = 27.sp,
                    color = SolarColors.Text,
                    textAlign = TextAlign.Start
                )
            }
            if (speaking) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(SolarColors.Coral))
                    BasicText(
                        text = "Reading aloud \u25B6",
                        style = TextStyle(color = SolarColors.Coral, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThoughtChip(messageId: String, reasoning: String, thinkMs: Long) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TvFocusable(
            tag = "chat_thought_$messageId",
            onClick = { expanded = !expanded },
            modifier = Modifier.height(36.dp),
            shape = RoundedCornerShape(18.dp),
            backgroundColor = SolarColors.SurfaceHigh,
            focusedBackgroundColor = SolarColors.SurfaceFocus,
            scaleUp = 1.03f,
            contentPadding = PaddingValues(horizontal = 14.dp),
            content = { _ ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    IconImage(R.drawable.solar_bolt_linear, 15.dp, SolarColors.Coral)
                    BasicText(
                        text = stringResource(R.string.thought_for, SolarFormat.thoughtSeconds(thinkMs)) + (if (expanded) "  \u25B4" else "  \u25BE"),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    )
                }
            }
        )
        if (expanded) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SolarColors.SurfaceHigh.copy(alpha = 0.55f))
                    .padding(14.dp)
            ) {
                ContentText(
                    text = reasoning,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = SolarColors.Muted,
                    textAlign = TextAlign.Start
                )
            }
        }
    }
}

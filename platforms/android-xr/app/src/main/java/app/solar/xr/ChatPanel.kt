package app.solar.xr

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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

/** Center SpatialPanel tab: Chat — conversation stream, action pills, dots-only typing pill. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatPanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val conv = ui.conversations.firstOrNull { it.id == ui.activeConversationId }
    val messages = conv?.messages ?: emptyList()
    val listState = rememberLazyListState()
    val lastAssistant = messages.lastOrNull { it.role == "assistant" }
    val last = messages.lastOrNull()

    val busy = ui.chatStatus == ChatStatus.THINKING ||
        ui.chatStatus == ChatStatus.SEARCHING ||
        (ui.chatStatus == ChatStatus.WRITING && ui.revealChars == 0)

    val statusText = when (ui.chatStatus) {
        ChatStatus.THINKING -> stringResource(R.string.status_chat_thinking)
        ChatStatus.SEARCHING -> stringResource(R.string.status_chat_searching)
        ChatStatus.WRITING -> stringResource(R.string.status_chat_writing)
        ChatStatus.IDLE -> ""
    }

    LaunchedEffect(messages.size, ui.chatStatus) {
        if (messages.isNotEmpty()) {
            try {
                listState.animateScrollToItem(messages.size - 1)
            } catch (_: Exception) {}
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BasicText(
                text = stringResource(R.string.chat_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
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
                    SolarEmblem(size = 62.dp, state = SolarState.IDLE, animateEyes = true, animateSmile = true)
                    BasicText(
                        text = stringResource(R.string.chat_empty),
                        style = TextStyle(color = SolarColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    )
                    BasicText(
                        text = stringResource(R.string.chat_empty_hint),
                        style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                    )
                    Spacer(Modifier.height(2.dp))
                    SectionLabel(stringResource(R.string.chat_quick_prompts))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickPromptChip("quick_briefing", stringResource(R.string.home_prompt_briefing), stringResource(R.string.home_prompt_briefing_q), vm)
                        QuickPromptChip("quick_weather", stringResource(R.string.home_prompt_weather), stringResource(R.string.home_prompt_weather_q), vm)
                        QuickPromptChip("quick_tech", stringResource(R.string.home_prompt_tech), stringResource(R.string.home_prompt_tech_q), vm)
                        QuickPromptChip("quick_stocks", stringResource(R.string.home_prompt_stocks), stringResource(R.string.home_prompt_stocks_q), vm)
                        QuickPromptChip("quick_ai", stringResource(R.string.home_prompt_ai), stringResource(R.string.home_prompt_ai_q), vm)
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = messages, key = { it.id }) { m ->
                        ChatMessageRow(
                            m = m,
                            revealChars = if (m.id == last?.id) ui.revealChars else -1,
                            speaking = ui.speakingId == m.id
                        )
                    }
                }
            }
        }

        if (busy) {
            Row(Modifier.fillMaxWidth().height(42.dp), verticalAlignment = Alignment.CenterVertically) {
                TypingDotsPill()
            }
        }

        if (ui.chatError) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SolarColors.GlassHigh)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                BasicText(
                    text = stringResource(R.string.chat_error_unreachable),
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = SolarColors.Text, fontSize = 14.sp, lineHeight = 19.sp)
                )
                SpatialChip(
                    tag = "chat_retry",
                    label = stringResource(R.string.chat_error_retry),
                    iconRes = R.drawable.solar_refresh_linear,
                    primary = true,
                    height = SpatialTokens.MinTarget,
                    fontSize = 14.sp,
                    pad = 16.dp
                ) { vm.regenerate() }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Action pills underneath the reply: Voice Follow-up · Type · Read Aloud · Regenerate · New Chat
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SpatialChip(
                tag = "chat_followup",
                label = stringResource(R.string.action_followup),
                iconRes = R.drawable.solar_microphone_linear,
                primary = true,
                height = SpatialTokens.MinTarget,
                fontSize = 15.sp,
                pad = 18.dp
            ) { vm.openVoice(VoiceTarget.ACTIVE_CHAT) }

            SpatialChip(
                tag = "chat_type",
                label = stringResource(R.string.action_type),
                iconRes = R.drawable.solar_keyboard_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 15.sp,
                pad = 18.dp
            ) { vm.openType(TypeMode.CHAT) }

            if (lastAssistant != null && !busy) {
                val speaking = ui.speakingId == lastAssistant.id
                SpatialChip(
                    tag = "chat_read",
                    label = stringResource(if (speaking) R.string.action_stop_reading else R.string.action_read),
                    iconRes = if (speaking) R.drawable.solar_stop_linear else R.drawable.solar_volume_loud_linear,
                    height = SpatialTokens.MinTarget,
                    fontSize = 15.sp,
                    pad = 18.dp
                ) { vm.speak(lastAssistant.id, lastAssistant.content) }
            }

            if (messages.isNotEmpty() && !busy) {
                SpatialChip(
                    tag = "chat_regen",
                    label = stringResource(R.string.action_regenerate),
                    iconRes = R.drawable.solar_refresh_linear,
                    height = SpatialTokens.MinTarget,
                    fontSize = 15.sp,
                    pad = 18.dp
                ) { vm.regenerate() }
            }

            SpatialChip(
                tag = "chat_new",
                label = stringResource(R.string.action_new_chat),
                iconRes = R.drawable.solar_chat_round_plus_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 15.sp,
                pad = 18.dp
            ) {
                vm.click()
                vm.startNewChat()
            }
        }
    }
}

@Composable
private fun QuickPromptChip(tag: String, label: String, prompt: String, vm: SolarViewModel) {
    SpatialChip(
        tag = tag,
        label = label,
        height = SpatialTokens.MinTarget,
        fontSize = 14.sp,
        pad = 16.dp,
        iconRes = R.drawable.solar_bolt_linear
    ) { vm.askQuick(prompt) }
}

@Composable
private fun ChatMessageRow(m: ChatMessage, revealChars: Int, speaking: Boolean) {
    if (m.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier
                    .widthIn(max = 420.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(SolarColors.UserBubble)
                    .padding(horizontal = 16.dp, vertical = 11.dp)
            ) {
                ContentText(
                    text = m.content,
                    fontSize = 17.sp,
                    lineHeight = 24.sp,
                    color = SolarColors.Text,
                    textAlign = TextAlign.Start
                )
            }
        }
        return
    }
    val shown = if (revealChars >= 0) m.content.take(revealChars) else m.content
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (m.reasoning.isNotBlank()) {
            ThoughtChip(messageId = m.id, reasoning = m.reasoning, thinkMs = m.thinkMs)
        }
        if (shown.isNotBlank()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(SolarColors.GlassHigh)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                ContentText(
                    text = shown,
                    fontSize = 17.sp,
                    lineHeight = 25.sp,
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
        SpatialFocusable(
            tag = "chat_thought_$messageId",
            onClick = { expanded = !expanded },
            modifier = Modifier.height(SpatialTokens.MinTarget),
            shape = RoundedCornerShape(SpatialTokens.MinTarget / 2),
            backgroundColor = SolarColors.GlassHigh,
            focusedBackgroundColor = SolarColors.GlassFocus,
            contentPadding = PaddingValues(horizontal = 16.dp),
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
                    .background(SolarColors.GlassHigh.copy(alpha = 0.55f))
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

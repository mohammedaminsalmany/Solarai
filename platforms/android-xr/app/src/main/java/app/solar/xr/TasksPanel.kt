package app.solar.xr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Center SpatialPanel tab: Tasks — persisted tasks with voice/type add and clear completed. */
@Composable
fun TasksPanel(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val tasks = ui.tasks
    val doneCount = tasks.count { it.done }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(SpatialTokens.MinTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BasicText(
                text = stringResource(R.string.tasks_title),
                style = TextStyle(color = SolarColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(
                text = "${tasks.size - doneCount} open \u00B7 $doneCount done",
                style = TextStyle(color = SolarColors.Muted, fontSize = 14.sp)
            )
            Spacer(Modifier.weight(1f))
            SpatialChip(
                tag = "tasks_add_voice",
                label = stringResource(R.string.tasks_add_voice),
                iconRes = R.drawable.solar_microphone_linear,
                primary = true,
                height = SpatialTokens.MinTarget,
                fontSize = 14.sp,
                pad = 16.dp
            ) { vm.openVoice(VoiceTarget.NEW_TASK) }
        }

        Spacer(Modifier.height(4.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SpatialChip(
                tag = "tasks_add_type",
                label = stringResource(R.string.tasks_add_type),
                iconRes = R.drawable.solar_keyboard_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 14.sp,
                pad = 16.dp
            ) { vm.openType(TypeMode.TASK) }
            SpatialChip(
                tag = "tasks_clear",
                label = stringResource(R.string.tasks_clear_completed),
                iconRes = R.drawable.solar_trash_bin_minimalistic_linear,
                height = SpatialTokens.MinTarget,
                fontSize = 14.sp,
                pad = 16.dp
            ) { vm.clearCompleted() }
        }

        Spacer(Modifier.height(8.dp))

        if (tasks.isEmpty()) {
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
                        text = stringResource(R.string.tasks_empty),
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
                items(items = tasks, key = { it.id }) { t ->
                    SpatialFocusable(
                        tag = "task_${t.id}",
                        onClick = { vm.toggleTask(t.id) },
                        modifier = Modifier.fillMaxWidth().height(SpatialTokens.MinTarget),
                        shape = RoundedCornerShape(18.dp),
                        backgroundColor = SolarColors.GlassHigh,
                        focusedBackgroundColor = SolarColors.GlassFocus,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        content = { _ ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(if (t.done) SolarColors.Coral else SolarColors.Glass)
                                        .border(2.dp, if (t.done) SolarColors.Coral else SolarColors.Outline, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (t.done) IconImage(R.drawable.solar_check_linear, 16.dp, SolarColors.OnCoral)
                                }
                                BasicText(
                                    text = t.text,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                    style = TextStyle(
                                        color = if (t.done) SolarColors.Muted else SolarColors.Text,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Medium,
                                        textDecoration = if (t.done) TextDecoration.LineThrough else null
                                    )
                                )
                                if (t.done) {
                                    BasicText(
                                        text = "Done",
                                        style = TextStyle(color = SolarColors.Coral, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

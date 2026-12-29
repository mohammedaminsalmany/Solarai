package app.solar.wear

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Text
import androidx.navigation.NavHostController

@Composable
fun TasksScreen(nav: NavHostController, vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()

    WearScreen {
        item {
            Text(
                text = stringResource(R.string.tasks_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = SolarColors.Text
            )
        }
        if (ui.tasks.isEmpty()) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SolarPoseImage(R.drawable.solar_pose_acorn, 54.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.tasks_empty),
                        fontSize = 11.sp,
                        color = SolarColors.Muted,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            items(ui.tasks, key = { it.id }) { t ->
                TaskRow(t) { vm.toggleTask(t.id) }
            }
        }
        item {
            SolarCompactChip(
                label = stringResource(R.string.tasks_add_voice),
                iconRes = R.drawable.solar_microphone_linear,
                primary = true
            ) {
                vm.setVoiceTarget(VoiceTarget.NEW_TASK)
                nav.navigate("voice") { launchSingleTop = true }
            }
        }
        item {
            SolarCompactChip(
                label = stringResource(R.string.tasks_add_type),
                iconRes = R.drawable.solar_keyboard_linear
            ) {
                vm.setTypeMode(TypeMode.TASK)
                nav.navigate("type") { launchSingleTop = true }
            }
        }
        if (ui.tasks.any { it.done }) {
            item {
                SolarCompactChip(
                    label = stringResource(R.string.tasks_clear_completed),
                    iconRes = R.drawable.solar_trash_bin_minimalistic_linear
                ) { vm.clearCompleted() }
            }
        }
    }
}

@Composable
private fun TaskRow(task: SolarTask, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(SolarColors.Surface)
            .clickable { onToggle() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TaskCheck(checked = task.done)
        Spacer(Modifier.width(8.dp))
        ContentText(
            text = task.text,
            modifier = Modifier.weight(1f),
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = if (task.done) FontWeight.Normal else FontWeight.Medium,
            color = if (task.done) SolarColors.Muted else SolarColors.Text,
            textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
            textAlign = TextAlign.Start
        )
    }
}

@Composable
private fun TaskCheck(checked: Boolean) {
    Canvas(Modifier.size(22.dp)) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        if (checked) {
            drawCircle(SolarColors.Coral, r, c)
            val tick = Path().apply {
                moveTo(size.width * 0.28f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.68f)
                lineTo(size.width * 0.73f, size.height * 0.34f)
            }
            drawPath(tick, Color.White, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
        } else {
            drawCircle(SolarColors.Dim, r - 1.2.dp.toPx(), c, style = Stroke(width = 1.8.dp.toPx()))
        }
    }
}

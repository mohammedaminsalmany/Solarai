package app.darlex.workspace.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.SolarTask
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent
import app.darlex.workspace.TasksLogic

/**
 * Solar 3.2.0 — Tab 4, the local Tasks manager (persisted in darlex_data.json → `solarTasks`).
 *
 * Add bar with an optional priority pill (Low / Normal / High) and an optional due pill
 * (Today / Tomorrow), filter pills (All / Active / Done) with a live "X active · Y done"
 * counter, task rows with an animated check circle, strikethrough when done, a priority dot,
 * delete and an "Ask Solar" quick action, plus "Clear completed" and a cozy sleep state.
 * Nothing auto-focuses the keyboard.
 */
@Composable
fun TasksScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val tabInset = LocalTabBarInset.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var draft by rememberSaveable { mutableStateOf("") }
    var priority by rememberSaveable { mutableStateOf(TasksLogic.PRIORITY_NORMAL) }
    var dueKind by rememberSaveable { mutableStateOf("none") }
    var filter by rememberSaveable { mutableStateOf(TasksLogic.FILTER_ALL) }

    val tasks = ui.store.solarTasks
    val now = System.currentTimeMillis()
    val shown = remember(tasks, filter, now / 60000L) {
        TasksLogic.filter(TasksLogic.sortForDisplay(tasks), filter)
    }
    val doneCount = TasksLogic.doneCount(tasks)
    val activeCount = TasksLogic.activeCount(tasks)

    fun submit() {
        val title = draft.trim()
        if (title.isEmpty()) return
        val dueAt = TasksLogic.duePreset(dueKind, now)
        vm.addTask(title, priority, dueAt)
        draft = ""
        priority = TasksLogic.PRIORITY_NORMAL
        dueKind = "none"
        TaskSoundController.play(ctx, TaskSoundEvent.SAVE)
    }

    // v3.3.3 — the task list fills the whole canvas and scrolls underneath a floating foggy
    // header (solid pal.bg behind the title row, add bar and filter pills + 28 dp top-down fog
    // fade); the Solar resting pose stays completely fixed (no float modifier).
    FoggyHeaderPage(
        modifier = Modifier.fillMaxSize(),
        initialHeaderHeight = statusTop + 192.dp,
        header = {
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                // ---- Header: "Tasks" + live counter ----
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Tasks", color = Color(pal.text), fontSize = fsp(25f), fontWeight = FontWeight.Bold)
                        Text("Simple, local and always in your pocket", color = Color(pal.textMuted), fontSize = fsp(12.2f))
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(pal.bgTertiary))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        // v3.3.0 — smooth cross-fade when the live task counter changes.
                        AnimatedContent(
                            targetState = TasksLogic.counterLabel(tasks),
                            transitionSpec = { fadeIn(tween(SolarMotion.FADE_MS)) togetherWith fadeOut(tween(SolarMotion.FADE_MS)) },
                            label = "taskCounter"
                        ) { counter ->
                            Text(counter, color = Color(pal.textMuted), fontSize = fsp(11.2f), fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                }

                // ---- Add bar: task text + priority pill + due pill + add button ----
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(26.dp))
                                .background(Color(pal.bgTertiary))
                                .padding(horizontal = 14.dp, vertical = 11.dp)
                        ) {
                            if (draft.isEmpty()) {
                                Text("Add a task…", color = Color(pal.textMuted).copy(alpha = 0.8f), fontSize = fsp(14.2f))
                            }
                            BasicTextField(
                                value = draft,
                                onValueChange = { draft = it.take(TasksLogic.TITLE_MAX) },
                                singleLine = true,
                                textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(14.2f)),
                                cursorBrush = SolidColor(Color(pal.accent)),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { submit() }),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        val addInteraction = remember { MutableInteractionSource() }
                        val canAdd = draft.trim().isNotEmpty()
                        // v3.3.0 — smooth colour + spring scale pop when a task can be added.
                        val addBg by animateColorAsState(
                            targetValue = if (canAdd) Color(pal.accent) else Color(pal.bgTertiary),
                            animationSpec = tween(SolarMotion.FADE_MS),
                            label = "taskAddBg"
                        )
                        val addScale by animateFloatAsState(
                            targetValue = if (canAdd) 1f else 0.92f,
                            animationSpec = SolarMotion.SnappySpring,
                            label = "taskAddScale"
                        )
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .graphicsLayer {
                                    scaleX = addScale
                                    scaleY = addScale
                                }
                                .pressScale(0.90f)
                                .clip(CircleShape)
                                .background(addBg)
                                .clickable(interactionSource = addInteraction, indication = null, onClickLabel = "Add task") { submit() },
                            contentAlignment = Alignment.Center
                        ) {
                            SolarIcon(DarlexIcons.Add, "Add task", Modifier.size(21.dp), tint = if (canAdd) Color(pal.onAccent) else Color(pal.textMuted))
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Priority pill: tap cycles Low → Normal → High.
                        val priInteraction = remember { MutableInteractionSource() }
                        val nextPriority = when (priority) {
                            TasksLogic.PRIORITY_LOW -> TasksLogic.PRIORITY_NORMAL
                            TasksLogic.PRIORITY_NORMAL -> TasksLogic.PRIORITY_HIGH
                            else -> TasksLogic.PRIORITY_LOW
                        }
                        val priDot by animateColorAsState(
                            targetValue = priorityColor(pal, priority),
                            animationSpec = tween(SolarMotion.FADE_MS),
                            label = "taskPriorityDot"
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .pressScale(0.94f)
                                .clip(RoundedCornerShape(50))
                                .background(Color(pal.bgTertiary))
                                .clickable(interactionSource = priInteraction, indication = null, onClickLabel = "Change priority") {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    priority = nextPriority
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(priDot))
                            Spacer(Modifier.width(6.dp))
                            Text("${TasksLogic.priorityLabel(priority)} priority", color = Color(pal.text), fontSize = fsp(11.8f), fontWeight = FontWeight.Medium)
                        }
                        // Due pill: tap cycles None → Today → Tomorrow.
                        val dueInteraction = remember { MutableInteractionSource() }
                        val nextDue = when (dueKind) {
                            "none" -> "today"
                            "today" -> "tomorrow"
                            else -> "none"
                        }
                        val dueText = when (dueKind) {
                            "today" -> "Due Today"
                            "tomorrow" -> "Due Tomorrow"
                            else -> "No due date"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .pressScale(0.94f)
                                .clip(RoundedCornerShape(50))
                                .background(Color(pal.bgTertiary))
                                .clickable(interactionSource = dueInteraction, indication = null, onClickLabel = "Change due date") {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    dueKind = nextDue
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            SolarIcon(DarlexIcons.Calendar, null, Modifier.size(13.dp), tint = Color(pal.textMuted))
                            Spacer(Modifier.width(5.dp))
                            Text(dueText, color = Color(pal.text), fontSize = fsp(11.8f), fontWeight = FontWeight.Medium)
                        }
                    }
                }

                // ---- Filter pills: All · Active · Done + Clear completed ----
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        for (f in TasksLogic.FILTERS) {
                            val active = f.id == TasksLogic.normalizeFilter(filter)
                            val interaction = remember(f.id) { MutableInteractionSource() }
                            // v3.3.0 — smooth animated filter pill colour + scale transitions.
                            val filterBg by animateColorAsState(
                                targetValue = if (active) Color(pal.text) else Color(pal.bgTertiary),
                                animationSpec = tween(SolarMotion.FADE_MS),
                                label = "taskFilterBg"
                            )
                            val filterText by animateColorAsState(
                                targetValue = if (active) Color(pal.bg) else Color(pal.textMuted),
                                animationSpec = tween(SolarMotion.FADE_MS),
                                label = "taskFilterText"
                            )
                            val filterScale by animateFloatAsState(
                                targetValue = if (active) 1.05f else 1f,
                                animationSpec = SolarMotion.SnappySpring,
                                label = "taskFilterScale"
                            )
                            Box(
                                modifier = Modifier
                                    .graphicsLayer {
                                        scaleX = filterScale
                                        scaleY = filterScale
                                    }
                                    .pressScale(0.94f)
                                    .clip(RoundedCornerShape(50))
                                    .background(filterBg)
                                    .clickable(interactionSource = interaction, indication = null, onClickLabel = f.label) {
                                        TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                        filter = f.id
                                    }
                                    .padding(horizontal = 13.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    f.label,
                                    color = filterText,
                                    fontSize = fsp(12.2f),
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    if (doneCount > 0) {
                        val clearInteraction = remember { MutableInteractionSource() }
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn(tween(SolarMotion.FADE_MS)) + expandHorizontally(tween(SolarMotion.SLIDE_MS)),
                            exit = fadeOut(tween(SolarMotion.FADE_MS)) + shrinkHorizontally(tween(SolarMotion.FADE_MS))
                        ) {
                            Box(
                                modifier = Modifier
                                    .pressScale(0.94f)
                                    .clip(RoundedCornerShape(50))
                                    .clickable(interactionSource = clearInteraction, indication = null, onClickLabel = "Clear completed tasks") {
                                        TaskSoundController.play(ctx, TaskSoundEvent.DELETE)
                                        vm.clearCompletedTasks()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text("Clear completed", color = Color(pal.accent), fontSize = fsp(11.8f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    ) { topInset ->
        // ---- Task list / empty states ----
        if (shown.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(top = topInset, bottom = tabInset + navBottom)) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SolarPoseImage(
                        pose = SolarPose.SLEEP,
                        size = 124.dp,
                        contentDescription = "Solar resting"
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        when {
                            tasks.isEmpty() -> "No tasks yet"
                            activeCount == 0 -> "All done — time to rest"
                            filter == TasksLogic.FILTER_DONE -> "Nothing completed yet"
                            else -> "No active tasks"
                        },
                        color = Color(pal.text),
                        fontSize = fsp(17f),
                        fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (tasks.isEmpty()) "Add your first task above." else "Add a task above, or switch the filter pill.",
                        color = Color(pal.textMuted),
                        fontSize = fsp(12.8f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = topInset + 4.dp, bottom = navBottom + tabInset + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(shown, key = { it.id }) { task ->
                    TaskRow(
                        task = task,
                        now = now,
                        modifier = Modifier.animateItem(
                            fadeInSpec = tween(SolarMotion.FADE_MS),
                            fadeOutSpec = tween(SolarMotion.FADE_MS)
                        ),
                        onToggle = {
                            TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                            vm.toggleTask(task.id)
                        },
                        onDelete = {
                            TaskSoundController.play(ctx, TaskSoundEvent.DELETE)
                            vm.deleteTask(task.id)
                        },
                        onAsk = {
                            TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                            vm.askSolarForTask(task)
                        }
                    )
                }
            }
        }
    }
}

private fun priorityColor(pal: app.darlex.workspace.DarlexPalette, priority: String): Color = when (TasksLogic.normalizePriority(priority)) {
    TasksLogic.PRIORITY_HIGH -> Color(pal.accent)
    TasksLogic.PRIORITY_LOW -> Color(pal.textMuted).copy(alpha = 0.55f)
    else -> Color(pal.textMuted)
}

@Composable
private fun TaskRow(
    task: SolarTask,
    now: Long,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onAsk: () -> Unit
) {
    val pal = LocalPal.current
    val reduceMotion = LocalReduceMotion.current
    val checkInteraction = remember(task.id) { MutableInteractionSource() }
    val askInteraction = remember(task.id) { MutableInteractionSource() }
    val delInteraction = remember(task.id) { MutableInteractionSource() }
    val dueLabel = TasksLogic.dueLabel(task.dueAt, now)
    val overdue = TasksLogic.isOverdue(task, now)
    // v3.3.0 — bouncy checkmark pop (0 → 1.28 → 1 on completion), animated alpha dimming and a
    // smoothly interpolated title colour + strikethrough on completion.
    val checkPop = remember(task.id) { Animatable(if (task.done) 1f else 0f) }
    var firstCheck by remember(task.id) { mutableStateOf(true) }
    LaunchedEffect(task.done) {
        if (firstCheck) {
            firstCheck = false
            checkPop.snapTo(if (task.done) 1f else 0f)
            return@LaunchedEffect
        }
        if (reduceMotion) {
            checkPop.snapTo(if (task.done) 1f else 0f)
            return@LaunchedEffect
        }
        try {
            if (task.done) {
                checkPop.animateTo(1.28f, animationSpec = tween(120))
                checkPop.animateTo(1f, animationSpec = SolarMotion.BouncySpring)
            } else {
                checkPop.animateTo(0f, animationSpec = tween(160))
            }
        } catch (_: Throwable) {
            try { checkPop.snapTo(if (task.done) 1f else 0f) } catch (_: Throwable) {}
        }
    }
    val dim by animateFloatAsState(
        targetValue = if (task.done) 0f else 1f,
        animationSpec = SolarMotion.GentleSpring,
        label = "taskDim"
    )
    val titleColor by animateColorAsState(
        targetValue = if (task.done) Color(pal.textMuted) else Color(pal.text),
        animationSpec = tween(SolarMotion.FADE_MS),
        label = "taskTitleColor"
    )
    val checkBg by animateColorAsState(
        targetValue = if (task.done) Color(pal.accent) else Color(pal.bgTertiary),
        animationSpec = tween(SolarMotion.FADE_MS),
        label = "taskCheckBg"
    )
    val checkTint by animateColorAsState(
        targetValue = if (task.done) Color(pal.onAccent) else Color(pal.textMuted),
        animationSpec = tween(SolarMotion.FADE_MS),
        label = "taskCheckTint"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .pressScale(0.985f)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(pal.bgElevated))
            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
    ) {
        // Check circle (bouncy pop + colour cross-fade when toggled).
        Box(
            modifier = Modifier
                .size(40.dp)
                .pressScale(0.86f)
                .clip(CircleShape)
                .clickable(interactionSource = checkInteraction, indication = null, onClickLabel = if (task.done) "Mark as active" else "Mark as done") { onToggle() },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer {
                        val s = 0.92f + 0.08f * checkPop.value.coerceIn(0f, 1.3f)
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(checkBg),
                contentAlignment = Alignment.Center
            ) {
                SolarIcon(
                    DarlexIcons.Check,
                    null,
                    Modifier
                        .size(12.dp)
                        .graphicsLayer {
                            val popVal = checkPop.value
                            alpha = popVal.coerceIn(0f, 1f)
                            scaleX = 0.6f + 0.4f * popVal
                            scaleY = 0.6f + 0.4f * popVal
                        },
                    tint = checkTint
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                task.title,
                color = titleColor,
                fontSize = fsp(14.4f),
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.done) TextDecoration.LineThrough else TextDecoration.None,
                modifier = Modifier.graphicsLayer { alpha = 0.62f + 0.38f * dim.coerceIn(0f, 1f) }
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(priorityColor(pal, task.priority)))
                Spacer(Modifier.width(5.dp))
                Text(TasksLogic.priorityLabel(task.priority), color = Color(pal.textMuted), fontSize = fsp(10.8f))
                if (dueLabel.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        dueLabel,
                        color = if (overdue) Color(pal.danger) else Color(pal.textMuted),
                        fontSize = fsp(10.8f),
                        fontWeight = if (dueLabel == "Today" || overdue) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
        if (!task.done) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .pressScale(0.93f)
                    .clip(RoundedCornerShape(50))
                    .background(Color(pal.accentSoft))
                    .clickable(interactionSource = askInteraction, indication = null, onClickLabel = "Ask Solar about this task") { onAsk() }
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            ) {
                SolarIcon(DarlexIcons.ChatPlus, null, Modifier.size(13.dp), tint = Color(pal.accent))
                Spacer(Modifier.width(4.dp))
                Text("Ask Solar", color = Color(pal.accent), fontSize = fsp(11.2f), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .pressScale(0.86f)
                .clip(CircleShape)
                .clickable(interactionSource = delInteraction, indication = null, onClickLabel = "Delete task") { onDelete() },
            contentAlignment = Alignment.Center
        ) {
            SolarIcon(DarlexIcons.Trash, "Delete task", Modifier.size(16.dp), tint = Color(pal.textMuted))
        }
    }
}

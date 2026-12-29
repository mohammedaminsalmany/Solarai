@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.darlex.workspace.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.darlex.workspace.ChatMemorySummary
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.MemoryCategory
import app.darlex.workspace.MemoryItem
import app.darlex.workspace.SolarMemory
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent

/**
 * Solar 2.9.8 — Settings → Memory: a full-screen edge-to-edge Light & Dark page for Solar's
 * on-device memory system.
 *
 * - Controls card: Enable memory + Remember from chats (FlatSwitch #0061D2 / #66676B) and the
 *   compact count badge ("X memories · Y conversations").
 * - Add memory: clean text field + coral Save button (never auto-focuses the keyboard).
 * - Saved memories: category pill, pin/unpin, edit and delete on every row.
 * - Conversation summaries: title, date, short summary and delete (chats stay untouched).
 * - Clear all memories: destructive button with a clean confirmation dialog.
 * - One short privacy note. English LTR, ASCII 0-9, zero toasts, zero Material icons.
 */
@Composable
fun MemoryScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val settings = ui.store.settings
    // v2.9.10 — per-task cues for save / pin / edit / delete (OFF by default).
    val soundCtx = androidx.compose.ui.platform.LocalContext.current
    val items = remember(ui.store.memoryItems) {
        ui.store.memoryItems.sortedWith(
            compareByDescending<MemoryItem> { it.pinned }.thenByDescending { it.updatedAt }
        )
    }
    val summaries = remember(ui.store.chatMemorySummaries) {
        ui.store.chatMemorySummaries.sortedByDescending { it.updatedAt }
    }
    var input by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(MemoryCategory.NOTE) }
    var editing by remember { mutableStateOf<MemoryItem?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    SysScroll {
        // ---- Controls card --------------------------------------------------------------
        SysCard(
            title = "Memory",
            subtitle = "Solar remembers your details and earlier conversations on this device.",
            icon = DarlexIcons.Memory
        ) {
            SysToggle(
                title = "Enable memory",
                desc = "Let Solar use saved memories in chats and AI voice calls",
                checked = settings.memoryEnabled,
                icon = DarlexIcons.Memory
            ) { on -> vm.updateSettings { it.copy(memoryEnabled = on) } }
            SysDivider()
            SysToggle(
                title = "Remember from chats",
                desc = "Automatically save important details and a short summary after each chat",
                checked = settings.memoryAutoLearn,
                icon = DarlexIcons.Notes
            ) { on -> vm.updateSettings { it.copy(memoryAutoLearn = on) } }
            SysDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                SolarIconBadge(DarlexIcons.Database, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    SolarMemory.countsLabel(items.size, summaries.size),
                    color = Color(pal.textMuted),
                    fontSize = fsp(12f),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // ---- Add memory -----------------------------------------------------------------
        SysCard(
            title = "Add memory",
            subtitle = "Something Solar should remember — a preference, a detail about you, or a project.",
            icon = DarlexIcons.Add
        ) {
            FlatTextField(
                value = input,
                onValueChange = { input = it.take(MemoryItem.MAX_TEXT_CHARS) },
                modifier = Modifier.fillMaxWidth(),
                label = "Memory",
                placeholder = "e.g. I prefer short answers",
                singleLine = false,
                minLines = 2,
                textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
            )
            SysChips(
                options = MemoryCategory.ALL.map { it to it },
                selected = category
            ) { category = it }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                val canSave = input.trim().isNotEmpty()
                Box(
                    modifier = Modifier
                        .pressScale(0.96f, enabled = canSave)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (canSave) Color(pal.accent) else Color(pal.accent).copy(alpha = 0.4f))
                        .clickable(enabled = canSave) {
                            TaskSoundController.play(soundCtx, TaskSoundEvent.SAVE)
                            if (vm.addMemory(input, category)) input = ""
                        }
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Save", color = Color.White, fontSize = fsp(13f), fontWeight = FontWeight.Bold)
                }
            }
        }

        // ---- Saved memories -------------------------------------------------------------
        SysCard(
            title = "Saved memories",
            subtitle = null,
            icon = DarlexIcons.Notes
        ) {
            if (items.isEmpty()) {
                // v3.1.0 — empty memory: Solar thinking pose.
                SolarPoseImage(pose = SolarPose.THINK, size = 68.dp, contentDescription = "Solar thinking")
                Spacer(Modifier.height(4.dp))
                Text(SolarMemory.EMPTY_ITEMS_TEXT, color = Color(pal.textMuted), fontSize = fsp(12f))
            } else {
                for ((index, item) in items.withIndex()) {
                    MemoryItemRow(
                        item = item,
                        onPin = { TaskSoundController.play(soundCtx, TaskSoundEvent.TAP); vm.toggleMemoryPin(item.id) },
                        onEdit = { TaskSoundController.play(soundCtx, TaskSoundEvent.TAP); editing = item },
                        onDelete = { TaskSoundController.play(soundCtx, TaskSoundEvent.DELETE); vm.deleteMemory(item.id) }
                    )
                    if (index < items.size - 1) SysDivider()
                }
            }
        }

        // ---- Conversation summaries -----------------------------------------------------
        SysCard(
            title = "Conversation summaries",
            subtitle = "What Solar remembers from earlier chats.",
            icon = DarlexIcons.History
        ) {
            if (summaries.isEmpty()) {
                Text(SolarMemory.EMPTY_SUMMARIES_TEXT, color = Color(pal.textMuted), fontSize = fsp(12f))
            } else {
                for ((index, s) in summaries.withIndex()) {
                    MemorySummaryRow(summary = s, onDelete = { TaskSoundController.play(soundCtx, TaskSoundEvent.DELETE); vm.deleteMemorySummary(s.chatId) })
                    if (index < summaries.size - 1) SysDivider()
                }
            }
        }

        // ---- Privacy note + clear all ---------------------------------------------------
        SysCard(title = "Privacy", subtitle = null, icon = DarlexIcons.ShieldLock) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                SolarIconBadge(DarlexIcons.ShieldLock, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    SolarMemory.PRIVACY_NOTE,
                    color = Color(pal.textMuted),
                    fontSize = fsp(11.8f),
                    lineHeight = fsp(16.5f)
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .pressScale(0.96f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(pal.danger).copy(alpha = 0.12f))
                        .clickable { TaskSoundController.play(soundCtx, TaskSoundEvent.TAP); confirmClear = true }
                        .padding(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    SolarIcon(DarlexIcons.TrashMinimal, null, modifier = Modifier.size(17.dp), tint = Color(pal.danger))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Clear all memories",
                        color = Color(pal.danger),
                        fontSize = fsp(13f),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    val editTarget = editing
    if (editTarget != null) {
        var editText by remember(editTarget.id) { mutableStateOf(editTarget.text) }
        var editCategory by remember(editTarget.id) { mutableStateOf(MemoryCategory.normalize(editTarget.category)) }
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Edit memory") },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    FlatTextField(
                        value = editText,
                        onValueChange = { editText = it.take(MemoryItem.MAX_TEXT_CHARS) },
                        modifier = Modifier.fillMaxWidth(),
                        label = "Memory",
                        singleLine = false,
                        minLines = 2,
                        textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
                    )
                    Spacer(Modifier.height(10.dp))
                    SysChips(
                        options = MemoryCategory.ALL.map { it to it },
                        selected = editCategory
                    ) { editCategory = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (vm.editMemory(editTarget.id, editText, editCategory)) editing = null
                }) { Text("Save", color = Color(pal.accent)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Clear all memories?") },
            text = { Text("This removes every saved memory and conversation summary from this device. Your chats are not deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    TaskSoundController.play(soundCtx, TaskSoundEvent.DELETE)
                    vm.clearAllMemories()
                }) { Text("Clear all", color = Color(pal.danger)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun MemoryItemRow(
    item: MemoryItem,
    onPin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val pal = LocalPal.current
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MemoryCategoryPill(item.category)
                if (item.pinned) SysBadge("Pinned", true)
            }
            Spacer(Modifier.height(5.dp))
            Text(
                item.text,
                color = Color(pal.text),
                fontSize = fsp(13f),
                lineHeight = fsp(18f)
            )
        }
        Spacer(Modifier.width(4.dp))
        MemoryIconButton(
            icon = DarlexIcons.Pin,
            desc = if (item.pinned) "Unpin memory" else "Pin memory",
            tint = if (item.pinned) Color(pal.accent) else Color(pal.textMuted),
            onClick = onPin
        )
        MemoryIconButton(
            icon = DarlexIcons.Pen,
            desc = "Edit memory",
            tint = Color(pal.textMuted),
            onClick = onEdit
        )
        MemoryIconButton(
            icon = DarlexIcons.TrashMinimal,
            desc = "Delete memory",
            tint = Color(pal.danger),
            onClick = onDelete
        )
    }
}

@Composable
private fun MemorySummaryRow(summary: ChatMemorySummary, onDelete: () -> Unit) {
    val pal = LocalPal.current
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                summary.title,
                color = Color(pal.text),
                fontSize = fsp(13.2f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 2
            )
            val date = SolarMemory.dateLabel(summary.updatedAt)
            val meta = buildString {
                if (date.isNotBlank()) append(date)
                if (date.isNotBlank()) append(" · ")
                append(summary.messageCount.toString())
                append(if (summary.messageCount == 1) " message" else " messages")
            }
            Text(meta, color = Color(pal.textMuted), fontSize = fsp(10.8f))
            Spacer(Modifier.height(4.dp))
            Text(
                summary.summary,
                color = Color(pal.text),
                fontSize = fsp(12f),
                lineHeight = fsp(16.5f)
            )
            if (summary.keywords.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    summary.keywords.take(6).joinToString(" · "),
                    color = Color(pal.textMuted),
                    fontSize = fsp(10.4f)
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        MemoryIconButton(
            icon = DarlexIcons.TrashMinimal,
            desc = "Delete conversation summary",
            tint = Color(pal.danger),
            onClick = onDelete
        )
    }
}

@Composable
private fun MemoryCategoryPill(category: String) {
    val pal = LocalPal.current
    Text(
        MemoryCategory.normalize(category),
        color = Color(pal.accent),
        fontSize = fsp(10.6f),
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(Color(pal.accentSoft), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun MemoryIconButton(
    @DrawableRes icon: Int,
    desc: String,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .pressScale(0.88f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SolarIcon(icon, desc, modifier = Modifier.size(18.dp), tint = tint)
    }
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.darlex.workspace.ui

import androidx.annotation.DrawableRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.darlex.workspace.AiClient
import app.darlex.workspace.DarlexPalette
import app.darlex.workspace.DarlexPrompt
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.DataStore
import app.darlex.workspace.Theme
import app.darlex.workspace.Tools
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

// ============================================================================
// Shared building blocks — cohesive rounded card language (22dp, hairline
// borders, 16dp padding, crisp Solar icon leading badges)
// ============================================================================

@Composable
private fun ScreenScroll(
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit
) {
    // v3.3.3 — inside a full-screen Settings page the content scrolls underneath the floating
    // foggy header, so the top padding also clears the measured header + 28 dp fog band.
    val headerInset = LocalPageHeaderInset.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp + headerInset, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content
    )
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    FlatTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = placeholder,
        leadingIcon = DarlexIcons.Search,
        singleLine = true,
        textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
    )
}

@Composable
private fun SectionCard(
    title: String? = null,
    @DrawableRes icon: Int? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val pal = LocalPal.current
    Surface(
        modifier = Modifier.fillMaxWidth().staggeredAppear(0),
        shape = RoundedCornerShape(22.dp),
        color = Color(pal.bgElevated),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) {
                        SolarIconBadge(icon, size = 32.dp, iconSize = 16.dp, radius = 10.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(title, color = Color(pal.text), fontSize = fsp(14.5f), fontWeight = FontWeight.Bold)
                }
            }
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    desc: String? = null,
    @DrawableRes icon: Int? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    val pal = LocalPal.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        if (icon != null) {
            SolarIconBadge(icon, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color(pal.text), fontSize = fsp(13.5f), fontWeight = FontWeight.Medium)
            if (desc != null) Text(desc, color = Color(pal.textMuted), fontSize = fsp(11.3f), lineHeight = fsp(15f))
        }
        Spacer(Modifier.width(10.dp))
        FlatSwitch(checked = checked, onCheckedChange = onChange)
    }
}

// v2.3.5 — AutoToolInfoRow removed together with the "Built-in automatic tools" card;
// web search, calculator and RAG keep running silently in AiClient / Tools.

@Composable
private fun ChipsRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit
) {
    val pal = LocalPal.current
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for ((value, label) in options) {
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label, fontSize = fsp(12f)) },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(pal.accentSoft),
                    selectedLabelColor = Color(pal.accent),
                    containerColor = Color(pal.bgTertiary),
                    labelColor = Color(pal.text)
                ),
                elevation = FilterChipDefaults.filterChipElevation(
                    elevation = 0.dp, pressedElevation = 0.dp, focusedElevation = 0.dp,
                    hoveredElevation = 0.dp, draggedElevation = 0.dp, disabledElevation = 0.dp
                ),
                border = null
            )
        }
    }
}

@Composable
private fun DropdownRow(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    @DrawableRes icon: Int,
    onSelect: (String) -> Unit
) {
    val pal = LocalPal.current
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selected }?.second ?: selected
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Color(pal.textMuted), fontSize = fsp(11.5f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().pressScale(0.98f),
            shape = RoundedCornerShape(16.dp),
            color = Color(pal.bgTertiary),
            contentColor = Color(pal.text),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(selectedLabel, fontSize = fsp(13f), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                SolarIcon(DarlexIcons.ChevronDown, null, tint = Color(pal.textMuted), modifier = Modifier.size(18.dp))
            }
        }
    }
    if (expanded) {
        FlatModalSheet(onDismissRequest = { expanded = false }, title = label) {
            for ((value, text) in options) {
                FlatSheetRow(
                    icon = icon,
                    label = text,
                    selected = value == selected,
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: String,
    onChange: (Float) -> Unit
) {
    val pal = LocalPal.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color(pal.text), fontSize = fsp(13.2f), modifier = Modifier.weight(1f))
            Text(valueLabel, color = Color(pal.accent), fontSize = fsp(12.5f), fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Color(pal.accent),
                activeTrackColor = Color(pal.accent),
                inactiveTrackColor = Color(pal.bgTertiary)
            )
        )
    }
}

@Composable
private fun StatTile(number: String, label: String, modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = Color(pal.bgElevated),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
            Text(number, color = Color(pal.accent), fontSize = fsp(21f), fontWeight = FontWeight.Bold, maxLines = 1)
            Text(label, color = Color(pal.textMuted), fontSize = fsp(11.2f), maxLines = 2)
        }
    }
}

// ============================================================================
// Saved Replies
// ============================================================================

@Composable
fun SavedScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf("") }
    val indexed = ui.store.savedReplies.withIndex().toList()
    val shown = indexed.filter { query.isBlank() || it.value.content.contains(query, ignoreCase = true) }

    ScreenScroll {
        SearchField(query, { query = it }, "Search saved replies")
        if (shown.isEmpty()) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SolarIconBadge(DarlexIcons.Bookmark, size = 34.dp, iconSize = 17.dp, radius = 11.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (ui.store.savedReplies.isEmpty()) "No saved replies yet. Tap “Save response” on any AI reply to keep it here."
                        else "No saved replies match your search.",
                        color = Color(pal.textMuted),
                        fontSize = fsp(13f),
                        lineHeight = fsp(19f)
                    )
                }
            }
        }
        for ((idx, reply) in shown) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SolarIconBadge(DarlexIcons.Bookmark, size = 28.dp, iconSize = 14.dp, radius = 9.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(Tools.msToDate(reply.ts), color = Color(pal.textMuted), fontSize = fsp(11f), modifier = Modifier.weight(1f))
                }
                Text(
                    reply.content,
                    color = Color(pal.text),
                    fontSize = fsp(13.5f),
                    lineHeight = fsp(20f),
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = {
                        clipboard.setText(AnnotatedString(reply.content))
                        // v2.4.7 — silent copy.
                    }, modifier = Modifier.size(34.dp)) {
                        SolarIcon(DarlexIcons.Copy, "Copy saved reply", tint = Color(pal.textMuted), modifier = Modifier.size(17.dp))
                    }
                    IconButton(onClick = { vm.deleteSavedReply(idx) }, modifier = Modifier.size(34.dp)) {
                        SolarIcon(DarlexIcons.Trash, "Delete saved reply", tint = Color(pal.textMuted), modifier = Modifier.size(17.dp))
                    }
                }
            }
        }
    }
}

// ============================================================================
// Prompt Library
// ============================================================================

@Composable
fun PromptsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    var query by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newText by remember { mutableStateOf("") }

    val defaults = DataStore.defaultPrompts.filter {
        query.isBlank() || it.title.contains(query, true) || it.text.contains(query, true)
    }
    val custom = ui.store.customPrompts.withIndex().filter {
        query.isBlank() || it.value.title.contains(query, true) || it.value.text.contains(query, true)
    }

    ScreenScroll {
        SearchField(query, { query = it }, "Search prompts")
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            SolarIconBadge(DarlexIcons.Notes, size = 26.dp, iconSize = 13.dp, radius = 8.dp)
            Spacer(Modifier.width(8.dp))
            Text("Default prompts", color = Color(pal.text), fontSize = fsp(14f), fontWeight = FontWeight.Bold)
        }
        for (p in defaults) PromptCard(p, onUse = {
            vm.setDraft(p.text)
            vm.setPage("chat")
        })
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            SolarIconBadge(DarlexIcons.Notes, size = 26.dp, iconSize = 13.dp, radius = 8.dp)
            Spacer(Modifier.width(8.dp))
            Text("Custom prompts", color = Color(pal.text), fontSize = fsp(14f), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            FilledTonalButton(onClick = { showAdd = true }, shape = RoundedCornerShape(14.dp)) {
                SolarIcon(DarlexIcons.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add", fontSize = fsp(12.5f))
            }
        }
        if (custom.isEmpty()) {
            SectionCard {
                Text(
                    if (ui.store.customPrompts.isEmpty()) "No custom prompts yet." else "No custom prompts match.",
                    color = Color(pal.textMuted),
                    fontSize = fsp(13f)
                )
            }
        }
        for ((idx, p) in custom) {
            PromptCard(p, onUse = {
                vm.setDraft(p.text)
                vm.setPage("chat")
            }, onDelete = { vm.deletePrompt(idx) })
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("New prompt") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlatTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        placeholder = "Title",
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlatTextField(
                        value = newText,
                        onValueChange = { newText = it },
                        placeholder = "Prompt text",
                        singleLine = false,
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.savePrompt(newTitle, newText)
                    newTitle = ""
                    newText = ""
                    showAdd = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PromptCard(p: DarlexPrompt, onUse: () -> Unit, onDelete: (() -> Unit)? = null) {
    val pal = LocalPal.current
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SolarIconBadge(DarlexIcons.Prompts, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
            Spacer(Modifier.width(9.dp))
            Text(p.title, color = Color(pal.text), fontSize = fsp(14f), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                p.cat,
                color = Color(pal.accent),
                fontSize = fsp(10.8f),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .background(Color(pal.accentSoft), RoundedCornerShape(50))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        Text(p.text, color = Color(pal.textMuted), fontSize = fsp(13f), lineHeight = fsp(19f))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            if (onDelete != null) {
                TextButton(onClick = onDelete) { Text("Delete", color = Color(pal.danger), fontSize = fsp(12.5f)) }
            }
            TextButton(onClick = onUse) { Text("Use", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f)) }
        }
    }
}

// ============================================================================
// Global Search
// ============================================================================

private data class SearchHit(val chatId: String, val chatTitle: String, val text: String, val isTitle: Boolean)

private fun highlightOccurrences(text: String, query: String, pal: DarlexPalette): AnnotatedString {
    return buildAnnotatedString {
        if (query.isEmpty()) {
            append(text)
            return@buildAnnotatedString
        }
        val lower = text.lowercase(Locale.ROOT)
        val q = query.lowercase(Locale.ROOT)
        var start = 0
        while (true) {
            val idx = lower.indexOf(q, start)
            if (idx < 0) {
                append(text.substring(start))
                break
            }
            if (idx > start) append(text.substring(start, idx))
            withStyle(SpanStyle(color = Color(pal.accent), fontWeight = FontWeight.Bold, background = Color(pal.accentSoft))) {
                append(text.substring(idx, idx + query.length))
            }
            start = idx + query.length
        }
    }
}

@Composable
fun SearchScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val hits = remember(q, ui.store.chats) {
        if (q.isEmpty()) emptyList()
        else {
            val out = ArrayList<SearchHit>()
            loop@ for (c in ui.store.chats) {
                if (c.title.contains(q, true)) {
                    out.add(SearchHit(c.id, c.title, c.title, true))
                }
                for (m in c.messages) {
                    if (m.content.contains(q, true)) {
                        val before = Tools.snippetBefore(m.content, q, 36)
                        val match = Tools.snippetMatch(m.content, q)
                        val after = Tools.snippetAfter(m.content, q, 64)
                        out.add(SearchHit(c.id, c.title, before + match + after, false))
                        if (out.size >= 50) break@loop
                    }
                }
            }
            out
        }
    }

    ScreenScroll {
        SearchField(query, { query = it }, "Search titles and messages")
        if (q.isEmpty()) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SolarIconBadge(DarlexIcons.Search, size = 34.dp, iconSize = 17.dp, radius = 11.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Type something to search across all chats and messages.", color = Color(pal.textMuted), fontSize = fsp(13f), lineHeight = fsp(19f))
                }
            }
        } else if (hits.isEmpty()) {
            SectionCard {
                // v3.1.0 — search with no results: Solar thinking pose.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SolarPoseImage(pose = SolarPose.THINK, size = 62.dp, contentDescription = "Solar thinking")
                    Spacer(Modifier.width(10.dp))
                    SolarIconBadge(DarlexIcons.Info, size = 34.dp, iconSize = 17.dp, radius = 11.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("No results for “$q”.", color = Color(pal.textMuted), fontSize = fsp(13f))
                }
            }
        } else {
            Text("${hits.size} result${if (hits.size == 1) "" else "s"}", color = Color(pal.textMuted), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 4.dp))
            for (hit in hits) {
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable { vm.selectChat(hit.chatId) },
                    shape = RoundedCornerShape(20.dp),
                    color = Color(pal.bgElevated),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp
                ) {
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(14.dp)) {
                        SolarIconBadge(DarlexIcons.Chat, size = 28.dp, iconSize = 14.dp, radius = 9.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                hit.chatTitle,
                                color = Color(pal.text),
                                fontSize = fsp(12.5f),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                highlightOccurrences(hit.text, q, pal),
                                color = Color(pal.textMuted),
                                fontSize = fsp(13f),
                                lineHeight = fsp(19f),
                                modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// Statistics
// ============================================================================

@Composable
fun StatsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val store = ui.store
    val allMsgs = remember(store.chats) { store.chats.flatMap { it.messages } }
    val tokens = remember(store.chats) { allMsgs.sumOf { Tools.approxTokens(it.content) + Tools.approxTokens(it.shown ?: "") } }
    val storage = remember(store) { DataStore.storageBytes(store) }
    val topChats = remember(store.chats) { store.chats.sortedByDescending { it.messages.size }.take(5) }

    ScreenScroll {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile("${store.chats.size}", "Chats", Modifier.weight(1f))
            StatTile("${allMsgs.size}", "Messages", Modifier.weight(1f))
            StatTile("${store.savedReplies.size}", "Saved replies", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile("${store.customPrompts.size}", "Custom prompts", Modifier.weight(1f))
            StatTile(Tools.formatBytes(storage), "Storage used", Modifier.weight(1f))
            StatTile("~$tokens", "Est. tokens", Modifier.weight(1f))
        }
        SectionCard(title = "Top chats", icon = DarlexIcons.Chat) {
            if (topChats.isEmpty()) {
                Text("No chats yet.", color = Color(pal.textMuted), fontSize = fsp(13f))
            }
            for (c in topChats) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(c.title, color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Tools.msToDate(c.updatedAt), color = Color(pal.textMuted), fontSize = fsp(11f))
                    }
                    Text("${c.messages.size} msgs", color = Color(pal.accent), fontSize = fsp(12f), fontWeight = FontWeight.Bold)
                }
            }
        }
        SectionCard(title = "Details", icon = DarlexIcons.Info) {
            Text("User messages: ${allMsgs.count { it.role == "user" }}", color = Color(pal.textMuted), fontSize = fsp(12.8f))
            Text("AI messages: ${allMsgs.count { it.role == "ai" }}", color = Color(pal.textMuted), fontSize = fsp(12.8f))
            Text("Pinned messages: ${allMsgs.count { it.pinned }}", color = Color(pal.textMuted), fontSize = fsp(12.8f))
            Text("Approximate tokens are estimated from text length (≈ 4 chars per token).", color = Color(pal.textMuted), fontSize = fsp(11.3f))
        }
    }
}

// ============================================================================
// Tools & AI Backend tester
// ============================================================================

@Composable
fun ToolsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val settings = ui.store.settings
    val summary = remember(settings.aiProvider, settings.aiModel, settings.aiApiKey) { AiClient.providerSummary(settings) }
    val chain = remember(settings.aiProvider, settings.aiModel, settings.aiApiKey) { AiClient.buildChain(settings) }
    var calcIn by remember { mutableStateOf("") }
    val calcOut = remember(calcIn) {
        if (calcIn.isBlank()) ""
        else try { "= ${Tools.safeCalc(calcIn)}" } catch (_: Exception) { "Invalid expression" }
    }
    var webIn by remember { mutableStateOf("") }

    ScreenScroll {
        SectionCard(title = "AI backend", icon = DarlexIcons.Bolt) {
            Text("Primary", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold)
            Text(summary[0], color = Color(pal.accent), fontSize = fsp(15f), fontWeight = FontWeight.Bold)
            if (summary[1].isNotBlank()) {
                Text("Fallbacks", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                Text(summary[1], color = Color(pal.text), fontSize = fsp(12.8f))
            }
            Text(
                "Free keyless chain (no API key required): Kilo AI Gateway → OVHcloud AI Endpoints → Pollinations. Add an optional key in Settings to try your own provider first.",
                color = Color(pal.textMuted),
                fontSize = fsp(11.6f),
                lineHeight = fsp(16f)
            )
            Text("Model", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            ChipsRow(
                options = listOf("fast" to "Fast", "balanced" to "Balanced", "smart" to "Smart"),
                selected = settings.aiModel,
                onSelect = { vm.updateSettings { s -> s.copy(aiModel = it) } }
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                FilledTonalButton(
                    onClick = { vm.runConnectionTest() },
                    enabled = !ui.testing,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (ui.testing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(pal.accent))
                        Spacer(Modifier.width(8.dp))
                        Text("Testing…", fontSize = fsp(13f))
                    } else {
                        SolarIcon(DarlexIcons.Play, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test connection", fontSize = fsp(13f))
                    }
                }
            }
            ui.testResult?.let { result ->
                val ok = result.startsWith("Connected")
                Text(
                    result,
                    color = if (ok) Color(pal.success) else Color(pal.danger),
                    fontSize = fsp(12.3f),
                    lineHeight = fsp(17f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(pal.bgTertiary), RoundedCornerShape(14.dp))
                        .padding(10.dp)
                )
            }
        }

        SectionCard(title = "Provider chain", icon = DarlexIcons.Link) {
            chain.forEachIndexed { idx, p ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Box(
                        modifier = Modifier.size(22.dp).background(if (idx == 0) Color(pal.accent) else Color(pal.bgTertiary), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${idx + 1}", color = if (idx == 0) Color(pal.onAccent) else Color(pal.textMuted), fontSize = fsp(10.5f), fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.label, color = Color(pal.text), fontSize = fsp(12.8f), fontWeight = FontWeight.SemiBold)
                        Text(p.model, color = Color(pal.textMuted), fontSize = fsp(10.8f), fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // v2.3.5 — the "Built-in automatic tools" info card is gone; web search,
        // calculator and RAG still run silently and automatically. Only the live
        // try-it boxes and the two context toggles remain.
        SectionCard(title = "Try the tools", icon = DarlexIcons.Tools) {
            ToggleRow("Current time", "Tells the AI the device's current date/time when asked", icon = DarlexIcons.Clock, checked = settings.toolTime) { vm.toggleBool("toolTime") }
            ToggleRow("Show retrieved chunks", "Show a notice when RAG chunks are injected", icon = DarlexIcons.Eye, checked = settings.ragShowChunks) { vm.toggleBool("ragShowChunks") }
            Text("Try the calculator", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            FlatTextField(
                value = calcIn,
                onValueChange = { calcIn = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "e.g. 12*(3+4)",
                leadingIcon = DarlexIcons.Calculator,
                singleLine = true,
                textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
            )
            if (calcOut.isNotEmpty()) {
                Text(calcOut, color = Color(pal.accent), fontSize = fsp(14f), fontWeight = FontWeight.Bold)
            }
            Text("Try web search", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                FlatTextField(
                    value = webIn,
                    onValueChange = { webIn = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "e.g. latest Android version",
                    leadingIcon = DarlexIcons.Globe,
                    singleLine = true,
                    textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
                )
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = { vm.runWebSearchTest(webIn) },
                    enabled = webIn.isNotBlank() && !ui.webTesting,
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (ui.webTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(pal.accent))
                    } else {
                        Text("Search", fontSize = fsp(13f))
                    }
                }
            }
            ui.webTestResult?.let { result ->
                Text(
                    result,
                    color = Color(pal.text),
                    fontSize = fsp(12f),
                    lineHeight = fsp(17f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(pal.bgTertiary), RoundedCornerShape(14.dp))
                        .padding(10.dp)
                )
            }
        }

        SectionCard(title = "Advanced generation", icon = DarlexIcons.Sliders) {
            SliderRow(
                label = "Temperature",
                value = settings.temperature,
                range = 0f..2f,
                steps = 19,
                valueLabel = String.format(Locale.US, "%.1f", settings.temperature)
            ) { v -> vm.updateSettings { it.copy(temperature = Math.round(v * 10f) / 10f) } }
            SliderRow(
                label = "Top-p",
                value = settings.topP,
                range = 0.1f..1f,
                steps = 8,
                valueLabel = String.format(Locale.US, "%.2f", settings.topP)
            ) { v -> vm.updateSettings { it.copy(topP = Math.round(v * 100f) / 100f) } }
            SliderRow(
                label = "Memory (messages sent as context)",
                value = settings.memory.toFloat(),
                range = 1f..50f,
                steps = 48,
                valueLabel = "${settings.memory}"
            ) { v -> vm.updateSettings { it.copy(memory = v.toInt().coerceIn(1, 100)) } }
            Text("Max tokens (0 = provider default)", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold)
            FlatTextField(
                value = if (settings.maxTokens == 0) "" else settings.maxTokens.toString(),
                onValueChange = { txt ->
                    val n = txt.filter { it.isDigit() }.take(6).toIntOrNull() ?: 0
                    vm.updateSettings { it.copy(maxTokens = n) }
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "0",
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
            )
            Text("Response style", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold)
            ChipsRow(
                options = listOf("normal" to "Normal", "short" to "Short", "detailed" to "Detailed", "casual" to "Casual", "technical" to "Technical"),
                selected = settings.style,
                onSelect = { vm.updateSettings { s -> s.copy(style = it) } }
            )
            Text("Response format", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold)
            ChipsRow(
                options = listOf("auto" to "Auto", "markdown" to "Markdown", "plain" to "Plain", "bullets" to "Bullets", "stepbystep" to "Steps"),
                selected = settings.format,
                onSelect = { vm.updateSettings { s -> s.copy(format = it) } }
            )
        }
    }
}

// ============================================================================
// Settings
// ============================================================================

private val LANGUAGES = listOf(
    "en" to "English (default)", "fa" to "Persian", "ar" to "Arabic", "es" to "Spanish",
    "fr" to "French", "de" to "German", "tr" to "Turkish", "ru" to "Russian",
    "zh" to "Chinese", "ja" to "Japanese", "ko" to "Korean", "hi" to "Hindi",
    "pt" to "Portuguese", "it" to "Italian", "nl" to "Dutch"
)

private val PROVIDERS = listOf(
    "free" to "Free keyless (no API key)", "groq" to "Groq (your key)",
    "openrouter" to "OpenRouter (your key)", "gemini" to "Gemini (your key)"
)

@Composable
fun SettingsScreen(vm: DarlexViewModel, ui: DarlexUiState, voice: VoiceController, scrollState: ScrollState = rememberScrollState()) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val settings = ui.store.settings
    val haptic = LocalHapticFeedback.current
    var hexInput by remember(settings.accent) { mutableStateOf(settings.accent) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val backupExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = FileIo.writeText(ctx, uri, vm.backupJsonString())
            // v2.4.7 — silent on success; only a failed export reports.
            if (!ok) vm.notify("Couldn't export the file.", "error")
        }
    }
    val backupImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = FileIo.readTextUnlimited(ctx, uri)
                if (text == null) vm.notify("That file is too large to import.", "error")
                else vm.importBackup(text)
            } catch (_: Exception) {
                vm.notify("Couldn't read that file.", "error")
            }
        }
    }
    val chatsMdExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) {
            val ok = FileIo.writeText(ctx, uri, vm.allChatsMarkdown())
            if (!ok) vm.notify("Couldn't export the file.", "error")
        }
    }
    val settingsJsonExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = FileIo.writeText(ctx, uri, vm.settingsJsonString())
            if (!ok) vm.notify("Couldn't export the file.", "error")
        }
    }
    val csvExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            val ok = FileIo.writeText(ctx, uri, vm.chatsCsv())
            if (!ok) vm.notify("Couldn't export the file.", "error")
        }
    }

    // v2.9.7 — opening Settings checks the 4:00 AM daily quota window right away (silent).
    LaunchedEffect(Unit) { vm.refreshDailyQuota() }

    // v3.3.3 — Settings uses the caller-hoisted scroll state (DarlexRoot) so its exact scroll
    // offset survives opening any sub-page and coming back.
    ScreenScroll(scrollState = scrollState) {
        // ---- v2.9.7 — minimalist "Daily usage limit" card at the very top of Settings, right
        // above the first grouped card; shows used %, remaining % and the 4 AM reset. ----
        DailyUsageCard(
            quota = ui.store.dailyQuota,
            onRefresh = { vm.refreshDailyQuota() }
        )
        // (v3.1.0 — the account / profile card was removed together with the account system.)
        // ---- v2.9.0 — three grouped Settings cards (Connections & channels, App & security,
        // Data & support) matching Mohammed's screenshots: white grouped cards, hairline row
        // dividers, thin outline icons left, chevron right. Always visible (not gated). ----
        SettingsGroupCard(title = "Connections & channels") {
            SettingsMenuRow(DarlexIcons.Plug, "Connectors") { vm.setPage("connectors") }
            SettingsMenuRow(DarlexIcons.Hand, "Permissions") { vm.setPage("permissions") }
            SettingsMenuRow(DarlexIcons.ChatBubble, "Messaging channels") { vm.setPage("messaging_channels") }
            SettingsMenuRow(DarlexIcons.Devices, "Devices", last = true) { vm.setPage("devices") }
        }
        SettingsGroupCard(title = "App & security") {
            // v2.9.8 — on-device memory (Solar remembers conversations and details).
            SettingsMenuRow(DarlexIcons.Memory, "Memory") { vm.setPage("memory") }
            SettingsMenuRow(DarlexIcons.Bell, "Notifications") { vm.setPage("notifications") }
            SettingsMenuRow(DarlexIcons.Globe, "Browser") { vm.setPage("browser_settings") }
            SettingsMenuRow(DarlexIcons.VolumeLoud, "Voice") { vm.setPage("voice") }
            SettingsMenuRow(DarlexIcons.Phone, "Call assistant") { vm.setPage("call_assistant") }
            SettingsMenuRow(DarlexIcons.HouseLock, "App lock", last = true) { vm.setPage("app_lock") }
        }
        SettingsGroupCard(title = "Shopping & wallet") {
            SettingsMenuRow(DarlexIcons.Bag, "Shopping") { vm.setPage("shopping") }
            SettingsMenuRow(DarlexIcons.Wallet, "Wallet", last = true) { vm.setPage("wallet") }
        }
        SettingsGroupCard(title = "Data & support") {
            SettingsMenuRow(DarlexIcons.Padlock, "Data controls") { vm.setPage("data_controls") }
            SettingsMenuRow(DarlexIcons.Archive, "Archived chats") { vm.setPage("archived_chats") }
            SettingsMenuRow(DarlexIcons.Database, "Storage & data") { vm.setPage("storage_data") }
            SettingsMenuRow(DarlexIcons.Info, "Report an issue") { vm.setPage("report_issue") }
            SettingsMenuRow(DarlexIcons.Lifebuoy, "Help & support") { vm.setPage("help_support") }
            SettingsMenuRow(DarlexIcons.ShieldCheck, "Legal info", last = true) { vm.setPage("legal_info") }
        }

        // ---- Search, Saved Replies & Statistics (v2.4.2 — Saved Replies & Statistics moved here
        // from the History overlay and Quick actions menu; v2.4.3 — Search moved here too: one
        // flat borderless card with three rows; Back returns to Settings)
        // v2.6.1 — hidden unless advancedUnlocked is true (minimal Settings). ----
        if (settings.advancedUnlocked) {
        SectionCard(title = "Search, saved & stats", icon = DarlexIcons.Search) {
            SettingsLinkRow(
                icon = DarlexIcons.Search,
                title = "Search",
                subtitle = "Find messages across chats"
            ) { vm.setPage("search") }
            SettingsLinkRow(
                icon = DarlexIcons.Bookmark,
                title = "Saved Replies",
                subtitle = "${ui.store.savedReplies.size} saved"
            ) { vm.setPage("saved") }
            SettingsLinkRow(
                icon = DarlexIcons.Stats,
                title = "Statistics",
                subtitle = "Usage & chat stats"
            ) { vm.setPage("stats") }
        }
        }

        // ---- Themes ---- (v2.6.1 — hidden unless advancedUnlocked is true)
        if (settings.advancedUnlocked) {
        SectionCard(title = "Themes", icon = DarlexIcons.Palette) {
            DropdownRow(
                label = "Theme",
                options = Theme.themeIds.zip(Theme.themeNames),
                selected = settings.theme,
                icon = DarlexIcons.Palette
            ) { v -> vm.updateSettings { it.copy(theme = v) } }
            Text("Accent", color = Color(pal.textMuted), fontSize = fsp(11.3f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                for (hex in Theme.accentSwatches) {
                    val active = settings.accentCustom && settings.accent.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(Color(Theme.parseColor(hex) ?: 0xFF8B7BFF.toInt()), CircleShape)
                            .clickable {
                                hexInput = hex
                                vm.updateSettings { it.copy(accent = hex, accentCustom = true) }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (active) {
                            SolarIcon(DarlexIcons.Check, "Selected accent", tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FlatTextField(
                    value = hexInput,
                    onValueChange = { hexInput = it.take(9) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = "Custom hex (#rrggbb)",
                    textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13f), fontFamily = FontFamily.Monospace)
                )
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(
                    onClick = {
                        val h = hexInput.trim()
                        if (Theme.isValidHex(h)) vm.updateSettings { it.copy(accent = h, accentCustom = true) }
                        else vm.notify("Enter a color like #8b7bff.", "warn")
                    },
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Apply", fontSize = fsp(12.5f)) }
            }
            TextButton(onClick = {
                vm.updateSettings { it.copy(accentCustom = false) }
                // v2.4.7 — silent.
            }) { Text("Use theme accent", fontSize = fsp(12.5f)) }
        }
        }

        // ---- Appearance ---- (v2.6.1 — hidden unless advancedUnlocked is true)
        if (settings.advancedUnlocked) {
        SectionCard(title = "Appearance", icon = DarlexIcons.Sun) {
            DropdownRow(
                label = "Font size",
                options = listOf("xs" to "XS", "sm" to "S", "md" to "M", "lg" to "L", "xl" to "XL", "xxl" to "XXL"),
                selected = settings.fontSize,
                icon = DarlexIcons.Document
            ) { v -> vm.updateSettings { s -> s.copy(fontSize = v) } }
            DropdownRow(
                label = "Density",
                options = listOf("comfortable" to "Comfortable", "compact" to "Compact"),
                selected = settings.density,
                icon = DarlexIcons.Sliders
            ) { v -> vm.updateSettings { s -> s.copy(density = v) } }
            DropdownRow(
                label = "Corner radius",
                options = listOf("sharp" to "Sharp", "default" to "Default", "round" to "Round"),
                selected = settings.radius,
                icon = DarlexIcons.Tools
            ) { v -> vm.updateSettings { s -> s.copy(radius = v) } }
            ToggleRow("High contrast", "Stronger text and border contrast", checked = settings.highContrast) { vm.toggleBool("highContrast") }
            ToggleRow("Visual effects & animation", "Pulsing typing indicator and animated accents", checked = settings.effects) { vm.toggleBool("effects") }
        }
        }

        // ---- Language & AI provider (v2.3.5 — hidden until advancedUnlocked is true) ----
        if (settings.advancedUnlocked) {
        SectionCard(title = "Language & AI provider", icon = DarlexIcons.Globe) {
            DropdownRow(
                label = "AI response language",
                options = LANGUAGES,
                selected = settings.lang,
                icon = DarlexIcons.Globe
            ) { v -> vm.updateSettings { it.copy(lang = v) } }
            Text(
                "Sets the language the AI replies in. The interface is always English.",
                color = Color(pal.textMuted),
                fontSize = fsp(11.2f)
            )
            DropdownRow(
                label = "AI provider",
                options = PROVIDERS,
                selected = settings.aiProvider,
                icon = DarlexIcons.Bolt
            ) { v -> vm.updateSettings { it.copy(aiProvider = v) } }
            if (settings.aiProvider != "free") {
                FlatTextField(
                    value = settings.aiApiKey,
                    onValueChange = { key -> vm.updateSettings { it.copy(aiApiKey = key) } },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "API key",
                    leadingIcon = DarlexIcons.Lock,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
                )
                Text(
                    "Your key is stored only on this device and is never included in backups or exports.",
                    color = Color(pal.textMuted),
                    fontSize = fsp(11.2f)
                )
            }
            DropdownRow(
                label = "Response format",
                options = listOf("auto" to "Auto", "markdown" to "Markdown", "plain" to "Plain", "bullets" to "Bullets", "stepbystep" to "Steps"),
                selected = settings.format,
                icon = DarlexIcons.Notes
            ) { v -> vm.updateSettings { s -> s.copy(format = v) } }
        }
        }

        // ---- Behavior ---- (v2.6.1 — hidden unless advancedUnlocked is true)
        if (settings.advancedUnlocked) {
        SectionCard(title = "Behavior", icon = DarlexIcons.Tools) {
            ToggleRow("Task sounds", "Soft sound cues for buttons and tasks. Off by default.", checked = settings.taskSoundsEnabled) { vm.toggleBool("taskSounds") }
            ToggleRow("Auto-speak replies", "Read new AI replies aloud", checked = settings.autoSpeak) { vm.toggleBool("autoSpeak") }
            ToggleRow("Enter to send", "Enter sends; Shift+Enter adds a new line", checked = settings.enterToSend) { vm.toggleBool("enterToSend") }
            ToggleRow("Timestamps", "Show message times", checked = settings.timestamps) { vm.toggleBool("timestamps") }
            ToggleRow("Markdown tables", "Render pipe tables as tables", checked = settings.markdownTables) { vm.toggleBool("markdownTables") }
            ToggleRow("Auto-scroll", "Follow new messages while streaming", checked = settings.autoScroll) { vm.toggleBool("autoScroll") }
            ToggleRow("Show token estimate", "Show an approximate token count under the composer", checked = settings.showTokenEstimate) { vm.toggleBool("showTokenEstimate") }
            ToggleRow("Save history", "Store chats on this device (turning off starts a temporary chat)", checked = settings.saveHistory) { vm.toggleBool("saveHistory") }
            ToggleRow("Show avatars", "Show the sparkle icon beside AI replies", checked = settings.showAvatars) { vm.toggleBool("showAvatars") }
            ToggleRow("Collapse long code blocks", "Start code blocks with more than 14 lines collapsed", checked = settings.collapseCode) { vm.toggleBool("collapseCode") }
            ToggleRow("Ctrl+Enter to send", "Use Ctrl/Cmd+Enter instead of Enter", checked = settings.sendOnCtrlEnter) { vm.toggleBool("sendOnCtrlEnter") }
            ToggleRow("Confirm before delete", "Ask before deleting chats", checked = settings.confirmDelete) { vm.toggleBool("confirmDelete") }
        }
        }

        // ---- Custom system prompt (v2.3.5 — hidden until advancedUnlocked is true) ----
        if (settings.advancedUnlocked) {
        SectionCard(title = "Custom system prompt", icon = DarlexIcons.Pen) {
            FlatTextField(
                value = settings.systemPrompt,
                onValueChange = { sp -> vm.updateSettings { it.copy(systemPrompt = sp) } },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "Extra instructions for every AI reply…",
                singleLine = false,
                minLines = 3,
                textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
            )
        }
        }

        // ---- Data (v2.9.1 — standalone Data management card hidden unless advancedUnlocked;
        // the 80-second Export Settings hold stays in Data controls and Storage & data) ----
        if (settings.advancedUnlocked) {
        SectionCard(title = "Data management", icon = DarlexIcons.Folder) {
            DataActionRow(DarlexIcons.Download, "Export Backup (.json)", "Chats, prompts, saved replies and settings — API key excluded") {
                try { backupExport.launch("solar-backup.json") } catch (_: Exception) { vm.notify("Couldn't open the save dialog.", "error") }
            }
            DataActionRow(DarlexIcons.Upload, "Import Backup", "Restore from a Solar backup (web or app export)") {
                try { backupImport.launch(arrayOf("application/json", "text/*")) } catch (_: Exception) { vm.notify("Couldn't open the file picker.", "error") }
            }
            DataActionRow(DarlexIcons.Download, "Export All Chats (.md)", "Every conversation as Markdown") {
                try { chatsMdExport.launch("solar-chats.md") } catch (_: Exception) { vm.notify("Couldn't open the save dialog.", "error") }
            }
            // v2.3.5 — a short tap exports settings as before; a continuous
            // 80-second hold silently toggles the hidden settings (no hints shown).
            DataActionRow(
                DarlexIcons.Download,
                "Export Settings (.json)",
                "Preferences only — API key excluded",
                holdMs = 80_000L,
                onHold = {
                    try { haptic.performHapticFeedback(HapticFeedbackType.LongPress) } catch (_: Exception) {}
                    vm.toggleAdvancedUnlocked()
                }
            ) {
                try { settingsJsonExport.launch("solar-settings.json") } catch (_: Exception) { vm.notify("Couldn't open the save dialog.", "error") }
            }
            DataActionRow(DarlexIcons.Download, "Export Chats (.csv)", "Spreadsheet-friendly chat export") {
                try { csvExport.launch("solar-chats.csv") } catch (_: Exception) { vm.notify("Couldn't open the save dialog.", "error") }
            }
            DataActionRow(DarlexIcons.Trash, "Clear All Chats", "Delete all conversations from this device", danger = true) {
                confirmClear = true
            }
            DataActionRow(DarlexIcons.Refresh, "Reset Settings", "Restore all settings to defaults", danger = true) {
                confirmReset = true
            }
        }
        }

        // ---- Privacy ---- (v2.6.1 — hidden unless advancedUnlocked is true)
        if (settings.advancedUnlocked) {
        SectionCard(title = "Privacy & security", icon = DarlexIcons.ShieldLock) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SolarIconBadge(DarlexIcons.ShieldCheck, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Everything stays on this device: chats, saved replies and prompts are stored locally in a private app folder, and API keys are excluded from every backup and export.",
                    color = Color(pal.textMuted),
                    fontSize = fsp(11.8f),
                    lineHeight = fsp(16.5f)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SolarIconBadge(DarlexIcons.Lock, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Free keyless mode needs no account or sign-in, and links open in Solar's own Internal In-App Browser instead of leaving the app.",
                    color = Color(pal.textMuted),
                    fontSize = fsp(11.8f),
                    lineHeight = fsp(16.5f)
                )
            }
        }
        }

        // ---- About ---- (v2.6.1 — hidden unless advancedUnlocked is true)
        if (settings.advancedUnlocked) {
        SectionCard(title = "About Solar", icon = DarlexIcons.Info) {
            Text(
                "Version 3.4.7 · Kotlin + Jetpack Compose · Material 3 · Solar icons",
                color = Color(pal.text),
                fontSize = fsp(13f),
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Solar is a free AI workspace with no API keys and no cloud sync. Chats, prompts and saved replies are stored only on this device. Answers stream with automatic failover; an optional key can be added above. Free tiers are rate-limited and may change without notice. The interface works offline; AI replies and web search need internet.",
                color = Color(pal.textMuted),
                fontSize = fsp(12f),
                lineHeight = fsp(17f)
            )
            Text(
                "Native Compose UI with the 4-tab bottom bar (Chat · News · Ideas · Tasks), Internal In-App Browser, invisible background page reader, Google + Yahoo WebView search, multi-source live news, on-the-go one-tap ideas and a local task manager · Solar character poses across welcome & quiet states · clean answer cards with a Sources sheet and real source favicons · intelligent live weather system with an interactive °C/°F, Temperature/Precipitation/Wind 24-hour and 7-day Weather Card · every modal sheet is a floating detached 4-corner-rounded card with a thin centered grabber (3.4.2) · Solar widgets (4×1 Quick Bar, 4×2 Daily usage) and launcher shortcuts with genuine Solar pack icons · pure text-only white welcome · device connection (calls, messages, call log, calendar, alarms) · connectors, permissions, messaging channels, notifications, browser, voice, incoming call assistant, on-device memory, multi-engine image recognition (on-device OCR · labels · objects · barcodes · faces + cloud vision cascade), deep multi-format file intelligence, autonomous AI browser engine, task sounds, daily usage limit, app lock, devices, shopping, wallet, archived chats, storage & data, data controls, help and legal · Solar icon pack by 480 Design (via Iconify) · build 84 (3.4.7)",
                color = Color(pal.textMuted),
                fontSize = fsp(11.2f),
                lineHeight = fsp(15f)
            )
        }
        }
        Spacer(Modifier.height(20.dp))
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Reset settings?") },
            text = { Text("All preferences return to their defaults. Chats and saved replies are kept.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    vm.resetSettings()
                }) { Text("Reset", color = Color(pal.danger)) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } }
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Clear all chats?") },
            text = { Text("All ${ui.store.chats.size} conversations will be deleted from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearAllChats()
                }) { Text("Clear all", color = Color(pal.danger)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsLinkRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .staggeredAppear(0)
            .pressScale(0.98f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(pal.bgTertiary), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        SolarIconBadge(
            icon,
            size = 30.dp,
            iconSize = 15.dp,
            radius = 9.dp,
            tint = Color(pal.accent),
            container = Color(pal.accentSoft)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color(pal.text), fontSize = fsp(13f), fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color(pal.textMuted), fontSize = fsp(10.8f), lineHeight = fsp(14f))
        }
        Spacer(Modifier.width(8.dp))
        // Trailing Solar arrow chevron — points right in LTR, left in RTL.
        SolarIcon(
            DarlexIcons.ArrowLeft,
            null,
            modifier = Modifier.size(16.dp).rotate(if (rtl) 0f else 180f),
            tint = Color(pal.textMuted)
        )
    }
}

@Composable
private fun DataActionRow(
    @DrawableRes icon: Int,
    title: String,
    desc: String,
    danger: Boolean = false,
    holdMs: Long = 0L,
    onHold: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val latestOnHold by rememberUpdatedState(onHold)
    val gestureModifier = if (onHold != null && holdMs > 0L) {
        Modifier.pointerInput(holdMs) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var cancelled = false
                // Returns null when holdMs elapses while the finger is still down;
                // true on a normal short tap; false when the gesture was cancelled (scroll).
                val done: Boolean? = withTimeoutOrNull(holdMs) {
                    var released = false
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) { cancelled = true; break }
                        val c = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                        if (c != null && (c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            cancelled = true
                            break
                        }
                        if (event.changes.none { it.pressed }) { released = true; break }
                    }
                    released
                }
                if (done == true && !cancelled) {
                    onClick()
                } else if (done == null && !cancelled) {
                    try { latestOnHold?.invoke() } catch (_: Exception) {}
                    // Swallow the remainder of the gesture so releasing doesn't export.
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            if (event.changes.none { it.pressed }) break
                        }
                    } catch (_: Exception) {}
                }
            }
        }
    } else Modifier.clickable { onClick() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(0.98f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(pal.bgTertiary), RoundedCornerShape(16.dp))
            .then(gestureModifier)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        SolarIconBadge(
            icon,
            size = 30.dp,
            iconSize = 15.dp,
            radius = 9.dp,
            tint = if (danger) Color(pal.danger) else Color(pal.accent),
            container = if (danger) Color(pal.danger).copy(alpha = 0.14f) else Color(pal.accentSoft)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = if (danger) Color(pal.danger) else Color(pal.text), fontSize = fsp(13f), fontWeight = FontWeight.SemiBold)
            Text(desc, color = Color(pal.textMuted), fontSize = fsp(10.8f), lineHeight = fsp(14f))
        }
    }
}

// ============================================================================
// v2.9.0 — grouped Settings cards (Mohammed's screenshots): one white rounded
// card per group, hairline dividers between rows, thin outline icon left,
// title, chevron right. No inner pill backgrounds, no shadows, no borders.
// ============================================================================

@Composable
private fun SettingsGroupCard(
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val pal = LocalPal.current
    Column(modifier = Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                title,
                color = Color(pal.textMuted),
                fontSize = fsp(11.8f),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp, bottom = 6.dp)
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth().staggeredAppear(0),
            shape = RoundedCornerShape(22.dp),
            color = Color(pal.bgElevated),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsMenuRow(
    @DrawableRes icon: Int,
    title: String,
    last: Boolean = false,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .pressScale(0.985f)
                .clickable(onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            SolarIcon(icon, null, modifier = Modifier.size(23.dp), tint = Color(pal.text))
            Spacer(Modifier.width(14.dp))
            Text(title, color = Color(pal.text), fontSize = fsp(15f), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            SolarIcon(
                DarlexIcons.ArrowLeft,
                null,
                modifier = Modifier.size(16.dp).rotate(if (rtl) 0f else 180f),
                tint = Color(pal.textMuted)
            )
        }
        if (!last) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(1.dp)
                    .background(Color(pal.border))
            )
        }
    }
}

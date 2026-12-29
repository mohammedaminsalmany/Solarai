@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel

private data class PaletteCommand(val label: String, val key: String, @DrawableRes val icon: Int, val action: () -> Unit)

@Composable
fun CommandPaletteDialog(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (_: Exception) {}
    }

    val unlocked = ui.store.settings.advancedUnlocked
    val commands = buildList {
        add(PaletteCommand("New chat", "Ctrl+K", DarlexIcons.ChatPlus) { vm.newChat() })
        add(PaletteCommand("Go to Chat", "", DarlexIcons.Chat) { vm.setPage("chat") })
        add(PaletteCommand("Open Saved Replies", "", DarlexIcons.Bookmark) { vm.setPage("saved") })
        // v2.3.5 — Prompt Library is hidden until advancedUnlocked is true.
        if (unlocked) add(PaletteCommand("Open Prompt Library", "", DarlexIcons.Prompts) { vm.setPage("prompts") })
        add(PaletteCommand("Open Search", "", DarlexIcons.Search) { vm.setPage("search") })
        add(PaletteCommand("Open Statistics", "", DarlexIcons.Stats) { vm.setPage("stats") })
        // v2.4.1 — the Tools page is hidden until advancedUnlocked is true; Shortcuts is gone.
        if (unlocked) add(PaletteCommand("Open Tools", "", DarlexIcons.Tools) { vm.setPage("tools") })
        add(PaletteCommand("Open Settings", "", DarlexIcons.Settings) { vm.setPage("settings") })
        // v2.6.1 — the theme is locked to the Android system default until advancedUnlocked is true.
        if (unlocked) add(PaletteCommand("Toggle light / dark theme", "", if (pal.isLight) DarlexIcons.Moon else DarlexIcons.Sun) { vm.toggleLightDark() })
        add(PaletteCommand("Toggle incognito mode", "", DarlexIcons.Ghost) { vm.toggleIncognito(); vm.setPage("chat") })
        add(PaletteCommand("Stop generation", "Esc", DarlexIcons.Stop) { vm.stopGeneration() })
        add(PaletteCommand("Clear current input", "", DarlexIcons.Close) { vm.setDraft(""); vm.clearAttachments() })
        add(PaletteCommand("Copy current chat as Markdown", "", DarlexIcons.Copy) {
            val md = vm.chatMarkdown()
            // v2.4.7 — silent copy; warn only when there is nothing to copy.
            if (md.isBlank()) vm.notify("No chat to copy yet.", "warn")
            else clipboard.setText(AnnotatedString(md))
        })
        add(PaletteCommand("Copy last AI reply", "", DarlexIcons.Copy) {
            val last = vm.messages(ui).lastOrNull { it.role == "ai" && it.content.isNotBlank() }
            if (last == null) vm.notify("No AI reply yet.", "warn")
            else clipboard.setText(AnnotatedString(last.content))
        })
        // v2.3.4 — web search, calculator and RAG are always on automatically,
        // so their toggle commands were removed from the palette.
        // v2.4.1 — the connection tester lives on the hidden Tools page, so its palette entry is gated too.
        if (unlocked) add(PaletteCommand("Test AI connection", "", DarlexIcons.Play) { vm.setPage("tools"); vm.runConnectionTest() })
    }
    val filtered = if (query.isBlank()) commands else commands.filter { it.label.contains(query, ignoreCase = true) }

    // Solar 3.4.2 — the command palette is a floating detached rounded modal sheet
    // (FlatFloatingSheet): same card, four-corner curve, thin grabber and scrim as every modal
    // sheet, lifted above the keyboard by imePadding.
    FlatFloatingSheet(
        onDismissRequest = { vm.showPalette(false) },
        scrollable = false,
        contentHorizontalPadding = 14.dp
    ) {
        FlatTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "Type a command…",
            leadingIcon = DarlexIcons.Bolt,
            singleLine = true,
            textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(14f)),
            fieldModifier = Modifier.focusRequester(focusRequester)
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
            if (filtered.isEmpty()) {
                item {
                    Text("No matching commands.", color = Color(pal.textMuted), fontSize = fsp(13f), modifier = Modifier.padding(12.dp))
                }
            }
            items(filtered, key = { it.label }) { cmd ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressScale(0.985f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            vm.showPalette(false)
                            try { cmd.action() } catch (_: Exception) {}
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                ) {
                    SolarIconBadge(cmd.icon, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(cmd.label, color = Color(pal.text), fontSize = fsp(13.5f), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    if (cmd.key.isNotEmpty()) {
                        Text(cmd.key, color = Color(pal.textMuted), fontSize = fsp(11f), fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { vm.showPalette(false) }) { Text("Close", fontSize = fsp(12.5f)) }
        }
    }
}

@Composable
fun OnboardingDialog(vm: DarlexViewModel) {
    val pal = LocalPal.current
    var step by remember { mutableStateOf(0) }
    val steps = listOf(
        "Welcome to Solar" to "A free AI workspace with no API key and no signup. Your chats, prompts and saved replies are stored only on this device.",
        "Chat, attach, speak" to "Ask anything in the composer. Attach text or code files for context, use voice input, and long-press any message or chat for more actions.",
        "Make it yours" to "Pick a theme (including System) and tune answer style and creativity in Settings. Tap the bolt icon anywhere for the command palette."
    )
    // Solar 3.4.2 — floating detached rounded modal sheet (FlatFloatingSheet), same shape as
    // every other modal sheet.
    FlatFloatingSheet(
        onDismissRequest = { vm.closeOnboarding() },
        scrollable = false,
        contentHorizontalPadding = 20.dp
    ) {
        DarlexBrandMark(size = 46.dp, iconSize = 23.dp, radius = 15.dp, still = true)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in steps.indices) {
                Box(
                    Modifier
                        .size(width = if (i == step) 20.dp else 8.dp, height = 8.dp)
                        .background(if (i == step) Color(pal.accent) else Color(pal.bgTertiary), RoundedCornerShape(50))
                )
            }
        }
        Text(
            steps[step].first,
            color = Color(pal.text),
            fontSize = fsp(18.5f),
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            steps[step].second,
            color = Color(pal.textMuted),
            fontSize = fsp(13.8f),
            lineHeight = fsp(20f),
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (step > 0) {
                TextButton(onClick = { step-- }) {
                    SolarIcon(DarlexIcons.ArrowLeft, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Back", fontSize = fsp(13f))
                }
            }
            TextButton(onClick = { vm.closeOnboarding() }) { Text("Skip", fontSize = fsp(13f)) }
            Spacer(Modifier.weight(1f))
            FilledTonalButton(
                onClick = {
                    if (step < steps.size - 1) step++
                    else vm.closeOnboarding()
                },
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (step == steps.size - 1) "Get started" else "Next", fontSize = fsp(13.5f), fontWeight = FontWeight.Bold)
            }
        }
    }
}

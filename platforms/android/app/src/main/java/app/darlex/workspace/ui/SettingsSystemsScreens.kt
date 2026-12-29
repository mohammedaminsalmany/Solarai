@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.darlex.workspace.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.darlex.workspace.ActionApproval
import app.darlex.workspace.AppLockCore
import app.darlex.workspace.AppLockStore
import app.darlex.workspace.BrowserPageReader
import app.darlex.workspace.BrowserPolicy
import app.darlex.workspace.BrowserSettings
import app.darlex.workspace.Connectors
import app.darlex.workspace.NaturalVoices
import app.darlex.workspace.ToggleGroups
import app.darlex.workspace.ToggleRegistry
import app.darlex.workspace.TaskSounds
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.DataControls
import app.darlex.workspace.FaqItem
import app.darlex.workspace.HelpContent
import app.darlex.workspace.IssueReport
import app.darlex.workspace.IssueReports
import app.darlex.workspace.LegalContent
import app.darlex.workspace.LegalSection
import app.darlex.workspace.MessagingSettings
import app.darlex.workspace.SolarInfo
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

// ============================================================================
// v2.9.0 — shared flat building blocks for the 11 Settings section sub-pages
// (white grouped cards, hairline dividers, thin Solar icons, zero toasts)
// ============================================================================

@Composable
internal fun SysScroll(content: @Composable ColumnScope.() -> Unit) {
    // v3.3.3 — inside a full-screen Settings sub-page the content scrolls underneath the
    // floating foggy header, so the top padding also clears the measured header + fog band.
    val headerInset = LocalPageHeaderInset.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp + headerInset, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content
    )
}

@Composable
internal fun SysCard(
    title: String? = null,
    subtitle: String? = null,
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (title != null) {
                // v2.9.3 — every Settings card header carries a Solar icon badge.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    if (icon != null) {
                        SolarIconBadge(icon, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(title, color = Color(pal.text), fontSize = fsp(14.5f), fontWeight = FontWeight.Bold)
                }
            }
            if (subtitle != null) {
                Text(subtitle, color = Color(pal.textMuted), fontSize = fsp(11.6f), lineHeight = fsp(16f))
            }
            content()
        }
    }
}

@Composable
internal fun SysDivider() {
    val pal = LocalPal.current
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color(pal.border)))
}

@Composable
internal fun SysToggle(
    title: String,
    desc: String? = null,
    checked: Boolean,
    @DrawableRes icon: Int? = null,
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
            if (desc != null) Text(desc, color = Color(pal.textMuted), fontSize = fsp(11.2f), lineHeight = fsp(15f))
        }
        Spacer(Modifier.width(10.dp))
        FlatSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun SysChips(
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
private fun SysSlider(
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
private fun SysDropdown(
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
                Text(selectedLabel, fontSize = fsp(13f), modifier = Modifier.weight(1f), maxLines = 1)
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
internal fun SysBadge(text: String, ok: Boolean) {
    val pal = LocalPal.current
    val color = if (ok) Color(pal.success) else Color(pal.textMuted)
    Text(
        text,
        color = color,
        fontSize = fsp(10.8f),
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(
                if (ok) Color(pal.success).copy(alpha = 0.14f) else Color(pal.bgTertiary),
                RoundedCornerShape(50)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
internal fun SysStat(number: String, label: String, modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    Surface(modifier = modifier, shape = RoundedCornerShape(16.dp), color = Color(pal.bgTertiary), shadowElevation = 0.dp, tonalElevation = 0.dp) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Text(number, color = Color(pal.accent), fontSize = fsp(18f), fontWeight = FontWeight.Bold, maxLines = 1)
            Text(label, color = Color(pal.textMuted), fontSize = fsp(10.8f), maxLines = 2)
        }
    }
}

@Composable
internal fun SysActionRow(
    @DrawableRes icon: Int,
    title: String,
    desc: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .staggeredAppear(0)
            .pressScale(0.985f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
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
        Column(Modifier.weight(1f)) {
            Text(title, color = if (danger) Color(pal.danger) else Color(pal.text), fontSize = fsp(13f), fontWeight = FontWeight.SemiBold)
            Text(desc, color = Color(pal.textMuted), fontSize = fsp(10.8f), lineHeight = fsp(14f))
        }
    }
}

/** Action row with the 80-second press-and-hold (same gesture as Settings → Data management). */
@Composable
internal fun SysHoldActionRow(
    @DrawableRes icon: Int,
    title: String,
    desc: String,
    holdMs: Long = 80_000L,
    onHold: () -> Unit,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val latestOnHold by rememberUpdatedState(onHold)
    val gestureModifier = Modifier.pointerInput(holdMs) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var cancelled = false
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
                try { latestOnHold() } catch (_: Exception) {}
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
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(gestureModifier)
            .padding(vertical = 6.dp)
    ) {
        SolarIconBadge(icon, size = 30.dp, iconSize = 15.dp, radius = 9.dp, tint = Color(pal.accent), container = Color(pal.accentSoft))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color(pal.text), fontSize = fsp(13f), fontWeight = FontWeight.SemiBold)
            Text(desc, color = Color(pal.textMuted), fontSize = fsp(10.8f), lineHeight = fsp(14f))
        }
    }
}

internal fun isGranted(ctx: Context, permission: String): Boolean = try {
    androidx.core.content.ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED
} catch (_: Throwable) {
    false
}

private fun connectorIcon(id: String): Int = when (id) {
    Connectors.CONTACTS -> DarlexIcons.Hand
    Connectors.PHONE -> DarlexIcons.Phone
    Connectors.SMS -> DarlexIcons.ChatBubble
    Connectors.CALENDAR -> DarlexIcons.Calendar
    Connectors.ALARMS -> DarlexIcons.Clock
    Connectors.APPS -> DarlexIcons.Bolt
    Connectors.WEB_SEARCH -> DarlexIcons.Globe
    Connectors.PAGE_READER -> DarlexIcons.Document
    else -> DarlexIcons.Plug
}

/** Solar icon shown beside every row of the Connectors registry (all from the Solar pack). */
private fun toggleIcon(id: String): Int = when (id) {
    ToggleRegistry.CONTACTS -> DarlexIcons.Hand
    ToggleRegistry.PHONE -> DarlexIcons.Phone
    ToggleRegistry.SMS, ToggleRegistry.MSG_SMS -> DarlexIcons.ChatBubble
    ToggleRegistry.CALENDAR -> DarlexIcons.Calendar
    ToggleRegistry.ALARMS, ToggleRegistry.TIMESTAMPS, ToggleRegistry.TOOL_TIME -> DarlexIcons.Clock
    ToggleRegistry.APPS -> DarlexIcons.Bolt
    ToggleRegistry.WEB_SEARCH -> DarlexIcons.Globe
    ToggleRegistry.PAGE_READER, ToggleRegistry.BROWSER_PAGE_READER, ToggleRegistry.RAG_CHUNKS -> DarlexIcons.Document
    ToggleRegistry.MSG_CALLS -> DarlexIcons.Phone
    ToggleRegistry.MSG_EMAIL -> DarlexIcons.Letter
    ToggleRegistry.BROWSER_AUTO_SEARCH -> DarlexIcons.Search
    ToggleRegistry.BROWSER_JS, ToggleRegistry.COLLAPSE_CODE -> DarlexIcons.Code
    ToggleRegistry.BROWSER_AGENT -> DarlexIcons.Globe
    ToggleRegistry.BROWSER_CONFIRM_SENSITIVE -> DarlexIcons.ShieldCheck
    ToggleRegistry.BROWSER_AUTO_DISMISS -> DarlexIcons.Close
    ToggleRegistry.VOICE_INPUT -> DarlexIcons.Microphone
    ToggleRegistry.VOICE_AUTO_SEND, ToggleRegistry.ENTER_TO_SEND -> DarlexIcons.ArrowUp
    ToggleRegistry.VOICE_AUTO_SPEAK -> DarlexIcons.VolumeLoud
    ToggleRegistry.TASK_SOUNDS -> DarlexIcons.Soundwave
    ToggleRegistry.CALL_ENABLED, ToggleRegistry.CALL_SCREEN_UNSAVED -> DarlexIcons.Phone
    ToggleRegistry.CALL_SAVE_TRANSCRIPT -> DarlexIcons.Notes
    ToggleRegistry.NOTIF_ENABLED, ToggleRegistry.NOTIF_REPLY_ALERTS -> DarlexIcons.Bell
    ToggleRegistry.NOTIF_ANON -> DarlexIcons.Ghost
    ToggleRegistry.APP_LOCK -> DarlexIcons.LockPassword
    ToggleRegistry.APP_LOCK_DEVICE -> DarlexIcons.ShieldCheck
    ToggleRegistry.SAVE_HISTORY -> DarlexIcons.Database
    ToggleRegistry.MEMORY_ENABLED -> DarlexIcons.Memory
    ToggleRegistry.MEMORY_AUTO_LEARN -> DarlexIcons.Notes
    ToggleRegistry.MARKDOWN_TABLES -> DarlexIcons.Notes
    ToggleRegistry.AUTO_SCROLL -> DarlexIcons.ChevronDown
    ToggleRegistry.TOKEN_ESTIMATE -> DarlexIcons.Calculator
    ToggleRegistry.SHOW_AVATARS -> DarlexIcons.Brand
    ToggleRegistry.CTRL_ENTER -> DarlexIcons.Keyboard
    ToggleRegistry.CONFIRM_DELETE -> DarlexIcons.Trash
    ToggleRegistry.HIGH_CONTRAST -> DarlexIcons.Sun
    ToggleRegistry.EFFECTS -> DarlexIcons.Bolt
    else -> connectorIcon(id)
}

private fun toggleGroupIcon(group: String): Int = when (group) {
    ToggleGroups.DEVICE -> DarlexIcons.Devices
    ToggleGroups.WEB -> DarlexIcons.Globe
    ToggleGroups.VOICE -> DarlexIcons.VolumeLoud
    ToggleGroups.NOTIFICATIONS -> DarlexIcons.Bell
    ToggleGroups.CALLS -> DarlexIcons.Phone
    ToggleGroups.PRIVACY -> DarlexIcons.ShieldLock
    else -> DarlexIcons.Tools
}

// ============================================================================
// 1. Connectors
// ============================================================================

@Composable
fun ConnectorsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val settings = ui.store.settings
    val lifecycleOwner = LocalLifecycleOwner.current
    var tick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val groups = ToggleRegistry.grouped(settings)
    SysScroll {
        SysCard(
            title = "All connectors & switches",
            subtitle = "Every on/off setting in Solar, grouped by category. Flip any switch here — the matching settings page updates immediately, and the other way around. A disabled connector is never run and Solar honestly says it is disabled.",
            icon = DarlexIcons.Plug
        ) {
            Text(
                ToggleRegistry.visible(settings).size.toString() + " switches · " + groups.size.toString() + " groups" +
                    (if (settings.advancedUnlocked) " · advanced unlocked" else ""),
                color = Color(pal.textMuted), fontSize = fsp(11.2f), fontWeight = FontWeight.SemiBold
            )
        }
        for ((group, rows) in groups) {
            SysCard(title = group, icon = toggleGroupIcon(group)) {
                for ((index, spec) in rows.withIndex()) {
                    val on = spec.get(settings)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        SolarIconBadge(toggleIcon(spec.id), size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(spec.title, color = Color(pal.text), fontSize = fsp(13.5f), fontWeight = FontWeight.SemiBold)
                            Text(spec.desc, color = Color(pal.textMuted), fontSize = fsp(11.2f), lineHeight = fsp(15f))
                            val isConnector = Connectors.IDS.contains(spec.id)
                            if (isConnector) {
                                val missing = remember(tick, settings.connectors) {
                                    Connectors.info(spec.id)?.permissions?.filter { !isGranted(ctx, it) }.orEmpty()
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                                    SysBadge(if (on) "On" else "Off", on)
                                    if (on && missing.isNotEmpty()) SysBadge("Permission needed", false)
                                    if (on && spec.id == Connectors.WEB_SEARCH && !settings.browser.autoSearch) SysBadge("Auto search off", false)
                                    if (on && spec.id == Connectors.PAGE_READER && !settings.browser.pageReaderEnabled) SysBadge("Reader off", false)
                                }
                            } else if (spec.id == ToggleRegistry.NOTIF_ENABLED && on && Build.VERSION.SDK_INT >= 33 &&
                                !isGranted(ctx, Manifest.permission.POST_NOTIFICATIONS)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                                    SysBadge("Permission needed", false)
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        FlatSwitch(checked = on, onCheckedChange = { v ->
                            vm.updateSettings { s -> ToggleRegistry.apply(s, spec.id, v) }
                        })
                    }
                    if (index < rows.size - 1) SysDivider()
                }
            }
        }
    }
}

// ============================================================================
// 2. Permissions
// ============================================================================

private data class PermRow(val permission: String, val title: String, val desc: String)

private val RUNTIME_PERMISSION_ROWS: List<PermRow> = listOf(
    PermRow(Manifest.permission.CAMERA, "Camera", "Solar's in-app camera for taking photos"),
    PermRow(Manifest.permission.RECORD_AUDIO, "Microphone", "Voice-to-text input in the composer"),
    PermRow(Manifest.permission.READ_CONTACTS, "Contacts", "Look up contacts for calls and messages"),
    PermRow(Manifest.permission.CALL_PHONE, "Phone — place calls", "Call a contact or number directly"),
    PermRow(Manifest.permission.SEND_SMS, "SMS", "Send text messages directly"),
    PermRow(Manifest.permission.READ_CALL_LOG, "Call log", "Show missed, incoming and recent calls"),
    PermRow(Manifest.permission.READ_PHONE_STATE, "Phone state", "Report a live incoming call"),
    PermRow(Manifest.permission.READ_CALENDAR, "Calendar — read", "Read your calendar events"),
    PermRow(Manifest.permission.WRITE_CALENDAR, "Calendar — add", "Add events to your calendar")
)

/** Solar pack icon for each runtime permission row. */
private fun permissionIcon(permission: String): Int = when (permission) {
    Manifest.permission.CAMERA -> DarlexIcons.Camera
    Manifest.permission.RECORD_AUDIO -> DarlexIcons.Microphone
    Manifest.permission.READ_CONTACTS -> DarlexIcons.Hand
    Manifest.permission.CALL_PHONE -> DarlexIcons.Phone
    Manifest.permission.SEND_SMS -> DarlexIcons.ChatBubble
    Manifest.permission.READ_CALL_LOG -> DarlexIcons.History
    Manifest.permission.READ_PHONE_STATE -> DarlexIcons.Phone
    Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR -> DarlexIcons.Calendar
    Manifest.permission.POST_NOTIFICATIONS -> DarlexIcons.Bell
    else -> DarlexIcons.ShieldCheck
}

@Composable
fun PermissionsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val settings = ui.store.settings
    val lifecycleOwner = LocalLifecycleOwner.current
    var tick by remember { mutableStateOf(0) }
    var pendingPermission by remember { mutableStateOf<String?>(null) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        tick++
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val rows = remember {
        if (Build.VERSION.SDK_INT >= 33) RUNTIME_PERMISSION_ROWS + PermRow(Manifest.permission.POST_NOTIFICATIONS, "Notifications", "Alerts when a reply finishes in the background")
        else RUNTIME_PERMISSION_ROWS
    }
    SysScroll {
        SysCard(
            title = "Runtime permissions",
            subtitle = "Live status of every permission Solar declares. Nothing is requested at launch — tap Allow and the system asks only for that one permission.",
            icon = DarlexIcons.ShieldLock
        ) {
            for ((index, item) in rows.withIndex()) {
                val allowed = remember(tick) { isGranted(ctx, item.permission) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    SolarIconBadge(permissionIcon(item.permission), size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                        Text(item.desc, color = Color(pal.textMuted), fontSize = fsp(11f), lineHeight = fsp(14.5f))
                        Spacer(Modifier.height(4.dp))
                        SysBadge(if (allowed) "Allowed" else "Not granted", allowed)
                    }
                    if (!allowed) {
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = {
                            pendingPermission = item.permission
                            try { permLauncher.launch(item.permission) } catch (_: Exception) {}
                        }) { Text("Allow", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f)) }
                    }
                }
                if (index < rows.size - 1) SysDivider()
            }
        }
        SysCard(title = "Action approval", subtitle = "Controls whether sensitive device actions — calls, SMS, calendar inserts and email drafts — run immediately or ask for confirmation in chat first.", icon = DarlexIcons.Hand) {
            SysChips(ActionApproval.OPTIONS, ActionApproval.normalized(settings.actionApproval)) { v ->
                vm.updateSettings { it.copy(actionApproval = ActionApproval.normalized(v)) }
            }
            Text(
                if (ActionApproval.normalized(settings.actionApproval) == ActionApproval.ASK)
                    "Sensitive actions ask for confirmation in chat. Reading calls, calendar and contacts, alarms, timers, battery/time, opening apps and the flashlight always run immediately."
                else "Sensitive actions run immediately when requested.",
                color = Color(pal.textMuted),
                fontSize = fsp(11.2f),
                lineHeight = fsp(15f)
            )
        }
        FilledTonalButton(
            onClick = {
                try {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                    ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {}
            },
            shape = RoundedCornerShape(14.dp)
        ) {
            SolarIcon(DarlexIcons.Settings, null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text("Open app settings", fontSize = fsp(12.8f))
        }
    }
}

// ============================================================================
// 3. Messaging channels
// ============================================================================

@Composable
fun MessagingChannelsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val settings = ui.store.settings
    val lifecycleOwner = LocalLifecycleOwner.current
    var tick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val smsAllowed = remember(tick) { isGranted(ctx, Manifest.permission.SEND_SMS) }
    val callAllowed = remember(tick) { isGranted(ctx, Manifest.permission.CALL_PHONE) }
    SysScroll {
        SysCard(title = "SMS (Text messages)", subtitle = "Solar can send a text message for you when you ask.", icon = DarlexIcons.ChatBubble) {
            SysToggle("SMS enabled", "Allow Solar to send text messages", checked = settings.messaging.smsEnabled, icon = DarlexIcons.ChatBubble) { v ->
                vm.updateSettings { it.copy(messaging = it.messaging.copy(smsEnabled = v)) }
            }
            Text("Delivery mode", color = Color(pal.textMuted), fontSize = fsp(11.5f), fontWeight = FontWeight.SemiBold)
            SysChips(MessagingSettings.SMS_MODES, settings.messaging.smsMode) { v ->
                vm.updateSettings { it.copy(messaging = it.messaging.copy(smsMode = MessagingSettings.normalizedSmsMode(v))) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("SEND_SMS permission:", color = Color(pal.textMuted), fontSize = fsp(11.2f))
                SysBadge(if (smsAllowed) "Allowed" else "Not granted", smsAllowed)
            }
        }
        SysCard(title = "Phone calls", subtitle = "Solar can place a call to a contact or number when you ask.", icon = DarlexIcons.Phone) {
            SysToggle("Phone calls enabled", "Allow Solar to place calls", checked = settings.messaging.callsEnabled, icon = DarlexIcons.Phone) { v ->
                vm.updateSettings { it.copy(messaging = it.messaging.copy(callsEnabled = v)) }
            }
            Text("Call mode", color = Color(pal.textMuted), fontSize = fsp(11.5f), fontWeight = FontWeight.SemiBold)
            SysChips(MessagingSettings.CALL_MODES, settings.messaging.callMode) { v ->
                vm.updateSettings { it.copy(messaging = it.messaging.copy(callMode = MessagingSettings.normalizedCallMode(v))) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CALL_PHONE permission:", color = Color(pal.textMuted), fontSize = fsp(11.2f))
                SysBadge(if (callAllowed) "Allowed" else "Not granted", callAllowed)
            }
        }
        SysCard(title = "Email draft intent", subtitle = "When you ask Solar to email an address, it opens your default mail app with the draft pre-filled — nothing is sent until you tap send.", icon = DarlexIcons.Letter) {
            SysToggle("Email drafts enabled", "Open the mail app with a pre-filled draft", checked = settings.messaging.emailEnabled, icon = DarlexIcons.Letter) { v ->
                vm.updateSettings { it.copy(messaging = it.messaging.copy(emailEnabled = v)) }
            }
        }
    }
}

// ============================================================================
// 4. Notifications
// ============================================================================

@Composable
fun NotificationsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val settings = ui.store.settings
    var tick by remember { mutableStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        tick++
        if (granted) {
            vm.updateSettings { it.copy(notifications = it.notifications.copy(enabled = true)) }
        } else {
            vm.updateSettings { it.copy(notifications = it.notifications.copy(enabled = false)) }
            vm.notify("Notification permission wasn't granted.", "warn")
        }
    }
    val postAllowed = remember(tick) {
        if (Build.VERSION.SDK_INT >= 33) isGranted(ctx, Manifest.permission.POST_NOTIFICATIONS) else true
    }
    SysScroll {
        SysCard(title = "Reply notifications", subtitle = "Solar is local-first: notifications are posted by this device only when a reply finishes while the app is in the background.", icon = DarlexIcons.Bell) {
            SysToggle(
                "Notifications enabled",
                if (Build.VERSION.SDK_INT >= 33 && !postAllowed) "Turning this on asks Android for notification permission" else "Allow Solar to show local notifications",
                checked = settings.notifications.enabled,
                icon = DarlexIcons.Bell
            ) { v ->
                if (!v) {
                    vm.updateSettings { it.copy(notifications = it.notifications.copy(enabled = false)) }
                } else if (Build.VERSION.SDK_INT >= 33 && !isGranted(ctx, Manifest.permission.POST_NOTIFICATIONS)) {
                    try { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) } catch (_: Exception) {
                        vm.notify("Couldn't open the notification permission prompt.", "warn")
                    }
                } else {
                    vm.updateSettings { it.copy(notifications = it.notifications.copy(enabled = true)) }
                }
            }
            SysDivider()
            SysToggle(
                "Reply finished alerts",
                "Post a notification when a reply completes while Solar is in the background",
                checked = settings.notifications.replyAlerts,
                icon = DarlexIcons.Bell
            ) { v ->
                vm.updateSettings { it.copy(notifications = it.notifications.copy(replyAlerts = v)) }
            }
            SysDivider()
            SysToggle(
                "Anonymous mode reminder",
                "While anonymous mode is on, keep the notification text generic — silent, no popups",
                checked = settings.notifications.anonymousReminder,
                icon = DarlexIcons.Ghost
            ) { v ->
                vm.updateSettings { it.copy(notifications = it.notifications.copy(anonymousReminder = v)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("System permission:", color = Color(pal.textMuted), fontSize = fsp(11.2f))
                SysBadge(
                    if (Build.VERSION.SDK_INT >= 33) (if (postAllowed) "Allowed" else "Not granted") else "Allowed on this Android version",
                    postAllowed
                )
            }
            FilledTonalButton(
                onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                },
                shape = RoundedCornerShape(14.dp)
            ) {
                SolarIcon(DarlexIcons.Bell, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("System notification settings", fontSize = fsp(12.8f))
            }
        }
    }
}

// ============================================================================
// 5. Browser
// ============================================================================

@Composable
fun BrowserSettingsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val settings = ui.store.settings
    var cacheCount by remember { mutableStateOf(BrowserPageReader.cacheSize()) }
    var cleared by remember { mutableStateOf(false) }
    SysScroll {
        // v2.9.9 — AI browser control: route web tasks (price checks, latest posts, sign-ups)
        // to the live Solar Browser; pause before passwords, CAPTCHAs, sign-ups and purchases.
        SysCard(
            title = "Browser control",
            subtitle = "Solar opens real sites in the Solar Browser to check prices, read a profile's latest post, or guide a sign-up step by step. You can take over at any moment.",
            icon = DarlexIcons.Globe
        ) {
            SysToggle(
                "Browser control",
                "Open sites, check prices, look up latest posts, and guide sign-ups",
                checked = settings.browserAgentEnabled,
                icon = DarlexIcons.Globe
            ) { v -> vm.updateSettings { it.copy(browserAgentEnabled = v) } }
            SysDivider()
            SysToggle(
                "Pause before sensitive steps",
                "Always ask before passwords, CAPTCHAs, sign-ups, or purchases",
                checked = settings.browserAgentConfirmSensitive,
                icon = DarlexIcons.ShieldCheck
            ) { v -> vm.updateSettings { it.copy(browserAgentConfirmSensitive = v) } }
            SysDivider()
            SysToggle(
                "Auto-dismiss popups",
                "Close cookie banners and overlays automatically while Solar browses",
                checked = settings.browserAgentAutoDismiss,
                icon = DarlexIcons.Close
            ) { v -> vm.updateSettings { it.copy(browserAgentAutoDismiss = v) } }
        }
        SysCard(
            title = "Web search & page reader",
            subtitle = "These controls govern Solar's real search and background page reader. Turning Web Search or Auto web search off skips searching; turning the page reader off skips opening URLs.",
            icon = DarlexIcons.Globe
        ) {
            SysToggle(
                "Auto web search",
                "Search the web automatically when a question needs current facts",
                checked = settings.browser.autoSearch,
                icon = DarlexIcons.Search
            ) { v -> vm.updateSettings { it.copy(browser = it.browser.copy(autoSearch = v)) } }
            SysDivider()
            SysToggle(
                "Background page reader",
                "Open links and read pages in the background (off skips opening URLs)",
                checked = settings.browser.pageReaderEnabled,
                icon = DarlexIcons.Document
            ) { v -> vm.updateSettings { it.copy(browser = it.browser.copy(pageReaderEnabled = v)) } }
            SysDivider()
            Text("Max pages per turn", color = Color(pal.textMuted), fontSize = fsp(11.5f), fontWeight = FontWeight.SemiBold)
            SysChips(BrowserSettings.PAGE_OPTIONS, BrowserPolicy.maxPages(settings).toString()) { v ->
                val n = v.toIntOrNull() ?: BrowserSettings.DEFAULT_PAGES
                vm.updateSettings { it.copy(browser = it.browser.copy(maxPages = n)) }
            }
            SysDivider()
            SysToggle(
                "JavaScript rendering",
                "Use the offscreen WebView tier for pages that need JavaScript",
                checked = settings.browser.jsRendering,
                icon = DarlexIcons.Code
            ) { v -> vm.updateSettings { it.copy(browser = it.browser.copy(jsRendering = v)) } }
            SysDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Reader cache", color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                    Text(
                        if (cleared) "✓ Cleared" else if (cacheCount == 0) "No cached pages" else "$cacheCount cached page" + (if (cacheCount == 1) "" else "s"),
                        color = if (cleared) Color(pal.accent) else Color(pal.textMuted),
                        fontSize = fsp(11.2f)
                    )
                }
                TextButton(onClick = {
                    BrowserPageReader.clearCache()
                    cacheCount = BrowserPageReader.cacheSize()
                    cleared = true
                }) { Text(if (cleared) "Clear again" else "Clear", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f)) }
            }
        }
    }
}

// ============================================================================
// 6. Voice
// ============================================================================

@Composable
fun VoiceScreen(vm: DarlexViewModel, ui: DarlexUiState, voice: VoiceController) {
    val pal = LocalPal.current
    val settings = ui.store.settings
    val speaking by voice.speaking
    SysScroll {
        SysCard(title = "Speech input", subtitle = "Voice-to-text that runs inside the chat composer.", icon = DarlexIcons.Microphone) {
            SysToggle(
                "Speech-to-text input",
                "Let the composer microphone turn your speech into text",
                checked = settings.voiceInput,
                icon = DarlexIcons.Microphone
            ) { v -> vm.updateSettings { it.copy(voiceInput = v) } }
            SysDivider()
            SysToggle(
                "Auto-send after speaking",
                "Send the message automatically when voice input finishes",
                checked = settings.voiceAutoSend,
                icon = DarlexIcons.ArrowUp
            ) { v -> vm.updateSettings { it.copy(voiceAutoSend = v) } }
        }
        SysCard(title = "Read aloud", subtitle = "English only — clear, natural, human-like speech. Replies are never read aloud automatically — tap Read aloud on any message to hear it.", icon = DarlexIcons.VolumeLoud) {
            SysToggle(
                "Read replies aloud automatically",
                "Off by default. Tapping Read aloud on a message always works.",
                checked = settings.autoSpeak,
                icon = DarlexIcons.VolumeLoud
            ) { v -> vm.updateSettings { it.copy(autoSpeak = v) } }
            SysDivider()
            // v3.4.5 — read aloud is locked to English: no voice picker and no language picker.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Voice", color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("English", color = Color(pal.textMuted), fontSize = fsp(12.2f))
            }
            SysDivider()
            SysSlider(
                label = "Speech rate",
                value = settings.voiceRate,
                range = 0.5f..2f,
                steps = 14,
                valueLabel = String.format(Locale.US, "%.1f", settings.voiceRate)
            ) { v -> vm.updateSettings { it.copy(voiceRate = Math.round(v * 10f) / 10f) } }
            SysSlider(
                label = "Pitch",
                value = settings.voicePitch,
                range = 0.5f..2f,
                steps = 14,
                valueLabel = String.format(Locale.US, "%.1f", settings.voicePitch)
            ) { v -> vm.updateSettings { it.copy(voicePitch = Math.round(v * 10f) / 10f) } }
            SysSlider(
                label = "Volume",
                value = settings.voiceVolume,
                range = 0f..1f,
                steps = 9,
                valueLabel = String.format(Locale.US, "%.1f", settings.voiceVolume)
            ) { v -> vm.updateSettings { it.copy(voiceVolume = Math.round(v * 10f) / 10f) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = {
                        if (speaking) {
                            voice.stop()
                            vm.setSpeakingKey(null)
                        } else {
                            voice.onFinish = { vm.setSpeakingKey(null) }
                            val ok = voice.speak(
                                "Hello, this is a test of the new Solar voice. It sounds clear and natural.",
                                settings.voiceRate, settings.voicePitch, settings.voiceVolume,
                                "darlex-test"
                            )
                            if (!ok) vm.notify("Speech is not available right now.", "warn")
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    SolarIcon(if (speaking) DarlexIcons.Stop else DarlexIcons.Play, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (speaking) "Stop voice" else "Test voice", fontSize = fsp(12.8f))
                }
                Text(
                    if (speaking) "Playing…" else "Uses the English voice — falls back to the best English voice on this phone when offline",
                    color = Color(pal.textMuted), fontSize = fsp(11.2f)
                )
            }
        }
        // v2.9.10 — per-task button sounds. OFF by default; one switch shared with Connectors.
        SysCard(
            title = "Task sounds",
            subtitle = "Optional cue sounds for Solar's buttons and tasks.",
            icon = DarlexIcons.Soundwave
        ) {
            SysToggle(
                TaskSounds.TOGGLE_TITLE,
                TaskSounds.TOGGLE_DESC,
                checked = settings.taskSoundsEnabled,
                icon = DarlexIcons.Soundwave
            ) { v -> vm.updateSettings { it.copy(taskSoundsEnabled = v) } }
        }
    }
}

// ============================================================================
// 7. App lock
// ============================================================================

@Composable
fun AppLockScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val store = remember(ctx) { AppLockStore(ctx) }
    val settings = ui.store.settings
    var refresh by remember { mutableStateOf(0) }
    var dialog by remember { mutableStateOf("") }
    val hasPin = remember(refresh) { store.hasPin() }
    SysScroll {
        SysCard(title = "App lock", subtitle = "A 4-digit PIN protects Solar when it opens or resumes.", icon = DarlexIcons.LockPassword) {
            SysToggle(
                "Enable App lock",
                if (hasPin) "Ask for your PIN when Solar opens or resumes" else "Set a 4-digit PIN first — turning this on opens the PIN dialog",
                checked = settings.appLock.enabled,
                icon = DarlexIcons.LockPassword
            ) { v ->
                when {
                    v && !store.hasPin() -> dialog = "set"
                    v -> vm.updateSettings { it.copy(appLock = it.appLock.copy(enabled = true)) }
                    else -> dialog = "disable"
                }
            }
            SysDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(if (hasPin) "Change 4-digit PIN" else "Set 4-digit PIN", color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                    Text(if (hasPin) "PIN is set" else "No PIN yet", color = Color(pal.textMuted), fontSize = fsp(11.2f))
                }
                TextButton(onClick = { dialog = if (store.hasPin()) "change" else "set" }) {
                    Text(if (hasPin) "Change" else "Set PIN", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f))
                }
            }
            SysDivider()
            Text("Lock timeout", color = Color(pal.textMuted), fontSize = fsp(11.5f), fontWeight = FontWeight.SemiBold)
            SysChips(AppLockCore.TIMEOUTS, settings.appLock.timeout) { v ->
                vm.updateSettings { it.copy(appLock = it.appLock.copy(timeout = AppLockCore.normalizeTimeout(v))) }
            }
            SysDivider()
            SysToggle(
                "Use device screen lock",
                "Also allow the phone's own screen lock or biometric to unlock",
                checked = settings.appLock.deviceCredential,
                icon = DarlexIcons.ShieldCheck
            ) { v -> vm.updateSettings { it.copy(appLock = it.appLock.copy(deviceCredential = v)) } }
            Text(
                "The PIN is stored only as a salted SHA-256 hash in app-private storage — never in plaintext, never in backups or exports.",
                color = Color(pal.textMuted),
                fontSize = fsp(11.2f),
                lineHeight = fsp(15f)
            )
            FilledTonalButton(
                onClick = { vm.lockApp() },
                enabled = settings.appLock.enabled,
                shape = RoundedCornerShape(14.dp)
            ) {
                SolarIcon(DarlexIcons.HouseLock, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Lock now", fontSize = fsp(12.8f))
            }
        }
    }
    if (dialog.isNotEmpty()) {
        AppLockPinDialog(
            mode = dialog,
            store = store,
            onDone = { refresh++ },
            onEnable = { vm.updateSettings { it.copy(appLock = it.appLock.copy(enabled = true)) } },
            onDisable = { vm.updateSettings { it.copy(appLock = it.appLock.copy(enabled = false)) } },
            onDismiss = { dialog = "" }
        )
    }
}

@Composable
private fun AppLockPinDialog(
    mode: String,
    store: AppLockStore,
    onDone: () -> Unit,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onDismiss: () -> Unit
) {
    val pal = LocalPal.current
    var current by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val digitsOnly: (String) -> String = { raw -> raw.filter { it in '0'..'9' }.take(AppLockCore.PIN_LENGTH) }
    val title = when (mode) {
        "set" -> "Set 4-digit PIN"
        "change" -> "Change 4-digit PIN"
        else -> "Enter your PIN to turn off App lock"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(pal.bgElevated),
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mode != "set") {
                    FlatTextField(
                        value = current,
                        onValueChange = { current = digitsOnly(it); error = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = "Current PIN",
                        placeholder = "••••",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f), fontFamily = FontFamily.Monospace)
                    )
                }
                if (mode != "disable") {
                    FlatTextField(
                        value = pin,
                        onValueChange = { pin = digitsOnly(it); error = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = if (mode == "change") "New PIN" else "4-digit PIN",
                        placeholder = "••••",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f), fontFamily = FontFamily.Monospace)
                    )
                    FlatTextField(
                        value = confirm,
                        onValueChange = { confirm = digitsOnly(it); error = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = "Confirm PIN",
                        placeholder = "••••",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f), fontFamily = FontFamily.Monospace)
                    )
                }
                if (error != null) {
                    Text(error ?: "", color = Color(pal.danger), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (mode) {
                    "set" -> when {
                        !AppLockCore.isValidPin(pin) -> error = "Use exactly 4 digits (0-9)."
                        pin != confirm -> error = "PINs don't match."
                        !store.setPin(pin) -> error = "Couldn't save the PIN."
                        else -> { onEnable(); onDone(); onDismiss() }
                    }
                    "change" -> when {
                        !store.verify(current) -> error = "Current PIN is wrong."
                        !AppLockCore.isValidPin(pin) -> error = "Use exactly 4 digits (0-9)."
                        pin != confirm -> error = "PINs don't match."
                        !store.setPin(pin) -> error = "Couldn't save the PIN."
                        else -> { onDone(); onDismiss() }
                    }
                    else -> when {
                        !store.verify(current) -> error = "PIN is wrong."
                        else -> { onDisable(); onDone(); onDismiss() }
                    }
                }
            }) { Text(if (mode == "disable") "Turn off" else "Save", color = Color(pal.accent), fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ============================================================================
// 8. Data controls
// ============================================================================

internal fun dirBytes(dir: File): Long {
    return try {
        if (!dir.exists()) 0L
        else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    } catch (_: Throwable) {
        0L
    }
}

internal fun clearGeneratedImages(dir: File): Int {
    var deleted = 0
    try {
        if (dir.exists()) {
            val files = dir.listFiles() ?: emptyArray()
            for (f in files) {
                if (f.isDirectory) f.deleteRecursively() else if (f.delete()) deleted++
            }
        }
    } catch (_: Throwable) {}
    return deleted
}

@Composable
fun DataControlsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val settings = ui.store.settings
    var tick by remember { mutableStateOf(0) }
    var cleared by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    val backupExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = FileIo.writeText(ctx, uri, vm.backupJsonString())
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
    val settingsJsonExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = FileIo.writeText(ctx, uri, vm.settingsJsonString())
            if (!ok) vm.notify("Couldn't export the file.", "error")
        }
    }

    val genDir = remember(ctx) { File(ctx.filesDir, "generated") }
    val genBytes = remember(tick, ui.store.chats) { dirBytes(genDir) }
    val rows = remember(ui.store.chats, genBytes) { DataControls.storageSummary(ui.store, genBytes) }

    SysScroll {
        SysCard(title = "Storage usage", subtitle = "Everything is stored locally on this device.", icon = DarlexIcons.Database) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                for ((label, value) in rows) {
                    SysStat(value, label, Modifier.weight(1f))
                }
            }
        }
        SysCard(title = "Chat history", icon = DarlexIcons.Database) {
            SysToggle(
                "Save chat history",
                "Store chats on this device (turning off starts a temporary chat)",
                checked = settings.saveHistory,
                icon = DarlexIcons.Database
            ) { vm.toggleBool("saveHistory") }
        }
        SysCard(title = "Backup & export", icon = DarlexIcons.Download) {
            SysActionRow(DarlexIcons.Download, "Export chat backup (.json)", "Chats, prompts, saved replies and settings — API key excluded") {
                try { backupExport.launch("solar-backup.json") } catch (_: Exception) { vm.notify("Couldn't open the save dialog.", "error") }
            }
            SysDivider()
            SysActionRow(DarlexIcons.Upload, "Import backup (.json)", "Restore from a Solar backup (web or app export)") {
                try { backupImport.launch(arrayOf("application/json", "text/*")) } catch (_: Exception) { vm.notify("Couldn't open the file picker.", "error") }
            }
            SysDivider()
            SysHoldActionRow(
                DarlexIcons.Download,
                "Export Settings (.json)",
                "Preferences only — API key excluded · hold 80 seconds to unlock hidden settings",
                holdMs = 80_000L,
                onHold = {
                    try { haptic.performHapticFeedback(HapticFeedbackType.LongPress) } catch (_: Exception) {}
                    vm.toggleAdvancedUnlocked()
                }
            ) {
                try { settingsJsonExport.launch("solar-settings.json") } catch (_: Exception) { vm.notify("Couldn't open the save dialog.", "error") }
            }
        }
        SysCard(title = "Cache & data", icon = DarlexIcons.Folder) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Generated images cache", color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                    Text(
                        if (cleared) "✓ Cleared" else DataControls.formatMb(genBytes) + " stored",
                        color = if (cleared) Color(pal.accent) else Color(pal.textMuted),
                        fontSize = fsp(11.2f)
                    )
                }
                TextButton(onClick = {
                    clearGeneratedImages(genDir)
                    cleared = true
                    tick++
                }) { Text("Clear", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f)) }
            }
            SysDivider()
            SysActionRow(DarlexIcons.Trash, "Delete all chats", "Delete all conversations from this device", danger = true) {
                confirmClear = true
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete all chats?") },
            text = { Text("All ${ui.store.chats.size} conversations will be deleted from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearAllChats()
                    tick++
                }) { Text("Delete all", color = Color(pal.danger)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

// ============================================================================
// 9. Report an issue
// ============================================================================

private fun loadSavedReports(dir: File): List<IssueReport> {
    val out = ArrayList<IssueReport>()
    try {
        if (dir.exists()) {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
            for (f in files.sortedByDescending { it.lastModified() }.take(10)) {
                try {
                    out.add(IssueReports.fromJson(org.json.JSONObject(f.readText(Charsets.UTF_8))))
                } catch (_: Exception) {}
            }
        }
    } catch (_: Exception) {}
    return out
}

@Composable
fun ReportIssueScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val dir = remember(ctx) { File(ctx.filesDir, "reports") }
    var category by remember { mutableStateOf(IssueReports.CAT_BUG) }
    var description by remember { mutableStateOf("") }
    var includeInfo by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var savedNote by remember { mutableStateOf("") }
    var reports by remember { mutableStateOf<List<IssueReport>>(emptyList()) }
    val androidVersion = remember { Build.VERSION.RELEASE ?: "" }
    val deviceModel = remember { Build.MODEL ?: "" }
    SysScroll {
        SysCard(
            title = "Report an issue",
            subtitle = "Solar is local-first — a report is saved on this device or shared with the Android share sheet. It never includes your chats or secrets.",
            icon = DarlexIcons.Info
        ) {
            Text("Category", color = Color(pal.textMuted), fontSize = fsp(11.5f), fontWeight = FontWeight.SemiBold)
            SysChips(IssueReports.CATEGORIES, category) { v -> category = IssueReports.normalizeCategory(v); error = null }
            FlatTextField(
                value = description,
                onValueChange = { description = it; error = null; savedNote = "" },
                modifier = Modifier.fillMaxWidth(),
                label = "Short description",
                placeholder = "What happened? What did you expect?",
                singleLine = false,
                minLines = 3,
                textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
            )
            SysDivider()
            SysToggle(
                "Include device & app info",
                "Adds " + IssueReports.deviceLine(androidVersion, deviceModel) + " — no chat content, no secrets",
                checked = includeInfo,
                icon = DarlexIcons.Info
            ) { v -> includeInfo = v; savedNote = "" }
            if (error != null) {
                Text(error ?: "", color = Color(pal.danger), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold)
            }
            if (savedNote.isNotEmpty()) {
                Text(savedNote, color = Color(pal.accent), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = {
                        val err = IssueReports.validateDescription(description)
                        if (err != null) {
                            error = err
                        } else {
                            val report = IssueReports.build(category, description, includeInfo, androidVersion, deviceModel)
                            try {
                                dir.mkdirs()
                                File(dir, IssueReports.fileName(report.createdAt))
                                    .writeText(IssueReports.toJson(report).toString(2), Charsets.UTF_8)
                                savedNote = "Saved on this device ✓"
                                reports = loadSavedReports(dir)
                            } catch (_: Exception) {
                                error = "Couldn't save the report on this device."
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Save report locally", fontSize = fsp(12.5f)) }
                TextButton(onClick = {
                    val err = IssueReports.validateDescription(description)
                    if (err != null) {
                        error = err
                    } else {
                        val report = IssueReports.build(category, description, includeInfo, androidVersion, deviceModel)
                        try {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Solar issue report")
                                putExtra(Intent.EXTRA_TEXT, IssueReports.toText(report))
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {
                            vm.notify("No app is available to share the report.", "warn")
                        }
                    }
                }) { Text("Share report", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f)) }
            }
        }
        Text("Saved reports", color = Color(pal.textMuted), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
        if (reports.isEmpty()) {
            SysCard {
                Text("No saved reports yet.", color = Color(pal.textMuted), fontSize = fsp(12.5f))
            }
        } else {
            for (r in reports) {
                SysCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SysBadge(IssueReports.categoryLabel(r.category), true)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (r.createdAt > 0L) app.darlex.workspace.data.DeviceFormat.dateTime(r.createdAt) else "",
                            color = Color(pal.textMuted),
                            fontSize = fsp(11f),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(r.description, color = Color(pal.text), fontSize = fsp(12.8f), lineHeight = fsp(18f))
                    if (r.includeDeviceInfo) {
                        Text(SolarInfo.VERSION + " · Android " + r.androidVersion.ifBlank { "Unknown" } + " · " + r.deviceModel.ifBlank { "Unknown" }, color = Color(pal.textMuted), fontSize = fsp(10.8f))
                    }
                }
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { reports = loadSavedReports(dir) }
}

// ============================================================================
// 10. Help & support
// ============================================================================

@Composable
private fun ExpandableRow(item: FaqItem, open: Boolean, onToggle: () -> Unit) {
    val pal = LocalPal.current
    val chevronRotation by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = SolarMotion.SnappySpring,
        label = "faqChevron"
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .pressScale(0.985f)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onToggle)
                .padding(vertical = 10.dp)
        ) {
            Text(item.title, color = Color(pal.text), fontSize = fsp(13.5f), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            SolarIcon(
                DarlexIcons.ChevronDown,
                null,
                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = chevronRotation },
                tint = Color(pal.textMuted)
            )
        }
        if (open) {
            Text(
                item.body,
                color = Color(pal.textMuted),
                fontSize = fsp(12.2f),
                lineHeight = fsp(17.5f),
                modifier = Modifier.padding(bottom = 10.dp)
            )
        }
    }
}

@Composable
fun HelpSupportScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    var openFaq by remember { mutableStateOf(-1) }
    var openLegal by remember { mutableStateOf(-1) }
    SysScroll {
        SysCard(title = "Solar", subtitle = "Identity", icon = DarlexIcons.Brand) {
            for ((i, line) in SolarInfo.identityLines.withIndex()) {
                Text(
                    line,
                    color = if (i == 0) Color(pal.accent) else Color(pal.text),
                    fontSize = fsp(if (i == 0) 16f else 13f),
                    fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
        SysCard(title = "Quick guide", icon = DarlexIcons.Notes) {
            for (line in HelpContent.quickGuide) {
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .size(5.dp)
                            .background(Color(pal.accent), RoundedCornerShape(50))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(line, color = Color(pal.textMuted), fontSize = fsp(12.2f), lineHeight = fsp(17f))
                }
            }
        }
        SysCard(title = "Frequently asked questions", icon = DarlexIcons.Info) {
            for ((i, item) in HelpContent.FAQ.withIndex()) {
                ExpandableRow(item, open = openFaq == i) { openFaq = if (openFaq == i) -1 else i }
                if (i < HelpContent.FAQ.size - 1) SysDivider()
            }
        }
    }
}

// ============================================================================
// 11. Legal info
// ============================================================================

@Composable
private fun LegalExpandableRow(section: LegalSection, open: Boolean, onToggle: () -> Unit) {
    val pal = LocalPal.current
    val chevronRotation by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = SolarMotion.SnappySpring,
        label = "legalChevron"
    )
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .pressScale(0.985f)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onToggle)
                .padding(vertical = 10.dp)
        ) {
            Text(section.title, color = Color(pal.text), fontSize = fsp(13.8f), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            SolarIcon(
                DarlexIcons.ChevronDown,
                null,
                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = chevronRotation },
                tint = Color(pal.textMuted)
            )
        }
        if (open) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                for (p in section.paragraphs) {
                    Text(p, color = Color(pal.textMuted), fontSize = fsp(12.2f), lineHeight = fsp(17.5f))
                }
            }
        }
    }
}

@Composable
fun LegalInfoScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    var open by remember { mutableStateOf(0) }
    SysScroll {
        SysCard(
            title = "Legal info",
            subtitle = "Solar · Ranfeld R&D Group · Manhattan, New York City",
            icon = DarlexIcons.ShieldCheck
        ) {
            for ((i, section) in LegalContent.sections.withIndex()) {
                LegalExpandableRow(section, open = open == i) { open = if (open == i) -1 else i }
                if (i < LegalContent.sections.size - 1) SysDivider()
            }
        }
        Text(
            SolarInfo.VERSION,
            color = Color(pal.textMuted),
            fontSize = fsp(11.5f),
            modifier = Modifier.padding(start = 6.dp)
        )
    }
}

// ============================================================================
// App lock overlay — full-screen flat Solar keypad shown while locked
// ============================================================================

@Composable
internal fun LockKeypadKey(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val pal = LocalPal.current
    Box(
        modifier = modifier
            .size(68.dp)
            .pressScale(0.90f)
            .clip(RoundedCornerShape(50))
            .background(Color(pal.bgElevated))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = Color(pal.text),
            fontSize = if (label.length > 1) fsp(13f) else fsp(22f),
            fontWeight = if (label.length > 1) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

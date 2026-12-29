@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.darlex.workspace.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.darlex.workspace.CallPermissions
import app.darlex.workspace.CallPlatform
import app.darlex.workspace.CallRecordStore
import app.darlex.workspace.CallScreeningLogic
import app.darlex.workspace.CallTurn
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.ScreenedCallRecord
import app.darlex.workspace.ScreenedCalls

/**
 * Solar 2.9.5 — Settings → Call assistant (full-screen, flat Solar cards, genuine Solar icons).
 *
 * Master toggle "Answer anonymous calls" (default OFF), call screening role status, the four
 * one-tap permissions (Answer calls, Microphone, Notifications, Contacts), the editable greeting,
 * the honest speakerphone note and the local Recent screened calls log with transcripts.
 * Zero routine toasts; every action updates the same persisted DarlexSettings fields Connectors
 * reads, so the switches stay in two-way sync.
 */
@Composable
fun CallAssistantScreen(vm: DarlexViewModel, ui: DarlexUiState) {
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

    val roleAvailable = remember { isCallScreeningRoleAvailable(ctx) }
    val roleHeld = remember(tick) { CallPlatform.isCallScreeningRoleHeld(ctx) }
    val granted = remember(tick) { CallPlatform.grantedMap(ctx) }
    val records = remember(tick) { CallRecordStore.load(ctx) }

    var greeting by remember(settings.callGreeting) { mutableStateOf(settings.callGreeting) }
    var greetingSaved by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }

    fun requestPermissions() {
        val needed = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 && granted[CallPermissions.NOTIFICATIONS] != true) needed.add(CallPermissions.NOTIFICATIONS)
        if (granted[CallPermissions.ANSWER_CALLS] != true) needed.add(CallPermissions.ANSWER_CALLS)
        if (granted[CallPermissions.MICROPHONE] != true) needed.add(CallPermissions.MICROPHONE)
        if (granted[CallPermissions.CONTACTS] != true) needed.add(CallPermissions.CONTACTS)
        if (needed.isEmpty()) return
        try {
            permLauncher.launch(needed.toTypedArray())
        } catch (_: Throwable) {}
    }

    fun requestRole() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = ctx.getSystemService(Context.ROLE_SERVICE) as? android.app.role.RoleManager ?: return
                if (rm.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_SCREENING) &&
                    !rm.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_SCREENING)) {
                    roleLauncher.launch(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_CALL_SCREENING))
                }
            }
        } catch (_: Throwable) {}
    }

    SysScroll {
        // ---- Master toggle + the two sub-toggles ----
        SysCard(
            title = "Call assistant",
            subtitle = "When an anonymous or unknown caller rings, Solar asks \"${CallScreeningLogic.PROMPT_TITLE}\" — Yes answers with Solar, No ignores the call. Saved contacts always ring normally.",
            icon = DarlexIcons.Phone
        ) {
            SysToggle(
                title = "Answer anonymous calls",
                desc = "Off by default. Anonymous and private callers trigger the Yes / No prompt.",
                checked = settings.callAssistantEnabled,
                icon = DarlexIcons.Phone
            ) { on ->
                vm.updateSettings { it.copy(callAssistantEnabled = on) }
                if (on) {
                    requestPermissions()
                    requestRole()
                    tick++
                }
            }
            SysDivider()
            SysToggle(
                title = "Include unsaved numbers",
                desc = "Also ask about numbers that are not in your contacts.",
                checked = settings.callScreenUnsaved,
                icon = DarlexIcons.Hand
            ) { on -> vm.updateSettings { it.copy(callScreenUnsaved = on) } }
            SysDivider()
            SysToggle(
                title = "Save call transcripts",
                desc = "Keep the caller's message and Solar's replies on this device.",
                checked = settings.callAutoSaveTranscript,
                icon = DarlexIcons.Notes
            ) { on -> vm.updateSettings { it.copy(callAutoSaveTranscript = on) } }
        }

        // ---- Call screening role ----
        SysCard(title = "Call screening role", icon = DarlexIcons.ShieldCheck) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (roleHeld) "Call screening role: Enabled" else "Call screening role: Not enabled",
                        color = Color(pal.text), fontSize = fsp(13.5f), fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (roleAvailable) "Android must make Solar the call screening app so it can see anonymous and unknown calls."
                        else "Call screening is not available on this device.",
                        color = Color(pal.textMuted), fontSize = fsp(11.2f), lineHeight = fsp(15f)
                    )
                }
                Spacer(Modifier.width(8.dp))
                SysBadge(if (roleHeld) "Enabled" else "Not enabled", roleHeld)
            }
            if (!roleHeld && roleAvailable) {
                SysActionRow(
                    icon = DarlexIcons.Phone,
                    title = "Enable call screening",
                    desc = "Opens Android's call screening role prompt for Solar",
                    onClick = {
                        if (!settings.callAssistantEnabled) vm.updateSettings { it.copy(callAssistantEnabled = true) }
                        requestRole()
                    }
                )
            }
        }

        // ---- Permissions ----
        SysCard(
            title = "Permissions",
            subtitle = "Requested only here, when you turn Call assistant on or tap Allow — never when Solar launches.",
            icon = DarlexIcons.Hand
        ) {
            for ((index, row) in CallPermissions.ROWS.withIndex()) {
                val ok = granted[row.permission] == true
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    SolarIconBadge(permissionIcon(row.permission), size = 30.dp, iconSize = 15.dp, radius = 9.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.title, color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                        Text(row.desc, color = Color(pal.textMuted), fontSize = fsp(11f), lineHeight = fsp(14.5f))
                    }
                    Spacer(Modifier.width(8.dp))
                    if (ok) {
                        SysBadge("Allowed", true)
                    } else {
                        Box(
                            modifier = Modifier
                                .pressScale(0.93f)
                                .clip(RoundedCornerShape(50))
                                .background(Color(pal.bgTertiary))
                                .clickable {
                                    try {
                                        permLauncher.launch(arrayOf(row.permission))
                                    } catch (_: Throwable) {}
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Allow", color = Color(pal.accent), fontSize = fsp(11.6f), fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (index < CallPermissions.ROWS.size - 1) SysDivider()
            }
            Spacer(Modifier.height(2.dp))
            SysActionRow(
                icon = DarlexIcons.Settings,
                title = "Open app settings",
                desc = "Change permissions or notifications in Android Settings",
                onClick = {
                    try {
                        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(i)
                    } catch (_: Throwable) {}
                }
            )
        }

        // ---- Greeting ----
        SysCard(title = "Greeting", icon = DarlexIcons.ChatBubble) {
            FlatTextField(
                value = greeting,
                onValueChange = {
                    greeting = it.take(CallScreeningLogic.GREETING_MAX)
                    greetingSaved = false
                },
                label = "What Solar says first",
                placeholder = CallScreeningLogic.DEFAULT_GREETING,
                singleLine = false,
                minLines = 2
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = {
                        vm.updateSettings { it.copy(callGreeting = CallScreeningLogic.normalizeGreeting(greeting)) }
                        greeting = CallScreeningLogic.normalizeGreeting(greeting)
                        greetingSaved = true
                    },
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Save greeting", fontSize = fsp(12.8f)) }
                if (greetingSaved) {
                    Text("✓ Saved", color = Color(pal.success), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // ---- Honest speakerphone note ----
        SysCard(title = "How Solar speaks", icon = DarlexIcons.VolumeLoud) {
            Text(
                CallScreeningLogic.SPEAKERPHONE_NOTE,
                color = Color(pal.text), fontSize = fsp(13f), fontWeight = FontWeight.Medium, lineHeight = fsp(18f)
            )
            Text(
                "Android does not let regular apps send sound directly into a cellular call, so Solar talks out loud on speakerphone and listens through the microphone.",
                color = Color(pal.textMuted), fontSize = fsp(11.2f), lineHeight = fsp(15.5f)
            )
        }

        // ---- Recent screened calls ----
        SysCard(
            title = "Recent screened calls",
            subtitle = if (records.isEmpty()) null else records.size.toString() + " saved on this device",
            icon = DarlexIcons.History
        ) {
            if (records.isEmpty()) {
                // v3.1.0 — quiet empty state: Solar curled up resting.
                SolarPoseImage(pose = SolarPose.SLEEP, size = 76.dp, contentDescription = "Solar resting")
                Spacer(Modifier.height(6.dp))
                Text("No screened calls yet.", color = Color(pal.text), fontSize = fsp(13f), fontWeight = FontWeight.SemiBold)
                Text(
                    "Answered and ignored calls will appear here with their transcript.",
                    color = Color(pal.textMuted), fontSize = fsp(11.2f), lineHeight = fsp(15f)
                )
            } else {
                for ((index, rec) in records.take(20).withIndex()) {
                    ScreenedCallRow(rec, open = expanded == rec.id, onToggle = {
                        expanded = if (expanded == rec.id) null else rec.id
                    })
                    if (index < records.take(20).size - 1) SysDivider()
                }
            }
        }
    }
}

private fun isCallScreeningRoleAvailable(ctx: Context): Boolean = try {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) false
    else {
        val rm = ctx.getSystemService(Context.ROLE_SERVICE) as? android.app.role.RoleManager
        rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_SCREENING)
    }
} catch (_: Throwable) {
    false
}

private fun permissionIcon(permission: String): Int = when (permission) {
    CallPermissions.ANSWER_CALLS -> DarlexIcons.Phone
    CallPermissions.MICROPHONE -> DarlexIcons.Microphone
    CallPermissions.NOTIFICATIONS -> DarlexIcons.Bell
    CallPermissions.CONTACTS -> DarlexIcons.Hand
    else -> DarlexIcons.ShieldCheck
}

@Composable
private fun ScreenedCallRow(rec: ScreenedCallRecord, open: Boolean, onToggle: () -> Unit) {
    val pal = LocalPal.current
    val answered = rec.decision == CallScreeningLogic.DECISION_ANSWERED
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(0.985f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            SolarIconBadge(DarlexIcons.Phone, size = 30.dp, iconSize = 15.dp, radius = 9.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(rec.callerLabel, color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                val meta = if (rec.durationMs > 0L) {
                    ScreenedCalls.formatTime(rec.timestamp) + " · " + ScreenedCalls.formatDuration(rec.durationMs)
                } else {
                    ScreenedCalls.formatTime(rec.timestamp)
                }
                Text(meta, color = Color(pal.textMuted), fontSize = fsp(11f))
            }
            Spacer(Modifier.width(8.dp))
            SysBadge(CallScreeningLogic.decisionLabel(rec.decision), answered)
        }
        if (rec.summary.isNotBlank()) {
            Text(
                rec.summary,
                color = Color(pal.textMuted), fontSize = fsp(11.6f), lineHeight = fsp(15.5f),
                modifier = Modifier.padding(start = 40.dp, top = 4.dp)
            )
        }
        if (open && rec.turns.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 40.dp, top = 6.dp)
                    .background(Color(pal.bgTertiary), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (t in rec.turns) {
                    val who = if (t.speaker == CallTurn.SOLAR) "Solar" else "Caller"
                    Text(
                        who + ": " + t.text,
                        color = Color(pal.text), fontSize = fsp(11.8f), lineHeight = fsp(16f)
                    )
                }
            }
        } else if (rec.turns.isNotEmpty()) {
            Text(
                "Tap to show transcript",
                color = Color(pal.accent), fontSize = fsp(10.8f), fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 40.dp, top = 4.dp)
            )
        }
    }
}

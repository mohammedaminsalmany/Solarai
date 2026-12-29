@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.darlex.workspace.ui

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.darlex.workspace.BrowserPageReader
import app.darlex.workspace.ChatArchive
import app.darlex.workspace.DarlexChat
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.DataStore
import app.darlex.workspace.DevicesInfo
import app.darlex.workspace.ShoppingItem
import app.darlex.workspace.ShoppingRules
import app.darlex.workspace.SolarInfo
import app.darlex.workspace.StorageInfo
import app.darlex.workspace.Tools
import app.darlex.workspace.WalletRules
import java.io.File

// ============================================================================
// Solar 2.9.1 — five new full-screen Settings systems:
//   Devices · Shopping · Wallet · Archived chats · Storage & data
// All local-first: nothing here uploads, syncs or leaks provider/model names.
// ============================================================================

private fun readBatteryInfo(ctx: Context): Pair<Int, Boolean> {
    return try {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val prop = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val intent = try { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Throwable) { null }
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val level = if (prop in 0..100) prop else {
            val l = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val s = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (l >= 0 && s > 0) (l * 100 / s) else -1
        }
        level to charging
    } catch (_: Throwable) {
        -1 to false
    }
}

private fun bluetoothAvailable(ctx: Context): Boolean = try {
    (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter != null
} catch (_: Throwable) {
    false
}

private fun readPairedBluetoothDevices(ctx: Context): List<String> {
    return try {
        val mgr = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = mgr?.adapter ?: return emptyList()
        adapter.bondedDevices.mapNotNull { it.name?.trim()?.ifEmpty { null } ?: it.address }.sorted()
    } catch (_: Throwable) {
        emptyList()
    }
}

// ============================================================================
// 12. Devices
// ============================================================================

@Composable
fun DevicesScreen(vm: DarlexViewModel, ui: DarlexUiState) {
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

    val manufacturer = remember { Build.MANUFACTURER ?: "" }
    val model = remember { Build.MODEL ?: "" }
    val androidVersion = remember { Build.VERSION.RELEASE ?: "" }
    val battery = remember(tick) { readBatteryInfo(ctx) }
    val btAvailable = remember(tick) { bluetoothAvailable(ctx) }
    var btGranted by remember(tick) {
        mutableStateOf(Build.VERSION.SDK_INT < 31 || isGranted(ctx, Manifest.permission.BLUETOOTH_CONNECT))
    }
    var paired by remember { mutableStateOf<List<String>>(emptyList()) }
    var pairedChecked by remember { mutableStateOf(false) }

    var nickname by remember(settings.deviceNickname) { mutableStateOf(settings.deviceNickname) }
    var nicknameError by remember { mutableStateOf<String?>(null) }
    var nicknameSaved by remember { mutableStateOf(false) }

    val btPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        btGranted = granted
        pairedChecked = true
        paired = if (granted) readPairedBluetoothDevices(ctx) else emptyList()
    }

    val displayName = DevicesInfo.nicknameOrDefault(settings.deviceNickname, manufacturer, model)

    SysScroll {
        SysCard(
            title = "This Android phone",
            subtitle = "Live information read from this device — nothing is sent anywhere.",
            icon = DarlexIcons.Devices
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                SolarIconBadge(DarlexIcons.Devices, size = 34.dp, iconSize = 18.dp, radius = 10.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(displayName, color = Color(pal.text), fontSize = fsp(14.5f), fontWeight = FontWeight.Bold)
                    Text(DevicesInfo.phoneTitle(manufacturer, model), color = Color(pal.textMuted), fontSize = fsp(11.4f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SysBadge(DevicesInfo.STATUS_CONNECTED, true)
                SysBadge(DevicesInfo.batteryLine(battery.first, battery.second), battery.first >= 0)
            }
            SysDivider()
            Text(DevicesInfo.androidLine(androidVersion, SolarInfo.VERSION_NAME + " (" + SolarInfo.VERSION_CODE + ")"), color = Color(pal.text), fontSize = fsp(12.8f), fontWeight = FontWeight.Medium)
            Text("Manufacturer: " + manufacturer.ifBlank { "Unknown" } + " · Model: " + model.ifBlank { "Unknown" }, color = Color(pal.textMuted), fontSize = fsp(11.2f))
        }

        SysCard(title = "Device nickname", subtitle = "A friendly name saved locally on this device (darlex_data.json).", icon = DarlexIcons.Pen) {
            FlatTextField(
                value = nickname,
                onValueChange = { nickname = it.take(48); nicknameError = null; nicknameSaved = false },
                modifier = Modifier.fillMaxWidth(),
                label = "Nickname",
                placeholder = DevicesInfo.phoneTitle(manufacturer, model),
                singleLine = true,
                textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(13.5f))
            )
            if (nicknameError != null) {
                Text(nicknameError ?: "", color = Color(pal.danger), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold)
            }
            if (nicknameSaved) {
                Text("Saved ✓", color = Color(pal.accent), fontSize = fsp(12f), fontWeight = FontWeight.SemiBold)
            }
            FilledTonalButton(
                onClick = {
                    val err = DevicesInfo.nicknameError(nickname)
                    if (err != null) {
                        nicknameError = err
                    } else {
                        vm.updateSettings { it.copy(deviceNickname = nickname.trim()) }
                        nicknameError = null
                        nicknameSaved = true
                    }
                },
                shape = RoundedCornerShape(14.dp)
            ) { Text("Save nickname", fontSize = fsp(12.8f)) }
        }

        SysCard(
            title = "Paired companion devices",
            subtitle = "Smart glasses, watches, earbuds and other Bluetooth devices paired with this phone. Solar never asks for Bluetooth permission on launch — only when you tap Check paired devices.",
            icon = DarlexIcons.Devices
        ) {
            val status = DevicesInfo.pairedStatus(Build.VERSION.SDK_INT, btGranted, btAvailable, paired)
            Text(status, color = Color(pal.text), fontSize = fsp(12.8f), fontWeight = FontWeight.Medium, lineHeight = fsp(17f))
            if (paired.isNotEmpty()) {
                SysDivider()
                for (name in paired) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        SolarIcon(DarlexIcons.Devices, null, modifier = Modifier.size(16.dp), tint = Color(pal.accent))
                        Spacer(Modifier.width(8.dp))
                        Text(name, color = Color(pal.text), fontSize = fsp(12.8f), fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (pairedChecked && btGranted && btAvailable && paired.isEmpty()) {
                Text("No paired Bluetooth devices found.", color = Color(pal.textMuted), fontSize = fsp(11.2f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= 31 && !btGranted) {
                            try {
                                btPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                            } catch (_: Exception) {
                                pairedChecked = true
                            }
                        } else {
                            paired = readPairedBluetoothDevices(ctx)
                            pairedChecked = true
                        }
                    },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    SolarIcon(DarlexIcons.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Check paired devices", fontSize = fsp(12.5f))
                }
                TextButton(onClick = {
                    try {
                        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                }) { Text("Open Bluetooth settings", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f)) }
            }
        }
    }
}

// ============================================================================
// 13. Shopping
// ============================================================================

/**
 * v2.9.3 — Shopping is simplified to a clean full-screen Coming Soon page (the older list UI
 * was removed; ShoppingSettings stays in DarlexSettings so old data files and backups never
 * break).
 */
@Composable
private fun ComingSoonPage(icon: Int, subtitle: String) {
    val pal = LocalPal.current
    Box(
        modifier = Modifier.fillMaxSize().background(Color(pal.bg)).padding(top = LocalPageHeaderInset.current),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp)
        ) {
            SolarIconBadge(icon, size = 84.dp, iconSize = 40.dp, radius = 26.dp)
            Spacer(Modifier.height(20.dp))
            Text(
                "Coming Soon",
                color = Color(pal.text),
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                subtitle,
                color = Color(pal.textMuted),
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun ShoppingScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    ComingSoonPage(
        icon = DarlexIcons.Bag,
        subtitle = "A clean, private shopping list is on its way."
    )
}

// ============================================================================
// 14. Wallet
// ============================================================================

@Composable
fun WalletScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    ComingSoonPage(
        icon = DarlexIcons.Wallet,
        subtitle = "A clean, private wallet is on its way."
    )
}

// ============================================================================
// 15. Archived chats
// ============================================================================

@Composable
fun ArchivedChatsScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val archived = remember(ui.store.chats) { ChatArchive.archived(ui.store.chats) }
    var deleteChat by remember { mutableStateOf<DarlexChat?>(null) }

    SysScroll {
        SysCard(
            title = "Archived chats",
            subtitle = "Archived chats stay out of the active History list but are kept on this device and in backups. Unarchive a chat to bring it back to History.",
            icon = DarlexIcons.Archive
        ) {
            if (archived.isEmpty()) {
                // v3.1.0 — quiet empty state: Solar curled up resting.
                SolarPoseImage(pose = SolarPose.SLEEP, size = 76.dp, contentDescription = "Solar resting")
                Spacer(Modifier.height(6.dp))
                Text("No archived chats.", color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                Text("Long-press a chat in History and tap Archive to move it here.", color = Color(pal.textMuted), fontSize = fsp(11.5f), lineHeight = fsp(15f))
            } else {
                Text(
                    archived.size.toString() + (if (archived.size == 1) " archived chat" else " archived chats"),
                    color = Color(pal.accent),
                    fontSize = fsp(12.5f),
                    fontWeight = FontWeight.Bold
                )
            }
        }
        for (chat in archived.sortedByDescending { it.updatedAt }) {
            SysCard {
                Text(chat.title, color = Color(pal.text), fontSize = fsp(13.5f), fontWeight = FontWeight.Bold, maxLines = 2)
                Text(
                    chat.messages.size.toString() + " messages · " + Tools.msToDate(chat.updatedAt),
                    color = Color(pal.textMuted),
                    fontSize = fsp(11.2f)
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(onClick = { vm.selectChat(chat.id) }) {
                        Text("Open", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f))
                    }
                    TextButton(onClick = { vm.archiveChat(chat.id, false) }) {
                        Text("Unarchive", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f))
                    }
                    TextButton(onClick = { deleteChat = chat }) {
                        Text("Delete", color = Color(pal.danger), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f))
                    }
                }
            }
        }
    }

    deleteChat?.let { chat ->
        AlertDialog(
            onDismissRequest = { deleteChat = null },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete archived chat?") },
            text = { Text("“" + chat.title + "” and its " + chat.messages.size + " messages will be permanently removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteChat(chat.id)
                    deleteChat = null
                }) { Text("Delete", color = Color(pal.danger)) }
            },
            dismissButton = { TextButton(onClick = { deleteChat = null }) { Text("Cancel") } }
        )
    }
}

// ============================================================================
// 16. Storage & data
// ============================================================================

@Composable
fun StorageDataScreen(vm: DarlexViewModel, ui: DarlexUiState) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var tick by remember { mutableStateOf(0) }
    var imagesCleared by remember { mutableStateOf(false) }
    var cacheCleared by remember { mutableStateOf(false) }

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

    val dataFile = remember(ctx) { File(ctx.filesDir, "darlex_data.json") }
    val genDir = remember(ctx) { File(ctx.filesDir, "generated") }
    val reportsDir = remember(ctx) { File(ctx.filesDir, "reports") }

    val dataBytes = remember(tick, ui.store) {
        val live = try { if (dataFile.exists()) dataFile.length() else 0L } catch (_: Throwable) { 0L }
        if (live > 0L) live else DataStore.storageBytes(ui.store)
    }
    val genBytes = remember(tick) { dirBytes(genDir) }
    val genFiles = remember(tick) { StorageInfo.fileCount(genDir) }
    val reportBytes = remember(tick) { dirBytes(reportsDir) }
    val reportFiles = remember(tick) { StorageInfo.fileCount(reportsDir) }
    val cacheCount = remember(tick) { BrowserPageReader.cacheSize() }
    val rows = remember(ui.store.chats, dataBytes, genFiles, genBytes, reportFiles, reportBytes, cacheCount) {
        StorageInfo.breakdown(
            dataBytes = dataBytes,
            activeChats = ChatArchive.activeCount(ui.store.chats),
            archivedChats = ChatArchive.archivedCount(ui.store.chats),
            generatedFiles = genFiles,
            generatedBytes = genBytes,
            browserCacheEntries = cacheCount,
            reportFiles = reportFiles,
            reportBytes = reportBytes
        )
    }

    SysScroll {
        SysCard(
            title = "On-device storage",
            subtitle = "A live breakdown of what Solar keeps on this device. Nothing here is uploaded anywhere.",
            icon = DarlexIcons.Database
        ) {
            for ((index, row) in rows.withIndex()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(row.label, color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                        Text(row.detail, color = Color(pal.textMuted), fontSize = fsp(11f), lineHeight = fsp(14.5f))
                    }
                    Text(row.value, color = Color(pal.accent), fontSize = fsp(12.8f), fontWeight = FontWeight.Bold)
                }
                if (index < rows.size - 1) SysDivider()
            }
            Text("Chats & messages is the size of darlex_data.json. Generated images and issue reports are measured in app-private folders.", color = Color(pal.textMuted), fontSize = fsp(10.8f), lineHeight = fsp(14.5f))
        }

        SysCard(title = "Clear caches", icon = DarlexIcons.Folder) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Generated images", color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                    Text(
                        if (imagesCleared) "✓ Cleared" else genFiles.toString() + (if (genFiles == 1) " file · " else " files · ") + StorageInfo.formatSize(genBytes),
                        color = if (imagesCleared) Color(pal.accent) else Color(pal.textMuted),
                        fontSize = fsp(11.2f)
                    )
                }
                TextButton(onClick = {
                    clearGeneratedImages(genDir)
                    imagesCleared = true
                    tick++
                }) { Text("Clear generated images", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f)) }
            }
            SysDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Browser reader cache", color = Color(pal.text), fontSize = fsp(13.2f), fontWeight = FontWeight.SemiBold)
                    Text(
                        if (cacheCleared) "✓ Cleared" else cacheCount.toString() + (if (cacheCount == 1) " cached page" else " cached pages"),
                        color = if (cacheCleared) Color(pal.accent) else Color(pal.textMuted),
                        fontSize = fsp(11.2f)
                    )
                }
                TextButton(onClick = {
                    BrowserPageReader.clearCache()
                    cacheCleared = true
                    tick++
                }) { Text("Clear browser cache", color = Color(pal.accent), fontWeight = FontWeight.Bold, fontSize = fsp(12.5f)) }
            }
        }

        SysCard(title = "Backup & export", icon = DarlexIcons.Download) {
            SysActionRow(DarlexIcons.Download, "Export backup (.json)", "Chats, prompts, saved replies and settings — API key excluded") {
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
    }
}

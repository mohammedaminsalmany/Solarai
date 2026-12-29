@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.darlex.workspace.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.darlex.workspace.AiClient
import app.darlex.workspace.DarlexChat
import app.darlex.workspace.DarlexUiState
import app.darlex.workspace.DarlexViewModel
import app.darlex.workspace.InAppBrowserUi
import app.darlex.workspace.ChatArchive
import app.darlex.workspace.QuickActionBridge
import app.darlex.workspace.QuickActions
import app.darlex.workspace.SettingsNav
import app.darlex.workspace.SolarTabs
import app.darlex.workspace.SolarNavMotion
import app.darlex.workspace.SolarNotifier
import app.darlex.workspace.Tools
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent
import app.darlex.workspace.TaskSounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun pageTitle(page: String): String = when (page) {
    "saved" -> "Saved Replies"
    "prompts" -> "Prompt Library"
    "search" -> "Search"
    "stats" -> "Statistics"
    "tools" -> "Tools"
    "settings" -> "Settings"
    // v2.9.0 — Settings section sub-pages
    "connectors" -> "Connectors"
    "permissions" -> "Permissions"
    "messaging_channels" -> "Messaging channels"
    "notifications" -> "Notifications"
    "browser_settings" -> "Browser"
    "voice" -> "Voice"
    "call_assistant" -> "Call assistant"
    "app_lock" -> "App lock"
    // v2.9.8 — on-device memory
    "memory" -> "Memory"
    // (v3.1.0 — the "account" route was removed together with the account & profile system.)
    "data_controls" -> "Data controls"
    "report_issue" -> "Report an issue"
    "help_support" -> "Help & support"
    "legal_info" -> "Legal info"
    // v2.9.1 — devices, shopping, wallet, archived chats, storage & data
    "devices" -> "Devices"
    "shopping" -> "Shopping"
    "wallet" -> "Wallet"
    "archived_chats" -> "Archived chats"
    "storage_data" -> "Storage & data"
    else -> "Chat"
}

@Composable
fun DarlexRoot() {
    val vm: DarlexViewModel = viewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val voice = rememberVoiceController()
    // v2.5.2 — full-screen animated coral Solar splash, shown once per launch on top of the whole
    // app (including status/navigation bars) and unmounted completely once its exit fade ends.
    var splashVisible by rememberSaveable { mutableStateOf(true) }

    Box(modifier = Modifier.fillMaxSize()) {
    DarlexTheme(ui.store.settings) {
        val pal = LocalPal.current
        val view = LocalView.current
        val ctx = LocalContext.current
        val settings = ui.store.settings
        val keyboard = LocalSoftwareKeyboardController.current
        // v2.9.10 — per-task UI sounds mirror the persisted Task sounds switch (OFF by default);
        // the SoundPool is created lazily on the first allowed cue and released with the root.
        SideEffect { TaskSoundController.setEnabled(settings.taskSoundsEnabled) }
        DisposableEffect(Unit) {
            TaskSoundController.setEnabled(ui.store.settings.taskSoundsEnabled)
            onDispose { TaskSoundController.release() }
        }

        // Full-screen history / menu overlay (replaces the old side drawer + tab bar)
        var historyOpen by remember { mutableStateOf(false) }
        // Composer `+` slide-up sheet (2.2.8) — hoisted here so its overlay sits above the top chrome.
        var plusSheetOpen by remember { mutableStateOf(false) }
        // v2.7.2 — full-screen in-app Solar camera (replaces the OS camera app).
        var cameraOpen by remember { mutableStateOf(false) }
        // v3.3.3 — hoisted above the settings-layer AnimatedContent so Settings keeps its exact
        // scroll offset when entering a sub-page and popping back (the AnimatedContent disposes
        // the outgoing SettingsScreen, which would otherwise drop a local rememberScrollState).
        val settingsScrollState = rememberScrollState()
        val rootScope = rememberCoroutineScope()
        // v3.0.0 — launcher-shortcut Voice input request counter passed down to ChatScreen.
        var voiceTrigger by remember { mutableStateOf(0) }
        // v3.2.0 — OS launcher long-press shortcuts and home screen widget actions: New chat
        // (fresh chat, keyboard closed), News (Daily News tab — replaces the removed AI-call action),
        // Voice input (composer mic), Take photo (in-app CameraX camera).
        val quickAction by QuickActionBridge.pending.collectAsStateWithLifecycle()
        LaunchedEffect(quickAction) {
            val action = quickAction ?: return@LaunchedEffect
            QuickActionBridge.consume()
            when (action) {
                QuickActions.ACTION_NEW_CHAT -> {
                    historyOpen = false
                    cameraOpen = false
                    try { keyboard?.hide() } catch (_: Throwable) {}
                    vm.newChat()
                }
                QuickActions.ACTION_NEWS -> {
                    historyOpen = false
                    cameraOpen = false
                    try { keyboard?.hide() } catch (_: Throwable) {}
                    vm.setTab(SolarTabs.NEWS)
                }
                QuickActions.ACTION_TAKE_PHOTO -> {
                    historyOpen = false
                    cameraOpen = false
                    vm.setTab(SolarTabs.CHAT)
                    vm.setPage("chat")
                    cameraOpen = true
                }
                QuickActions.ACTION_VOICE_INPUT -> {
                    historyOpen = false
                    cameraOpen = false
                    if (ui.page != "chat") vm.setPage("chat")
                    vm.setTab(SolarTabs.CHAT)
                    voiceTrigger += 1
                }
            }
        }

        // v2.7.2 — Gallery button inside the in-app camera: closes the camera and opens
        // Solar's existing Android Photo Picker, importing through the same pipeline.
        val cameraGalleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                rootScope.launch {
                    vm.setReviewingFiles(true)
                    try {
                        val img = withContext(Dispatchers.IO) {
                            val rawName = try { FileIo.displayName(ctx, uri) } catch (_: Exception) { "" }
                            val nice = if (rawName.isBlank() || !rawName.contains('.')) {
                                "Photo_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".jpg"
                            } else rawName
                            ImageIo.importImage(ctx, uri, nice)
                        }
                        if (img != null) vm.addImageAttachment(img) else vm.notify("Couldn't read that photo.", "error")
                    } finally {
                        vm.setReviewingFiles(false)
                    }
                }
            }
        }

        // v2.8.0 — device connection: ONLY on-demand runtime permissions. The ViewModel raises a
        // DevicePermissionRequest for the exact permissions the requested device action needs
        // (call → CALL_PHONE, calendar → READ_CALENDAR, …) and this launcher shows the system
        // prompt at that moment. Nothing is ever requested on app launch.
        val devicePermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { granted -> vm.onDevicePermissionsResult(granted) }
        LaunchedEffect(ui.devicePermissionRequest?.id) {
            val req = ui.devicePermissionRequest ?: return@LaunchedEffect
            try {
                devicePermissionLauncher.launch(req.permissions.toTypedArray())
            } catch (_: Throwable) {
                vm.onDevicePermissionsResult(emptyMap())
            }
        }

        val density = LocalDensity.current
        val imeOpen = WindowInsets.ime.getBottom(density) > 0

        // v2.9.0 — App lock lifecycle + background reply notifications: ON_STOP remembers when
        // the app left the foreground (for the lock timeout) and ON_START re-checks it.
        val lifecycleOwner = LocalLifecycleOwner.current
        var appVisible by remember { mutableStateOf(true) }
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        appVisible = true
                        vm.onAppForegrounded()
                    }
                    Lifecycle.Event.ON_STOP -> {
                        appVisible = false
                        vm.onAppBackgrounded()
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        // Status/navigation bar icon tint follows the active theme — and stays dark during the
        // bright coral splash (v2.5.2) so the time/battery icons remain readable on coral.
        LaunchedEffect(pal.isLight, splashVisible) {
            try {
                val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
                val controller = WindowCompat.getInsetsController(window, view)
                val darkIcons = pal.isLight || splashVisible
                controller.isAppearanceLightStatusBars = darkIcons
                controller.isAppearanceLightNavigationBars = darkIcons
            } catch (_: Throwable) {}
        }

        // Auto-speak the finished reply when enabled.
        var prevGenerating by remember { mutableStateOf(false) }
        LaunchedEffect(ui.generating) {
            if (prevGenerating && !ui.generating) {
                val msgs = vm.messages(ui)
                val idx = msgs.indexOfLast { it.role == "ai" && !it.error && it.content.isNotBlank() }
                // v2.9.0 — Reply finished alerts: post a real local notification when the app is
                // in the background and Notifications → Notifications enabled + Reply alerts are on.
                if (!appVisible && settings.notifications.enabled && settings.notifications.replyAlerts && idx >= 0) {
                    val m = msgs[idx]
                    val body = if (ui.incognito && settings.notifications.anonymousReminder) {
                        "New reply is ready."
                    } else {
                        Tools.stripForSpeech(m.content).replace('\n', ' ').trim().take(140).ifBlank { "Your reply is ready." }
                    }
                    SolarNotifier.notifyReplyDone(ctx, body)
                }
                // v2.9.3 — replies are NEVER read aloud automatically unless the user explicitly
                // turned on Read replies aloud (settings.autoSpeak, off by default and migrated
                // off for existing installs). Tapping Read aloud on a message always works.
                if (idx >= 0 && settings.autoSpeak && voice.isReady) {
                    val m = msgs[idx]
                    val targetKey = when {
                        ui.incognito -> "incognito"
                        !settings.saveHistory -> "ephemeral"
                        else -> "chat:${ui.store.activeChatId}"
                    }
                    val key = "$targetKey:$idx"
                    voice.onFinish = { vm.setSpeakingKey(null) }
                    val ok = voice.speak(
                        Tools.stripForSpeech(m.content),
                        settings.voiceRate, settings.voicePitch, settings.voiceVolume, key
                    )
                    if (ok) vm.setSpeakingKey(key)
                }
            }
            prevGenerating = ui.generating
        }

        // v2.3.5 — never show the Prompt Library while advancedUnlocked is false.
        // v2.4.1 — the Tools page is hidden the same way, and the Shortcuts page no longer exists.
        LaunchedEffect(ui.page, ui.store.settings.advancedUnlocked) {
            val unlocked = ui.store.settings.advancedUnlocked
            if (ui.page == "shortcuts" ||
                ((ui.page == "prompts" || ui.page == "tools") && !unlocked)
            ) vm.setPage("chat")
        }

        // v2.7.0 — the full-screen welcome flow handles its own Back (previous poster / skip).
        BackHandler(enabled = splashVisible || ui.appLockLocked || ui.paletteOpen || plusSheetOpen || historyOpen || cameraOpen || ui.generating || ui.page != "chat" || ui.editingIndex >= 0 || ui.tab != SolarTabs.CHAT) {
            when {
                splashVisible -> Unit
                ui.appLockLocked -> Unit
                cameraOpen -> cameraOpen = false
                ui.paletteOpen -> vm.showPalette(false)
                plusSheetOpen -> plusSheetOpen = false
                historyOpen -> historyOpen = false
                ui.generating -> vm.stopGeneration()
                ui.editingIndex >= 0 -> vm.cancelEdit()
                ui.page != "chat" -> vm.backPage()
                ui.tab != SolarTabs.CHAT -> vm.setTab(SolarTabs.CHAT)
            }
        }

        Box(modifier = Modifier.fillMaxSize().background(Color(pal.bg))) {
            // v3.2.0 — minimalist 4-tab bottom bar host: Chat (base layer, so modal sub-pages
            // peek over the dimmed chat exactly like a FlatModalSheet does) · News · Ideas · Tasks.
            val tabBarVisible = SolarTabs.shouldShowTabBar(
                page = ui.page,
                imeOpen = imeOpen,
                onboardingOpen = ui.onboardingOpen,
                cameraOpen = cameraOpen,
                historyOpen = historyOpen,
                inAppBrowserOpen = ui.inAppBrowser != null,
                plusSheetOpen = plusSheetOpen,
                splashVisible = splashVisible,
                appLockLocked = ui.appLockLocked
            )
            CompositionLocalProvider(LocalTabBarInset provides if (tabBarVisible) SolarTabs.BAR_HEIGHT_DP.dp else 0.dp) {
                // v3.3.0 — app-wide motion: top-level tabs (Chat · News · Ideas · Tasks) cross-fade
                // with a small directional horizontal slide that follows the tab order.
                AnimatedContent(
                    targetState = SolarTabs.normalize(ui.tab),
                    transitionSpec = { SolarNavMotion.tabTransition(initialState, targetState) },
                    label = "rootTabs"
                ) { tab ->
                    when (SolarTabs.normalize(tab)) {
                        SolarTabs.NEWS -> NewsScreen(vm, ui)
                        SolarTabs.IDEAS -> IdeasScreen(vm, ui)
                        SolarTabs.TASKS -> TasksScreen(vm, ui)
                        else -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                ChatScreen(vm, ui, voice, voiceTrigger = voiceTrigger, onOpenPlus = { plusSheetOpen = true }, plusOpen = plusSheetOpen)
                                FloatingChatChrome(
                                    vm = vm,
                                    ui = ui,
                                    onMenu = {
                                        keyboard?.hide()
                                        historyOpen = true
                                    },
                                    modifier = Modifier.align(Alignment.TopCenter)
                                )
                            }
                        }
                    }
                }
            }
            if (tabBarVisible) {
                SolarTabBar(
                    current = ui.tab,
                    onSelect = { tab ->
                        try { keyboard?.hide() } catch (_: Throwable) {}
                        vm.setTab(tab)
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            // Modal sub-pages (Saved, Prompts, Search, Stats, Tools) —
            // same rounded 38dp sheet family over a dimmed chat peek. Settings and EVERY
            // Settings sub-page (v2.9.1) are NOT modal sheets: they render as true full-screen
            // pages below with no rounded top corners and no dimmed scrim gap.
            val fullScreenSettings = SettingsNav.isFullScreenSettingsPage(ui.page, ui.returnPage)
            val modalSubOpen = ui.page != "chat" && !fullScreenSettings
            var lastSubPage by remember { mutableStateOf("saved") }
            if (modalSubOpen) lastSubPage = ui.page

            AnimatedVisibility(
                visible = modalSubOpen,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(flatSheetScrimColor())
                        .pointerInput(Unit) { detectTapGestures { vm.backPage() } }
                )
            }
            AnimatedVisibility(
                visible = modalSubOpen,
                enter = slideInVertically(tween(280), initialOffsetY = { it }) + fadeIn(tween(200)),
                exit = slideOutVertically(tween(240), targetOffsetY = { it }) + fadeOut(tween(160)),
                modifier = Modifier.fillMaxSize()
            ) {
                val page = if (modalSubOpen) ui.page else lastSubPage
                SubPageScaffold(vm, ui, page) {
                    when (page) {
                        "saved" -> SavedScreen(vm, ui)
                        "prompts" -> if (ui.store.settings.advancedUnlocked) PromptsScreen(vm, ui)
                        "search" -> SearchScreen(vm, ui)
                        "stats" -> StatsScreen(vm, ui)
                        // v2.4.1 — Tools is hidden unless advancedUnlocked is true.
                        "tools" -> if (ui.store.settings.advancedUnlocked) ToolsScreen(vm, ui)
                    }
                }
            }

            // Full-screen Settings layer (v3.3.0 AnimatedContent): Settings itself and EVERY
            // Settings sub-page (Memory, Call assistant, Search, Saved, Stats, …) share one
            // springy push-in-from-right / pop-out-to-right transition — no rounded sheet
            // corners, no scrim, no grabber.
            val rtlLayout = LocalLayoutDirection.current == LayoutDirection.Rtl
            val settingsSubVisible = ui.page != "settings" && fullScreenSettings
            var lastSettingsSub by remember { mutableStateOf("connectors") }
            if (settingsSubVisible) lastSettingsSub = ui.page
            val settingsLayerPage: String? = when {
                ui.page == "settings" -> "settings"
                settingsSubVisible -> ui.page
                else -> null
            }
            AnimatedContent(
                targetState = settingsLayerPage,
                transitionSpec = { SolarNavMotion.settingsLayerTransition(initialState, targetState) },
                modifier = Modifier.fillMaxSize(),
                label = "settingsLayer"
            ) { layerPage ->
                when (layerPage) {
                    "settings" -> {
                        SubPageScaffold(vm, ui, "settings", fullScreen = true) {
                            SettingsScreen(vm, ui, voice, scrollState = settingsScrollState)
                        }
                    }
                    null -> Unit
                    else -> {
                        val page = layerPage
                        SubPageScaffold(vm, ui, page, fullScreen = true) {
                            when (page) {
                                "connectors" -> ConnectorsScreen(vm, ui)
                                "permissions" -> PermissionsScreen(vm, ui)
                                "messaging_channels" -> MessagingChannelsScreen(vm, ui)
                                "notifications" -> NotificationsScreen(vm, ui)
                                "browser_settings" -> BrowserSettingsScreen(vm, ui)
                                "voice" -> VoiceScreen(vm, ui, voice)
                                "call_assistant" -> CallAssistantScreen(vm, ui)
                                "app_lock" -> AppLockScreen(vm, ui)
                                "memory" -> MemoryScreen(vm, ui)
                                "devices" -> DevicesScreen(vm, ui)
                                "shopping" -> ShoppingScreen(vm, ui)
                                "wallet" -> WalletScreen(vm, ui)
                                "archived_chats" -> ArchivedChatsScreen(vm, ui)
                                "storage_data" -> StorageDataScreen(vm, ui)
                                "data_controls" -> DataControlsScreen(vm, ui)
                                "report_issue" -> ReportIssueScreen(vm, ui)
                                "help_support" -> HelpSupportScreen(vm, ui)
                                "legal_info" -> LegalInfoScreen(vm, ui)
                                "search" -> SearchScreen(vm, ui)
                                "saved" -> SavedScreen(vm, ui)
                                "stats" -> StatsScreen(vm, ui)
                            }
                        }
                    }
                }
            }

            // Composer `+` slide-up modal sheet (2.2.8) — floats above chat,
            // top chrome and sub-pages; v2.3.9 compact wrap-content height.
            ComposerPlusSheet(
                visible = plusSheetOpen,
                onDismiss = { plusSheetOpen = false },
                vm = vm,
                ui = ui,
                onOpenCamera = { cameraOpen = true }
            )

            // Full-screen Drawer / History overlay — smoothly slides in from the left with a
            // dimmed scrim fade underneath (v3.3.0).
            AnimatedVisibility(
                visible = historyOpen,
                enter = fadeIn(tween(SolarMotion.FADE_MS)),
                exit = fadeOut(tween(SolarMotion.FADE_MS)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)))
            }
            AnimatedVisibility(
                visible = historyOpen,
                enter = slideInHorizontally(SolarMotion.SlideTweenOffset, initialOffsetX = { -it }) + fadeIn(tween(SolarMotion.FADE_MS)),
                exit = slideOutHorizontally(SolarMotion.SlideTweenOffset, targetOffsetX = { -it }) + fadeOut(tween(SolarMotion.FADE_MS)),
                modifier = Modifier.fillMaxSize()
            ) {
                HistoryOverlay(
                    vm = vm,
                    ui = ui,
                    onClose = { historyOpen = false },
                    onNavigate = { page ->
                        historyOpen = false
                        vm.setPage(page)
                    },
                    onNewChat = {
                        historyOpen = false
                        vm.newChat()
                    }
                )
            }

            // v2.7.2 — full-screen in-app Solar camera (CameraX viewfinder, in-app review,
            // flat Solar header/cards). Floats above chat, chrome, sheet and history overlay.
            AnimatedVisibility(
                visible = cameraOpen,
                enter = fadeIn(tween(200)) + slideInVertically(tween(240), initialOffsetY = { it / 14 }),
                exit = fadeOut(tween(160)),
                modifier = Modifier.fillMaxSize()
            ) {
                InAppCameraScreen(
                    vm = vm,
                    onClose = { cameraOpen = false },
                    onOpenGallery = {
                        cameraOpen = false
                        try {
                            cameraGalleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        } catch (_: Exception) {}
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // v2.10.2 — permission-only browser control: Solar's WebView runs invisibly in a
            // 0.dp × 0.dp non-interactive offscreen container while a browser task is active.
            // There is no full-screen browser UI and no way for the user to open or browse
            // inside it — the chat bubble shows the live task card and inline permission card.
            val browserNow = ui.browser
            if (browserNow != null && !browserNow.done && !browserNow.stopped) {
                key(browserNow.sessionId) {
                    HiddenBrowserHost(vm, ui, Modifier)
                }
            }

            // v3.1.0 — the user-facing Internal In-App Browser overlay: opens whenever the user
            // taps a web link (AI reply, Sources row, extracted result link, chat card) so pages
            // open inside Solar. Separate from the hidden, permission-only browser control above.
            // v3.3.0 — slides in from the right with a fade and pops back out to the right.
            // v3.3.4 — ROOT-CAUSE FIX for "when the page is closed, the system gets confused and
            // reopens the browser page and does not allow it to be closed": the closed state
            // (browserOpen == false) used to render InAppBrowserScreen from the stale
            // lastInAppBrowser, so closing spawned a BRAND-NEW browser instance + WebView that
            // loaded the same URL again and faded IN as the final (closed) content; its × and
            // Back called closeInAppBrowser() on already-null state, so it could never close.
            // Now ONLY the open state (browserOpen == true) composes InAppBrowserScreen, and the
            // closed state composes NOTHING — the outgoing browser keeps its own composed
            // instance (shownBrowser = inAppBrowserNow ?: lastInAppBrowser) solely to animate
            // out once and is then disposed (WebView stopped/destroyed).
            val inAppBrowserNow = ui.inAppBrowser
            var lastInAppBrowser by remember { mutableStateOf<InAppBrowserUi?>(null) }
            if (inAppBrowserNow != null) lastInAppBrowser = inAppBrowserNow
            AnimatedContent(
                targetState = inAppBrowserNow != null,
                transitionSpec = { SolarNavMotion.inAppBrowserTransition(targetState) },
                modifier = Modifier.fillMaxSize(),
                label = "inAppBrowser"
            ) { browserOpen ->
                if (browserOpen) {
                    val shownBrowser = inAppBrowserNow ?: lastInAppBrowser
                    if (shownBrowser != null) {
                        InAppBrowserScreen(
                            browser = shownBrowser,
                            onClose = { vm.closeInAppBrowser() },
                            onTitle = { t -> vm.updateInAppBrowserTitle(t) },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            // v3.3.4 — the single BackHandler for the in-app browser lives inside
            // InAppBrowserScreen itself (history-aware: goBack() while possible, else close once).

            NoticeHost(
                vm, ui,
                Modifier
                    .align(Alignment.BottomCenter)
                    .imePadding()
                    .padding(start = 14.dp, end = 14.dp, bottom = if (imeOpen) 12.dp else 96.dp)
            )
        }

        // Dialogs wait until the splash has faded out so nothing pops over the coral poster.
        if (!splashVisible) {
            if (ui.paletteOpen) CommandPaletteDialog(vm, ui)
            // v2.9.0 — crash dialog and the action-approval confirmation never show over the lock.
            if (!ui.appLockLocked) {
                ui.crashLog?.let { log -> CrashDialog(log, onDismiss = { vm.dismissCrash() }, onCopy = {
                    try {
                        val cb = ctx.getSystemService(android.content.ClipboardManager::class.java)
                        cb?.setPrimaryClip(android.content.ClipData.newPlainText("Solar crash log", log))
                        // v2.4.7 — silent copy.
                    } catch (_: Exception) { }
                }) }
                // v2.9.0 — action approval: confirm a sensitive device action in chat first.
                ui.deviceConfirm?.let { req ->
                    AlertDialog(
                        onDismissRequest = { vm.cancelDeviceAction() },
                        containerColor = Color(pal.bgElevated),
                        tonalElevation = 0.dp,
                        shape = RoundedCornerShape(24.dp),
                        title = { Text("Confirm action") },
                        text = { Text(req.text) },
                        confirmButton = {
                            TextButton(onClick = { vm.confirmDeviceAction(req.id) }) {
                                Text("Run", color = Color(pal.accent))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { vm.cancelDeviceAction() }) { Text("Cancel") }
                        }
                    )
                }
            }
        }

        // v2.7.0 — full-screen animated welcome posters, shown once right after the coral
        // splash finishes fading out (first launch, or the first launch after updating).
        if (!splashVisible && ui.onboardingOpen) {
            WelcomeScreen(
                onFinish = { vm.closeOnboarding() },
                modifier = Modifier.fillMaxSize()
            )
        }

        // v2.9.0 — App lock keypad overlay (last child of the theme box → covers chat, chrome,
        // pages, notices and the welcome flow; the outer splash still sits above it).
        if (ui.appLockLocked) {
            AppLockOverlay(vm, ui, Modifier.fillMaxSize())
        }
    }

        // v2.5.2 — the real animated Solar splash sits above everything (edge-to-edge, behind the
        // system bars too) and unmounts itself after the 350 ms fade-out into the Chat screen.
        if (splashVisible) {
            SolarSplashScreen(
                onFinished = { splashVisible = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// ============================================================================
// White mist header scrim (v2.2.4)
// ============================================================================

// Light mode: soft airy white mist — 96% white at the top edge, ~84% through the
// middle of the buttons, ~40% fading past the buttons, then a 20% tail and a
// seamless melt into the canvas. Five stops keep the fade banding-free on AMOLED.
private val MistLightStops: Array<Pair<Float, Color>> = arrayOf(
    0.00f to Color(0xF5FFFFFF),
    0.42f to Color(0xD6FFFFFF),
    0.72f to Color(0x66FFFFFF),
    0.86f to Color(0x33FFFFFF),
    1.00f to Color(0x00FFFFFF)
)

/**
 * Soft vertical mist scrim drawn behind the floating top chrome (menu/back circle,
 * centered mark/title, right action) and above scrolling content. Height = status-bar
 * inset + 118dp: the gradient starts at the very top edge (status bar) and melts out
 * 118dp below the status bar. In dark/themed palettes it uses the active canvas color
 * `pal.bg` with the same alpha fade so dark themes never get a white stripe.
 *
 * Non-interactive: a plain Box with a background brush has no pointer input, so taps
 * pass straight through to the content underneath.
 */
@Composable
fun HeaderMistScrim(modifier: Modifier = Modifier, fixedHeight: Dp? = null) {
    val pal = LocalPal.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val canvas = Color(pal.bg)
    val stops: Array<Pair<Float, Color>> = if (pal.isLight) {
        MistLightStops
    } else {
        arrayOf(
            0.00f to canvas.copy(alpha = 0.96f),
            0.42f to canvas.copy(alpha = 0.80f),
            0.72f to canvas.copy(alpha = 0.36f),
            0.86f to canvas.copy(alpha = 0.18f),
            1.00f to canvas.copy(alpha = 0.00f)
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(fixedHeight ?: (statusTop + 118.dp))
            .background(Brush.verticalGradient(*stops))
    )
}

// ============================================================================
// Bottom mist / fog scrim behind the composer pill (v2.2.9)
// ============================================================================

// Mirror of the header stops, flipped vertically: transparent at the top edge
// (melting into the scrolling messages), 20% tail, 40% past the composer, 84%
// behind the composer pill, 96% white at the very bottom edge. Five stops keep
// the fade banding-free on AMOLED.
private val FooterMistLightStops: Array<Pair<Float, Color>> = arrayOf(
    0.00f to Color(0x00FFFFFF),
    0.14f to Color(0x33FFFFFF),
    0.28f to Color(0x66FFFFFF),
    0.58f to Color(0xD6FFFFFF),
    1.00f to Color(0xF5FFFFFF)
)

/**
 * Soft mist scrim drawn behind the floating bottom composer pill and above the
 * scrolling chat. Height = bottom inset (navigation bar or IME, whichever is
 * taller) + 108dp so it always sits right beneath and behind the composer
 * capsule, including while the keyboard is open. In dark/themed palettes it
 * fades `pal.bg` with the same alpha curve so dark themes never get a white
 * stripe. Zero shadows, zero borders. Non-interactive: no pointer input, so
 * taps pass straight through to the message list underneath.
 */
@Composable
fun FooterMistScrim(modifier: Modifier = Modifier, fixedHeight: Dp? = null) {
    val pal = LocalPal.current
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeBottom = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val bottomInset = if (imeBottom > navBottom) imeBottom else navBottom
    val canvas = Color(pal.bg)
    val stops: Array<Pair<Float, Color>> = if (pal.isLight) {
        FooterMistLightStops
    } else {
        arrayOf(
            0.00f to canvas.copy(alpha = 0.00f),
            0.14f to canvas.copy(alpha = 0.18f),
            0.28f to canvas.copy(alpha = 0.36f),
            0.58f to canvas.copy(alpha = 0.80f),
            1.00f to canvas.copy(alpha = 0.96f)
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(fixedHeight ?: (bottomInset + 108.dp))
            .background(Brush.verticalGradient(*stops))
    )
}

// ============================================================================
// Floating chrome shared pieces
// ============================================================================

@Composable
fun FloatingCircleButton(
    @DrawableRes icon: Int,
    desc: String,
    size: Dp = 48.dp,
    iconSize: Dp = 22.dp,
    container: Color? = null,
    tint: Color? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    Surface(
        onClick = onClick,
        shape = CircleShape,
        // Default fill is soft flat gray (v2.3.1) — same tone as the header capsule.
        color = container ?: Color(pal.bgTertiary),
        contentColor = tint ?: Color(pal.text),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier.size(size).pressScale(0.93f)
    ) {
        Box(contentAlignment = Alignment.Center) {
            SolarIcon(icon, desc, Modifier.size(iconSize), tint = tint ?: Color(pal.text))
        }
    }
}

@Composable
private fun FloatingChatChrome(
    vm: DarlexViewModel,
    ui: DarlexUiState,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val soundCtx = LocalContext.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Top-left (v3.0.0): 2-line Solar stroke menu button -> full-screen History sheet
        Box(modifier = Modifier.width(48.dp), contentAlignment = Alignment.CenterStart) {
            FloatingCircleButton(
                icon = DarlexIcons.MenuLines,
                desc = "Open chat history and menu",
                size = 48.dp,
                iconSize = 24.dp,
                onClick = { TaskSoundController.play(soundCtx, TaskSoundEvent.TAP); onMenu() }
            )
        }

        // Top-center: compact Solar icon with the live status capsule beneath it
        // (v2.4.0, v2.4.1). Idle: the app name "Solar". While generating: the live
        // model-agnostic status (Thinking…, Processing…, Searching web…,
        // Reconnecting…, Retrying in Ns…, Writing…); connection states read
        // "Thinking…" (v2.4.1) with a tiny pulsing accent dot that appears only
        // while active. No model or provider name is ever shown in the capsule.
        // v2.4.8 — no enabled-status pill (Incognito / Temporary) is shown below the capsule.
        val msgs = vm.messages(ui)

        // Brief "Failed" flash (~2 s) when a reply ends in an error, then "Solar".
        var failedFlash by remember { mutableStateOf(false) }
        var prevGenerating by remember { mutableStateOf(false) }
        LaunchedEffect(ui.generating) {
            if (prevGenerating && !ui.generating) {
                val lastAi = vm.messages(ui).lastOrNull { it.role == "ai" }
                if (lastAi?.error == true) {
                    failedFlash = true
                    delay(2000)
                    failedFlash = false
                }
            }
            prevGenerating = ui.generating
        }

        val streamingHasContent = ui.generating && msgs.lastOrNull()?.content?.isNotEmpty() == true
        val capsuleText = when {
            failedFlash && !ui.generating -> "Failed"
            ui.listening -> "Listening…"
            ui.generating -> AiClient.capsuleStatus(ui.streamingStatus, streamingHasContent)
            // v3.4.0 — while an attached file / PDF / photo is being analyzed (reviewingFiles),
            // the capsule names the step: "Reading PDF…", "Scanning file…", "Reading image…".
            ui.reviewingFiles && !ui.streamingStatus.isNullOrBlank() -> AiClient.conciseStatus(ui.streamingStatus)
            else -> "Solar"
        }
        // v2.8.1 — map the live status capsule + ViewModel flags to the exact header icon, in
        // strict priority order: anonymous (spy) > listening (cupped hands + sound waves) >
        // deviceActive (device phone) > creatingImage (painter) > readingPages (open paper) >
        // searching (detective magnifier) > reviewingFiles (files glasses) > writing (laptop) >
        // thinking (thinking pose) > idle.
        val markState = brandMarkState(
            generating = ui.generating,
            streamingStatus = ui.streamingStatus,
            capsuleLabel = capsuleText,
            anonymous = ui.incognito,
            creatingImage = ui.creatingImage,
            readingPages = ui.readingPages,
            reviewingFiles = ui.reviewingFiles,
            writing = ui.writing,
            deviceActive = ui.deviceActive,
            listening = ui.listening
        )
        val searchingWeb = markState == BrandMarkState.SEARCHING
        val readingNow = markState == BrandMarkState.READING_PAGES
        val writingNow = markState == BrandMarkState.WRITING
        val thinkingNow = markState == BrandMarkState.THINKING
        val deviceNow = markState == BrandMarkState.DEVICE
        val listeningNow = markState == BrandMarkState.LISTENING

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f)
        ) {
            // v2.4.4 — the icon itself is completely stationary (container, background and head
            // never move); only the character's eyes and smile animate on the frame clock, so it
            // stays lively even when Android animations are off. Active = the detective
            // magnifying-glass state, with a wider/faster sweep while searching the web.
            // v2.4.6 — tapping the icon toggles anonymous (spy) chat mode with no ripple
            // (indication = null): the spy Fedora + Wayfarer sunglasses icon replaces the normal
            // icon and stays visible while generating; the accessibility label flips with it.
            // v2.5.5 — creatingImage shows the beret painter + paintbrush + palette icon while
            // the AI is creating an SVG image; priority stays anonymous (spy) > creatingImage
            // (painter) > reviewingFiles (files) > generating/searching (detective) > idle.
            val brandDesc = if (ui.incognito) "Exit anonymous chat mode" else "Enter anonymous chat mode"
            DarlexBrandMark(size = 31.dp, iconSize = 16.dp, radius = 9.dp, active = ui.generating, searching = searchingWeb, reviewingFiles = ui.reviewingFiles, creatingImage = ui.creatingImage, writing = writingNow, readingPages = readingNow, thinking = thinkingNow, deviceActive = deviceNow, listening = listeningNow, anonymous = ui.incognito, contentDescription = brandDesc, onClick = { vm.toggleIncognito() })
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .widthIn(max = 170.dp)
                    .background(
                        if (pal.isLight) Color(pal.bgTertiary) else Color(pal.bgElevated),
                        RoundedCornerShape(50)
                    )
                    .animateContentSize(animationSpec = SolarMotion.GentleSpringSize)
                    .padding(horizontal = 10.dp, vertical = 2.5.dp)
            ) {
                AnimatedVisibility(
                    visible = ui.generating || ui.listening,
                    enter = fadeIn(tween(160)) + expandHorizontally(tween(200)),
                    exit = fadeOut(tween(120)) + shrinkHorizontally(tween(180))
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val pulse = rememberInfiniteTransition(label = "capsuleDot")
                        val dotAlpha by pulse.animateFloat(
                            initialValue = 0.25f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(620),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "capsuleDotAlpha"
                        )
                        Box(
                            Modifier
                                .size(6.dp)
                                .background(Color(pal.accent).copy(alpha = dotAlpha), CircleShape)
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                }
                AnimatedContent(
                    targetState = capsuleText,
                    transitionSpec = {
                        ContentTransform(
                            targetContentEnter = fadeIn(tween(SolarMotion.FADE_MS)) + scaleIn(initialScale = 0.92f, animationSpec = SolarMotion.SnappySpring),
                            initialContentExit = fadeOut(tween(SolarMotion.FADE_MS)),
                            sizeTransform = SizeTransform(clip = false)
                        )
                    },
                    contentAlignment = Alignment.Center,
                    label = "capsuleText"
                ) { text ->
                    Text(
                        text,
                        color = if (text == "Failed") Color(pal.danger) else Color(pal.text),
                        fontSize = fsp(10.5f),
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Top-right (v3.2.0): just the New chat pen button — the AI-call button was removed.
        Box(modifier = Modifier.width(48.dp), contentAlignment = Alignment.CenterEnd) {
            FloatingCircleButton(
                icon = DarlexIcons.PenRound,
                desc = "New chat",
                size = 48.dp,
                iconSize = 24.dp,
                onClick = { vm.newChat() }
            )
        }
    }
}

// ============================================================================
// Sub-pages rendered as flat modal pages — 38dp rounded top sheet over a
// dimmed chat peek, centered grabber, back/new-chat circles and mist header.
// ============================================================================

@Composable
private fun SubPageScaffold(
    vm: DarlexViewModel,
    ui: DarlexUiState,
    page: String,
    fullScreen: Boolean = false,
    content: @Composable () -> Unit
) {
    val pal = LocalPal.current
    if (fullScreen) {
        // True full-screen page (Settings and every Settings sub-page): edge-to-edge flat
        // canvas, no rounded top corners, no dim scrim and no grabber. v3.3.3 — the page
        // content fills the whole screen and scrolls underneath a floating foggy header:
        // solid pal.bg behind the status bar + 44 dp title row, then a 28 dp top-down fog fade
        // (the mirror of SolarTabBar's bottom fog). imePadding keeps the page above the
        // keyboard; scroll containers add LocalPageHeaderInset to their top padding.
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        FoggyHeaderPage(
            modifier = Modifier.fillMaxSize().background(Color(pal.bg)).imePadding(),
            initialHeaderHeight = statusTop + 44.dp,
            header = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp)
                        .height(44.dp)
                ) {
                    FloatingCircleButton(
                        icon = DarlexIcons.ArrowLeft,
                        desc = if (page == "settings") "Back to chat" else "Back to settings",
                        size = 42.dp,
                        iconSize = 20.dp,
                        container = Color(pal.bgTertiary),
                        modifier = Modifier.align(Alignment.CenterStart),
                        onClick = { if (page == "settings") vm.setPage("chat") else vm.backPage() }
                    )
                    Text(
                        pageTitle(page),
                        color = Color(pal.text),
                        fontSize = fsp(17f),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
            },
            content = { topInset ->
                CompositionLocalProvider(LocalPageHeaderInset provides topInset) {
                    Box(modifier = Modifier.fillMaxSize()) { content() }
                }
            }
        )
        return
    }
    // Solar 3.4.2 — floating detached rounded modal page: inset from ALL four screen edges
    // (visible scrim around it), all four corners on the 34 dp reference curve, thin centered
    // grabber, lifted above the gesture bar / keyboard. Dragging the grabber down dismisses
    // (vm.backPage()) with the same 18 % / 120 dp threshold as every other sheet.
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val sheetDrag = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableIntStateOf(1) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .padding(
                start = FlatSheetMetrics.SIDE_MARGIN_DP.dp,
                end = FlatSheetMetrics.SIDE_MARGIN_DP.dp,
                top = FlatSheetMetrics.TOP_MARGIN_DP.dp,
                bottom = FlatSheetMetrics.BOTTOM_MARGIN_DP.dp
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = flatSheetShape(),
            color = flatSheetSurfaceColor(),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(FlatSheetMetrics.TALL_HEIGHT_FRACTION)
                .onSizeChanged { sheetHeightPx = it.height.coerceAtLeast(1) }
                .graphicsLayer { translationY = sheetDrag.value }
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // White mist header fade behind the grabber + title chrome.
                HeaderMistScrim(
                    modifier = Modifier.align(Alignment.TopCenter),
                    fixedHeight = 106.dp
                )
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragCancel = {
                                        scope.launch { sheetDrag.animateTo(0f, tween(180, easing = FastOutSlowInEasing)) }
                                    },
                                    onDragEnd = {
                                        if (sheetDrag.value > sheetHeightPx * FlatSheetMetrics.DISMISS_DRAG_FRACTION ||
                                            sheetDrag.value > with(density) { FlatSheetMetrics.DISMISS_DRAG_DP.dp.toPx() }
                                        ) {
                                            scope.launch {
                                                sheetDrag.snapTo(0f)
                                                vm.backPage()
                                            }
                                        } else {
                                            scope.launch { sheetDrag.animateTo(0f, tween(180, easing = FastOutSlowInEasing)) }
                                        }
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        scope.launch { sheetDrag.snapTo((sheetDrag.value + dragAmount).coerceAtLeast(0f)) }
                                    }
                                )
                            }
                    ) {
                        FlatSheetHandle()
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(44.dp)
                    ) {
                        FloatingCircleButton(
                            icon = DarlexIcons.ArrowLeft,
                            desc = if (ui.returnPage == "settings") "Back to settings" else "Back to chat",
                            size = 42.dp,
                            iconSize = 20.dp,
                            container = Color(pal.bgTertiary),
                            modifier = Modifier.align(Alignment.CenterStart),
                            onClick = { vm.backPage() }
                        )
                        Text(
                            pageTitle(page),
                            color = Color(pal.text),
                            fontSize = fsp(17f),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        FloatingCircleButton(
                            icon = DarlexIcons.ChatPlus,
                            desc = "New chat",
                            size = 42.dp,
                            iconSize = 20.dp,
                            container = Color(pal.bgTertiary),
                            modifier = Modifier.align(Alignment.CenterEnd),
                            onClick = { vm.newChat(); vm.setPage("chat") }
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) { content() }
                }
            }
        }
    }
}

// ============================================================================
// v3.3.3 — silky top-down fog fade for non-home page headers
// ============================================================================

/**
 * Solar 3.3.3 — top inset reserved by SubPageScaffold's floating foggy header (measured header
 * height including the status bar plus the 28 dp fog band). Scroll containers inside a
 * full-screen Settings page add this to their top padding so the first card starts below the
 * fog while scrolled content passes smoothly underneath it. 0.dp outside a full-screen page.
 */
val LocalPageHeaderInset = compositionLocalOf { 0.dp }

/**
 * Solar 3.3.3 — silky top-down fog fade behind a floating non-home page header.
 *
 * Mirrors SolarTabBar's bottom fog gradient flipped vertically: solid `pal.bg` at the top edge
 * behind the status bar & header controls, then `bg@0.88` → `bg@0.55` → `Color.Transparent`
 * fading softly over the 28 dp fog band below the header. Scrolling content passes underneath
 * and melts into the mist instead of cutting off at a hard line — no 1 dp hairline border.
 * Non-interactive: a plain Box with a background brush takes no pointer input, so taps pass
 * straight through to the content underneath.
 */
@Composable
fun HeaderFogFade(
    headerHeight: Dp,
    modifier: Modifier = Modifier
) {
    val bg = Color(LocalPal.current.bg)
    Column(modifier = modifier.fillMaxWidth()) {
        // Solid canvas behind the status bar & header controls.
        Box(modifier = Modifier.fillMaxWidth().height(headerHeight).background(bg))
        // 28 dp top-down fog band: exact pal.bg → 88% → 55% → transparent.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(SolarTabs.HEADER_FOG_DP.dp)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to bg,
                            0.35f to bg.copy(alpha = 0.88f),
                            0.70f to bg.copy(alpha = 0.55f),
                            1.00f to Color.Transparent
                        )
                    )
                )
        )
    }
}

/**
 * Solar 3.3.3 — shared host for every non-home page header (News, Ideas, Tasks, Settings and
 * all Settings sub-pages). The page content fills the whole canvas and scrolls underneath the
 * floating foggy header; [header] is measured so the solid fog block, the 28 dp fog band and
 * the content's top inset always fit the real header height (font scale, insets). [content]
 * receives the total top inset (header height + fog band) for its content padding.
 */
@Composable
fun FoggyHeaderPage(
    modifier: Modifier = Modifier,
    initialHeaderHeight: Dp = 0.dp,
    header: @Composable () -> Unit,
    content: @Composable (topInset: Dp) -> Unit
) {
    val bg = Color(LocalPal.current.bg)
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(initialHeaderHeight) }
    Box(modifier = modifier.fillMaxSize().background(bg)) {
        content(headerHeight + SolarTabs.HEADER_FOG_DP.dp)
        HeaderFogFade(
            headerHeight = headerHeight,
            modifier = Modifier.align(Alignment.TopCenter)
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
        ) {
            header()
        }
    }
}

// ============================================================================
// Full-screen Drawer / History overlay
// ============================================================================

@Composable
private fun HistoryOverlay(
    vm: DarlexViewModel,
    ui: DarlexUiState,
    onClose: () -> Unit,
    onNavigate: (String) -> Unit,
    onNewChat: () -> Unit
) {
    val pal = LocalPal.current
    val settings = ui.store.settings
    val clipboard = LocalClipboardManager.current
    var searchOpen by remember { mutableStateOf(ui.historyQuery.isNotEmpty()) }
    var filterOpen by remember { mutableStateOf(false) }
    var pinnedOnly by remember { mutableStateOf(false) }
    var renameChat by remember { mutableStateOf<DarlexChat?>(null) }
    var tagChat by remember { mutableStateOf<DarlexChat?>(null) }
    var deleteChat by remember { mutableStateOf<DarlexChat?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    val allTags = remember(ui.store.chats) { ui.store.chats.flatMap { it.tags }.distinct().sorted() }
    val filterActive = ui.filterTag.isNotEmpty() || pinnedOnly
    val filteredChats = remember(ui.store.chats, ui.historyQuery, ui.filterTag, pinnedOnly) {
        ui.store.chats.filter { c ->
            // v2.9.1 — archived chats stay out of the active History list (Settings → Archived chats).
            !c.archived &&
                (!pinnedOnly || c.pinned) &&
                (ui.filterTag.isEmpty() || c.tags.contains(ui.filterTag)) &&
                (ui.historyQuery.isBlank() || c.title.contains(ui.historyQuery, ignoreCase = true) ||
                    c.messages.any { it.content.contains(ui.historyQuery, ignoreCase = true) })
        }.sortedWith(compareByDescending<DarlexChat> { it.pinned }.thenByDescending { it.updatedAt })
    }

    // Crisp blue CTA by default; the user's custom accent wins when set.
    val ctaColor = if (settings.accentCustom) Color(pal.accent) else Color(0xFF2B7FFF)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(pal.bg))
            .pointerInput(Unit) { detectTapGestures { /* consume taps so nothing passes through */ } }
    ) {
        // Subtle mist behind the overlay top bar (Search / Close), fading into the list.
        HeaderMistScrim(modifier = Modifier.align(Alignment.TopCenter))
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: airy left space, Search + Close on the right
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, top = 8.dp)
            ) {
                Spacer(Modifier.weight(1f))
                OverlayIconButton(
                    icon = DarlexIcons.Search,
                    desc = if (searchOpen) "Close chat search" else "Search chats",
                    tint = if (searchOpen) Color(pal.accent) else Color(pal.text)
                ) {
                    searchOpen = !searchOpen
                    if (!searchOpen) vm.setHistoryQuery("")
                }
                Spacer(Modifier.width(2.dp))
                OverlayIconButton(
                    icon = DarlexIcons.Close,
                    desc = "Close history",
                    tint = Color(pal.text),
                    onClick = onClose
                )
            }

            // Inline rounded search bar
            AnimatedVisibility(
                visible = searchOpen,
                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color(pal.bgElevated),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 14.dp, end = 6.dp)
                    ) {
                        SolarIcon(DarlexIcons.Search, null, Modifier.size(17.dp), tint = Color(pal.textMuted))
                        BasicTextField(
                            value = ui.historyQuery,
                            onValueChange = { vm.setHistoryQuery(it) },
                            singleLine = true,
                            textStyle = TextStyle(color = Color(pal.text), fontSize = fsp(14f)),
                            cursorBrush = SolidColor(Color(pal.accent)),
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 12.dp),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (ui.historyQuery.isEmpty()) {
                                        Text("Search chats…", color = Color(pal.textMuted), fontSize = fsp(14f), maxLines = 1)
                                    }
                                    inner()
                                }
                            }
                        )
                        if (ui.historyQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier.size(36.dp).clip(CircleShape).clickable { vm.setHistoryQuery("") },
                                contentAlignment = Alignment.Center
                            ) {
                                SolarIcon(DarlexIcons.Close, "Clear search", Modifier.size(15.dp), tint = Color(pal.textMuted))
                            }
                        }
                    }
                }
            }

            // Filter row: subtle Clear all on the left, funnel filter on the right
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp)
            ) {
                if (ui.store.chats.isNotEmpty()) {
                    Text(
                        "Clear all",
                        color = Color(pal.textMuted),
                        fontSize = fsp(12.5f),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { confirmClearAll = true }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    )
                }
                if (filterActive) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${if (pinnedOnly) "Pinned" else ui.filterTag}  ✕",
                        color = Color(pal.accent),
                        fontSize = fsp(12f),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .background(Color(pal.accentSoft), RoundedCornerShape(50))
                            .clickable {
                                pinnedOnly = false
                                vm.setFilterTag("")
                            }
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Box {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .clickable { filterOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        SolarIcon(
                            DarlexIcons.Filter,
                            "Filter chats",
                            Modifier.size(22.dp),
                            tint = if (filterActive) Color(pal.accent) else Color(pal.textMuted)
                        )
                    }
                    if (filterOpen) {
                        FlatModalSheet(
                            onDismissRequest = { filterOpen = false },
                            title = "Filter chats"
                        ) {
                            FlatSheetRow(
                                DarlexIcons.History,
                                "All conversations",
                                selected = !filterActive
                            ) {
                                filterOpen = false; pinnedOnly = false; vm.setFilterTag("")
                            }
                            FlatSheetRow(
                                DarlexIcons.Pin,
                                "Pinned only",
                                selected = pinnedOnly
                            ) {
                                filterOpen = false; pinnedOnly = true; vm.setFilterTag("")
                            }
                            for (t in allTags) {
                                FlatSheetRow(
                                    DarlexIcons.Filters,
                                    "Tag: $t",
                                    selected = ui.filterTag == t
                                ) {
                                    filterOpen = false; pinnedOnly = false; vm.setFilterTag(t)
                                }
                            }
                        }
                    }
                }
            }

            // Compact subtle shortcut pills (v2.3.5 — Prompts is hidden until advancedUnlocked;
            // v2.4.1 — Tools is hidden the same way and the Shortcuts pill was removed;
            // v2.4.2 — Saved and Stats moved to Settings;
            // v2.4.3 — Search moved to Settings too. With locked settings the list is empty, so
            // the whole row is skipped and no empty vertical gap is left in the overlay).
            val quickPills = buildList {
                if (settings.advancedUnlocked) add(Triple("Prompts", DarlexIcons.Prompts, "prompts"))
                if (settings.advancedUnlocked) add(Triple("Tools", DarlexIcons.Tools, "tools"))
            }
            if (quickPills.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for ((label, icon, page) in quickPills) {
                        Surface(
                            onClick = { onNavigate(page) },
                            shape = RoundedCornerShape(50),
                            color = Color(pal.bgElevated),
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                SolarIcon(icon, null, Modifier.size(15.dp), tint = Color(pal.textMuted))
                                Spacer(Modifier.width(5.dp))
                                Text(label, color = Color(pal.text), fontSize = fsp(12f), fontWeight = FontWeight.Medium, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Spacious conversation history list
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (filteredChats.isEmpty()) {
                    item {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 44.dp)
                        ) {
                            SolarIcon(
                                DarlexIcons.History,
                                null,
                                Modifier.size(28.dp),
                                tint = Color(pal.textMuted).copy(alpha = 0.7f)
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                when {
                                    ui.store.chats.isEmpty() -> "No conversations yet."
                                    filterActive || ui.historyQuery.isNotBlank() -> "No chats match."
                                    else -> "No conversations yet."
                                },
                                color = Color(pal.textMuted),
                                fontSize = fsp(13f)
                            )
                        }
                    }
                }
                items(filteredChats, key = { it.id }) { c ->
                    HistoryChatRow(
                        chat = c,
                        active = c.id == ui.store.activeChatId,
                        onOpen = {
                            vm.selectChat(c.id)
                            onClose()
                        },
                        onPin = { vm.pinChat(c.id) },
                        onRename = { renameChat = c },
                        onTag = { tagChat = c },
                        onDuplicate = { vm.duplicateChat(c.id) },
                        onArchive = { vm.archiveChat(c.id, !c.archived) },
                        onCopyMarkdown = {
                            clipboard.setText(AnnotatedString(vm.chatMarkdownFor(c)))
                            // v2.4.7 — silent copy.
                        },
                        onDelete = {
                            if (settings.confirmDelete) deleteChat = c else vm.deleteChat(c.id)
                        }
                    )
                }
            }
        }

        // Bottom floating chrome: Settings circle (left) + blue Chat pill (right)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            FloatingCircleButton(
                icon = DarlexIcons.Settings,
                desc = "Open settings",
                size = 52.dp,
                iconSize = 25.dp,
                onClick = { onNavigate("settings") }
            )
            Spacer(Modifier.weight(1f))
            Surface(
                onClick = onNewChat,
                shape = RoundedCornerShape(28.dp),
                color = ctaColor,
                contentColor = Color.White,
                shadowElevation = 0.dp,
                tonalElevation = 0.dp,
                modifier = Modifier.height(54.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    SolarIcon(DarlexIcons.PenRound, null, Modifier.size(21.dp), tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Chat",
                        color = Color.White,
                        fontSize = fsp(16.5f),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }

    renameChat?.let { chat ->
        var title by remember(chat.id) { mutableStateOf(chat.title) }
        AlertDialog(
            onDismissRequest = { renameChat = null },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Rename chat") },
            text = {
                FlatTextField(value = title, onValueChange = { title = it }, placeholder = "Chat title")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameChat(chat.id, title)
                    renameChat = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameChat = null }) { Text("Cancel") } }
        )
    }

    tagChat?.let { chat ->
        var tagText by remember(chat.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { tagChat = null },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Tags — ${chat.title}") },
            text = {
                Column {
                    if (chat.tags.isEmpty()) {
                        Text("No tags yet.", color = Color(pal.textMuted), fontSize = fsp(12.5f))
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            for (t in chat.tags) {
                                Text(
                                    "$t ✕",
                                    color = Color(pal.accent),
                                    fontSize = fsp(12.5f),
                                    modifier = Modifier
                                        .background(Color(pal.accentSoft), RoundedCornerShape(50))
                                        .clickable { vm.removeTag(chat.id, t) }
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    FlatTextField(
                        value = tagText,
                        onValueChange = { tagText = it },
                        placeholder = "New tag",
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.addTag(chat.id, tagText)
                    tagChat = null
                }) { Text("Add tag") }
            },
            dismissButton = { TextButton(onClick = { tagChat = null }) { Text("Close") } }
        )
    }

    deleteChat?.let { chat ->
        AlertDialog(
            onDismissRequest = { deleteChat = null },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Delete chat?") },
            text = { Text("“${chat.title}” and its ${chat.messages.size} messages will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteChat(chat.id)
                    deleteChat = null
                }) { Text("Delete", color = Color(pal.danger)) }
            },
            dismissButton = { TextButton(onClick = { deleteChat = null }) { Text("Cancel") } }
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            containerColor = Color(pal.bgElevated),
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Clear all chats?") },
            text = { Text("All ${ui.store.chats.size} conversations will be deleted from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearAll = false
                    vm.clearAllChats()
                }) { Text("Clear all", color = Color(pal.danger)) }
            },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun OverlayIconButton(
    @DrawableRes icon: Int,
    desc: String,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SolarIcon(icon, desc, Modifier.size(24.dp), tint = tint)
    }
}

@Composable
private fun HistoryChatRow(
    chat: DarlexChat,
    active: Boolean,
    onOpen: () -> Unit,
    onPin: () -> Unit,
    onRename: () -> Unit,
    onTag: () -> Unit,
    onDuplicate: () -> Unit,
    onArchive: () -> Unit,
    onCopyMarkdown: () -> Unit,
    onDelete: () -> Unit
) {
    val pal = LocalPal.current
    var rowMenu by remember(chat.id) { mutableStateOf(false) }
    val last = chat.messages.lastOrNull()
    val preview = (last?.content ?: "").replace(Regex("\\s+"), " ").trim()

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (active) Color(pal.accentSoft) else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(0.985f)
            .combinedClickable(
                onClick = onOpen,
                onLongClick = { rowMenu = true }
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chat.pinned) {
                        SolarIcon(DarlexIcons.Pin, null, Modifier.size(13.dp), tint = Color(pal.accent))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        chat.title,
                        color = if (active) Color(pal.accent) else Color(pal.text),
                        fontSize = fsp(14.5f),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    preview.ifEmpty { "No messages yet" },
                    color = Color(pal.textMuted),
                    fontSize = fsp(12f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
                val meta = buildString {
                    append("${chat.messages.size} msgs")
                    val time = Tools.formatTime(chat.updatedAt)
                    if (time.isNotEmpty()) append(" · ").append(time)
                    if (chat.tags.isNotEmpty()) append(" · ").append(chat.tags.joinToString(" ") { "#$it" })
                }
                Text(
                    meta,
                    color = Color(pal.textMuted).copy(alpha = 0.82f),
                    fontSize = fsp(10.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp)
                )
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { rowMenu = true },
                    contentAlignment = Alignment.Center
                ) {
                    SolarIcon(DarlexIcons.MoreVert, "Chat options", Modifier.size(17.dp), tint = Color(pal.textMuted))
                }
                if (rowMenu) {
                    FlatModalSheet(
                        onDismissRequest = { rowMenu = false },
                        title = chat.title,
                        subtitle = "${chat.messages.size} messages"
                    ) {
                        FlatSheetRow(
                            DarlexIcons.Pin,
                            if (chat.pinned) "Unpin" else "Pin"
                        ) { rowMenu = false; onPin() }
                        FlatSheetRow(DarlexIcons.Pen, "Rename") { rowMenu = false; onRename() }
                        FlatSheetRow(DarlexIcons.Filters, "Tag…") { rowMenu = false; onTag() }
                        FlatSheetRow(DarlexIcons.Copy, "Duplicate") { rowMenu = false; onDuplicate() }
                        FlatSheetRow(DarlexIcons.Archive, if (chat.archived) "Unarchive" else "Archive") { rowMenu = false; onArchive() }
                        FlatSheetRow(DarlexIcons.Share, "Copy as Markdown") { rowMenu = false; onCopyMarkdown() }
                        FlatSheetRow(DarlexIcons.Trash, "Delete", danger = true) { rowMenu = false; onDelete() }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticeHost(vm: DarlexViewModel, ui: DarlexUiState, modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    // v2.4.7 — only error / warn notices are ever created (vm.showNotice drops the rest),
    // so this banner appears only for genuine problems and never for routine actions.
    val notice = ui.notice ?: return
    LaunchedEffect(notice.id) {
        delay(notice.autoDismissMs)
        vm.dismissNotice(notice.id)
    }
    val accent = when (notice.kind) {
        "error" -> pal.danger
        "warn" -> pal.warning
        "success" -> pal.success
        else -> pal.accent
    }
    Surface(
        modifier = modifier.fillMaxWidth().staggeredAppear(0),
        shape = RoundedCornerShape(18.dp),
        color = Color(pal.bgElevated),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
            Box(Modifier.size(8.dp).background(Color(accent), CircleShape))
            Text(
                notice.text,
                color = Color(pal.text),
                fontSize = fsp(13f),
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 4.dp)
            )
            Box(
                modifier = Modifier.size(32.dp).clip(CircleShape).clickable { vm.dismissNotice(notice.id) },
                contentAlignment = Alignment.Center
            ) {
                SolarIcon(DarlexIcons.Close, "Dismiss message", tint = Color(pal.textMuted), modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
fun CrashDialog(crashLog: String, onDismiss: () -> Unit, onCopy: () -> Unit) {
    val pal = LocalPal.current
    val clipboard = LocalClipboardManager.current
    // Solar 3.4.2 — floating detached rounded sheet: same card, corners, grabber and scrim as
    // every other modal sheet (FlatFloatingSheet).
    FlatFloatingSheet(
        onDismissRequest = onDismiss,
        scrollable = false,
        contentHorizontalPadding = 18.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SolarIconBadge(DarlexIcons.Info, size = 32.dp, iconSize = 17.dp, radius = 10.dp)
            Spacer(Modifier.width(10.dp))
            Text("Solar recovered from a crash", color = Color(pal.text), fontSize = fsp(17f), fontWeight = FontWeight.Bold)
        }
        Text(
            "The previous session ended with an error. Here is the saved crash log:",
            color = Color(pal.textMuted),
            fontSize = fsp(12.5f),
            modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)
        )
        SelectionContainer {
            Text(
                crashLog,
                color = Color(pal.text),
                fontSize = fsp(11.5f),
                fontFamily = FontFamily.Monospace,
                lineHeight = fsp(16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .background(Color(pal.bg), RoundedCornerShape(14.dp))
                    .padding(10.dp)
                    .horizontalScroll(rememberScrollState())
            )
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = {
                try { clipboard.setText(AnnotatedString(crashLog)) } catch (_: Exception) {}
                onCopy()
            }) { Text("Copy") }
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}

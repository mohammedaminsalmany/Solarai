package app.darlex.workspace

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.darlex.workspace.data.DeviceAction
import app.darlex.workspace.data.DeviceActionParser
import app.darlex.workspace.data.DeviceActionResult
import app.darlex.workspace.data.DeviceController
import app.darlex.workspace.ui.FileIo
import app.darlex.workspace.ui.ImageIo
import app.darlex.workspace.ui.welcomeNeeded
import app.darlex.workspace.ui.withWelcomeFinished
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class Attachment(
    val name: String,
    val text: String,
    val image: DarlexImage? = null,
    // v2.5.0 — cached secret vision description for a draft photo (copied onto DarlexImage).
    val description: String = "",
    // v3.4.0 — deep file-intelligence metadata shown in the protected [Attached file — …] block.
    val label: String = "",
    val coverage: String = "",
    val status: String = "ok"
)

data class Notice(
    val id: Long,
    val text: String,
    val kind: String = "",
    val autoDismissMs: Long = 4200L
)

/**
 * v2.8.0 — an on-demand runtime permission request for the running device action. The root
 * composable ([DarlexRoot]) launches `ActivityResultContracts.RequestMultiplePermissions()` with
 * these exact permissions and reports the result back to [DarlexViewModel.onDevicePermissionsResult].
 */
data class DevicePermissionRequest(val id: Long, val permissions: List<String>)

/**
 * v2.9.0 — an action-approval confirmation shown in chat when Settings → Permissions →
 * Action approval is "Ask before sensitive actions" and a sensitive device action (call, SMS,
 * calendar insert, email draft) is requested.
 */
data class DeviceConfirmRequest(val id: Long, val text: String, val actionLabel: String)

/**
 * v2.10.0 — one entry in the Solar Browser collapsible step timeline.
 * status: "ok" (green check) · "retry" (orange) · "info" (blue) · "wait" · "permission" (coral).
 */
data class BrowserStepUi(
    val index: Int = 0,
    val title: String = "",
    val status: String = "ok"
)

/** v2.10.0 — the crisp permission-only pause card shown inside the chat reply bubble.
 * v2.10.2 — [confirmable] = true for simple go-ahead steps (Allow / Deny); false when the
 * step needs the user on the website itself (sign-in, human check, code, card entry). */
data class BrowserPermissionUi(
    val kind: String = PermissionKind.FINAL_SUBMIT,
    val label: String = "Confirm final action",
    val reason: String = "",
    val confirmable: Boolean = true
)

/**
 * v2.9.9 — live state of the full-screen Solar Browser (AI browser control): current task,
 * status capsule, step line, hand-off prompt and where the Browser action card lives.
 */
data class BrowserAgentUi(
    val kind: String = BrowserTaskKind.PRICE_CHECK,
    val badge: String = "Price check",
    val site: String = "",
    val query: String = "",
    val prompt: String = "",
    val title: String = "",
    val url: String = "",
    val currentUrl: String = "",
    val status: String = BrowserAgentStatus.READY,
    val step: Int = 0,
    val stepText: String = "",
    val handoff: String = "",
    val running: Boolean = false,
    val waiting: Boolean = false,
    val userControl: Boolean = false,
    val done: Boolean = false,
    val stopped: Boolean = false,
    val summary: String = "",
    val sourceUrl: String = "",
    val messageIndex: Int = -1,
    val messageTarget: String = "",
    // v2.10.0 — collapsible step timeline, permission-only pause card, collected count, queue.
    val timeline: List<BrowserStepUi> = emptyList(),
    val permission: BrowserPermissionUi? = null,
    val collectedCount: Int = 0,
    val queueLabel: String = "",
    val stepTotal: Int = BrowserAgentLimits.MAX_AGENT_STEPS,
    // v2.10.2 — unique id per task session so the hidden offscreen WebView is recreated fresh.
    val sessionId: Long = 0L
)

data class DarlexUiState(
    val store: DarlexState = DarlexState(),
    val page: String = "chat",
    // v3.2.0 — minimalist 4-tab bottom bar: "chat" | "news" | "ideas" | "tasks" (SolarTabs).
    val tab: String = SolarTabs.CHAT,
    // v2.4.2 — where Back/close returns to when a sub-page was opened from Settings.
    val returnPage: String? = null,
    val incognito: Boolean = false,
    val ephemeralMsgs: List<DarlexMessage> = emptyList(),
    val incognitoMsgs: List<DarlexMessage> = emptyList(),
    val generating: Boolean = false,
    // v2.5.4 — true while the AI is reading / processing / reviewing an attached file or photo
    // (importing a file, silently describing images, or generating a reply to a turn that
    // carries attached documents or images). Drives the floating-files glasses header icon.
    val reviewingFiles: Boolean = false,
    // v2.5.5 — true while the AI is creating an SVG image (a clear image request): drives the
    // painter header icon and the model-free "Creating image…" capsule label.
    val creatingImage: Boolean = false,
    // v2.7.1 — true while the invisible page reader is reading web pages in the background
    // ("Reading pages…"): drives the open-paper reading header icon. Cleared on the next
    // status, on completion, error or cancel.
    val readingPages: Boolean = false,
    // v2.7.1 — true once non-blank streamed reply content starts arriving and the capsule says
    // "Writing…": drives the laptop writing header icon. Cleared on completion, error or cancel.
    val writing: Boolean = false,
    // v2.8.0 — true while a confirmed device request (call, SMS, call log, contacts, calendar
    // read/add, alarm/timer, battery/time, app open, flashlight) is executing and Solar is
    // answering about its verified outcome: drives the new device phone header icon.
    val deviceActive: Boolean = false,
    // v2.8.0 — pending on-demand runtime permission prompt for the running device action.
    val devicePermissionRequest: DevicePermissionRequest? = null,
    // v2.8.1 — true while the in-app voice-to-text capsule is listening or converting speech
    // to text: drives the "Listening…" header capsule and the listening header icon (cupped
    // hands + sound waves). Cleared immediately on Done / Cancel / Error / leaving Chat / dispose.
    val listening: Boolean = false,
    // v2.9.0 — App lock: true while the PIN lock overlay is covering the app.
    val appLockLocked: Boolean = false,
    // v2.9.0 — pending action-approval confirmation for a sensitive device action.
    val deviceConfirm: DeviceConfirmRequest? = null,
    val streamingStatus: String? = null,
    val streamTarget: String? = null,
    val streamIndex: Int = -1,
    val draft: String = "",
    val editingIndex: Int = -1,
    // v3.0.0 — swipe-to-reply: the message the composer is replying to (null = normal message).
    val replyingTo: ReplyTarget? = null,
    val attachments: List<Attachment> = emptyList(),
    val ragChunks: List<String> = emptyList(),
    val openTabs: List<String> = emptyList(),
    val online: Boolean = true,
    val notice: Notice? = null,
    val speakingKey: String? = null,
    val crashLog: String? = null,
    val testResult: String? = null,
    val testing: Boolean = false,
    val webTestResult: String? = null,
    val webTesting: Boolean = false,
    val historyQuery: String = "",
    val filterTag: String = "",
    val onboardingOpen: Boolean = false,
    val paletteOpen: Boolean = false,
    // v3.1.0 — AI browser control: the live task state. v2.10.2 — permission-only: there is
    // no full-screen browser UI (browserOpen is always false; kept only for saved-state compat).
    val browser: BrowserAgentUi? = null,
    val browserOpen: Boolean = false,
    // v3.1.0 — the Internal In-App Browser overlay: non-null while a web link is open inside
    // Solar (user-tapped links, Sources rows, extracted result links). Separate from the
    // permission-only background browser control above.
    val inAppBrowser: InAppBrowserUi? = null
)

/** v3.1.0 — state of the user-facing Internal In-App Browser overlay. */
data class InAppBrowserUi(
    val url: String = "",
    val title: String = "",
    val requestId: Long = 0L,
    val anonymous: Boolean = false
)

/**
 * v2.4.2 — pure navigation helper: the page Back/close returns to after opening [targetPage]
 * from [currentPage]. Saved Replies / Statistics (and other sub-pages) opened from Settings
 * remember Settings; opened from Chat (menu, quick pill, command palette) they return to Chat.
 */
fun backTargetFor(currentPage: String, targetPage: String): String? =
    if (currentPage == "settings" && targetPage != "chat" && targetPage != "settings") "settings" else null

/**
 * v2.4.7 — "No message appears when an action is performed."
 *
 * Only genuine problems reach the notice banner. Every routine confirmation
 * (copying, toggling anonymous mode, new chat, pin / rename / delete chat or message,
 * saving prompts or replies, exporting or importing data, attaching files, changing
 * settings, resetting settings, unlocking hidden settings, etc.) is silent: `noticeAllowed`
 * drops every kind other than error / warn, and all success / info call sites were removed
 * so no routine popup can ever fire.
 */
fun noticeAllowed(kind: String): Boolean = kind == "error" || kind == "warn"

class DarlexViewModel(app: Application) : AndroidViewModel(app) {

    private val filesDir = app.filesDir
    private val _ui = MutableStateFlow(DarlexUiState())
    val ui: StateFlow<DarlexUiState> = _ui.asStateFlow()

    private val saveDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var generationJob: Job? = null
    private var cancelToken: AiClient.CancelToken? = null
    private var noticeCounter = 0L

    // v3.1.0 — the account & profile system was removed. Only the single local workspace
    // (darlex_data.json) exists; legacy account files are migrated once by AccountMigration.

    /** v2.8.0 — the device action waiting for on-demand permissions / execution. */
    private data class PendingDevice(
        val requestId: Long,
        val action: DeviceAction,
        val target: String?,
        val aiIndex: Int,
        val history: List<DarlexMessage>
    )

    private var pendingDevice: PendingDevice? = null
    private var deviceRequestCounter = 0L
    // v2.9.9 — AI browser control session (v2.10.2: the WebView lives invisibly in ui/BrowserAgentScreen.kt → HiddenBrowserHost).
    private class BrowserSession(
        val task: BrowserTask,
        val target: String,
        val aiIndex: Int,
        val anonymous: Boolean
    ) {
        val guard = BrowserLoopGuard()
        var started = false
        var navigated = false
        var finished = false
        var quotaRecorded = false
        var userTookOver = false
        var lastSnapshot: BrowserPageSnapshot? = null
        var lastSourceUrl: String = task.url
        // v2.10.0 — autonomous engine state: working memory, collected items, timeline,
        // page fingerprint (goal-progress verifier), site queue and pending permission.
        val scratchpad = BrowserScratchpad()
        val collected = BrowserCollectedItems()
        val timeline = ArrayList<BrowserStepUi>()
        var lastFingerprint: PageFingerprint? = null
        var queueIndex = 0
        var currentSite: String = task.site
        var autoDismissCount = 0
        var pendingPermissionAction: BrowserAction? = null
        var forcedAction: BrowserAction? = null
    }

    private var browserSession: BrowserSession? = null
    private var browserJob: Job? = null
    private var browserCancel: AiClient.CancelToken? = null
    @Volatile
    private var browserPageFinishedAt: Long = 0L
    /** v2.9.0 — App lock: last time the app went to the background (for the lock timeout). */
    private var lastBackgroundAt: Long? = null
    private var cm: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    init {
        // v3.1.0 — upgrade safety: if legacy 2.10.1–3.0.0 account files exist, merge every chat,
        // memory, summary and screened call back into the single local darlex_data.json once.
        try { AccountMigration.migrate(filesDir) } catch (_: Exception) {}
        val loadedRaw = DataStore.load(filesDir)
        // v2.9.7 — check/reset the 4:00 AM daily quota window as soon as the app opens.
        val loaded = loadedRaw.copy(
            dailyQuota = DailyQuota.normalize(loadedRaw.dailyQuota, System.currentTimeMillis(), quotaZone())
        )
        val crash = DataStore.readCrash(filesDir)
        val online = checkOnline()
        // v2.9.4 — when the app is completely closed and reopened (true cold start: no saved
        // instance state and the first Activity of this process) land on a fresh, empty new
        // chat instead of restoring the last conversation. Every saved chat stays in History.
        val freshStart = consumeColdStartReset()
        val tabs = ArrayList<String>()
        if (!freshStart) loaded.activeChatId?.let { tabs.add(it) }
        _ui.value = if (freshStart) {
            ColdStart.uiAfterColdStart(loaded, crash, online)
        } else {
            DarlexUiState(
                store = loaded,
                openTabs = tabs,
                crashLog = crash,
                // v2.7.0 — first install OR an update whose welcomeVersionSeen is behind shows the
                // full-screen welcome posters once, right after the coral splash fades out.
                onboardingOpen = welcomeNeeded(loaded.onboarded, loaded.settings.welcomeVersionSeen),
                online = online,
                // v2.9.0 — App lock enabled → start locked right away.
                appLockLocked = loaded.settings.appLock.enabled
            )
        }
        // v2.9.4 — persist the cleared active chat id so a background process kill + restore
        // (savedInstanceState != null) also resumes in this new chat; chats are never modified.
        if (freshStart || loaded.dailyQuota != loadedRaw.dailyQuota) persist()
        registerNetworkMonitor()
        // v2.9.7 — daily usage quota: record / usage bridges for the runtime quota helpers.
        DailyQuotaRuntime.register(
            record = { action -> recordQuota(action) },
            usage = { quotaUsageNow() }
        )
    }

    companion object {
        /** v2.9.4 — set by MainActivity.onCreate before setContent: true when there is no saved instance state. */
        @Volatile
        var freshActivityLaunch: Boolean = false

        /** v2.9.4 — the cold-start new-chat reset is applied at most once per process. */
        private var coldStartHandledInProcess: Boolean = false

        /**
         * v2.9.4 — decides whether this ViewModel creation is the process's cold-launch reset
         * and marks it handled so a later Activity in the same process does not reset again.
         */
        internal fun consumeColdStartReset(): Boolean {
            val fresh = freshActivityLaunch
            freshActivityLaunch = false
            if (!ColdStart.shouldOpenNewChat(fresh, coldStartHandledInProcess)) return false
            coldStartHandledInProcess = true
            return true
        }
    }

    // ================= Helpers =================

    private fun systemDark(): Boolean {
        val mode = getApplication<Application>().resources.configuration.uiMode
        return (mode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun palette(): DarlexPalette {
        val s = _ui.value.store.settings
        return Theme.palette(s, systemDark())
    }

    private fun checkOnline(): Boolean {
        return try {
            val c = cm ?: (getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
            cm = c
            val n = c.activeNetwork ?: return false
            val caps = c.getNetworkCapabilities(n)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    private fun registerNetworkMonitor() {
        try {
            val c = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm = c
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _ui.update { if (it.online) it else it.copy(online = true) }
                }
                override fun onLost(network: Network) {
                    _ui.update { it.copy(online = checkOnline()) }
                }
            }
            networkCallback = cb
            c.registerDefaultNetworkCallback(cb)
        } catch (_: Exception) {}
    }

    // ================= Daily usage quota (v2.9.7) =================

    private fun quotaZone(): ZoneId = ZoneId.systemDefault()

    /** Today's quota (used %, left %, remaining units, 4 AM reset countdown) for the card. */
    fun quotaUsageNow(): DailyQuotaUsage =
        DailyQuota.usage(_ui.value.store.dailyQuota, System.currentTimeMillis(), quotaZone())

    /**
     * v2.9.7 — checks the 4:00 AM reset window and clears `used` when a new day's window has
     * opened. Called when the app opens/resumes, when Settings opens, and before every action.
     * Completely silent (no notice, no toast).
     */
    fun refreshDailyQuota() {
        val cur = _ui.value
        val norm = DailyQuota.normalize(cur.store.dailyQuota, System.currentTimeMillis(), quotaZone())
        if (norm == cur.store.dailyQuota) return
        _ui.update { it.copy(store = it.store.copy(dailyQuota = norm)) }
        persist()
        SolarWidgets.refresh(getApplication(), norm)
    }

    /**
     * v2.9.7 — normalizes the window right before a new AI request and returns today's usage.
     * The soft limit blocks only when `used >= DAILY_QUOTA_LIMIT` (1,000 units).
     */
    private fun quotaForNewRequest(): DailyQuotaUsage {
        val now = System.currentTimeMillis()
        val cur = _ui.value
        val norm = DailyQuota.normalize(cur.store.dailyQuota, now, quotaZone())
        if (norm != cur.store.dailyQuota) {
            _ui.update { it.copy(store = it.store.copy(dailyQuota = norm)) }
            persist()
            SolarWidgets.refresh(getApplication(), norm)
        }
        return DailyQuota.usage(norm, now, quotaZone())
    }

    /**
     * v2.9.7 — adds one completed, successful user-triggered action to today's quota counter
     * (numeric counter only, so anonymous mode still respects the quota without storing chat
     * content). Never called for failed, aborted or internal retry requests.
     */
    fun recordQuota(action: QuotaAction, count: Int = 1) {
        val cur = _ui.value
        val next = DailyQuota.record(cur.store.dailyQuota, action, count, System.currentTimeMillis(), quotaZone())
        _ui.update { it.copy(store = it.store.copy(dailyQuota = next)) }
        persist()
        // v3.0.0 — the home screen Daily usage widget stays live with every quota change.
        SolarWidgets.refresh(getApplication(), next)
    }

    private fun persist() {
        persistSnapshot(_ui.value.store)
    }

    /** v3.1.0 — single local workspace file (accounts removed). Keeps the screened-call merge
     * written in the background by the call screening service. */
    private fun persistSnapshot(snapshot: DarlexState) {
        try {
            viewModelScope.launch(saveDispatcher) {
                try {
                    val disk = DataStore.load(filesDir).screenedCalls
                    val merged = ScreenedCalls.merge(disk, snapshot.screenedCalls)
                    DataStore.save(snapshot.copy(screenedCalls = merged), filesDir)
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    /** v3.1.0 — synchronous final flush to the single local workspace file on ViewModel clear. */
    private fun flushToDisk() {
        try {
            val snap = _ui.value.store
            val disk = DataStore.load(filesDir).screenedCalls
            DataStore.save(snap.copy(screenedCalls = ScreenedCalls.merge(disk, snap.screenedCalls)), filesDir)
        } catch (_: Exception) {}
    }

    private fun showNotice(
        text: String,
        kind: String = "",
        autoMs: Long = 4200L
    ) {
        // v2.4.7 — routine action confirmations are silent; only errors / warnings show.
        if (!noticeAllowed(kind)) return
        noticeCounter++
        _ui.update { it.copy(notice = Notice(noticeCounter, text, kind, autoMs)) }
    }

    fun dismissNotice(id: Long? = null) {
        _ui.update { st -> if (id == null || st.notice?.id == id) st.copy(notice = null) else st }
    }

    fun notify(text: String, kind: String = "") = showNotice(text, kind)

    fun dismissCrash() {
        DataStore.clearCrash(filesDir)
        _ui.update { it.copy(crashLog = null) }
    }

    fun showPalette(open: Boolean) = _ui.update { it.copy(paletteOpen = open) }

    /** v2.7.0 — completing or skipping the welcome posters marks them seen (no toast popup). */
    fun closeOnboarding() {
        DataStore.clearCrash(filesDir)
        _ui.update { it.copy(onboardingOpen = false, store = it.store.withWelcomeFinished()) }
        persist()
    }

    fun setDraft(text: String) = _ui.update { it.copy(draft = text) }

    // ================= Swipe-to-reply (v3.0.0) =================

    /** Starts replying to the message at [index] in the active conversation (swipe or modal). */
    fun startReply(index: Int) {
        val cur = _ui.value
        val msgs = activeMessages(cur)
        val m = msgs.getOrNull(index) ?: return
        if (m.streaming) return
        _ui.update { it.copy(replyingTo = ReplyLogic.targetFor(index, m)) }
    }

    /** Clears the composer reply strip (the × button). */
    fun cancelReply() {
        _ui.update { it.copy(replyingTo = null) }
    }

    /**
     * v2.8.1 — set from ChatScreen's `speech.isListening` (SpeechInputController): true while
     * in-app voice-to-text is listening or converting speech to text. The header capsule then
     * reads "Listening…" and the header icon shows the listening artwork (cupped hands + sound
     * waves). Cleared immediately on Done / Cancel / Error / leaving Chat / dispose.
     */
    fun setListening(on: Boolean) {
        if (_ui.value.listening == on) return
        _ui.update { it.copy(listening = on) }
    }

    fun setPage(page: String) {
        // v2.3.5 — the Prompt Library is hidden while advancedUnlocked is false; quietly redirect to chat.
        // v2.4.1 — the Tools page is hidden the same way, and the Shortcuts page is gone.
        val cur = _ui.value
        val unlocked = cur.store.settings.advancedUnlocked
        val target = when {
            page == "shortcuts" -> "chat"
            page == "prompts" && !unlocked -> "chat"
            page == "tools" && !unlocked -> "chat"
            else -> page
        }
        // v2.9.7 — opening Settings checks the 4:00 AM daily quota window right away.
        if (target == "settings") refreshDailyQuota()
        // v2.4.2 — Saved Replies / Statistics opened from Settings remember Settings so
        // Back returns there; opened from Chat (menu, palette) they return to Chat.
        val back = backTargetFor(cur.page, target)
        _ui.update { it.copy(page = target, returnPage = back, paletteOpen = false) }
    }

    /** v2.4.2 — Back/close from a sub-page: returns to the remembered page (e.g. Settings) or Chat. */
    fun backPage() {
        _ui.update { it.copy(page = it.returnPage ?: "chat", returnPage = null, paletteOpen = false) }
    }

    // ================= 4-tab bottom bar: Chat / News / Ideas / Tasks (v3.2.0) =================

    /** Switches the minimalist bottom-bar tab (also closes any sub-page above the tabs). */
    fun setTab(tab: String) {
        val t = SolarTabs.normalize(tab)
        val cur = _ui.value
        if (cur.tab == t && cur.page == "chat" && cur.returnPage == null && !cur.paletteOpen) return
        _ui.update { it.copy(tab = t, page = "chat", returnPage = null, paletteOpen = false) }
    }

    /** Pins / unpins an Ideas card (persisted in darlex_data.json → favoriteIdeas). */
    fun toggleIdeaFavorite(id: String) {
        if (IdeasCatalog.find(id) == null) return
        val next = IdeasCatalog.toggleFavorite(_ui.value.store.favoriteIdeas, id)
        _ui.update { st -> st.copy(store = st.store.copy(favoriteIdeas = next)) }
        persist()
    }

    /**
     * Sends a prompt from the Ideas / News / Tasks tabs straight to Solar: jumps to the Chat tab
     * in a fresh chat and sends the prompt immediately (keyboard stays closed).
     */
    fun startPromptInChat(prompt: String) {
        val text = prompt.trim()
        if (text.isEmpty()) return
        if (_ui.value.generating) {
            showNotice("Stop the current reply before starting a new chat.", "warn")
            return
        }
        setTab(SolarTabs.CHAT)
        newChat()
        sendMessage(text)
    }

    /** Adds a local task (Tasks tab, persisted as solarTasks). Blank titles are ignored. */
    fun addTask(title: String, priority: String = TasksLogic.PRIORITY_NORMAL, dueAt: Long = 0L) {
        val cur = _ui.value.store.solarTasks
        val next = TasksLogic.add(cur, title, priority, dueAt)
        if (next !== cur && next.size == cur.size) return
        if (next == cur) return
        _ui.update { st -> st.copy(store = st.store.copy(solarTasks = next)) }
        persist()
    }

    fun toggleTask(id: String) {
        val cur = _ui.value.store.solarTasks
        val next = TasksLogic.toggle(cur, id)
        if (next == cur) return
        _ui.update { st -> st.copy(store = st.store.copy(solarTasks = next)) }
        persist()
    }

    fun setTaskPriority(id: String, priority: String) {
        val cur = _ui.value.store.solarTasks
        val next = TasksLogic.setPriority(cur, id, priority)
        if (next == cur) return
        _ui.update { st -> st.copy(store = st.store.copy(solarTasks = next)) }
        persist()
    }

    fun deleteTask(id: String) {
        val cur = _ui.value.store.solarTasks
        val next = TasksLogic.delete(cur, id)
        if (next == cur) return
        _ui.update { st -> st.copy(store = st.store.copy(solarTasks = next)) }
        persist()
    }

    fun clearCompletedTasks() {
        val cur = _ui.value.store.solarTasks
        val next = TasksLogic.clearCompleted(cur)
        if (next == cur) return
        _ui.update { st -> st.copy(store = st.store.copy(solarTasks = next)) }
        persist()
    }

    /** "Ask Solar" on a task: opens a fresh chat and sends the task's help prompt. */
    fun askSolarForTask(task: SolarTask) {
        startPromptInChat(TasksLogic.askPrompt(task))
    }

    // ================= Internal In-App Browser (v3.1.0) =================

    private var browserRequestSeq = 0L

    /**
     * v3.1.0 — opens a web link inside Solar's own Internal In-App Browser overlay instead of
     * launching an external browser app. Used by links in AI replies, Sources rows, extracted
     * result links and chat cards. The AI's automated background browser control
     * ([BrowserAgentUi] / HiddenBrowserHost) stays separate, hidden and permission-only.
     *
     * v3.3.4 — strictly atomic & idempotent: the open state is written in ONE `_ui.update`
     * transaction, re-tapping the exact link that is already showing is a no-op (it never spins
     * up a second browser/WebView or reloads the page), and a close that happens in between can
     * never be undone by a stale open.
     */
    fun openInAppBrowser(url: String) {
        val u = url.trim()
        if (!SourcesExtractor.isHttpUrl(u)) return
        _ui.update { st ->
            val cur = st.inAppBrowser
            if (cur != null && cur.url == u && cur.anonymous == st.incognito) return@update st
            browserRequestSeq++
            st.copy(
                inAppBrowser = InAppBrowserUi(
                    url = u,
                    title = SourcesExtractor.titleFromUrl(u),
                    requestId = browserRequestSeq,
                    anonymous = st.incognito
                )
            )
        }
    }

    /**
     * Closes the Internal In-App Browser overlay and returns to where the user was.
     *
     * v3.3.4 — atomic & idempotent: closing an already-closed browser is a real no-op (same state
     * instance, no emission), so the × button, Back and any late WebView callback can all call it
     * safely and the browser can never be re-opened by closing it.
     */
    fun closeInAppBrowser() {
        _ui.update { st -> if (st.inAppBrowser == null) st else st.copy(inAppBrowser = null) }
    }

    /** Keeps the overlay's page title in sync with the loaded page (ignored once closed). */
    fun updateInAppBrowserTitle(title: String) {
        val t = title.trim().take(120)
        if (t.isEmpty()) return
        _ui.update { st ->
            val cur = st.inAppBrowser ?: return@update st
            if (t == cur.title) return@update st
            st.copy(inAppBrowser = cur.copy(title = t))
        }
    }

    fun setHistoryQuery(q: String) = _ui.update { it.copy(historyQuery = q) }

    fun setFilterTag(t: String) = _ui.update { it.copy(filterTag = t) }

    // ================= Weather (v3.4.3) =================

    /** Toggles the Weather Card unit (C <-> F); every card updates instantly and it persists. */
    fun setWeatherUnit(unit: WeatherEngine.TempUnit) {
        if (_ui.value.store.settings.weatherUnit != unit.key) updateSettings { it.copy(weatherUnit = unit.key) }
    }

    // ================= Settings =================

    fun updateSettings(transform: (DarlexSettings) -> DarlexSettings) {
        val cur = _ui.value
        val old = cur.store.settings
        // v2.6.1 — while advanced settings are locked, theme stays System and accent stays the
        // Solar app-icon coral (#FF6D4D); no transform can leave a custom override behind.
        val new = transform(old).normalized()
        var newStore = cur.store.copy(settings = new)
        var newUi = cur.copy(store = newStore)
        // v2.9.0 — turning App lock off immediately releases the lock overlay.
        if (old.appLock.enabled && !new.appLock.enabled) newUi = newUi.copy(appLockLocked = false)

        // Turning history saving back on: keep the temporary conversation.
        if (!old.saveHistory && new.saveHistory && cur.ephemeralMsgs.isNotEmpty() && !cur.incognito) {
            val id = DataStore.newId()
            val first = cur.ephemeralMsgs.firstOrNull { it.role == "user" }?.content ?: "Chat"
            val chat = DarlexChat(
                id = id,
                title = Tools.titleFromText(first),
                messages = cur.ephemeralMsgs,
                updatedAt = System.currentTimeMillis()
            )
            newStore = newStore.copy(chats = listOf(chat) + newStore.chats, activeChatId = id)
            newUi = newUi.copy(store = newStore, ephemeralMsgs = emptyList(), openTabs = (cur.openTabs + id).distinct())
            _ui.value = newUi
        } else {
            _ui.value = newUi
        }
        persist()
    }

    fun resetSettings() {
        _ui.update { it.copy(store = it.store.copy(settings = DarlexSettings())) }
        persist()
    }

    /** v2.3.5 — toggled by an 80-second continuous hold on "Export Settings". */
    fun toggleAdvancedUnlocked() {
        val unlocked = !_ui.value.store.settings.advancedUnlocked
        updateSettings { it.copy(advancedUnlocked = unlocked) }
        // v2.4.7 — silent (the 80-second hold keeps only its haptic tick).
    }

    // ================= App lock (v2.9.0) =================

    /** Called from ON_STOP: remembers when the app left the foreground. */
    fun onAppBackgrounded() {
        lastBackgroundAt = System.currentTimeMillis()
    }

    /** Called from ON_START: locks again once the chosen timeout has elapsed. */
    fun onAppForegrounded() {
        // v2.9.7 — resuming the app checks the 4:00 AM daily quota window.
        refreshDailyQuota()
        val s = _ui.value.store.settings
        if (!s.appLock.enabled) {
            if (_ui.value.appLockLocked) _ui.update { it.copy(appLockLocked = false) }
            return
        }
        if (AppLockCore.shouldLockOnResume(true, lastBackgroundAt, System.currentTimeMillis(), s.appLock.timeout)) {
            _ui.update { it.copy(appLockLocked = true, paletteOpen = false) }
        } else if (lastBackgroundAt == null && _ui.value.appLockLocked) {
            // Still locked from launch until the PIN is entered.
        }
    }

    /** Locks immediately ("Lock now" in Settings → App lock). */
    fun lockApp() {
        if (_ui.value.store.settings.appLock.enabled) _ui.update { it.copy(appLockLocked = true, paletteOpen = false) }
    }

    /** Called after the PIN (or device screen lock) verified successfully. */
    fun unlockApp() {
        lastBackgroundAt = null
        _ui.update { it.copy(appLockLocked = false) }
    }

    fun toggleLightDark() {
        val resolved = Theme.resolveTheme(_ui.value.store.settings.theme, systemDark())
        updateSettings { it.copy(theme = if (resolved == "light") "dark" else "light") }
    }

    /**
     * v2.4.6 — toggled by tapping the header brand icon (the spy icon shows while active).
     *
     * Anonymous messages live ONLY in `incognitoMsgs` on the in-memory UI state — [persist]
     * snapshots `store`, which never contains them — so nothing sent in anonymous mode reaches
     * history or darlex_data.json. Exiting anonymous mode discards that transcript and aborts an
     * in-flight anonymous reply, so the normal chat resumes cleanly exactly where it was left.
     * Entering is refused while a normal reply is still streaming (same rule as New chat).
     */
    fun toggleIncognito() {
        val cur = _ui.value
        if (cur.incognito) {
            val anonymousStreaming = cur.streamTarget == "incognito"
            if (anonymousStreaming) {
                cancelToken?.abort()
                generationJob?.cancel()
                pendingDevice = null
            }
            _ui.update {
                it.copy(
                    incognito = false,
                    incognitoMsgs = emptyList(),
                    editingIndex = -1,
                    replyingTo = null,
                    generating = if (anonymousStreaming) false else it.generating,
                    streamingStatus = if (anonymousStreaming) null else it.streamingStatus,
                    streamTarget = if (anonymousStreaming) null else it.streamTarget,
                    streamIndex = if (anonymousStreaming) -1 else it.streamIndex,
                    deviceActive = if (anonymousStreaming) false else it.deviceActive,
                    devicePermissionRequest = if (anonymousStreaming) null else it.devicePermissionRequest,
                    deviceConfirm = if (anonymousStreaming) null else it.deviceConfirm
                )
            }
            // v2.4.7 — silent: the spy icon and home indicator already show the state.
            TaskSoundController.play(getApplication(), TaskSounds.eventForAnonymous(false))
        } else {
            if (cur.generating) {
                showNotice("Stop the current reply before switching to anonymous mode.", "warn")
                return
            }
            _ui.update {
                it.copy(
                    incognito = true,
                    incognitoMsgs = emptyList(),
                    editingIndex = -1,
                    replyingTo = null
                )
            }
            // v2.4.7 — silent: the spy icon and "Anonymous chat mode is active" already show it.
            TaskSoundController.play(getApplication(), TaskSounds.eventForAnonymous(true))
        }
    }

    fun toggleBool(key: String) {
        updateSettings { s ->
            when (key) {
                "taskSounds" -> s.copy(taskSoundsEnabled = !s.taskSoundsEnabled)
                "sound" -> s.copy(taskSoundsEnabled = !s.taskSoundsEnabled)
                "autoSpeak" -> s.copy(autoSpeak = !s.autoSpeak)
                "enterToSend" -> s.copy(enterToSend = !s.enterToSend)
                "timestamps" -> s.copy(timestamps = !s.timestamps)
                "markdownTables" -> s.copy(markdownTables = !s.markdownTables)
                "autoScroll" -> s.copy(autoScroll = !s.autoScroll)
                "showTokenEstimate" -> s.copy(showTokenEstimate = !s.showTokenEstimate)
                "saveHistory" -> s.copy(saveHistory = !s.saveHistory)
                "showAvatars" -> s.copy(showAvatars = !s.showAvatars)
                "collapseCode" -> s.copy(collapseCode = !s.collapseCode)
                "sendOnCtrlEnter" -> s.copy(sendOnCtrlEnter = !s.sendOnCtrlEnter)
                "confirmDelete" -> s.copy(confirmDelete = !s.confirmDelete)
                // v2.3.4 — toolCalc / toolWeb / ragEnabled are always on and cannot be toggled.
                "toolTime" -> s.copy(toolTime = !s.toolTime)
                "ragShowChunks" -> s.copy(ragShowChunks = !s.ragShowChunks)
                "effects" -> s.copy(effects = !s.effects)
                "highContrast" -> s.copy(highContrast = !s.highContrast)
                "accentCustom" -> s.copy(accentCustom = !s.accentCustom)
                else -> s
            }
        }
    }

    // ================= Messages / chats =================

    private fun activeMessages(ui: DarlexUiState): List<DarlexMessage> = when {
        ui.incognito -> ui.incognitoMsgs
        !ui.store.settings.saveHistory -> ui.ephemeralMsgs
        else -> DataStore.findChat(ui.store, ui.store.activeChatId)?.messages ?: emptyList()
    }

    fun messages(ui: DarlexUiState = _ui.value): List<DarlexMessage> = activeMessages(ui)

    private fun targetFor(ui: DarlexUiState): String = when {
        ui.incognito -> "incognito"
        !ui.store.settings.saveHistory -> "ephemeral"
        else -> "chat:${ui.store.activeChatId ?: ""}"
    }

    private fun withMessages(ui: DarlexUiState, msgs: List<DarlexMessage>): DarlexUiState = when {
        ui.incognito -> ui.copy(incognitoMsgs = msgs)
        !ui.store.settings.saveHistory -> ui.copy(ephemeralMsgs = msgs)
        else -> {
            val id = ui.store.activeChatId ?: return ui.copy(ephemeralMsgs = msgs)
            ui.copy(store = ui.store.copy(chats = ui.store.chats.map { if (it.id == id) it.copy(messages = msgs) else it }))
        }
    }

    private fun setMessageAt(ui: DarlexUiState, target: String, index: Int, msg: DarlexMessage): DarlexUiState {
        return when {
            target == "incognito" -> {
                if (index !in ui.incognitoMsgs.indices) ui
                else ui.copy(incognitoMsgs = ui.incognitoMsgs.toMutableList().also { it[index] = msg })
            }
            target == "ephemeral" -> {
                if (index !in ui.ephemeralMsgs.indices) ui
                else ui.copy(ephemeralMsgs = ui.ephemeralMsgs.toMutableList().also { it[index] = msg })
            }
            target.startsWith("chat:") -> {
                val id = target.removePrefix("chat:")
                ui.copy(store = ui.store.copy(chats = ui.store.chats.map { c ->
                    if (c.id == id && index in c.messages.indices) {
                        c.copy(messages = c.messages.toMutableList().also { it[index] = msg })
                    } else c
                }))
            }
            else -> ui
        }
    }

    private fun removeMessageAt(ui: DarlexUiState, target: String, index: Int): DarlexUiState {
        return when {
            target == "incognito" -> if (index !in ui.incognitoMsgs.indices) ui
                else ui.copy(incognitoMsgs = ui.incognitoMsgs.toMutableList().also { it.removeAt(index) })
            target == "ephemeral" -> if (index !in ui.ephemeralMsgs.indices) ui
                else ui.copy(ephemeralMsgs = ui.ephemeralMsgs.toMutableList().also { it.removeAt(index) })
            target.startsWith("chat:") -> {
                val id = target.removePrefix("chat:")
                ui.copy(store = ui.store.copy(chats = ui.store.chats.map { c ->
                    if (c.id == id && index in c.messages.indices) {
                        c.copy(messages = c.messages.toMutableList().also { it.removeAt(index) })
                    } else c
                }))
            }
            else -> ui
        }
    }

    private fun getMessageAt(ui: DarlexUiState, target: String, index: Int): DarlexMessage? = when {
        target == "incognito" -> ui.incognitoMsgs.getOrNull(index)
        target == "ephemeral" -> ui.ephemeralMsgs.getOrNull(index)
        target.startsWith("chat:") -> DataStore.findChat(ui.store, target.removePrefix("chat:"))?.messages?.getOrNull(index)
        else -> null
    }

    fun newChat() {
        if (_ui.value.generating) {
            showNotice("Stop the current reply before starting a new chat.", "warn")
            return
        }
        _ui.update {
            it.copy(
                store = it.store.copy(activeChatId = null),
                page = "chat",
                tab = SolarTabs.CHAT,
                incognito = false,
                draft = "",
                editingIndex = -1,
                replyingTo = null,
                attachments = emptyList(),
                ragChunks = emptyList()
            )
        }
        // v2.9.10 — new-chat cue for every entry point (header pen button, History pill, menus).
        TaskSoundController.play(getApplication(), TaskSoundEvent.NEW_CHAT)
    }

    fun selectChat(id: String) {
        _ui.update { st ->
            val chat = DataStore.findChat(st.store, id)
            if (chat == null) st else st.copy(
                store = st.store.copy(activeChatId = id),
                page = "chat",
                incognito = false,
                editingIndex = -1,
                replyingTo = null,
                // v2.5.0 — follow-up questions in a reopened chat reuse the large-document text
                // stored on its last user message (file context travels with chat history).
                ragChunks = chat.messages.lastOrNull { it.role == "user" }?.docs?.flatMap { Tools.chunkText(it.text) } ?: emptyList(),
                openTabs = (st.openTabs + id).distinct()
            )
        }
    }

    fun closeTab(id: String) {
        _ui.update { st ->
            if (st.generating && st.streamTarget == "chat:$id") return@update st
            val tabs = st.openTabs.filter { it != id }
            var cur = st.copy(openTabs = tabs)
            if (st.store.activeChatId == id) {
                val next = tabs.lastOrNull()
                cur = cur.copy(store = st.store.copy(activeChatId = next))
            }
            cur
        }
        persist()
    }

    fun renameChat(id: String, title: String) {
        val t = title.trim().ifEmpty { "Untitled chat" }
        _ui.update { st ->
            st.copy(store = st.store.copy(chats = st.store.chats.map { if (it.id == id) it.copy(title = t) else it }))
        }
        persist()
    }

    fun pinChat(id: String) {
        _ui.update { st ->
            st.copy(store = st.store.copy(chats = st.store.chats.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }))
        }
        persist()
    }

    /**
     * v2.9.1 — Archive / unarchive a chat. Archived chats leave the active History list and
     * live in Settings → Archived chats (still persisted in darlex_data.json and backups).
     */
    fun archiveChat(id: String, archived: Boolean = true) {
        val cur = _ui.value
        if (cur.store.chats.none { it.id == id }) return
        if (archived && cur.generating && cur.streamTarget == "chat:$id") {
            showNotice("Stop the current reply before archiving this chat.", "warn")
            return
        }
        _ui.update { st ->
            val chats = ChatArchive.setArchived(st.store.chats, id, archived)
            val nextActive = if (archived && st.store.activeChatId == id) {
                chats.firstOrNull { !it.archived && it.id != id }?.id
            } else st.store.activeChatId
            st.copy(
                store = st.store.copy(chats = chats, activeChatId = nextActive),
                openTabs = if (archived) st.openTabs.filter { it != id } else st.openTabs
            )
        }
        persist()
    }

    /** v2.9.1 — Unarchive restores the chat to the active History list. */
    fun unarchiveChat(id: String) = archiveChat(id, archived = false)

    fun addTag(id: String, tag: String) {
        val t = tag.trim()
        if (t.isEmpty()) return
        _ui.update { st ->
            st.copy(store = st.store.copy(chats = st.store.chats.map { c ->
                if (c.id == id && !c.tags.contains(t)) c.copy(tags = c.tags + t) else c
            }))
        }
        persist()
    }

    fun removeTag(id: String, tag: String) {
        _ui.update { st ->
            st.copy(store = st.store.copy(chats = st.store.chats.map { c ->
                if (c.id == id) c.copy(tags = c.tags.filter { it != tag }) else c
            }))
        }
        persist()
    }

    fun duplicateChat(id: String) {
        val chat = DataStore.findChat(_ui.value.store, id) ?: return
        val copy = chat.copy(
            id = DataStore.newId(),
            title = chat.title + " (copy)",
            updatedAt = System.currentTimeMillis()
        )
        _ui.update { st ->
            st.copy(
                store = st.store.copy(chats = listOf(copy) + st.store.chats, activeChatId = copy.id),
                openTabs = (st.openTabs + copy.id).distinct(),
                page = "chat"
            )
        }
        persist()
    }

    fun deleteChat(id: String) {
        if (_ui.value.generating && _ui.value.streamTarget == "chat:$id") {
            showNotice("Stop the current reply before deleting this chat.", "warn")
            return
        }
        val cur = _ui.value
        val idx = cur.store.chats.indexOfFirst { it.id == id }
        if (idx < 0) return
        val remaining = cur.store.chats.filter { it.id != id }
        val newActive = if (cur.store.activeChatId == id) remaining.firstOrNull { !it.archived }?.id else cur.store.activeChatId
        _ui.update { st ->
            st.copy(
                store = st.store.copy(chats = remaining, activeChatId = newActive, chatMemorySummaries = SolarMemory.deleteSummary(st.store.chatMemorySummaries, id)),
                openTabs = st.openTabs.filter { it != id }
            )
        }
        persist()
        // v2.4.7 — silent: deleting a chat shows no banner.
    }

    fun clearAllChats() {
        val cur = _ui.value
        if (cur.store.chats.isEmpty()) {
            showNotice("There are no chats to clear.", "warn")
            return
        }
        _ui.update { st ->
            st.copy(
                store = st.store.copy(chats = emptyList(), activeChatId = null, chatMemorySummaries = emptyList()),
                openTabs = emptyList(),
                incognitoMsgs = emptyList(),
                ephemeralMsgs = emptyList()
            )
        }
        persist()
        // v2.4.7 — silent: clearing all chats shows no banner.
    }

    // ================= Attachments =================

    /** v2.5.0 — files up to MAX_FILE_BYTES are read at pick time; extracted text is kept up to
     *  MAX_TEXT_CHARS per file; total attached text is capped at this many characters. */
    private val MAX_TOTAL_ATTACHMENT_CHARS = 2_000_000

    fun addAttachment(name: String, text: String, label: String = "", coverage: String = "", status: String = "ok") {
        val cur = _ui.value
        if (cur.attachments.size >= 10) {
            showNotice("You can attach up to 10 files.", "error")
            return
        }
        val total = cur.attachments.filter { it.image == null }.sumOf { it.text.length } + text.length
        if (total > MAX_TOTAL_ATTACHMENT_CHARS) {
            showNotice("Attachments are limited to 2 MB of text in total.", "error")
            return
        }
        _ui.update { it.copy(attachments = it.attachments + Attachment(name, text, label = label, coverage = coverage, status = status)) }
        // v2.4.7 — silent: the attachment chip is the confirmation.
    }

    /**
     * v2.5.0 → v3.4.0 — single entry point for "Attach file" picks. Reads the content:// URI
     * right away (while the OpenDocument grant is valid), routes a picked picture into the
     * photo pipeline, and otherwise runs the deep file-intelligence engine
     * ([FileIntelligenceAndroid.analyze]: PDFBox text + PdfRenderer/ML Kit OCR for scanned PDFs,
     * structured DOCX/XLSX/PPTX/ODT/EPUB, CSV/JSON/YAML/log stats, ZIP/JAR/APK listing, source
     * code outline, audio/video metadata) while the header capsule shows "Reading PDF…" /
     * "Scanning file…" and the files-review icon is up.
     */
    fun addFileFromUri(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            // v2.5.4 — reading/importing an attached file or photo shows the files-review icon.
            _ui.update { it.copy(reviewingFiles = true) }
            var name = "file"
            try {
                name = FileIo.displayName(app, uri)
                val mime = try { app.contentResolver.getType(uri) ?: "" } catch (_: Exception) { "" }
                val bytes = FileIo.readBytesLimited(app, uri, DocumentExtractor.MAX_FILE_BYTES)
                if (bytes == null) {
                    showNotice("\"$name\" is too large — files up to 8 MB are supported.", "error")
                    return@launch
                }
                if (VisionTools.isImageName(name, mime)) {
                    _ui.update { it.copy(streamingStatus = "Reading image…") }
                    val img = ImageIo.importImageBytes(app, bytes, name)
                    if (img != null) addImageAttachment(img) else showNotice("Couldn't read that photo.", "error")
                    return@launch
                }
                // v3.4.0 — deep multi-format analysis with the live capsule status.
                val doc = FileIntelligenceAndroid.analyze(app, bytes, name, mime) { status ->
                    _ui.update { st -> if (st.reviewingFiles) st.copy(streamingStatus = status) else st }
                }
                if (doc == null || (doc.text.isBlank() && doc.status == "ok")) {
                    showNotice("Couldn't read \"$name\" — this file type isn't supported.", "error")
                    return@launch
                }
                addAttachment(name, doc.text, doc.label, doc.coverage, doc.status)
            } catch (_: Exception) {
                showNotice("Could not read that file.", "error")
            } finally {
                _ui.update { it.copy(reviewingFiles = false, streamingStatus = null) }
            }
        }
    }

    /** v2.5.4 — lets the UI show the files-review icon while a picked/captured photo is imported. */
    fun setReviewingFiles(on: Boolean) = _ui.update { it.copy(reviewingFiles = on) }

    fun removeAttachment(index: Int) {
        val cur = _ui.value
        val item = cur.attachments.getOrNull(index) ?: return
        // Removing a draft photo deletes its local copy too (sent photos stay in their messages).
        item.image?.let { img ->
            runCatching {
                val f = java.io.File(java.io.File(filesDir, "attachments"), img.file)
                if (f.exists()) f.delete()
            }
        }
        _ui.update { st ->
            if (index !in st.attachments.indices) st
            else st.copy(attachments = st.attachments.toMutableList().also { it.removeAt(index) })
        }
    }

    /** v2.3.5 — adds a locally saved photo (camera or gallery) to the current draft. */
    fun addImageAttachment(img: DarlexImage) {
        val cur = _ui.value
        if (cur.attachments.size >= 10) {
            showNotice("You can attach up to 10 items.", "error")
            return
        }
        if (cur.attachments.any { it.image?.file == img.file }) return
        _ui.update { it.copy(attachments = it.attachments + Attachment(name = img.name, text = "", image = img)) }
        // v2.4.7 — silent: the attachment chip is the confirmation.
    }

    fun clearAttachments() = _ui.update { it.copy(attachments = emptyList()) }

    // ================= On-device memory (v2.9.8) =================

    /**
     * v2.9.8 — refreshes the chat's summary and extracts durable facts from its latest user
     * turn. Anonymous mode, disabled memory and disabled auto-learning are all no-ops.
     */
    private fun learnIntoMemory(chatId: String, now: Long) {
        val cur = _ui.value
        val s = cur.store.settings
        if (cur.incognito || !s.memoryEnabled || !s.memoryAutoLearn) return
        val chat = DataStore.findChat(cur.store, chatId) ?: return
        val res = SolarMemory.learnAfterTurn(
            items = cur.store.memoryItems,
            summaries = cur.store.chatMemorySummaries,
            chatId = chat.id,
            title = chat.title,
            messages = chat.messages,
            now = now,
            incognito = cur.incognito,
            enabled = s.memoryEnabled,
            autoLearn = s.memoryAutoLearn
        )
        if (!res.changed) return
        _ui.update { st ->
            st.copy(store = st.store.copy(memoryItems = res.items, chatMemorySummaries = res.summaries))
        }
    }

    /** Adds a memory typed on Settings → Memory (secrets are refused with one inline notice). */
    fun addMemory(text: String, category: String = MemoryCategory.NOTE): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        if (MemoryGuard.containsSecret(clean)) {
            showNotice(MemoryGuard.SECRET_REFUSED_NOTICE, "warn", autoMs = 5000L)
            return false
        }
        val items = SolarMemory.addItem(_ui.value.store.memoryItems, clean, category, null, System.currentTimeMillis())
        _ui.update { it.copy(store = it.store.copy(memoryItems = items)) }
        persist()
        return true
    }

    fun editMemory(id: String, text: String, category: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        if (MemoryGuard.containsSecret(clean)) {
            showNotice(MemoryGuard.SECRET_REFUSED_NOTICE, "warn", autoMs = 5000L)
            return false
        }
        val items = SolarMemory.editItem(_ui.value.store.memoryItems, id, clean, category, System.currentTimeMillis())
        _ui.update { it.copy(store = it.store.copy(memoryItems = items)) }
        persist()
        return true
    }

    fun toggleMemoryPin(id: String) {
        val items = SolarMemory.togglePin(_ui.value.store.memoryItems, id, System.currentTimeMillis())
        _ui.update { it.copy(store = it.store.copy(memoryItems = items)) }
        persist()
    }

    fun deleteMemory(id: String) {
        val items = SolarMemory.deleteItem(_ui.value.store.memoryItems, id)
        _ui.update { it.copy(store = it.store.copy(memoryItems = items)) }
        persist()
    }

    fun deleteMemorySummary(chatId: String) {
        val summaries = SolarMemory.deleteSummary(_ui.value.store.chatMemorySummaries, chatId)
        _ui.update { it.copy(store = it.store.copy(chatMemorySummaries = summaries)) }
        persist()
    }

    /** Clears every saved memory and conversation summary — actual chats are untouched. */
    fun clearAllMemories() {
        _ui.update { it.copy(store = it.store.copy(memoryItems = emptyList(), chatMemorySummaries = emptyList())) }
        persist()
    }

    // ================= Sending / generation =================

    fun sendMessage(textOverride: String? = null) {
        if (_ui.value.generating) return
        val rawText = (textOverride ?: _ui.value.draft).trim()
        val atts = _ui.value.attachments
        if (rawText.isEmpty() && atts.isEmpty()) return
        // v2.9.7 — soft daily quota: blocks a new AI request only once today's 1,000 units are
        // used, with one clean inline notice naming the 4 AM reset. Nothing routine is shown.
        val quota = quotaForNewRequest()
        if (quota.blocked) {
            showNotice(DailyQuota.BLOCKED_NOTICE, "warn", autoMs = 6000L)
            return
        }
        // v2.9.10 — send cue for every send path (send button, IME Enter, voice auto-send).
        TaskSoundController.play(getApplication(), TaskSoundEvent.SEND)
        val cur = _ui.value

        val names = atts.joinToString(", ") { it.name }
        val imageList = atts.mapNotNull { a ->
            a.image?.let { img ->
                if (a.description.isNotBlank() && img.description.isBlank()) img.copy(description = a.description) else img
            }
        }
        val textAtts = atts.filter { it.image == null }
        // v2.5.0 — small/medium files go into the prompt in full; large files get an overview
        // + outline in the prompt and their full text is stored on the message for RAG.
        // v3.4.0 — the deep file-intelligence metadata (label / coverage / status) rides along
        // into the protected [Attached file — …] block.
        val fileMeta = textAtts.associate { a ->
            a.name to ExtractedDocument(a.text, DocumentExtractor.extensionOf(a.name), false, a.label, a.coverage, a.status)
        }
        val userContent = AttachmentContent.buildUserContent(
            rawText,
            textAtts.map { it.name to it.text },
            imageList,
            fileMeta
        )
        val docs = textAtts
            .filter { it.text.length > DocumentExtractor.SMALL_FILE_CHARS }
            .map { DarlexDoc(it.name, it.text.take(DocumentExtractor.MAX_STORED_DOC_CHARS)) }
        val shown = when {
            rawText.isNotEmpty() && atts.isEmpty() -> null
            rawText.isNotEmpty() && imageList.isEmpty() -> rawText + "\n\n📎 " + names
            rawText.isNotEmpty() -> rawText
            imageList.isNotEmpty() && textAtts.isEmpty() -> ""
            else -> "📎 Attached: $names"
        }
        // v2.8.0 — a clear request to interact with the phone (call, SMS, call log, contacts,
        // calendar, alarm/timer, battery/time, open app, flashlight) runs the device connection
        // system: device icon + model-free capsule, on-demand permission, verified execution,
        // then the AI answers from the verified result.
        val deviceAction = if (rawText.isNotEmpty() && atts.isEmpty()) {
            DeviceActionParser.parse(rawText)
        } else null
        // v2.5.5 — a clear image request (no attachments) creates an SVG image instead of text.
        val imagePrompt = deviceAction == null && rawText.isNotEmpty() && atts.isEmpty() && Tools.isImageCreationPrompt(rawText)
        // v3.4.3 — an intelligent weather question ("weather in Tokyo", "will it rain in NYC",
        // "do I need an umbrella today", "آب و هوای تهران"): the reply carries the live Weather
        // Card and Solar's grounded natural answer. Non-weather chat returns null here.
        val weatherQuestion = if (rawText.isNotEmpty() && atts.isEmpty() && deviceAction == null && !imagePrompt)
            WeatherIntentParser.parse(rawText) else null
        // v2.9.9 — AI browser control: a clear interactive web task (check prices on a store,
        // read a profile's latest post, register / sign up / log in / open <site> and …) routes
        // to the live Solar Browser when Browser control is on. Ordinary chat returns null here.
        val browserTask = if (rawText.isNotEmpty() && atts.isEmpty() && deviceAction == null && !imagePrompt &&
            weatherQuestion == null &&
            cur.store.settings.browserAgentEnabled) BrowserTaskDetector.detect(rawText) else null
        val now = System.currentTimeMillis()
        val oldMsgs = activeMessages(cur)
        val editingNow = cur.editingIndex in oldMsgs.indices
        // v3.0.0 — swipe-to-reply: attach the quoted message to this user turn (ignored while
        // editing an older message). Resolved against the live list so a deleted target is safe.
        val replyTarget = cur.replyingTo?.takeIf { !editingNow && it.index in oldMsgs.indices }
        val replyMsg = replyTarget?.let { oldMsgs.getOrNull(it.index) }
        val userMsg = DarlexMessage(
            role = "user",
            mid = DataStore.newMessageId(),
            content = userContent,
            shown = shown,
            ts = now,
            images = imageList,
            docs = docs,
            replyToId = replyMsg?.mid.orEmpty(),
            replyToIndex = if (replyMsg != null) replyTarget?.index ?: -1 else -1,
            replyToRole = if (replyMsg != null) replyTarget?.role.orEmpty() else "",
            replyToSnippet = if (replyMsg != null) replyTarget?.snippet.orEmpty() else ""
        )
        // v2.9.9 — a browser task's reply bubble starts with the compact Browser action card
        // (no streaming placeholder: the browser loop fills the reply when it finishes).
        val browserCard = browserTask?.let { BrowserCard.fromTask(it) }
        val aiMsg = DarlexMessage(role = "ai", mid = DataStore.newMessageId(), content = "", ts = now, streaming = browserTask == null, browserCard = browserCard)

        val baseMsgs = if (editingNow) oldMsgs.take(cur.editingIndex) else oldMsgs
        val newMsgs = baseMsgs + userMsg + aiMsg
        val aiIndex = newMsgs.size - 1

        val ragChunks = textAtts.flatMap { Tools.chunkText(it.text) }

        var nextUi = cur.copy(
            generating = browserTask == null,
            // v2.5.4 — a turn that carries attached documents (`docs`) or images (`images`)
            // shows the files-review icon while the reply is generated.
            reviewingFiles = imageList.isNotEmpty() || docs.isNotEmpty(),
            // v2.5.5 — image creation: painter icon + "Creating image…" capsule.
            creatingImage = imagePrompt,
            // v2.8.0 — device request: device phone icon + its model-free capsule status.
            deviceActive = deviceAction != null,
            devicePermissionRequest = null,
            deviceConfirm = null,
            streamingStatus = if (browserTask != null) null else "Thinking…",
            readingPages = false,
            writing = false,
            draft = "",
            editingIndex = -1,
            replyingTo = null,
            attachments = emptyList(),
            ragChunks = ragChunks,
            incognitoMsgs = if (cur.incognito) newMsgs else cur.incognitoMsgs,
            ephemeralMsgs = if (!cur.incognito && !cur.store.settings.saveHistory) newMsgs else cur.ephemeralMsgs,
            store = if (!cur.incognito && cur.store.settings.saveHistory) {
                val activeId = cur.store.activeChatId
                if (activeId == null || DataStore.findChat(cur.store, activeId) == null) {
                    val id = DataStore.newId()
                    val title = Tools.titleFromText(if (rawText.isNotEmpty()) rawText else "Attached files")
                    val chat = DarlexChat(id = id, title = title, messages = newMsgs, updatedAt = now)
                    cur.store.copy(chats = listOf(chat) + cur.store.chats, activeChatId = id)
                } else {
                    cur.store.copy(chats = cur.store.chats.map { c ->
                        if (c.id == activeId) {
                            val isFirst = c.messages.isEmpty()
                            c.copy(
                                title = if (isFirst && rawText.isNotEmpty()) Tools.titleFromText(rawText) else c.title,
                                messages = newMsgs,
                                updatedAt = now
                            )
                        } else c
                    })
                }
            } else cur.store
        )
        nextUi = nextUi.copy(
            openTabs = nextUi.store.activeChatId?.let { (cur.openTabs + it).distinct() } ?: cur.openTabs,
            streamTarget = targetFor(nextUi),
            streamIndex = aiIndex
        )
        // v2.5.5 — an SVG image request reads "Creating image…" from the very first frame.
        if (imagePrompt) nextUi = nextUi.copy(streamingStatus = "Creating image…")
        // v3.4.0 — the header capsule names the exact recognition step from the first frame:
        // "Reading image…" for photos, "Reading PDF…" for PDFs, "Scanning file…" for other files.
        if (browserTask == null && deviceAction == null && !imagePrompt) {
            val firstStatus = when {
                imageList.isNotEmpty() -> "Reading image…"
                textAtts.any { DocumentExtractor.extensionOf(it.name) == "pdf" } -> "Reading PDF…"
                textAtts.isNotEmpty() -> "Scanning file…"
                else -> null
            }
            if (firstStatus != null) nextUi = nextUi.copy(streamingStatus = firstStatus)
        }
        // v2.8.0 — a device request reads its model-free device status from the very first frame.
        if (deviceAction != null) nextUi = nextUi.copy(streamingStatus = deviceAction.capsuleLabel())
        // v3.4.3 — a weather question reads "Checking weather…" from the very first frame.
        if (weatherQuestion != null) nextUi = nextUi.copy(streamingStatus = "Checking weather…")
        _ui.value = nextUi
        persist()
        if (deviceAction != null) {
            // v2.8.0 — device turns execute through the device connection system first.
            startDeviceAction(deviceAction, nextUi.streamTarget, aiIndex, baseMsgs + userMsg)
        } else if (browserTask != null) {
            // v2.10.2 — permission-only browser control: the hidden WebView runs offscreen and
            // starts the autonomous agent immediately; nothing opens on screen and there is no
            // user-facing browser. The reply bubble shows the live task card and inline prompts.
            val target = nextUi.streamTarget ?: "chat:"
            browserSession = BrowserSession(browserTask, target, aiIndex, cur.incognito)
            browserCancel?.abort()
            browserJob?.cancel()
            browserPageFinishedAt = 0L
            _ui.update { st ->
                st.copy(
                    browser = browserUiFor(browserTask, target, aiIndex, BrowserAgentStatus.READY).copy(
                        stepText = BrowserAgentStatus.stepLine(1, browserTask)
                    ),
                    browserOpen = false
                )
            }
        } else {
            launchFetch(baseMsgs + userMsg, nextUi.streamTarget, aiIndex, null)
        }
    }

    fun editMessage(index: Int) {
        val cur = _ui.value
        if (cur.generating) return
        val msgs = activeMessages(cur)
        val msg = msgs.getOrNull(index) ?: return
        if (msg.role != "user") return
        _ui.update { it.copy(editingIndex = index, draft = msg.shown ?: msg.content, replyingTo = null, page = "chat") }
    }

    fun cancelEdit() {
        _ui.update { it.copy(editingIndex = -1, draft = "") }
    }

    fun regenerate(index: Int) {
        if (_ui.value.generating) return
        val msgs = activeMessages(_ui.value)
        if (index !in msgs.indices || msgs[index].role != "ai") return
        val old = msgs[index]
        val prefix = msgs.take(index)
        if (prefix.none { it.role == "user" }) return
        // v2.9.7 — same soft daily quota gate as a new message: one clean notice at the limit.
        val quota = quotaForNewRequest()
        if (quota.blocked) {
            showNotice(DailyQuota.BLOCKED_NOTICE, "warn", autoMs = 6000L)
            return
        }
        val cur = _ui.value
        val turn = prefix.lastOrNull { it.role == "user" }
        val placeholder = DarlexMessage(role = "ai", mid = DataStore.newMessageId(), content = "", ts = System.currentTimeMillis(), streaming = true)
        val newMsgs = prefix + placeholder
        val target = targetFor(cur)
        // v2.5.5 — regenerating an image request creates a fresh SVG image again.
        val imagePrompt = turn != null && turn.images.isEmpty() && turn.docs.isEmpty() &&
            !Tools.hasAttachmentBlocks(turn.content) &&
            Tools.isImageCreationPrompt(Tools.userTextOf(turn.content))
        var nextUi = cur.copy(
            generating = true,
            // v2.5.4 — regenerating a reply to a turn with attached documents or images.
            reviewingFiles = turn != null && (turn.images.isNotEmpty() || turn.docs.isNotEmpty()),
            creatingImage = imagePrompt,
            streamingStatus = "Thinking…",
            readingPages = false,
            writing = false,
            editingIndex = -1
        )
        // v2.5.5 — regenerating an image request starts in "Creating image…".
        if (imagePrompt) nextUi = nextUi.copy(streamingStatus = "Creating image…")
        nextUi = when {
            cur.incognito -> nextUi.copy(incognitoMsgs = newMsgs)
            !cur.store.settings.saveHistory -> nextUi.copy(ephemeralMsgs = newMsgs)
            else -> {
                val id = cur.store.activeChatId
                nextUi.copy(store = cur.store.copy(chats = cur.store.chats.map { c ->
                    if (c.id == id) c.copy(messages = newMsgs, updatedAt = System.currentTimeMillis()) else c
                }))
            }
        }
        nextUi = nextUi.copy(streamTarget = target, streamIndex = index)
        _ui.value = nextUi
        persist()
        launchFetch(prefix, target, index, old)
    }

    // ================= Device connection (v2.8.0) =================

    /**
     * Starts a confirmed device request: asks ONLY for the runtime permissions this exact
     * action needs (never upfront at launch) and otherwise executes it right away. The device
     * icon (deviceActive) and its model-free capsule label stay up through execution and the
     * AI's answer about the verified outcome.
     */
    private fun startDeviceAction(
        action: DeviceAction,
        target: String?,
        aiIndex: Int,
        history: List<DarlexMessage>
    ) {
        deviceRequestCounter++
        pendingDevice = PendingDevice(deviceRequestCounter, action, target, aiIndex, history)
        // v2.9.0 — action approval: sensitive actions ask for confirmation in chat first.
        val approval = _ui.value.store.settings.actionApproval
        if (ActionApproval.needsConfirmation(approval, action)) {
            _ui.update {
                it.copy(deviceConfirm = DeviceConfirmRequest(deviceRequestCounter, ActionApproval.confirmationText(action), action.describe()))
            }
            return
        }
        continueDeviceAction(deviceRequestCounter)
    }

    /** Confirmed in the action-approval dialog (Settings → Permissions → Action approval). */
    fun confirmDeviceAction(id: Long) {
        val d = _ui.value.deviceConfirm ?: return
        if (d.id != id) return
        _ui.update { it.copy(deviceConfirm = null) }
        continueDeviceAction(id)
    }

    /** Dismissed the action-approval dialog — the pending device turn is cancelled cleanly. */
    fun cancelDeviceAction() {
        val had = _ui.value.deviceConfirm != null
        _ui.update { it.copy(deviceConfirm = null) }
        if (had) stopGeneration()
    }

    private fun continueDeviceAction(requestId: Long) {
        val p = pendingDevice ?: return
        if (p.requestId != requestId) return
        val controller = DeviceController(getApplication())
        val missing = p.action.requiredPermissions().filterNot { controller.hasPermission(it) }
        if (missing.isNotEmpty()) {
            _ui.update { it.copy(devicePermissionRequest = DevicePermissionRequest(deviceRequestCounter, missing)) }
            return
        }
        runPendingDeviceAction()
    }

    /** Result of the on-demand permission dialog launched by [app.darlex.workspace.ui.DarlexRoot]. */
    fun onDevicePermissionsResult(granted: Map<String, Boolean>) {
        if (_ui.value.devicePermissionRequest == null) return
        _ui.update { it.copy(devicePermissionRequest = null) }
        // Whatever Mohammed chose, the action now runs: granted permissions execute for real;
        // denied ones fall back safely (dialer / SMS app) or report the denial honestly.
        runPendingDeviceAction()
    }

    private fun runPendingDeviceAction() {
        val p = pendingDevice ?: return
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val result = try {
                DeviceController(app).execute(p.action)
            } catch (t: Throwable) {
                DeviceActionResult(
                    ok = false,
                    action = p.action,
                    summary = "Couldn't complete this device action: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}".take(220)
                )
            }
            if (pendingDevice !== p) return@launch
            pendingDevice = null
            val cur = _ui.value
            if (!cur.generating || cur.streamTarget != p.target || cur.streamIndex != p.aiIndex) return@launch
            _ui.update { st ->
                if (st.streamTarget != p.target || st.streamIndex != p.aiIndex) st
                else st.copy(streamingStatus = "Thinking…")
            }
            launchFetch(
                p.history, p.target, p.aiIndex, null,
                deviceContext = result.toGroundingBlock(),
                deviceFallbackText = result.summary
            )
        }
    }

    private fun launchFetch(
        history: List<DarlexMessage>,
        target: String?,
        aiIndex: Int,
        fallback: DarlexMessage?,
        deviceContext: String? = null,
        deviceFallbackText: String? = null
    ) {
        val token = AiClient.CancelToken()
        cancelToken = token
        val settings = _ui.value.store.settings
        // v2.5.0 — file context: chunks from this send, or rebuilt from the large-document text
        // stored on the last user message (follow-up turns / reopened chats).
        val lastUserIdx = history.indexOfLast { it.role == "user" }
        val lastUser = history.getOrNull(lastUserIdx)
        // v2.9.8 — on-device memory: inject the compact memory context right after the Solar
        // identity prompt (AiClient places extraSys straight after the built-in identity rules,
        // ahead of any device grounding block). Anonymous mode never reads memory.
        val memUi = _ui.value
        val memSettings = memUi.store.settings
        val memoryContext = if (target != "incognito" && !memUi.incognito && memSettings.memoryEnabled) {
            MemoryRetriever.buildContext(
                prompt = lastUser?.let { Tools.userTextOf(it.content) }.orEmpty(),
                recent = history.dropLast(1).lastOrNull { it.role == "user" }?.let { Tools.userTextOf(it.content) }.orEmpty(),
                items = memUi.store.memoryItems,
                summaries = memUi.store.chatMemorySummaries,
                activeChatId = if (memSettings.saveHistory) memUi.store.activeChatId else null,
                incognito = false,
                enabled = true
            )
        } else ""
        val systemContext = listOf(memoryContext, deviceContext.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
            .ifBlank { null }
        // v2.5.4 — a turn that contains attached documents (`docs`) or images (`images`) keeps
        // the files-review icon up for the whole reply.
        val turnReviewsFiles = lastUser != null && (lastUser.images.isNotEmpty() || lastUser.docs.isNotEmpty())
        val docsRag = lastUser?.docs?.flatMap { Tools.chunkText(it.text) } ?: emptyList()
        val rag = _ui.value.ragChunks.ifEmpty { docsRag }
        // v2.5.0 — photos: every picture goes through the secret vision pipeline (free keyless
        // vision endpoints → cached description); keyed Gemini / OpenRouter also receive the
        // resized image parts directly.
        val imageSource = lastUser?.images ?: emptyList()
        val visionEligible = settings.aiApiKey.isNotBlank() &&
            (settings.aiProvider == "gemini" || settings.aiProvider == "openrouter")
        // v2.6.0 — a clear image request (with no attachments) creates a REAL AI-generated image
        // instead of text: painter icon, "Creating image…" capsule, the image saved on disk under
        // filesDir/generated and its path stored on the AI message. Raw SVG source is only
        // produced when the user literally asks for SVG (legacy v2.5.5 path).
        val imageCreation = deviceContext == null && lastUser != null && lastUser.images.isEmpty() && lastUser.docs.isEmpty() &&
            !Tools.hasAttachmentBlocks(lastUser.content) &&
            Tools.isImageCreationPrompt(Tools.userTextOf(lastUser.content))
        // v3.4.3 — weather question: fetch live Open-Meteo data before answering, attach the
        // Weather Card to the reply message and ground Solar's short answer on the exact numbers.
        val weatherIntent = if (deviceContext == null && !imageCreation && lastUser != null &&
            lastUser.images.isEmpty() && lastUser.docs.isEmpty() && !Tools.hasAttachmentBlocks(lastUser.content))
            WeatherIntentParser.parse(Tools.userTextOf(lastUser.content)) else null
        // v2.9.7 — a web search / page-reading turn weighs 2 units; tracked from the live status.
        val sawWeb = AtomicBoolean(false)
        generationJob = viewModelScope.launch(Dispatchers.IO) {
            // v3.4.3 — weather: live data first, then the grounded natural reply.
            var weatherReport: WeatherEngine.WeatherReport? = null
            var weatherGrounding = ""
            if (weatherIntent != null) {
                _ui.update { st ->
                    if (st.generating && st.streamTarget == target && st.streamIndex == aiIndex)
                        st.copy(streamingStatus = "Checking weather…", readingPages = false, writing = false)
                    else st
                }
                val curSettings = _ui.value.store.settings
                val unitNow = WeatherEngine.TempUnit.fromKey(curSettings.weatherUnit)
                var intent = weatherIntent
                if (intent.city.isNullOrBlank()) {
                    val lastCity = curSettings.weatherLastCity.trim()
                    if (lastCity.isNotBlank()) intent = intent.copy(city = lastCity)
                }
                val fetched: WeatherFetch = try {
                    if (!intent.city.isNullOrBlank()) {
                        WeatherClient.fetch(app(), intent.city!!, intent, System.currentTimeMillis())
                    } else {
                        val coords = WeatherClient.lastKnownCoordsIfGranted(app())
                        if (coords != null) WeatherClient.fetchByCoords(app(), coords.first, coords.second, intent, System.currentTimeMillis())
                        else WeatherFetch.NeedsCity
                    }
                } catch (_: Exception) {
                    WeatherFetch.Failed(WeatherEngine.WeatherFailure.NETWORK)
                }
                if (token.isAborted()) {
                    finishGeneration(target, aiIndex, AiClient.Result().apply { aborted = true }, fallback, countInQuota = false)
                    return@launch
                }
                when (fetched) {
                    is WeatherFetch.NeedsCity -> {
                        val r = AiClient.Result().apply { text = WeatherEngine.NO_CITY_REPLY }
                        finishGeneration(target, aiIndex, r, fallback, countInQuota = false)
                        return@launch
                    }
                    is WeatherFetch.Failed -> {
                        val r = AiClient.Result().apply { text = WeatherEngine.failureReply(fetched.failure) }
                        finishGeneration(target, aiIndex, r, fallback, countInQuota = false)
                        return@launch
                    }
                    is WeatherFetch.Ok -> {
                        val report = fetched.report
                        weatherReport = report
                        _ui.update { st ->
                            if (st.streamTarget != target || st.streamIndex != aiIndex) return@update st
                            val existing = getMessageAt(st, target ?: "", aiIndex) ?: return@update st
                            setMessageAt(st, target ?: "", aiIndex, existing.copy(weather = report))
                        }
                        persist()
                        if (curSettings.weatherLastCity != report.location) {
                            updateSettings { it.copy(weatherLastCity = report.location.take(60)) }
                        }
                        weatherGrounding = WeatherEngine.toGroundingBlock(report, intent, unitNow)
                        _ui.update { st ->
                            if (st.generating && st.streamTarget == target && st.streamIndex == aiIndex)
                                st.copy(streamingStatus = "Thinking…", readingPages = false, writing = false)
                            else st
                        }
                    }
                }
            }
            if (imageCreation) {
                _ui.update { st ->
                    if (st.generating && st.streamTarget == target && st.streamIndex == aiIndex)
                        st.copy(creatingImage = true, reviewingFiles = false, streamingStatus = "Creating image…")
                    else st
                }
                val prompt = lastUser?.let { Tools.userTextOf(it.content) } ?: ""
                if (Tools.isExplicitSvgRequest(prompt)) {
                    val svg = try {
                        AiClient.generateSvgImage(prompt, settings, { status ->
                            _ui.update { st ->
                                if (!st.generating || st.streamTarget != target || st.streamIndex != aiIndex) return@update st
                                st.copy(streamingStatus = status)
                            }
                        }, token)
                    } catch (_: Exception) {
                        ""
                    }
                    val result = AiClient.Result()
                    if (token.isAborted()) {
                        result.aborted = true
                    } else if (svg.isNotBlank()) {
                        result.text = "Created an SVG image."
                    } else {
                        result.error = true
                        result.text = "Couldn't create the image right now. Please try again in a moment."
                    }
                    finishGeneration(target, aiIndex, result, fallback, generatedSvg = svg.takeIf { it.isNotBlank() }, quotaAction = QuotaAction.IMAGE)
                    return@launch
                }
                val generated = try {
                    AiClient.generateAiImage(prompt, settings, { status ->
                        _ui.update { st ->
                            if (!st.generating || st.streamTarget != target || st.streamIndex != aiIndex) return@update st
                            st.copy(streamingStatus = status)
                        }
                    }, token)
                } catch (_: Exception) {
                    null
                }
                val result = AiClient.Result()
                var savedPath: String? = null
                if (token.isAborted()) {
                    result.aborted = true
                } else if (generated != null) {
                    savedPath = try {
                        ImageIo.saveGeneratedImage(filesDir, generated.bytes, generated.mime)
                    } catch (_: Exception) {
                        null
                    }
                }
                if (savedPath != null) {
                    result.text = "Created an image."
                } else if (!token.isAborted()) {
                    result.error = true
                    result.text = "Couldn't create the image right now. Please try again in a moment."
                }
                finishGeneration(target, aiIndex, result, fallback, generatedImagePath = savedPath, quotaAction = QuotaAction.IMAGE)
                return@launch
            }
            if (turnReviewsFiles) _ui.update { if (it.generating) it.copy(reviewingFiles = true) else it }
            val listener = object : AiClient.Listener {
                override fun onToken(fullText: String) {
                    _ui.update { st ->
                        // v2.4.6 — ignore a stale stream (e.g. an anonymous reply abandoned when
                        // anonymous mode was exited) so it can never touch the current chat.
                        if (st.streamTarget != target || st.streamIndex != aiIndex) return@update st
                        val existing = getMessageAt(st, target ?: "", aiIndex) ?: return@update st
                        // v2.7.1 — non-blank streamed content arrives → capsule says "Writing…"
                        // and the header shows the writing laptop icon.
                        setMessageAt(st, target ?: "", aiIndex, existing.copy(content = fullText))
                            .copy(writing = fullText.isNotBlank(), readingPages = false)
                    }
                }
                override fun onStatus(status: String) {
                    // v2.4.1 — status labels are entry-agnostic and generic ("Thinking…", "Processing…");
                    // no model/provider label is ever parsed or shown.
                    _ui.update { st ->
                        if (!st.generating || st.streamTarget != target || st.streamIndex != aiIndex) return@update st
                        // v2.7.1 — track the reading-pages flag from the live status: true only
                        // while the capsule reads "Reading pages…"; any other status (or blank
                        // once tokens stream) clears it, and a non-blank status leaves "Writing…".
                        val label = AiClient.conciseStatus(status)
                        // v3.2.2 — "Reading link…" (single pasted link) and "Reading pages…" both
                        // drive the open-page reading header icon.
                        val isReading = label == "Reading pages…" || label == "Reading link…"
                        // v2.9.7 — remember whether this turn searched the web / read pages.
                        if (label == "Searching web…" || isReading) sawWeb.set(true)
                        st.copy(
                            streamingStatus = status.ifBlank { null },
                            readingPages = isReading,
                            writing = status.isBlank() && st.writing
                        )
                    }
                }
            }
            var fetchHistory = history
            var imageDataUrls: List<String> = emptyList()
            if (imageSource.isNotEmpty() && token.isAborted().not()) {
                // v3.4.0 — multi-engine image recognition (on-device ML Kit suite + cloud vision
                // cascade fused into one protected [Visual analysis — …] block per image).
                val question = lastUser?.let { Tools.userTextOf(it.content) }.orEmpty()
                val described = describeImagesSilently(imageSource, question, listener, token)
                if (described !== imageSource) {
                    val userIndex = lastUserIdx
                    if (userIndex in history.indices) {
                        _ui.update { st ->
                            if (st.streamTarget != target || st.streamIndex != aiIndex) return@update st
                            val existing = getMessageAt(st, target ?: "", userIndex) ?: return@update st
                            setMessageAt(st, target ?: "", userIndex, existing.copy(images = described))
                        }
                        persist()
                    }
                    fetchHistory = history.mapIndexed { i, m -> if (i == userIndex) m.copy(images = described) else m }
                }
                if (visionEligible) imageDataUrls = buildImageDataUrls(described)
                listener.onStatus("Thinking…")
            }
            val result = try {
                val groundedContext = listOf(systemContext.orEmpty(), weatherGrounding)
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n")
                    .ifBlank { null }
                AiClient.fetch(fetchHistory, settings, rag, groundedContext, listener, token, imageDataUrls)
            } catch (e: Exception) {
                AiClient.Result().apply {
                    error = true
                    text = "Sorry, something went wrong: ${e.message ?: e.toString()}"
                }
            }
            // v3.4.3 — if the AI request itself failed, the verified live numbers still answer
            // naturally: the Weather Card stays and the reply becomes a local summary.
            val wReport = weatherReport
            if (wReport != null && result.error && !result.aborted) {
                val liveUnit = WeatherEngine.TempUnit.fromKey(_ui.value.store.settings.weatherUnit)
                result.error = false
                result.text = WeatherEngine.summaryReply(wReport, weatherIntent, liveUnit)
            }
            // v2.8.0 — if the AI reply fails on a device turn, still report the verified device
            // outcome honestly instead of hiding it behind a generic connection error.
            // v2.9.7 — the completed turn's quota weight: image 5, files 3, web 2, chat 1.
            val quotaAction = when {
                imageCreation -> QuotaAction.IMAGE
                turnReviewsFiles || lastUser?.images?.isNotEmpty() == true || lastUser?.docs?.isNotEmpty() == true -> QuotaAction.FILES
                sawWeb.get() -> QuotaAction.WEB
                else -> QuotaAction.CHAT
            }
            if (deviceFallbackText != null && !result.aborted && (result.error || result.text.isBlank())) {
                val fallbackResult = AiClient.Result()
                fallbackResult.text = deviceFallbackText
                fallbackResult.provider = result.provider
                finishGeneration(
                    target, aiIndex, fallbackResult, fallback,
                    quotaAction = quotaAction,
                    // The AI request itself failed here — the device summary answered instead, so
                    // it never counts toward the daily quota.
                    countInQuota = false
                )
            } else {
                finishGeneration(target, aiIndex, result, fallback, quotaAction = quotaAction)
            }
        }
    }

    /**
     * v3.4.0 — the multi-engine image recognition pipeline. For each attached photo without a
     * cached block:
     *  1. decode a crisp ≤1536 px EXIF-upright bitmap + compute stats (palette, brightness,
     *     contrast, size; camera EXIF only when not anonymous);
     *  2. run the bundled on-device ML Kit suite in parallel (OCR, labels, objects, barcodes,
     *     faces) with per-detector timeouts ([VisionEngine.analyze]);
     *  3. online: run the dedicated pure-vision cloud cascade ([AiClient.fetchVisionAnalysis]) with
     *     the structured prompt, the user's question and an OCR hint — never Solar's persona;
     *  4. fuse everything with [VisionFusion.formatBlock] into one protected
     *     `[Visual analysis — …]` block cached on DarlexImage.description so follow-ups and
     *     reopened chats never re-describe the image.
     * On-device evidence always survives; a cloud failure leaves an honest note in the block.
     */
    private fun describeImagesSilently(
        images: List<DarlexImage>,
        question: String,
        listener: AiClient.Listener,
        token: AiClient.CancelToken
    ): List<DarlexImage> {
        // v2.5.4 — silently describing / OCRing images shows the files-review icon.
        _ui.update { if (it.generating) it.copy(reviewingFiles = true) else it }
        val dir = java.io.File(filesDir, "attachments")
        var changed = false
        val out = ArrayList<DarlexImage>()
        val online = try { checkOnline() } catch (_: Exception) { true }
        val anonymous = _ui.value.incognito || _ui.value.streamTarget == "incognito"
        for (img in images) {
            if (img.description.isNotBlank()) { out.add(img); continue }
            var desc = ""
            if (!token.isAborted()) {
                var bmp: android.graphics.Bitmap? = null
                try {
                    val f = java.io.File(dir, img.file)
                    if (img.file.isNotBlank() && f.exists()) {
                        listener.onStatus("Reading image…")
                        bmp = ImageIo.decodeForVision(f)
                        if (bmp != null) {
                            val cam = if (anonymous) "" else ImageIo.loadCameraSummary(app(), img.file)
                            val stats = ImageIo.imageStats(bmp, f.length(), cam)
                            // Bundled on-device suite: OCR + labels + objects + barcodes + faces.
                            val onDevice = VisionEngine.analyze(bmp)
                            var cloudText = ""
                            var cloudOk = false
                            if (online) {
                                val jpeg = ImageIo.visionJpegBytes(f)
                                if (jpeg != null && jpeg.isNotEmpty()) {
                                    val prompt = VisionFusion.visionPrompt(question, VisionFusion.onDeviceHint(onDevice))
                                    val res = AiClient.fetchVisionAnalysis(jpeg, "image/jpeg", prompt, listener, token)
                                    if (res.ok && res.text.isNotBlank()) { cloudText = res.text; cloudOk = true }
                                }
                            }
                            desc = VisionFusion.formatBlock(img.name, stats, onDevice, cloudText, cloudOk, question)
                        }
                    }
                    if (desc.isBlank()) {
                        // No decodable bitmap (missing/corrupt file): honest dimensions + color only.
                        val stats = if (img.file.isNotBlank() && f.exists()) ImageIo.localStats(f) else null
                        val pal = stats?.let { listOf(PaletteColor(it.first, VisionTools.colorName(it.first) ?: "unknown", 100)) } ?: emptyList()
                        desc = VisionFusion.formatBlock(
                            img.name,
                            VisionImageStats(img.width, img.height, if (f.exists()) f.length() else 0L, pal, stats?.second ?: 0, 0, ""),
                            VisionOnDevice(), "", false, question
                        )
                    }
                } catch (_: Exception) {} finally {
                    try { bmp?.recycle() } catch (_: Exception) {}
                }
            }
            if (desc.isNotBlank()) { out.add(img.copy(description = desc)); changed = true } else out.add(img)
        }
        return if (changed) out else images
    }

    private fun app(): Application = getApplication()

    /** Reads attached photos from filesDir/attachments as resized base64 data URLs (≤1024 px JPEG). */
    private fun buildImageDataUrls(images: List<DarlexImage>): List<String> {
        val out = ArrayList<String>()
        var total = 0
        val dir = java.io.File(filesDir, "attachments")
        for (img in images) {
            try {
                if (img.file.isBlank()) continue
                val f = java.io.File(dir, img.file)
                if (!f.exists()) continue
                val bytes = ImageIo.visionJpegBytes(f) ?: continue
                if (bytes.isEmpty()) continue
                val url = AiClient.base64DataUrl(bytes, "image/jpeg")
                if (total + url.length > 1_500_000) break
                total += url.length
                out.add(url)
            } catch (_: Exception) {}
        }
        return out
    }

    private fun finishGeneration(
        target: String?,
        aiIndex: Int,
        result: AiClient.Result,
        fallback: DarlexMessage?,
        generatedSvg: String? = null,
        generatedImagePath: String? = null,
        quotaAction: QuotaAction = QuotaAction.CHAT,
        countInQuota: Boolean = true
    ) {
        val curUi = _ui.value
        // v2.4.6 — a stream that no longer matches the active one (e.g. an anonymous reply the
        // user abandoned by exiting anonymous mode) must not touch the current chat state.
        if (curUi.streamTarget != target || curUi.streamIndex != aiIndex) return
        pendingDevice = null
        var errorNotice: String? = null
        // v3.1.0 — clean the reply body (no inline [1] tags, trailing "Sources:" blocks or raw URL
        // dumps) and keep the unique sources for the compact Sources card under the answer.
        val extracted = SourcesExtractor.extractAndClean(result.text, result.sources)
        val shownText = extracted.cleanText
        val shownSources = extracted.sources
        _ui.update { st ->
            var cur = st
            val existing = getMessageAt(cur, target ?: "", aiIndex)
            if (result.error && fallback != null) {
                cur = setMessageAt(cur, target ?: "", aiIndex, fallback.copy(streaming = false, error = false))
                errorNotice = "Couldn't regenerate — kept the previous reply."
            } else if (result.aborted && result.text.isBlank()) {
                cur = removeMessageAt(cur, target ?: "", aiIndex)
            } else if (existing != null) {
                val finalMsg = existing.copy(
                    content = shownText,
                    streaming = false,
                    error = result.error,
                    provider = if (result.provider.isNotBlank()) result.provider else if (result.error) null else existing.provider,
                    ts = System.currentTimeMillis(),
                    generatedSvg = if (!generatedSvg.isNullOrBlank()) generatedSvg else existing.generatedSvg,
                    generatedImagePath = if (!generatedImagePath.isNullOrBlank()) generatedImagePath else existing.generatedImagePath,
                    sources = shownSources
                )
                cur = setMessageAt(cur, target ?: "", aiIndex, finalMsg)
            }
            cur.copy(
                generating = false,
                reviewingFiles = false,
                creatingImage = false,
                readingPages = false,
                writing = false,
                deviceActive = false,
                devicePermissionRequest = null,
                deviceConfirm = null,
                streamingStatus = null,
                streamTarget = null,
                streamIndex = -1,
                notice = errorNotice?.let { msg ->
                    noticeCounter++
                    Notice(noticeCounter, msg, "warn", 3500L)
                } ?: cur.notice
            )
        }
        // v2.9.7 — count one completed, successful user-triggered action in today's quota;
        // failed, aborted and partial-error results are never counted.
        // v2.9.8 — a completed normal-chat turn refreshes this chat's summary and any durable
        // facts (never anonymous; the helper itself checks memoryEnabled / memoryAutoLearn).
        if (!result.error && !result.aborted && result.text.isNotBlank() && target != null && target.startsWith("chat:")) {
            learnIntoMemory(target.removePrefix("chat:"), System.currentTimeMillis())
        }
        val counted = countInQuota && !result.error && !result.aborted && result.text.isNotBlank()
        if (counted) recordQuota(quotaAction) else persist()
        if (result.error && result.text.isNotBlank() && !result.aborted) {
            showNotice("The AI request failed. Tap regenerate to try again.", "error", autoMs = 5000L)
        }
    }

    // ================= AI browser control (v2.9.9 → v2.10.2 permission-only engine) =================

    private var browserSessionSeq: Long = 0L

    private fun browserUiFor(task: BrowserTask, target: String, index: Int, status: String): BrowserAgentUi =
        BrowserAgentUi(
            kind = task.kind,
            badge = task.badge,
            site = task.site,
            query = task.query,
            prompt = task.prompt,
            title = task.query,
            url = task.url,
            currentUrl = task.url,
            status = status,
            step = 0,
            stepText = task.initialStepText(),
            sourceUrl = task.url,
            messageIndex = index,
            messageTarget = target,
            queueLabel = queueLabelFor(task, 0),
            stepTotal = BrowserAgentLimits.MAX_AGENT_STEPS,
            sessionId = ++browserSessionSeq
        )

    private fun queueLabelFor(task: BrowserTask, index: Int): String {
        val q = task.queue
        if (q.isEmpty()) return ""
        val i = index.coerceIn(0, q.size - 1)
        return "Site " + (i + 1) + " of " + q.size + " (" + q[i].site + ")"
    }

    private fun updateBrowserCard(session: BrowserSession?, target: String?, index: Int, status: String, done: Boolean) {
        if (session == null && target == null) return
        val t = session?.target ?: target ?: return
        val i = session?.aiIndex ?: index
        _ui.update { st ->
            val msg = getMessageAt(st, t, i) ?: return@update st
            val card = msg.browserCard ?: return@update st
            setMessageAt(st, t, i, msg.copy(browserCard = card.copy(status = status, done = done)))
        }
    }

    private fun updateBrowserState(block: (BrowserAgentUi) -> BrowserAgentUi) {
        _ui.update { st ->
            val b = st.browser ?: return@update st
            st.copy(browser = block(b))
        }
    }

    /** Appends one line to the live collapsible step timeline (mirrored into the UI state). */
    private fun addTimeline(session: BrowserSession, title: String, status: String) {
        if (session.finished) return
        val entry = BrowserStepUi(index = session.timeline.size + 1, title = title, status = status)
        session.timeline.add(entry)
        while (session.timeline.size > 40) session.timeline.removeAt(0)
        val list = session.timeline.toList()
        updateBrowserState { it.copy(timeline = list) }
    }

    /** Called by the hidden offscreen WebView host once it is attached: starts the AI loop automatically. */
    fun onBrowserHostReady() {
        val s = browserSession ?: return
        if (s.finished) return
        val b = _ui.value.browser ?: return
        if (b.running || b.waiting || b.done || b.stopped) return
        if (!s.started) {
            s.started = true
            launchBrowserSteps(s, navigateFirst = !s.navigated)
        }
    }

    /** Called by the hidden WebView client whenever a main-frame page finishes loading. */
    fun onBrowserPageFinished(url: String) {
        browserPageFinishedAt = System.currentTimeMillis()
    }

    /**
     * Inline permission card — Allow: the user allowed the step Solar paused on (e.g. "Confirm
     * final action"). The guarded action runs once and the loop carries on; an explicit
     * ask_permission from the planner simply lets the planner re-plan from the current page.
     */
    fun allowBrowserPermission() {
        val session = browserSession ?: return
        if (session.finished) return
        val pending = session.pendingPermissionAction
        session.pendingPermissionAction = null
        session.forcedAction = if (pending != null && pending !is BrowserAction.AskPermission && pending !is BrowserAction.AskUser) pending else null
        addTimeline(session, "Permission granted — continuing", "info")
        resumeBrowser()
    }

    /** Inline permission card — Deny: cancels the paused step and stops the task cleanly. */
    fun denyBrowserPermission() {
        val session = browserSession
        if (session != null && !session.finished) {
            addTimeline(session, "Permission denied — stopped", "permission")
            session.pendingPermissionAction = null
            session.forcedAction = null
        }
        stopBrowserTaskInternal("Stopped — permission denied.")
    }

    /** Inline permission card — resumes the loop from the current page. */
    fun resumeBrowser() {
        val session = browserSession ?: return
        if (session.finished) return
        session.userTookOver = false
        session.pendingPermissionAction = null
        updateBrowserState { it.copy(permission = null, waiting = false) }
        launchBrowserSteps(session, navigateFirst = !session.navigated && session.forcedAction == null)
    }

    /** Inline task card — Stop: end the task now (never counted in the daily quota). */
    fun stopBrowserTask() {
        stopBrowserTaskInternal("Browser task stopped before it finished.")
    }

    private fun stopBrowserTaskInternal(note: String) {
        val session = browserSession
        browserCancel?.abort()
        if (session != null) {
            session.finished = true
            session.userTookOver = false
            session.pendingPermissionAction = null
            session.forcedAction = null
        }
        browserJob?.cancel()
        if (session == null) {
            _ui.update { st ->
                st.copy(
                    generating = false,
                    streamingStatus = null,
                    browser = st.browser?.copy(running = false, waiting = false, stopped = true, permission = null, status = BrowserAgentStatus.STOPPED, handoff = "", stepText = "Stopped")
                )
            }
            return
        }
        _ui.update { st ->
            val msg = getMessageAt(st, session.target, session.aiIndex)
            var next = st
            if (msg != null) {
                val content = if (msg.content.isBlank()) note else msg.content
                next = setMessageAt(st, session.target, session.aiIndex, msg.copy(
                    content = content,
                    streaming = false,
                    browserCard = msg.browserCard?.copy(status = BrowserAgentStatus.STOPPED, done = false)
                ))
            }
            next.copy(
                generating = false,
                streamingStatus = null,
                streamTarget = null,
                streamIndex = -1,
                browser = next.browser?.copy(running = false, waiting = false, stopped = true, done = false, permission = null, status = BrowserAgentStatus.STOPPED, handoff = "", stepText = "Stopped")
            )
        }
        persist()
    }

    private fun browserActionTarget(action: BrowserAction): String = when (action) {
        is BrowserAction.Navigate -> action.url
        is BrowserAction.Click -> action.label.ifBlank { action.elementId }
        is BrowserAction.Type -> action.label.ifBlank { action.elementId }
        is BrowserAction.MultiType -> action.fields.joinToString(",") { it.elementId }
        is BrowserAction.Select -> action.value
        is BrowserAction.PressKey -> action.key
        is BrowserAction.Scroll -> action.direction
        is BrowserAction.Wait -> action.reason
        is BrowserAction.ExtractList -> action.focus
        is BrowserAction.AskPermission -> action.kind
        is BrowserAction.AskUser -> "user"
        is BrowserAction.Extract -> action.focus
        else -> ""
    }

    private fun collectedNote(session: BrowserSession): String {
        val cmp = session.collected.comparisonMarkdown() ?: return ""
        return "\n\n" + cmp
    }

    private fun launchBrowserSteps(session: BrowserSession, navigateFirst: Boolean) {
        if (session.finished) return
        browserCancel?.abort()
        val token = AiClient.CancelToken()
        browserCancel = token
        val task = session.task
        val settings = _ui.value.store.settings
        session.userTookOver = false
        val runningLabel = BrowserAgentStatus.running(task)
        val curUrl = _ui.value.browser?.currentUrl?.takeIf { it.isNotBlank() } ?: task.url
        updateBrowserState {
            it.copy(
                running = true, waiting = false, stopped = false, done = false,
                status = runningLabel, handoff = "", permission = null, currentUrl = curUrl,
                stepText = BrowserAgentStatus.stepLine(maxOf(1, session.guard.stepsDone + 1), task)
            )
        }
        updateBrowserCard(session, null, -1, runningLabel, false)
        _ui.update { st ->
            st.copy(
                generating = true,
                streamingStatus = runningLabel,
                readingPages = false,
                writing = false,
                creatingImage = false,
                reviewingFiles = false,
                deviceActive = false
            )
        }

        browserJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                if (navigateFirst) {
                    session.navigated = true
                    val first = task.sites().firstOrNull() ?: BrowserQueueItem(task.site, task.url, task.query)
                    session.currentSite = first.site.ifBlank { task.site }
                    updateBrowserState { it.copy(step = 1, stepText = BrowserAgentStatus.stepLine(1, task), queueLabel = queueLabelFor(task, 0)) }
                    addTimeline(session, "Opening " + session.currentSite, "info")
                    loadAndWaitBrowser(token, first.url)
                    if (token.isAborted()) return@launch
                    settleBrowser(token)
                    if (token.isAborted()) return@launch
                    session.lastFingerprint = BrowserPageFingerprint.of(browserSnapshot())
                    session.lastSourceUrl = BrowserAgentBridge.currentUrl().ifBlank { first.url }
                    updateBrowserState { it.copy(currentUrl = session.lastSourceUrl) }
                }
                var finalSummary = ""
                var finalFindings: List<String> = emptyList()
                var finalSourceUrl = ""
                var outcome = ""
                while (true) {
                    if (token.isAborted() || session.finished) return@launch
                    if (!session.guard.canTakeStep()) { outcome = "limit"; break }
                    val snap = browserSnapshot()
                    session.lastSnapshot = snap

                    // Page-level walls (CAPTCHA / Cloudflare / press & hold / sign-in wall) always
                    // pause for the user — they can never be solved automatically.
                    val challenge = BrowserGuardrail.pagePermission(snap)
                    if (challenge != null) {
                        session.pendingPermissionAction = null
                        pauseBrowser(session, challenge.kind, challenge.reason)
                        return@launch
                    }

                    // Auto-dismiss cookie banners / overlays without bothering the user.
                    val dismissible = snap?.overlays?.firstOrNull { it.buttons.isNotEmpty() }
                    if (settings.browserAgentAutoDismiss && dismissible != null && session.forcedAction == null &&
                        session.autoDismissCount < BrowserAgentLimits.MAX_AUTO_DISMISS && session.guard.canTakeStep()) {
                        val stepNo = session.guard.stepsDone + 1
                        session.autoDismissCount++
                        session.guard.record(BrowserAction.DismissPopup)
                        updateBrowserState { it.copy(step = stepNo, stepText = BrowserAgentStatus.stepLine(stepNo, task, "Dismissing popup…")) }
                        evalBrowser(BrowserAgentJs.dismissPopupScript())
                        delay(700)
                        val afterDismiss = browserSnapshot()
                        session.lastFingerprint = BrowserPageFingerprint.of(afterDismiss)
                        session.scratchpad.add(BrowserStepRecord(stepNo, "dismiss_popup", dismissible.text.take(40).ifBlank { "popup" }, "Popup dismissed", snap?.url ?: ""))
                        addTimeline(session, "Dismissed popup", "ok")
                        continue
                    }

                    val stepNo = session.guard.stepsDone + 1
                    val forcedAction = session.forcedAction
                    var planned: BrowserAction? = null
                    if (forcedAction != null) {
                        session.forcedAction = null
                        planned = forcedAction
                    } else {
                        updateBrowserState { it.copy(step = stepNo, stepText = BrowserAgentStatus.stepLine(stepNo, task)) }
                        val currentSite = (task.queue.getOrNull(session.queueIndex)?.site ?: "").ifBlank { session.currentSite.ifBlank { task.site } }
                        val prompt = BrowserAgentPrompt.buildStepPrompt(
                            task = task,
                            snapshot = snap,
                            step = stepNo,
                            remaining = session.guard.remaining() - 1,
                            actionsTried = session.guard.actionsTried(),
                            confirmSensitive = settings.browserAgentConfirmSensitive,
                            history = session.scratchpad.last(),
                            collected = session.collected.renderForPrompt(),
                            queueLabel = if (task.queue.size > 1) queueLabelFor(task, session.queueIndex) + " · current site: " + currentSite else ""
                        )
                        val raw = askBrowserPlanner(prompt, token)
                        if (token.isAborted() || session.finished) return@launch
                        planned = BrowserActionParser.parse(raw)
                    }
                    if (token.isAborted() || session.finished) return@launch
                    if (planned == null) {
                        // Planner unavailable or invalid output: answer honestly from the snapshot.
                        finalSummary = BrowserAgentPrompt.fallbackSummary(task, snap) + collectedNote(session)
                        finalFindings = session.collected.findings()
                        finalSourceUrl = snap?.url ?: session.lastSourceUrl
                        outcome = "done"
                        break
                    }
                    val action: BrowserAction = planned

                    // Permission-only guardrail (skipped for the one action the user just allowed).
                    if (forcedAction == null) {
                        val needed = BrowserGuardrail.permissionFor(action, snap)
                        if (needed != null && (action.isPermission() || settings.browserAgentConfirmSensitive)) {
                            session.pendingPermissionAction = action
                            pauseBrowser(session, needed.kind, needed.reason)
                            return@launch
                        }
                    }

                    val verdict = session.guard.verdictFor(action)
                    if (verdict == LoopVerdict.STUCK) {
                        finalSummary = BrowserAgentPrompt.fallbackSummary(task, snap, BrowserAgentStatus.STUCK_NOTE) + collectedNote(session)
                        finalFindings = session.collected.findings()
                        finalSourceUrl = snap?.url ?: session.lastSourceUrl
                        outcome = "done"
                        break
                    }
                    if (verdict == LoopVerdict.LIMIT_REACHED) { outcome = "limit"; break }
                    session.guard.record(action)
                    val detail = BrowserAgentStatus.describeAction(task, action)
                    updateBrowserState { it.copy(step = stepNo, stepText = BrowserAgentStatus.stepLine(stepNo, task, detail)) }

                    var terminal = false
                    var restartLoop = false
                    when (action) {
                        is BrowserAction.Navigate -> {
                            session.lastSourceUrl = action.url
                            loadAndWaitBrowser(token, action.url)
                            if (token.isAborted()) return@launch
                            settleBrowser(token)
                        }
                        is BrowserAction.Click -> {
                            val beforeUrl = snap?.url?.ifBlank { BrowserAgentBridge.currentUrl() } ?: BrowserAgentBridge.currentUrl()
                            evalBrowser(BrowserAgentJs.clickScript(action.elementId))
                            delay(900)
                            if (token.isAborted()) return@launch
                            val nowUrl = BrowserAgentBridge.currentUrl()
                            if (nowUrl.isNotBlank() && nowUrl != beforeUrl) {
                                awaitBrowserPage(token, 8000L)
                                settleBrowser(token)
                            } else {
                                delay(500)
                            }
                        }
                        is BrowserAction.Type -> {
                            browserPageFinishedAt = 0L
                            evalBrowser(BrowserAgentJs.typeScript(action.elementId, action.text, action.submit))
                            if (action.submit) {
                                awaitBrowserPage(token, 8000L)
                                settleBrowser(token)
                            } else {
                                delay(700)
                            }
                        }
                        is BrowserAction.MultiType -> {
                            browserPageFinishedAt = 0L
                            evalBrowser(BrowserAgentJs.multiTypeScript(action.fields, action.submit))
                            if (action.submit) {
                                awaitBrowserPage(token, 8000L)
                                settleBrowser(token)
                            } else {
                                delay(700)
                            }
                        }
                        is BrowserAction.Select -> {
                            evalBrowser(BrowserAgentJs.selectScript(action.elementId, action.value))
                            delay(900)
                        }
                        is BrowserAction.PressKey -> {
                            evalBrowser(BrowserAgentJs.pressKeyScript(action.key))
                            delay(600)
                        }
                        is BrowserAction.Scroll -> {
                            evalBrowser(BrowserAgentJs.scrollScript(action.direction, action.amount))
                            delay(800)
                        }
                        BrowserAction.Back -> {
                            browserPageFinishedAt = 0L
                            if (!BrowserAgentBridge.goBack()) evalBrowser("history.back()")
                            awaitBrowserPage(token, 6000L)
                            settleBrowser(token)
                        }
                        is BrowserAction.Wait -> delay(action.ms.coerceIn(200, 5000).toLong())
                        BrowserAction.DismissPopup -> {
                            evalBrowser(BrowserAgentJs.dismissPopupScript())
                            delay(700)
                        }
                        is BrowserAction.ExtractList, is BrowserAction.Extract -> {
                            val focus = (action as? BrowserAction.ExtractList)?.focus ?: (action as BrowserAction.Extract).focus
                            val site = (task.queue.getOrNull(session.queueIndex)?.site ?: "").ifBlank { session.currentSite.ifBlank { task.site } }
                            val added = session.collected.addFromSnapshot(site, snap)
                            val total = (snap?.products.orEmpty().size + snap?.posts.orEmpty().size)
                            val kindWord = when {
                                snap?.products.orEmpty().isNotEmpty() && (focus.contains("product") || snap?.posts.orEmpty().isEmpty()) ->
                                    "products" + (if (snap?.products.orEmpty().any { it.rating.isNotBlank() } == true) " + ratings" else "")
                                snap?.posts.orEmpty().isNotEmpty() -> "posts"
                                else -> "items"
                            }
                            addTimeline(session, "Extracted " + (if (added > 0) added else total) + " " + kindWord, "ok")
                            updateBrowserState { it.copy(collectedCount = session.collected.size()) }
                            // Multi-site queue: open the next site automatically.
                            val nextIdx = session.queueIndex + 1
                            if (nextIdx < task.queue.size) {
                                session.queueIndex = nextIdx
                                val next = task.queue[nextIdx]
                                session.currentSite = next.site
                                session.lastSourceUrl = next.url
                                updateBrowserState { it.copy(currentUrl = next.url, queueLabel = queueLabelFor(task, nextIdx)) }
                                addTimeline(session, "Opening " + next.site, "info")
                                loadAndWaitBrowser(token, next.url)
                                if (token.isAborted()) return@launch
                                settleBrowser(token)
                                session.lastFingerprint = BrowserPageFingerprint.of(browserSnapshot())
                                restartLoop = true
                            } else {
                                // Last site: finish now with collected data (comparison for 2+ sites).
                                val finalPrompt = BrowserAgentPrompt.buildFinalPrompt(
                                    task, snap, session.guard.actionsTried(), session.scratchpad.last(), session.collected.renderForPrompt()
                                )
                                val rawFinal = askBrowserPlanner(finalPrompt, token)
                                val parsedFinal = BrowserActionParser.parse(rawFinal)
                                finalSummary = if (parsedFinal is BrowserAction.Done && parsedFinal.summary.isNotBlank()) {
                                    parsedFinal.summary
                                } else {
                                    BrowserAgentPrompt.fallbackSummary(task, snap) + collectedNote(session)
                                }
                                val extraFindings = if (parsedFinal is BrowserAction.Done) parsedFinal.findings else emptyList()
                                finalFindings = (extraFindings + session.collected.findings()).distinctBy { it.take(80) }
                                finalSourceUrl = (if (parsedFinal is BrowserAction.Done) parsedFinal.sourceUrl else "").ifBlank { snap?.url ?: session.lastSourceUrl }
                                if (task.kind == BrowserTaskKind.COMPARE) addTimeline(session, "Compared prices", "ok")
                                outcome = "done"
                                terminal = true
                            }
                        }
                        is BrowserAction.Done -> {
                            finalSummary = action.summary.ifBlank { BrowserAgentPrompt.fallbackSummary(task, snap) + collectedNote(session) }
                            finalFindings = (action.findings + session.collected.findings()).distinctBy { it.take(80) }
                            finalSourceUrl = action.sourceUrl.ifBlank { snap?.url ?: "" }.ifBlank { session.lastSourceUrl }
                            outcome = "done"
                            terminal = true
                        }
                        is BrowserAction.AskPermission -> {
                            session.pendingPermissionAction = action
                            pauseBrowser(session, action.kind, action.reason.ifBlank { PermissionKind.label(action.kind) })
                            return@launch
                        }
                        is BrowserAction.AskUser -> {
                            val kind = PermissionKind.inferFromReason(action.reason)
                            session.pendingPermissionAction = action
                            pauseBrowser(session, kind, action.reason.ifBlank { PermissionKind.label(kind) })
                            return@launch
                        }
                    }
                    if (restartLoop) continue
                    if (terminal) break

                    // Goal-progress verifier: did the page actually change after this action?
                    val after = browserSnapshot()
                    val fp = BrowserPageFingerprint.of(after)
                    val outcomeText = BrowserProgressVerifier.outcome(session.lastFingerprint, fp, action)
                    session.lastFingerprint = fp
                    val progressed = BrowserProgressVerifier.changed(outcomeText)
                    session.scratchpad.add(BrowserStepRecord(stepNo, action.name(), browserActionTarget(action), outcomeText, after?.url ?: ""))
                    if (action !is BrowserAction.Wait) {
                        addTimeline(session, BrowserAgentStatus.timelineTitle(action) + (if (!progressed) " (no change)" else ""), if (progressed) "ok" else "retry")
                    }
                    val liveUrl = BrowserAgentBridge.currentUrl()
                    if (liveUrl.isNotBlank()) updateBrowserState { it.copy(currentUrl = liveUrl) }
                }
                if (session.finished) return@launch
                val snap = session.lastSnapshot ?: browserSnapshot()
                val source = finalSourceUrl.ifBlank {
                    snap?.url?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) } ?: session.lastSourceUrl
                }
                if (outcome == "limit") {
                    finalSummary = BrowserAgentPrompt.fallbackSummary(task, snap) + collectedNote(session) + "\n\n" + BrowserAgentStatus.STEP_LIMIT_NOTE
                    finalFindings = session.collected.findings()
                }
                if (finalSummary.isBlank()) finalSummary = BrowserAgentPrompt.fallbackSummary(task, snap) + collectedNote(session)
                if (finalFindings.isEmpty()) finalFindings = session.collected.findings()
                finishBrowserTask(session, finalSummary, finalFindings, source)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (_: Throwable) {
                if (!session.finished && !session.userTookOver) {
                    val snap = session.lastSnapshot
                    finishBrowserTask(
                        session,
                        BrowserAgentPrompt.fallbackSummary(session.task, snap, "The browser task hit a problem and stopped early.") + collectedNote(session),
                        session.collected.findings(),
                        snap?.url ?: session.lastSourceUrl
                    )
                }
            }
        }
    }

    /** Pauses the loop on a permission-only stop and shows the crisp inline permission card. */
    private fun pauseBrowser(session: BrowserSession, kind: String, reason: String) {
        val normKind = PermissionKind.normalize(kind)
        val label = PermissionKind.label(normKind)
        val confirmable = PermissionKind.confirmableFor(session.pendingPermissionAction, normKind)
        addTimeline(session, label, "permission")
        _ui.update { st ->
            val b = st.browser ?: return@update st
            st.copy(
                generating = false,
                streamingStatus = null,
                streamTarget = null,
                streamIndex = -1,
                browser = b.copy(
                    running = false,
                    waiting = true,
                    status = BrowserAgentStatus.WAITING,
                    stepText = reason,
                    handoff = BrowserAgentStatus.PERMISSION_PROMPT,
                    permission = BrowserPermissionUi(kind = normKind, label = label, reason = reason, confirmable = confirmable)
                )
            )
        }
        updateBrowserCard(session, null, -1, BrowserAgentStatus.WAITING, false)
        persist()
    }

    private fun finishBrowserTask(session: BrowserSession, summary: String, findings: List<String>, sourceUrl: String) {
        if (session.finished) return
        session.finished = true
        val cleanSummary = BrowserSecretFilter.scrub(summary).trim()
        val safeSource = BrowserUrlGuard.clean(sourceUrl) ?: session.task.url
        val reply = cleanSummary.ifBlank { "I finished browsing " + session.task.site + "." }
        val cleanFindings = findings.map { BrowserSecretFilter.scrub(it).trim() }.filter { it.isNotBlank() }.take(20)
        val withLink = BrowserAgentPrompt.buildReply(reply, cleanFindings, safeSource)
        _ui.update { st ->
            val msg = getMessageAt(st, session.target, session.aiIndex)
            var next = st
            if (msg != null) {
                next = setMessageAt(st, session.target, session.aiIndex, msg.copy(
                    content = withLink,
                    streaming = false,
                    browserCard = msg.browserCard?.copy(status = BrowserAgentStatus.DONE, done = true)
                ))
            }
            next.copy(
                generating = false,
                streamingStatus = null,
                streamTarget = null,
                streamIndex = -1,
                browser = next.browser?.copy(
                    running = false,
                    waiting = false,
                    done = true,
                    stopped = false,
                    userControl = false,
                    permission = null,
                    status = BrowserAgentStatus.DONE,
                    handoff = "",
                    summary = reply,
                    sourceUrl = safeSource,
                    currentUrl = safeSource,
                    collectedCount = session.collected.size(),
                    timeline = session.timeline.toList(),
                    stepText = "Done · Result sent to chat"
                )
            )
        }
        // v2.9.9 — a completed browser task counts as one browser-task turn: 2 weighted units,
        // recorded only when it completes (never when stopped or failed).
        if (!session.quotaRecorded) {
            session.quotaRecorded = true
            recordQuota(QuotaAction.WEB)
        } else {
            persist()
        }
    }

    private suspend fun loadAndWaitBrowser(token: AiClient.CancelToken, url: String) {
        val safe = BrowserUrlGuard.clean(url) ?: return
        if (!BrowserAgentBridge.isAttached()) {
            delay(300)
            return
        }
        browserPageFinishedAt = 0L
        if (!BrowserAgentBridge.loadUrl(safe)) return
        awaitBrowserPage(token, BrowserAgentLimits.PAGE_LOAD_TIMEOUT_MS)
    }

    private suspend fun awaitBrowserPage(token: AiClient.CancelToken, timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (browserPageFinishedAt == 0L && !token.isAborted() && System.currentTimeMillis() < deadline) {
            delay(150)
        }
    }

    /** Smart auto-wait: polls until two consecutive snapshots match, so SPAs stop showing skeletons. */
    private suspend fun settleBrowser(token: AiClient.CancelToken) {
        delay(BrowserAgentLimits.SETTLE_MS)
        if (token.isAborted()) return
        var prev = BrowserPageFingerprint.of(browserSnapshot())
        val deadline = System.currentTimeMillis() + 3500L
        while (System.currentTimeMillis() < deadline && !token.isAborted()) {
            val cur = BrowserPageFingerprint.of(browserSnapshot())
            if (cur.hash == prev.hash && cur.url == prev.url) return
            prev = cur
            delay(350)
        }
    }

    private suspend fun evalBrowser(script: String) {
        if (!BrowserAgentBridge.isAttached()) return
        try {
            withTimeoutOrNull(4000L) {
                suspendCancellableCoroutine<String?> { cont ->
                    val ok = BrowserAgentBridge.evaluate(script) { r -> if (cont.isActive) cont.resume(r) }
                    if (!ok && cont.isActive) cont.resume(null)
                }
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun browserSnapshot(): BrowserPageSnapshot? {
        if (!BrowserAgentBridge.isAttached()) return null
        val raw = try {
            withTimeoutOrNull(BrowserAgentLimits.SNAPSHOT_TIMEOUT_MS) {
                suspendCancellableCoroutine<String?> { cont ->
                    val ok = BrowserAgentBridge.evaluate(BrowserAgentJs.snapshotScript()) { r -> if (cont.isActive) cont.resume(r) }
                    if (!ok && cont.isActive) cont.resume(null)
                }
            }
        } catch (_: Exception) {
            null
        }
        return BrowserSnapshotParser.parse(raw)
    }

    /**
     * v2.10.0 — calls the dedicated planner route: ONLY the pure planner system prompt, no chat
     * identity prompt, temperature 0.15, JSON-first repair + retry + provider fallback.
     */
    private fun askBrowserPlanner(prompt: String, token: AiClient.CancelToken): String {
        val settings = _ui.value.store.settings
        val result = try {
            AiClient.fetchBrowserPlan(
                systemPrompt = BrowserAgentPrompt.SYSTEM_PROMPT,
                userPrompt = prompt,
                settings = settings,
                history = emptyList(),
                token = token
            )
        } catch (_: Exception) {
            AiClient.Result().apply { error = true }
        }
        if (result.aborted || result.error) return ""
        return result.text
    }

    fun stopGeneration() {
        // v2.9.9 — Back / Stop while the Solar Browser loop is running stops the browser task first.
        if (_ui.value.browser?.running == true || browserJob?.isActive == true) {
            stopBrowserTask()
            return
        }
        val hadPendingDevice = pendingDevice != null
        // v2.8.0 — cancel clears the device request/prompt right away too.
        pendingDevice = null
        cancelToken?.abort()
        if (hadPendingDevice) {
            // The device phase (permission dialog / execution) has no AI stream yet to finish
            // the turn, so stop it cleanly here: drop the placeholder reply and reset the state.
            val cur = _ui.value
            val target = cur.streamTarget
            val aiIndex = cur.streamIndex
            _ui.update { st ->
                var next = st
                if (target != null && aiIndex >= 0) next = removeMessageAt(next, target, aiIndex)
                next.copy(
                    generating = false,
                    reviewingFiles = false,
                    creatingImage = false,
                    readingPages = false,
                    writing = false,
                    deviceActive = false,
                    devicePermissionRequest = null,
                    deviceConfirm = null,
                    streamingStatus = null,
                    streamTarget = null,
                    streamIndex = -1
                )
            }
            return
        }
        // v2.7.1 — cancel clears the reading / writing header states right away.
        _ui.update {
            it.copy(
                streamingStatus = "Stopping…", readingPages = false, writing = false,
                deviceActive = false, devicePermissionRequest = null, deviceConfirm = null
            )
        }
    }

    fun deleteMessage(index: Int) {
        val cur = _ui.value
        if (cur.generating) return
        val msgs = activeMessages(cur)
        if (index !in msgs.indices) return
        _ui.update { st ->
            val newList = activeMessages(st).toMutableList().also { if (index in it.indices) it.removeAt(index) }
            // v3.0.0 — keep the composer reply target pointing at the same message after a delete.
            val rt = st.replyingTo
            val nextRt = when {
                rt == null -> null
                rt.index == index -> null
                rt.index > index -> rt.copy(index = rt.index - 1)
                else -> rt
            }
            withMessages(st, newList).copy(replyingTo = nextRt)
        }
        persist()
        // v2.4.7 — silent: deleting a message shows no banner.
    }

    fun reactMessage(index: Int, reaction: String) {
        val cur = _ui.value
        val msgs = activeMessages(cur)
        val msg = msgs.getOrNull(index) ?: return
        val updated = if (msg.reaction == reaction) msg.copy(reaction = null) else msg.copy(reaction = reaction)
        _ui.update { st ->
            val list = activeMessages(st).toMutableList()
            if (index in list.indices) list[index] = updated
            withMessages(st, list)
        }
        persist()
    }

    fun pinMessage(index: Int) {
        val cur = _ui.value
        val msgs = activeMessages(cur)
        val msg = msgs.getOrNull(index) ?: return
        val updated = msg.copy(pinned = !msg.pinned)
        _ui.update { st ->
            val list = activeMessages(st).toMutableList()
            if (index in list.indices) list[index] = updated
            withMessages(st, list)
        }
        persist()
    }

    fun bookmarkMessage(index: Int) {
        val cur = _ui.value
        val msg = activeMessages(cur).getOrNull(index) ?: return
        val reply = DarlexSavedReply(msg.content, System.currentTimeMillis())
        _ui.update { st -> st.copy(store = st.store.copy(savedReplies = listOf(reply) + st.store.savedReplies)) }
        persist()
        // v2.4.7 — silent: the bookmark icon is the confirmation.
    }

    // ================= Prompt library & saved replies =================

    fun savePrompt(title: String, text: String) {
        val t = title.trim().ifEmpty { "Untitled" }
        val body = text.trim()
        if (body.isEmpty()) return
        _ui.update { st -> st.copy(store = st.store.copy(customPrompts = st.store.customPrompts + DarlexPrompt(t, "Custom", body))) }
        persist()
        // v2.4.7 — silent: saving a prompt shows no banner.
    }

    fun deletePrompt(index: Int) {
        val cur = _ui.value
        if (index !in cur.store.customPrompts.indices) return
        _ui.update { st ->
            st.copy(store = st.store.copy(customPrompts = st.store.customPrompts.toMutableList().also { if (index in it.indices) it.removeAt(index) }))
        }
        persist()
        // v2.4.7 — silent: deleting a prompt shows no banner.
    }

    fun deleteSavedReply(index: Int) {
        val cur = _ui.value
        if (index !in cur.store.savedReplies.indices) return
        _ui.update { st ->
            st.copy(store = st.store.copy(savedReplies = st.store.savedReplies.toMutableList().also { if (index in it.indices) it.removeAt(index) }))
        }
        persist()
        // v2.4.7 — silent: deleting a saved reply shows no banner.
    }

    // ================= Data import / export =================

    fun backupJsonString(): String = DataStore.backupJson(_ui.value.store).toString(2)
    fun settingsJsonString(): String = DataStore.settingsJson(_ui.value.store)
    fun allChatsMarkdown(): String = DataStore.allChatsMarkdown(_ui.value.store)
    fun chatsCsv(): String = DataStore.chatsCsv(_ui.value.store)
    fun chatMarkdown(): String {
        val id = _ui.value.store.activeChatId ?: return ""
        val chat = DataStore.findChat(_ui.value.store, id) ?: return ""
        return DataStore.chatMarkdown(chat)
    }

    fun chatMarkdownFor(chat: DarlexChat): String = DataStore.chatMarkdown(chat)

    fun importBackup(json: String) {
        try {
            val newStore = DataStore.importBackup(_ui.value.store, json)
            _ui.update { st ->
                st.copy(store = newStore, openTabs = listOfNotNull(newStore.activeChatId), page = "chat")
            }
            persist()
            // v2.4.7 — silent: a successful restore shows no banner; only a bad file errors.
        } catch (e: Exception) {
            showNotice(e.message ?: "That file is not a valid Solar backup.", "error")
        }
    }

    // ================= AI backend test =================

    fun runConnectionTest() {
        if (_ui.value.testing) return
        _ui.update { it.copy(testing = true, testResult = null) }
        val settings = _ui.value.store.settings
        viewModelScope.launch(Dispatchers.IO) {
            val outcome = AiClient.testConnection(settings)
            _ui.update { it.copy(testing = false, testResult = outcome.message) }
        }
    }

    /** Live web search test box on the Tools screen (v2.3.4). */
    fun runWebSearchTest(query: String) {
        val q = query.trim()
        if (q.isEmpty() || _ui.value.webTesting) return
        _ui.update { it.copy(webTesting = true, webTestResult = null) }
        viewModelScope.launch(Dispatchers.IO) {
            val results = try { AiClient.webSearch(q) } catch (_: Exception) { emptyList() }
            val text = if (results.isEmpty()) {
                "No results returned — check your connection and try again."
            } else {
                results.mapIndexed { i, r ->
                    val meta = listOf(r.source, r.date).filter { it.isNotBlank() }.joinToString(" · ")
                    val head = "[${i + 1}] ${r.title}" + (if (meta.isNotEmpty()) " ($meta)" else "")
                    val body = buildString {
                        append(r.url)
                        if (r.snippet.isNotBlank()) append("\n").append(r.snippet)
                        if (r.excerpt.isNotBlank()) append("\nExcerpt: ").append(r.excerpt)
                    }
                    "$head\n$body"
                }.joinToString("\n\n")
            }
            _ui.update { it.copy(webTesting = false, webTestResult = text) }
        }
    }

    fun setSpeakingKey(key: String?) = _ui.update { it.copy(speakingKey = key) }

    override fun onCleared() {
        super.onCleared()
        try { DailyQuotaRuntime.unregister() } catch (_: Exception) {}
        try { cancelToken?.abort() } catch (_: Exception) {}
        try { generationJob?.cancel() } catch (_: Exception) {}
        try { networkCallback?.let { cm?.unregisterNetworkCallback(it) } } catch (_: Exception) {}
        try { flushToDisk() } catch (_: Exception) {}
        try { saveDispatcher.close() } catch (_: Exception) {}
    }
}

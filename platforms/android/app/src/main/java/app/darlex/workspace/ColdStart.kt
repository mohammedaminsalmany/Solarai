package app.darlex.workspace

import app.darlex.workspace.ui.welcomeNeeded

/**
 * v2.9.4 — "Open in a new chat when the app is completely closed and reopened".
 *
 * Pure Kotlin (zero Android imports) so the cold-launch behaviour can be unit-tested offline
 * against real darlex_data.json files. The ViewModel applies [uiAfterColdStart] exactly once
 * per process, and only when MainActivity was created without saved instance state.
 */
object ColdStart {

    /**
     * True only for a true cold start: Android has no saved instance state to restore (the
     * Activity was not recreated by a configuration change or a background process kill), and
     * the process has not already applied the cold-start reset.
     */
    fun shouldOpenNewChat(savedInstanceWasNull: Boolean, alreadyHandledInProcess: Boolean): Boolean =
        savedInstanceWasNull && !alreadyHandledInProcess

    /**
     * The persisted state after a cold launch: the previous active conversation is no longer
     * selected (`activeChatId = null` — exactly what newChat() already does), while every saved
     * conversation stays in `chats` untouched. No empty placeholder chat is created.
     */
    fun storeAfterColdStart(loaded: DarlexState): DarlexState =
        loaded.copy(activeChatId = null)

    /**
     * The in-memory UI state for a cold launch: a normal (never anonymous) new chat with an
     * empty composer, no open tabs, no editing or attachments, and the welcome flow / app-lock
     * state derived from the loaded settings exactly as before.
     */
    fun uiAfterColdStart(
        loaded: DarlexState,
        crashLog: String?,
        online: Boolean
    ): DarlexUiState = DarlexUiState(
        store = storeAfterColdStart(loaded),
        page = "chat",
        incognito = false,
        ephemeralMsgs = emptyList(),
        incognitoMsgs = emptyList(),
        draft = "",
        editingIndex = -1,
        attachments = emptyList(),
        ragChunks = emptyList(),
        openTabs = emptyList(),
        online = online,
        crashLog = crashLog,
        // v2.7.0 — welcome posters still show once when welcomeVersionSeen is behind.
        onboardingOpen = welcomeNeeded(loaded.onboarded, loaded.settings.welcomeVersionSeen),
        // v2.9.0 — App lock enabled → start locked; unlocking reveals the fresh new chat.
        appLockLocked = loaded.settings.appLock.enabled
    )
}

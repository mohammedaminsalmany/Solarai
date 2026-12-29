package app.darlex.workspace

/**
 * Solar 3.2.0 — the minimalist 4-tab bottom bar model (pure Kotlin, unit-tested on the JVM).
 *
 * Tab order matches Mohammed's reference screenshot: Chat (Solar chat-round-dots) · News (Solar
 * document-text) · Ideas (Solar lightbulb) · Tasks (Solar check-square). The bar is icon-only,
 * painted with the exact screen background colour and a soft 28 dp vertical fog gradient above
 * the icons (no hard top divider), and hides itself whenever the keyboard is up or a full-screen
 * surface is open (Welcome, Settings / sub-pages, Camera, Internal In-App Browser, History,
 * the `+` sheet).
 */
object SolarTabs {
    const val CHAT = "chat"
    const val NEWS = "news"
    const val IDEAS = "ideas"
    const val TASKS = "tasks"

    /** Height of the bar content above the system navigation-bar inset (dp). */
    const val BAR_HEIGHT_DP = 54

    /** v3.2.2 — soft vertical fog / mist zone rendered immediately above the tab icons (dp). */
    const val FOG_ZONE_DP = 28

    /** v3.3.3 — soft top-down fog fade band rendered below every non-home page header (dp). */
    const val HEADER_FOG_DP = 28

    /** v3.2.2 — opacity of the translucent frosted backdrop behind the bar icons. */
    const val FROSTED_ALPHA = 0.86f

    /** Inactive icon tint in both modes (soft gray outline). */
    const val INACTIVE_TINT = 0xFF8E8E93L

    data class Tab(val id: String, val label: String)

    val TABS: List<Tab> = listOf(
        Tab(CHAT, "Chat"),
        Tab(NEWS, "News"),
        Tab(IDEAS, "Ideas"),
        Tab(TASKS, "Tasks")
    )

    val IDS: List<String> = TABS.map { it.id }

    fun isValid(tab: String?): Boolean = tab != null && tab in IDS

    fun normalize(tab: String?): String = if (isValid(tab)) tab!! else CHAT

    fun indexOf(tab: String?): Int = IDS.indexOf(normalize(tab))

    fun labelFor(tab: String?): String = TABS[indexOf(tab)].label

    /**
     * Pure visibility rule for the bottom bar. It is shown only on the four root tabs while no
     * keyboard or full-screen surface covers them.
     */
    fun shouldShowTabBar(
        page: String = "chat",
        imeOpen: Boolean = false,
        onboardingOpen: Boolean = false,
        cameraOpen: Boolean = false,
        historyOpen: Boolean = false,
        inAppBrowserOpen: Boolean = false,
        plusSheetOpen: Boolean = false,
        splashVisible: Boolean = false,
        appLockLocked: Boolean = false
    ): Boolean =
        page == "chat" && !imeOpen && !onboardingOpen && !cameraOpen && !historyOpen &&
            !inAppBrowserOpen && !plusSheetOpen && !splashVisible && !appLockLocked
}

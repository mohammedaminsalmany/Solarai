package app.solar.xr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.xr.compose.platform.LocalSpatialConfiguration
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.SpatialConfiguration
import androidx.xr.compose.spatial.ContentEdge
import androidx.xr.compose.spatial.Orbiter
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.layout.SpatialRoundedCornerShape
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.offset
import androidx.xr.compose.subspace.layout.rotate
import androidx.xr.compose.subspace.layout.width
import kotlinx.coroutines.delay

/**
 * Solar for Android XR — root spatial host.
 *
 * On Android XR devices (where the XR spatial system feature is present) the app renders through
 * the official Jetpack XR Compose pipeline: a [Subspace] holding floating [SpatialPanel]s for the
 * panoramic 3-panel Full Space theater (or a single compact Home Space panel) plus detached top /
 * bottom [Orbiter] pills. The Full Space ↔ Home Space toggle drives the real XR runtime via
 * [SpatialConfiguration.requestFullSpaceMode] / [SpatialConfiguration.requestHomeSpaceMode].
 *
 * On standard large-screen Android devices (tablets, phones) there is no XR spatial feature, so
 * the exact same panels are drawn on a 2D spatial canvas with the same curved 3-panel geometry,
 * orbiter pills and overlays.
 */
@Composable
fun SolarXrRoot() {
    val vm: SolarViewModel = viewModel()
    val ui by vm.ui.collectAsState()
    val memory = remember { SpatialFocusMemory() }
    val focusTick: () -> Unit = remember { { vm.focusTick() } }
    val config = LocalSpatialConfiguration.current
    // XR spatial rendering needs BOTH the spatial system feature and a live Jetpack XR Session
    // (the library creates it from the activity). If the session cannot be created — e.g. a
    // sideloaded build on a headset that requires the Play Store install — the app degrades to
    // the 2D spatial canvas instead of crashing.
    val isXr = config.hasXrSpatialFeature && LocalSession.current != null

    val overlayKey = when {
        ui.voiceOpen -> "VOICE"
        ui.typeOpen -> "TYPE"
        ui.headlineDetail != null -> "HEADLINE"
        else -> ui.tab.name
    }

    val fallbacks = when (overlayKey) {
        "VOICE" -> listOf("voice_send", "voice_cancel")
        "TYPE" -> listOf("type_field", "type_send")
        "HEADLINE" -> listOf("headline_read", "headline_close")
        "CHAT" -> listOf("chat_followup", "chat_new")
        "HEADLINES" -> listOf("headline_cat_0", "headlines_refresh")
        "MARKETS" -> listOf("markets_refresh", "market_quote_AAPL")
        "WEATHER" -> listOf("weather_change_city")
        "TASKS" -> listOf("tasks_add_voice")
        "HISTORY" -> listOf("history_newchat")
        "SETTINGS" -> listOf("settings_autoread")
        else -> emptyList()
    }

    CompositionLocalProvider(LocalSpatialFocusMemory provides memory, LocalFocusTick provides focusTick) {
        BackHandler(enabled = ui.voiceOpen || ui.typeOpen || ui.headlineDetail != null || ui.tab != SolarTab.CHAT) {
            vm.homeFromBack()
        }

        LaunchedEffect(overlayKey) {
            memory.setScreen(overlayKey)
            var ok = false
            repeat(5) {
                if (!ok) {
                    delay(90)
                    ok = memory.restore(overlayKey, fallbacks)
                }
            }
        }

        if (isXr) {
            XrSpatialStage(vm, config)
        } else {
            SpatialCanvasStage(vm)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Shared panel chrome + center panel router
// ---------------------------------------------------------------------------------------------

@Composable
private fun PanelChrome(
    center: Boolean = false,
    corner: Int = 32,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(corner.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .glassSurface(shape, SolarColors.Glass, SolarColors.Rim, elevation = 16.dp)
            .padding(SpatialTokens.PanelPad),
        contentAlignment = if (center) Alignment.Center else Alignment.TopStart
    ) {
        content()
    }
}

@Composable
fun CenterPanelContent(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    when (ui.tab) {
        SolarTab.CHAT -> ChatPanel(vm)
        SolarTab.HEADLINES -> HeadlinesPanel(vm)
        SolarTab.MARKETS -> MarketsPanel(vm)
        SolarTab.WEATHER -> WeatherPanel(vm)
        SolarTab.TASKS -> TasksPanel(vm)
        SolarTab.HISTORY -> HistoryPanel(vm)
        SolarTab.SETTINGS -> SettingsPanel(vm)
    }
}

// ---------------------------------------------------------------------------------------------
// Top Spatial Mode Orbiter pill + Bottom Orbiter pill (shared by XR and the 2D canvas)
// ---------------------------------------------------------------------------------------------

@Composable
fun TopOrbiter(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val state = when {
        ui.voiceOpen -> SolarState.LISTENING
        ui.chatStatus == ChatStatus.THINKING -> SolarState.THINKING
        ui.chatStatus == ChatStatus.SEARCHING -> SolarState.SEARCHING
        ui.chatStatus == ChatStatus.WRITING -> SolarState.WRITING
        else -> SolarState.IDLE
    }
    val status = when {
        ui.voiceOpen -> stringResource(R.string.status_listening)
        ui.speakingId != null -> stringResource(R.string.status_reading)
        ui.chatStatus == ChatStatus.THINKING -> stringResource(R.string.status_thinking)
        ui.chatStatus == ChatStatus.SEARCHING -> stringResource(R.string.status_searching)
        ui.chatStatus == ChatStatus.WRITING -> stringResource(R.string.status_writing)
        else -> stringResource(R.string.status_ready)
    }
    val full = ui.spaceMode == SpaceMode.FULL

    Row(
        modifier = Modifier
            .height(72.dp)
            .glassSurface(RoundedCornerShape(36.dp), SolarColors.Glass, SolarColors.Rim, elevation = 18.dp)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SolarEmblem(
            size = 42.dp,
            state = state,
            animateEyes = true,
            animateSmile = ui.voiceOpen || ui.speakingId != null,
            showBadge = true
        )
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            BasicText(
                text = "Solar",
                style = TextStyle(color = SolarColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(
                text = status,
                style = TextStyle(color = SolarColors.Coral, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            )
        }
        Box(Modifier.width(1.dp).height(32.dp).clip(RoundedCornerShape(1.dp)).background(SolarColors.Rim))

        // Full Space ↔ Home Space toggle
        SpatialFocusable(
            tag = "orbiter_mode",
            onClick = { vm.toggleSpaceMode() },
            modifier = Modifier.height(SpatialTokens.MinTarget),
            shape = RoundedCornerShape(SpatialTokens.MinTarget / 2),
            backgroundColor = SolarColors.GlassHigh,
            focusedBackgroundColor = SolarColors.GlassFocus,
            contentPadding = PaddingValues(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
            content = { active ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconImage(
                        res = if (full) R.drawable.solar_widget_linear else R.drawable.solar_eye_linear,
                        size = 20.dp,
                        tint = if (active) SolarColors.Coral else SolarColors.Coral
                    )
                    BasicText(
                        text = stringResource(if (full) R.string.mode_full_space else R.string.mode_home_space),
                        maxLines = 1,
                        style = TextStyle(color = SolarColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    )
                    IconImage(R.drawable.solar_alt_arrow_down_linear, 16.dp, SolarColors.Muted)
                }
            }
        )

        // Dim Environment toggle (passthrough ↔ calm studio backdrop)
        SpatialFocusable(
            tag = "orbiter_dim",
            onClick = { vm.setDimEnvironment(!ui.settings.dimEnvironment) },
            modifier = Modifier.height(SpatialTokens.MinTarget),
            shape = RoundedCornerShape(SpatialTokens.MinTarget / 2),
            backgroundColor = SolarColors.GlassHigh,
            focusedBackgroundColor = SolarColors.GlassFocus,
            contentPadding = PaddingValues(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
            content = { _ ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconImage(R.drawable.solar_moon_linear, 20.dp, SolarColors.Coral)
                    BasicText(
                        text = stringResource(R.string.dim_environment),
                        maxLines = 1,
                        style = TextStyle(color = SolarColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    )
                    SolarPillSwitch(checked = ui.settings.dimEnvironment)
                }
            }
        )
    }
}

@Composable
fun BottomOrbiter(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    Box(modifier = Modifier.glassSurface(RoundedCornerShape(36.dp), SolarColors.Glass, SolarColors.Rim, elevation = 18.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .height(72.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (tab in SolarTab.values()) {
                val selected = ui.tab == tab
                SpatialFocusable(
                    tag = "orbiter_tab_${tab.name}",
                    onClick = { vm.go(tab) },
                    modifier = Modifier.height(SpatialTokens.MinTarget),
                    shape = RoundedCornerShape(SpatialTokens.MinTarget / 2),
                    backgroundColor = if (selected) SolarColors.CoralSoft else Color.Transparent,
                    focusedBackgroundColor = SolarColors.GlassFocus,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                    content = { active ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            IconImage(
                                res = if (selected) tab.activeIconRes else tab.iconRes,
                                size = 22.dp,
                                tint = if (selected) SolarColors.Coral else if (active) SolarColors.Text else SolarColors.Muted
                            )
                            BasicText(
                                text = stringResource(tab.titleRes),
                                maxLines = 1,
                                style = TextStyle(
                                    color = if (selected) SolarColors.Text else SolarColors.Muted,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            )
                        }
                    }
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Android XR: Jetpack XR Compose Subspace + SpatialPanels + detached Orbiters
// ---------------------------------------------------------------------------------------------

@Composable
private fun XrSpatialStage(vm: SolarViewModel, config: SpatialConfiguration) {
    val ui by vm.ui.collectAsState()
    val dim = ui.settings.dimEnvironment
    val full = ui.spaceMode == SpaceMode.FULL

    // Drive the real Android XR runtime space mode (Full Space ↔ Home Space).
    LaunchedEffect(ui.spaceMode) {
        try {
            if (ui.spaceMode == SpaceMode.FULL) config.requestFullSpaceMode() else config.requestHomeSpaceMode()
        } catch (_: Exception) {
            // Not in an XR runtime (e.g. preview / unsupported configuration): keep the local layout state.
        }
    }

    val panelShape = SpatialRoundedCornerShape(CornerSize(32.dp))
    val backdropShape = SpatialRoundedCornerShape(CornerSize(24.dp))

    Subspace(allowUnboundedSubspace = true) {
        // Calm studio backdrop (Dim Environment): a soft dark glass plane behind the spatial panels.
        if (dim) {
            SpatialPanel(
                modifier = SubspaceModifier.width(1500.dp).height(900.dp).offset(z = (-620).dp),
                shape = backdropShape
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xE60C0E14), Color(0xE607080B))))
                )
            }
        }

        if (full) {
            // ---------- Full Space: panoramic 3-panel curved spatial theater ----------
            SpatialPanel(
                modifier = SubspaceModifier
                    .width(360.dp).height(560.dp)
                    .offset(x = (-560).dp, z = (-150).dp)
                    .rotate(yaw = 22f),
                shape = panelShape
            ) {
                PanelChrome { LeftGlancePanel(vm) }
            }
            SpatialPanel(
                modifier = SubspaceModifier.width(640.dp).height(580.dp).offset(z = (-40).dp),
                shape = panelShape
            ) {
                PanelChrome { CenterPanelContent(vm) }
            }
            SpatialPanel(
                modifier = SubspaceModifier
                    .width(360.dp).height(560.dp)
                    .offset(x = 560.dp, z = (-150).dp)
                    .rotate(yaw = -22f),
                shape = panelShape
            ) {
                PanelChrome { RightCompanionPanel(vm) }
            }
        } else {
            // ---------- Home Space: compact single primary floating panel (Chat + Voice) ----------
            SpatialPanel(
                modifier = SubspaceModifier.width(560.dp).height(640.dp),
                shape = panelShape
            ) {
                PanelChrome { CenterPanelContent(vm) }
            }
        }

        // ---------- Detached floating overlays in front of the user ----------
        if (ui.voiceOpen) {
            SpatialPanel(
                modifier = SubspaceModifier.width(480.dp).height(560.dp).offset(z = 240.dp),
                shape = panelShape
            ) {
                PanelChrome(center = true) { VoiceHaloContent(vm) }
            }
        }
        if (ui.typeOpen) {
            SpatialPanel(
                modifier = SubspaceModifier.width(560.dp).height(320.dp).offset(z = 240.dp),
                shape = panelShape
            ) {
                PanelChrome(center = true) { TypeDialogContent(vm) }
            }
        }
        if (ui.headlineDetail != null) {
            SpatialPanel(
                modifier = SubspaceModifier.width(640.dp).height(560.dp).offset(z = 240.dp),
                shape = panelShape
            ) {
                PanelChrome(center = true) { HeadlineDetailContent(vm) }
            }
        }

        // ---------- Detached floating Orbiters (official Android XR pattern) ----------
        Orbiter(position = ContentEdge.Top, offset = 24.dp) {
            TopOrbiter(vm)
        }
        Orbiter(position = ContentEdge.Bottom, offset = 24.dp) {
            BottomOrbiter(vm)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Standard Android (no XR spatial feature): the same spatial layout on a 2D canvas
// ---------------------------------------------------------------------------------------------

@Composable
private fun SpatialCanvasStage(vm: SolarViewModel) {
    val ui by vm.ui.collectAsState()
    val dim = ui.settings.dimEnvironment
    val room = if (dim) {
        listOf(Color(0xFF0B0C10), Color(0xFF050608))
    } else {
        listOf(Color(0xFF1B202B), Color(0xFF0B0D13))
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(room))) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(14.dp))
            TopOrbiter(vm)
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                if (ui.spaceMode == SpaceMode.FULL) {
                    // Panoramic 3-panel curved spatial theater: left & right panels angled inward.
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(0.92f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    rotationY = 16f
                                    cameraDistance = 16 * density
                                }
                                .glassSurface(RoundedCornerShape(32.dp), SolarColors.Glass, SolarColors.Rim, 16.dp)
                                .padding(18.dp)
                        ) {
                            LeftGlancePanel(vm)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1.36f)
                                .fillMaxHeight()
                                .glassSurface(RoundedCornerShape(32.dp), SolarColors.Glass, SolarColors.Rim, 20.dp)
                                .padding(SpatialTokens.PanelPad)
                        ) {
                            CenterPanelContent(vm)
                        }
                        Box(
                            modifier = Modifier
                                .weight(0.92f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    rotationY = -16f
                                    cameraDistance = 16 * density
                                }
                                .glassSurface(RoundedCornerShape(32.dp), SolarColors.Glass, SolarColors.Rim, 16.dp)
                                .padding(18.dp)
                        ) {
                            RightCompanionPanel(vm)
                        }
                    }
                } else {
                    // Home Space: compact single primary floating panel (Chat + Voice).
                    Box(
                        modifier = Modifier
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .glassSurface(RoundedCornerShape(32.dp), SolarColors.Glass, SolarColors.Rim, 20.dp)
                            .padding(SpatialTokens.PanelPad)
                    ) {
                        CenterPanelContent(vm)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            BottomOrbiter(vm)
            Spacer(Modifier.height(14.dp))
        }

        // ---------- Floating overlays (voice halo / type / headline summary) ----------
        if (ui.voiceOpen) {
            Box(
                modifier = Modifier.fillMaxSize().background(SolarColors.Scrim),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth(0.92f)
                        .glassSurface(RoundedCornerShape(36.dp), SolarColors.Glass, SolarColors.Rim, 28.dp)
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    VoiceHaloContent(vm)
                }
            }
        }
        if (ui.typeOpen) {
            Box(
                modifier = Modifier.fillMaxSize().background(SolarColors.Scrim),
                contentAlignment = Alignment.Center
            ) {
                Box(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(0.92f)) {
                    TypeDialogContent(vm)
                }
            }
        }
        if (ui.headlineDetail != null) {
            Box(
                modifier = Modifier.fillMaxSize().background(SolarColors.Scrim),
                contentAlignment = Alignment.Center
            ) {
                Box(modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(0.94f).padding(vertical = 12.dp)) {
                    HeadlineDetailContent(vm)
                }
            }
        }
    }
}

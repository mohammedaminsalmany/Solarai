package app.darlex.workspace.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.darlex.workspace.SolarTabs
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSoundEvent

/**
 * Solar 3.2.2 — extra bottom inset reserved for the 4-tab bar (0.dp while the bar is hidden).
 * Chat, News, Ideas and Tasks lift their composer / list padding by this amount so nothing sits
 * underneath the bar.
 */
val LocalTabBarInset = compositionLocalOf { 0.dp }

/**
 * Solar 3.2.2 — the minimalist 4-tab bottom bar: icon-only, equal rhythm — Chat (Solar
 * chat-round-dots) · News (Solar document-text) · Ideas (Solar lightbulb) · Tasks (Solar
 * check-square). Active = crisp solid black in Light / solid white in Dark (bold Solar icon);
 * inactive = soft gray linear `#8E8E93`.
 *
 * The bar no longer draws a separate tinted surface or a hard top divider: it is painted with the
 * exact screen background colour (`pal.bg`, matching Chat, News, Ideas and Tasks seamlessly in
 * Light and Dark), and above the icons a 28 dp vertical fog / mist gradient
 * (Transparent → 55% → 88% background) plus a subtle translucent frosted backdrop lets
 * scrolling content fade gently into the mist instead of cutting off at a line.
 *
 * Solar 3.3.0 — motion: the tapped tab icon springs up to 1.15× and settles back with
 * [SolarMotion.SnappySpring] and the icon tint cross-fades with `animateColorAsState` between
 * the active and inactive Solar icons. No border, no harsh chrome — just the fog and the icons.
 * All motion snaps when system animations are off.
 *
 * Solar 3.3.1 — the small gliding indicator dot beneath the active tab (and its offset
 * tracking) is removed per user request; only the fog, genuine Solar pack icons, spring
 * bounce, tint cross-fade and press-scale stay.
 */
@Composable
fun SolarTabBar(
    current: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val reduceMotion = LocalReduceMotion.current
    val active = SolarTabs.normalize(current)
    val activeTint = if (pal.isLight) Color(0xFF111111) else Color(0xFFFFFFFF)
    val inactiveTint = Color(SolarTabs.INACTIVE_TINT)
    // Exact screen background colour — the bar surface is never tinted or bordered.
    val bg = Color(pal.bg)

    Column(modifier = modifier.fillMaxWidth()) {
        // 1) Fog zone above the icons — a soft 28 dp vertical mist that fades into the page colour.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(SolarTabs.FOG_ZONE_DP.dp)
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to Color.Transparent,
                            0.55f to bg.copy(alpha = 0.55f),
                            1.00f to bg.copy(alpha = 0.88f)
                        )
                    )
                )
        )
        // 2) Bar body — exact background colour with a subtle translucent frosted backdrop so
        // scrolling content gently disappears into the fog, solidifying toward the gesture area.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(bg.copy(alpha = SolarTabs.FROSTED_ALPHA))
                .navigationBarsPadding()
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to bg.copy(alpha = 0.88f),
                                1.00f to bg
                            )
                        )
                    )
            )
            Box(modifier = Modifier.fillMaxWidth().height(SolarTabs.BAR_HEIGHT_DP.dp)) {
                // v3.3.1 — the gliding indicator dot below the tab bar buttons was removed.
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (tab in SolarTabs.TABS) {
                        val selected = active == tab.id
                        val icon = when (tab.id) {
                            SolarTabs.CHAT -> if (selected) DarlexIcons.TabChatBold else DarlexIcons.TabChatLinear
                            SolarTabs.NEWS -> if (selected) DarlexIcons.TabNewsBold else DarlexIcons.TabNewsLinear
                            SolarTabs.IDEAS -> if (selected) DarlexIcons.TabIdeasBold else DarlexIcons.TabIdeasLinear
                            else -> if (selected) DarlexIcons.TabTasksBold else DarlexIcons.TabTasksLinear
                        }
                        // v3.3.0 — smooth animated colour transition between the active and
                        // inactive Solar icons.
                        val tint by animateColorAsState(
                            targetValue = if (selected) activeTint else inactiveTint,
                            animationSpec = tween(SolarMotion.FADE_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                            label = "tabTint"
                        )
                        // v3.3.0 — icon spring bounce 1.0 → 1.15 → 1.0 on tab switch.
                        val bounce = remember(tab.id) { Animatable(1f) }
                        LaunchedEffect(selected) {
                            if (selected) {
                                if (reduceMotion) {
                                    bounce.snapTo(1f)
                                } else {
                                    try {
                                        bounce.animateTo(SolarMotion.TAB_BOUNCE_SCALE, animationSpec = tween(120))
                                        bounce.animateTo(1f, animationSpec = SolarMotion.SnappySpring)
                                    } catch (_: Throwable) {
                                        try { bounce.snapTo(1f) } catch (_: Throwable) {}
                                    }
                                }
                            } else if (bounce.value != 1f) {
                                bounce.animateTo(1f, animationSpec = SolarMotion.SnappySpring)
                            }
                        }
                        val interaction = remember(tab.id) { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .pressScale(0.90f)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                    onClickLabel = tab.label
                                ) {
                                    TaskSoundController.play(ctx, TaskSoundEvent.TAP)
                                    onSelect(tab.id)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            SolarIcon(
                                icon = icon,
                                contentDescription = if (selected) "${tab.label}, selected" else tab.label,
                                modifier = Modifier
                                    .size(26.dp)
                                    .graphicsLayer {
                                        scaleX = bounce.value
                                        scaleY = bounce.value
                                    },
                                tint = tint
                            )
                        }
                    }
                }
            }
        }
    }
}

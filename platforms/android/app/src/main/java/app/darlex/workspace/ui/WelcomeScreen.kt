package app.darlex.workspace.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch

/**
 * Solar 3.2.4 — pure text-only white welcome flow (`WELCOME_VERSION = 5`), Skip button removed.
 *
 * Four calm, uncluttered pages on a completely pure #FFFFFF background: ONLY a crisp #111111
 * bold headline and a short, calm #6E6E73 subtitle — zero images, zero Canvas line-art, zero
 * icons, cutouts or gradients. Generous whitespace, nothing else.
 *
 * Every page is built inside a strict `Column(Modifier.fillMaxSize())`:
 *   1. Middle content: `Modifier.weight(1f).fillMaxWidth().verticalScroll(...)`
 *      with centered typography — so the text can NEVER sink into or sit behind the bottom
 *      button on any phone size, short aspect ratio or large font scale (it scrolls inside
 *      its own weighted box instead).
 *   2. Bottom footer (`navigationBarsPadding()` + 24 dp / 20 dp padding): tiny dot indicator
 *      and the crisp #111111 pill `Next →` / `Get started` button.
 *
 * There is no Skip button: the only way forward is `Next →` / `Get started` (and Back).
 *
 * Solar 3.3.0 — motion: each page's text slides with a smooth horizontal parallax and an alpha
 * fade driven directly by `pagerState.currentPageOffsetFraction` while swiping; the active dot
 * pill width animates (`animateDpAsState`); and the pill button has a tactile press-scale and a
 * cross-fading label on page 3 → 4 (`Next →` ↔ `Get started`). Pure #FFFFFF, text-only, no Skip.
 *
 *  1. Meet Solar                — "Your private, thoughtful AI."
 *  2. Live search & news        — "Google, Yahoo, and trusted sources in one place."
 *  3. Right on your home screen — "Add Solar widgets or hold the app icon for shortcuts."
 *  4. Chat, Ideas & Tasks       — "Everything you need, neatly in four tabs."
 */
private val PAPER_WHITE = Color(0xFFFFFFFF)
private val INK_BLACK = Color(0xFF111111)
private val TEXT_MUTED = Color(0xFF6E6E73)
private val DOT_IDLE = Color(0xFFD1D1D6)

@Composable
fun WelcomeScreen(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pages = welcomePages
    val pagerState = rememberPagerState(initialPage = 0) { pages.size }
    val scope = rememberCoroutineScope()
    val current = pagerState.currentPage.coerceIn(0, pages.lastIndex)

    // The welcome pages are always pure white, so the system bar icons are always dark.
    val view = LocalView.current
    val pal = LocalPal.current
    LaunchedEffect(Unit) {
        try {
            val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = true
            controller.isAppearanceLightNavigationBars = true
        } catch (_: Throwable) {}
    }
    DisposableEffect(Unit) {
        onDispose {
            try {
                val window = (view.context as? Activity)?.window
                if (window != null) {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = pal.isLight
                    controller.isAppearanceLightNavigationBars = pal.isLight
                }
            } catch (_: Throwable) {}
        }
    }

    BackHandler {
        if (pagerState.currentPage > 0) {
            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
        } else {
            onFinish()
        }
    }

    Box(modifier.fillMaxSize().background(PAPER_WHITE)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().background(PAPER_WHITE),
            beyondViewportPageCount = 0
        ) { index ->
            val pageOffset = (pagerState.currentPage - index) + pagerState.currentPageOffsetFraction
            WelcomeWhitePage(
                page = pages[index],
                index = index,
                count = pages.size,
                isLast = index == pages.lastIndex,
                pageOffset = pageOffset,
                onNext = {
                    if (index == pages.lastIndex) {
                        onFinish()
                    } else {
                        scope.launch { pagerState.animateScrollToPage(index + 1) }
                    }
                }
            )
        }
    }
}

// =====================================================================================
// Page shell — strict Column: weighted scrollable text · footer (no Skip button)
// =====================================================================================

@Composable
private fun WelcomeWhitePage(
    page: WelcomePage,
    index: Int,
    count: Int,
    isLast: Boolean,
    pageOffset: Float = 0f,
    onNext: () -> Unit
) {
    val density = LocalDensity.current
    val parallaxShiftPx = with(density) { 56.dp.toPx() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PAPER_WHITE)
            .statusBarsPadding()
    ) {
        // 1) Middle content — its own weighted, scrollable box. The typography is centered
        // inside this box, which physically ends above the footer, so text can never sink
        // into or sit behind the bottom button. `heightIn(min = …)` makes the scrollable
        // content at least fill the weighted viewport, so short text is truly centered while
        // taller text (large font scale, tiny screen) scrolls inside this box instead.
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val minContentHeight = (maxHeight - 48.dp).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = 24.dp)
                    .heightIn(min = minContentHeight),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            // v3.3.0 — horizontal parallax slide + alpha fade tied directly to the
                            // pager's currentPageOffsetFraction as the user swipes between pages.
                            translationX = SolarMotion.parallaxShiftPx(pageOffset, parallaxShiftPx)
                            alpha = SolarMotion.parallaxAlpha(pageOffset)
                        }
                ) {
                    Text(
                        text = page.title,
                        color = Color(page.theme.ink),
                        fontSize = 27.sp,
                        lineHeight = 33.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = page.subtitle,
                        color = Color(page.theme.inkMuted),
                        fontSize = 15.sp,
                        lineHeight = 22.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // 2) Bottom footer — dot indicator + crisp #111111 pill button.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            WelcomeDots(index = index, count = count)
            Spacer(Modifier.height(18.dp))
            WelcomePrimaryButton(
                text = if (isLast) WelcomeUiCopy.GET_STARTED else "${WelcomeUiCopy.NEXT}  →",
                onClick = onNext
            )
        }
    }
}

// =====================================================================================
// Controls — text only, no icons or graphics
// =====================================================================================

@Composable
private fun WelcomeDots(index: Int, count: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until count) {
            val active = i == index
            val dotWidth by animateDpAsState(
                targetValue = if (active) 20.dp else 7.dp,
                animationSpec = SolarMotion.SnappySpringDp,
                label = "welcomeDotWidth"
            )
            val dotColor by animateColorAsState(
                targetValue = if (active) INK_BLACK else DOT_IDLE,
                animationSpec = tween(SolarMotion.FADE_MS),
                label = "welcomeDotColor"
            )
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(dotWidth)
                    .clip(RoundedCornerShape(50))
                    .background(dotColor)
            )
        }
    }
}

@Composable
private fun WelcomePrimaryButton(
    text: String,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .pressScale(0.96f)
            .clip(RoundedCornerShape(50))
            .background(INK_BLACK)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        // v3.3.0 — smooth label cross-fade on page 3 → 4 (Next → ↔ Get started).
        AnimatedContent(
            targetState = text,
            transitionSpec = {
                ((fadeIn(SolarMotion.FadeTween) + slideInVertically(tween(SolarMotion.FADE_MS)) { it / 4 }) togetherWith
                    fadeOut(SolarMotion.FadeTween)).using(SizeTransform(clip = false))
            },
            label = "welcomeButtonLabel"
        ) { label ->
            Text(
                text = label,
                color = Color.White,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp
            )
        }
    }
}

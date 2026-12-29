@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.darlex.workspace.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.darlex.workspace.SolarSwitchSpec
import app.darlex.workspace.TaskSoundController
import app.darlex.workspace.TaskSounds
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Darlex 2.2.3 flat design kit — borderless, shadowless controls.
 * Everything relies on soft flat background-vs-surface tint (bg vs bgElevated/bgTertiary).
 */

/** Borderless, shadowless filled text field (replaces OutlinedTextField everywhere). */
@Composable
fun FlatTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    label: String? = null,
    @DrawableRes leadingIcon: Int? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    textStyle: TextStyle? = null,
    containerColor: Color? = null,
    fieldModifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val shape = RoundedCornerShape(16.dp)
    val cellAligned = singleLine || minLines <= 1
    Column(modifier = modifier) {
        if (label != null) {
            Text(
                label,
                color = Color(pal.textMuted),
                fontSize = fsp(11.3f),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(containerColor ?: Color(pal.bgTertiary), shape)
                .padding(horizontal = if (leadingIcon != null) 10.dp else 14.dp, vertical = 11.dp)
        ) {
            Row(verticalAlignment = if (cellAligned) Alignment.CenterVertically else Alignment.Top) {
                if (leadingIcon != null) {
                    SolarIcon(leadingIcon, null, Modifier.size(18.dp), tint = Color(pal.textMuted))
                    Spacer(Modifier.width(8.dp))
                }
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = if (cellAligned) Alignment.CenterStart else Alignment.TopStart
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(
                            placeholder,
                            color = Color(pal.textMuted),
                            fontSize = textStyle?.fontSize ?: fsp(13.5f),
                            maxLines = if (cellAligned) 1 else 3
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = singleLine,
                        minLines = if (singleLine) 1 else minLines,
                        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                        textStyle = textStyle ?: TextStyle(color = Color(pal.text), fontSize = fsp(13.5f)),
                        cursorBrush = SolidColor(Color(pal.accent)),
                        keyboardOptions = keyboardOptions,
                        visualTransformation = visualTransformation,
                        modifier = Modifier.fillMaxWidth().then(fieldModifier)
                    )
                }
            }
        }
    }
}

/**
 * Solar 2.9.2 — exact pill toggle (reference screenshots of 2026-12-25):
 * elongated 64×28dp stadium track, pure-white 38.5×23.5dp stadium pill thumb inset by a
 * uniform 2.25dp colored rim, ON blue #0061D2 / OFF gray #66676B sampled from the photos.
 * 200ms fast-out-slow-in slide + color interpolation, zero shadow, zero outline, ripple-free.
 * The 48dp-tall touch box leaves the visible pill untouched; disabled uses 0.45 alpha.
 */
@Composable
fun FlatSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(
            durationMillis = SolarSwitchSpec.ANIM_MS,
            easing = FastOutSlowInEasing
        ),
        label = "pillSwitchSlide"
    )
    val trackColor = lerp(Color(SolarSwitchSpec.OFF_COLOR), Color(SolarSwitchSpec.ON_COLOR), progress)
    val density = LocalDensity.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rimPx = with(density) { SolarSwitchSpec.RIM_DP.dp.toPx() }
    val travelPx = with(density) { SolarSwitchSpec.travelDp.dp.toPx() }
    Box(
        modifier = modifier
            .pressScale(0.96f, enabled = enabled)
            .size(width = SolarSwitchSpec.TRACK_WIDTH_DP.dp, height = SolarSwitchSpec.TOUCH_HEIGHT_DP.dp)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = null,
                indication = null,
                onValueChange = { next ->
                    // v2.9.10 — every pill switch in the app plays its ON/OFF cue (OFF by default).
                    TaskSoundController.play(ctx, TaskSounds.switchToggleCue(next))
                    onCheckedChange(next)
                }
            )
            .alpha(if (enabled) 1f else SolarSwitchSpec.DISABLED_ALPHA),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(
                    width = SolarSwitchSpec.TRACK_WIDTH_DP.dp,
                    height = SolarSwitchSpec.TRACK_HEIGHT_DP.dp
                )
                .clip(RoundedCornerShape(50))
                .background(trackColor)
        ) {
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (rimPx + travelPx * progress).roundToInt(),
                            y = rimPx.roundToInt()
                        )
                    }
                    .size(
                        width = SolarSwitchSpec.THUMB_WIDTH_DP.dp,
                        height = SolarSwitchSpec.THUMB_HEIGHT_DP.dp
                    )
                    .clip(RoundedCornerShape(50))
                    .background(Color(SolarSwitchSpec.THUMB_COLOR))
            )
        }
    }
}

// ============================================================================
// Solar 3.4.2 — floating detached modal sheet family. Every modal sheet in
// Solar (FlatModalSheet, the composer `+` sheet, the History sub-pages, the
// command palette, the crash sheet and the onboarding sheet) shares ONE shape
// measured from Mohammed's 2026-12-26 reference screenshot ("Modal pages should
// look like this", 1080 × 1430 px):
//   • a floating detached card inset from ALL four screen edges — 28 px left /
//     right, 39 px top, 34 px bottom (visible translucent scrim on every side);
//   • generous 90.4 px rounded corners on ALL FOUR corners (top-left, top-right,
//     bottom-left, bottom-right — fitted circle through the reference arc);
//   • a thin, subtle, centered grabber pill (79 × 8 px, 20 px below the card top);
//   • a pure flat solid surface (#FFFFFF light / #16161B dark), zero border,
//     zero shadow, zero elevation;
//   • spring slide-in from the bottom (SolarMotion.GentleSpring), 180 ms fade-out,
//     swipe-down to dismiss, tap-scrim to dismiss, honoring LocalReduceMotion.
// ============================================================================

/**
 * Solar 3.4.2 — floating modal geometry measured from the reference screenshot
 * (attachments/2026-12-26/Screenshot_…_Pickle-59d73371225f4ac0a215c4d544202836.jpg).
 *
 * Measured pixels (1080 × 1430): card box (28, 39) – (1051, 1395) = 1024 × 1357 px,
 * corner radius 90.4 px (circle fit), grabber 79 × 8 px starting 20 px below the card top,
 * scrim ≈ #C6C6C6 over white (black ≈ 22 %).
 *
 * Converted to dp for a 390–412 dp wide phone (px / 1080 × width):
 *   390 dp → side 10.1 · top 14.1 · bottom 12.3 · corner 32.6 · grabber 28.5 × 2.9 @ 7.2
 *   412 dp → side 10.7 · top 14.9 · bottom 13.0 · corner 34.5 · grabber 30.1 × 3.1 @ 7.6
 * Cleaned to the dp values below; every modal sheet reads them from here.
 */
object FlatSheetMetrics {
    // ---- reference measurements (px, 2026-12-26 screenshot) ----
    const val REFERENCE_WIDTH_PX = 1080f
    const val REFERENCE_HEIGHT_PX = 1430f
    const val REFERENCE_CARD_LEFT_PX = 28f
    const val REFERENCE_CARD_TOP_PX = 39f
    const val REFERENCE_CARD_RIGHT_PX = 1051f
    const val REFERENCE_CARD_BOTTOM_PX = 1395f
    const val REFERENCE_CARD_WIDTH_PX = 1024f
    const val REFERENCE_CARD_HEIGHT_PX = 1357f
    const val REFERENCE_SIDE_GAP_PX = 28f
    const val REFERENCE_TOP_GAP_PX = 39f
    const val REFERENCE_BOTTOM_GAP_PX = 34f
    const val REFERENCE_CORNER_RADIUS_PX = 90.4f
    const val REFERENCE_GRABBER_WIDTH_PX = 79f
    const val REFERENCE_GRABBER_HEIGHT_PX = 8f
    const val REFERENCE_GRABBER_TOP_PX = 20f

    // ---- proportions of the screen width (px / 1080) ----
    const val SIDE_GAP_RATIO = 0.0259f
    const val TOP_GAP_RATIO = 0.0361f
    const val BOTTOM_GAP_RATIO = 0.0315f
    const val CORNER_RADIUS_RATIO = 0.0837f
    const val GRABBER_WIDTH_RATIO = 0.0731f
    const val GRABBER_HEIGHT_RATIO = 0.0074f
    const val GRABBER_TOP_RATIO = 0.0185f

    // ---- clean dp values (390–412 dp phone width) ----
    const val SIDE_MARGIN_DP = 10f
    const val TOP_MARGIN_DP = 14f
    const val BOTTOM_MARGIN_DP = 13f
    const val CORNER_RADIUS_DP = 34f
    const val GRABBER_WIDTH_DP = 30f
    const val GRABBER_HEIGHT_DP = 3f
    const val GRABBER_TOP_DP = 8f
    const val GRABBER_BOTTOM_DP = 12f

    /** Tall sheets (Region & edition, tag pickers …) fill 92 % of the space between the floating gaps. */
    const val TALL_HEIGHT_FRACTION = 0.92f

    /** Scrim dim measured from the reference (soft gray ≈ black at 22 %); darker in Dark mode. */
    const val SCRIM_ALPHA_LIGHT = 0.22f
    const val SCRIM_ALPHA_DARK = 0.55f

    /** Grabber pill: quiet light gray #E4E4E4 in Light mode, subtle translucent white in Dark mode. */
    const val GRABBER_LIGHT_ARGB = 0xFFE4E4E4L
    const val GRABBER_DARK_ALPHA = 0.20f

    /** Swipe-down dismissal threshold: 18 % of the card height or 120 dp, whichever comes first. */
    const val DISMISS_DRAG_FRACTION = 0.18f
    const val DISMISS_DRAG_DP = 120f

    /** Sheet surface — pure flat solid: #FFFFFF in Light mode, #16161B in Dark mode. */
    const val SURFACE_LIGHT_ARGB = 0xFFFFFFFFL
    const val SURFACE_DARK_ARGB = 0xFF16161BL

    /** The fraction of a 390 dp screen the corner radius covers (sanity check against the reference). */
    fun referenceRadiusDp(screenWidthDp: Float): Float =
        REFERENCE_CORNER_RADIUS_PX / REFERENCE_WIDTH_PX * screenWidthDp
}

/** Shared sheet surface colour — pure #FFFFFF in Light mode, #16161B in Dark mode. */
@Composable
fun flatSheetSurfaceColor(): Color {
    val pal = LocalPal.current
    return Color(if (pal.isLight) FlatSheetMetrics.SURFACE_LIGHT_ARGB else FlatSheetMetrics.SURFACE_DARK_ARGB)
}

/** Shared modal scrim dim — soft gray veil around the floating card on all four sides. */
@Composable
fun flatSheetScrimColor(): Color {
    val pal = LocalPal.current
    return Color.Black.copy(alpha = if (pal.isLight) FlatSheetMetrics.SCRIM_ALPHA_LIGHT else FlatSheetMetrics.SCRIM_ALPHA_DARK)
}

/** Shared grabber pill colour — quiet light gray in Light mode, subtle translucent white in Dark mode. */
@Composable
fun flatSheetHandleColor(): Color {
    val pal = LocalPal.current
    return if (pal.isLight) Color(FlatSheetMetrics.GRABBER_LIGHT_ARGB)
    else Color.White.copy(alpha = FlatSheetMetrics.GRABBER_DARK_ALPHA)
}

/**
 * Solar 3.4.2 — one rounded rectangle for ALL FOUR corners of every floating modal card.
 * (No top-only shape remains anywhere: the card detaches from the bottom edge too.)
 */
fun flatSheetShape(): RoundedCornerShape = RoundedCornerShape(FlatSheetMetrics.CORNER_RADIUS_DP.dp)

/**
 * Solar 3.4.2 — the shared floating detached modal shell.
 *
 * Full-screen dimmed scrim (fades with the sheet, tap to dismiss) + a bottom-anchored card inset
 * by [FlatSheetMetrics.SIDE_MARGIN_DP] left/right, [FlatSheetMetrics.TOP_MARGIN_DP] top and
 * [FlatSheetMetrics.BOTTOM_MARGIN_DP] bottom, lifted above the gesture bar (`navigationBarsPadding`) and
 * the keyboard (`imePadding`). All four corners use [flatSheetShape], the thin centered grabber sits
 * [FlatSheetMetrics.GRABBER_TOP_DP] below the card top, and the card rises with
 * [SolarMotion.GentleSpring] and leaves with a 180 ms fade — both snap when [LocalReduceMotion] is on.
 * Dragging the grabber down past 18 % of the card height (or 120 dp) dismisses; releasing early
 * springs back. The Back press is routed through the same animated dismiss.
 */
@Composable
fun FlatFloatingSheet(
    onDismissRequest: () -> Unit,
    tall: Boolean = false,
    scrollable: Boolean = true,
    showHandle: Boolean = true,
    contentHorizontalPadding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val pal = LocalPal.current
    val reduceMotion = LocalReduceMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    // 0 → 1 entrance progress (spring), animated back to 0 for the 180 ms exit.
    val progress = remember { Animatable(if (reduceMotion) 1f else 0f) }
    // Live swipe-down offset (px).
    val drag = remember { Animatable(0f) }
    var cardHeightPx by remember { mutableIntStateOf(1) }
    var closing by remember { mutableStateOf(false) }

    val dismiss: () -> Unit = {
        if (!closing) {
            closing = true
            if (reduceMotion) {
                onDismissRequest()
            } else {
                scope.launch {
                    try {
                        drag.animateTo(0f, tween(durationMillis = SolarMotion.FADE_MS, easing = FastOutSlowInEasing))
                        progress.animateTo(0f, tween(durationMillis = SolarMotion.FADE_MS, easing = FastOutSlowInEasing))
                    } catch (_: Throwable) {
                    }
                    onDismissRequest()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (reduceMotion) {
            progress.snapTo(1f)
        } else {
            try {
                progress.animateTo(1f, animationSpec = SolarMotion.GentleSpring)
            } catch (_: Throwable) {
                progress.snapTo(1f)
            }
        }
    }

    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Translucent scrim around ALL four sides of the floating card.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                    .background(flatSheetScrimColor())
                    .pointerInput(Unit) { detectTapGestures { dismiss() } }
            )
            // Floating detached card — inset from the left, right, top and bottom edges.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(
                        start = FlatSheetMetrics.SIDE_MARGIN_DP.dp,
                        end = FlatSheetMetrics.SIDE_MARGIN_DP.dp,
                        top = FlatSheetMetrics.TOP_MARGIN_DP.dp,
                        bottom = FlatSheetMetrics.BOTTOM_MARGIN_DP.dp
                    )
            ) {
                Surface(
                    shape = flatSheetShape(),
                    color = flatSheetSurfaceColor(),
                    contentColor = Color(pal.text),
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (tall) Modifier.fillMaxHeight(FlatSheetMetrics.TALL_HEIGHT_FRACTION) else Modifier)
                        .onSizeChanged { cardHeightPx = it.height.coerceAtLeast(1) }
                        .graphicsLayer {
                            val p = progress.value.coerceIn(0f, 1f)
                            translationY = (1f - p) * cardHeightPx + drag.value
                        }
                        .pointerInput(Unit) { detectTapGestures { } }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (tall) Modifier.fillMaxHeight() else Modifier)
                    ) {
                        if (showHandle) {
                            // Thin centered grabber — drag down to dismiss.
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(Unit) {
                                        detectVerticalDragGestures(
                                            onDragCancel = {
                                                scope.launch { drag.animateTo(0f, tween(180, easing = FastOutSlowInEasing)) }
                                            },
                                            onDragEnd = {
                                                if (drag.value > cardHeightPx * FlatSheetMetrics.DISMISS_DRAG_FRACTION ||
                                                    drag.value > with(density) { FlatSheetMetrics.DISMISS_DRAG_DP.dp.toPx() }
                                                ) {
                                                    dismiss()
                                                } else {
                                                    scope.launch { drag.animateTo(0f, tween(180, easing = FastOutSlowInEasing)) }
                                                }
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                scope.launch { drag.snapTo((drag.value + dragAmount).coerceAtLeast(0f)) }
                                            }
                                        )
                                    }
                            ) {
                                FlatSheetHandle()
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (tall) Modifier.weight(1f) else Modifier)
                                .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                                .animateContentSize(animationSpec = SolarMotion.GentleSpringSize)
                                .padding(start = contentHorizontalPadding, end = contentHorizontalPadding, bottom = 16.dp)
                        ) {
                            content()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FlatModalSheet(
    onDismissRequest: () -> Unit,
    title: String? = null,
    subtitle: String? = null,
    tall: Boolean = false,
    scrollable: Boolean = true,
    contentHorizontalPadding: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val pal = LocalPal.current
    FlatFloatingSheet(
        onDismissRequest = onDismissRequest,
        tall = tall,
        scrollable = scrollable,
        contentHorizontalPadding = contentHorizontalPadding
    ) {
        if (title != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 8.dp)
            ) {
                Text(
                    title,
                    color = Color(pal.text),
                    fontSize = fsp(17f),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        color = Color(pal.textMuted),
                        fontSize = fsp(12f),
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
        content()
    }
}

/**
 * Thin centered flat grabber pill — 30dp × 3dp, quiet #E4E4E4 light gray in Light mode and a
 * subtle translucent white in Dark mode, 8dp top / 12dp bottom breathing room (solar 3.4.2
 * reference: 79 × 8 px, 20 px below the card top).
 */
@Composable
fun FlatSheetHandle() {
    val pal = LocalPal.current
    val handleColor = flatSheetHandleColor()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = FlatSheetMetrics.GRABBER_TOP_DP.dp, bottom = FlatSheetMetrics.GRABBER_BOTTOM_DP.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = FlatSheetMetrics.GRABBER_WIDTH_DP.dp, height = FlatSheetMetrics.GRABBER_HEIGHT_DP.dp)
                .background(handleColor, RoundedCornerShape(50))
        )
    }
}

/** Small muted section label for grouped flat rows inside a modal sheet. */
@Composable
fun FlatSheetSectionLabel(text: String, modifier: Modifier = Modifier) {
    val pal = LocalPal.current
    Text(
        text,
        color = Color(pal.textMuted),
        fontSize = fsp(11.5f),
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 6.dp)
    )
}

/**
 * v2.3.9 — unified neutral gray fill for the composer `+` sheet's three action
 * cards (Take photo / Upload photo / Attach file). Soft neutral gray
 * (`pal.bgTertiary`) in Light mode, matching the composer and header buttons;
 * `pal.bgElevated` in Dark mode so the cards still read against the flat sheet
 * surface. Zero border, zero shadow.
 */
@Composable
fun plusActionCardContainerColor(): Color {
    val pal = LocalPal.current
    return if (pal.isLight) Color(pal.bgTertiary) else Color(pal.bgElevated)
}

/**
 * Large soft squircle quick-action tile — 88dp × 88dp, 30dp corners, flat
 * neutral fill (#F2F2F0 light / pal.bgTertiary dark) with a soft sky-blue /
 * accent fill when toggled ON. Label sits cleanly right beneath the squircle.
 * Used in the composer `+` modal sheet.
 */
@Composable
fun FlatSquircleTile(
    @DrawableRes icon: Int,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val fill = when {
        active && pal.isLight -> Color(0xFFD6E9FC)
        active -> Color(pal.accentSoft)
        pal.isLight -> Color(0xFFF2F2F0)
        else -> Color(pal.bgTertiary)
    }
    val iconTint = if (active) Color(pal.accent) else Color(pal.text)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(88.dp)
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .pressScale(0.94f)
                .clip(RoundedCornerShape(30.dp))
                .background(fill)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            SolarIcon(icon, null, Modifier.size(30.dp), tint = iconTint)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            color = if (active) Color(pal.accent) else Color(pal.text),
            fontSize = fsp(12f),
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/**
 * Spacious flat row inside a [FlatModalSheet]. 52dp minimum height, 16dp rounded
 * press ripple, leading Solar icon in a subtle rounded pill, crisp label and an
 * optional trailing status badge (`On`/`Off`) or checkmark for the selected option.
 * Destructive actions use the danger tint.
 */
@Composable
fun FlatSheetRow(
    @DrawableRes icon: Int,
    label: String,
    supporting: String? = null,
    selected: Boolean = false,
    checked: Boolean? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val pal = LocalPal.current
    val active = selected || checked == true
    val labelColor = if (danger) Color(pal.danger) else Color(pal.text)
    val iconTint = when {
        danger -> Color(pal.danger)
        active -> Color(pal.accent)
        else -> Color(pal.textMuted)
    }
    val pillBg = when {
        danger -> Color(pal.danger).copy(alpha = 0.12f)
        active -> Color(pal.accentSoft)
        else -> Color(pal.bgTertiary)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .pressScale(0.98f, enabled = enabled)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(pillBg, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            SolarIcon(icon, null, Modifier.size(18.dp), tint = iconTint)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                color = if (enabled) labelColor else labelColor.copy(alpha = 0.45f),
                fontSize = fsp(14.5f),
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2
            )
            if (supporting != null) {
                Text(
                    supporting,
                    color = Color(pal.textMuted),
                    fontSize = fsp(11.8f),
                    lineHeight = fsp(16f),
                    modifier = Modifier.padding(top = 1.dp)
                )
            }
        }
        trailing?.let {
            Spacer(Modifier.width(8.dp))
            it()
        }
        when {
            checked != null -> {
                Spacer(Modifier.width(10.dp))
                Text(
                    if (checked) "On" else "Off",
                    color = if (checked) Color(pal.accent) else Color(pal.textMuted),
                    fontSize = fsp(11.5f),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .background(
                            if (checked) Color(pal.accentSoft) else Color(pal.bgTertiary),
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
            selected -> {
                Spacer(Modifier.width(10.dp))
                SolarIcon(DarlexIcons.Check, "Selected", Modifier.size(18.dp), tint = Color(pal.accent))
            }
        }
    }
}

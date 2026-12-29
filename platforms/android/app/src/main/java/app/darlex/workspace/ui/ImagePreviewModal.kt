package app.darlex.workspace.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * v2.6.2 — compact floating preview modal metrics shared by every image preview viewer
 * (generated AI images, legacy SVG images and attached / markdown photos). The preview is a
 * bounded card floating above a dimmed scrim — never an edge-to-edge full-screen page.
 */
object ImagePreviewMetrics {
    /** Dimmed scrim behind the floating card (tapping it dismisses). */
    const val SCRIM_ALPHA = 0.52f
    /** Rounded corners of the floating card. */
    val CARD_RADIUS: Dp = 26.dp
    /** Outer margins around the card. */
    val CARD_HORIZONTAL_PADDING: Dp = 20.dp
    val CARD_VERTICAL_PADDING: Dp = 24.dp
    /** The card never grows wider than this. */
    val CARD_MAX_WIDTH: Dp = 420.dp
    /** The card never grows taller than this fraction of the screen height. */
    const val CARD_MAX_HEIGHT_FRACTION = 0.76f
    /** Inner padding of the card. */
    val CARD_INNER_PADDING: Dp = 12.dp
    /** Rounded corners of the picture inside the card. */
    val IMAGE_RADIUS: Dp = 18.dp
    /** Compact header row height inside the card (title + Close). */
    val HEADER_HEIGHT: Dp = 38.dp
    /** Compact action row height inside the card (Save JPG / Fit / Close). */
    val FOOTER_HEIGHT: Dp = 46.dp
    /** Vertical gap between header, picture and action row. */
    val ROW_GAP: Dp = 10.dp
}

/**
 * v2.6.2 — compact floating preview modal: a dimmed scrim (Color.Black at 52% alpha; tapping
 * outside dismisses and the Back button closes it) behind a centered rounded card bounded to
 * [ImagePreviewMetrics.CARD_MAX_WIDTH] wide and 76% of the screen tall. The picture is sized
 * from [imageSide] so header + picture + actions always fit inside the card — clearly NOT full
 * screen. [content] receives the square side length the picture area should use.
 */
@Composable
fun CompactImagePreviewDialog(
    onDismiss: () -> Unit,
    content: @Composable (imageSide: Dp) -> Unit
) {
    val pal = LocalPal.current
    val config = LocalConfiguration.current
    val maxCardW = minOf(
        config.screenWidthDp.dp - ImagePreviewMetrics.CARD_HORIZONTAL_PADDING * 2,
        ImagePreviewMetrics.CARD_MAX_WIDTH
    )
    val maxCardH = config.screenHeightDp.dp * ImagePreviewMetrics.CARD_MAX_HEIGHT_FRACTION
    val chrome = ImagePreviewMetrics.CARD_INNER_PADDING * 2 +
        ImagePreviewMetrics.HEADER_HEIGHT + ImagePreviewMetrics.FOOTER_HEIGHT +
        ImagePreviewMetrics.ROW_GAP * 2
    val imageSide = minOf(
        maxCardW - ImagePreviewMetrics.CARD_INNER_PADDING * 2,
        maxCardH - chrome
    ).coerceAtLeast(120.dp)
    val cardW = imageSide + ImagePreviewMetrics.CARD_INNER_PADDING * 2
    // v3.3.0 — smooth dimmed scrim fade + spring scale-in on open, and a clean 160 ms fade-out
    // before the caller tears the dialog down.
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val fullScrim = Color.Black.copy(alpha = ImagePreviewMetrics.SCRIM_ALPHA)
    val scrimColor by animateColorAsState(
        targetValue = if (visible) fullScrim else Color.Black.copy(alpha = 0f),
        animationSpec = tween(SolarMotion.FADE_MS),
        label = "previewScrimFade"
    )
    val cardScale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.92f,
        animationSpec = SolarMotion.GentleSpring,
        label = "previewCardScale"
    )
    val cardAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(SolarMotion.FADE_MS),
        label = "previewCardAlpha"
    )
    val onDismissAnimated: () -> Unit = {
        if (reduceMotion || !visible) {
            onDismiss()
        } else {
            scope.launch {
                visible = false
                delay(SolarMotion.FADE_MS.toLong())
                onDismiss()
            }
        }
    }
    Dialog(
        onDismissRequest = onDismissAnimated,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissAnimated
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .padding(
                        horizontal = ImagePreviewMetrics.CARD_HORIZONTAL_PADDING,
                        vertical = ImagePreviewMetrics.CARD_VERTICAL_PADDING
                    )
                    .width(cardW)
                    .graphicsLayer {
                        scaleX = cardScale
                        scaleY = cardScale
                        alpha = cardAlpha
                    }
                    .clip(RoundedCornerShape(ImagePreviewMetrics.CARD_RADIUS))
                    .background(Color(pal.bgElevated))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* swallow taps on the card so only the scrim dismisses */ }
                    .padding(ImagePreviewMetrics.CARD_INNER_PADDING)
            ) {
                content(imageSide)
            }
        }
    }
}

/** Compact round Close (×) button used in the header of the floating preview card. */
@Composable
fun PreviewCloseButton(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(Color(pal.bgTertiary))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        SolarIcon(DarlexIcons.Close, "Close image viewer", Modifier.size(16.dp), tint = Color(pal.text))
    }
}

/** Flat borderless pill used for the compact preview actions (Close / Fit). */
@Composable
fun PreviewPill(
    label: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color? = null,
    content: Color? = null
) {
    val pal = LocalPal.current
    val fg = content ?: Color(pal.text)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(container ?: Color(pal.bgTertiary))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        SolarIcon(icon, null, Modifier.size(13.5.dp), tint = fg.copy(alpha = 0.85f))
        Spacer(Modifier.width(5.dp))
        Text(label, color = fg, fontSize = fsp(12.2f), fontWeight = FontWeight.SemiBold)
    }
}

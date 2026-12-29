package app.darlex.workspace.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.caverock.androidsvg.SVG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v2.5.5 — native in-app preview for AI-created SVG images, plus the Save-as-JPG flow.
 *
 * Everything is rendered natively by AndroidSVG (~150 KB pure-Android renderer, zero WebView) to
 * a crisp bitmap: a square 22 dp-corner, borderless, white preview card inside the assistant
 * message bubble; tapping it opens a compact floating preview card (not full screen: 26 dp
 * rounded card over a 52% dimmed scrim, bounded to 420 dp wide and 76% of the screen height)
 * with pinch zoom / pan / fit, a Save JPG button and a Close (×) button. Saving renders 1024 px over a solid white background
 * and writes a JPEG quality-95 file to Pictures/Solar (see [ImageIo.saveSvgAsJpg]). No routine
 * success popup: only a subtle inline "Saved" checkmark for 1.5 s, and an error notice only if
 * saving actually fails.
 */
object SvgRenderer {
    /**
     * Renders [svg] with AndroidSVG onto a [sizePx]×[sizePx] solid [background] bitmap
     * (aspect-preserving fit). Returns null when the SVG cannot be parsed.
     */
    fun render(svg: String, sizePx: Int, background: Int = android.graphics.Color.WHITE): Bitmap? {
        if (svg.isBlank() || sizePx <= 0) return null
        return try {
            val doc = SVG.getFromString(svg)
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(background)
            val picture = doc.renderToPicture(sizePx, sizePx)
            canvas.drawPicture(picture)
            bmp
        } catch (_: Throwable) {
            null
        }
    }
}

/** Renders the SVG off the main thread; null until ready (or if unparseable). */
@Composable
private fun rememberSvgBitmap(svg: String, sizePx: Int): Bitmap? {
    val bmp by produceState<Bitmap?>(initialValue = null, key1 = svg, key2 = sizePx) {
        value = withContext(Dispatchers.Default) { SvgRenderer.render(svg, sizePx) }
    }
    return bmp
}

/** Square 22 dp rounded, borderless white preview card of a generated SVG image. */
@Composable
fun SvgPreviewCard(
    svg: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val bmp = rememberSvgBitmap(svg, 1024)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = "Generated SVG image",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** Flat borderless gray pill used by the SVG result block (Save JPG, SVG, Copy SVG). */
@Composable
private fun SvgPill(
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

/**
 * Save JPG pill: saves the SVG as a 1024 px JPEG quality 95 into Pictures/Solar and shows a
 * subtle inline "Saved" checkmark for 1.5 s (no toast / no banner). Only a failed save calls
 * [onError] (error notice).
 */
@Composable
private fun SvgSavePill(
    svg: String,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    container: Color? = null,
    content: Color? = null
) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(false) }
    val fg = content ?: Color(pal.text)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(container ?: Color(pal.bgTertiary))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!saved) {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { ImageIo.saveSvgAsJpg(ctx, svg) } != null
                        if (ok) {
                            saved = true
                            delay(1500)
                            saved = false
                        } else {
                            onError("Couldn't save the image to Pictures/Solar.")
                        }
                    }
                }
            }
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        SolarIcon(
            if (saved) DarlexIcons.Check else DarlexIcons.Download,
            null,
            Modifier.size(14.dp),
            tint = if (saved) Color(pal.accent) else fg
        )
        Spacer(Modifier.width(5.dp))
        Text(
            if (saved) "Saved" else "Save JPG",
            color = if (saved) Color(pal.accent) else fg,
            fontSize = fsp(12.2f),
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * The generated-image block inside an assistant message bubble: square preview card (tap →
 * compact floating preview card), short caption, flat Save JPG + SVG pills, and an optional raw SVG source
 * panel with a Copy SVG pill.
 */
@Composable
fun SvgGeneratedBlock(
    svg: String,
    caption: String,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val clipboard = LocalClipboardManager.current
    var viewerOpen by remember { mutableStateOf(false) }
    var showSource by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        SvgPreviewCard(svg = svg, onClick = { viewerOpen = true })
        if (caption.isNotBlank()) {
            Text(
                caption,
                color = Color(pal.text),
                fontSize = fsp(14.5f),
                lineHeight = fsp(21f),
                modifier = Modifier.padding(top = 10.dp)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 10.dp)
        ) {
            SvgSavePill(svg = svg, onError = onError)
            SvgPill(
                label = if (showSource) "Hide SVG" else "SVG",
                icon = DarlexIcons.Code,
                onClick = { showSource = !showSource }
            )
        }
        if (showSource) {
            Column(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(pal.bgTertiary))
                    .padding(12.dp)
            ) {
                SelectionContainer {
                    Text(
                        svg,
                        color = Color(pal.text),
                        fontSize = fsp(10.5f),
                        fontFamily = FontFamily.Monospace,
                        lineHeight = fsp(15f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                    )
                }
                Spacer(Modifier.height(8.dp))
                SvgPill(
                    label = "Copy SVG",
                    icon = DarlexIcons.Copy,
                    onClick = {
                        try {
                            clipboard.setText(AnnotatedString(svg))
                        } catch (_: Exception) {
                        }
                    }
                )
            }
        }
    }
    if (viewerOpen) {
        SvgViewerDialog(svg = svg, onError = onError, onDismiss = { viewerOpen = false })
    }
}

/**
 * v2.6.2 — compact floating preview card for an SVG image: dimmed scrim (tap outside → dismiss)
 * + centered rounded card bounded to 420 dp wide and 76% of the screen height (never full
 * screen). The picture sits on a white 18 dp rounded tile with ContentScale.Fit and still
 * supports pinch-to-zoom / pan; the compact action row has Save JPG (inline "Saved", no toast),
 * Fit (only while zoomed) and a Close (×) button. Back closes the dialog.
 */
@Composable
fun SvgViewerDialog(
    svg: String,
    onError: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val pal = LocalPal.current
    val bmp = rememberSvgBitmap(svg, 1536)
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    CompactImagePreviewDialog(onDismiss = onDismiss) { imageSide ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(ImagePreviewMetrics.HEADER_HEIGHT)
        ) {
            SolarIconBadge(DarlexIcons.Gallery, size = 26.dp, iconSize = 14.dp, radius = 8.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                "SVG preview",
                color = Color(pal.text),
                fontWeight = FontWeight.Bold,
                fontSize = fsp(13.5f),
                modifier = Modifier.weight(1f)
            )
            PreviewCloseButton(onDismiss = onDismiss)
        }
        Spacer(Modifier.height(ImagePreviewMetrics.ROW_GAP))
        Box(
            modifier = Modifier
                .size(imageSide)
                .clip(RoundedCornerShape(ImagePreviewMetrics.IMAGE_RADIUS))
                .background(Color.White)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val z = (zoom * gestureZoom).coerceIn(1f, 5f)
                        zoom = z
                        offset = if (z <= 1f) Offset.Zero else Offset(offset.x + pan.x, offset.y + pan.y)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val b = bmp
            if (b != null) {
                Image(
                    bitmap = b.asImageBitmap(),
                    contentDescription = "SVG image preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            } else {
                CircularProgressIndicator(
                    color = Color(pal.accent),
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
        Spacer(Modifier.height(ImagePreviewMetrics.ROW_GAP))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().height(ImagePreviewMetrics.FOOTER_HEIGHT)
        ) {
            SvgSavePill(
                svg = svg,
                onError = onError,
                container = Color(pal.bgTertiary),
                content = Color(pal.text)
            )
            if (zoom > 1f) {
                SvgPill(
                    label = "Fit",
                    icon = DarlexIcons.Search,
                    onClick = {
                        zoom = 1f
                        offset = Offset.Zero
                    },
                    container = Color(pal.bgTertiary),
                    content = Color(pal.text)
                )
            }
            Spacer(Modifier.weight(1f))
            SvgPill(
                label = "Close",
                icon = DarlexIcons.Close,
                onClick = onDismiss,
                container = Color(pal.bgTertiary),
                content = Color(pal.text)
            )
        }
    }
}

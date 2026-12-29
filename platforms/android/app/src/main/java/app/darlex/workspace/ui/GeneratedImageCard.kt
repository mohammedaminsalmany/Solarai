package app.darlex.workspace.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v2.6.0 — preview for REAL AI-generated images (raster JPEG/PNG stored on disk under
 * filesDir/generated). The bubble shows a crisp flat square card with 22 dp rounded corners
 * (borderless, ContentScale.Crop, loaded from local disk via BitmapFactory on Dispatchers.IO).
 * Tapping it opens a compact floating preview card (not full screen: 26 dp rounded card over a
 * 52% dimmed scrim, bounded to 420 dp wide and 76% of the screen height) with pinch zoom, Fit,
 * Save JPG and Close (×). The Save JPG
 * pill writes a JPEG quality-95 file to Pictures/Solar/Solar_<timestamp>.jpg through MediaStore
 * (no storage permission needed) and shows a subtle inline "✓ Saved" for 1.5 s — no toast.
 * There is no SVG source toggle: these are real raster images, not vector code.
 */

/** Loads the stored generated image from local disk off the main thread; null until ready. */
@Composable
private fun rememberGeneratedBitmap(path: String, maxPx: Int): Bitmap? {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(initialValue = null, key1 = path, key2 = maxPx) {
        value = withContext(Dispatchers.IO) {
            try {
                val file = ImageIo.generatedImageFile(ctx, path)
                if (!file.exists()) return@withContext null
                val full = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext null
                val side = maxOf(full.width, full.height)
                if (side > maxPx) {
                    val ratio = maxPx.toFloat() / side
                    val scaled = Bitmap.createScaledBitmap(
                        full,
                        (full.width * ratio).toInt().coerceAtLeast(1),
                        (full.height * ratio).toInt().coerceAtLeast(1),
                        true
                    )
                    if (scaled !== full) full.recycle()
                    scaled
                } else full
            } catch (_: Throwable) {
                null
            }
        }
    }
    return bmp
}

/** Square 22 dp rounded, borderless, cropped preview card of an AI-generated image. */
@Composable
fun GeneratedImageCard(
    path: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val bmp = rememberGeneratedBitmap(path, 1024)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0x14000000))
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
                contentDescription = "Generated image",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator(
                color = Color(0x80FFFFFF),
                strokeWidth = 2.dp,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

/** Flat borderless gray pill used by the generated-image result block. */
@Composable
private fun ImagePill(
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
 * Save JPG pill: saves the stored generated image as a crisp JPEG quality 95 into
 * Pictures/Solar and shows a subtle inline "Saved" checkmark for 1.5 s (no toast / no banner).
 * Only a failed save calls [onError] (error notice).
 */
@Composable
private fun GeneratedSavePill(
    path: String,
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
                        val ok = withContext(Dispatchers.IO) { ImageIo.saveGeneratedImageAsJpg(ctx, path) } != null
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
            if (saved) "✓ Saved" else "Save JPG",
            color = if (saved) Color(pal.accent) else fg,
            fontSize = fsp(12.2f),
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * The generated-image block inside an assistant message bubble: square preview card (tap →
 * compact floating preview card), short caption and a single flat "Save JPG" pill. No SVG source toggle —
 * AI-generated images are real raster pictures.
 */
@Composable
fun GeneratedImageBlock(
    path: String,
    caption: String,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    var viewerOpen by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        GeneratedImageCard(path = path, onClick = { viewerOpen = true })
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
            GeneratedSavePill(path = path, onError = onError)
        }
    }
    if (viewerOpen) {
        GeneratedImageViewerDialog(path = path, onError = onError, onDismiss = { viewerOpen = false })
    }
}

/**
 * v2.6.2 — compact floating preview card for a generated image: dimmed scrim (tap outside →
 * dismiss) + centered rounded card bounded to 420 dp wide and 76% of the screen height (never
 * full screen). The picture uses ContentScale.Fit inside 18 dp rounded corners and still supports
 * pinch-to-zoom / pan; the compact action row has Save JPG (inline "✓ Saved", no toast), Fit
 * (only while zoomed) and a Close (×) button. Back closes the dialog.
 */
@Composable
fun GeneratedImageViewerDialog(
    path: String,
    onError: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val pal = LocalPal.current
    val bmp = rememberGeneratedBitmap(path, 2048)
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
                "Image preview",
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
                .background(Color(pal.bgTertiary))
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
                    contentDescription = "Image preview",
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
            GeneratedSavePill(
                path = path,
                onError = onError,
                container = Color(pal.bgTertiary),
                content = Color(pal.text)
            )
            if (zoom > 1f) {
                ImagePill(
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
            ImagePill(
                label = "Close",
                icon = DarlexIcons.Close,
                onClick = onDismiss,
                container = Color(pal.bgTertiary),
                content = Color(pal.text)
            )
        }
    }
}

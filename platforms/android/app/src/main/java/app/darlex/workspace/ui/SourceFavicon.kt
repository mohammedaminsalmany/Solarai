package app.darlex.workspace.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.darlex.workspace.FaviconLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Solar 3.2.1 — real source favicon badge with a crisp deterministic monogram fallback.
 *
 * While the 64 px favicon loads (or offline) a colored circular monogram badge derived from
 * the domain is shown instantly, so a Sources row is never empty and never jumps in layout.
 * An optional ring ([ringColor] / [ringWidth]) gives the overlapping Sources · N favicons
 * their clean separating ring.
 */
@Composable
fun SourceFaviconBadge(
    domain: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(30),
    ringColor: Color? = null,
    ringWidth: Dp = 0.dp
) {
    val ctx = LocalContext.current
    val host = remember(domain) { FaviconLoader.sanitizeHost(domain) }
    var bitmap by remember(host) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(host) {
        bitmap = null
        if (host.isNotEmpty()) {
            val b = withContext(Dispatchers.IO) { FaviconLoader.load(ctx, host) }
            if (b != null) bitmap = b.asImageBitmap()
        }
    }
    val inner: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(Color(FaviconLoader.monogramColor(host.ifBlank { domain }))),
            contentAlignment = Alignment.Center
        ) {
            val bmp = bitmap
            if (bmp != null) {
                // v3.3.0 — the real favicon fades in smoothly once it arrives.
                var favShown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { favShown = true }
                val favAlpha by animateFloatAsState(
                    targetValue = if (favShown) 1f else 0f,
                    animationSpec = tween(SolarMotion.FADE_MS),
                    label = "faviconFade"
                )
                Image(
                    bitmap = bmp,
                    contentDescription = (domain ?: "Source").let { "$it favicon" },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = favAlpha }
                )
            } else {
                val letter = FaviconLoader.monogram(host.ifBlank { domain })
                val fontSize = with(LocalDensity.current) { (size * 0.43f).toSp() }
                Text(
                    letter,
                    color = Color.White,
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
    if (ringColor != null && ringWidth > 0.dp) {
        Box(
            modifier = modifier
                .size(size + ringWidth * 2)
                .clip(CircleShape)
                .background(ringColor)
                .padding(ringWidth),
            contentAlignment = Alignment.Center
        ) { inner() }
    } else {
        Box(modifier = modifier.size(size)) { inner() }
    }
}

/**
 * Daily News card visual: the article's own RSS thumbnail when it is a safe https image, or
 * the site's real favicon badge as a clean fallback tile.
 */
@Composable
fun ArticleThumbnail(
    imageUrl: String?,
    domain: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp)
) {
    val ctx = LocalContext.current
    val url = remember(imageUrl) { (imageUrl ?: "").trim() }
    val safe = remember(url) { FaviconLoader.isSafeUrl(url) }
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url, safe) {
        bitmap = null
        if (safe) {
            val b = withContext(Dispatchers.IO) { FaviconLoader.loadThumb(ctx, url) }
            if (b != null) bitmap = b.asImageBitmap()
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        // v3.3.0 — the article image fades in smoothly once it arrives.
        var thumbShown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { thumbShown = true }
        val thumbAlpha by animateFloatAsState(
            targetValue = if (thumbShown) 1f else 0f,
            animationSpec = tween(SolarMotion.FADE_MS),
            label = "articleThumbFade"
        )
        Image(
            bitmap = bmp,
            contentDescription = "Article image",
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).graphicsLayer { alpha = thumbAlpha }.clip(shape)
        )
    } else {
        val pal = LocalPal.current
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(if (pal.isLight) Color(0xFFECECEF) else Color(pal.bgTertiary)),
            contentAlignment = Alignment.Center
        ) {
            SourceFaviconBadge(
                domain = domain,
                size = size * 0.56f,
                shape = RoundedCornerShape(50)
            )
        }
    }
}

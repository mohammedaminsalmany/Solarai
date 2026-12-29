package app.darlex.workspace

import java.util.Locale
import kotlin.math.roundToInt

/**
 * v2.5.0 — pure-Kotlin helpers for the secret image-recognition pipeline.
 *
 * Everything here is JVM-testable (no Android classes): the resize/sample-size math used by
 * [app.darlex.workspace.ui.ImageIo] before an image goes to a vision model, image file-type
 * detection for "Attach file" picks, the local honest fallback description used when every
 * vision endpoint is unreachable, and the cleanup applied to a vision model's answer.
 */
object VisionTools {

    /**
     * Longest side of the JPEG sent to the vision model (v3.4.0: raised from 1024 to 1536 px so
     * small text, receipts, screenshots and UI labels stay crisp for both on-device ML Kit OCR
     * and the cloud vision cascade).
     */
    const val MAX_VISION_SIDE = 1536

    /** JPEG quality for the vision payload (v3.4.0: 88 — crisp text edges, still a lean payload). */
    const val VISION_JPEG_QUALITY = 88

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

    fun isImageName(name: String, mime: String = ""): Boolean {
        val m = mime.lowercase(Locale.ROOT).trim()
        if (m.startsWith("image/")) return true
        return DocumentExtractor.extensionOf(name) in IMAGE_EXTS
    }

    /** Target width/height after downscaling so the longest side is at most [maxSide]. Never upscales. */
    fun scaledDims(width: Int, height: Int, maxSide: Int = MAX_VISION_SIDE): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxSide <= 0) return 0 to 0
        val longest = maxOf(width, height)
        if (longest <= maxSide) return width to height
        val ratio = maxSide.toDouble() / longest.toDouble()
        val w = (width * ratio).roundToInt().coerceAtLeast(1)
        val h = (height * ratio).roundToInt().coerceAtLeast(1)
        return w to h
    }

    /**
     * Power-of-two `inSampleSize` for BitmapFactory: decodes the smallest bitmap whose longest
     * side is still ≥ [maxSide], so a 12-megapixel photo never allocates a full-size bitmap.
     */
    fun sampleSizeFor(width: Int, height: Int, maxSide: Int = MAX_VISION_SIDE): Int {
        if (width <= 0 || height <= 0 || maxSide <= 0) return 1
        var sample = 1
        val longest = maxOf(width, height)
        while (longest / (sample * 2) >= maxSide) sample *= 2
        return sample
    }

    /**
     * Honest local analysis used only when every vision endpoint fails (offline / all down):
     * dimensions, aspect ratio, dominant color and brightness — never invented content.
     */
    fun localFallbackDescription(
        name: String,
        width: Int,
        height: Int,
        dominantHex: String? = null,
        brightness: Int? = null
    ): String {
        val sb = StringBuilder()
        sb.append("Image \"").append(name.ifBlank { "image" }).append("\"")
        if (width > 0 && height > 0) {
            sb.append(" (").append(width).append("×").append(height).append(" px, aspect ratio ")
                .append(ratioLabel(width, height)).append(")")
        }
        if (!dominantHex.isNullOrBlank()) {
            sb.append("; dominant color ").append(dominantHex)
            colorName(dominantHex)?.let { sb.append(" (").append(it).append(")") }
        }
        if (brightness != null) {
            sb.append("; average brightness ").append(brightness.coerceIn(0, 100)).append("% ")
            sb.append(if (brightness < 33) "(dark image)" else if (brightness > 66) "(bright image)" else "(medium brightness)")
        }
        sb.append(". Automatic image recognition was unavailable, so no scene or text content is known — describe only these facts and say the detailed content could not be recognized.")
        return sb.toString()
    }

    private fun ratioLabel(w: Int, h: Int): String {
        var a = w
        var b = h
        while (b != 0) { val t = a % b; a = b; b = t }
        val g = if (a <= 0) 1 else a
        val rw = w / g
        val rh = h / g
        return if (rw <= 32 && rh <= 32) "$rw:$rh" else String.format(Locale.US, "%.2f:1", w.toDouble() / h.toDouble())
    }

    fun colorName(hex: String): String? {
        val h = hex.trim().removePrefix("#")
        if (h.length != 6) return null
        val r = h.substring(0, 2).toIntOrNull(16) ?: return null
        val g = h.substring(2, 4).toIntOrNull(16) ?: return null
        val b = h.substring(4, 6).toIntOrNull(16) ?: return null
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val light = (max + min) / 2
        if (max - min < 28) {
            return when {
                light < 40 -> "black"
                light < 110 -> "dark gray"
                light < 180 -> "gray"
                else -> "white"
            }
        }
        val hue: Float = when (max) {
            r -> 60f * (((g - b).toFloat() / (max - min)) % 6f)
            g -> 60f * ((b - r).toFloat() / (max - min) + 2f)
            else -> 60f * ((r - g).toFloat() / (max - min) + 4f)
        }.let { if (it < 0) it + 360f else it }
        return when {
            hue < 15 || hue >= 345 -> "red"
            hue < 45 -> "orange"
            hue < 70 -> "yellow"
            hue < 160 -> "green"
            hue < 200 -> "cyan"
            hue < 255 -> "blue"
            hue < 290 -> "purple"
            else -> "pink"
        }
    }

    /** Tidies a vision model reply: trims, collapses blank runs, drops wrapping quotes/fences. */
    fun cleanDescription(raw: String): String {
        var t = raw.trim()
        if (t.startsWith("```")) {
            // Unwrap accidental code fences.
            t = t.removePrefix("```").substringAfter('\n', "").trim()
            if (t.endsWith("```")) t = t.removeSuffix("```").trim()
        }
        t = t.replace(Regex("[ \\t]+"), " ")
        t = t.replace(Regex("\\n{3,}"), "\n\n")
        t = t.trim().trim('"').trim()
        if (t.length > 4000) t = t.substring(0, 4000).trimEnd() + "…"
        return t
    }
}

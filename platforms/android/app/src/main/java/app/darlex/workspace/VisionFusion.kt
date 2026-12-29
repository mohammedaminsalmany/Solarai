package app.darlex.workspace

import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Solar 3.4.0 — pure-Kotlin "vision fusion" core (ZERO Android imports, fully JVM-testable).
 *
 * The on-device ML Kit suite ([VisionEngine]) and the cloud vision cascade
 * ([AiClient.fetchVisionAnalysis]) both feed their observations here. [formatBlock] fuses them
 * into one protected `[Visual analysis — …]` grounding block with exact on-device evidence first
 * (verbatim OCR, barcode payloads, labels, objects, faces, palette, dimensions, camera EXIF) and
 * the deep cloud analysis second, so the chat model always gets a rich, factual, structured
 * description of every attached image — even when every cloud vision endpoint is unreachable.
 *
 * Also holds the block-protection helpers used by [AiClient.fitPollinationsMessages] so
 * `[Visual analysis — …]` and `[Attached file — …]` blocks are never dropped or truncated away.
 */

// ---------------------------------------------------------------------------------------------
// Data model
// ---------------------------------------------------------------------------------------------

/** EXIF orientation mapped to a simple rotate + flip transform (pure math, testable). */
data class ExifTransform(val rotateDegrees: Int = 0, val flipHorizontally: Boolean = false, val flipVertically: Boolean = false) {
    val swapsAxes: Boolean get() = rotateDegrees % 180 != 0
}

/** One dominant color in the palette. [percent] is 0–100 of opaque pixels. */
data class PaletteColor(val hex: String, val name: String, val percent: Int)

/** Detected label (ML Kit Image Labeling) with confidence in percent (0–100). */
data class VisionLabel(val text: String, val confidence: Int)

/** One raw detected object with its bounding box in bitmap pixels. */
data class DetectedObject(val label: String, val confidence: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Objects grouped by label: count, best confidence and the distinct position buckets. */
data class ObjectGroup(val label: String, val count: Int, val confidence: Int, val positions: List<String>)

/** Raw barcode / QR reading (format name + payload). */
data class BarcodeReading(val format: String, val rawValue: String)

/** Classified barcode payload (URL, Wi-Fi, product code, …) with a human-readable summary. */
data class FormattedBarcode(val kind: String, val summary: String)

/** Privacy-safe face summary — a count and expression/eyes-open tallies only, never identity. */
data class FaceSummary(val count: Int, val smiling: Int = 0, val eyesOpen: Int = 0)

/** Everything the on-device ML Kit suite found for one image. */
data class VisionOnDevice(
    val ocrText: String = "",
    val ocrLines: Int = 0,
    val ocrBlocks: Int = 0,
    val labels: List<VisionLabel> = emptyList(),
    val objects: List<DetectedObject> = emptyList(),
    val barcodes: List<BarcodeReading> = emptyList(),
    val faces: FaceSummary? = null,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val enginesRun: List<String> = emptyList(),
    val enginesFailed: List<String> = emptyList()
)

/** Image-level statistics (computed from a small sample bitmap, pure Kotlin arrays). */
data class VisionImageStats(
    val width: Int = 0,
    val height: Int = 0,
    val fileSizeBytes: Long = 0L,
    val palette: List<PaletteColor> = emptyList(),
    val brightnessPercent: Int = 0,
    val contrastPercent: Int = 0,
    val cameraSummary: String = ""
)

// ---------------------------------------------------------------------------------------------
// Fusion + formatting
// ---------------------------------------------------------------------------------------------

object VisionFusion {

    /** Start marker of the protected visual-analysis block. */
    const val VISUAL_MARKER = "[Visual analysis —"

    /** End marker of the protected visual-analysis block. */
    const val VISUAL_END = "[/Visual analysis — end]"

    /** Start marker of the protected attached-file block. */
    const val FILE_MARKER = "[Attached file —"

    /** End marker of the protected attached-file block. */
    const val FILE_END = "[/Attached file — end]"

    /**
     * Solar 3.4.0 — generous total protection budget for attachment grounding blocks
     * (`[Visual analysis — …]` + `[Attached file — …]`) in one prompt; they are kept ahead of
     * old chat turns and optional prompt tails when a free provider's prompt cap trims context.
     */
    const val ATTACHMENT_GROUNDING_TOTAL = 14_000

    /** Per-block caps keep one image or file inside the protected budget. */
    const val MAX_OCR_CHARS = 4_000
    const val MAX_CLOUD_CHARS = 5_600
    const val MAX_BLOCK_CHARS = 11_500

    // ---- EXIF orientation math -------------------------------------------------------------

    fun exifTransformFor(orientation: Int): ExifTransform = when (orientation) {
        2 -> ExifTransform(0, flipHorizontally = true)
        3 -> ExifTransform(180)
        4 -> ExifTransform(0, flipVertically = true)
        5 -> ExifTransform(90, flipHorizontally = true)
        6 -> ExifTransform(90)
        7 -> ExifTransform(270, flipHorizontally = true)
        8 -> ExifTransform(270)
        else -> ExifTransform()
    }

    fun exifOrientationName(orientation: Int): String = when (orientation) {
        2 -> "mirrored horizontally"
        3 -> "rotated 180°"
        4 -> "mirrored vertically"
        5 -> "transposed"
        6 -> "rotated 90°"
        7 -> "transverse"
        8 -> "rotated 270°"
        else -> "upright"
    }

    /** Output width/height after applying an EXIF transform (90°/270° swap axes). */
    fun exifTargetSize(width: Int, height: Int, t: ExifTransform): Pair<Int, Int> =
        if (t.swapsAxes) height to width else width to height

    // ---- Palette / brightness / contrast ---------------------------------------------------

    /**
     * Extracts the dominant color palette from ARGB [pixels] (row-major, any size).
     * Pixels are bucketed in 4 bits per channel, near-identical buckets merged, then the top
     * [top] colors returned with their share in whole percent. Fully transparent pixels ignored.
     */
    fun extractPalette(pixels: IntArray, top: Int = 5): List<PaletteColor> {
        if (pixels.isEmpty() || top <= 0) return emptyList()
        val counts = IntArray(4096)
        val sumR = LongArray(4096)
        val sumG = LongArray(4096)
        val sumB = LongArray(4096)
        var total = 0
        for (p in pixels) {
            val a = (p ushr 24) and 0xFF
            if (a < 128) continue
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            counts[key]++
            sumR[key] += r.toLong(); sumG[key] += g.toLong(); sumB[key] += b.toLong()
            total++
        }
        if (total == 0) return emptyList()

        data class Cluster(var r: Long, var g: Long, var b: Long, var n: Long) {
            val rf: Int get() = (r / n).toInt()
            val gf: Int get() = (g / n).toInt()
            val bf: Int get() = (b / n).toInt()
        }
        val order = (0 until 4096).filter { counts[it] > 0 }.sortedByDescending { counts[it] }
        val clusters = ArrayList<Cluster>()
        for (key in order) {
            val n = counts[key].toLong()
            val r = sumR[key]; val g = sumG[key]; val b = sumB[key]
            val ar = (r / n).toInt(); val ag = (g / n).toInt(); val ab = (b / n).toInt()
            // Merge buckets whose average colors are perceptually close (max channel diff ≤ 28).
            val match = clusters.firstOrNull { c ->
                val dr = kotlin.math.abs(c.rf - ar); val dg = kotlin.math.abs(c.gf - ag); val db = kotlin.math.abs(c.bf - ab)
                maxOf(dr, dg, db) <= 28
            }
            if (match != null) { match.r += r; match.g += g; match.b += b; match.n += n }
            else clusters.add(Cluster(r, g, b, n))
            if (clusters.size >= 24) break
        }
        val sorted = clusters.sortedByDescending { it.n }
        val out = ArrayList<PaletteColor>()
        for ((imgIndex, c) in sorted.withIndex()) {
            if (out.size >= top) break
            if (imgIndex >= 3 && c.n * 100 / total < 1) continue
            val hex = String.format(Locale.US, "#%02X%02X%02X", c.rf, c.gf, c.bf)
            out.add(PaletteColor(hex, VisionTools.colorName(hex) ?: "unknown", (c.n * 100 / total).toInt()))
        }
        return out
    }

    /** Average luminance as 0–100 percent (Rec. 601). */
    fun brightnessPercent(pixels: IntArray): Int {
        if (pixels.isEmpty()) return 0
        var sum = 0.0
        var n = 0
        for (p in pixels) {
            if (((p ushr 24) and 0xFF) < 128) continue
            sum += luminance(p); n++
        }
        if (n == 0) return 0
        return ((sum / n) * 100.0 / 255.0).roundToInt().coerceIn(0, 100)
    }

    /** Luminance standard deviation mapped to 0–100 percent contrast. */
    fun contrastPercent(pixels: IntArray): Int {
        if (pixels.isEmpty()) return 0
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (p in pixels) {
            if (((p ushr 24) and 0xFF) < 128) continue
            val l = luminance(p)
            sum += l; sumSq += l * l; n++
        }
        if (n == 0) return 0
        val mean = sum / n
        val variance = (sumSq / n - mean * mean).coerceAtLeast(0.0)
        val sd = sqrt(variance)
        return ((sd / 127.5) * 100.0).roundToInt().coerceIn(0, 100)
    }

    private fun luminance(p: Int): Double {
        val r = (p ushr 16) and 0xFF
        val g = (p ushr 8) and 0xFF
        val b = p and 0xFF
        return 0.299 * r + 0.587 * g + 0.114 * b
    }

    fun brightnessWord(percent: Int): String = when {
        percent < 33 -> "dark"
        percent > 66 -> "bright"
        else -> "medium brightness"
    }

    fun contrastWord(percent: Int): String = when {
        percent < 18 -> "low"
        percent < 42 -> "medium"
        else -> "high"
    }

    // ---- Geometry / positions --------------------------------------------------------------

    /** Quarter-grid bucket for a bounding box whose center falls in a 3×3 grid. */
    fun positionBucket(left: Int, top: Int, right: Int, bottom: Int, imageWidth: Int, imageHeight: Int): String {
        if (imageWidth <= 0 || imageHeight <= 0) return "center"
        val cx = ((left + right) / 2.0) / imageWidth
        val cy = ((top + bottom) / 2.0) / imageHeight
        val col = if (cx < 1.0 / 3.0) "left" else if (cx < 2.0 / 3.0) "center" else "right"
        val row = if (cy < 1.0 / 3.0) "top" else if (cy < 2.0 / 3.0) "middle" else "bottom"
        return when {
            row == "middle" && col == "center" -> "center"
            row == "middle" -> "center-$col"
            col == "center" -> "$row-center"
            else -> "$row-$col"
        }
    }

    /** Groups raw object detections by label (count desc, then confidence desc). */
    fun groupObjects(objects: List<DetectedObject>, imageWidth: Int, imageHeight: Int): List<ObjectGroup> {
        if (objects.isEmpty()) return emptyList()
        val byLabel = LinkedHashMap<String, MutableList<DetectedObject>>()
        for (o in objects) {
            val key = o.label.trim().lowercase(Locale.ROOT)
            if (key.isEmpty()) continue
            byLabel.getOrPut(key) { ArrayList() }.add(o)
        }
        return byLabel.map { (label, list) ->
            val positions = list.map {
                positionBucket(it.left, it.top, it.right, it.bottom, imageWidth, imageHeight)
            }.distinct()
            ObjectGroup(label, list.size, list.maxOf { it.confidence }, positions)
        }.sortedWith(compareByDescending<ObjectGroup> { it.count }.thenByDescending { it.confidence }.thenBy { it.label })
    }

    // ---- Barcodes / QR ---------------------------------------------------------------------

    /** Classifies a barcode/QR payload into a useful kind + readable summary. */
    fun formatBarcode(format: String, raw: String): FormattedBarcode {
        val value = raw.trim()
        val fmt = format.trim().uppercase(Locale.ROOT).ifEmpty { "UNKNOWN" }
        val lower = value.lowercase(Locale.ROOT)
        val numeric = value.isNotEmpty() && value.all { it.isDigit() }
        return when {
            lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("www.") ->
                FormattedBarcode("URL", "URL — $value")
            lower.startsWith("wifi:") -> FormattedBarcode("Wi-Fi", wifiSummary(value))
            lower.startsWith("mailto:") -> FormattedBarcode("Email", "Email — ${value.removePrefix("mailto:").substringBefore("?")}")
            lower.startsWith("tel:") -> FormattedBarcode("Phone", "Phone — ${value.removePrefix("tel:")}")
            lower.startsWith("smsto:") || lower.startsWith("sms:") -> {
                val body = value.substringAfter(':')
                val number = body.substringBefore(':'); val msg = body.substringAfter(':', "")
                FormattedBarcode("SMS", "SMS to $number" + if (msg.isNotBlank()) ": \"$msg\"" else "")
            }
            lower.startsWith("matmsg:") -> {
                val to = Regex("(?i)TO:([^;]*)").find(value)?.groupValues?.get(1).orEmpty()
                val sub = Regex("(?i)SUB:([^;]*)").find(value)?.groupValues?.get(1).orEmpty()
                FormattedBarcode("Email draft", "Email draft to $to" + if (sub.isNotBlank()) " — subject \"$sub\"" else "")
            }
            lower.startsWith("geo:") -> FormattedBarcode("Location", "Location coordinates — ${value.removePrefix("geo:")}")
            lower.startsWith("begin:vcard") -> FormattedBarcode("Contact card", vcardSummary(value))
            numeric && fmt in setOf("EAN_13", "EAN_8", "UPC_A", "UPC_E", "BOOKBARCODE", "ISBN") ->
                FormattedBarcode("Product code", "Product code ($fmt) — $value")
            numeric -> FormattedBarcode("Number", "Number ($fmt) — $value")
            Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$").matches(value) ->
                FormattedBarcode("Email", "Email — $value")
            else -> FormattedBarcode("Text", "Text ($fmt) — $value")
        }
    }

    private fun wifiSummary(raw: String): String {
        val body = raw.substringAfter(':')
        val fields = HashMap<String, String>()
        var i = 0
        var key: String? = null
        var valBuf = StringBuilder()
        while (i < body.length) {
            val c = body[i]
            if (c == '\\' && i + 1 < body.length) { valBuf.append(body[i + 1]); i += 2; continue }
            if (c == ';') {
                if (key != null) fields[key] = valBuf.toString()
                key = null; valBuf = StringBuilder()
            } else if (c == ':' && key == null) {
                key = valBuf.toString().uppercase(Locale.ROOT); valBuf = StringBuilder()
            } else valBuf.append(c)
            i++
        }
        val ssid = fields["S"] ?: ""
        val type = fields["T"].orEmpty().ifBlank { "OPEN" }.uppercase(Locale.ROOT)
        val pass = fields["P"].orEmpty()
        val hidden = fields["H"].equals("true", ignoreCase = true)
        val sb2 = StringBuilder("Wi-Fi network \"").append(ssid).append("\" (security ").append(type)
        if (pass.isNotEmpty()) sb2.append(", password \"").append(pass).append("\"")
        if (hidden) sb2.append(", hidden network")
        sb2.append(")")
        return sb2.toString()
    }

    private fun vcardSummary(raw: String): String {
        val fn = Regex("(?im)^FN[^:]*:(.+)$").find(raw)?.groupValues?.get(1)?.trim().orEmpty()
        val tel = Regex("(?im)^TEL[^:]*:(.+)$").find(raw)?.groupValues?.get(1)?.trim().orEmpty()
        val email = Regex("(?im)^EMAIL[^:]*:(.+)$").find(raw)?.groupValues?.get(1)?.trim().orEmpty()
        val parts = listOf(fn.ifBlank { "unnamed contact" }, tel, email).filter { it.isNotBlank() }
        return "Contact card — " + parts.joinToString(" · ")
    }

    // ---- Misc formatting -------------------------------------------------------------------

    fun aspectRatioLabel(w: Int, h: Int): String {
        if (w <= 0 || h <= 0) return "?"
        var a = w; var b = h
        while (b != 0) { val t = a % b; a = b; b = t }
        val g = if (a <= 0) 1 else a
        val rw = w / g; val rh = h / g
        return if (rw <= 32 && rh <= 32) "$rw:$rh" else String.format(Locale.US, "%.2f:1", w.toDouble() / h.toDouble())
    }

    fun formatFileSize(bytes: Long): String = when {
        bytes <= 0L -> "unknown size"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${(bytes / 1024.0).roundToInt()} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    fun normalizeOcr(text: String, maxChars: Int = MAX_OCR_CHARS): String {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { it.trim() }
        var t = lines.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
        if (t.length > maxChars) t = t.substring(0, maxChars).trimEnd() + "\n[… OCR truncated …]"
        return t
    }

    // ---- Cloud prompt ----------------------------------------------------------------------

    /** OVHcloud's anonymous vision endpoint rejects prompts over 1,000 characters (live probe
     *  2026-12-26: HTTP 400 "Prompt too long, max size allowed for unauthenticated users is 1000
     *  characters"), so the dedicated prompt + question + OCR hint always fit inside this cap. */
    const val MAX_CLOUD_PROMPT_CHARS = 960

    /**
     * Solar 3.4.0 — the dedicated pure-vision prompt for the cloud analysis call. It is NEVER
     * mixed with Solar's chat persona or conversation history: it asks for exhaustive,
     * structured observation (exact visible text, layout, numbers/tables/charts, colors,
     * objects, relationships, anomalies/errors) plus a direct answer to the user's question.
     * The device's on-device OCR hint (if any) is included only to verify exact spellings.
     * The whole prompt stays under [MAX_CLOUD_PROMPT_CHARS] so the OVH anonymous quota accepts it.
     */
    fun visionPrompt(question: String? = null, onDeviceHint: String? = null): String {
        val q = question?.trim()?.takeIf { it.isNotEmpty() }
        val base = StringBuilder()
        base.append("You are a precise visual-analysis engine. Examine the attached image exhaustively; report only what is visible; never mention tools, models, providers or policies; never guess. Use numbered sections:\n")
        base.append("1. TYPE & LAYOUT: photo/screenshot/receipt/scan/chart/sign/UI/drawing; structure, regions.\n")
        base.append("2. VISIBLE TEXT: transcribe, verbatim, every piece of visible text in reading order — exact spelling, numbers, punctuation, capitalization, line breaks; keep non-Latin scripts + translation.\n")
        base.append("3. NUMBERS, TABLES & CHARTS: exact values, rows/columns, axis labels, legends, totals, trends.\n")
        base.append("4. OBJECTS, PEOPLE & SHAPES: color, size, count, position (top-left, center, bottom-right…), relationships.\n")
        base.append("5. COLORS & STYLE: dominant/accent colors, lighting, background, style.\n")
        base.append("6. ANOMALIES: errors, warnings, watermarks, logos, timestamps, small details.\n")
        val header = base.toString()
        val section7 = if (q != null) "7. ANSWER: \"" else "7. SUMMARY: concise, specific description of the whole image."
        val tail = if (q != null) "\"\n" else "\n"
        val hintPrefix = "OCR hint (verify spellings; check the image): "
        val fixedLen = header.length + section7.length + tail.length
        val roomForQAndHint = (MAX_CLOUD_PROMPT_CHARS - fixedLen).coerceAtLeast(60)
        val qText = if (q != null) q.replace('\n', ' ').take(minOf(180, maxOf(20, roomForQAndHint / 2))) else ""
        val hintRaw = onDeviceHint?.trim().orEmpty().replace('\n', ' ')
        val hintRoom = MAX_CLOUD_PROMPT_CHARS - fixedLen - qText.length
        val hintText = if (hintRaw.isNotEmpty() && hintRoom > hintPrefix.length + 20) hintRaw.take(hintRoom - hintPrefix.length - 1) else ""
        val sb = StringBuilder(header)
        sb.append(section7).append(qText).append(tail)
        if (hintText.isNotEmpty()) sb.append(hintPrefix).append(hintText).append('\n')
        return sb.toString()
    }

    /** Legacy short prompt (kept for the public `AiClient.describeImage` helper). */
    const val LEGACY_VISION_PROMPT =
        "You are an expert image analyst. Describe this image for someone who cannot see it. " +
            "Be factual, specific and complete: say what kind of image it is (photo, screenshot, chart, diagram, document scan, " +
            "drawing, poster), list the main subjects, objects, shapes and people with their colors and positions, " +
            "describe any background, style and mood, and explain any chart, table or interface shown (include key numbers). " +
            "Then transcribe, verbatim and with correct spelling, every piece of visible text in the image (titles, labels, " +
            "captions, signs, numbers, code, menu items). If text is in a non-Latin script, keep the original script and add a translation. " +
            "If something is unclear or you are unsure, say so instead of guessing. " +
            "Do not mention your own name, model, company or any AI provider; write only the description."

    /** True when a cloud reply is a refusal, an echo or too generic to be trusted (triggers cascade). */
    fun isUnhelpfulCloudReply(text: String): Boolean {
        val t = text.trim().lowercase(Locale.ROOT)
        if (t.length < 25) return true
        val bad = listOf(
            "i can't see", "i cannot see", "i'm unable to see", "i am unable to see",
            "i can't view", "i cannot view", "i'm unable to view", "i am unable to view",
            "no image was provided", "no image provided", "no image attached", "there is no image",
            "please provide the image", "please upload the image", "please attach the image",
            "i don't have the ability to view", "i do not have the ability to view",
            "i'm unable to analyze images", "i cannot analyze images", "i can't analyze images",
            "image is not visible", "cannot see the image", "can't see the image",
            "as an ai, i cannot", "as an ai language model"
        )
        if (bad.any { t.contains(it) }) return true
        if (t.startsWith("[visual analysis")) return true
        return false
    }

    /** Compact on-device evidence handed to the cloud vision prompt (never includes Wi-Fi passwords). */
    fun onDeviceHint(od: VisionOnDevice): String {
        val sb = StringBuilder()
        val ocr = normalizeOcr(od.ocrText, 1200)
        if (ocr.isNotBlank()) sb.append("OCR text:\n").append(ocr).append('\n')
        if (od.labels.isNotEmpty()) sb.append("Labels: ").append(od.labels.take(8).joinToString(", ") { it.text }).append('\n')
        if (od.barcodes.isNotEmpty()) {
            val kinds = od.barcodes.map { formatBarcode(it.format, it.rawValue).kind }.distinct()
            sb.append("Codes detected: ").append(kinds.joinToString(", ")).append('\n')
        }
        if (od.objects.isNotEmpty()) {
            val groups = groupObjects(od.objects, od.imageWidth, od.imageHeight)
            sb.append("Objects: ").append(groups.joinToString(", ") { "${it.label} x${it.count}" }).append('\n')
        }
        od.faces?.let { if (it.count > 0) sb.append("Faces: ").append(it.count).append('\n') }
        return sb.toString().trim()
    }

    // ---- Block formatting ------------------------------------------------------------------

    /**
     * Builds the complete protected `[Visual analysis — …]` block for one image. On-device facts
     * always come first (they are exact), then the cloud deep analysis (or an honest note that it
     * was unavailable). [question] is the user's own words for this turn (optional).
     */
    fun formatBlock(
        name: String,
        stats: VisionImageStats,
        onDevice: VisionOnDevice,
        cloudText: String = "",
        cloudOk: Boolean = false,
        question: String = ""
    ): String {
        val safeName = name.replace('"', '\'').ifBlank { "image" }
        val sb = StringBuilder()
        sb.append(VISUAL_MARKER).append(" \"").append(safeName).append('"')
        if (stats.width > 0 && stats.height > 0) {
            sb.append(" · ").append(stats.width).append('×').append(stats.height).append(" px (")
                .append(aspectRatioLabel(stats.width, stats.height)).append(')')
        }
        if (stats.fileSizeBytes > 0) sb.append(" · ").append(formatFileSize(stats.fileSizeBytes))
        sb.append("]\n")

        val q = question.trim()
        if (q.isNotEmpty()) {
            sb.append("User's question about this image: \"").append(q.take(600).replace('\n', ' ')).append("\"\n")
        }

        // 1) Exact image facts
        val facts = StringBuilder()
        val dom = stats.palette.firstOrNull()
        if (dom != null) facts.append("dominant color ").append(dom.hex).append(" (").append(dom.name).append(", ").append(dom.percent).append("%)")
        val rest = stats.palette.drop(1)
        if (rest.isNotEmpty()) {
            if (facts.isNotEmpty()) facts.append("; ")
            facts.append("palette ").append(rest.joinToString(", ") { "${it.hex} (${it.name}, ${it.percent}%)" })
        }
        if (stats.width > 0) {
            if (facts.isNotEmpty()) facts.append("; ")
            facts.append("brightness ").append(stats.brightnessPercent).append("% (").append(brightnessWord(stats.brightnessPercent)).append("), ")
                .append("contrast ").append(stats.contrastPercent).append("% (").append(contrastWord(stats.contrastPercent)).append(")")
        }
        if (stats.cameraSummary.isNotBlank()) facts.append("; camera ").append(stats.cameraSummary)
        if (facts.isNotEmpty()) sb.append("Image facts: ").append(facts).append('\n')

        // 2) On-device OCR
        val ocr = normalizeOcr(onDevice.ocrText)
        if (ocr.isNotBlank()) {
            sb.append("Exact text read on-device (OCR, ").append(onDevice.ocrLines).append(" lines, ")
                .append(onDevice.ocrBlocks).append(" blocks):\n```\n").append(ocr).append("\n```\n")
        } else if (onDevice.enginesRun.contains("ocr")) {
            sb.append("Exact text read on-device (OCR): no text was detected in this image.\n")
        }

        // 3) Barcodes / QR
        if (onDevice.barcodes.isNotEmpty()) {
            sb.append("QR / barcode payloads (").append(onDevice.barcodes.size).append("):\n")
            for (b in onDevice.barcodes.take(8)) {
                val f = formatBarcode(b.format, b.rawValue)
                sb.append("- ").append(b.format).append(" → ").append(f.kind).append(" — ")
                    .append(b.rawValue.trim().take(600)).append(" (").append(f.summary.take(600)).append(")\n")
            }
        }

        // 4) Labels
        if (onDevice.labels.isNotEmpty()) {
            sb.append("On-device labels (confidence): ")
                .append(onDevice.labels.take(12).joinToString(", ") { "\"${it.text}\" ${it.confidence}%" }).append('\n')
        }

        // 5) Objects
        if (onDevice.objects.isNotEmpty()) {
            val groups = groupObjects(onDevice.objects, onDevice.imageWidth, onDevice.imageHeight)
            sb.append("On-device objects: ").append(onDevice.objects.size).append(" detected — ")
                .append(groups.take(14).joinToString(", ") { g ->
                    "${g.label} ×${g.count} (${g.positions.joinToString("/")}${if (g.confidence > 0) ", ${g.confidence}%" else ""})"
                }).append('\n')
        }

        // 6) Faces (privacy-safe summary only)
        onDevice.faces?.let { f ->
            if (f.count > 0) {
                sb.append("Faces: ").append(f.count).append(" face").append(if (f.count == 1) "" else "s")
                    .append(" — ").append(f.smiling).append(" smiling, ").append(f.eyesOpen).append(" with eyes open")
                    .append(" (count/expression summary only; no identity recognition)\n")
            }
        }

        // 7) Cloud deep analysis
        val cloud = cleanCloud(cloudText)
        if (cloudOk && cloud.isNotBlank()) {
            sb.append("Deep vision analysis:\n").append(cloud).append('\n')
        } else {
            sb.append("Deep vision analysis: unavailable right now — rely only on the exact on-device facts above ")
                .append("and honestly say that any detail not listed there could not be recognized.\n")
        }

        sb.append(VISUAL_END)
        var out = sb.toString()
        if (out.length > MAX_BLOCK_CHARS) {
            // Keep the cloud tail in budget by cutting its middle rather than losing the block markers.
            val overflow = out.length - MAX_BLOCK_CHARS
            val cutAt = out.lastIndexOf("Deep vision analysis:\n")
            if (cutAt > 0) {
                val head = out.substring(0, cutAt + "Deep vision analysis:\n".length)
                val tailMarker = "\n$VISUAL_END"
                val room = (MAX_BLOCK_CHARS - head.length - tailMarker.length).coerceAtLeast(200)
                val cloudBody = out.substring(cutAt + "Deep vision analysis:\n".length, out.length - tailMarker.length)
                out = head + cloudBody.take(room).trimEnd() + "…" + tailMarker
            } else if (overflow > 0) {
                out = out.substring(0, MAX_BLOCK_CHARS - VISUAL_END.length - 2).trimEnd() + "…\n" + VISUAL_END
            }
        }
        return out
    }

    private fun cleanCloud(raw: String): String {
        var t = raw.trim()
        if (t.startsWith("```")) {
            t = t.removePrefix("```").substringAfter('\n', "").trim()
            if (t.endsWith("```")) t = t.removeSuffix("```").trim()
        }
        if (t.length > MAX_CLOUD_CHARS) t = t.substring(0, MAX_CLOUD_CHARS).trimEnd() + "\n[… analysis truncated …]"
        return t
    }

    // ---- Protected block spans + prompt trimming -------------------------------------------

    data class BlockSpan(val start: Int, val end: Int, val kind: String)

    /**
     * Finds protected grounding blocks inside [content]: `[Visual analysis — … [/Visual analysis — end]`
     * and `[Attached file — … [/Attached file — end]` (a missing end marker runs to the next
     * start marker or the end of the content). Pure Kotlin, unit-tested.
     */
    fun protectedSpans(content: String): List<BlockSpan> {
        if (content.isEmpty()) return emptyList()
        val starts = ArrayList<Pair<Int, String>>()
        var from = 0
        while (from < content.length) {
            val v = content.indexOf(VISUAL_MARKER, from)
            val f = content.indexOf(FILE_MARKER, from)
            val next = when {
                v < 0 && f < 0 -> break
                v < 0 -> f
                f < 0 -> v
                else -> minOf(v, f)
            }
            val kind = if (next == v) "visual" else "file"
            starts.add(next to kind)
            from = next + 1
        }
        if (starts.isEmpty()) return emptyList()
        val spans = ArrayList<BlockSpan>()
        for ((i, pair) in starts.withIndex()) {
            val (start, kind) = pair
            val endMarker = if (kind == "visual") VISUAL_END else FILE_END
            val endIdx = content.indexOf(endMarker, start)
            val limit = if (i + 1 < starts.size) starts[i + 1].first else content.length
            val end = if (endIdx >= 0 && endIdx < limit) endIdx + endMarker.length else limit
            spans.add(BlockSpan(start, end, kind))
        }
        return spans
    }

    fun hasProtectedBlock(content: String): Boolean = protectedSpans(content).isNotEmpty()

    /**
     * Trims a user message (the last turn) to at most [room] characters while keeping the
     * protected `[Visual analysis — …]` and `[Attached file — …]` blocks intact, bounded by
     * [budget] (total kept across blocks). Non-protected text (the user's own words / quote
     * header / other text) is trimmed first; if protected blocks still do not fit, the most
     * recent blocks are kept whole up to [room] and older ones are shortened from their end
     * (their start marker and all exact on-device facts stay ahead of the cloud text).
     */
    fun trimUserContentKeepingProtected(
        content: String,
        room: Int,
        budget: Int = ATTACHMENT_GROUNDING_TOTAL
    ): String {
        if (content.length <= room) return content
        if (room <= 0) return ""
        val spans = protectedSpans(content)
        if (spans.isEmpty()) return plainHeadTail(content, room)

        val safeBudget = budget.coerceIn(0, room)
        val kept = arrayOfNulls<String>(spans.size)
        var left = safeBudget
        // Allocate from the most recent block backwards so the newest evidence always survives.
        for (i in spans.indices.reversed()) {
            if (left <= 0) break
            val raw = content.substring(spans[i].start, spans[i].end)
            kept[i] = if (raw.length <= left) raw else truncateBlock(raw, left)
            left -= kept[i]!!.length
        }
        val keptTotal = kept.sumOf { it?.length ?: 0 }
        if (keptTotal >= room) {
            // Edge: blocks alone fill the whole room — keep the newest blocks that fit, in order.
            var acc = ""
            for (i in spans.indices.reversed()) {
                val k = kept[i] ?: continue
                val candidate = if (acc.isEmpty()) k else k + "\n\n" + acc
                if (candidate.length > room) {
                    if (acc.isEmpty()) acc = k.take(room)
                    break
                }
                acc = candidate
            }
            return acc
        }
        // Gaps: [before first span] [between spans] [after last span]
        val gaps = ArrayList<String>(spans.size + 1)
        var cursor = 0
        for (sp in spans) {
            gaps.add(content.substring(cursor, sp.start))
            cursor = sp.end
        }
        gaps.add(content.substring(cursor))

        var freeRoom = room - keptTotal
        // 1) keep the user's own words (gap 0, incl. quoted reply header) first.
        val gapKept = arrayOfNulls<String>(gaps.size)
        if (gaps.isNotEmpty()) {
            val g0 = gaps[0]
            gapKept[0] = if (g0.length <= freeRoom) g0 else g0.substring(0, freeRoom.coerceAtLeast(0))
            freeRoom -= gapKept[0]!!.length
        }
        // 2) keep the tail gap (text after the last block) from the end, if room remains.
        if (gaps.size > 1 && freeRoom > 0) {
            val gl = gaps.last()
            if (gl.isNotEmpty()) {
                val take = minOf(gl.length, freeRoom)
                gapKept[gaps.size - 1] = if (take == gl.length) gl else gl.substring(gl.length - take)
                freeRoom -= take
            }
        }
        // 3) middle gaps (between blocks) — head, only if room truly remains.
        for (i in 1 until gaps.size - 1) {
            if (freeRoom <= 0) { gapKept[i] = ""; continue }
            val g = gaps[i]
            val take = minOf(g.length, freeRoom)
            gapKept[i] = if (take == g.length) g else g.substring(0, take)
            freeRoom -= take
        }
        val sb = StringBuilder()
        for (i in spans.indices) {
            gapKept[i]?.let { sb.append(it) }
            kept[i]?.let { sb.append(it) }
        }
        gapKept[gaps.size - 1]?.let { sb.append(it) }
        val res = sb.toString()
        return if (res.length <= room) res.trimEnd() else res.substring(0, room)
    }

    /** Shortens one protected block to at most [max] chars, keeping its start marker + end marker. */
    private fun truncateBlock(raw: String, max: Int): String {
        if (raw.length <= max) return raw
        if (max <= 40) return raw.substring(0, max.coerceAtLeast(0))
        val endMarker = if (raw.startsWith(VISUAL_MARKER)) VISUAL_END else FILE_END
        val bodyRoom = max - endMarker.length - 2
        if (bodyRoom <= 10) return raw.substring(0, max)
        var cut = bodyRoom
        val nl = raw.lastIndexOf('\n', bodyRoom)
        if (nl > bodyRoom * 3 / 4) cut = nl
        return raw.substring(0, cut).trimEnd() + "…\n" + endMarker
    }

    private fun plainHeadTail(content: String, room: Int): String {
        if (room <= 0) return ""
        if (room <= 60) return content.take(room)
        val head = (room * 2) / 3
        val tail = room - head - 5
        return if (tail > 20 && content.length > head + tail)
            content.substring(0, head).trimEnd() + "\n…\n" + content.substring(content.length - tail).trimStart()
        else content.take(room).trimEnd()
    }
}

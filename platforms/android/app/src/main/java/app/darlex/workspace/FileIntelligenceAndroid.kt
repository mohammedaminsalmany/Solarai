package app.darlex.workspace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Solar 3.4.0 — Android side of the deep file recognition engine ([FileIntelligence] holds the
 * pure-Kotlin formats):
 *
 *  - **PDF**: real text extraction with PDFBox-Android (compressed object streams, CID fonts,
 *    page-by-page), encrypted PDFs reported honestly; scanned / image-only pages detected per
 *    page and rendered with Android's built-in [PdfRenderer], then read with the bundled
 *    ML Kit OCR ([VisionEngine.recognizeText]) up to a sensible cap (first 8 scanned pages).
 *  - **Audio / video**: [MediaMetadataRetriever] metadata (duration, resolution, codec, bitrate,
 *    frame rate, album/artist/title tags).
 *  - Everything else delegates to [FileIntelligence.analyze].
 */
object FileIntelligenceAndroid {

    /** Hard cap on text-extracted PDF pages (keeps huge books fast). */
    const val MAX_PDF_PAGES = 120

    /** Max scanned pages rendered through PdfRenderer + ML Kit OCR. */
    const val MAX_OCR_PAGES = 8

    /** A page whose text layer has fewer non-space characters than this is treated as scanned. */
    const val MIN_TEXT_PER_PAGE = 30

    /** Long edge of a rendered PDF page bitmap before OCR (crisp small print, bounded memory). */
    const val OCR_RENDER_LONG_EDGE = 1700

    private const val TAG = "SolarFileIntel"

    @Volatile private var pdfBoxReady = false

    /**
     * Analyzes one attached file deeply. [onStatus] receives model-free capsule labels
     * ("Reading PDF…", "Scanning file…", "Reading media…"). Never throws.
     */
    fun analyze(ctx: Context, bytes: ByteArray, name: String, mime: String = "", onStatus: (String) -> Unit = {}): ExtractedDocument? {
        if (bytes.isEmpty()) return null
        val ext = DocumentExtractor.extensionOf(name)
        val lowerMime = mime.lowercase(Locale.ROOT)
        return try {
            when {
                ext == "pdf" || lowerMime.contains("pdf") || startsWithAscii(bytes, "%PDF-") -> {
                    onStatus("Reading PDF…")
                    analyzePdf(ctx, bytes, onStatus)
                }
                FileIntelligence.isMediaName(name) || lowerMime.startsWith("audio/") || lowerMime.startsWith("video/") -> {
                    onStatus("Reading media…")
                    analyzeMedia(ctx, bytes, name, lowerMime)
                }
                else -> {
                    onStatus("Scanning file…")
                    FileIntelligence.analyze(bytes, name, mime)
                }
            }
        } catch (_: Throwable) { null }
    }

    private fun startsWithAscii(b: ByteArray, s: String): Boolean {
        if (b.size < s.length) return false
        for (i in s.indices) if (b[i].toInt().toChar() != s[i]) return false
        return true
    }

    // =========================================================================================
    // PDF: PDFBox text layer + PdfRenderer OCR for scanned pages
    // =========================================================================================

    private class PdfTextResult(
        val pages: List<String>,       // per-page text (index 0 = page 1)
        val totalPages: Int,
        val encrypted: Boolean = false,
        val title: String = "",
        val author: String = "",
        val usedPdfBox: Boolean = true
    )

    private fun ensurePdfBox(ctx: Context) {
        if (!pdfBoxReady) {
            synchronized(this) {
                if (!pdfBoxReady) {
                    try { PDFBoxResourceLoader.init(ctx.applicationContext) } catch (_: Throwable) {}
                    pdfBoxReady = true
                }
            }
        }
    }

    /** Per-page text extraction via PDFBox-Android. Returns null when the library fails. */
    private fun pdfBoxPages(ctx: Context, bytes: ByteArray): PdfTextResult? {
        ensurePdfBox(ctx)
        var doc: PDDocument? = null
        return try {
            doc = PDDocument.load(bytes)
            if (doc.isEncrypted) {
                return PdfTextResult(emptyList(), 0, encrypted = true)
            }
            val total = doc.numberOfPages
            val maxPages = minOf(total, MAX_PDF_PAGES)
            val pages = ArrayList<String>(maxPages)
            val stripper = PDFTextStripper()
            stripper.sortByPosition = true
            var chars = 0
            for (p in 1..maxPages) {
                val text = try {
                    stripper.startPage = p
                    stripper.endPage = p
                    stripper.getText(doc).trim()
                } catch (_: Throwable) { "" }
                pages.add(text)
                chars += text.length
                if (chars > FileIntelligence.MAX_TEXT_CHARS) break
            }
            val info = try { doc.documentInformation } catch (_: Throwable) { null }
            PdfTextResult(
                pages = pages,
                totalPages = total,
                title = info?.title?.trim().orEmpty(),
                author = info?.author?.trim().orEmpty(),
                usedPdfBox = true
            )
        } catch (e: InvalidPasswordException) {
            PdfTextResult(emptyList(), 0, encrypted = true)
        } catch (_: Throwable) {
            null
        } finally {
            try { doc?.close() } catch (_: Throwable) {}
        }
    }

    private fun analyzePdf(ctx: Context, bytes: ByteArray, onStatus: (String) -> Unit): ExtractedDocument {
        var result = pdfBoxPages(ctx, bytes)
        var pureNote = ""
        if (result == null) {
            // PDFBox unavailable/failed → pure-Kotlin text-layer parser (single blob).
            val pure = FileIntelligence.analyzePdfPure(bytes)
            if (pure.status == "encrypted") return pure
            val s = String(bytes, Charsets.ISO_8859_1)
            val estPages = maxOf(
                Regex("/Type\\s*/Page\\b(?!s)").findAll(s).count(),
                Regex("/Count\\s+(\\d+)").findAll(s).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 0
            )
            val hasText = pure.status == "ok" && pure.text.isNotBlank()
            result = PdfTextResult(
                pages = if (hasText) listOf(pure.text) else emptyList(),
                totalPages = maxOf(estPages, if (hasText) 1 else 0),
                usedPdfBox = false
            )
            pureNote = " (pure PDF parser fallback)"
        }
        if (result.encrypted) {
            return ExtractedDocument(
                text = "[FILE STATUS: encrypted — this PDF is password-protected; its text could not be read without the password.]",
                kind = "pdf", truncated = false, label = "PDF (encrypted)",
                coverage = "0 pages (encrypted / password-protected)", status = "encrypted"
            )
        }
        val total = maxOf(result.totalPages, result.pages.size)
        if (total == 0) {
            return ExtractedDocument(
                text = "[FILE STATUS: this PDF appears to be empty or unreadable (0 pages).]",
                kind = "pdf", truncated = false, label = "PDF",
                coverage = "0 of 0 pages", status = "empty"
            )
        }
        val pageTexts = result.pages.toMutableList()
        val textPages = ArrayList<Int>()
        val scanned = ArrayList<Int>()
        for (i in pageTexts.indices) {
            val visible = pageTexts[i].count { !it.isWhitespace() }
            if (visible >= MIN_TEXT_PER_PAGE) textPages.add(i + 1) else scanned.add(i + 1)
        }
        // Pages beyond the text-extraction cap are listed honestly (not read).
        val notAttempted = if (total > pageTexts.size) (pageTexts.size + 1..total).toList() else emptyList()

        // OCR scanned / image-only pages with Android PdfRenderer + ML Kit.
        val ocrPages = ArrayList<Int>()
        val ocrTexts = HashMap<Int, String>()
        val skippedScanned = ArrayList<Int>()
        if (scanned.isNotEmpty()) {
            val candidates = scanned.filter { it <= result.pages.size || !result.usedPdfBox }
            val toOcr = candidates.take(MAX_OCR_PAGES)
            skippedScanned.addAll(candidates.drop(MAX_OCR_PAGES))
            if (toOcr.isNotEmpty()) {
                onStatus("Reading PDF…")
                val ocr = ocrPdfPages(ctx, bytes, toOcr)
                for ((pageNum, text) in ocr) {
                    if (text.isNotBlank()) { ocrPages.add(pageNum); ocrTexts[pageNum] = text }
                    else skippedScanned.add(pageNum)
                }
            }
        }
        val sb = StringBuilder()
        sb.append("[PDF document — ").append(total).append(" page").append(if (total == 1) "" else "s")
        if (result.title.isNotBlank()) sb.append(" · title \"").append(result.title.take(140)).append("\"")
        if (result.author.isNotBlank()) sb.append(" · author \"").append(result.author.take(80)).append("\"")
        sb.append("]\n")
        var chars = sb.length
        val truncatedPages = ArrayList<Int>()
        for (p in 1..minOf(total, pageTexts.size)) {
            val body = pageTexts[p - 1]
            val textLen = body.count { !it.isWhitespace() }
            val ocrBody = ocrTexts[p]
            val piece: String = when {
                textLen >= MIN_TEXT_PER_PAGE -> "[Page $p]\n$body"
                ocrBody != null -> "[Page $p — OCR of scanned page]\n$ocrBody"
                else -> "[Page $p — scanned image, no text layer" + (if (p in skippedScanned) "; OCR limit reached" else "; no text recognized") + "]"
            }
            if (chars + piece.length > FileIntelligence.MAX_TEXT_CHARS) { truncatedPages.add(p); continue }
            sb.append("\n\n").append(piece)
            chars += piece.length + 2
        }
        if (pageTexts.isEmpty() || (textPages.isEmpty() && ocrPages.isEmpty())) {
            sb.append("\n\n[FILE STATUS: scanned / image-only PDF — no text layer was found and no page could be OCR'd.]")
        }
        val coverage = FileIntelligence.pdfCoverage(total, textPages, ocrPages, skippedScanned) +
            (if (truncatedPages.isNotEmpty()) "; character cap reached at page ${truncatedPages.first()}" else "") + pureNote
        val status = when {
            textPages.isEmpty() && ocrPages.isEmpty() -> "scanned"
            textPages.size + ocrPages.size < total -> "partial"
            else -> "ok"
        }
        return ExtractedDocument(
            text = sb.toString().trim(),
            kind = "pdf",
            truncated = truncatedPages.isNotEmpty() || notAttempted.isNotEmpty(),
            label = if (status == "scanned") "PDF (scanned)" else "PDF document",
            coverage = coverage,
            status = status
        )
    }

    /** Renders [pageNumbers] (1-based) of the PDF with PdfRenderer and OCRs each with ML Kit. */
    private fun ocrPdfPages(ctx: Context, bytes: ByteArray, pageNumbers: List<Int>): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        if (pageNumbers.isEmpty()) return out
        var tmp: File? = null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            tmp = File.createTempFile("solar_pdf_", ".pdf", ctx.cacheDir)
            tmp.writeBytes(bytes)
            pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val count = renderer.pageCount
            for (p in pageNumbers) {
                val idx = p - 1
                if (idx !in 0 until count) continue
                var page: PdfRenderer.Page? = null
                var bmp: Bitmap? = null
                try {
                    page = renderer.openPage(idx)
                    val longSide = max(page.width, page.height).coerceAtLeast(1)
                    val scale = (OCR_RENDER_LONG_EDGE.toFloat() / longSide).coerceIn(0.5f, 4.0f)
                    val w = (page.width * scale).roundToInt().coerceAtLeast(1)
                    val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                    bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    page.close(); page = null
                    val text = VisionEngine.recognizeText(bmp)
                    if (text.isNotBlank()) out[p] = VisionFusion.normalizeOcr(text, 40_000)
                } catch (_: Throwable) {
                    // skip this page cleanly
                } finally {
                    try { page?.close() } catch (_: Throwable) {}
                    try { bmp?.recycle() } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {
            // PdfRenderer unavailable or corrupt PDF → leave remaining pages unread, honestly noted
        } finally {
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
            try { tmp?.delete() } catch (_: Throwable) {}
        }
        return out
    }

    // =========================================================================================
    // Audio / video metadata
    // =========================================================================================

    private fun analyzeMedia(ctx: Context, bytes: ByteArray, name: String, mime: String): ExtractedDocument {
        val ext = DocumentExtractor.extensionOf(name)
        val isVideo = FileIntelligence.isVideoName(name) || mime.startsWith("video/")
        var tmp: File? = null
        val r = MediaMetadataRetriever()
        return try {
            tmp = File.createTempFile("solar_media_", "." + ext.ifBlank { "bin" }, ctx.cacheDir)
            tmp.writeBytes(bytes)
            r.setDataSource(tmp.absolutePath)
            fun meta(key: Int): String = try { r.extractMetadata(key)?.trim().orEmpty() } catch (_: Throwable) { "" }
            val durationMs = meta(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull() ?: 0L
            val w = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toIntOrNull() ?: 0
            val h = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toIntOrNull() ?: 0
            val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toIntOrNull() ?: 0
            val bitrate = meta(MediaMetadataRetriever.METADATA_KEY_BITRATE).toLongOrNull() ?: 0L
            val mimeType = meta(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).ifBlank { mime }
            val fps = meta(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE).toDoubleOrNull()
            val title = meta(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = meta(MediaMetadataRetriever.METADATA_KEY_ARTIST).ifBlank { meta(MediaMetadataRetriever.METADATA_KEY_AUTHOR) }
            val album = meta(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val date = meta(MediaMetadataRetriever.METADATA_KEY_DATE)
            val genre = meta(MediaMetadataRetriever.METADATA_KEY_GENRE)
            val hasAudio = meta(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val hasVideo = meta(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes" || w > 0
            val label = when {
                isVideo || hasVideo -> "Video (${ext.uppercase(Locale.ROOT).ifBlank { "media" }})"
                else -> "Audio (${ext.uppercase(Locale.ROOT).ifBlank { "media" }})"
            }
            val kind = if (isVideo || hasVideo) "video" else "audio"
            val sb = StringBuilder()
            sb.append("[").append(label).append(" \"").append(name.take(80)).append("\" · ").append(VisionFusion.formatFileSize(bytes.size.toLong())).append("]\n")
            sb.append("Media info:\n")
            if (durationMs > 0) sb.append("- Duration: ").append(formatDuration(durationMs)).append(" (").append(durationMs).append(" ms)\n")
            if (w > 0 && h > 0) {
                val (dw, dh) = if (rotation == 90 || rotation == 270) h to w else w to h
                sb.append("- Resolution: ").append(dw).append("×").append(dh).append(" px")
                if (rotation != 0) sb.append(" (rotated ").append(rotation).append("°)")
                sb.append('\n')
            }
            if (fps != null && fps > 0) sb.append("- Frame rate: ").append(String.format(Locale.US, "%.2f", fps).trimEnd('0').trimEnd('.')).append(" fps\n")
            if (bitrate > 0) sb.append("- Bitrate: ").append(if (bitrate >= 1_000_000) String.format(Locale.US, "%.1f Mbps", bitrate / 1_000_000.0) else "${bitrate / 1000} kbps").append('\n')
            if (mimeType.isNotBlank()) sb.append("- Format: ").append(mimeType).append('\n')
            sb.append("- Streams: ").append(listOfNotNull(if (hasVideo) "video" else null, if (hasAudio || !hasVideo) "audio" else null).joinToString(" + ")).append('\n')
            if (title.isNotBlank()) sb.append("- Title: ").append(title).append('\n')
            if (artist.isNotBlank()) sb.append("- Artist: ").append(artist).append('\n')
            if (album.isNotBlank()) sb.append("- Album: ").append(album).append('\n')
            if (genre.isNotBlank()) sb.append("- Genre: ").append(genre).append('\n')
            if (date.isNotBlank()) sb.append("- Date: ").append(date.take(40)).append('\n')
            sb.append("(Metadata only — no audio/video frames were transcribed.)")
            ExtractedDocument(sb.toString().trim(), kind, false, label, "full media metadata", "ok")
        } catch (_: Throwable) {
            // Unreadable media: report honestly rather than dropping the attachment.
            ExtractedDocument(
                text = "[FILE STATUS: ${if (isVideo) "video" else "audio"} file — metadata could not be read (unsupported codec or corrupt file); ${VisionFusion.formatFileSize(bytes.size.toLong())}]",
                kind = if (isVideo) "video" else "audio", truncated = false,
                label = if (isVideo) "Video" else "Audio", coverage = "no metadata readable", status = "partial"
            )
        } finally {
            try { r.release() } catch (_: Throwable) {}
            try { tmp?.delete() } catch (_: Throwable) {}
        }
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }
}

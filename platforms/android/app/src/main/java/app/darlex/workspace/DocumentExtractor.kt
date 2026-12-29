package app.darlex.workspace

import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.zip.Inflater
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * v2.5.0 — real document text extraction for attached files.
 *
 * Root cause fixed here: v2.4.10 read every picked file with `FileIo.readTextLimited` (raw
 * bytes decoded as UTF-8), so DOCX/XLSX/PPTX (ZIP containers), PDF (compressed binary),
 * HTML, non-UTF-8 text and anything above 200 KB reached the AI as mojibake or were rejected
 * before they were ever sent. This pure-JVM extractor reads the real text of:
 *
 *  - plain text / code / Markdown / JSON / CSV / XML / YAML / LOG (UTF-8, UTF-16 BOM,
 *    ISO-8859-1 / Windows-1252 fallback, binary-content detection)
 *  - HTML (tags, scripts and styles stripped; block elements become line breaks)
 *  - DOCX, PPTX, XLSX (tiny ZipInputStream readers over the OOXML parts — zero dependencies)
 *  - text PDFs (minimal PDF parser: objects, FlateDecode streams, BT…ET text operators
 *    Tj/TJ/'/", ToUnicode CMaps and WinAnsi decoding) — no PDF library, keeps the APK small.
 *
 * No Android classes are used, so every path is unit-testable on the host JVM.
 */
data class ExtractedDocument(
    val text: String,
    val kind: String,
    val truncated: Boolean = false,
    // v3.4.0 — deep file-intelligence metadata (all optional so every existing caller still compiles):
    // human label ("PDF document"), honest coverage line and status
    // (ok | partial | scanned | encrypted | empty | unsupported).
    val label: String = "",
    val coverage: String = "",
    val status: String = "ok"
)

object DocumentExtractor {

    /** Raw bytes allowed per file when picking (8 MB — covers real PDFs/DOCX/books). */
    const val MAX_FILE_BYTES = 8 * 1024 * 1024

    /** Extracted characters kept per file (the rest is cut with a note). */
    const val MAX_TEXT_CHARS = 400_000

    /** Files up to this many characters are injected in full into the prompt. */
    const val SMALL_FILE_CHARS = 12_000

    /** Documents larger than SMALL_FILE_CHARS keep this many characters in chat history for RAG. */
    const val MAX_STORED_DOC_CHARS = 160_000

    private val TEXT_EXTS = setOf(
        "txt", "text", "md", "markdown", "mdx", "rst", "adoc", "json", "jsonl", "ndjson", "csv", "tsv",
        "xml", "xsd", "xsl", "svg", "yaml", "yml", "toml", "ini", "cfg", "conf", "config", "properties",
        "env", "log", "lst", "nfo", "srt", "vtt", "tex", "bib", "sql", "graphql", "gql",
        "kt", "kts", "java", "scala", "groovy", "gradle", "py", "pyw", "rb", "php", "js", "mjs", "cjs",
        "jsx", "ts", "tsx", "css", "scss", "sass", "less", "html", "htm", "xhtml", "vue", "svelte",
        "c", "h", "cc", "cpp", "cxx", "hpp", "hh", "cs", "go", "rs", "swift", "m", "mm", "dart", "lua",
        "r", "pl", "pm", "sh", "bash", "zsh", "fish", "bat", "cmd", "ps1", "awk", "sed", "makefile",
        "cmake", "dockerfile", "gitignore", "editorconfig", "lock", "asm", "s", "v", "vhd", "proto"
    )

    private val CODE_KINDS = setOf(
        "kt", "kts", "java", "py", "js", "ts", "jsx", "tsx", "json", "xml", "html", "htm", "css", "c", "cpp", "h",
        "hpp", "cs", "go", "rs", "swift", "php", "rb", "sh", "bash", "sql", "yaml", "yml", "gradle"
    )

    fun extensionOf(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        if (dot < 0 || dot == base.length - 1) return ""
        return base.substring(dot + 1).lowercase(Locale.ROOT)
    }

    /**
     * Extracts readable text from [bytes]. Returns null when the file is an unknown binary
     * format that cannot be decoded. Images should be routed to the image pipeline before
     * calling this (see [VisionTools.isImageName]).
     */
    fun extract(bytes: ByteArray, name: String, mime: String = ""): ExtractedDocument? {
        if (bytes.isEmpty()) return null
        val ext = extensionOf(name)
        val lowerMime = mime.lowercase(Locale.ROOT).trim()

        // 1) Magic-number sniffing first — picked documents often have no usable extension.
        if (startsWithAscii(bytes, "%PDF-")) return extractPdf(bytes)
        if (isZip(bytes)) {
            extractFromZip(bytes)?.let { return it }
        }

        // 2) HTML: strip markup so the model reads the page text instead of tags.
        if (ext == "html" || ext == "htm" || ext == "xhtml" || ext == "vue" || ext == "svelte" ||
            lowerMime.contains("html")
        ) {
            val raw = decodeText(bytes) ?: return null
            return ExtractedDocument(htmlToText(raw), "html")
        }

        // 3) Plain text / code / markup formats.
        val mimeIsText = lowerMime.startsWith("text/") || lowerMime.contains("json") ||
            lowerMime.contains("xml") || lowerMime.contains("yaml") || lowerMime.contains("csv") ||
            lowerMime.contains("x-sh") || lowerMime.contains("javascript")
        if (ext in TEXT_EXTS || mimeIsText) {
            val raw = decodeText(bytes) ?: return null
            if (!looksLikeText(raw)) return null
            return ExtractedDocument(cleanText(raw), if (ext in CODE_KINDS) ext else (ext.ifEmpty { "text" }))
        }

        // 4) Unknown extension: accept it only when the bytes actually decode as readable text.
        val raw = decodeText(bytes) ?: return null
        if (!looksLikeText(raw)) return null
        return ExtractedDocument(cleanText(raw), ext.ifEmpty { "text" })
    }

    // ------------------------------------------------------------------
    // Plain text decoding
    // ------------------------------------------------------------------

    /** Decodes text bytes: BOM-aware UTF-8 / UTF-16, strict UTF-8 first, then Latin-1. */
    fun decodeText(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        // UTF-8 BOM
        if (bytes.size >= 3 && (bytes[0].toInt() and 0xFF) == 0xEF && (bytes[1].toInt() and 0xFF) == 0xBB && (bytes[2].toInt() and 0xFF) == 0xBF) {
            return decodeStrict(bytes, 3, bytes.size, Charsets.UTF_8) ?: String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        // UTF-16 LE / BE BOM
        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xFE) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFE && (bytes[1].toInt() and 0xFF) == 0xFF) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        // UTF-16 without BOM: many NUL bytes alternating with ASCII.
        if (bytes.size >= 4 && looksLikeUtf16(bytes)) {
            val le = (bytes[0].toInt() and 0xFF) != 0
            return String(bytes, if (le) Charsets.UTF_16LE else Charsets.UTF_16BE)
        }
        decodeStrict(bytes, 0, bytes.size, Charsets.UTF_8)?.let { return it }
        // Binary check before Latin-1 fallback: UTF-8 failed; if it also has many NULs it is binary.
        var nul = 0
        val probe = minOf(bytes.size, 4096)
        for (i in 0 until probe) if (bytes[i].toInt() == 0) nul++
        if (nul > probe / 100) return null
        return String(bytes, Charsets.ISO_8859_1)
    }

    private fun decodeStrict(bytes: ByteArray, off: Int, len: Int, cs: java.nio.charset.Charset): String? {
        return try {
            val dec = cs.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            dec.decode(java.nio.ByteBuffer.wrap(bytes, off, len)).toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun looksLikeUtf16(b: ByteArray): Boolean {
        val n = minOf(b.size, 2048)
        var zeroEven = 0
        var zeroOdd = 0
        var i = 0
        while (i + 1 < n) {
            if (b[i].toInt() == 0) zeroEven++
            if (b[i + 1].toInt() == 0) zeroOdd++
            i += 2
        }
        val pairs = n / 2
        return pairs > 2 && ((zeroOdd > pairs / 2 && zeroEven < pairs / 10) || (zeroEven > pairs / 2 && zeroOdd < pairs / 10))
    }

    /** True when the decoded text is mostly printable characters (not binary garbage). */
    fun looksLikeText(s: String): Boolean {
        if (s.isEmpty()) return false
        val n = minOf(s.length, 4000)
        var bad = 0
        var letters = 0
        for (i in 0 until n) {
            val c = s[i]
            if (c == '\uFFFD' || (c.code < 0x20 && c != '\n' && c != '\r' && c != '\t' && c.code != 0x0C)) bad++
            if (c.isLetterOrDigit()) letters++
        }
        if (bad > n / 20) return false
        return letters >= n / 20
    }

    private fun cleanText(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '\r' -> { if (i + 1 < raw.length && raw[i + 1] == '\n') i++; sb.append('\n') }
                c == '\u0000' || c == '\u000C' -> sb.append('\n')
                c == '\t' || c == '\n' || c.code >= 0x20 -> sb.append(c)
            }
            i++
        }
        return sb.toString().trim()
    }

    // ------------------------------------------------------------------
    // HTML
    // ------------------------------------------------------------------

    fun htmlToText(html: String): String {
        var t = html
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("(?is)<noscript[^>]*>.*?</noscript>"), " ")
            .replace(Regex("(?is)<head[^>]*>.*?</head>"), " ")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|section|article|header|footer|h[1-6]|li|tr|table|ul|ol|pre|blockquote|dd|dt|hr|title)\\s*>"), "\n")
            .replace(Regex("(?i)<(td|th)[^>]*>"), "\t")
            .replace(Regex("(?i)<li[^>]*>"), "\n• ")
            .replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ")
            .replace(Regex("<[^>]+>"), " ")
        t = Tools.decodeHtmlEntities(t)
        val lines = t.lines().map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
        val out = ArrayList<String>()
        var blanks = 0
        for (l in lines) {
            if (l.isEmpty()) {
                blanks++
                if (blanks <= 1 && out.isNotEmpty()) out.add("")
            } else {
                blanks = 0
                out.add(l)
            }
        }
        return out.joinToString("\n").trim()
    }

    // ------------------------------------------------------------------
    // OOXML / ODF (ZIP containers)
    // ------------------------------------------------------------------

    private fun isZip(b: ByteArray): Boolean =
        b.size >= 4 && (b[0].toInt() and 0xFF) == 0x50 && (b[1].toInt() and 0xFF) == 0x4B &&
            ((b[2].toInt() and 0xFF) == 0x03 || (b[2].toInt() and 0xFF) == 0x05)

    private fun startsWithAscii(b: ByteArray, s: String): Boolean {
        if (b.size < s.length) return false
        for (i in s.indices) if (b[i].toInt().toChar() != s[i]) return false
        return true
    }

    /** Reads only the XML parts an OOXML/ODF document needs, then extracts their text. */
    private fun extractFromZip(bytes: ByteArray): ExtractedDocument? {
        val parts = LinkedHashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var e = zis.nextEntry
                var total = 0
                while (e != null) {
                    val nm = e.name ?: ""
                    if (!e.isDirectory && isInterestingPart(nm)) {
                        val data = readZipEntry(zis, 24 * 1024 * 1024)
                        if (data != null) {
                            parts[nm] = data
                            total += data.size
                        }
                    }
                    zis.closeEntry()
                    if (total > 64 * 1024 * 1024) break
                    e = zis.nextEntry
                }
            }
        } catch (_: Exception) {
            return null
        }
        if (parts.isEmpty()) return null

        // DOCX
        if (parts.containsKey("word/document.xml")) {
            val sb = StringBuilder()
            ooxmlText(parts["word/document.xml"]!!)?.let { sb.append(it) }
            parts.keys.filter { it.startsWith("word/header") || it.startsWith("word/footer") || it == "word/footnotes.xml" || it == "word/endnotes.xml" }
                .sorted().forEach { k -> ooxmlText(parts[k])?.takeIf { it.isNotBlank() }?.let { sb.append("\n\n").append(it) } }
            val text = cleanText(sb.toString())
            if (text.isBlank()) return null
            return cap(ExtractedDocument(text, "docx"))
        }

        // PPTX
        val slides = parts.keys.filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
            .sortedBy { Regex("(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        if (slides.isNotEmpty()) {
            val sb = StringBuilder()
            slides.forEachIndexed { i, k ->
                val t = ooxmlText(parts[k])
                if (!t.isNullOrBlank()) sb.append("\n\n[Slide ").append(i + 1).append("]\n").append(t)
            }
            val text = cleanText(sb.toString())
            if (text.isBlank()) return null
            return cap(ExtractedDocument(text, "pptx"))
        }

        // XLSX
        if (parts.containsKey("xl/sharedStrings.xml") || parts.keys.any { it.startsWith("xl/worksheets/sheet") }) {
            val text = xlsxText(parts)
            if (text.isNotBlank()) return cap(ExtractedDocument(text, "xlsx"))
        }

        // ODT
        if (parts.containsKey("content.xml")) {
            val t = odfText(parts["content.xml"]!!)
            if (!t.isNullOrBlank()) return cap(ExtractedDocument(cleanText(t), "odt"))
        }

        return null
    }

    private fun isInterestingPart(nm: String): Boolean =
        nm == "word/document.xml" || nm.startsWith("word/header") || nm.startsWith("word/footer") ||
            nm == "word/footnotes.xml" || nm == "word/endnotes.xml" ||
            (nm.startsWith("ppt/slides/slide") && nm.endsWith(".xml")) ||
            nm == "xl/sharedStrings.xml" || (nm.startsWith("xl/worksheets/sheet") && nm.endsWith(".xml")) ||
            nm == "xl/workbook.xml" || nm == "content.xml"

    private fun readZipEntry(zis: ZipInputStream, max: Int): ByteArray? {
        return try {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = zis.read(buf)
                if (n < 0) break
                total += n
                if (total > max) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        }
    }

    private fun cap(doc: ExtractedDocument): ExtractedDocument {
        if (doc.text.length <= MAX_TEXT_CHARS) return doc
        val cut = doc.text.substring(0, MAX_TEXT_CHARS).trimEnd() +
            "\n\n[… document truncated at $MAX_TEXT_CHARS characters …]"
        return doc.copy(text = cut, truncated = true)
    }

    private fun newSaxParser(): org.xml.sax.XMLReader {
        val f = SAXParserFactory.newInstance()
        f.isNamespaceAware = true
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) {}
        return f.newSAXParser().xmlReader
    }

    /** Reads OOXML text runs (`<w:t>`, `<a:t>`) with paragraph / table / line-break structure. */
    fun ooxmlText(xml: ByteArray?): String? {
        if (xml == null || xml.isEmpty()) return null
        return try {
            val h = OoxmlHandler()
            newSaxParser().let { r ->
                r.contentHandler = h
                r.parse(InputSource(ByteArrayInputStream(xml)))
            }
            h.sb.toString()
        } catch (_: Exception) {
            null
        }
    }

    private class OoxmlHandler : DefaultHandler() {
        val sb = StringBuilder()
        private var textDepth = 0
        private var rowCells = 0
        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
            val ln = local(localName, qName)
            when (ln) {
                "p" -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                "br", "cr" -> sb.append('\n')
                "tab" -> sb.append('\t')
                "tc" -> if (sb.isNotEmpty() && sb.last() != '\n' && sb.last() != '\t') sb.append('\t')
                "t" -> textDepth++
            }
        }
        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val ln = local(localName, qName)
            if (ln == "t" && textDepth > 0) textDepth--
        }
        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (textDepth > 0) sb.append(ch, start, length)
        }
    }

    private class OdfHandler : DefaultHandler() {
        val sb = StringBuilder()
        private var skip = 0
        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
            val ln = local(localName, qName)
            when (ln) {
                "p", "h" -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                "s" -> sb.append(' ')
                "tab" -> sb.append('\t')
                "line-break" -> sb.append('\n')
                "annotation", "tracked-changes" -> skip++
            }
        }
        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val ln = local(localName, qName)
            when (ln) {
                "p", "h" -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                "annotation", "tracked-changes" -> if (skip > 0) skip--
            }
        }
        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (skip == 0) sb.append(ch, start, length)
        }
    }

    fun odfText(xml: ByteArray): String? {
        return try {
            val h = OdfHandler()
            newSaxParser().let { r ->
                r.contentHandler = h
                r.parse(InputSource(ByteArrayInputStream(xml)))
            }
            h.sb.toString()
        } catch (_: Exception) { null }
    }

    private fun local(localName: String?, qName: String?): String {
        val n = localName ?: ""
        if (n.isNotEmpty()) return n.lowercase(Locale.ROOT)
        val q = qName ?: ""
        return q.substringAfter(':').lowercase(Locale.ROOT)
    }

    // ---- XLSX ----

    private fun xlsxText(parts: Map<String, ByteArray>): String {
        val shared = ArrayList<String>()
        parts["xl/sharedStrings.xml"]?.let { raw ->
            try {
                val h = SharedStringsHandler()
                newSaxParser().let { r -> r.contentHandler = h; r.parse(InputSource(ByteArrayInputStream(raw))) }
                shared.addAll(h.items)
            } catch (_: Exception) {}
        }
        val sheetNames = ArrayList<String>()
        parts["xl/workbook.xml"]?.let { raw ->
            try {
                val h = WorkbookHandler()
                newSaxParser().let { r -> r.contentHandler = h; r.parse(InputSource(ByteArrayInputStream(raw))) }
                sheetNames.addAll(h.names)
            } catch (_: Exception) {}
        }
        val sheets = parts.keys.filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sortedBy { Regex("(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        val sb = StringBuilder()
        sheets.forEachIndexed { idx, key ->
            val raw = parts[key] ?: return@forEachIndexed
            val h = SheetHandler(shared)
            try {
                newSaxParser().let { r -> r.contentHandler = h; r.parse(InputSource(ByteArrayInputStream(raw))) }
            } catch (_: Exception) {}
            val body = h.rows.joinToString("\n") { it.joinToString(" | ") }.trim()
            if (body.isNotEmpty()) {
                val title = sheetNames.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "Sheet ${idx + 1}"
                sb.append("\n\n### ").append(title).append("\n").append(body)
            }
        }
        return sb.toString().trim()
    }

    private class SharedStringsHandler : DefaultHandler() {
        val items = ArrayList<String>()
        private val cur = StringBuilder()
        private var inSi = false
        private var inT = false
        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
            when (local(localName, qName)) {
                "si" -> { inSi = true; cur.setLength(0) }
                "t" -> if (inSi) inT = true
            }
        }
        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (local(localName, qName)) {
                "si" -> { if (inSi) items.add(cur.toString()); inSi = false }
                "t" -> inT = false
            }
        }
        override fun characters(ch: CharArray, start: Int, length: Int) { if (inT) cur.append(ch, start, length) }
    }

    private class WorkbookHandler : DefaultHandler() {
        val names = ArrayList<String>()
        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
            if (local(localName, qName) == "sheet") {
                val nm = attributes?.getValue("name") ?: attributes?.getValue("local:name") ?: ""
                if (nm.isNotBlank()) names.add(nm)
            }
        }
    }

    private class SheetHandler(private val shared: List<String>) : DefaultHandler() {
        val rows = ArrayList<List<String>>()
        private var row: ArrayList<String>? = null
        private var cellType = ""
        private val valBuf = StringBuilder()
        private val inlineBuf = StringBuilder()
        private var inV = false
        private var inInlineT = false
        private var inInlineStr = false

        override fun startElement(uri: String?, localName: String?, qName: String?, attrs: Attributes?) {
            when (local(localName, qName)) {
                "row" -> row = ArrayList()
                "c" -> { cellType = attrs?.getValue("t") ?: ""; valBuf.setLength(0); inlineBuf.setLength(0) }
                "v" -> inV = true
                "is" -> inInlineStr = true
                "t" -> if (inInlineStr) inInlineT = true
            }
        }
        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (local(localName, qName)) {
                "c" -> {
                    val v = valBuf.toString().trim()
                    val value = when (cellType) {
                        "s" -> shared.getOrNull(v.toIntOrNull() ?: -1) ?: ""
                        "inlineStr" -> inlineBuf.toString()
                        "b" -> if (v == "1") "TRUE" else "FALSE"
                        else -> v
                    }
                    if (value.isNotEmpty()) row?.add(value)
                }
                "v" -> inV = false
                "t" -> if (inInlineT) inInlineT = false
                "is" -> inInlineStr = false
                "row" -> { row?.takeIf { it.isNotEmpty() }?.let { rows.add(it) }; row = null }
            }
        }
        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inV) valBuf.append(ch, start, length)
            if (inInlineT) inlineBuf.append(ch, start, length)
        }
    }

    // ------------------------------------------------------------------
    // PDF
    // ------------------------------------------------------------------

    private fun extractPdf(bytes: ByteArray): ExtractedDocument? {
        val text = PdfTextExtractor.extract(bytes) ?: return null
        val cleaned = cleanText(text)
        if (cleaned.isBlank()) return null
        return cap(ExtractedDocument(cleaned, "pdf"))
    }
}

// ======================================================================
// Minimal pure-JVM PDF text extractor (objects, FlateDecode, Tj/TJ, ToUnicode)
// ======================================================================

private object PdfTextExtractor {

    private class PdfObj(val dict: String, val stream: ByteArray?)

    private class CMap(val map: HashMap<Int, String>, val codeBytes: Int)

    fun extract(bytes: ByteArray): String? {
        val s = String(bytes, Charsets.ISO_8859_1)
        val objects = parseObjects(s, bytes)
        if (objects.isEmpty()) return null

        // ToUnicode CMaps per font object.
        val cmapByFontObj = HashMap<Int, CMap>()
        for ((num, obj) in objects) {
            val m = Regex("/ToUnicode\\s+(\\d+)\\s+\\d+\\s+R").find(obj.dict) ?: continue
            val cmapNum = m.groupValues[1].toIntOrNull() ?: continue
            val cmapObj = objects[cmapNum] ?: continue
            val text = decodeStream(cmapObj) ?: continue
            parseCMap(text)?.let { cmapByFontObj[num] = it }
        }

        // Resource font name (e.g. "F1") -> CMap, scanned from every /Font dictionary.
        val fontMaps = HashMap<String, CMap>()
        val pairRe = Regex("/([A-Za-z0-9_.+-]+)\\s+(\\d+)\\s+\\d+\\s+R")
        for ((_, obj) in objects) {
            val d = obj.dict
            // Inline: /Font << /F1 12 0 R ... >>
            Regex("/Font\\s*<<(.{0,8000}?)>>", RegexOption.DOT_MATCHES_ALL).findAll(d).forEach { fm ->
                for (p in pairRe.findAll(fm.groupValues[1])) {
                    val cm = cmapByFontObj[p.groupValues[2].toIntOrNull() ?: -1]
                    if (cm != null) fontMaps[p.groupValues[1]] = cm
                }
            }
            // Indirect: /Font 7 0 R -> object 7 dict is the font dictionary
            Regex("/Font\\s+(\\d+)\\s+\\d+\\s+R").findAll(d).forEach { fm ->
                val fontDictObj = objects[fm.groupValues[1].toIntOrNull() ?: -1] ?: return@forEach
                for (p in pairRe.findAll(fontDictObj.dict)) {
                    val cm = cmapByFontObj[p.groupValues[2].toIntOrNull() ?: -1]
                    if (cm != null) fontMaps[p.groupValues[1]] = cm
                }
            }
        }

        val out = StringBuilder()
        // Content streams: any decodable stream containing text operators.
        for ((_, obj) in objects) {
            val stream = obj.stream ?: continue
            if (!looksLikeContentDict(obj.dict)) continue
            val content = decodeStream(obj) ?: continue
            if (!content.contains("BT") || !(content.contains("Tj") || content.contains("TJ") || content.contains("'"))) continue
            val piece = ContentParser(content, fontMaps).parse()
            if (piece.isNotBlank()) {
                if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                out.append(piece)
            }
        }
        val text = finishText(out.toString())
        if (text.isBlank()) return null
        return text
    }

    private fun looksLikeContentDict(dict: String): Boolean {
        if (Regex("/Subtype\\s*/(Image|XML|Type1C|CIDFontType0C|OpenType|TrueType)").containsMatchIn(dict)) return false
        if (dict.contains("/Length1") || dict.contains("/Length2")) return false // embedded font files
        return true
    }

    // ---- Object parsing ----

    private fun parseObjects(s: String, bytes: ByteArray): HashMap<Int, PdfObj> {
        val map = HashMap<Int, PdfObj>()
        val header = Regex("(\\d+)\\s+(\\d+)\\s+obj\\b")
        var pos = 0
        var guard = 0
        while (guard++ < 20000) {
            val m = header.find(s, pos) ?: break
            val num = m.groupValues[1].toIntOrNull() ?: -1
            val bodyStart = m.range.last + 1
            val endobj = s.indexOf("endobj", bodyStart).let { if (it < 0) s.length else it }
            // Locate a standalone "stream" keyword inside the object body.
            val streamKw = findKeyword(s, "stream", bodyStart, endobj)
            if (streamKw >= 0) {
                val dict = s.substring(bodyStart, streamKw)
                var dataStart = streamKw + 6
                if (dataStart < s.length && s[dataStart] == '\r') dataStart++
                if (dataStart < s.length && s[dataStart] == '\n') dataStart++
                var dataEnd = -1
                val lenM = Regex("/Length\\s+(\\d+)(?!\\s+\\d+\\s+R)").find(dict)
                if (lenM != null) {
                    val len = lenM.groupValues[1].toIntOrNull() ?: -1
                    if (len >= 0 && dataStart + len <= bytes.size) dataEnd = dataStart + len
                }
                if (dataEnd < 0) {
                    val endstream = findKeyword(s, "endstream", dataStart, s.length)
                    dataEnd = if (endstream >= 0) endstream else endobj
                    while (dataEnd > dataStart && (s[dataEnd - 1] == '\n' || s[dataEnd - 1] == '\r')) dataEnd--
                }
                if (num >= 0 && dataEnd >= dataStart) {
                    map[num] = PdfObj(dict, bytes.copyOfRange(dataStart, minOf(dataEnd, bytes.size)))
                }
                pos = maxOf(dataStart + 1, dataEnd)
                // Skip past endobj after the stream.
                val after = s.indexOf("endobj", pos)
                pos = if (after >= 0) after + 6 else pos
            } else {
                if (num >= 0) map[num] = PdfObj(s.substring(bodyStart, endobj), null)
                pos = endobj + 6
            }
        }
        return map
    }

    private fun findKeyword(s: String, kw: String, from: Int, end: Int): Int {
        var i = from
        while (i < end) {
            val idx = s.indexOf(kw, i)
            if (idx < 0 || idx + kw.length > end + 8) return -1
            val before = if (idx == 0) ' ' else s[idx - 1]
            val after = if (idx + kw.length >= s.length) ' ' else s[idx + kw.length]
            val okBefore = !(before.isLetterOrDigit())
            val okAfter = !(after.isLetterOrDigit())
            if (okBefore && okAfter) return idx
            i = idx + kw.length
        }
        return -1
    }

    private fun decodeStream(obj: PdfObj): String? {
        val raw = obj.stream ?: return null
        val dict = obj.dict
        val filterM = Regex("/Filter\\s*(\\[[^\\]]*\\]|/[A-Za-z0-9]+)").find(dict)
        val filter = filterM?.groupValues?.get(1) ?: ""
        // Filters run in listed order (e.g. reportlab uses [ /ASCII85Decode /FlateDecode ]).
        val filters = Regex("/([A-Za-z0-9]+)").findAll(filter).map { it.groupValues[1] }.toList()
        var data: ByteArray = raw
        for (flt in filters) {
            val next: ByteArray? = when (flt) {
                "FlateDecode", "Fl" -> inflate(data)
                "ASCII85Decode", "A85" -> ascii85Decode(data)
                "ASCIIHexDecode", "AHx" -> asciiHexDecode(data)
                else -> return null // DCTDecode / JPXDecode / etc. — not text
            }
            if (next == null || next.isEmpty()) return null
            data = next
        }
        return String(data, Charsets.ISO_8859_1)
    }

    private fun ascii85Decode(input: ByteArray): ByteArray? {
        return try {
            val out = java.io.ByteArrayOutputStream()
            val group = IntArray(5)
            var count = 0
            var i = 0
            while (i < input.size) {
                val c = input[i].toInt() and 0xFF
                i++
                if (c <= 32) continue // whitespace
                if (c == '~'.code) break
                if (c == 'z'.code && count == 0) {
                    out.write(byteArrayOf(0, 0, 0, 0))
                    continue
                }
                if (c < 33 || c > 117) continue
                group[count++] = c - 33
                if (count == 5) {
                    var v = 0L
                    for (k in 0 until 5) v = v * 85 + group[k]
                    out.write((v shr 24 and 0xFF).toInt())
                    out.write((v shr 16 and 0xFF).toInt())
                    out.write((v shr 8 and 0xFF).toInt())
                    out.write((v and 0xFF).toInt())
                    count = 0
                }
            }
            if (count > 1) {
                for (k in count until 5) group[k] = 84
                var v = 0L
                for (k in 0 until 5) v = v * 85 + group[k]
                val full = byteArrayOf(
                    (v shr 24 and 0xFF).toByte(), (v shr 16 and 0xFF).toByte(),
                    (v shr 8 and 0xFF).toByte(), (v and 0xFF).toByte()
                )
                out.write(full, 0, count - 1)
            }
            out.toByteArray()
        } catch (_: Exception) { null }
    }

    private fun asciiHexDecode(input: ByteArray): ByteArray? {
        return try {
            val out = java.io.ByteArrayOutputStream()
            var hi = -1
            for (b in input) {
                val c = (b.toInt() and 0xFF).toChar()
                if (c == '>') break
                val d = when (c) {
                    in '0'..'9' -> c - '0'
                    in 'a'..'f' -> c - 'a' + 10
                    in 'A'..'F' -> c - 'A' + 10
                    else -> -1
                }
                if (d < 0) continue
                if (hi < 0) hi = d else { out.write((hi shl 4) or d); hi = -1 }
            }
            if (hi >= 0) out.write(hi shl 4)
            out.toByteArray()
        } catch (_: Exception) { null }
    }

    private fun inflate(raw: ByteArray): ByteArray? {
        return try {
            val inf = Inflater()
            val out = java.io.ByteArrayOutputStream(maxOf(1024, raw.size * 2))
            val buf = ByteArray(16 * 1024)
            inf.setInput(raw)
            var guard = 0
            while (!inf.finished() && guard++ < 100000) {
                val n = inf.inflate(buf)
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break
                } else out.write(buf, 0, n)
            }
            inf.end()
            val res = out.toByteArray()
            if (res.isEmpty()) null else res
        } catch (_: Exception) {
            try {
                // Some PDFs use raw deflate without the zlib header.
                val inf = Inflater(true)
                val out = java.io.ByteArrayOutputStream(maxOf(1024, raw.size * 2))
                val buf = ByteArray(16 * 1024)
                inf.setInput(raw)
                var guard = 0
                while (!inf.finished() && guard++ < 100000) {
                    val n = inf.inflate(buf)
                    if (n == 0) {
                        if (inf.needsInput() || inf.needsDictionary()) break
                    } else out.write(buf, 0, n)
                }
                inf.end()
                out.toByteArray().takeIf { it.isNotEmpty() }
            } catch (_: Exception) { null }
        }
    }

    // ---- ToUnicode CMap ----

    private fun parseCMap(text: String): CMap? {
        val map = HashMap<Int, String>()
        var codeBytes = 1
        val hexNum = Regex("<([0-9A-Fa-f\\s]+)>")
        Regex("(?s)beginbfchar(.*?)endbfchar").findAll(text).forEach { block ->
            val tokens = hexNum.findAll(block.groupValues[1]).map { it.groupValues[1].replace(Regex("\\s+"), "") }.toList()
            var i = 0
            while (i + 1 < tokens.size) {
                val src = tokens[i]; val dst = tokens[i + 1]
                val srcCode = src.toIntOrNull(16)
                if (srcCode != null) {
                    if (src.length > 2) codeBytes = maxOf(codeBytes, src.length / 2)
                    map[srcCode] = hexToUtf16(dst)
                }
                i += 2
            }
        }
        Regex("(?s)beginbfrange(.*?)endbfrange").findAll(text).forEach { block ->
            val body = block.groupValues[1]
            // <lo> <hi> <dst>  OR  <lo> <hi> [<d1> <d2> ...]
            val rangeRe = Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*(<[0-9A-Fa-f]+>|\\[[^\\]]*\\])")
            for (m in rangeRe.findAll(body)) {
                val lo = m.groupValues[1].toIntOrNull(16) ?: continue
                val hi = m.groupValues[2].toIntOrNull(16) ?: continue
                if (m.groupValues[1].length > 2) codeBytes = maxOf(codeBytes, m.groupValues[1].length / 2)
                val dst = m.groupValues[3].trim()
                if (hi < lo || hi - lo > 65535) continue
                if (dst.startsWith("[")) {
                    val items = hexNum.findAll(dst).map { hexToUtf16(it.groupValues[1].replace(Regex("\\s+"), "")) }.toList()
                    for (c in lo..hi) {
                        val idx = c - lo
                        if (idx < items.size) map[c] = items[idx]
                    }
                } else {
                    val dstHex = dst.trim('<', '>')
                    val base = dstHex.toLongOrNull(16) ?: continue
                    val width = dstHex.length
                    for (c in lo..hi) {
                        val v = base + (c - lo)
                        map[c] = hexToUtf16(v.toString(16).padStart(width, '0'))
                    }
                }
            }
        }
        if (map.isEmpty()) return null
        return CMap(map, codeBytes)
    }

    private fun hexToUtf16(hex: String): String {
        var h = hex
        if (h.length % 4 != 0) h = h.padStart(((h.length + 3) / 4) * 4, '0')
        val out = StringBuilder()
        var i = 0
        while (i + 3 < h.length) {
            val v = h.substring(i, i + 4).toIntOrNull(16)
            if (v != null && v != 0) out.append(v.toChar())
            i += 4
        }
        return out.toString()
    }

    // ---- Content stream tokenizer / text operators ----

    private class PdfStr(val bytes: ByteArray)
    private class PdfName(val name: String)

    private class ContentParser(private val s: String, private val fontMaps: Map<String, CMap>) {
        private val out = StringBuilder()
        private val operands = ArrayList<Any>()
        private var font: CMap? = null
        private var lastTy = Double.NaN
        private var lastTmY = Double.NaN

        fun parse(): String {
            var i = 0
            val n = s.length
            while (i < n) {
                val c = s[i]
                when {
                    c.isWhitespace() -> i++
                    c == '%' -> { while (i < n && s[i] != '\n' && s[i] != '\r') i++ }
                    c == '(' -> { val r = readLiteral(i); addOperand(PdfStr(r.first)); i = r.second }
                    c == '<' -> {
                        if (i + 1 < n && s[i + 1] == '<') { i += 2 }
                        else { val r = readHex(i); addOperand(PdfStr(r.first)); i = r.second }
                    }
                    c == '>' -> i += (if (i + 1 < n && s[i + 1] == '>') 2 else 1)
                    c == '[' -> { operands.add(ArrayList<Any>()); i++ }
                    c == ']' -> i++
                    c == '/' -> {
                        var j = i + 1
                        while (j < n && !isDelimiter(s[j]) && !s[j].isWhitespace()) j++
                        addOperand(PdfName(s.substring(i + 1, j)))
                        i = j
                    }
                    c == '{' || c == '}' -> i++
                    c.isDigit() || c == '+' || c == '-' || c == '.' -> {
                        var j = i + 1
                        while (j < n && (s[j].isDigit() || s[j] == '.' || s[j] == '+' || s[j] == '-' || s[j] == 'e' || s[j] == 'E')) j++
                        val num = s.substring(i, j).toDoubleOrNull() ?: 0.0
                        addOperand(num)
                        i = j
                    }
                    isDelimiter(c) -> i++
                    else -> {
                        var j = i
                        while (j < n && !isDelimiter(s[j]) && !s[j].isWhitespace()) j++
                        val op = s.substring(i, j)
                        handleOperator(op)
                        i = j
                    }
                }
            }
            return out.toString()
        }

        private fun addOperand(v: Any) {
            val last = operands.lastOrNull()
            if (last is ArrayList<*>) {
                @Suppress("UNCHECKED_CAST")
                (last as ArrayList<Any>).add(v)
            } else operands.add(v)
        }

        private fun isDelimiter(c: Char): Boolean =
            c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']' || c == '{' || c == '}' || c == '/' || c == '%'

        private fun readLiteral(start: Int): Pair<ByteArray, Int> {
            val buf = java.io.ByteArrayOutputStream()
            var i = start + 1
            val n = s.length
            var depth = 1
            while (i < n) {
                val c = s[i]
                if (c == '\\') {
                    i++
                    if (i >= n) break
                    val e = s[i]
                    when (e) {
                        'n' -> buf.write('\n'.code)
                        'r' -> buf.write('\r'.code)
                        't' -> buf.write('\t'.code)
                        'b' -> buf.write(8)
                        'f' -> buf.write(12)
                        '(', ')', '\\' -> buf.write(e.code)
                        '\r' -> { if (i + 1 < n && s[i + 1] == '\n') i++ }
                        '\n' -> {}
                        in '0'..'7' -> {
                            var v = 0
                            var k = 0
                            while (k < 3 && i < n && s[i] in '0'..'7') { v = v * 8 + (s[i] - '0'); i++; k++ }
                            buf.write(v and 0xFF)
                            i--
                        }
                        else -> buf.write(e.code)
                    }
                    i++
                } else if (c == '(') {
                    depth++; buf.write(c.code); i++
                } else if (c == ')') {
                    depth--
                    if (depth == 0) { i++; break }
                    buf.write(c.code); i++
                } else {
                    buf.write(c.code); i++
                }
            }
            return buf.toByteArray() to i
        }

        private fun readHex(start: Int): Pair<ByteArray, Int> {
            var i = start + 1
            val n = s.length
            val sb = StringBuilder()
            while (i < n && s[i] != '>') {
                val c = s[i]
                if (c.isLetterOrDigit()) sb.append(c)
                i++
            }
            if (i < n) i++
            if (sb.length % 2 == 1) sb.append('0')
            val bytes = ByteArray(sb.length / 2)
            for (k in bytes.indices) {
                bytes[k] = (sb.substring(k * 2, k * 2 + 2).toIntOrNull(16) ?: 0).toByte()
            }
            return bytes to i
        }

        private fun handleOperator(op: String) {
            when (op) {
                "Tf" -> {
                    val name = operands.filterIsInstance<PdfName>().lastOrNull()?.name
                    font = if (name != null) fontMaps[name] else null
                }
                "Tj" -> {
                    val str = operands.lastOrNull { it is PdfStr } as? PdfStr
                    if (str != null) out.append(decode(str.bytes))
                }
                "TJ" -> {
                    val arr = operands.lastOrNull { it is ArrayList<*> } as? ArrayList<*>
                    if (arr != null) {
                        for (item in arr) {
                            if (item is PdfStr) out.append(decode(item.bytes))
                            else if (item is Double && item < -180.0) out.append(' ')
                        }
                    }
                }
                "'" -> {
                    val str = operands.lastOrNull { it is PdfStr } as? PdfStr
                    newline()
                    if (str != null) out.append(decode(str.bytes))
                }
                "\"" -> {
                    val str = operands.lastOrNull { it is PdfStr } as? PdfStr
                    newline()
                    if (str != null) out.append(decode(str.bytes))
                }
                "Td", "TD" -> {
                    val nums = operands.filterIsInstance<Double>()
                    if (nums.size >= 2) {
                        val tx = nums[nums.size - 2]
                        val ty = nums[nums.size - 1]
                        if (Math.abs(ty) > 0.5) newline() else if (tx > 1.0) out.append(' ')
                    }
                }
                "Tm" -> {
                    val nums = operands.filterIsInstance<Double>()
                    if (nums.size >= 6) {
                        val ty = nums[nums.size - 1]
                        val tx = nums[nums.size - 2]
                        if (!lastTmY.isNaN() && Math.abs(ty - lastTmY) > 0.5) newline()
                        else if (lastTmY.isNaN() && out.isNotEmpty() && out.last() != '\n') newline()
                        else if (lastTmY == ty && tx > 1.0 && out.isNotEmpty() && out.last() != ' ' && out.last() != '\n') out.append(' ')
                        lastTmY = ty
                    }
                }
                "T*" -> newline()
                "BT" -> if (out.isNotEmpty() && out.last() != '\n') newline()
                "ET" -> if (out.isNotEmpty() && out.last() != '\n') newline()
            }
            operands.clear()
        }

        private fun newline() {
            while (out.isNotEmpty() && out.last() == ' ') out.setLength(out.length - 1)
            if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
        }

        private fun decode(b: ByteArray): String {
            val cmap = font
            if (cmap != null && cmap.map.isNotEmpty()) {
                val sb = StringBuilder()
                if (cmap.codeBytes >= 2) {
                    var i = 0
                    while (i + 1 < b.size) {
                        val code = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
                        val mapped = cmap.map[code]
                        if (mapped != null) sb.append(mapped)
                        i += 2
                    }
                    if (sb.isNotEmpty()) return sb.toString()
                } else {
                    var any = false
                    for (byte in b) {
                        val code = byte.toInt() and 0xFF
                        val mapped = cmap.map[code]
                        if (mapped != null) { sb.append(mapped); any = true } else sb.append(winAnsi(code))
                    }
                    if (any) return sb.toString()
                }
            }
            val sb = StringBuilder(b.size)
            for (byte in b) sb.append(winAnsi(byte.toInt() and 0xFF))
            return sb.toString()
        }
    }

    private val WIN_ANSI_HIGH = mapOf(
        0x80 to '€', 0x82 to '‚', 0x83 to 'ƒ', 0x84 to '„', 0x85 to '…', 0x86 to '†', 0x87 to '‡',
        0x88 to 'ˆ', 0x89 to '‰', 0x8A to 'Š', 0x8B to '‹', 0x8C to 'Œ', 0x8E to 'Ž', 0x91 to '‘',
        0x92 to '’', 0x93 to '“', 0x94 to '”', 0x95 to '•', 0x96 to '–', 0x97 to '—', 0x98 to '˜',
        0x99 to '™', 0x9A to 'š', 0x9B to '›', 0x9C to 'œ', 0x9E to 'ž', 0x9F to 'Ÿ'
    )

    private fun winAnsi(code: Int): Char {
        if (code in 0x80..0x9F) return WIN_ANSI_HIGH[code] ?: ' '
        return if (code == 0x0D || code == 0x0A) ' ' else code.toChar()
    }

    private fun finishText(raw: String): String {
        val lines = raw.split(Regex("\\r?\\n")).map { line ->
            line.replace(Regex("[ \\t]+"), " ").replace(Regex("[\\u0000-\\u0008\\u000B-\\u001F]"), "").trim()
        }
        val out = ArrayList<String>()
        var blanks = 0
        for (l in lines) {
            if (l.isEmpty()) {
                blanks++
                if (blanks <= 1 && out.isNotEmpty()) out.add("")
            } else { blanks = 0; out.add(l) }
        }
        val text = out.joinToString("\n").trim()
        if (text.length < 2) return ""
        // Reject garbage: real text is mostly letters, digits, punctuation and spaces.
        var good = 0
        var total = 0
        for (c in text) {
            if (c.isWhitespace()) continue
            total++
            if (c.isLetterOrDigit() || c.isWhitespace() || c in ".,;:!?()[]{}'\"-–—_/\\@#%&*+=<>|~^`$€£¥©®™•…’‘“”«»§°±×÷") good++
        }
        if (total == 0 || good < total * 0.8) return ""
        return text
    }
}

// ======================================================================
// Prompt assembly for attached files and photos (v2.5.0)
// ======================================================================

/**
 * Builds the hidden user-message content for attachments.
 *  - small/medium files (≤ SMALL_FILE_CHARS) are included in full with a filename header
 *  - large files are NEVER dropped: the prompt carries the filename, size, a detected
 *    outline and the beginning/tail overview, while the full text is indexed into the
 *    RAG chunks injected as "Relevant context from attached files"
 *  - attached photos carry a compact note; their secret description is added separately
 */
object AttachmentContent {

    private fun statusWords(status: String): String = when (status) {
        "encrypted" -> "encrypted / password-protected — this file could not be read without its password"
        "scanned" -> "scanned / image-only — no text layer could be read"
        "empty" -> "empty — no content found"
        "partial" -> "partially read — only part of this file could be extracted"
        "unsupported" -> "unsupported binary — this format could not be decoded"
        else -> "no readable text could be extracted"
    }

    /**
     * v3.4.0 — the attachment block header is now a protected `[Attached file — …]` block
     * (never dropped or truncated by prompt trimming) carrying honest coverage/status metadata:
     * label, coverage line and a `[FILE STATUS: …]` note whenever something could not be read.
     */
    fun fileBlock(
        name: String,
        text: String,
        label: String = "",
        coverage: String = "",
        status: String = "ok"
    ): String {
        val t = text.trimEnd()
        val meta = StringBuilder(name)
        if (label.isNotBlank()) meta.append(" · ").append(label)
        if (coverage.isNotBlank()) meta.append(" · ").append(coverage)
        if (t.isEmpty()) {
            return VisionFusion.FILE_MARKER + " " + meta + "]\n[FILE STATUS: " + statusWords(status) +
                "]\n" + VisionFusion.FILE_END
        }
        if (t.length <= DocumentExtractor.SMALL_FILE_CHARS) {
            val statusNote = if (status == "ok" || status.isBlank()) "" else "\n[FILE STATUS: " + statusWords(status) + "]"
            return VisionFusion.FILE_MARKER + " " + meta + " · " + t.length + " characters · full text]" + statusNote +
                "\n```\n" + t + "\n```\n" + VisionFusion.FILE_END
        }
        return largeFileBlock(name, t, label, coverage, status)
    }

    fun largeFileBlock(name: String, text: String, label: String = "", coverage: String = "", status: String = "ok"): String {
        val headLen = 3500
        val tailLen = 600
        val head = text.take(headLen).trimEnd()
        val tail = if (text.length > headLen + tailLen + 200) text.takeLast(tailLen).trim() else ""
        val omitted = text.length - head.length - tail.length
        val outline = detectOutline(text, 16)
        val sb = StringBuilder()
        sb.append(VisionFusion.FILE_MARKER).append(' ').append(name)
        if (label.isNotBlank()) sb.append(" · ").append(label)
        if (coverage.isNotBlank()) sb.append(" · ").append(coverage)
        sb.append(" · ").append(text.length)
            .append(" characters — large document; overview and key excerpts below, remaining passages are supplied separately as retrieved context")
            .append(']')
        if (status != "ok" && status.isNotBlank()) sb.append("\n[FILE STATUS: ").append(statusWords(status)).append(']')
        sb.append('\n')
        if (outline.isNotEmpty()) {
            sb.append("Document outline:\n")
            outline.forEach { sb.append("- ").append(it).append('\n') }
        }
        sb.append("----- begin excerpt -----\n").append(head).append('\n')
        sb.append("[… ").append(omitted.coerceAtLeast(0)).append(" more characters — indexed; relevant passages are provided separately …]\n")
        if (tail.isNotEmpty()) {
            sb.append("----- document tail -----\n").append(tail).append('\n')
        }
        sb.append("----- end of file -----\n").append(VisionFusion.FILE_END)
        return sb.toString()
    }

    /** Detects likely headings / section titles inside a document for the overview. */
    fun detectOutline(text: String, max: Int): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        val mdHeading = Regex("^#{1,6}\\s+\\S")
        val numbered = Regex("^\\d+(\\.\\d+){0,3}\\.?\\s+\\S")
        val named = Regex("^(chapter|section|part|appendix|article|unit|lesson|module|introduction|conclusion|summary|references|bibliography)\\b", RegexOption.IGNORE_CASE)
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.length !in 3..90) continue
            val isHeading = mdHeading.containsMatchIn(l) ||
                named.containsMatchIn(l) ||
                (numbered.containsMatchIn(l) && !l.endsWith(".") && l.length <= 80) ||
                (l.any { it.isLetter() } && l == l.uppercase(Locale.ROOT) && l.length in 4..90)
            if (!isHeading) continue
            val title = l.trimStart('#').trim().take(80)
            if (title.isNotEmpty() && seen.add(title.lowercase(Locale.ROOT))) {
                out.add(title)
                if (out.size >= max) break
            }
        }
        return out
    }

    fun imageNote(img: DarlexImage): String {
        val sb = StringBuilder("[Photo attached: ").append(img.name)
        if (img.width > 0 && img.height > 0) sb.append(" (").append(img.width).append("×").append(img.height).append(")")
        sb.append(". The user uploaded this image.]")
        return sb.toString()
    }

    fun buildUserContent(
        rawText: String,
        files: List<Pair<String, String>>,
        images: List<DarlexImage>,
        fileMeta: Map<String, ExtractedDocument> = emptyMap()
    ): String {
        val sb = StringBuilder()
        if (rawText.isNotEmpty()) sb.append(rawText)
        for ((name, text) in files) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            val m = fileMeta[name]
            sb.append(
                fileBlock(
                    name, text,
                    label = m?.label.orEmpty(),
                    coverage = m?.coverage.orEmpty(),
                    status = m?.status ?: "ok"
                )
            )
        }
        for (img in images) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append(imageNote(img))
        }
        return sb.toString()
    }
}

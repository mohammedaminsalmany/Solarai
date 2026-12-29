package app.darlex.workspace

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * Solar 3.4.0 — deep multi-format FILE recognition engine (pure Kotlin, ZERO Android imports,
 * fully JVM-testable). Sits on top of [DocumentExtractor] and adds real structure + statistics
 * for the formats people actually attach:
 *
 *  - PDF (pure text-layer path; the Android path adds PDFBox + PdfRenderer OCR in
 *    [FileIntelligenceAndroid]) with an honest page-coverage line
 *  - DOCX (headings, lists, tables, headers/footers/footnotes, core properties)
 *  - XLSX (sheet mapping via rels, real column positions from cell refs, header row, numeric
 *    summaries, formulas)
 *  - PPTX (title placeholder, body bullets, speaker notes)
 *  - ODT / EPUB / RTF / HTML / XML / SVG
 *  - CSV / TSV (delimiter detection, inferred column types, min/max/avg, nulls, top values)
 *  - JSON / JSONL / YAML / TOML / INI / properties (structure outline)
 *  - LOG (level counts, timestamps, error/exception extraction)
 *  - ZIP / JAR / APK (central-directory listing, manifest / APK summary, text previews)
 *  - Source code 30+ languages (imports, classes, functions, TODOs + numbered source)
 */
object FileIntelligence {

    const val MAX_TEXT_CHARS = DocumentExtractor.MAX_TEXT_CHARS

    private val CODE_EXTS = setOf(
        "kt", "kts", "java", "scala", "groovy", "gradle", "py", "pyw", "rb", "php", "js", "mjs", "cjs",
        "jsx", "ts", "tsx", "css", "scss", "sass", "less", "vue", "svelte", "c", "h", "cc", "cpp", "cxx",
        "hpp", "hh", "cs", "go", "rs", "swift", "m", "mm", "dart", "lua", "r", "pl", "pm", "sh", "bash",
        "zsh", "fish", "bat", "cmd", "ps1", "awk", "sed", "asm", "s", "proto", "sql", "graphql", "gql",
        "tex", "makefile", "cmake", "dockerfile"
    )

    private val ARCHIVE_TEXT_EXTS = setOf(
        "txt", "md", "markdown", "json", "jsonl", "xml", "yml", "yaml", "toml", "ini", "properties", "csv", "tsv",
        "log", "kt", "java", "py", "js", "ts", "html", "htm", "css", "gradle", "mf", "cfg", "conf", "sh"
    )

    private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "wav", "ogg", "oga", "flac", "opus", "amr", "wma", "mid", "midi")
    private val VIDEO_EXTS = setOf("mp4", "m4v", "mkv", "webm", "mov", "3gp", "avi", "flv", "ts", "mts", "wmv")

    fun isAudioName(name: String): Boolean = DocumentExtractor.extensionOf(name) in AUDIO_EXTS
    fun isVideoName(name: String): Boolean = DocumentExtractor.extensionOf(name) in VIDEO_EXTS
    fun isMediaName(name: String): Boolean = isAudioName(name) || isVideoName(name)

    // -----------------------------------------------------------------------------------------
    // Master dispatcher (pure Kotlin formats)
    // -----------------------------------------------------------------------------------------

    /**
     * Rich analysis of [bytes] for the formats this pure engine understands. Returns null for
     * unknown binary data or audio/video (the Android layer handles media metadata and scanned
     * PDFs through OCR). Never throws.
     */
    fun analyze(bytes: ByteArray, name: String, mime: String = ""): ExtractedDocument? {
        if (bytes.isEmpty()) return null
        val ext = DocumentExtractor.extensionOf(name)
        val lowerMime = mime.lowercase(Locale.ROOT).trim()
        return try {
            when {
                startsWithAscii(bytes, "%PDF-") -> analyzePdfPure(bytes)
                isZip(bytes) -> analyzeZipContainer(bytes, name, ext, lowerMime) ?: DocumentExtractor.extract(bytes, name, mime)
                ext == "rtf" || startsWithAscii(bytes, "{\\rtf") -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    val t = clean(rtfToText(raw))
                    if (t.isBlank()) null else doc(t, "rtf", "Rich Text (RTF)")
                }
                ext == "svg" -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    if (!raw.contains("<svg", ignoreCase = true)) null else doc(svgAnalyze(raw), "svg", "SVG vector image")
                }
                ext == "xml" || ext == "xsd" || ext == "xsl" || lowerMime.contains("xml") -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    if (!looksLikeXml(raw)) null else doc(xmlAnalyze(raw), "xml", "XML document")
                }
                ext == "csv" || ext == "tsv" -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    if (!DocumentExtractor.looksLikeText(raw)) return null
                    val delim = if (ext == "tsv") '\t' else null
                    doc(csvReport(raw, delim), ext, if (ext == "tsv") "TSV table" else "CSV table")
                }
                ext == "json" || ext == "jsonl" || ext == "ndjson" || lowerMime.contains("json") -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    if (!DocumentExtractor.looksLikeText(raw)) return null
                    doc(jsonReport(raw, ext), ext, if (ext == "json") "JSON data" else "JSON Lines data")
                }
                ext == "yaml" || ext == "yml" -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    doc(yamlReport(raw), ext, "YAML config")
                }
                ext == "toml" || ext == "ini" || ext == "cfg" || ext == "conf" || ext == "config" ||
                    ext == "properties" || ext == "env" || ext == "editorconfig" -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    doc(configReport(raw, ext), ext, "Config (${ext.uppercase(Locale.ROOT)})")
                }
                ext == "log" || ext == "lst" || ext == "nfo" -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    if (!DocumentExtractor.looksLikeText(raw)) return null
                    doc(logReport(raw), "log", "Log file")
                }
                ext == "html" || ext == "htm" || ext == "xhtml" || lowerMime.contains("html") -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    doc(htmlAnalyze(raw), "html", "HTML page")
                }
                ext in CODE_EXTS -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    if (!DocumentExtractor.looksLikeText(raw)) return null
                    doc(codeReport(raw, ext), ext, "Source code (${ext.uppercase(Locale.ROOT)})")
                }
                ext in setOf("md", "markdown", "mdx", "rst", "adoc") -> {
                    val raw = DocumentExtractor.decodeText(bytes) ?: return null
                    if (!DocumentExtractor.looksLikeText(raw)) return null
                    doc(markdownReport(raw), ext, "Markdown document")
                }
                else -> {
                    val base = DocumentExtractor.extract(bytes, name, mime)
                    base?.copy(label = base.label.ifBlank { labelForKind(base.kind) })
                }
            }
        } catch (_: Throwable) { null }
    }

    fun labelForKind(kind: String): String = when (kind.lowercase(Locale.ROOT)) {
        "pdf" -> "PDF document"
        "docx" -> "Word document (DOCX)"
        "xlsx" -> "Excel workbook (XLSX)"
        "pptx" -> "PowerPoint slides (PPTX)"
        "odt" -> "OpenDocument text (ODT)"
        "epub" -> "EPUB book"
        "rtf" -> "Rich Text (RTF)"
        "html" -> "HTML page"
        "svg" -> "SVG vector image"
        "xml" -> "XML document"
        "csv" -> "CSV table"
        "tsv" -> "TSV table"
        "json", "jsonl" -> "JSON data"
        "yaml", "yml" -> "YAML config"
        "toml", "ini", "cfg", "conf", "properties" -> "Config file"
        "log" -> "Log file"
        "txt", "text", "md", "markdown" -> "Text document"
        "zip" -> "ZIP archive"
        "jar" -> "JAR archive"
        "apk" -> "Android app package (APK)"
        else -> if (kind.isBlank()) "" else kind.uppercase(Locale.ROOT)
    }

    private fun doc(text: String, kind: String, label: String, coverage: String = "", status: String = "ok"): ExtractedDocument {
        var t = text.trim()
        var truncated = false
        if (t.length > MAX_TEXT_CHARS) {
            t = t.substring(0, MAX_TEXT_CHARS).trimEnd() + "\n\n[… document truncated at $MAX_TEXT_CHARS characters …]"
            truncated = true
        }
        return ExtractedDocument(t, kind, truncated, label, coverage, status)
    }

    private fun startsWithAscii(b: ByteArray, s: String): Boolean {
        if (b.size < s.length) return false
        for (i in s.indices) if (b[i].toInt().toChar() != s[i]) return false
        return true
    }

    private fun isZip(b: ByteArray): Boolean =
        b.size >= 4 && (b[0].toInt() and 0xFF) == 0x50 && (b[1].toInt() and 0xFF) == 0x4B &&
            ((b[2].toInt() and 0xFF) == 0x03 || (b[2].toInt() and 0xFF) == 0x05)

    private fun clean(raw: String): String {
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

    // -----------------------------------------------------------------------------------------
    // ZIP containers: OOXML / ODF / EPUB / archives
    // -----------------------------------------------------------------------------------------

    private fun readZipParts(bytes: ByteArray, maxPartBytes: Int = 24 * 1024 * 1024, interesting: (String) -> Boolean): LinkedHashMap<String, ByteArray> {
        val parts = LinkedHashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var e = zis.nextEntry
                var total = 0
                while (e != null) {
                    val nm = e.name ?: ""
                    if (!e.isDirectory && interesting(nm)) {
                        val data = readZipEntry(zis, maxPartBytes)
                        if (data != null) { parts[nm] = data; total += data.size }
                    }
                    zis.closeEntry()
                    if (total > 90 * 1024 * 1024) break
                    e = zis.nextEntry
                }
            }
        } catch (_: Throwable) {}
        return parts
    }

    private fun readZipEntry(zis: ZipInputStream, max: Int): ByteArray? {
        return try {
            val out = ByteArrayOutputStream()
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
        } catch (_: Throwable) { null }
    }

    private fun analyzeZipContainer(bytes: ByteArray, name: String, ext: String, mime: String): ExtractedDocument? {
        // Peek part names first (cheap listing via central directory).
        val listing = listZipEntries(bytes, 5000)
        val names = listing?.map { it.name } ?: probeZipNames(bytes)
        if (names.isEmpty()) return null
        return when {
            names.any { it == "word/document.xml" } -> docxDeep(bytes, names)
            names.any { it == "ppt/presentation.xml" || it.startsWith("ppt/slides/slide") } -> pptxDeep(bytes, names)
            names.any { it.startsWith("xl/workbook.xml") || it.startsWith("xl/worksheets/sheet") } -> xlsxDeep(bytes, names)
            names.any { it == "META-INF/container.xml" } && (names.any { it.endsWith(".opf") } || ext == "epub" || mime.contains("epub")) -> epubDeep(bytes, names)
            names.any { it == "content.xml" } && names.any { it == "mimetype" || it.startsWith("Pictures/") || it.startsWith("styles.xml") || it == "meta.xml" } -> odtDeep(bytes, names)
            ext == "zip" || ext == "jar" || ext == "apk" || ext == "war" || ext == "aar" || ext == "xpi" ||
                names.any { it.startsWith("META-INF/") } || names.any { it.endsWith(".dex") } ->
                archiveDeep(bytes, name, ext, listing, names)
            else -> null
        }
    }

    private fun probeZipNames(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var e = zis.nextEntry
                var guard = 0
                while (e != null && guard++ < 400) {
                    e.name?.let { out.add(it) }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }
        } catch (_: Throwable) {}
        return out
    }

    // ---- DOCX deep -------------------------------------------------------------------------

    private fun docxDeep(bytes: ByteArray, names: List<String>): ExtractedDocument? {
        val parts = readZipParts(bytes) { nm ->
            nm == "word/document.xml" || nm == "docProps/core.xml" || nm == "docProps/app.xml" ||
                nm.startsWith("word/header") || nm.startsWith("word/footer") ||
                nm == "word/footnotes.xml" || nm == "word/endnotes.xml"
        }
        val mainXml = parts["word/document.xml"] ?: return null
        val h = DocxHandler()
        try { parseSax(mainXml, h) } catch (_: Throwable) {}
        val sb = StringBuilder()
        val meta = coreProps(parts["docProps/core.xml"])
        val app = appProps(parts["docProps/app.xml"])
        val metaLine = ArrayList<String>()
        meta["title"]?.takeIf { it.isNotBlank() }?.let { metaLine.add("title \"${it.take(120)}\"") }
        meta["creator"]?.takeIf { it.isNotBlank() }?.let { metaLine.add("author \"${it.take(60)}\"") }
        meta["created"]?.takeIf { it.isNotBlank() }?.let { metaLine.add("created ${it.take(10)}") }
        app["pages"]?.let { metaLine.add("$it pages") }
        app["words"]?.let { metaLine.add("$it words") }
        sb.append("[Word document (DOCX) — ").append(h.paragraphs).append(" paragraphs, ").append(h.tables).append(" table")
            .append(if (h.tables == 1) "" else "s")
        if (metaLine.isNotEmpty()) sb.append(" · ").append(metaLine.joinToString(" · "))
        sb.append("]\n")
        sb.append(clean(h.sb.toString()))
        val extras = StringBuilder()
        parts.keys.filter { it.startsWith("word/header") || it.startsWith("word/footer") || it == "word/footnotes.xml" || it == "word/endnotes.xml" }
            .sorted().forEach { k ->
                val t = DocumentExtractor.ooxmlText(parts[k])?.trim().orEmpty()
                if (t.isNotBlank()) {
                    val tag = when {
                        k.contains("header") -> "Header"
                        k.contains("footer") -> "Footer"
                        k.contains("footnote") -> "Footnotes"
                        else -> "Endnotes"
                    }
                    extras.append("\n\n[").append(tag).append("]\n").append(t)
                }
            }
        if (extras.isNotEmpty()) sb.append(extras)
        val text = clean(sb.toString())
        if (text.isBlank()) return null
        return doc(text, "docx", "Word document (DOCX)")
    }

    private class DocxHandler : DefaultHandler() {
        val sb = StringBuilder()
        var paragraphs = 0
        var tables = 0
        private var inText = false
        private var inDel = 0
        private var cellDepth = 0
        private val cellBuf = StringBuilder()
        private var inCell = false
        private var rowCells = ArrayList<String>()
        private var pStyle = ""
        private var pList = false
        private var inPPr = false
        private var cellIsEmpty: Boolean = true

        override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes?) {
            when (local(localName, qName)) {
                "p" -> { pStyle = ""; pList = false; inPPr = false; if (inCell) { if (cellBuf.isNotEmpty() && cellBuf.last() != ' ') cellBuf.append(' ') } else if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n') }
                "ppr" -> inPPr = true
                "pstyle" -> if (inPPr) pStyle = a?.getValue("val") ?: a?.getValue("w:val") ?: "" else pStyle = pStyle
                "numpr" -> if (inPPr) pList = true
                "t" -> { inText = true; cellIsEmpty = false }
                "deltext" -> inDel++
                "tab" -> appendText("\t")
                "br", "cr" -> appendText("\n")
                "tbl" -> { tables++; if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n') }
                "tr" -> rowCells = ArrayList()
                "tc" -> { inCell = true; cellDepth++; cellBuf.setLength(0); cellIsEmpty = true }
                "instrtext" -> inDel++
            }
        }

        private fun appendText(s: String) {
            if (inCell) cellBuf.append(s) else sb.append(s)
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (local(localName, qName)) {
                "p" -> {
                    if (inCell) { cellBuf.append(' ') } else {
                        paragraphs++
                        val style = pStyle.lowercase(Locale.ROOT)
                        val prefix = when {
                            style.startsWith("heading") || style.startsWith("título") || style.startsWith("title") -> {
                                val lvl = Regex("(\\d+)").find(style)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                                when {
                                    style == "title" -> "# "
                                    lvl <= 1 -> "## "
                                    lvl == 2 -> "### "
                                    else -> "#### "
                                }
                            }
                            pList -> "• "
                            else -> ""
                        }
                        if (prefix.isNotEmpty()) {
                            // insert prefix at start of the current paragraph line
                            val nl = sb.lastIndexOf('\n')
                            sb.insert(nl + 1, prefix)
                        }
                        if (sb.isEmpty() || sb.last() != '\n') sb.append('\n')
                    }
                }
                "ppr" -> inPPr = false
                "t" -> inText = false
                "deltext", "instrtext" -> if (inDel > 0) inDel--
                "tc" -> {
                    cellDepth--
                    if (cellDepth <= 0) {
                        inCell = false
                        rowCells.add(cellBuf.toString().replace(Regex("\\s+"), " ").trim())
                        cellBuf.setLength(0)
                    }
                }
                "tr" -> {
                    if (rowCells.any { it.isNotEmpty() }) sb.append("| ").append(rowCells.joinToString(" | ")).append(" |")
                    if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                    rowCells = ArrayList()
                }
                "tbl" -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inText && inDel == 0) appendText(String(ch, start, length))
        }
    }

    private fun parseSax(xml: ByteArray, handler: DefaultHandler) {
        val f = SAXParserFactory.newInstance()
        f.isNamespaceAware = true
        try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Throwable) {}
        val r = f.newSAXParser().xmlReader
        r.contentHandler = handler
        r.parse(InputSource(ByteArrayInputStream(xml)))
    }

    private fun local(localName: String?, qName: String?): String {
        val n = localName ?: ""
        if (n.isNotEmpty()) return n.lowercase(Locale.ROOT)
        return (qName ?: "").substringAfter(':').lowercase(Locale.ROOT)
    }

    /** Simple `<tag>text</tag>` metadata map for OOXML property parts. */
    private fun simpleTags(xml: ByteArray?): HashMap<String, String> {
        val map = HashMap<String, String>()
        if (xml == null) return map
        val h = object : DefaultHandler() {
            var key = ""
            val buf = StringBuilder()
            override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes?) {
                key = local(localName, qName); buf.setLength(0)
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { buf.append(ch, start, length) }
            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val k = local(localName, qName)
                val v = buf.toString().trim()
                if (v.isNotEmpty() && k == key) map[k] = v
            }
        }
        try { parseSax(xml, h) } catch (_: Throwable) {}
        return map
    }

    private fun coreProps(xml: ByteArray?): HashMap<String, String> = simpleTags(xml)

    private fun appProps(xml: ByteArray?): HashMap<String, String> = simpleTags(xml)

    // ---- PPTX deep -------------------------------------------------------------------------

    private fun pptxDeep(bytes: ByteArray, names: List<String>): ExtractedDocument? {
        val slideNums = names.filter { Regex("^ppt/slides/slide\\d+\\.xml$").matches(it) }
            .mapNotNull { Regex("(\\d+)").find(it.substringAfterLast('/'))?.groupValues?.get(1)?.toIntOrNull() }
            .sorted()
        if (slideNums.isEmpty()) return null
        val parts = readZipParts(bytes) { nm ->
            nm.startsWith("ppt/slides/slide") || nm.startsWith("ppt/slides/_rels/slide") ||
                nm.startsWith("ppt/notesSlides/") || nm.startsWith("ppt/notesSlides/_rels/") ||
                nm == "docProps/core.xml"
        }
        val meta = coreProps(parts["docProps/core.xml"])
        val sb = StringBuilder()
        sb.append("[PowerPoint presentation (PPTX) — ").append(slideNums.size).append(" slide")
            .append(if (slideNums.size == 1) "" else "s")
        meta["title"]?.takeIf { it.isNotBlank() }?.let { sb.append(" · title \"").append(it.take(120)).append("\"") }
        meta["creator"]?.takeIf { it.isNotBlank() }?.let { sb.append(" · author \"").append(it.take(60)).append("\"") }
        sb.append("]\n")
        for ((i, n) in slideNums.withIndex()) {
            sb.append("\n[Slide ").append(n).append("]\n")
            val slideXml = parts["ppt/slides/slide$n.xml"]
            if (slideXml != null) {
                val s = slideText(slideXml)
                if (s.title.isNotBlank()) sb.append("Title: ").append(s.title).append('\n')
                for (line in s.lines) if (line.isNotBlank()) sb.append("• ").append(line).append('\n')
            }
            // Speaker notes: slideN.xml.rels → notesSlideM.xml
            val relsXml = parts["ppt/slides/_rels/slide$n.xml.rels"]?.let { DocumentExtractor.decodeText(it) }
            val notesTarget = relsXml?.let { Regex("Target=\"\\.\\./notesSlides/(notesSlide\\d+\\.xml)\"").find(it)?.groupValues?.get(1) }
            if (notesTarget != null) {
                val notesXml = parts["ppt/notesSlides/$notesTarget"]
                if (notesXml != null) {
                    val nt = DocumentExtractor.ooxmlText(notesXml)?.lines()?.map { it.trim() }.orEmpty()
                        .filter { it.isNotBlank() && it.toIntOrNull() == null }
                    if (nt.isNotEmpty()) sb.append("Notes: ").append(nt.joinToString(" ")).append('\n')
                }
            }
        }
        val text = clean(sb.toString())
        if (text.isBlank()) return null
        return doc(text, "pptx", "PowerPoint slides (PPTX)")
    }

    private data class SlideText(val title: String, val lines: List<String>)

    private fun slideText(xml: ByteArray): SlideText {
        val h = object : DefaultHandler() {
            var title = ""
            val lines = ArrayList<String>()
            val curved = StringBuilder()
            var inSp = false
            var isTitlePh = false
            var inText = false
            var inParagraph = false
            var pBuf = StringBuilder()
            var shapeHasTitle = false
            override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes?) {
                when (local(localName, qName)) {
                    "sp" -> { inSp = true; isTitlePh = false; shapeHasTitle = false; pBuf = StringBuilder() }
                    "ph" -> if (inSp) {
                        val type = a?.getValue("type") ?: "body"
                        if (type == "title" || type == "ctrTitle") { isTitlePh = true; shapeHasTitle = true }
                    }
                    "t" -> inText = true
                    "p" -> { inParagraph = true; pBuf = StringBuilder() }
                    "br" -> if (inParagraph) pBuf.append('\n')
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (inText) pBuf.append(ch, start, length) }
            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (local(localName, qName)) {
                    "t" -> inText = false
                    "p" -> {
                        inParagraph = false
                        val t = pBuf.toString().trim()
                        if (t.isNotEmpty()) {
                            if (isTitlePh) title = if (title.isEmpty()) t else "$title $t"
                            else lines.add(t)
                        }
                        pBuf = StringBuilder()
                    }
                    "sp" -> inSp = false
                }
            }
        }
        try { parseSax(xml, h) } catch (_: Throwable) {}
        return SlideText(h.title, h.lines)
    }

    // ---- XLSX deep -------------------------------------------------------------------------

    private fun xlsxDeep(bytes: ByteArray, names: List<String>): ExtractedDocument? {
        val parts = readZipParts(bytes) { nm ->
            nm == "xl/workbook.xml" || nm == "xl/_rels/workbook.xml.rels" || nm == "xl/sharedStrings.xml" ||
                nm.startsWith("xl/worksheets/sheet") || nm == "docProps/core.xml"
        }
        val shared = ArrayList<String>()
        parts["xl/sharedStrings.xml"]?.let { raw ->
            val ss = SharedStrings()
            try { parseSax(raw, ss) } catch (_: Throwable) {}
            shared.addAll(ss.items)
            if (shared.isEmpty()) {
                val xml = DocumentExtractor.decodeText(raw) ?: ""
                Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach { m ->
                    val texts = Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(m.groupValues[1])
                        .map { Tools.decodeHtmlEntities(it.groupValues[1]) }.joinToString("")
                    shared.add(texts)
                }
            }
        }
        // Rel mapping: sheet name → worksheet file
        val rels = HashMap<String, String>()
        DocumentExtractor.decodeText(parts["xl/_rels/workbook.xml.rels"] ?: ByteArray(0))?.let { xml ->
            Regex("<Relationship[^>]*Id=\"([^\"]+)\"[^>]*Target=\"([^\"]+)\"").findAll(xml).forEach { m ->
                rels[m.groupValues[1]] = m.groupValues[2].trimStart('/')
            }
            Regex("<Relationship[^>]*Target=\"([^\"]+)\"[^>]*Id=\"([^\"]+)\"").findAll(xml).forEach { m ->
                rels[m.groupValues[2]] = m.groupValues[1].trimStart('/')
            }
        }
        val sheets = ArrayList<Pair<String, String>>() // name → part path
        DocumentExtractor.decodeText(parts["xl/workbook.xml"] ?: ByteArray(0))?.let { xml ->
            Regex("<sheet\\b[^>]*>").findAll(xml).forEach { m ->
                val tag = m.value
                val nm = Regex("name=\"([^\"]*)\"").find(tag)?.groupValues?.get(1) ?: "Sheet"
                val rid = Regex("r:id=\"([^\"]*)\"").find(tag)?.groupValues?.get(1)
                    ?: Regex("id=\"([^\"]*)\"").find(tag)?.groupValues?.get(1) ?: ""
                val target = rels[rid]?.let { if (it.startsWith("xl/")) it else "xl/$it" }
                if (target != null && parts.containsKey(target)) sheets.add(Tools.decodeHtmlEntities(nm) to target)
            }
        }
        if (sheets.isEmpty()) {
            names.filter { Regex("^xl/worksheets/sheet\\d+\\.xml$").matches(it) }
                .sortedBy { Regex("(\\d+)").find(it.substringAfterLast('/'))?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
                .forEachIndexed { i, p -> sheets.add("Sheet ${i + 1}" to p) }
        }
        if (sheets.isEmpty()) return null
        val sb = StringBuilder()
        sb.append("[Excel workbook (XLSX) — ").append(sheets.size).append(" sheet")
            .append(if (sheets.size == 1) "" else "s").append(": ")
            .append(sheets.joinToString(", ") { it.first }).append("]\n")
        var totalRows = 0
        for ((sheetName, path) in sheets) {
            val raw = parts[path] ?: continue
            val sh = SheetGrid()
            sh.sharedRef = shared
            try { parseSax(raw, sh) } catch (_: Throwable) {}
            totalRows += sh.rows.size
            sb.append("\n### ").append(sheetName).append(" — ").append(sh.rows.size).append(" rows × ").append(sh.maxCols).append(" cols")
            if (sh.formulas > 0) sb.append(", ").append(sh.formulas).append(" formula").append(if (sh.formulas == 1) "" else "s")
            sb.append('\n')
            val grid = sh.rows.map { row -> (0 until sh.maxCols).map { c -> row.getOrElse(c) { "" } } }
            if (grid.isEmpty()) continue
            val header = grid.first()
            // numeric summaries per column (first 16 cols)
            val summaries = ArrayList<String>()
            for (c in 0 until minOf(sh.maxCols, 16)) {
                val nums = ArrayList<Double>()
                var nonEmpty = 0
                for (r in 1 until grid.size) {
                    val v = grid[r][c].trim()
                    if (v.isEmpty()) continue
                    nonEmpty++
                    v.replace(",", "").toDoubleOrNull()?.let { nums.add(it) }
                }
                if (nums.size >= maxOf(2, nonEmpty * 2 / 3) && nonEmpty > 0) {
                    val name = header.getOrElse(c) { "" }.ifBlank { colName(c) }
                    summaries.add("$name: min ${fmtNum(nums.minOrNull()!!)}, max ${fmtNum(nums.maxOrNull()!!)}, avg ${fmtNum(nums.average())} (n=${nums.size})")
                }
            }
            if (summaries.isNotEmpty()) sb.append("Numeric summary: ").append(summaries.joinToString("; ")).append('\n')
            val showRows = if (grid.size <= 120) grid.size else 80
            sb.append("Rows:\n")
            for (r in 0 until showRows) sb.append("R").append(sh.rowNumbers.getOrElse(r) { r + 1 }).append(": ").append(grid[r].joinToString(" | ").trimEnd(' ', '|')).append('\n')
            if (grid.size > showRows) sb.append("[… ").append(grid.size - showRows).append(" more rows not shown …]\n")
        }
        val text = clean(sb.toString())
        if (text.isBlank()) return null
        return doc(text, "xlsx", "Excel workbook (XLSX)", coverage = "$totalRows rows total")
    }

    private class SharedStrings : DefaultHandler() {
        val items = ArrayList<String>()
        private val cur = StringBuilder()
        private var inSi = false
        private var inT = false
        override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes?) {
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

    private class SheetGrid : DefaultHandler() {
        val rows = ArrayList<LinkedHashMap<Int, String>>()
        val rowNumbers = ArrayList<Int>()
        var maxCols = 0
        var formulas = 0
        private var row = LinkedHashMap<Int, String>()
        private var rowNum = 0
        private var cellCol = -1
        private var cellType = ""
        private val vBuf = StringBuilder()
        private val tBuf = StringBuilder()
        private var inV = false
        private var inT = false
        private var inF = false
        private var hasFormula = false

        override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes?) {
            when (local(localName, qName)) {
                "row" -> { row = LinkedHashMap(); rowNum = a?.getValue("r")?.toIntOrNull() ?: (rows.size + 1); cellCol = -1 }
                "c" -> {
                    val ref = a?.getValue("r") ?: ""
                    cellCol = colIndex(ref)
                    cellType = a?.getValue("t") ?: ""
                    vBuf.setLength(0); tBuf.setLength(0); hasFormula = false
                }
                "v" -> inV = true
                "t" -> inT = true
                "f" -> inF = true
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (local(localName, qName)) {
                "v" -> inV = false
                "t" -> inT = false
                "f" -> inF = false
                "c" -> {
                    val v = vBuf.toString().trim()
                    val value = when (cellType) {
                        "s" -> sharedRef?.getOrNull(v.toIntOrNull() ?: -1) ?: ""
                        "inlineStr", "str" -> tBuf.toString()
                        "b" -> if (v == "1") "TRUE" else "FALSE"
                        else -> v
                    }
                    if (cellCol >= 0 && (value.isNotEmpty() || hasFormula)) {
                        val cellVal = if (hasFormula && value.isEmpty()) "=formula" else value
                        row[cellCol] = cellVal + if (hasFormula && value.isNotEmpty()) " (=formula)" else ""
                        if (cellCol + 1 > maxCols) maxCols = cellCol + 1
                    }
                    if (hasFormula) formulas++
                }
                "row" -> { if (row.isNotEmpty()) { rows.add(row); rowNumbers.add(rowNum) } }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inV) vBuf.append(ch, start, length)
            if (inT) tBuf.append(ch, start, length)
            if (inF) { hasFormula = true }
        }

        var sharedRef: List<String>? = null

        private fun colIndex(ref: String): Int {
            var n = 0
            var any = false
            for (c in ref) {
                if (c.isLetter()) { n = n * 26 + (c.uppercaseChar() - 'A' + 1); any = true } else break
            }
            return if (any) n - 1 else -1
        }
    }

    private fun colName(idx: Int): String {
        var n = idx + 1
        val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, ('A' + r)); n = (n - 1) / 26 }
        return sb.toString()
    }

    private fun fmtNum(d: Double): String {
        if (Math.abs(d - Math.round(d)) < 1e-9 && Math.abs(d) < 1e15) return Math.round(d).toString()
        return String.format(Locale.US, "%.2f", d).trimEnd('0').trimEnd('.')
    }

    // ---- ODT deep --------------------------------------------------------------------------

    private fun odtDeep(bytes: ByteArray, names: List<String>): ExtractedDocument? {
        val parts = readZipParts(bytes) { it == "content.xml" || it == "meta.xml" }
        val content = parts["content.xml"] ?: return null
        val h = OdtHandler()
        try { parseSax(content, h) } catch (_: Throwable) {}
        val meta = simpleTags(parts["meta.xml"])
        val sb = StringBuilder()
        sb.append("[OpenDocument text (ODT)")
        meta["title"]?.takeIf { it.isNotBlank() }?.let { sb.append(" · title \"").append(it.take(120)).append("\"") }
        meta["creator"]?.takeIf { it.isNotBlank() }?.let { sb.append(" · author \"").append(it.take(60)).append("\"") }
        sb.append("]\n").append(clean(h.sb.toString()))
        val text = clean(sb.toString())
        if (text.isBlank()) return null
        return doc(text, "odt", "OpenDocument text (ODT)")
    }

    private class OdtHandler : DefaultHandler() {
        val sb = StringBuilder()
        private var skip = 0
        override fun startElement(uri: String?, localName: String?, qName: String?, a: Attributes?) {
            when (local(localName, qName)) {
                "h" -> {
                    val lvl = (a?.getValue("outline-level") ?: a?.getValue("text:outline-level") ?: "1").toIntOrNull() ?: 1
                    if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                    sb.append("#".repeat(lvl.coerceIn(1, 6))).append(' ')
                }
                "p" -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                "s" -> sb.append(' ')
                "tab" -> sb.append('\t')
                "line-break" -> sb.append('\n')
                "table-cell" -> if (sb.isNotEmpty() && sb.last() != '\n' && sb.last() != ' ') sb.append(" | ")
                "table-row" -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                "annotation", "tracked-changes" -> skip++
            }
        }
        override fun endElement(uri: String?, localName: String?, qName: String?) {
            when (local(localName, qName)) {
                "h", "p", "table-row" -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                "annotation", "tracked-changes" -> if (skip > 0) skip--
            }
        }
        override fun characters(ch: CharArray, start: Int, length: Int) { if (skip == 0) sb.append(ch, start, length) }
    }

    // ---- EPUB deep -------------------------------------------------------------------------

    private fun epubDeep(bytes: ByteArray, names: List<String>): ExtractedDocument? {
        val parts = readZipParts(bytes) { nm ->
            nm == "META-INF/container.xml" || nm.endsWith(".opf") || nm.endsWith(".xhtml") || nm.endsWith(".html") || nm.endsWith(".htm") || nm.endsWith(".ncx")
        }
        val container = DocumentExtractor.decodeText(parts["META-INF/container.xml"] ?: ByteArray(0)) ?: ""
        val opfPath = Regex("full-path=\"([^\"]+)\"").find(container)?.groupValues?.get(1)
            ?: names.firstOrNull { it.endsWith(".opf") } ?: return null
        val opf = DocumentExtractor.decodeText(parts[opfPath] ?: return null) ?: return null
        val baseDir = opfPath.substringBeforeLast('/', "")
        fun field(tag: String) = Regex("<dc:$tag[^>]*>(.*?)</dc:$tag>", RegexOption.DOT_MATCHES_ALL).find(opf)?.groupValues?.get(1)?.let { Tools.decodeHtmlEntities(it.replace(Regex("<[^>]+>"), "")).trim() }.orEmpty()
        val title = field("title"); val creator = field("creator"); val lang = field("language"); val publisher = field("publisher"); val date = field("date")
        val manifest = HashMap<String, String>() // id → href
        Regex("<item\\b[^>]*>").findAll(opf).forEach { m ->
            val tag = m.value
            val id = Regex("id=\"([^\"]+)\"").find(tag)?.groupValues?.get(1) ?: return@forEach
            val href = Regex("href=\"([^\"]+)\"").find(tag)?.groupValues?.get(1) ?: return@forEach
            manifest[id] = href
        }
        val spine = ArrayList<String>()
        Regex("<itemref\\b[^>]*idref=\"([^\"]+)\"").findAll(opf).forEach { m -> manifest[m.groupValues[1]]?.let { spine.add(it) } }
        val sb = StringBuilder()
        sb.append("[EPUB book")
        if (title.isNotBlank()) sb.append(" · title \"").append(title.take(140)).append("\"")
        if (creator.isNotBlank()) sb.append(" · author \"").append(creator.take(80)).append("\"")
        if (lang.isNotBlank()) sb.append(" · language ").append(lang)
        if (publisher.isNotBlank()) sb.append(" · publisher ").append(publisher.take(60))
        if (date.isNotBlank()) sb.append(" · date ").append(date.take(10))
        val chapters = if (spine.isNotEmpty()) spine else names.filter { it.endsWith(".xhtml") || it.endsWith(".html") }
        sb.append(" · ").append(chapters.size).append(" chapters]\n")
        var done = 0
        for ((i, href) in chapters.withIndex()) {
            val path = (if (baseDir.isEmpty()) href else "$baseDir/$href").replace(Regex("/+"), "/").replace("./", "")
            val raw = parts[path] ?: continue
            val html = DocumentExtractor.decodeText(raw) ?: continue
            val chapterTitle = Regex("<title[^>]*>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)?.let { Tools.decodeHtmlEntities(it.replace(Regex("<[^>]+>"), "")).trim() }.orEmpty()
            val body = DocumentExtractor.htmlToText(html)
            if (body.isBlank()) continue
            sb.append("\n[Chapter ").append(i + 1).append(" — ").append(chapterTitle.ifBlank { "section" }).append("]\n").append(body).append('\n')
            done++
            if (sb.length > MAX_TEXT_CHARS) break
        }
        if (done == 0) return null
        return doc(sb.toString(), "epub", "EPUB book", coverage = "chapters 1–$done of ${chapters.size}")
    }

    // ---- Archives (ZIP / JAR / APK) --------------------------------------------------------

    data class ZipEntryInfo(val name: String, val uncompressed: Long, val compressed: Long, val method: Int)

    /** Reads the ZIP central directory straight from bytes — names and real sizes without inflating. */
    fun listZipEntries(bytes: ByteArray, max: Int = 500): List<ZipEntryInfo>? {
        if (bytes.size < 22) return null
        val minPos = maxOf(0, bytes.size - 65557)
        var eocd = -1
        for (i in bytes.size - 22 downTo minPos) {
            if (u32(bytes, i) == 0x06054b50L) { eocd = i; break }
        }
        if (eocd < 0) return null
        val total = u16(bytes, eocd + 10)
        val cdSize = u32(bytes, eocd + 12)
        val cdOffset = u32(bytes, eocd + 16)
        if (cdOffset == 0xFFFFFFFFL || cdSize == 0xFFFFFFFFL) return null // ZIP64
        var pos = cdOffset.toInt()
        val out = ArrayList<ZipEntryInfo>()
        val end = minOf(bytes.size, (cdOffset + cdSize).toInt())
        var guard = 0
        while (pos + 46 <= end && out.size < max && guard++ < 100000) {
            if (u32(bytes, pos) != 0x02014b50L) break
            val method = u16(bytes, pos + 10)
            val comp = u32(bytes, pos + 20)
            val uncomp = u32(bytes, pos + 24)
            val nameLen = u16(bytes, pos + 28)
            val extraLen = u16(bytes, pos + 30)
            val commentLen = u16(bytes, pos + 32)
            if (pos + 46 + nameLen > bytes.size) break
            val name = String(bytes, pos + 46, nameLen, Charsets.UTF_8)
            out.add(ZipEntryInfo(name, uncomp, comp, method))
            pos += 46 + nameLen + extraLen + commentLen
        }
        return if (out.isEmpty()) null else out
    }

    private fun u16(b: ByteArray, i: Int): Int = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, i: Int): Long =
        (b[i].toLong() and 0xFF) or ((b[i + 1].toLong() and 0xFF) shl 8) or ((b[i + 2].toLong() and 0xFF) shl 16) or ((b[i + 3].toLong() and 0xFF) shl 24)

    private fun archiveDeep(bytes: ByteArray, name: String, ext: String, listing: List<ZipEntryInfo>?, names: List<String>): ExtractedDocument {
        val entries = listing ?: names.map { ZipEntryInfo(it, -1, -1, -1) }
        val totalUncomp = entries.sumOf { if (it.uncompressed > 0) it.uncompressed else 0L }
        val isApk = ext == "apk" || names.any { it == "AndroidManifest.xml" || it.endsWith(".dex") } || names.any { it.startsWith("classes") && it.endsWith(".dex") }
        val isJar = ext == "jar" || names.any { it == "META-INF/MANIFEST.MF" }
        val kind = if (isApk) "apk" else if (isJar) "jar" else "zip"
        val label = if (isApk) "Android app package (APK)" else if (isJar) "JAR archive" else "ZIP archive"
        val sb = StringBuilder()
        sb.append("[").append(label).append(" \"").append(name.take(80)).append("\" — ").append(entries.size)
            .append(if (listing != null) " entries, " + VisionFusion.formatFileSize(totalUncomp) + " uncompressed" else " entries (listing limited)")
            .append("]\n")
        // Extension histogram
        val hist = HashMap<String, Int>()
        for (e in entries) {
            val ex = e.name.substringAfterLast('.', "").lowercase(Locale.ROOT).take(8)
            hist[ex.ifEmpty { "(no ext)" }] = (hist[ex.ifEmpty { "(no ext)" }] ?: 0) + 1
        }
        sb.append("Top types: ").append(hist.entries.sortedByDescending { it.value }.take(8).joinToString(", ") { "${it.key} ×${it.value}" }).append('\n')
        val dirs = entries.map { it.name.substringBefore('/') }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(10)
        if (dirs.isNotEmpty()) sb.append("Top folders: ").append(dirs.joinToString(", ") { "${it.key}/ (${it.value})" }).append('\n')
        val big = entries.filter { it.uncompressed > 0 }.sortedByDescending { it.uncompressed }.take(8)
        if (big.isNotEmpty()) sb.append("Largest entries: ").append(big.joinToString(", ") { "${it.name.take(60)} (${VisionFusion.formatFileSize(it.uncompressed)})" }).append('\n')

        // Read selected parts: manifest + a few text entries + (APK) AndroidManifest.xml
        val previewText = ArrayList<String>()
        val previewWanted = { nm: String ->
            nm == "META-INF/MANIFEST.MF" || nm == "AndroidManifest.xml" ||
                (nm.count { it == '/' } <= 2 && DocumentExtractor.extensionOf(nm) in ARCHIVE_TEXT_EXTS &&
                    !nm.startsWith("META-INF/") || nm.equals("README.md", true) || nm.equals("README.txt", true) || nm.equals("LICENSE", true))
        }
        val parts = readZipParts(bytes, maxPartBytes = 2 * 1024 * 1024, interesting = previewWanted)
        if (isApk) {
            parts["AndroidManifest.xml"]?.let { am ->
                val strs = binaryXmlStrings(am)
                val pkg = strs.firstOrNull { Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*){2,}$").matches(it) && !it.startsWith("android.") && !it.startsWith("com.google.") && !it.startsWith("androidx.") }
                val ver = strs.firstOrNull { Regex("^\\d+(\\.\\d+){1,3}$").matches(it) }
                val labelStr = strs.firstOrNull { it.length in 2..40 && it[0].isUpperCase() && it.none { c -> c in "@:/." } && strs.indexOf(it) < 40 }
                sb.append("APK manifest: ")
                if (pkg != null) sb.append("package ").append(pkg)
                if (ver != null) sb.append(" · version ").append(ver)
                if (labelStr != null) sb.append(" · label \"").append(labelStr).append("\"")
                sb.append('\n')
            }
            val dex = entries.filter { Regex("^classes\\d*\\.dex$").matches(it.name) }
            if (dex.isNotEmpty()) sb.append("DEX files: ").append(dex.size).append(" (").append(VisionFusion.formatFileSize(dex.sumOf { maxOf(0L, it.uncompressed) })).append(")\n")
            val abis = entries.mapNotNull { Regex("^lib/([^/]+)/").find(it.name)?.groupValues?.get(1) }.distinct()
            if (abis.isNotEmpty()) sb.append("Native ABIs: ").append(abis.joinToString(", ")).append('\n')
            val assets = entries.count { it.name.startsWith("assets/") && !it.name.endsWith("/") }
            if (assets > 0) sb.append("Assets: ").append(assets).append(" files\n")
            val resFiles = entries.count { it.name.startsWith("res/") && !it.name.endsWith("/") }
            if (resFiles > 0) sb.append("Resources: ").append(resFiles).append(" files\n")
        }
        parts["META-INF/MANIFEST.MF"]?.let { mf ->
            val t = DocumentExtractor.decodeText(mf)?.lines()?.take(24)?.joinToString("\n").orEmpty()
            if (t.isNotBlank()) previewText.add("[META-INF/MANIFEST.MF]\n$t")
        }
        for ((nm, data) in parts) {
            if (nm == "META-INF/MANIFEST.MF" || nm == "AndroidManifest.xml") continue
            if (previewText.size >= 14) break
            val text = DocumentExtractor.decodeText(data) ?: continue
            if (!DocumentExtractor.looksLikeText(text)) continue
            previewText.add("[Entry: $nm]\n" + text.take(1500))
        }
        // Entry name sample (first 40)
        sb.append("Entries (first 40): ").append(entries.take(40).joinToString(", ") { it.name.take(70) }).append('\n')
        if (previewText.isNotEmpty()) sb.append("\n").append(previewText.joinToString("\n\n"))
        return doc(sb.toString(), kind, label)
    }

    /** Extracts printable strings from Android's binary XML (string pool chunk) — used for APK manifest facts. */
    fun binaryXmlStrings(axml: ByteArray): List<String> {
        val out = ArrayList<String>()
        try {
            if (axml.size < 8) return out
            // Chunk header: type u16, headerSize u16, size u32. XML chunk type 0x0003.
            var pos = 8 // skip XML chunk header
            val end = minOf(axml.size, axml.size)
            while (pos + 8 <= end) {
                val type = u16(axml, pos).toLong()
                val hdr = u16(axml, pos + 2)
                val sz = u32(axml, pos + 4)
                if (sz <= 0 || pos + sz > axml.size.toLong()) break
                if (type == 0x0001L) { // string pool
                    val count = u32(axml, pos + 8).toInt()
                    val flags = u32(axml, pos + 16)
                    val stringsStart = u32(axml, pos + 20).toInt()
                    val isUtf8 = (flags and 0x100L) != 0L
                    val offsetsStart = pos + hdr
                    for (i in 0 until minOf(count, 3000)) {
                        val off = offsetsStart + i * 4
                        if (off + 4 > axml.size) break
                        val strOff = pos + stringsStart + u32(axml, off).toInt()
                        if (strOff < 0 || strOff >= axml.size) continue
                        val s = if (isUtf8) readUtf8Len(axml, strOff) else readUtf16Len(axml, strOff)
                        if (s.isNotEmpty()) out.add(s)
                    }
                    break
                }
                pos += sz.toInt()
            }
        } catch (_: Throwable) {}
        return out
    }

    private fun readUtf8Len(b: ByteArray, off: Int): String {
        var p = off
        // varint char count (1 or 2 bytes), then varint byte count
        var v = b[p].toInt() and 0xFF; p++
        if ((v and 0x80) != 0) { v = ((v and 0x7F) shl 8) or (b[p].toInt() and 0xFF); p++ }
        var len = b[p].toInt() and 0xFF; p++
        if ((len and 0x80) != 0) { len = ((len and 0x7F) shl 8) or (b[p].toInt() and 0xFF); p++ }
        if (p + len > b.size) return ""
        return String(b, p, len, Charsets.UTF_8).filter { it >= ' ' }
    }

    private fun readUtf16Len(b: ByteArray, off: Int): String {
        var p = off
        var len = u16(b, p); p += 2
        if ((len and 0x8000) != 0) { len = ((len and 0x7FFF) shl 16) or u16(b, p); p += 2 }
        if (p + len * 2 > b.size) return ""
        val s = String(b, p, len * 2, Charsets.UTF_16LE)
        return s.filter { it >= ' ' }
    }

    // ---- CSV / TSV -------------------------------------------------------------------------

    data class CsvStats(val delimiter: Char, val rows: Int, val cols: Int, val columns: List<CsvColumn>)

    data class CsvColumn(
        val name: String, val type: String, val nonEmpty: Int, val nulls: Int,
        val min: Double? = null, val max: Double? = null, val avg: Double? = null, val sum: Double? = null,
        val top: List<Pair<String, Int>> = emptyList()
    )

    fun parseCsvRows(text: String, delimiter: Char): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        val s = text.replace("\r\n", "\n").replace('\r', '\n')
        while (i < s.length) {
            val c = s[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < s.length && s[i + 1] == '"') { cur.append('"'); i++ } else inQuotes = false
                } else cur.append(c)
            } else {
                when (c) {
                    '"' -> if (cur.isEmpty()) inQuotes = true else cur.append(c)
                    delimiter -> { row.add(cur.toString()); cur.setLength(0) }
                    '\n' -> { row.add(cur.toString()); cur.setLength(0); rows.add(row); row = ArrayList() }
                    else -> cur.append(c)
                }
            }
            i++
        }
        if (cur.isNotEmpty() || row.isNotEmpty()) { row.add(cur.toString()); rows.add(row) }
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }

    fun detectDelimiter(text: String, preferred: Char? = null): Char {
        if (preferred != null) return preferred
        val sample = text.lineSequence().take(10).toList()
        val cands = charArrayOf(',', '\t', ';', '|')
        return cands.maxByOrNull { d -> sample.sumOf { line -> line.count { it == d } } }?.takeIf { d ->
            sample.any { line -> line.count { it == d } > 0 }
        } ?: ','
    }

    private val NULLISH = setOf("", "null", "nil", "none", "na", "n/a", "nan", "-", "—")
    private val DATE_RE = Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}([ T]\\d{1,2}:\\d{2}(:\\d{2})?)?$|^\\d{1,2}[-/]\\d{1,2}[-/]\\d{2,4}$")
    private val BOOL_SET = setOf("true", "false", "yes", "no", "y", "n")

    fun csvStats(text: String, preferred: Char? = null): CsvStats {
        val delim = detectDelimiter(text, preferred)
        val rows = parseCsvRows(text, delim)
        if (rows.isEmpty()) return CsvStats(delim, 0, 0, emptyList())
        val cols = rows.maxOf { it.size }
        val header = rows.first()
        val dataRows = if (rows.size > 1) rows.drop(1) else rows
        val columns = ArrayList<CsvColumn>()
        for (c in 0 until cols) {
            val values = dataRows.map { it.getOrElse(c) { "" }.trim() }
            val nonNull = values.filter { it.lowercase(Locale.ROOT) !in NULLISH }
            val nulls = values.size - nonNull.size
            val nums = nonNull.mapNotNull { it.replace(Regex("[$,%]"), "").toDoubleOrNull() }
            val type = when {
                nonNull.isEmpty() -> "empty"
                nums.size == nonNull.size && nums.all { Math.abs(it - Math.round(it)) < 1e-9 } -> "integer"
                nums.size == nonNull.size -> "decimal"
                nonNull.all { DATE_RE.matches(it) } -> "date"
                nonNull.all { it.lowercase(Locale.ROOT) in BOOL_SET } -> "boolean"
                else -> "text"
            }
            val top = nonNull.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key to it.value }
            columns.add(
                CsvColumn(
                    name = header.getOrElse(c) { "col${c + 1}" }.ifBlank { "col${c + 1}" }.take(60),
                    type = type, nonEmpty = nonNull.size, nulls = nulls,
                    min = nums.minOrNull(), max = nums.maxOrNull(), avg = if (nums.isNotEmpty()) nums.average() else null, sum = if (nums.isNotEmpty()) nums.sum() else null,
                    top = top
                )
            )
        }
        return CsvStats(delim, dataRows.size, cols, columns)
    }

    fun csvReport(text: String, preferred: Char? = null): String {
        val st = csvStats(text, preferred)
        val delim = st.delimiter
        val rows = parseCsvRows(text, delim)
        val sb = StringBuilder()
        sb.append("[Table data — ").append(st.rows).append(" data rows × ").append(st.cols).append(" columns, delimiter \"")
            .append(if (delim == '\t') "\\t" else delim.toString()).append("\"]\n")
        sb.append("Columns:\n")
        for (c in st.columns) {
            sb.append("- ").append(c.name).append(": ").append(c.type).append(", ").append(c.nulls).append(" nulls")
            if (c.type == "integer" || c.type == "decimal") {
                sb.append(", min ").append(fmtNum(c.min ?: 0.0)).append(", max ").append(fmtNum(c.max ?: 0.0))
                    .append(", avg ").append(fmtNum(c.avg ?: 0.0)).append(", sum ").append(fmtNum(c.sum ?: 0.0))
                    .append(" (n=").append(c.nonEmpty).append(")")
            }
            if (c.top.isNotEmpty() && c.type != "integer" && c.type != "decimal") {
                sb.append(", top ").append(c.top.joinToString(", ") { "\"${it.first.take(30)}\" (${it.second})" })
            } else if (c.top.isNotEmpty()) {
                sb.append(", most common ").append(c.top.take(1).joinToString("") { it.first.take(20) })
            }
            sb.append('\n')
        }
        val showAll = rows.size <= 120
        val shown = if (showAll) rows else rows.take(40) + listOf(listOf("… ${rows.size - 43} more rows …")) + rows.takeLast(3)
        sb.append(if (showAll) "All rows:" else "Sample rows (first 40 + last 3):").append('\n')
        for (r in shown) sb.append(r.joinToString(" | ").take(1200)).append('\n')
        return sb.toString().trim()
    }

    // ---- JSON ------------------------------------------------------------------------------

    private class JsonNode(val kind: String, val scalar: String = "", val keys: LinkedHashMap<String, JsonNode> = LinkedHashMap(), val items: List<JsonNode> = emptyList())

    private class MiniJson(private val s: String) {
        private var i = 0
        fun parse(): JsonNode? {
            skipWs()
            if (i >= s.length) return null
            return try { value() } catch (_: Throwable) { null }
        }
        private fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun value(): JsonNode {
            skipWs()
            if (i >= s.length) throw IllegalStateException("eof")
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> JsonNode("string", string())
                't' -> { expect("true"); JsonNode("boolean", "true") }
                'f' -> { expect("false"); JsonNode("boolean", "false") }
                'n' -> { expect("null"); JsonNode("null", "null") }
                else -> JsonNode("number", number())
            }
        }
        private fun expect(word: String) { if (!s.startsWith(word, i)) throw IllegalStateException("bad"); i += word.length }
        private fun obj(): JsonNode {
            i++ // {
            val map = LinkedHashMap<String, JsonNode>()
            skipWs()
            if (i < s.length && s[i] == '}') { i++; return JsonNode("object", keys = map) }
            while (i < s.length) {
                skipWs()
                val k = string()
                skipWs(); if (i >= s.length || s[i] != ':') throw IllegalStateException(":")
                i++
                map[k] = value()
                skipWs()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; break }
                throw IllegalStateException("obj")
            }
            return JsonNode("object", keys = map)
        }
        private fun arr(): JsonNode {
            i++ // [
            val list = ArrayList<JsonNode>()
            skipWs()
            if (i < s.length && s[i] == ']') { i++; return JsonNode("array", items = list) }
            while (i < s.length) {
                list.add(value())
                skipWs()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; break }
                throw IllegalStateException("arr")
            }
            return JsonNode("array", items = list)
        }
        private fun string(): String {
            if (i >= s.length || s[i] != '"') throw IllegalStateException("str")
            i++
            val sb = StringBuilder()
            while (i < s.length && s[i] != '"') {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    i++
                    when (val e = s[i]) {
                        'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                        'u' -> { if (i + 4 < s.length) { val hex = s.substring(i + 1, i + 5).toIntOrNull(16); if (hex != null) sb.append(hex.toChar()); i += 4 } }
                        else -> sb.append(e)
                    }
                } else sb.append(c)
                i++
            }
            if (i < s.length) i++
            return sb.toString()
        }
        private fun number(): String {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            if (i == start) throw IllegalStateException("num")
            return s.substring(start, i)
        }
    }

    private fun jsonNodeSummary(node: JsonNode, depth: Int, maxDepth: Int, prefix: String, out: MutableList<String>) {
        if (out.size >= 60) return
        when (node.kind) {
            "object" -> {
                out.add("$prefix{object — ${node.keys.size} keys}: " + node.keys.keys.take(14).joinToString(", ") + if (node.keys.size > 14) ", …" else "")
                if (depth < maxDepth) for ((k, v) in node.keys) jsonNodeSummary(v, depth + 1, maxDepth, "$prefix  $k: ", out)
            }
            "array" -> {
                val types = node.items.map { it.kind }.distinct()
                val nums = node.items.filter { it.kind == "number" }.mapNotNull { it.scalar.toDoubleOrNull() }
                val stats = if (nums.size >= 2) " (min ${fmtNum(nums.min())}, max ${fmtNum(nums.max())}, avg ${fmtNum(nums.average())})" else ""
                out.add("$prefix[array — ${node.items.size} items: ${types.joinToString("/")}]$stats")
                if (depth < maxDepth && node.items.isNotEmpty() && node.items[0].kind == "object") {
                    jsonNodeSummary(node.items[0], depth + 1, maxDepth, "$prefix  [0] ", out)
                }
            }
            "string" -> out.add("$prefix\"${node.scalar.take(80).replace('\n', ' ')}\"" + if (node.scalar.length > 80) "…" else "")
            else -> out.add("$prefix${node.kind}" + if (node.scalar.isNotEmpty()) " ${node.scalar.take(30)}" else "")
        }
    }

    fun jsonReport(raw: String, ext: String = "json"): String {
        val text = raw.trim()
        val sb = StringBuilder()
        val jsonl = ext == "jsonl" || ext == "ndjson" || (!text.startsWith("{") && !text.startsWith("["))
        if (jsonl) {
            val lines = text.lines().filter { it.isNotBlank() }
            val parsed = lines.take(500).map { MiniJson(it).parse() }
            val ok = parsed.count { it != null }
            sb.append("[JSON Lines data — ").append(lines.size).append(" lines, ").append(ok).append(" valid JSON objects]\n")
            val keyCounts = HashMap<String, Int>()
            parsed.filterNotNull().forEach { n -> n.keys.keys.forEach { keyCounts[it] = (keyCounts[it] ?: 0) + 1 } }
            if (keyCounts.isNotEmpty()) sb.append("Keys: ").append(keyCounts.entries.sortedByDescending { it.value }.take(24).joinToString(", ") { "${it.key} (${it.value})" }).append('\n')
            parsed.firstOrNull()?.let { first ->
                sb.append("First record outline:\n")
                val list = ArrayList<String>()
                jsonNodeSummary(first, 1, 3, "", list)
                list.forEach { l -> sb.append(l).append('\n') }
            }
            sb.append("First lines:\n").append(lines.take(8).joinToString("\n") { it.take(400) })
            return sb.toString()
        }
        val node = MiniJson(text).parse()
        if (node == null) {
            sb.append("[JSON — could not parse; showing first part verbatim]\n").append(text.take(3000))
            return sb.toString()
        }
        sb.append("[JSON data — root ").append(node.kind).append("]\n")
        val outline = ArrayList<String>()
        jsonNodeSummary(node, 0, 3, "", outline)
        sb.append("Structure outline:\n").append(outline.joinToString("\n")).append('\n')
        sb.append("Content (first part):\n").append(text.take(6000))
        return sb.toString()
    }

    // ---- YAML / config ---------------------------------------------------------------------

    fun yamlReport(raw: String): String {
        val text = raw.replace("\r\n", "\n")
        val lines = text.lines()
        val sb = StringBuilder()
        val docs = lines.count { it.trim() == "---" } + 1
        sb.append("[YAML config — ").append(lines.size).append(" lines, ").append(docs).append(" document")
            .append(if (docs == 1) "" else "s").append("]\n")
        val keys = ArrayList<String>()
        var maxIndent = 0
        var listItems = 0
        for (l in lines) {
            val trimmed = l.trimStart()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = l.length - trimmed.length
            maxIndent = maxOf(maxIndent, indent)
            if (trimmed.startsWith("- ")) { listItems++; continue }
            if (Regex("^[\\w.\"'-]+\\s*:(\\s|$)").containsMatchIn(trimmed)) {
                val depth = indent / 2
                if (keys.size < 40) keys.add("  ".repeat(depth.coerceAtMost(6)) + trimmed.take(100))
            }
        }
        sb.append("Key outline (").append(keys.size).append(" shown, nesting depth ≤ ").append(maxIndent / 2 + 1)
            .append(", ").append(listItems).append(" list items):\n").append(keys.joinToString("\n")).append('\n')
        sb.append("Content:\n").append(text.take(8000))
        return sb.toString()
    }

    fun configReport(raw: String, ext: String): String {
        val text = raw.replace("\r\n", "\n")
        val lines = text.lines()
        val sb = StringBuilder()
        val sections = ArrayList<String>()
        var cur = "(top level)"
        var keysInCur = 0
        var totalKeys = 0
        val sample = ArrayList<String>()
        var comments = 0
        for (l in lines) {
            val t = l.trim()
            if (t.isEmpty()) continue
            if (t.startsWith("#") || t.startsWith(";") || t.startsWith("//")) { comments++; continue }
            val sec = Regex("^\\[+\\s*([^\\]]+?)\\s*\\]+$").find(t)
            if (sec != null) {
                sections.add("$cur: $keysInCur keys")
                cur = sec.groupValues[1]; keysInCur = 0
                continue
            }
            if (t.contains("=") || t.contains(":")) {
                keysInCur++; totalKeys++
                if (sample.size < 60) sample.add(t.take(120))
            } else if (t.startsWith("<") && t.endsWith(">")) {
                sections.add("$cur: $keysInCur keys"); cur = t; keysInCur = 0
            }
        }
        sections.add("$cur: $keysInCur keys")
        if (sections.size > 1 && sections.first() == "(top level): 0 keys") sections.removeAt(0)
        sb.append("[Config (").append(ext.uppercase(Locale.ROOT)).append(") — ").append(lines.size).append(" lines, ")
            .append(totalKeys).append(" keys, ").append(sections.size).append(" section")
            .append(if (sections.size == 1) "" else "s").append(", ").append(comments).append(" comments]\n")
        sb.append("Sections:\n").append(sections.joinToString("\n")).append('\n')
        sb.append("Keys:\n").append(sample.joinToString("\n")).append('\n')
        sb.append("Content:\n").append(text.take(8000))
        return sb.toString()
    }

    // ---- LOG -------------------------------------------------------------------------------

    fun logReport(raw: String): String {
        val text = raw.replace("\r\n", "\n")
        val lines = text.lines().let { if (it.isNotEmpty() && it.last().isEmpty()) it.dropLast(1) else it }
        val levelRe = Regex("\\b(FATAL|CRITICAL|PANIC|SEVERE|ERROR|ERR|EXCEPTION|WARN(?:ING)?|INFO|DEBUG|TRACE|VERBOSE)\\b", RegexOption.IGNORE_CASE)
        val counts = LinkedHashMap<String, Int>()
        val problems = ArrayList<String>()
        val seen = HashSet<String>()
        var firstTs = ""; var lastTs = ""
        val tsRe = Regex("(\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(?::\\d{2})?(?:[.,]\\d+)?)|(\\[?\\d{2}:\\d{2}:\\d{2}\\]?)")
        val problemRe = Regex("\\b(error|exception|fatal|panic|fail(?:ed|ure)?|crash|timeout|refused|denied|unhandled|caused by)\\b|traceback|stack trace", RegexOption.IGNORE_CASE)
        for (l in lines) {
            if (l.isBlank()) continue
            tsRe.find(l)?.let { m -> val ts = m.value; if (firstTs.isEmpty()) firstTs = ts; lastTs = ts }
            levelRe.find(l)?.let { m ->
                val rawLevel = m.groupValues[1].uppercase(Locale.ROOT)
                val lv = when (rawLevel) {
                    "WARNING" -> "WARN"; "ERR", "EXCEPTION" -> "ERROR"; else -> rawLevel
                }
                counts[lv] = (counts[lv] ?: 0) + 1
            }
            if (problemRe.containsMatchIn(l)) {
                val norm = l.trim().take(220)
                if (seen.add(norm)) problems.add(norm)
            }
        }
        val sb = StringBuilder()
        sb.append("[Log file — ").append(lines.size).append(" lines")
        if (firstTs.isNotBlank()) sb.append(", first ").append(firstTs.take(24)).append(" → last ").append(lastTs.take(24))
        sb.append("]\n")
        if (counts.isNotEmpty()) sb.append("Levels: ").append(counts.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key} ${it.value}" }).append('\n')
        sb.append("Error / exception lines: ").append(problems.size).append(" distinct\n")
        for (p in problems.take(40)) sb.append("- ").append(p).append('\n')
        sb.append("\nHead (first 40 lines):\n").append(lines.take(40).joinToString("\n") { it.take(400) })
        if (lines.size > 60) sb.append("\n\nTail (last 20 lines):\n").append(lines.takeLast(20).joinToString("\n") { it.take(400) })
        return sb.toString()
    }

    // ---- Source code -----------------------------------------------------------------------

    fun codeOutline(raw: String, ext: String): List<String> {
        val lines = raw.lines()
        val imports = lines.count { l ->
            val t = l.trimStart()
            t.startsWith("import ") || t.startsWith("#include") || t.startsWith("using ") || t.startsWith("require(") || t.startsWith("from ") && t.contains(" import ")
        }
        val classes = ArrayList<String>()
        val classRe = Regex("\\b(?:class|interface|object|enum class|enum|struct|trait|record|protocol|union|namespace)\\s+([A-Za-z_][A-Za-z0-9_]*)")
        val funcs = ArrayList<String>()
        val funcPatterns = listOf(
            Regex("\\bfun\\s+(?:<[^>]+>\\s+)?(?:[A-Za-z0-9_.<>]+\\.)?([A-Za-z_][A-Za-z0-9_]*)\\s*\\("),
            Regex("\\bdef\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\("),
            Regex("\\bfunction\\s+([A-Za-z_$][A-Za-z0-9_$]*)\\s*\\("),
            Regex("\\bfn\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*[<(]"),
            Regex("\\bfunc\\s+(?:\\([^)]*\\)\\s*)?([A-Za-z_][A-Za-z0-9_]*)\\s*\\("),
            Regex("^\\s*(?:public|private|protected|internal|static|final|abstract|synchronized|native|override|async|export|default|virtual|inline|\\s)*[A-Za-z_][\\w<>\\[\\],.?\\s]*\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\([^;{}]*\\)\\s*(?:throws [\\w.,\\s]+)?\\{")
        )
        var todo = 0
        for (l in lines) {
            if (l.contains("TODO") || l.contains("FIXME") || l.contains("HACK")) todo++
            classRe.find(l)?.let { m -> if (classes.size < 40) classes.add(m.groupValues[1]) }
            var found = false
            for (p in funcPatterns) {
                p.find(l)?.let { m ->
                    val nm = m.groupValues[1]
                    if (nm !in setOf("if", "for", "while", "switch", "catch", "return", "new", "class", "when") && funcs.size < 60) funcs.add(nm)
                    found = true
                }
                if (found) break
            }
        }
        val out = ArrayList<String>()
        out.add("Language: $ext · ${lines.size} lines · ${lines.count { it.isNotBlank() }} non-blank")
        out.add("Imports/includes: $imports · TODO/FIXME: $todo")
        if (classes.isNotEmpty()) out.add("Classes/types: " + classes.joinToString(", "))
        if (funcs.isNotEmpty()) out.add("Functions/methods: " + funcs.joinToString(", "))
        return out
    }

    fun codeReport(raw: String, ext: String): String {
        val sb = StringBuilder()
        sb.append("[Source code (").append(ext.uppercase(Locale.ROOT)).append(")]\n")
        sb.append(codeOutline(raw, ext).joinToString("\n")).append("\n\n")
        sb.append("Source (with line numbers):\n")
        val lines = raw.replace("\r\n", "\n").lines()
        val numbered = StringBuilder()
        for ((i, l) in lines.withIndex()) {
            val next = numbered.length + l.length + 12
            if (next > 300_000) { numbered.append("… lines truncated …"); break }
            numbered.append(i + 1).append(": ").append(l).append('\n')
        }
        sb.append(numbered)
        return sb.toString()
    }

    // ---- Markdown / HTML / XML / SVG / RTF -------------------------------------------------

    fun markdownReport(raw: String): String {
        val outline = AttachmentContent.detectOutline(raw, 30)
        val sb = StringBuilder()
        sb.append("[Markdown document — ").append(raw.lines().size).append(" lines]\n")
        if (outline.isNotEmpty()) sb.append("Outline:\n").append(outline.joinToString("\n") { "- $it" }).append("\n\n")
        sb.append("Content:\n").append(raw.replace("\r\n", "\n"))
        return sb.toString()
    }

    fun htmlAnalyze(html: String): String {
        val sb = StringBuilder()
        val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)?.let { Tools.decodeHtmlEntities(it.replace(Regex("<[^>]+>"), "")).trim() }.orEmpty()
        val desc = Regex("<meta[^>]+name=[\"']description[\"'][^>]+content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?: Regex("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]+name=[\"']description[\"']", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        val headings = Regex("<h([1-3])[^>]*>(.*?)</h\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).findAll(html).map { m ->
            val lvl = m.groupValues[1].toIntOrNull() ?: 1
            "#".repeat(lvl) + " " + Tools.decodeHtmlEntities(m.groupValues[2].replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()
        }.take(25).toList()
        val text = DocumentExtractor.htmlToText(html)
        sb.append("[HTML page — ").append(text.length).append(" chars of text")
        if (title.isNotBlank()) sb.append(" · title \"").append(title.take(140)).append("\"")
        sb.append("]\n")
        if (!desc.isNullOrBlank()) sb.append("Meta description: ").append(desc.take(300)).append('\n')
        if (headings.isNotEmpty()) sb.append("Headings:\n").append(headings.joinToString("\n")).append('\n')
        sb.append("Text:\n").append(text)
        return sb.toString()
    }

    private fun looksLikeXml(raw: String): Boolean {
        val t = raw.trimStart()
        return t.startsWith("<?xml") || (t.startsWith("<") && t.endsWith(">"))
    }

    fun xmlAnalyze(xml: String): String {
        val sb = StringBuilder()
        val root = Regex("<([A-Za-z_][\\w:.-]*)[\\s>]").find(xml)?.groupValues?.get(1).orEmpty()
        val tagCounts = HashMap<String, Int>()
        Regex("<([A-Za-z_][\\w:.-]*)[\\s>/]").findAll(xml).forEach { m -> tagCounts[m.groupValues[1]] = (tagCounts[m.groupValues[1]] ?: 0) + 1 }
        val text = xml.replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?s)<!\\[CDATA\\[(.*?)]]>"), "$1")
            .replace(Regex("(?s)<!--.*?-->"), " ")
            .replace(Regex("(?i)</(p|div|item|entry|row|record|section|title|name|description|li|h[1-6]|tr)[^>]*>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
        val decoded = Tools.decodeHtmlEntities(text)
        val lines = decoded.lines().map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }.filter { it.isNotEmpty() }
        sb.append("[XML document — root <").append(root).append(">, ").append(tagCounts.values.sum()).append(" elements, ").append(tagCounts.size).append(" distinct tags]\n")
        sb.append("Tags: ").append(tagCounts.entries.sortedByDescending { it.value }.take(18).joinToString(", ") { "<${it.key}> ×${it.value}" }).append('\n')
        sb.append("Text content:\n").append(lines.joinToString("\n"))
        return sb.toString()
    }

    fun svgAnalyze(svg: String): String {
        val sb = StringBuilder()
        fun attr(name: String): String = Regex("$name=\"([^\"]*)\"").find(svg)?.groupValues?.get(1).orEmpty()
        val w = attr("width"); val h = attr("height"); val vb = attr("viewBox")
        sb.append("[SVG vector image")
        if (vb.isNotBlank()) sb.append(" · viewBox ").append(vb)
        if (w.isNotBlank() || h.isNotBlank()) sb.append(" · ").append(w.ifBlank { "?" }).append("×").append(h.ifBlank { "?" })
        sb.append("]\n")
        val tags = listOf("path", "rect", "circle", "ellipse", "line", "polygon", "polyline", "text", "g", "image", "linearGradient", "radialGradient", "defs", "use")
        val counts = tags.mapNotNull { t -> val n = Regex("<$t[\\s/>]").findAll(svg).count(); if (n > 0) "$t ×$n" else null }
        if (counts.isNotEmpty()) sb.append("Elements: ").append(counts.joinToString(", ")).append('\n')
        val colors = Regex("#[0-9A-Fa-f]{3,8}\\b").findAll(svg).map { it.value.uppercase(Locale.ROOT) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(10).map { "${it.key} (×${it.value})" }
        if (colors.isNotEmpty()) sb.append("Colors: ").append(colors.joinToString(", ")).append('\n')
        val title = Regex("<title[^>]*>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(svg)?.groupValues?.get(1)?.let { Tools.decodeHtmlEntities(it.trim()) }.orEmpty()
        val desc = Regex("<desc[^>]*>(.*?)</desc>", RegexOption.DOT_MATCHES_ALL).find(svg)?.groupValues?.get(1)?.let { Tools.decodeHtmlEntities(it.trim()) }.orEmpty()
        if (title.isNotBlank()) sb.append("Title: ").append(title.take(300)).append('\n')
        if (desc.isNotBlank()) sb.append("Description: ").append(desc.take(600)).append('\n')
        val texts = Regex("<text[^>]*>(.*?)</text>", RegexOption.DOT_MATCHES_ALL).findAll(svg).map { m ->
            Tools.decodeHtmlEntities(m.groupValues[1].replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()
        }.filter { it.isNotEmpty() }.take(60).toList()
        if (texts.isNotEmpty()) sb.append("Text in image:\n").append(texts.joinToString("\n")).append('\n')
        return sb.toString()
    }

    /**
     * Solar 3.4.0 — honest PDF coverage line, e.g.
     * "Extracted pages 1–3 of 12 (text layer on pages 1, 3; OCR used on scanned pages 2; 9 pages not extracted)".
     */
    fun pdfCoverage(totalPages: Int, textPages: List<Int>, ocrPages: List<Int>, skippedScanned: List<Int> = emptyList()): String {
        val covered = (textPages + ocrPages).distinct().sorted()
        if (totalPages <= 0) {
            return if (covered.isEmpty()) "no pages could be extracted"
            else "pages ${rangesOf(covered)} extracted"
        }
        if (covered.isEmpty()) return "0 of $totalPages pages extracted"
        val sb = StringBuilder()
        val continuous = covered == (1..covered.size).toList()
        if (continuous) sb.append("Extracted pages 1–").append(covered.size).append(" of ").append(totalPages)
        else sb.append("Extracted ").append(covered.size).append(" of ").append(totalPages).append(" pages (")
            .append(rangesOf(covered)).append(")")
        val details = ArrayList<String>()
        if (textPages.isNotEmpty()) details.add("text layer on page" + (if (textPages.size == 1) " " else "s ") + rangesOf(textPages.sorted()))
        if (ocrPages.isNotEmpty()) details.add("OCR used on scanned page" + (if (ocrPages.size == 1) " " else "s ") + rangesOf(ocrPages.sorted()))
        if (skippedScanned.isNotEmpty()) details.add(skippedScanned.size.toString() + " scanned page" + (if (skippedScanned.size == 1) "" else "s") + " skipped")
        if (covered.size < totalPages) details.add((totalPages - covered.size).toString() + " page" + (if (totalPages - covered.size == 1) "" else "s") + " not extracted")
        if (details.isNotEmpty()) sb.append(" (").append(details.joinToString("; ")).append(")")
        return sb.toString()
    }

    /** "1, 2, 3, 7" → "1–3, 7". */
    fun rangesOf(sorted: List<Int>): String {
        if (sorted.isEmpty()) return ""
        val sb = StringBuilder()
        var start = sorted[0]; var prev = sorted[0]
        for (i in 1..sorted.size) {
            val cur = if (i < sorted.size) sorted[i] else Int.MIN_VALUE
            if (cur == prev + 1) { prev = cur; continue }
            if (sb.isNotEmpty()) sb.append(", ")
            if (prev - start >= 2) sb.append(start).append("–").append(prev) else if (prev != start) sb.append(start).append(", ").append(prev) else sb.append(start)
            if (i < sorted.size) { start = cur; prev = cur }
        }
        return sb.toString()
    }

    /** Converts RTF to plain text: skips font/color tables and pictures, decodes \'hh and \uN. */
    fun rtfToText(rtf: String): String {
        val sb = StringBuilder()
        val skipWords = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer", "footerl", "footerr", "listtable", "listoverridetable", "themedata", "colorschememapping", "latentstyles", "datastore", "generator", "xmlnstbl", "mmathPr", "fldinst")
        var i = 0
        var groupDepth = 0
        val skipStack = ArrayList<Boolean>()
        var skipping = false
        var ucSkip = 1
        while (i < rtf.length) {
            val c = rtf[i]
            when {
                c == '{' -> { groupDepth++; skipStack.add(skipping); i++ }
                c == '}' -> { if (skipStack.isNotEmpty()) skipping = skipStack.removeAt(skipStack.size - 1); groupDepth--; i++ }
                c == '\\' && i + 1 < rtf.length -> {
                    val next = rtf[i + 1]
                    if (next == '\\' || next == '{' || next == '}') { if (!skipping) sb.append(next); i += 2; continue }
                    if (next == '*') { skipping = true; i += 2; continue }
                    if (next == '\'') {
                        if (i + 3 < rtf.length) {
                            val hex = rtf.substring(i + 2, i + 4).toIntOrNull(16)
                            if (!skipping && hex != null) sb.append(winAnsiChar(hex))
                            i += 4; continue
                        }
                        i += 2; continue
                    }
                    if (next == '~') { if (!skipping) sb.append(' '); i += 2; continue }
                    if (next == '_' || next == '-') { if (!skipping && next == '_') sb.append('-'); i += 2; continue }
                    if (next == '\n' || next == '\r') { if (!skipping) sb.append('\n'); i += 2; continue }
                    // control word
                    var j = i + 1
                    while (j < rtf.length && rtf[j].isLetter()) j++
                    val word = rtf.substring(i + 1, j)
                    var k = j
                    if (k < rtf.length && (rtf[k] == '-' || rtf[k].isDigit())) { k++; while (k < rtf.length && rtf[k].isDigit()) k++ }
                    val param = rtf.substring(j, k).toIntOrNull() ?: 0
                    if (k < rtf.length && rtf[k] == ' ') k++
                    when (word) {
                        in skipWords -> skipping = true
                        "par", "line", "sect", "page" -> if (!skipping) sb.append('\n')
                        "tab" -> if (!skipping) sb.append('\t')
                        "cell" -> if (!skipping) sb.append(" | ")
                        "row" -> if (!skipping) sb.append('\n')
                        "uc" -> ucSkip = param
                        "u" -> {
                            if (!skipping) { sb.append(((param and 0xFFFF) and 0xFFFF).toChar()) }
                            // skip following replacement chars
                            var skip = ucSkip
                            while (skip > 0 && k < rtf.length && rtf[k] != '\\' && rtf[k] != '{' && rtf[k] != '}') { k++; skip-- }
                        }
                        "emdash" -> if (!skipping) sb.append('—')
                        "endash" -> if (!skipping) sb.append('–')
                        "bullet" -> if (!skipping) sb.append('•')
                        "lquote" -> if (!skipping) sb.append('‘')
                        "rquote" -> if (!skipping) sb.append('’')
                        "ldblquote" -> if (!skipping) sb.append('“')
                        "rdblquote" -> if (!skipping) sb.append('”')
                        "pard", "plain", "fs", "b", "i", "ul", "cf", "f", "af", "lang", "loch", "hich", "dbch" -> {}
                        else -> {}
                    }
                    i = k
                }
                c == '\r' || c == '\n' -> i++
                else -> { if (!skipping) sb.append(c); i++ }
            }
        }
        return sb.toString().replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private fun winAnsiChar(code: Int): Char = when {
        code in 0x80..0x9F -> when (code) {
            0x82 -> '‚'; 0x83 -> 'ƒ'; 0x84 -> '„'; 0x85 -> '…'; 0x86 -> '†'; 0x87 -> '‡'; 0x88 -> 'ˆ'; 0x89 -> '‰'
            0x8A -> 'Š'; 0x8B -> '‹'; 0x8C -> 'Œ'; 0x8E -> 'Ž'; 0x91 -> '‘'; 0x92 -> '’'; 0x93 -> '“'; 0x94 -> '”'
            0x95 -> '•'; 0x96 -> '–'; 0x97 -> '—'; 0x98 -> '˜'; 0x99 -> '™'; 0x9A -> 'š'; 0x9B -> '›'; 0x9C -> 'œ'
            0x9E -> 'ž'; 0x9F -> 'Ÿ'; else -> ' '
        }
        else -> code.toChar()
    }

    // ---- PDF (pure text-layer path) --------------------------------------------------------

    /** Best-effort PDF analysis without Android: text layer via DocumentExtractor + page count. */
    fun analyzePdfPure(bytes: ByteArray): ExtractedDocument {
        val s = String(bytes, Charsets.ISO_8859_1)
        val pageCounts = Regex("/Type\\s*/Page\\b(?!s)").findAll(s).count()
        val countFromTree = Regex("/Count\\s+(\\d+)").findAll(s).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 0
        val pages = maxOf(pageCounts, countFromTree)
        val encrypted = s.contains("/Encrypt")
        if (encrypted) {
            return ExtractedDocument(
                text = "[FILE STATUS: encrypted — this PDF is password-protected; its text could not be read without the password.]",
                kind = "pdf", truncated = false, label = "PDF (encrypted)",
                coverage = "0 of ${if (pages > 0) pages else "?"} pages (encrypted)", status = "encrypted"
            )
        }
        val base = DocumentExtractor.extract(bytes, "x.pdf")
        if (base == null || base.text.isBlank()) {
            return ExtractedDocument(
                text = "[FILE STATUS: scanned / image-only PDF — no text layer was found" +
                    (if (pages > 0) " across $pages page${if (pages == 1) "" else "s"}" else "") +
                    ". No page could be OCR'd in this mode.]",
                kind = "pdf", truncated = false, label = "PDF (scanned)",
                coverage = if (pages > 0) "0 of $pages pages (no text layer)" else "no text layer", status = "scanned"
            )
        }
        val cov = if (pages > 0) "text layer of $pages page${if (pages == 1) "" else "s"} (pure parser)" else "text layer extracted"
        return ExtractedDocument(base.text, "pdf", base.truncated, "PDF document", cov, "ok")
    }
}

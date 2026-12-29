package app.darlex.workspace.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.darlex.workspace.DarlexPalette
import app.darlex.workspace.DarlexSettings
import kotlinx.coroutines.delay

sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
    data class Code(val lang: String, val code: String) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    object Divider : MdBlock()
    data class BulletList(val items: List<String>) : MdBlock()
    data class NumberedList(val items: List<String>) : MdBlock()
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock()
    data class Image(val alt: String, val url: String) : MdBlock()
}

private val HEADING_RE = Regex("^(#{1,6})\\s+(.*)$")
private val DIVIDER_RE = Regex("^\\s*(-{3,}|\\*{3,}|_{3,})\\s*$")
private val BULLET_RE = Regex("^\\s*[-*+]\\s+(.*)$")
private val NUMBERED_RE = Regex("^\\s*(\\d+)[.)]\\s+(.*)$")
private val IMAGE_RE = Regex("^!\\[([^\\]]*)\\]\\(([^)\\s]+)[^)]*\\)\\s*$")
private val TABLE_SEP_RE = Regex("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)+\\|?\\s*$")

private fun splitTableRow(line: String): List<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|")) s = s.substring(0, s.length - 1)
    return s.split("|").map { it.trim() }
}

fun parseMarkdown(src: String): List<MdBlock> {
    val lines = src.replace("\r\n", "\n").replace('\r', '\n').split("\n")
    val blocks = ArrayList<MdBlock>()
    var i = 0
    val para = StringBuilder()
    fun flushPara() {
        if (para.isNotEmpty()) {
            blocks.add(MdBlock.Paragraph(para.toString().trim()))
            para.clear()
        }
    }
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.startsWith("```")) {
            flushPara()
            val lang = trimmed.removePrefix("```").trim()
            val code = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                if (code.isNotEmpty()) code.append("\n")
                code.append(lines[i])
                i++
            }
            blocks.add(MdBlock.Code(lang, code.toString()))
            i++
            continue
        }
        if (trimmed.isEmpty()) {
            flushPara()
            i++
            continue
        }
        val hm = HEADING_RE.matchEntire(trimmed)
        if (hm != null) {
            flushPara()
            blocks.add(MdBlock.Heading(hm.groupValues[1].length, hm.groupValues[2].trim()))
            i++
            continue
        }
        if (DIVIDER_RE.matches(trimmed)) {
            flushPara()
            blocks.add(MdBlock.Divider)
            i++
            continue
        }
        val im = IMAGE_RE.matchEntire(trimmed)
        if (im != null) {
            flushPara()
            blocks.add(MdBlock.Image(im.groupValues[1], im.groupValues[2]))
            i++
            continue
        }
        if (trimmed.startsWith(">")) {
            flushPara()
            val q = ArrayList<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                q.add(lines[i].trim().removePrefix(">").trim())
                i++
            }
            blocks.add(MdBlock.Quote(q.joinToString("\n")))
            continue
        }
        if (BULLET_RE.matches(line)) {
            flushPara()
            val items = ArrayList<String>()
            while (i < lines.size) {
                val m = BULLET_RE.matchEntire(lines[i])
                if (m != null) {
                    items.add(m.groupValues[1]); i++
                } else break
            }
            blocks.add(MdBlock.BulletList(items))
            continue
        }
        if (NUMBERED_RE.matches(line)) {
            flushPara()
            val items = ArrayList<String>()
            while (i < lines.size) {
                val m = NUMBERED_RE.matchEntire(lines[i])
                if (m != null) {
                    items.add(m.groupValues[2]); i++
                } else break
            }
            blocks.add(MdBlock.NumberedList(items))
            continue
        }
        if (line.contains("|") && i + 1 < lines.size && TABLE_SEP_RE.matches(lines[i + 1])) {
            flushPara()
            val header = splitTableRow(line)
            i += 2
            val rows = ArrayList<List<String>>()
            while (i < lines.size && lines[i].contains("|") && lines[i].isNotBlank()) {
                rows.add(splitTableRow(lines[i]))
                i++
            }
            blocks.add(MdBlock.Table(header, rows))
            continue
        }
        if (para.isNotEmpty()) para.append("\n")
        para.append(trimmed)
        i++
    }
    flushPara()
    return blocks
}

private val INLINE_RE = Regex("`([^`]+)`|\\*\\*([^*]+)\\*\\*|__([^_]+)__|!\\[([^\\]]*)\\]\\(([^)]+)\\)|\\[([^\\]]+)\\]\\(([^)]+)\\)|\\*([^*]+)\\*|_([^_]+)_")

fun buildInline(text: String, pal: DarlexPalette): AnnotatedString {
    return buildAnnotatedString {
        var last = 0
        val linkColor = Color(pal.accent)
        val linkStyle = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        for (m in INLINE_RE.findAll(text)) {
            if (m.range.first > last) append(text.substring(last, m.range.first))
            val g = m.groupValues
            when {
                g[1].isNotEmpty() -> withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = Color(pal.bgTertiary),
                        color = Color(pal.warning)
                    )
                ) { append(g[1]) }
                g[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[2]) }
                g[3].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[3]) }
                g[4].isNotEmpty() || g[5].isNotEmpty() -> {
                    val alt = g[4].ifEmpty { "image" }
                    val url = g[5]
                    try {
                        withLink(LinkAnnotation.Url(url, linkStyle)) { append("🖼 $alt") }
                    } catch (_: Exception) { append("🖼 $alt") }
                }
                g[6].isNotEmpty() -> {
                    val label = g[6]
                    val url = g[7]
                    try {
                        withLink(LinkAnnotation.Url(url, linkStyle)) { append(label) }
                    } catch (_: Exception) { append(label) }
                }
                g[8].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[8]) }
                g[9].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[9]) }
                else -> append(m.value)
            }
            last = m.range.last + 1
        }
        if (last < text.length) append(text.substring(last))
    }
}

private val KEYWORDS = setOf(
    "fun", "val", "var", "class", "object", "interface", "if", "else", "when", "for", "while",
    "return", "import", "package", "private", "public", "protected", "internal", "override",
    "suspend", "data", "sealed", "null", "true", "false", "this", "in", "is", "as", "try",
    "catch", "finally", "throw", "new", "def", "lambda", "None", "True", "False", "from",
    "with", "yield", "async", "await", "pass", "elif", "except", "raise", "print", "const",
    "let", "function", "export", "default", "extends", "super", "typeof", "instanceof",
    "switch", "case", "break", "continue", "do", "void", "int", "float", "double", "long",
    "char", "bool", "boolean", "struct", "impl", "fn", "pub", "mut", "use", "mod", "match",
    "enum", "trait", "where", "static", "final", "abstract", "synchronized", "volatile",
    "native", "throws", "unsigned", "signed", "short", "byte", "sizeof", "typedef",
    "namespace", "template", "typename", "using", "open", "companion", "lateinit", "vararg",
    "operator", "inline", "typealias", "annotation", "inner", "out", "String", "List", "Map"
)

private val TOKEN_RE = Regex(
    "//[^\\n]*|#[^\\n]*|/\\*[\\s\\S]*?\\*/|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|\\b\\d+(?:\\.\\d+)?\\b|\\b[A-Za-z_][A-Za-z0-9_]*\\b"
)

fun highlightCode(code: String, pal: DarlexPalette): AnnotatedString {
    val base = 0xFFE6E6F0.toInt()
    val comment = 0xFF8B93A7.toInt()
    val stringColor = 0xFF3DDC97.toInt()
    val numberColor = 0xFFE9B44C.toInt()
    val keywordColor = pal.accent
    return buildAnnotatedString {
        var last = 0
        for (m in TOKEN_RE.findAll(code)) {
            if (m.range.first > last) {
                withStyle(SpanStyle(color = Color(base))) { append(code.substring(last, m.range.first)) }
            }
            val tok = m.value
            val color = when {
                tok.startsWith("//") || tok.startsWith("#") || tok.startsWith("/*") -> comment
                tok.startsWith("\"") || tok.startsWith("'") -> stringColor
                tok[0].isDigit() -> numberColor
                KEYWORDS.contains(tok) -> keywordColor
                else -> base
            }
            val weight = if (KEYWORDS.contains(tok)) FontWeight.SemiBold else FontWeight.Normal
            withStyle(SpanStyle(color = Color(color), fontWeight = weight)) { append(tok) }
            last = m.range.last + 1
        }
        if (last < code.length) {
            withStyle(SpanStyle(color = Color(base))) { append(code.substring(last)) }
        }
    }
}

@Composable
fun MarkdownText(
    text: String,
    pal: DarlexPalette,
    settings: DarlexSettings,
    modifier: Modifier = Modifier,
    onCopyCode: (String) -> Unit = {},
    onSaveCode: (String, String) -> Unit = { _, _ -> },
    onOpenImage: (String, String) -> Unit = { _, _ -> },
    baseColor: Color = Color(pal.text),
    baseSize: Float = 15f,
    // v2.9.10 — inside a chat message card the reply text must NOT sit in a SelectionContainer:
    // its text-selection pointer input is deeper in the hit path than the card's
    // combinedClickable and consumes the long press, so holding the AI card never reached
    // onLongClick. Default false for message text; copying goes through the modal's Copy action.
    selectable: Boolean = false
) {
    val blocks = remember(text, settings.markdownTables) { parseMarkdown(text) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val body: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (b in blocks) {
                    when (b) {
                        is MdBlock.Heading -> {
                            val size = when (b.level) {
                                1 -> baseSize * 1.45f
                                2 -> baseSize * 1.28f
                                3 -> baseSize * 1.15f
                                else -> baseSize * 1.05f
                            }
                            Text(
                                text = buildInline(b.text, pal),
                                color = baseColor,
                                fontSize = fsp(size),
                                fontWeight = FontWeight.Bold,
                                lineHeight = fsp(size * 1.35f)
                            )
                        }
                        is MdBlock.Paragraph -> Text(
                            text = buildInline(b.text, pal),
                            color = baseColor,
                            fontSize = fsp(baseSize),
                            lineHeight = fsp(baseSize * 1.48f)
                        )
                        is MdBlock.Quote -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(pal.bgTertiary), RoundedCornerShape(14.dp))
                        ) {
                            Box(
                                Modifier
                                    .padding(start = 0.dp)
                                    .width(3.dp)
                                    .background(Color(pal.accent))
                            )
                            Text(
                                text = buildInline(b.text, pal),
                                color = Color(pal.textMuted),
                                fontSize = fsp(baseSize * 0.95f),
                                lineHeight = fsp(baseSize * 1.4f),
                                fontStyle = FontStyle.Italic,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        MdBlock.Divider -> Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .background(Color(pal.border))
                                .size(1.dp)
                        )
                        is MdBlock.BulletList -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (item in b.items) {
                                Row(Modifier.fillMaxWidth()) {
                                    Text("•", color = Color(pal.accent), fontSize = fsp(baseSize), fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = buildInline(item, pal),
                                        color = baseColor,
                                        fontSize = fsp(baseSize),
                                        lineHeight = fsp(baseSize * 1.45f),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        is MdBlock.NumberedList -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            b.items.forEachIndexed { idx, item ->
                                Row(Modifier.fillMaxWidth()) {
                                    Text("${idx + 1}.", color = Color(pal.accent), fontSize = fsp(baseSize * 0.95f), fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = buildInline(item, pal),
                                        color = baseColor,
                                        fontSize = fsp(baseSize),
                                        lineHeight = fsp(baseSize * 1.45f),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                        is MdBlock.Image -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(pal.bgTertiary), RoundedCornerShape(16.dp))
                                .clickable { onOpenImage(b.url, b.alt) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SolarIcon(DarlexIcons.Gallery, contentDescription = null, tint = Color(pal.accent), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(b.alt.ifBlank { "Image" }, color = Color(pal.text), fontSize = fsp(13.5f), fontWeight = FontWeight.SemiBold)
                                Text(b.url, color = Color(pal.textMuted), fontSize = fsp(11.5f), maxLines = 1)
                            }
                        }
                        is MdBlock.Code -> CodeBlock(block = b, pal = pal, settings = settings, onCopyCode = onCopyCode, onSaveCode = onSaveCode)
                        is MdBlock.Table -> if (settings.markdownTables) {
                            TableBlock(b, pal)
                        } else {
                            Text(
                                text = b.header.joinToString(" | ") + "\n" + b.rows.joinToString("\n") { it.joinToString(" | ") },
                                color = baseColor,
                                fontSize = fsp(baseSize),
                                lineHeight = fsp(baseSize * 1.45f)
                            )
                        }
                    }
                }
            }
        }
        if (selectable) SelectionContainer { body() } else body()
    }
}

@Composable
private fun CodeBlock(
    block: MdBlock.Code,
    pal: DarlexPalette,
    settings: DarlexSettings,
    onCopyCode: (String) -> Unit,
    onSaveCode: (String, String) -> Unit
) {
    val lines = remember(block.code) { block.code.split("\n") }
    val canCollapse = lines.size > 14
    var expanded by remember(block.code) { mutableStateOf(!(settings.collapseCode && canCollapse)) }
    var copied by remember(block.code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1300)
            copied = false
        }
    }
    val langLabel = block.lang.trim().ifEmpty { "code" }
    val shownCode = if (!expanded && canCollapse) lines.take(14).joinToString("\n") else block.code
    val highlighted = remember(shownCode, pal.accent, pal.themeId) { highlightCode(shownCode, pal) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(pal.codeBg), RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(pal.codeHeader), RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(langLabel, color = Color(pal.textMuted), fontSize = fsp(12f), fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                onCopyCode(block.code)
                copied = true
            }, modifier = Modifier.size(36.dp)) {
                SolarIcon(
                    if (copied) DarlexIcons.Check else DarlexIcons.Copy,
                    contentDescription = "Copy code",
                    tint = if (copied) Color(pal.success) else Color(pal.textMuted),
                    modifier = Modifier.size(17.dp)
                )
            }
            IconButton(onClick = { onSaveCode(block.code, block.lang) }, modifier = Modifier.size(36.dp)) {
                SolarIcon(DarlexIcons.Download, contentDescription = "Save code", tint = Color(pal.textMuted), modifier = Modifier.size(17.dp))
            }
        }
        Text(
            text = highlighted,
            fontFamily = FontFamily.Monospace,
            fontSize = fsp(13f),
            lineHeight = fsp(19f),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(12.dp)
        )
        if (canCollapse) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(start = 4.dp)) {
                Text(
                    if (expanded) "Show less" else "Show more (${lines.size - 14} more lines)",
                    color = Color(pal.accent),
                    fontSize = fsp(12.5f)
                )
            }
        }
    }
}

@Composable
private fun TableBlock(table: MdBlock.Table, pal: DarlexPalette) {
    val cols = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(pal.bgElevated), RoundedCornerShape(14.dp))
    ) {
        Row(Modifier.fillMaxWidth().background(Color(pal.bgTertiary))) {
            for (c in 0 until cols) {
                Text(
                    text = buildInline(table.header.getOrElse(c) { "" }, pal),
                    color = Color(pal.text),
                    fontSize = fsp(13f),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).padding(8.dp)
                )
            }
        }
        table.rows.forEachIndexed { rIdx, row ->
            Box(Modifier.fillMaxWidth().background(Color(pal.bgElevated))) {
                Row(Modifier.fillMaxWidth()) {
                    for (c in 0 until cols) {
                        Text(
                            text = buildInline(row.getOrElse(c) { "" }, pal),
                            color = Color(pal.text),
                            fontSize = fsp(12.8f),
                            lineHeight = fsp(18f),
                            modifier = Modifier.weight(1f).padding(8.dp)
                        )
                    }
                }
            }
            if (rIdx < table.rows.size - 1) {
                Box(Modifier.fillMaxWidth().size(1.dp).background(Color(pal.bgTertiary)))
            }
        }
    }
}

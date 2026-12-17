package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.style.color.RgbaColor

/**
 * Sanitized DOM-less HTML parser and serializer for [WysiwygDocument].
 * Strips dangerous tags (`<script>`, `<style>`, `<iframe>`, `<object>`, `<embed>`) and
 * unsafe URL schemes (`javascript:`, `data:text/html`) without requiring any XML/DOM library.
 */
object WysiwygHtmlCodec {

    private val DANGEROUS_TAG_BLOCKS = setOf("script", "style", "iframe", "object", "embed")

    fun encode(document: WysiwygDocument): String =
        document.getBlocks().joinToString(separator = "\n") { encodeBlock(it) }

    fun decode(
        html: String,
        inlineComponentResolver: ((slotKey: String, fallback: String) -> WysiwygInlineComponent?)? = null,
        blockComponentResolver: ((slotKey: String) -> WysiwygEmbeddedComponentBlock?)? = null
    ): WysiwygDocument {
        val tokens = tokenize(html)
        val blocks = mutableListOf<WysiwygBlock>()
        var idx = 0
        var seq = 0

        fun nextId(prefix: String) = "$prefix-${seq++}"

        while (idx < tokens.size) {
            val tok = tokens[idx]
            if (tok is HtmlToken.Text) {
                val txt = decodeEntities(tok.raw).trim()
                if (txt.isNotEmpty()) {
                    blocks.add(
                        WysiwygParagraphBlock(
                            id = nextId("p"),
                            runs = listOf(WysiwygTextRun(txt))
                        )
                    )
                }
                idx++
                continue
            }
            if (tok is HtmlToken.CloseTag) {
                idx++
                continue
            }
            val open = tok as HtmlToken.OpenTag
            val tag = open.name
            when {
                tag == "hr" -> {
                    blocks.add(WysiwygDividerBlock(id = nextId("hr")))
                    idx++
                }
                tag == "div" && open.attrs["data-wysiwyg-block-slot"] != null -> {
                    val slotKey = open.attrs["data-wysiwyg-block-slot"]!!
                    val endIdx = findMatchingClose(tokens, idx, tag)
                    val block = blockComponentResolver?.invoke(slotKey) ?: WysiwygEmbeddedComponentBlock(
                        id = nextId("embed"),
                        slotKey = slotKey,
                        component = Text("[$slotKey]")
                    )
                    blocks.add(block)
                    idx = endIdx + 1
                }
                tag.length == 2 && tag[0] == 'h' && tag[1] in '1'..'6' -> {
                    val level = tag[1] - '0'
                    val endIdx = findMatchingClose(tokens, idx, tag)
                    val runs = parseInlineTokens(tokens.subList(idx + 1, endIdx), inlineComponentResolver)
                    blocks.add(WysiwygHeadingBlock(id = nextId("h$level"), level = level, runs = runs))
                    idx = endIdx + 1
                }
                tag == "p" || tag == "div" -> {
                    val endIdx = findMatchingClose(tokens, idx, tag)
                    val runs = parseInlineTokens(tokens.subList(idx + 1, endIdx), inlineComponentResolver)
                    blocks.add(WysiwygParagraphBlock(id = nextId("p"), runs = runs))
                    idx = endIdx + 1
                }
                tag == "pre" -> {
                    val endIdx = findMatchingClose(tokens, idx, tag)
                    val innerTokens = tokens.subList(idx + 1, endIdx)
                    val codeOpen = innerTokens.firstOrNull() as? HtmlToken.OpenTag
                    val lang = open.attrs["data-lang"]
                        ?: codeOpen?.attrs?.get("data-lang")
                        ?: codeOpen?.attrs?.get("class")
                            ?.split(' ')
                            ?.firstOrNull { it.startsWith("language-") }
                            ?.removePrefix("language-")
                    val codeText = innerTokens.filterIsInstance<HtmlToken.Text>().joinToString("") { decodeEntities(it.raw) }
                    blocks.add(WysiwygCodeBlock(id = nextId("code"), language = lang, text = codeText))
                    idx = endIdx + 1
                }
                tag == "blockquote" -> {
                    val endIdx = findMatchingClose(tokens, idx, tag)
                    val innerHtml = reconstructTokens(tokens.subList(idx + 1, endIdx))
                    val innerDoc = decode(innerHtml, inlineComponentResolver, blockComponentResolver)
                    blocks.add(WysiwygBlockquoteBlock(id = nextId("quote"), children = innerDoc.getBlocks()))
                    idx = endIdx + 1
                }
                tag == "ul" || tag == "ol" -> {
                    val endIdx = findMatchingClose(tokens, idx, tag)
                    val items = parseListItems(tokens.subList(idx + 1, endIdx), inlineComponentResolver)
                    val kind = when {
                        items.any { it.checked != null } -> WysiwygListKind.TASK
                        tag == "ol" -> WysiwygListKind.ORDERED
                        else -> WysiwygListKind.BULLET
                    }
                    blocks.add(WysiwygListBlock(id = nextId("list"), kind = kind, items = items))
                    idx = endIdx + 1
                }
                tag == "table" -> {
                    val endIdx = findMatchingClose(tokens, idx, tag)
                    val (headers, rows) = parseTable(tokens.subList(idx + 1, endIdx), inlineComponentResolver)
                    blocks.add(WysiwygTableBlock(id = nextId("table"), headers = headers, rows = rows))
                    idx = endIdx + 1
                }
                else -> {
                    val runs = parseInlineTokens(listOf(open), inlineComponentResolver)
                    if (runs.isNotEmpty()) {
                        blocks.add(WysiwygParagraphBlock(id = nextId("p"), runs = runs))
                    }
                    idx++
                }
            }
        }

        return WysiwygDocument(
            initialBlocks = blocks.ifEmpty { listOf(WysiwygParagraphBlock(id = "block-0")) }
        )
    }

    private fun encodeBlock(block: WysiwygBlock): String = when (block) {
        is WysiwygParagraphBlock -> "<p>${encodeInline(block.runs)}</p>"
        is WysiwygHeadingBlock -> {
            val lvl = block.clampedLevel
            "<h$lvl>${encodeInline(block.runs)}</h$lvl>"
        }
        is WysiwygCodeBlock -> {
            val langAttr = block.language?.takeIf { it.isNotBlank() }?.let { " data-lang=\"${escapeAttr(it)}\" class=\"language-${escapeAttr(it)}\"" }.orEmpty()
            "<pre><code$langAttr>${escapeHtml(block.text)}</code></pre>"
        }
        is WysiwygBlockquoteBlock -> "<blockquote>${block.children.joinToString("\n") { encodeBlock(it) }}</blockquote>"
        is WysiwygListBlock -> {
            val tag = if (block.kind == WysiwygListKind.ORDERED) "ol" else "ul"
            val itemsHtml = block.items.joinToString("") { item ->
                val prefix = if (block.kind == WysiwygListKind.TASK) {
                    val checkedAttr = if (item.checked == true) " checked" else ""
                    "<input type=\"checkbox\"$checkedAttr>"
                } else {
                    ""
                }
                "<li>$prefix${encodeInline(item.runs)}</li>"
            }
            "<$tag>$itemsHtml</$tag>"
        }
        is WysiwygTableBlock -> buildString {
            append("<table>")
            if (block.headers.isNotEmpty()) {
                append("<thead><tr>")
                for (h in block.headers) {
                    append("<th>").append(encodeInline(h.runs)).append("</th>")
                }
                append("</tr></thead>")
            }
            append("<tbody>")
            for (r in block.rows) {
                append("<tr>")
                for (c in r) {
                    append("<td>").append(encodeInline(c.runs)).append("</td>")
                }
                append("</tr>")
            }
            append("</tbody></table>")
        }
        is WysiwygDividerBlock -> "<hr>"
        is WysiwygEmbeddedComponentBlock ->
            "<div data-wysiwyg-block-slot=\"${escapeAttr(block.slotKey)}\"></div>"
    }

    private fun encodeInline(runs: List<WysiwygInlineNode>): String = buildString {
        for (node in runs) {
            when (node) {
                is WysiwygInlineComponent -> {
                    append("<span data-wysiwyg-inline-slot=\"${escapeAttr(node.slotKey)}\" data-fallback=\"${escapeAttr(node.plainTextFallback)}\"></span>")
                }
                is WysiwygTextRun -> {
                    val s = node.style
                    var out = escapeHtml(node.text)
                    val inlineCss = buildList {
                        s.foregroundColor?.let { add("color:${it.toHex(includeAlpha = it.a < 255)}") }
                        s.backgroundColor?.let { add("background-color:${it.toHex(includeAlpha = it.a < 255)}") }
                    }
                    if (inlineCss.isNotEmpty()) {
                        out = "<span style=\"${inlineCss.joinToString(";")}\">$out</span>"
                    }
                    if (s.inlineCode) out = "<code>$out</code>"
                    if (!s.linkHref.isNullOrBlank() && isSafeHref(s.linkHref)) {
                        out = "<a href=\"${escapeAttr(s.linkHref)}\">$out</a>"
                    }
                    if (s.bold) out = "<strong>$out</strong>"
                    if (s.italic) out = "<em>$out</em>"
                    if (s.strikethrough) out = "<s>$out</s>"
                    if (s.underline || s.underlineDecoration == WysiwygUnderlineStyle.SOLID) out = "<u>$out</u>"
                    append(out)
                }
            }
        }
    }

    private fun parseInlineTokens(
        tokens: List<HtmlToken>,
        inlineComponentResolver: ((slotKey: String, fallback: String) -> WysiwygInlineComponent?)?
    ): List<WysiwygInlineNode> {
        val styleStack = mutableListOf(WysiwygInlineStyle.DEFAULT)
        val out = mutableListOf<WysiwygInlineNode>()
        var i = 0
        while (i < tokens.size) {
            when (val tok = tokens[i]) {
                is HtmlToken.Text -> {
                    val decoded = decodeEntities(tok.raw)
                    if (decoded.isNotEmpty()) {
                        out.add(WysiwygTextRun(decoded, style = styleStack.last()))
                    }
                    i++
                }
                is HtmlToken.OpenTag -> {
                    if (tok.name == "br") {
                        out.add(WysiwygTextRun("\n", style = styleStack.last()))
                        i++
                    } else if (tok.name == "span" && tok.attrs["data-wysiwyg-inline-slot"] != null) {
                        val slot = tok.attrs["data-wysiwyg-inline-slot"]!!
                        val fb = tok.attrs["data-fallback"]?.ifEmpty { "\uFFFC" } ?: "\uFFFC"
                        val comp = inlineComponentResolver?.invoke(slot, fb) ?: WysiwygInlineComponent(
                            slotKey = slot,
                            component = Text(fb),
                            plainTextFallback = fb
                        )
                        out.add(comp)
                        val endIdx = findMatchingClose(tokens, i, "span")
                        i = if (tok.selfClosing) i + 1 else endIdx + 1
                    } else {
                        val nextStyle = applyOpenTagStyle(styleStack.last(), tok)
                        styleStack.add(nextStyle)
                        i++
                    }
                }
                is HtmlToken.CloseTag -> {
                    if (styleStack.size > 1) {
                        styleStack.removeAt(styleStack.lastIndex)
                    }
                    i++
                }
            }
        }
        return WysiwygDocument.normalizeRuns(out)
    }

    private fun applyOpenTagStyle(base: WysiwygInlineStyle, tag: HtmlToken.OpenTag): WysiwygInlineStyle {
        var next = base
        when (tag.name) {
            "strong", "b" -> next = next.copy(bold = true)
            "em", "i" -> next = next.copy(italic = true)
            "u" -> next = next.copy(underline = true, underlineDecoration = WysiwygUnderlineStyle.SOLID)
            "s", "del", "strike" -> next = next.copy(strikethrough = true)
            "code" -> next = next.copy(inlineCode = true)
            "a" -> {
                val href = tag.attrs["href"]?.takeIf { isSafeHref(it) }
                if (href != null) {
                    next = next.copy(
                        linkHref = href,
                        underline = true,
                        underlineDecoration = WysiwygUnderlineStyle.SOLID
                    )
                }
            }
            "span" -> {
                val styleAttr = tag.attrs["style"]
                if (!styleAttr.isNullOrBlank()) {
                    for (decl in styleAttr.split(';')) {
                        val parts = decl.split(':', limit = 2)
                        if (parts.size != 2) continue
                        val prop = parts[0].trim().lowercase()
                        val value = parts[1].trim()
                        when (prop) {
                            "color" -> RgbaColor.fromCss(value)?.let { next = next.copy(foregroundColor = it) }
                            "background-color" -> RgbaColor.fromCss(value)?.let { next = next.copy(backgroundColor = it) }
                        }
                    }
                }
            }
        }
        return next
    }

    private fun parseListItems(
        tokens: List<HtmlToken>,
        inlineComponentResolver: ((slotKey: String, fallback: String) -> WysiwygInlineComponent?)?
    ): List<WysiwygListItem> {
        val items = mutableListOf<WysiwygListItem>()
        var i = 0
        var seq = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok is HtmlToken.OpenTag && tok.name == "li") {
                val endIdx = findMatchingClose(tokens, i, "li")
                val inner = tokens.subList(i + 1, endIdx)
                val checkboxTok = inner.firstOrNull { it is HtmlToken.OpenTag && it.name == "input" && it.attrs["type"] == "checkbox" } as? HtmlToken.OpenTag
                val checked = checkboxTok?.let { "checked" in it.attrs }
                val contentTokens = if (checkboxTok != null) inner.filterNot { it === checkboxTok } else inner
                items.add(
                    WysiwygListItem(
                        id = "li-${seq++}",
                        runs = parseInlineTokens(contentTokens, inlineComponentResolver),
                        checked = checked
                    )
                )
                i = endIdx + 1
            } else {
                i++
            }
        }
        return items
    }

    private fun parseTable(
        tokens: List<HtmlToken>,
        inlineComponentResolver: ((slotKey: String, fallback: String) -> WysiwygInlineComponent?)?
    ): Pair<List<WysiwygTableCell>, List<List<WysiwygTableCell>>> {
        val headers = mutableListOf<WysiwygTableCell>()
        val rows = mutableListOf<List<WysiwygTableCell>>()
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok is HtmlToken.OpenTag && tok.name == "tr") {
                val endTr = findMatchingClose(tokens, i, "tr")
                val trInner = tokens.subList(i + 1, endTr)
                var j = 0
                var isHeaderRow = false
                val rowCells = mutableListOf<WysiwygTableCell>()
                while (j < trInner.size) {
                    val cellTok = trInner[j]
                    if (cellTok is HtmlToken.OpenTag && (cellTok.name == "th" || cellTok.name == "td")) {
                        if (cellTok.name == "th") isHeaderRow = true
                        val endCell = findMatchingClose(trInner, j, cellTok.name)
                        val runs = parseInlineTokens(trInner.subList(j + 1, endCell), inlineComponentResolver)
                        rowCells.add(WysiwygTableCell(runs = runs))
                        j = endCell + 1
                    } else {
                        j++
                    }
                }
                if (rowCells.isNotEmpty()) {
                    if (isHeaderRow && headers.isEmpty()) {
                        headers.addAll(rowCells)
                    } else {
                        rows.add(rowCells)
                    }
                }
                i = endTr + 1
            } else {
                i++
            }
        }
        return headers to rows
    }

    private sealed interface HtmlToken {
        data class Text(val raw: String) : HtmlToken
        data class OpenTag(val name: String, val attrs: Map<String, String>, val selfClosing: Boolean) : HtmlToken
        data class CloseTag(val name: String) : HtmlToken
    }

    private fun tokenize(html: String): List<HtmlToken> {
        val out = mutableListOf<HtmlToken>()
        var i = 0
        while (i < html.length) {
            val lt = html.indexOf('<', i)
            if (lt < 0) {
                out.add(HtmlToken.Text(html.substring(i)))
                break
            }
            if (lt > i) {
                out.add(HtmlToken.Text(html.substring(i, lt)))
            }
            if (html.startsWith("<!--", lt)) {
                val endComment = html.indexOf("-->", lt + 4)
                i = if (endComment >= 0) endComment + 3 else html.length
                continue
            }
            val gt = findTagEnd(html, lt + 1)
            if (gt < 0) {
                out.add(HtmlToken.Text(html.substring(lt)))
                break
            }
            val rawTag = html.substring(lt + 1, gt).trim()
            if (rawTag.startsWith("!") || rawTag.startsWith("?")) {
                i = gt + 1
                continue
            }
            if (rawTag.startsWith("/")) {
                val name = rawTag.substring(1).trim().lowercase()
                if (name.isNotEmpty() && name !in DANGEROUS_TAG_BLOCKS) {
                    out.add(HtmlToken.CloseTag(name))
                }
                i = gt + 1
                continue
            }
            if (rawTag.isNotEmpty()) {
                val cleanBody = rawTag.removeSuffix("/").trim()
                val spaceIdx = cleanBody.indexOfFirst { it.isWhitespace() }
                val name = (if (spaceIdx < 0) cleanBody else cleanBody.substring(0, spaceIdx)).lowercase()
                val selfClosing = rawTag.endsWith("/") || name == "hr" || name == "br" || name == "input"
                if (name in DANGEROUS_TAG_BLOCKS) {
                    val closeEnd = if (selfClosing) -1 else findDangerousCloseEnd(html, gt + 1, name)
                    i = if (closeEnd >= 0) closeEnd else gt + 1
                    continue
                }
                val attrsRaw = if (spaceIdx < 0) "" else cleanBody.substring(spaceIdx + 1)
                out.add(HtmlToken.OpenTag(name, parseAttributes(attrsRaw), selfClosing))
            }
            i = gt + 1
        }
        return out
    }

    private fun findTagEnd(html: String, start: Int): Int {
        var i = start
        var quote: Char? = null
        while (i < html.length) {
            val ch = html[i]
            if (quote != null) {
                if (ch == quote) {
                    quote = null
                }
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '>' -> return i
                }
            }
            i++
        }
        return -1
    }

    private fun findDangerousCloseEnd(html: String, start: Int, tagName: String): Int {
        var i = start
        while (i < html.length) {
            val lt = html.indexOf('<', i)
            if (lt < 0) return -1
            if (lt + 1 < html.length && html[lt + 1] == '/') {
                val gt = html.indexOf('>', lt + 2)
                if (gt < 0) return -1
                val closeName = html.substring(lt + 2, gt).trim().lowercase()
                if (closeName == tagName) {
                    return gt + 1
                }
                i = gt + 1
            } else {
                i = lt + 1
            }
        }
        return -1
    }

    private fun parseAttributes(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val attrs = linkedMapOf<String, String>()
        var i = 0
        while (i < raw.length) {
            while (i < raw.length && raw[i].isWhitespace()) i++
            if (i >= raw.length) break
            val nameStart = i
            while (i < raw.length && !raw[i].isWhitespace() && raw[i] != '=') i++
            val name = raw.substring(nameStart, i).lowercase()
            while (i < raw.length && raw[i].isWhitespace()) i++
            var value = ""
            if (i < raw.length && raw[i] == '=') {
                i++
                while (i < raw.length && raw[i].isWhitespace()) i++
                if (i < raw.length && (raw[i] == '"' || raw[i] == '\'')) {
                    val quote = raw[i++]
                    val valStart = i
                    while (i < raw.length && raw[i] != quote) i++
                    value = decodeEntities(raw.substring(valStart, i))
                    if (i < raw.length) i++
                } else {
                    val valStart = i
                    while (i < raw.length && !raw[i].isWhitespace()) i++
                    value = decodeEntities(raw.substring(valStart, i))
                }
            }
            if (name.isNotEmpty() && !name.startsWith("on")) {
                attrs[name] = value
            }
        }
        return attrs
    }

    private fun findMatchingClose(tokens: List<HtmlToken>, openIndex: Int, tagName: String): Int {
        val openTok = tokens[openIndex] as? HtmlToken.OpenTag
        if (openTok?.selfClosing == true) return openIndex
        var depth = 1
        var i = openIndex + 1
        while (i < tokens.size) {
            when (val tok = tokens[i]) {
                is HtmlToken.OpenTag -> if (tok.name == tagName && !tok.selfClosing) depth++
                is HtmlToken.CloseTag -> if (tok.name == tagName) {
                    depth--
                    if (depth == 0) return i
                }
                is HtmlToken.Text -> {}
            }
            i++
        }
        return tokens.lastIndex
    }

    private fun reconstructTokens(tokens: List<HtmlToken>): String = buildString {
        for (tok in tokens) {
            when (tok) {
                is HtmlToken.Text -> append(tok.raw)
                is HtmlToken.OpenTag -> {
                    append('<').append(tok.name)
                    for ((k, v) in tok.attrs) {
                        append(' ').append(k).append("=\"").append(escapeAttr(v)).append('"')
                    }
                    if (tok.selfClosing) append('/')
                    append('>')
                }
                is HtmlToken.CloseTag -> append("</").append(tok.name).append('>')
            }
        }
    }

    private fun isSafeHref(href: String): Boolean {
        val lower = href.trim().lowercase()
        return !lower.startsWith("javascript:") &&
            !lower.startsWith("vbscript:") &&
            !lower.startsWith("data:text/html")
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun escapeAttr(raw: String): String = escapeHtml(raw)
        .replace("\"", "&quot;")

    private fun decodeEntities(raw: String): String = raw
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
}

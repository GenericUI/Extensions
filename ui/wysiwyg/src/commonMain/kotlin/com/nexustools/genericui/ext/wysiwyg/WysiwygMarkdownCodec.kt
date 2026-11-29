package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.typography.Text

/**
 * Lossless CommonMark / GFM Markdown parser and serializer for [WysiwygDocument].
 */
object WysiwygMarkdownCodec {

    fun encode(document: WysiwygDocument): String =
        document.getBlocks().joinToString(separator = "\n\n") { encodeBlock(it) }

    fun decode(
        markdown: String,
        inlineComponentResolver: ((slotKey: String, fallback: String) -> WysiwygInlineComponent?)? = null,
        blockComponentResolver: ((slotKey: String) -> WysiwygEmbeddedComponentBlock?)? = null
    ): WysiwygDocument {
        val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        val blocks = mutableListOf<WysiwygBlock>()
        var idx = 0
        var blockSeq = 0

        fun nextId(prefix: String) = "$prefix-${blockSeq++}"

        while (idx < lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                idx++
                continue
            }

            // Embedded block placeholder comment: <!-- wysiwyg:block slot="key" -->
            val blockSlotMatch = BLOCK_COMMENT_REGEX.matchEntire(trimmed)
            if (blockSlotMatch != null) {
                val slotKey = blockSlotMatch.groupValues[1]
                val resolved = blockComponentResolver?.invoke(slotKey)
                if (resolved != null) {
                    blocks.add(resolved)
                } else {
                    blocks.add(
                        WysiwygEmbeddedComponentBlock(
                            id = nextId("embed"),
                            slotKey = slotKey,
                            component = Text("[$slotKey]")
                        )
                    )
                }
                idx++
                continue
            }

            // Fenced code block ```lang
            if (trimmed.startsWith("```")) {
                val lang = trimmed.removePrefix("```").trim().takeIf { it.isNotEmpty() }
                idx++
                val codeLines = mutableListOf<String>()
                while (idx < lines.size && !lines[idx].trim().startsWith("```")) {
                    codeLines.add(lines[idx])
                    idx++
                }
                if (idx < lines.size) idx++ // consume closing ```
                blocks.add(
                    WysiwygCodeBlock(
                        id = nextId("code"),
                        language = lang,
                        text = codeLines.joinToString("\n")
                    )
                )
                continue
            }

            // Horizontal divider
            if (DIVIDER_REGEX.matches(trimmed)) {
                blocks.add(WysiwygDividerBlock(id = nextId("hr")))
                idx++
                continue
            }

            // Heading #..######
            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length.coerceIn(1, 6)
                val body = headingMatch.groupValues[2]
                blocks.add(
                    WysiwygHeadingBlock(
                        id = nextId("h$level"),
                        level = level,
                        runs = decodeInline(body, inlineComponentResolver)
                    )
                )
                idx++
                continue
            }

            // Blockquote > ...
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (idx < lines.size && lines[idx].trim().startsWith(">")) {
                    quoteLines.add(lines[idx].trim().removePrefix(">").removePrefix(" "))
                    idx++
                }
                val innerDoc = decode(quoteLines.joinToString("\n"), inlineComponentResolver, blockComponentResolver)
                blocks.add(
                    WysiwygBlockquoteBlock(
                        id = nextId("quote"),
                        children = innerDoc.getBlocks()
                    )
                )
                continue
            }

            // GFM Table
            if (trimmed.startsWith("|") && idx + 1 < lines.size && TABLE_SEP_REGEX.matches(lines[idx + 1].trim())) {
                val headers = parseTableRow(trimmed, inlineComponentResolver)
                idx += 2
                val bodyRows = mutableListOf<List<WysiwygTableCell>>()
                while (idx < lines.size && lines[idx].trim().startsWith("|")) {
                    bodyRows.add(parseTableRow(lines[idx].trim(), inlineComponentResolver))
                    idx++
                }
                blocks.add(
                    WysiwygTableBlock(
                        id = nextId("table"),
                        headers = headers,
                        rows = bodyRows
                    )
                )
                continue
            }

            // Lists (Task, Bullet, Ordered)
            val listInfo = matchListLine(line)
            if (listInfo != null) {
                val (kind, startNum, _) = listInfo
                val items = mutableListOf<WysiwygListItem>()
                var itemSeq = 0
                while (idx < lines.size) {
                    val m = matchListLine(lines[idx]) ?: break
                    if (m.first != kind && !(kind == WysiwygListKind.BULLET && m.first == WysiwygListKind.TASK)) {
                        break
                    }
                    items.add(
                        WysiwygListItem(
                            id = nextId("li-${itemSeq++}"),
                            runs = decodeInline(m.third, inlineComponentResolver),
                            checked = if (m.first == WysiwygListKind.TASK) {
                                lines[idx].trimStart().startsWith("- [x]", ignoreCase = true) ||
                                    lines[idx].trimStart().startsWith("* [x]", ignoreCase = true)
                            } else {
                                null
                            }
                        )
                    )
                    idx++
                }
                val finalKind = if (items.any { it.checked != null }) WysiwygListKind.TASK else kind
                blocks.add(
                    WysiwygListBlock(
                        id = nextId("list"),
                        kind = finalKind,
                        items = items,
                        startNumber = startNum
                    )
                )
                continue
            }

            // Paragraph (collect consecutive plain lines)
            val paraLines = mutableListOf<String>()
            while (idx < lines.size) {
                val cur = lines[idx]
                val curTrim = cur.trim()
                if (curTrim.isEmpty() ||
                    curTrim.startsWith("```") ||
                    DIVIDER_REGEX.matches(curTrim) ||
                    HEADING_REGEX.matches(curTrim) ||
                    curTrim.startsWith(">") ||
                    matchListLine(cur) != null ||
                    BLOCK_COMMENT_REGEX.matches(curTrim)
                ) {
                    break
                }
                paraLines.add(cur)
                idx++
            }
            blocks.add(
                WysiwygParagraphBlock(
                    id = nextId("p"),
                    runs = decodeInline(paraLines.joinToString("\n"), inlineComponentResolver)
                )
            )
        }

        return WysiwygDocument(
            initialBlocks = blocks.ifEmpty { listOf(WysiwygParagraphBlock(id = "block-0")) }
        )
    }

    private fun encodeBlock(block: WysiwygBlock): String = when (block) {
        is WysiwygParagraphBlock -> encodeInline(block.runs)
        is WysiwygHeadingBlock -> "${"#".repeat(block.clampedLevel)} ${encodeInline(block.runs)}"
        is WysiwygCodeBlock -> buildString {
            append("```")
            if (!block.language.isNullOrBlank()) append(block.language)
            append('\n')
            append(block.text)
            append("\n```")
        }
        is WysiwygBlockquoteBlock -> block.children.joinToString("\n") { child ->
            encodeBlock(child).lines().joinToString("\n") { line -> "> $line" }
        }
        is WysiwygListBlock -> block.items.mapIndexed { idx, item ->
            val prefix = when (block.kind) {
                WysiwygListKind.BULLET -> "- "
                WysiwygListKind.ORDERED -> "${block.startNumber + idx}. "
                WysiwygListKind.TASK -> if (item.checked == true) "- [x] " else "- [ ] "
            }
            prefix + encodeInline(item.runs)
        }.joinToString("\n")
        is WysiwygTableBlock -> buildString {
            val cols = maxOf(block.headers.size, block.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
            val headerRow = (0 until cols).map { i -> block.headers.getOrNull(i)?.let { encodeInline(it.runs) }.orEmpty() }
            append("| ").append(headerRow.joinToString(" | ")).append(" |\n")
            append("| ").append((0 until cols).joinToString(" | ") { "---" }).append(" |")
            for (r in block.rows) {
                val cells = (0 until cols).map { i -> r.getOrNull(i)?.let { encodeInline(it.runs) }.orEmpty() }
                append("\n| ").append(cells.joinToString(" | ")).append(" |")
            }
        }
        is WysiwygDividerBlock -> "---"
        is WysiwygEmbeddedComponentBlock -> "<!-- wysiwyg:block slot=\"${escapeAttr(block.slotKey)}\" -->"
    }

    private fun encodeInline(runs: List<WysiwygInlineNode>): String = buildString {
        for (node in runs) {
            when (node) {
                is WysiwygInlineComponent -> {
                    val key = escapeAttr(node.slotKey)
                    val fb = escapeAttr(node.plainTextFallback)
                    append("<!-- wysiwyg:inline slot=\"$key\" fallback=\"$fb\" -->")
                }
                is WysiwygTextRun -> {
                    val s = node.style
                    var out = node.text
                    if (s.inlineCode) {
                        out = "`$out`"
                    } else {
                        if (!s.linkHref.isNullOrBlank()) {
                            out = "[$out](${s.linkHref})"
                        }
                        if (s.bold) {
                            out = "**$out**"
                        }
                        if (s.italic) {
                            out = "*$out*"
                        }
                        if (s.strikethrough) {
                            out = "~~$out~~"
                        }
                        if (s.underline || s.underlineDecoration == WysiwygUnderlineStyle.SOLID) {
                            out = "<u>$out</u>"
                        }
                    }
                    append(out)
                }
            }
        }
    }

    internal fun decodeInline(
        text: String,
        inlineComponentResolver: ((slotKey: String, fallback: String) -> WysiwygInlineComponent?)? = null,
        inheritedStyle: WysiwygInlineStyle = WysiwygInlineStyle.DEFAULT
    ): List<WysiwygInlineNode> {
        if (text.isEmpty()) return emptyList()
        val out = mutableListOf<WysiwygInlineNode>()
        var i = 0
        val plainBuf = StringBuilder()

        fun flushPlain() {
            if (plainBuf.isNotEmpty()) {
                out.add(WysiwygTextRun(plainBuf.toString(), style = inheritedStyle))
                plainBuf.clear()
            }
        }

        while (i < text.length) {
            // Inline component comment
            if (text.startsWith("<!-- wysiwyg:inline", i)) {
                val endIdx = text.indexOf("-->", i)
                if (endIdx > i) {
                    val tag = text.substring(i, endIdx + 3)
                    val m = INLINE_COMMENT_REGEX.matchEntire(tag.trim())
                    if (m != null) {
                        flushPlain()
                        val slot = m.groupValues[1]
                        val fb = m.groupValues[2].ifEmpty { "\uFFFC" }
                        val comp = inlineComponentResolver?.invoke(slot, fb) ?: WysiwygInlineComponent(
                            slotKey = slot,
                            component = Text(fb),
                            plainTextFallback = fb
                        )
                        out.add(comp)
                        i = endIdx + 3
                        continue
                    }
                }
            }

            // Inline code `...`
            if (text[i] == '`') {
                val close = text.indexOf('`', i + 1)
                if (close > i + 1) {
                    flushPlain()
                    out.add(
                        WysiwygTextRun(
                            text = text.substring(i + 1, close),
                            style = inheritedStyle.copy(inlineCode = true)
                        )
                    )
                    i = close + 1
                    continue
                }
            }

            // Underline <u>...</u>
            if (text.startsWith("<u>", i)) {
                val close = text.indexOf("</u>", i + 3)
                if (close >= i + 3) {
                    flushPlain()
                    out.addAll(
                        decodeInline(
                            text = text.substring(i + 3, close),
                            inlineComponentResolver = inlineComponentResolver,
                            inheritedStyle = inheritedStyle.copy(
                                underline = true,
                                underlineDecoration = WysiwygUnderlineStyle.SOLID
                            )
                        )
                    )
                    i = close + 4
                    continue
                }
            }

            // Strikethrough ~~...~~
            if (text.startsWith("~~", i)) {
                val close = text.indexOf("~~", i + 2)
                if (close > i + 2) {
                    flushPlain()
                    out.addAll(
                        decodeInline(
                            text = text.substring(i + 2, close),
                            inlineComponentResolver = inlineComponentResolver,
                            inheritedStyle = inheritedStyle.copy(strikethrough = true)
                        )
                    )
                    i = close + 2
                    continue
                }
            }

            // Bold + Italic ***...***
            if (text.startsWith("***", i)) {
                val close = text.indexOf("***", i + 3)
                if (close > i + 3) {
                    flushPlain()
                    out.addAll(
                        decodeInline(
                            text = text.substring(i + 3, close),
                            inlineComponentResolver = inlineComponentResolver,
                            inheritedStyle = inheritedStyle.copy(bold = true, italic = true)
                        )
                    )
                    i = close + 3
                    continue
                }
            }

            // Bold **...** or __...__
            if (text.startsWith("**", i) || text.startsWith("__", i)) {
                val delim = text.substring(i, i + 2)
                val close = text.indexOf(delim, i + 2)
                if (close > i + 2) {
                    flushPlain()
                    out.addAll(
                        decodeInline(
                            text = text.substring(i + 2, close),
                            inlineComponentResolver = inlineComponentResolver,
                            inheritedStyle = inheritedStyle.copy(bold = true)
                        )
                    )
                    i = close + 2
                    continue
                }
            }

            // Italic *...*
            if (text[i] == '*' && !(i + 1 < text.length && text[i + 1] == '*')) {
                val close = text.indexOf('*', i + 1)
                if (close > i + 1) {
                    flushPlain()
                    out.addAll(
                        decodeInline(
                            text = text.substring(i + 1, close),
                            inlineComponentResolver = inlineComponentResolver,
                            inheritedStyle = inheritedStyle.copy(italic = true)
                        )
                    )
                    i = close + 1
                    continue
                }
            }

            // Link [label](href)
            if (text[i] == '[') {
                val closeBracket = text.indexOf(']', i + 1)
                if (closeBracket > i && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = text.substring(i + 1, closeBracket)
                        val href = text.substring(closeBracket + 2, closeParen).trim()
                        flushPlain()
                        out.addAll(
                            decodeInline(
                                text = label,
                                inlineComponentResolver = inlineComponentResolver,
                                inheritedStyle = inheritedStyle.copy(
                                    linkHref = href,
                                    underline = true,
                                    underlineDecoration = WysiwygUnderlineStyle.SOLID
                                )
                            )
                        )
                        i = closeParen + 1
                        continue
                    }
                }
            }

            plainBuf.append(text[i])
            i++
        }
        flushPlain()
        return WysiwygDocument.normalizeRuns(out)
    }

    private fun parseTableRow(
        line: String,
        inlineComponentResolver: ((slotKey: String, fallback: String) -> WysiwygInlineComponent?)?
    ): List<WysiwygTableCell> {
        val inner = line.trim().removePrefix("|").removeSuffix("|")
        return inner.split('|').map { rawCell ->
            WysiwygTableCell(runs = decodeInline(rawCell.trim(), inlineComponentResolver))
        }
    }

    private fun matchListLine(line: String): Triple<WysiwygListKind, Int, String>? {
        val trimmed = line.trimStart()
        val taskMatch = TASK_LIST_REGEX.matchEntire(trimmed)
        if (taskMatch != null) {
            return Triple(WysiwygListKind.TASK, 1, taskMatch.groupValues[2])
        }
        val bulletMatch = BULLET_LIST_REGEX.matchEntire(trimmed)
        if (bulletMatch != null) {
            return Triple(WysiwygListKind.BULLET, 1, bulletMatch.groupValues[1])
        }
        val orderedMatch = ORDERED_LIST_REGEX.matchEntire(trimmed)
        if (orderedMatch != null) {
            val startNum = orderedMatch.groupValues[1].toIntOrNull() ?: 1
            return Triple(WysiwygListKind.ORDERED, startNum, orderedMatch.groupValues[2])
        }
        return null
    }

    private fun escapeAttr(raw: String): String =
        raw.replace("\"", "&quot;")

    private val HEADING_REGEX = Regex("^(#{1,6})\\s+(.*)$")
    private val DIVIDER_REGEX = Regex("^(?:-{3,}|\\*{3,}|_{3,})$")
    private val TASK_LIST_REGEX = Regex("^[-*]\\s+\\[([ xX])]\\s+(.*)$")
    private val BULLET_LIST_REGEX = Regex("^[-*+]\\s+(.*)$")
    private val ORDERED_LIST_REGEX = Regex("^(\\d+)\\.\\s+(.*)$")
    private val TABLE_SEP_REGEX = Regex("^\\|(?:\\s*:?-{3,}:?\\s*\\|)+$")
    private val BLOCK_COMMENT_REGEX = Regex("^<!--\\s*wysiwyg:block\\s+slot=\"([^\"]*)\"\\s*-->$")
    private val INLINE_COMMENT_REGEX = Regex("^<!--\\s*wysiwyg:inline\\s+slot=\"([^\"]*)\"\\s+fallback=\"([^\"]*)\"\\s*-->$")
}

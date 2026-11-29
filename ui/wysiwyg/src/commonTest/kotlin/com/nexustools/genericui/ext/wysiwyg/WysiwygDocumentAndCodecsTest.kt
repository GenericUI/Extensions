package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wysiwygDocumentAndCodecsSuite: JestSuiteNode = jestSuite("WysiwygDocumentAndCodecsTest") {

    it("testDocumentTransactionsAndUndoRedo") {
        val doc = WysiwygDocument()
        expect(doc.getText()).toEqual("")

        doc.applyTransaction(WysiwygTransaction.InsertText(WysiwygDocPosition(0, 0), "Hello"))
        doc.applyTransaction(WysiwygTransaction.InsertText(WysiwygDocPosition(0, 5), " World"))
        expect(doc.getText()).toEqual("Hello World")
        expect(doc.selection.focus).toEqual(WysiwygDocPosition(0, 11))

        // Insert newline splits paragraph into 2 blocks
        doc.applyTransaction(WysiwygTransaction.InsertText(WysiwygDocPosition(0, 5), "\n"))
        expect(doc.blockCount).toEqual(2)
        expect(doc.getLineText(0)).toEqual("Hello")
        expect(doc.getLineText(1)).toEqual(" World")

        // Toggle bold on "World" in block 1
        doc.applyTransaction(
            WysiwygTransaction.ToggleMark(
                range = WysiwygSelection(WysiwygDocPosition(1, 1), WysiwygDocPosition(1, 6)),
                applyStyle = { s, all -> s.copy(bold = !all) },
                hasMark = { it.bold }
            )
        )
        val block1 = doc.getBlock(1) as WysiwygParagraphBlock
        expect(block1.runs.size).toEqual(2)
        expect((block1.runs[0] as WysiwygTextRun).text).toEqual(" ")
        expect((block1.runs[1] as WysiwygTextRun).style.bold).toBe(true)

        // Undo restores pre-bold state, redo re-applies bold
        expect(doc.undo()).toBe(true)
        val afterUndo = doc.getBlock(1) as WysiwygParagraphBlock
        expect(afterUndo.runs.size).toEqual(1)
        expect((afterUndo.runs[0] as WysiwygTextRun).style.bold).toBe(false)

        expect(doc.redo()).toBe(true)
        val afterRedo = doc.getBlock(1) as WysiwygParagraphBlock
        expect((afterRedo.runs[1] as WysiwygTextRun).style.bold).toBe(true)

        // Delete across block boundary merges blocks back
        doc.applyTransaction(
            WysiwygTransaction.DeleteRange(
                WysiwygSelection(WysiwygDocPosition(0, 5), WysiwygDocPosition(1, 0))
            )
        )
        expect(doc.blockCount).toEqual(1)
        expect(doc.getText()).toEqual("Hello World")
    }

    it("testSpanMergerSplitsOverlappingDecorationsStylesSelectionAndInlineComponents") {
        val chip = WysiwygInlineComponent(
            slotKey = "mention-1",
            component = Badge("@alice")
        )
        val runs = listOf(
            WysiwygTextRun("https://", WysiwygInlineStyle(bold = true)),
            WysiwygTextRun("example.com/path"),
            chip
        )
        val decorations = listOf(
            WysiwygDecorationSpan(
                startOffset = 0,
                endOffset = 8,
                style = WysiwygInlineStyle(foregroundColor = RgbaColor(142, 145, 143)),
                cssClass = "wysiwyg-url-muted",
                priority = 1
            ),
            WysiwygDecorationSpan(
                startOffset = 8,
                endOffset = 19,
                style = WysiwygInlineStyle(foregroundColor = RgbaColor(232, 234, 237)),
                cssClass = "wysiwyg-url-host",
                priority = 1
            ),
            WysiwygDecorationSpan(
                startOffset = 15,
                endOffset = 24,
                style = WysiwygInlineStyle(
                    underlineDecoration = WysiwygUnderlineStyle.WAVY,
                    underlineColor = RgbaColor(239, 68, 68)
                ),
                cssClass = "wysiwyg-underline-wavy-error",
                priority = 2,
                tooltipText = "Check path"
            )
        )

        val merged = WysiwygSpanMerger.merge(
            runs = runs,
            decorations = decorations,
            selectionRange = 10..16, // chars 10..16 inclusive -> [10, 17)
            caretOffset = null
        )

        val textSegs = merged.filterIsInstance<WysiwygMergedSegment.TextSegment>()
        expect(textSegs.joinToString("") { it.text }).toEqual("https://example.com/path")
        expect(textSegs.first().style.bold).toBe(true)
        expect(textSegs.first().cssClasses.contains("wysiwyg-url-muted")).toBe(true)

        // Selection boundary split inside host & overlap with wavy diagnostic
        expect(textSegs.any { it.isSelected && it.cssClasses.contains("wysiwyg-url-host") }).toBe(true)
        expect(textSegs.any { it.style.underlineDecoration == WysiwygUnderlineStyle.WAVY && it.tooltipText == "Check path" }).toBe(true)

        val compSegs = merged.filterIsInstance<WysiwygMergedSegment.ComponentSegment>()
        expect(compSegs.size).toEqual(1)
        expect(compSegs.first().component.slotKey).toEqual("mention-1")

        // Inline component replacement decoration (code fold "...")
        val foldBtn = StyledButton("...")
        val folded = WysiwygSpanMerger.merge(
            runs = listOf(WysiwygTextRun("fun demo() { println(1) }")),
            decorations = listOf(
                WysiwygDecorationSpan(
                    startOffset = 11,
                    endOffset = 25,
                    inlineComponent = WysiwygInlineComponent(slotKey = "fold-0", component = foldBtn, plainTextFallback = "...")
                )
            )
        )
        expect(folded.filterIsInstance<WysiwygMergedSegment.TextSegment>().joinToString("") { it.text })
            .toEqual("fun demo() ")
        expect(folded.filterIsInstance<WysiwygMergedSegment.ComponentSegment>().single().component.slotKey)
            .toEqual("fold-0")
    }

    it("testMarkdownCodecLosslessRoundTripWithBlocksAndInlineComponents") {
        val badge = WysiwygInlineComponent(slotKey = "tag-1", component = Badge("v2"), plainTextFallback = "v2")
        val card = WysiwygEmbeddedComponentBlock(id = "embed-1", slotKey = "callout-card", component = Badge("Note"))

        val doc = WysiwygDocument(
            initialBlocks = listOf(
                WysiwygHeadingBlock("h1", 2, listOf(WysiwygTextRun("Title "), badge)),
                WysiwygParagraphBlock(
                    "p1",
                    listOf(
                        WysiwygTextRun("Plain "),
                        WysiwygTextRun("bold", WysiwygInlineStyle(bold = true)),
                        WysiwygTextRun(" "),
                        WysiwygTextRun("italic", WysiwygInlineStyle(italic = true)),
                        WysiwygTextRun(" "),
                        WysiwygTextRun("code", WysiwygInlineStyle(inlineCode = true)),
                        WysiwygTextRun(" "),
                        WysiwygTextRun("link", WysiwygInlineStyle(linkHref = "https://example.com", underline = true, underlineDecoration = WysiwygUnderlineStyle.SOLID))
                    )
                ),
                WysiwygListBlock(
                    "l1",
                    WysiwygListKind.TASK,
                    listOf(
                        WysiwygListItem("li1", listOf(WysiwygTextRun("Done")), checked = true),
                        WysiwygListItem("li2", listOf(WysiwygTextRun("Todo")), checked = false)
                    )
                ),
                WysiwygCodeBlock("c1", "kotlin", "val x = 42"),
                WysiwygBlockquoteBlock("q1", listOf(WysiwygParagraphBlock("qp1", listOf(WysiwygTextRun("Quoted"))))),
                WysiwygTableBlock(
                    "t1",
                    headers = listOf(WysiwygTableCell(listOf(WysiwygTextRun("Col A"))), WysiwygTableCell(listOf(WysiwygTextRun("Col B")))),
                    rows = listOf(listOf(WysiwygTableCell(listOf(WysiwygTextRun("1"))), WysiwygTableCell(listOf(WysiwygTextRun("2")))))
                ),
                WysiwygDividerBlock("hr1"),
                card
            )
        )

        val md = WysiwygMarkdownCodec.encode(doc)
        expect(md.contains("## Title")).toBe(true)
        expect(md.contains("```kotlin")).toBe(true)
        expect(md.contains("- [x] Done")).toBe(true)
        expect(md.contains("> Quoted")).toBe(true)
        expect(md.contains("| Col A | Col B |")).toBe(true)

        val decoded = WysiwygMarkdownCodec.decode(
            markdown = md,
            inlineComponentResolver = { slot, fb ->
                if (slot == "tag-1") WysiwygInlineComponent(slot, Badge(fb), fb) else null
            },
            blockComponentResolver = { slot ->
                if (slot == "callout-card") WysiwygEmbeddedComponentBlock("embed-restored", slot, Badge("Note")) else null
            }
        )
        expect(decoded.blockCount).toEqual(8)
        val decodedH = decoded.getBlock(0) as WysiwygHeadingBlock
        expect(decodedH.clampedLevel).toEqual(2)
        expect(decodedH.runs.any { it is WysiwygInlineComponent && it.slotKey == "tag-1" }).toBe(true)

        val decodedP = decoded.getBlock(1) as WysiwygParagraphBlock
        expect(decodedP.runs.any { it is WysiwygTextRun && it.text == "bold" && it.style.bold }).toBe(true)
        expect(decodedP.runs.any { it is WysiwygTextRun && it.text == "italic" && it.style.italic }).toBe(true)
        expect(decodedP.runs.any { it is WysiwygTextRun && it.text == "code" && it.style.inlineCode }).toBe(true)
        expect(decodedP.runs.any { it is WysiwygTextRun && it.text == "link" && it.style.linkHref == "https://example.com" }).toBe(true)

        val decodedList = decoded.getBlock(2) as WysiwygListBlock
        expect(decodedList.kind).toEqual(WysiwygListKind.TASK)
        expect(decodedList.items[0].checked).toEqual(true)
        expect(decodedList.items[1].checked).toEqual(false)

        val decodedCode = decoded.getBlock(3) as WysiwygCodeBlock
        expect(decodedCode.language).toEqual("kotlin")
        expect(decodedCode.text).toEqual("val x = 42")

        val decodedEmbed = decoded.getBlock(7) as WysiwygEmbeddedComponentBlock
        expect(decodedEmbed.slotKey).toEqual("callout-card")
    }

    it("testHtmlCodecSanitizesUnsafeMarkupAndRoundTripsRichDocument") {
        val dirtyHtml = """
            <h1>Welcome</h1>
            <script>alert('xss')</script>
            <p>Click <a href="javascript:alert(1)">bad</a> or <a href="https://example.org" onclick="evil()">good</a> and <strong>bold</strong> <em>ital</em></p>
            <ul><li><input type="checkbox" checked>Task 1</li></ul>
            <hr>
            <div data-wysiwyg-block-slot="chart-1"></div>
        """.trimIndent()

        val decoded = WysiwygHtmlCodec.decode(dirtyHtml)
        val encoded = WysiwygHtmlCodec.encode(decoded)

        expect(encoded.contains("<script>")).toBe(false)
        expect(encoded.contains("javascript:")).toBe(false)
        expect(encoded.contains("onclick")).toBe(false)
        expect(encoded.contains("<h1>Welcome</h1>")).toBe(true)
        expect(encoded.contains("https://example.org")).toBe(true)
        expect(encoded.contains("<strong>bold</strong>")).toBe(true)
        expect(encoded.contains("<em>ital</em>")).toBe(true)
        expect(encoded.contains("<hr>")).toBe(true)
        expect(encoded.contains("data-wysiwyg-block-slot=\"chart-1\"")).toBe(true)

        val roundTripped = WysiwygHtmlCodec.decode(encoded)
        expect(roundTripped.blockCount).toEqual(decoded.blockCount)
    }
}

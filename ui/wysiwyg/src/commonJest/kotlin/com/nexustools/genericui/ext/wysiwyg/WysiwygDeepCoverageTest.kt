package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.form.CheckBox
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class InspectableWysiwygEditor(
    initialText: String = "",
    mode: WysiwygEditMode = WysiwygEditMode.USER_STYLED,
    focusStyleMode: WysiwygFocusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY
) : WysiwygEditor(
    initialText = initialText,
    mode = mode,
    focusStyleMode = focusStyleMode
) {
    fun inspectCompositeChildren() = compositeChildren
}

@JestSuite
val wysiwygDeepCoverageSuite: JestSuiteNode = jestSuite("WysiwygDeepCoverageTest") {

    it("covers WysiwygDocument transactions across code blocks, lists, alignment, inline components, and history", timeoutMs = 15_000L) {
        val badge = Badge("@alice")
        val inlineComp = WysiwygInlineComponent(slotKey = "mention", component = badge, plainTextFallback = "@alice")
        val embedBlock = WysiwygEmbeddedComponentBlock(id = "e0", slotKey = "card", component = Text("Card"))
        val codeBlock = WysiwygCodeBlock(id = "c0", language = "kt", text = "val x = 1")
        val listBlock = WysiwygListBlock(
            id = "l0",
            kind = WysiwygListKind.TASK,
            items = listOf(
                WysiwygListItem(id = "i0", runs = listOf(WysiwygTextRun("first"), inlineComp), checked = true),
                WysiwygListItem(id = "i1", runs = listOf(WysiwygTextRun("second")), checked = false)
            )
        )
        val quoteBlock = WysiwygBlockquoteBlock(
            id = "q0",
            children = listOf(WysiwygParagraphBlock(id = "qp0", runs = listOf(WysiwygTextRun("quoted"))))
        )
        val tableBlock = WysiwygTableBlock(
            id = "t0",
            headers = listOf(WysiwygTableCell(listOf(WysiwygTextRun("H1")))),
            rows = listOf(listOf(WysiwygTableCell(listOf(WysiwygTextRun("R1")))))
        )
        val emptyTable = WysiwygTableBlock(id = "t1")
        val divider = WysiwygDividerBlock(id = "d0")

        val doc = WysiwygDocument(
            initialBlocks = listOf(codeBlock, listBlock, quoteBlock, tableBlock, divider, embedBlock, emptyTable)
        )
        expect(doc.getLineCount()).toEqual(7)
        doc.plainText = "alpha\nbeta"
        expect(doc.plainText).toEqual("alpha\nbeta")

        // ReplaceBlocks with empty list creates default empty paragraph, then non-empty restores rich blocks
        doc.applyTransaction(WysiwygTransaction.ReplaceBlocks(emptyList()))
        expect(doc.blockCount).toEqual(1)
        doc.applyTransaction(
            WysiwygTransaction.ReplaceBlocks(
                blocks = listOf(codeBlock, listBlock, quoteBlock, tableBlock, divider, embedBlock, emptyTable),
                selection = WysiwygSelection.collapsed(WysiwygDocPosition(0, 4))
            )
        )
        expect(doc.blockCount).toEqual(7)

        // Insert & delete inside WysiwygCodeBlock + empty insert/delete
        doc.applyTransaction(WysiwygTransaction.InsertText(WysiwygDocPosition(0, 4), "y = 2; "))
        expect(doc.getLineText(0)).toEqual("val y = 2; x = 1")
        doc.applyTransaction(WysiwygTransaction.InsertText(WysiwygDocPosition(0, 0), ""))
        doc.applyTransaction(
            WysiwygTransaction.DeleteRange(
                WysiwygSelection(WysiwygDocPosition(0, 4), WysiwygDocPosition(0, 11))
            )
        )
        expect(doc.getLineText(0)).toEqual("val x = 1")
        doc.applyTransaction(
            WysiwygTransaction.DeleteRange(
                WysiwygSelection(WysiwygDocPosition(0, 2), WysiwygDocPosition(0, 2))
            )
        )
        // ReplaceRange with empty string deletes selection
        doc.applyTransaction(
            WysiwygTransaction.ReplaceRange(
                WysiwygSelection(WysiwygDocPosition(0, 0), WysiwygDocPosition(0, 4)),
                ""
            )
        )
        expect(doc.getLineText(0)).toEqual("x = 1")

        // Single-line insert inside WysiwygListBlock exercises splitRunsByNewline with InlineComponent + TextRun
        doc.applyTransaction(
            WysiwygTransaction.InsertText(WysiwygDocPosition(1, 2), "X")
        )
        val updatedList = doc.getBlock(1) as WysiwygListBlock
        expect(updatedList.items.size).toEqual(2)
        expect(updatedList.items[0].checked).toBe(true)
        expect(updatedList.items[0].runs.any { it is WysiwygInlineComponent }).toBe(true)

        // Multi-line insert inside WysiwygParagraphBlock exercises paragraph splitting
        val splitDoc = WysiwygDocument(listOf(WysiwygParagraphBlock(id = "split-p", runs = listOf(WysiwygTextRun("hello")))))
        splitDoc.applyTransaction(WysiwygTransaction.InsertText(WysiwygDocPosition(0, 2), "A\nB\nC"))
        expect(splitDoc.blockCount).toEqual(3)
        expect(splitDoc.getLineText(0)).toEqual("heA")
        expect(splitDoc.getLineText(1)).toEqual("B")
        expect(splitDoc.getLineText(2)).toEqual("Cllo")

        // ToggleMark on empty selection, non-text blocks, and inline component
        doc.applyTransaction(
            WysiwygTransaction.ToggleMark(
                range = WysiwygSelection.collapsed(WysiwygDocPosition(1, 0)),
                applyStyle = { s, all -> s.copy(bold = !all) },
                hasMark = { it.bold }
            )
        )
        doc.applyTransaction(
            WysiwygTransaction.ToggleMark(
                range = WysiwygSelection(WysiwygDocPosition(0, 0), WysiwygDocPosition(6, 0)),
                applyStyle = { s, all -> s.copy(bold = !all) },
                hasMark = { it.bold }
            )
        )

        // SetBlockAlignment across all 8 block variants
        val pBlock = WysiwygParagraphBlock(id = "p-align", runs = listOf(WysiwygTextRun("p")))
        val hBlock = WysiwygHeadingBlock(id = "h-align", level = 2, runs = listOf(WysiwygTextRun("h")))
        val alignDoc = WysiwygDocument(
            listOf(pBlock, hBlock, codeBlock, quoteBlock, listBlock, tableBlock, divider, embedBlock)
        )
        for (idx in 0 until alignDoc.blockCount) {
            alignDoc.applyTransaction(WysiwygTransaction.SetBlockAlignment(idx, TextAlignment.CENTER))
            expect(alignDoc.getBlock(idx)?.alignment).toEqual(TextAlignment.CENTER)
        }

        // Companion helpers
        expect(WysiwygDocument.runsForBlock(quoteBlock).size).toEqual(1)
        expect(WysiwygDocument.runsForBlock(tableBlock).size).toEqual(1)
        expect(WysiwygDocument.runsForBlock(emptyTable)).toEqual(emptyList<WysiwygInlineNode>())
        expect(WysiwygDocument.runsForBlock(divider)).toEqual(emptyList<WysiwygInlineNode>())
        expect(WysiwygDocument.runsForBlock(embedBlock)).toEqual(emptyList<WysiwygInlineNode>())
        // Partial slice of InlineComponent should omit partial component, full slice retains it
        expect(WysiwygDocument.extractRunsRange(listOf(inlineComp), 1, 3)).toEqual(emptyList<WysiwygInlineNode>())
        expect(WysiwygDocument.extractRunsRange(listOf(inlineComp), 0, inlineComp.plainTextLength).size).toEqual(1)

        // WysiwygHistoryStack coalescing, capacity cap, counts, clear
        val stack = WysiwygHistoryStack(maxEntries = 2, coalesceWindowMs = 500L)
        val snap0 = WysiwygHistoryStack.Snapshot(listOf(pBlock), WysiwygSelection.ZERO, coalesceKey = "k", timestampMs = 100L)
        val snap1 = WysiwygHistoryStack.Snapshot(listOf(hBlock), WysiwygSelection.ZERO, coalesceKey = "k", timestampMs = 250L)
        val snap2 = WysiwygHistoryStack.Snapshot(listOf(codeBlock), WysiwygSelection.ZERO, coalesceKey = "other", timestampMs = 300L)
        val snap3 = WysiwygHistoryStack.Snapshot(listOf(divider), WysiwygSelection.ZERO, coalesceKey = "third", timestampMs = 400L)
        stack.record(snap0)
        stack.record(snap1) // coalesces into snap0
        expect(stack.undoCount).toEqual(1)
        stack.record(snap2)
        stack.record(snap3) // evicts oldest because maxEntries=2
        expect(stack.undoCount).toEqual(2)
        expect(stack.redoCount).toEqual(0)
        expect(stack.undo(snap3)).toBeNotNull()
        expect(stack.redoCount).toEqual(1)
        stack.clear()
        expect(stack.undoCount).toEqual(0)
        expect(stack.redoCount).toEqual(0)
    }

    it("covers WysiwygSpanMerger, WysiwygHtmlCodec, and WysiwygMarkdownCodec edge cases", timeoutMs = 15_000L) {
        // SpanMerger: empty runs with caret vs without caret, mergeToTextRuns, coalescing boundaries
        expect(WysiwygSpanMerger.merge(emptyList(), caretOffset = null)).toEqual(emptyList<WysiwygMergedSegment>())
        expect(WysiwygSpanMerger.merge(emptyList(), caretOffset = 3)).toEqual(listOf(WysiwygMergedSegment.CaretSegment(0)))

        val mergedRuns = WysiwygSpanMerger.mergeToTextRuns(
            runs = listOf(WysiwygTextRun("hello ", semanticClass = "kw"), WysiwygTextRun("world")),
            decorations = listOf(
                WysiwygDecorationSpan(0, 5, WysiwygInlineStyle(bold = true), cssClass = "hi", tooltipText = "tip")
            )
        )
        expect(mergedRuns.size).toEqual(3)
        expect(mergedRuns[0].text).toEqual("hello")
        expect(mergedRuns[0].semanticClass).toEqual("kw")
        expect(mergedRuns[0].style.bold).toBe(true)
        expect(mergedRuns[1].text).toEqual(" ")
        expect(mergedRuns[2].text).toEqual("world")
        expect(WysiwygInlineStyle.DEFAULT.hasVisualMarks()).toBe(false)
        expect(WysiwygInlineStyle(fontFamily = "mono").hasVisualMarks()).toBe(true)

        // HtmlCodec: bare text, orphan closing tags, unknown open tags, comments, unquoted attrs, dangerous blocks & hrefs
        val htmlInput = """
            bare lead text
            </orphan>
            <!-- normal comment -->
            <p>line<br>break <span style="color:#ff0000;background-color:#00ff00;ignored">colored</span>
            <span data-wysiwyg-inline-slot="s1" data-fallback="FB">ignored</span>
            <a href="javascript:alert(1)">badjs</a>
            <a href="vbscript:msgbox(1)">badvbs</a>
            <a href="data:text/html,<p>x</p>">baddata</a></p>
            <div data-wysiwyg-block-slot="b1"></div>
            <script>evil()</script>
            <iframe src="x"/>
            <ul><span>non-li</span><li><input type=checkbox checked>done</li></ul>
            <table><tr><span>skip</span><th>Col</th></tr><tr><td>Val</td></tr></table>
            <p unclosedAttr=plain disabled onclick="evil()">tail</p>
            <span>inline-top</span>
            <!-- unterminated comment
        """.trimIndent()
        val decodedHtml = WysiwygHtmlCodec.decode(htmlInput)
        expect(decodedHtml.blockCount >= 6).toBe(true)
        val encodedHtml = WysiwygHtmlCodec.encode(decodedHtml)
        expect(encodedHtml.contains("script")).toBe(false)
        expect(encodedHtml.contains("javascript:")).toBe(false)
        expect(encodedHtml.contains("#ff0000")).toBe(true)

        // MarkdownCodec: inline constructs, fallback resolvers, list kind switching, strikethrough & lists encode
        val mdInput = """
            <!-- wysiwyg:block slot="blk1" -->
            
            Paragraph with ~~strike~~, ***both***, <u>under</u>, __bold2__, *ital*, `code`, [site](https://ex.com), and <!-- wysiwyg:inline slot="in1" fallback="FB" -->.
            
            - bullet 1
            * [x] task switched
            1. ordered 1
            2. ordered 2
            - back to bullet
        """.trimIndent()
        val decodedMd = WysiwygMarkdownCodec.decode(mdInput)
        expect(decodedMd.blockCount >= 4).toBe(true)
        val encodedMd = WysiwygMarkdownCodec.encode(decodedMd)
        expect(encodedMd.contains("~~strike~~")).toBe(true)
        expect(encodedMd.contains("- [x]")).toBe(true)
        expect(encodedMd.contains("1. ordered 1")).toBe(true)
        expect(encodedMd.contains("<!-- wysiwyg:block slot=\"blk1\" -->")).toBe(true)
        expect(encodedMd.contains("<!-- wysiwyg:inline slot=\"in1\" fallback=\"FB\" -->")).toBe(true)

        // Unclosed trailing <tag in HtmlCodec
        val unclosedDoc = WysiwygHtmlCodec.decode("<p>ok</p><unclosed")
        expect(unclosedDoc.blockCount >= 1).toBe(true)
    }

    it("covers WysiwygBlockViewRenderer, WysiwygField, WysiwygEditor, and WysiwygCommandController", timeoutMs = 15_000L) {
        val renderer = WysiwygBlockViewRenderer()
        val row = com.nexustools.genericui.component.layout.HStack()
        renderer.populateInlineRow(
            targetRow = row,
            segments = emptyList(),
            placeholder = "Type here...",
            defaultFontFamily = "Inter",
            defaultFontSizePx = 14f
        )
        expect(row.children.size).toEqual(1)

        var pointerOff = -1
        for (lvl in 1..6) {
            val h = renderer.renderBlock(
                blockIndex = 0,
                block = WysiwygHeadingBlock(id = "h$lvl", level = lvl, runs = listOf(WysiwygTextRun("H$lvl"))),
                defaultFontFamily = "Inter",
                onBlockPointerDown = { _, off -> pointerOff = off }
            )
            expect(h.children.isNotEmpty()).toBe(true)
        }
        val emptyQuote = renderer.renderBlock(
            blockIndex = 0,
            block = WysiwygBlockquoteBlock(id = "q-empty", children = emptyList()),
            selection = WysiwygSelection.ZERO,
            showCaret = true
        )
        expect(emptyQuote.children.isNotEmpty()).toBe(true)

        val codeView = renderer.renderBlock(
            blockIndex = 0,
            block = WysiwygCodeBlock(
                id = "c-dec",
                text = "alpha beta",
                lineDecorations = listOf(
                    WysiwygDecorationSpan(
                        0,
                        5,
                        WysiwygInlineStyle(
                            strikethrough = true,
                            underlineDecoration = WysiwygUnderlineStyle.WAVY,
                            underlineColor = RgbaColor(240, 160, 10)
                        ),
                        tooltipText = "warn"
                    ),
                    WysiwygDecorationSpan(
                        6,
                        10,
                        WysiwygInlineStyle(
                            underlineDecoration = WysiwygUnderlineStyle.DASHED,
                            underlineColor = RgbaColor(200, 40, 40),
                            fontFamily = "monospace",
                            fontSizePx = 12f
                        )
                    )
                )
            ),
            onBlockPointerDown = { _, off -> pointerOff = off }
        )
        expect(codeView.children.isNotEmpty()).toBe(true)

        val inlineCompSeg = WysiwygMergedSegment.ComponentSegment(
            component = WysiwygInlineComponent("s", Badge("chip"), "chip"),
            startOffset = 0,
            endOffset = 4,
            isSelected = true
        )
        val dottedSeg = WysiwygMergedSegment.TextSegment(
            text = "dot",
            style = WysiwygInlineStyle(
                underline = true,
                underlineDecoration = WysiwygUnderlineStyle.DOTTED,
                underlineColor = RgbaColor.RED
            ),
            startOffset = 4,
            endOffset = 7
        )
        val solidUnderlineSeg = WysiwygMergedSegment.TextSegment(
            text = "sol",
            style = WysiwygInlineStyle(
                underline = true,
                underlineDecoration = WysiwygUnderlineStyle.NONE
            ),
            startOffset = 7,
            endOffset = 10
        )
        renderer.populateInlineRow(
            targetRow = row,
            segments = listOf(inlineCompSeg, dottedSeg, solidUnderlineSeg),
            onSegmentPointerDown = { off -> pointerOff = off }
        )
        row.children.first().onPointerDown?.invoke(PointerEvent())
        expect(pointerOff).toEqual(0)

        val listView = renderer.renderBlock(
            blockIndex = 0,
            block = WysiwygListBlock(
                id = "l-view",
                kind = WysiwygListKind.TASK,
                items = listOf(WysiwygListItem("li0", listOf(WysiwygTextRun("todo")), checked = false))
            ),
            selection = WysiwygSelection.collapsed(WysiwygDocPosition(0, 2)),
            showCaret = true,
            onBlockPointerDown = { _, off -> pointerOff = off }
        )
        expect(listView.children.isNotEmpty()).toBe(true)

        // WysiwygField setters, callbacks, inline nodes, focus/click
        val field = WysiwygField(initialText = "init", placeholder = "ph")
        var fieldChanged = ""
        var fieldSubmitted = ""
        field.onTextChanged = { fieldChanged = it }
        field.onSubmit = { fieldSubmitted = it }
        field.mode = WysiwygEditMode.USER_STYLED
        field.mode = WysiwygEditMode.USER_STYLED
        field.focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY
        field.focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY
        field.decorator = WysiwygTextDecorator { _, t ->
            if (t.isNotEmpty()) listOf(WysiwygDecorationSpan(0, 1, WysiwygInlineStyle(bold = true))) else emptyList()
        }
        field.placeholder = "new-ph"
        field.value = "next\nline"
        expect(field.value).toEqual("next line")
        field.setInlineNodes(
            listOf(WysiwygInlineComponent("m", Badge("@u"), "@u"), WysiwygTextRun(" hi")),
            notifyListener = true
        )
        expect(fieldChanged).toEqual("@u hi")
        field.inputField.onValueChanged?.invoke("a\nb")
        expect(field.text).toEqual("a b")
        field.displayRow.onPointerDown?.invoke(PointerEvent())
        expect(field.isFocused).toBe(true)
        field.focusStyleMode = WysiwygFocusStyleMode.PLAIN_ON_FOCUS
        field.inputField.onSubmit?.invoke("sub\nmit")
        expect(fieldSubmitted).toEqual("sub mit")
        expect(field.isFocused).toBe(false)
        field.displayRow.triggerClick()
        field.isFocused = false
        expect(field.isFocused).toBe(false)

        // WysiwygEditor uncovered paths
        val editor = InspectableWysiwygEditor(
            initialText = "ab\ncd",
            mode = WysiwygEditMode.USER_STYLED,
            focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY
        )
        var selEvents = 0
        var focusEvents = 0
        var hoverEvents = 0
        editor.onSelectionChanged = { selEvents++ }
        editor.onFocusChanged = { focusEvents++ }
        editor.onLineHover = { _, _, _ -> hoverEvents++ }
        editor.focusStyleMode = WysiwygFocusStyleMode.PLAIN_ON_FOCUS
        editor.decorator = WysiwygTextDecorator { _, _ -> emptyList() }
        editor.refreshDecorations()
        editor.text = "one\ntwo"
        expect(editor.text).toEqual("one\ntwo")
        editor.selection = WysiwygSelection(WysiwygDocPosition(0, 1), WysiwygDocPosition(1, 2))
        expect(editor.renderedSegmentsForBlock(0).isNotEmpty()).toBe(true)
        expect(editor.renderedSegmentsForBlock(1).isNotEmpty()).toBe(true)
        expect(editor.renderedSegmentsForBlock(99)).toEqual(emptyList<WysiwygMergedSegment>())
        expect(selEvents >= 1).toBe(true)

        // Caret cross-block navigation and edge clamping
        editor.setCaretPosition(WysiwygDocPosition(0, 0))
        editor.handleKeyEvent(KeyEvent("ArrowLeft", "ArrowLeft")) // at 0,0
        editor.setCaretPosition(WysiwygDocPosition(1, 0))
        editor.handleKeyEvent(KeyEvent("ArrowLeft", "ArrowLeft")) // crosses back to end of block 0
        expect(editor.caretPosition).toEqual(WysiwygDocPosition(0, 3))
        editor.handleKeyEvent(KeyEvent("ArrowRight", "ArrowRight")) // crosses forward to 1,0
        expect(editor.caretPosition).toEqual(WysiwygDocPosition(1, 0))
        editor.setCaretPosition(WysiwygDocPosition(1, 3))
        editor.handleKeyEvent(KeyEvent("ArrowRight", "ArrowRight")) // at end of last block

        // Delete across block boundary backward & forward, plus selection delete
        editor.setCaretPosition(WysiwygDocPosition(1, 0))
        expect(editor.commandController.deleteBackward()).toBe(true)
        expect(editor.document.blockCount).toEqual(1)
        editor.commandController.insertNewline()
        editor.setCaretPosition(WysiwygDocPosition(0, editor.document.getLineText(0).length))
        expect(editor.commandController.deleteForward()).toBe(true)
        expect(editor.document.blockCount).toEqual(1)

        // IME proxy & key interceptor
        editor.imeProxyField.onValueChanged?.invoke("XYZ")
        expect(editor.text.contains("XYZ")).toBe(true)
        editor.imeProxyField.onKeyDown?.invoke(KeyEvent("a", "KeyA"))
        editor.onKeyInterceptor = { true }
        expect(editor.handleKeyEvent(KeyEvent("F1", "F1"))).toBe(true)
        editor.onKeyInterceptor = null
        expect(editor.handleKeyEvent(KeyEvent("F1", "F1"))).toBe(false)
        editor.isEnabled = false
        expect(editor.handleKeyEvent(KeyEvent("a", "KeyA"))).toBe(false)
        editor.isEnabled = true

        // readOnly toggle transitions
        editor.mode = WysiwygEditMode.PROGRAMMATIC_STYLED
        editor.readOnly = false // stays PROGRAMMATIC_STYLED
        expect(editor.mode).toEqual(WysiwygEditMode.PROGRAMMATIC_STYLED)
        editor.readOnly = true
        expect(editor.readOnly).toBe(true)
        editor.readOnly = false
        expect(editor.mode).toEqual(WysiwygEditMode.USER_STYLED)

        // Task list checkbox toggle inside rendered block
        editor.document.applyTransaction(
            WysiwygTransaction.ReplaceBlocks(
                listOf(
                    WysiwygListBlock(
                        id = "task-blk",
                        kind = WysiwygListKind.TASK,
                        items = listOf(WysiwygListItem("ti0", listOf(WysiwygTextRun("do it")), checked = false))
                    )
                )
            )
        )
        val renderedChildren = (editor.inspectCompositeChildren().firstOrNull { it.isVisible } as? com.nexustools.genericui.component.layout.ScrollView)
            ?.children?.firstOrNull() as? VStack
        val blockView = renderedChildren?.children?.firstOrNull()
        blockView?.onPointerMove?.invoke(PointerEvent())
        expect(hoverEvents >= 1).toBe(true)
        val listRow = ((blockView as? com.nexustools.genericui.core.AbstractContainer)?.children?.firstOrNull() as? VStack)
            ?.children?.firstOrNull() as? com.nexustools.genericui.core.AbstractContainer
        val checkBox = listRow?.children?.firstOrNull() as? CheckBox
        checkBox?.onCheckedChanged?.invoke(true)
        expect((editor.document.getBlock(0) as? WysiwygListBlock)?.items?.firstOrNull()?.checked).toBe(true)

        // Read-only IME proxy ignores input
        editor.readOnly = true
        editor.imeProxyField.onValueChanged?.invoke("ignored")
        expect(editor.text.contains("ignored")).toBe(false)
    }
}

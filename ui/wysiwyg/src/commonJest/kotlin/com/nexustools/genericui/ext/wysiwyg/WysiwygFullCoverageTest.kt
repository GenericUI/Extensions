package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wysiwygFullCoverageSuite: JestSuiteNode = jestSuite("WysiwygFullCoverageTest") {

    it("WysiwygCommandController enforces editMode, edits text, toggles inline marks, block types, and undo/redo") {
        val doc = WysiwygDocument()
        val ctrl = WysiwygCommandController(doc, WysiwygEditMode.USER_STYLED)

        expect(ctrl.canEditText).toBe(true)
        expect(ctrl.canFormatRichText).toBe(true)

        expect(ctrl.insertText("Hello world")).toBe(true)
        expect(ctrl.insertNewline()).toBe(true)
        expect(ctrl.insertText("Line two")).toBe(true)
        expect(doc.getText()).toBe("Hello world\nLine two")

        // Select "world" in block 0
        doc.setSelection(WysiwygSelection(WysiwygDocPosition(0, 6), WysiwygDocPosition(0, 11)))
        expect(ctrl.getSelectedText()).toBe("world")
        expect(ctrl.toggleBold()).toBe(true)
        expect(ctrl.toggleItalic()).toBe(true)
        expect(ctrl.toggleUnderline()).toBe(true)
        expect(ctrl.toggleStrikethrough()).toBe(true)
        expect(ctrl.toggleInlineCode()).toBe(true)
        expect(ctrl.setLink("https://example.com")).toBe(true)
        expect(ctrl.setTextColor(RgbaColor.RED)).toBe(true)
        expect(ctrl.setBackgroundColor(RgbaColor.BLUE)).toBe(true)

        doc.setCaretPosition(WysiwygDocPosition(0, 8))
        val activeStyle = ctrl.activeInlineStyle()
        expect(activeStyle.bold).toBe(true)
        expect(activeStyle.italic).toBe(true)
        expect(activeStyle.linkHref).toBe("https://example.com")

        doc.setSelection(WysiwygSelection(WysiwygDocPosition(0, 6), WysiwygDocPosition(0, 11)))
        expect(ctrl.clearFormatting()).toBe(true)
        expect(ctrl.activeInlineStyle()).toEqual(WysiwygInlineStyle.DEFAULT)

        // Block transforms on block 0
        doc.setCaretPosition(WysiwygDocPosition(0, 0))
        expect(ctrl.setHeading(2)).toBe(true)
        expect((ctrl.activeBlock() as? WysiwygHeadingBlock)?.level).toBe(2)
        expect(ctrl.toggleBlockquote()).toBe(true)
        expect(ctrl.activeBlock() is WysiwygBlockquoteBlock).toBe(true)
        expect(ctrl.toggleBlockquote()).toBe(true)
        expect(ctrl.toggleBulletList()).toBe(true)
        expect((ctrl.activeBlock() as? WysiwygListBlock)?.kind).toBe(WysiwygListKind.BULLET)
        expect(ctrl.toggleOrderedList()).toBe(true)
        expect((ctrl.activeBlock() as? WysiwygListBlock)?.kind).toBe(WysiwygListKind.ORDERED)
        expect(ctrl.toggleTaskList()).toBe(true)
        expect((ctrl.activeBlock() as? WysiwygListBlock)?.kind).toBe(WysiwygListKind.TASK)
        expect(ctrl.toggleTaskList()).toBe(true)
        expect(ctrl.activeBlock() is WysiwygParagraphBlock).toBe(true)
        expect(ctrl.toggleCodeBlock("kotlin")).toBe(true)
        expect((ctrl.activeBlock() as? WysiwygCodeBlock)?.language).toBe("kotlin")
        expect(ctrl.toggleCodeBlock()).toBe(true)
        expect(ctrl.setParagraph()).toBe(true)
        expect(ctrl.setAlignment(TextAlignment.CENTER)).toBe(true)
        expect(ctrl.activeBlock()?.alignment).toBe(TextAlignment.CENTER)

        expect(ctrl.insertDivider()).toBe(true)
        expect(ctrl.insertTable(3, 2)).toBe(true)
        expect(ctrl.insertInlineComponent(WysiwygInlineComponent("chip", Badge("Tag")))).toBe(true)
        expect(ctrl.insertBlockComponent(WysiwygEmbeddedComponentBlock("card", "card", Badge("Card")))).toBe(true)

        // Delete backward/forward & undo/redo
        doc.setCaretPosition(WysiwygDocPosition(0, 5))
        expect(ctrl.deleteBackward()).toBe(true)
        expect(ctrl.deleteForward()).toBe(true)
        expect(ctrl.canUndo).toBe(true)
        expect(ctrl.undo()).toBe(true)
        expect(ctrl.canRedo).toBe(true)
        expect(ctrl.redo()).toBe(true)

        ctrl.selectAll()
        expect(ctrl.getSelectedText().isNotEmpty()).toBe(true)

        // PROGRAMMATIC_STYLED allows text edits, forbids rich formatting
        ctrl.editMode = WysiwygEditMode.PROGRAMMATIC_STYLED
        expect(ctrl.canEditText).toBe(true)
        expect(ctrl.canFormatRichText).toBe(false)
        expect(ctrl.toggleBold()).toBe(false)
        expect(ctrl.setHeading(1)).toBe(false)
        expect(ctrl.insertDivider()).toBe(false)

        // READ_ONLY forbids all mutations
        ctrl.editMode = WysiwygEditMode.READ_ONLY
        expect(ctrl.insertText("nope")).toBe(false)
        expect(ctrl.deleteBackward()).toBe(false)
        expect(ctrl.deleteForward()).toBe(false)
        expect(ctrl.undo()).toBe(false)
        expect(ctrl.redo()).toBe(false)
    }

    it("WysiwygBlockViewRenderer renders all block types, selections, carets, and recycles containers") {
        val renderer = WysiwygBlockViewRenderer()
        val blocks = listOf(
            WysiwygParagraphBlock("p0", listOf(WysiwygTextRun("Hello", WysiwygInlineStyle(bold = true)))),
            WysiwygHeadingBlock("h1", 1, listOf(WysiwygTextRun("Title"))),
            WysiwygHeadingBlock("h6", 6, listOf(WysiwygTextRun("Sub"))),
            WysiwygCodeBlock("c0", "kotlin", "val x = 1"),
            WysiwygBlockquoteBlock("bq0", listOf(WysiwygParagraphBlock("q0", listOf(WysiwygTextRun("Quote"))))),
            WysiwygBlockquoteBlock("bqEmpty", emptyList()),
            WysiwygListBlock(
                "list0",
                WysiwygListKind.TASK,
                listOf(WysiwygListItem("li0", listOf(WysiwygTextRun("Task A")), checked = false))
            ),
            WysiwygListBlock(
                "list1",
                WysiwygListKind.ORDERED,
                listOf(WysiwygListItem("li1", listOf(WysiwygTextRun("Step 1"))))
            ),
            WysiwygTableBlock(
                "tbl0",
                headers = listOf(WysiwygTableCell(listOf(WysiwygTextRun("Col")))),
                rows = listOf(listOf(WysiwygTableCell(listOf(WysiwygTextRun("Val")))))
            ),
            WysiwygDividerBlock("div0"),
            WysiwygEmbeddedComponentBlock("emb0", "emb0", Badge("Widget"))
        )

        var taskCheckedArgs: Pair<Int, Boolean>? = null
        val rendered = blocks.mapIndexed { idx, block ->
            val sel = if (idx == 0) {
                WysiwygSelection.collapsed(WysiwygDocPosition(0, 2))
            } else {
                WysiwygSelection(WysiwygDocPosition(idx, 0), WysiwygDocPosition(idx, block.textLength))
            }
            renderer.renderBlock(
                blockIndex = idx,
                block = block,
                selection = sel,
                showCaret = idx == 0,
                wrapLines = true,
                defaultFontFamily = "Inter",
                defaultFontSizePx = 14f,
                lineHeightPx = 20f,
                onTaskCheckedChanged = { i, c -> taskCheckedArgs = i to c }
            )
        }
        expect(rendered.size).toBe(blocks.size)
        expect(rendered[1].hasClass("wysiwyg-heading-1")).toBe(true)
        expect(rendered[3].hasClass("wysiwyg-code-block")).toBe(true)
        expect(rendered[4].hasClass("wysiwyg-blockquote")).toBe(true)
        expect(rendered[8].hasClass("wysiwyg-table")).toBe(true)
        expect(rendered[9].hasClass("wysiwyg-divider")).toBe(true)
        expect(rendered[10].hasClass("wysiwyg-embedded-block")).toBe(true)
        expect(taskCheckedArgs).toBeNull()

        // Recycle & reuse container
        renderer.recycleLineContainer(rendered[0])
        val reused = renderer.renderBlock(0, blocks[0])
        expect(reused === rendered[0]).toBe(true)
    }

    it("WysiwygDocument listeners, selection clamping, and WysiwygPlatformClipboard roundtrip cleanly", timeoutMs = 5000L) {
        val doc = WysiwygDocument()
        var docEvents = 0
        var selEvents = 0
        val docListener: (WysiwygDocumentChangeEvent) -> Unit = { docEvents++ }
        val selListener: (WysiwygSelection) -> Unit = { selEvents++ }
        doc.addDocumentChangeListener(docListener)
        doc.addSelectionChangeListener(selListener)

        doc.setText("First\nSecond\nThird", recordUndo = true)
        doc.setSelection(WysiwygSelection(WysiwygDocPosition(0, 2), WysiwygDocPosition(2, 3)))
        expect(doc.getSelectedText()).toBe("rst\nSecond\nThi")
        expect(docEvents > 0).toBe(true)
        expect(selEvents > 0).toBe(true)

        val clamped = doc.clampPosition(WysiwygDocPosition(99, 999))
        expect(clamped).toEqual(WysiwygDocPosition(2, 5))

        doc.removeDocumentChangeListener(docListener)
        doc.removeSelectionChangeListener(selListener)

        WysiwygPlatformClipboard.setText("wysiwyg-clipboard-check")
        expect(WysiwygPlatformClipboard.getText()).toBe("wysiwyg-clipboard-check")
    }
}

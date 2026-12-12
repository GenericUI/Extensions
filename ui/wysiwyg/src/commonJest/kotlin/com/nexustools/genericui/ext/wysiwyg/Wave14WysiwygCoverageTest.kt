package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.wysiwyg.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.wysiwyg.res.R
import com.nexustools.genericui.ext.wysiwyg.res.RC
import com.nexustools.genericui.ext.wysiwyg.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave14WysiwygCoverageSuite: JestSuiteNode = jestSuite("Wave14WysiwygCoverageTest") {

    afterEach {
        GenericUI.resetForTests()
    }

    it("covers WysiwygToolbar, WysiwygCommandController, WysiwygEditor, WysiwygField, WysiwygDocument, and WysiwygExtension", timeoutMs = 15_000L) {
        // WysiwygExtension lifecycle hook when unregistered
        WysiwygExtension.ensureStyleSheetRegistered()
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(WysiwygExtension.DEFAULT_STYLE_MODULE_ID)
        val app = Application()
        GenericUiExtensionRegistry.dispatchAppPrepared(app, GenericUiAppDescriptor())
        expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == WysiwygExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)
        app.dispose()

        val editor = WysiwygEditor(initialText = "hello\n\nworld", mode = WysiwygEditMode.USER_STYLED)
        val toolbar = WysiwygToolbar()
        try {
            // Editor property getters/setters & callbacks
            var textCalls = 0
            var selCalls = 0
            var focusCalls = 0
            var lineCalls = 0
            editor.focusStyleMode = editor.focusStyleMode
            editor.decorator = editor.decorator
            editor.wrapLines = editor.wrapLines
            editor.fontSizePx = editor.fontSizePx
            editor.lineHeightPx = editor.lineHeightPx
            expect(editor.tabSize).toEqual(4)
            editor.onTextChanged = { textCalls++ }
            editor.onSelectionChanged = { selCalls++ }
            editor.onFocusChanged = { focusCalls++ }
            editor.onLineCountChanged = { lineCalls++ }
            editor.onScrollChanged = { _, _ -> }
            editor.onLineHover = { _, _, _ -> }
            editor.onKeyInterceptor = { false }

            // Toolbar binding & clicking all 18 buttons
            toolbar.bindEditor(editor)
            expect(toolbar.activeController).toBe(editor.commandController)
            expect(editor.document.getLineText(0)).toEqual("hello")

            editor.document.setSelection(WysiwygSelection(WysiwygDocPosition(0, 0), WysiwygDocPosition(0, 5)))
            toolbar.boldButton.onClick?.invoke()
            toolbar.italicButton.onClick?.invoke()
            toolbar.underlineButton.onClick?.invoke()
            toolbar.strikeButton.onClick?.invoke()
            toolbar.inlineCodeButton.onClick?.invoke()
            toolbar.heading1Button.onClick?.invoke()
            toolbar.heading2Button.onClick?.invoke()
            toolbar.heading3Button.onClick?.invoke()
            toolbar.bulletListButton.onClick?.invoke()
            toolbar.orderedListButton.onClick?.invoke()
            toolbar.taskListButton.onClick?.invoke()
            toolbar.blockquoteButton.onClick?.invoke()
            toolbar.blockquoteButton.onClick?.invoke() // unwrap
            toolbar.codeBlockButton.onClick?.invoke()
            toolbar.tableButton.onClick?.invoke()
            toolbar.dividerButton.onClick?.invoke()
            toolbar.clearFormatButton.onClick?.invoke()
            toolbar.undoButton.onClick?.invoke()
            toolbar.redoButton.onClick?.invoke()

            // CommandController setLink, setParagraph, backspace merge, deleteForward, read-only guards
            val ctrl = editor.commandController
            ctrl.setLink("https://example.com")
            ctrl.setLink(null)
            ctrl.setParagraph()
            editor.document.setSelection(WysiwygSelection(WysiwygDocPosition(0, 0), WysiwygDocPosition(0, 0)))
            ctrl.deleteForward()
            if (editor.document.blockCount > 1) {
                editor.document.setSelection(WysiwygSelection(WysiwygDocPosition(1, 0), WysiwygDocPosition(1, 0)))
                ctrl.deleteBackward()
            }

            ctrl.editMode = WysiwygEditMode.READ_ONLY
            expect(ctrl.setParagraph()).toBe(false)
            expect(ctrl.toggleBlockquote()).toBe(false)
            expect(ctrl.toggleList(WysiwygListKind.TASK)).toBe(false)
            expect(ctrl.toggleCodeBlock("kt")).toBe(false)

            // Focus & IME proxy commit
            editor.requestFocus()
            editor.imeProxyField.onValueChanged?.invoke("!")
            editor.clearFocus()
            expect(focusCalls >= 2).toBe(true)
            expect(textCalls > 0).toBe(true)
            expect(selCalls > 0).toBe(true)
        } finally {
            toolbar.dispose()
            editor.dispose()
        }

        // WysiwygField properties, callbacks, setText, setInlineNodes, submit, disabled focus
        val field = WysiwygField(initialText = "init", placeholder = "Enter")
        try {
            var fText = ""
            var fSubmit = ""
            var fFocus = false
            field.mode = field.mode
            field.focusStyleMode = field.focusStyleMode
            field.decorator = field.decorator
            field.placeholder = field.placeholder
            field.readOnly = field.readOnly
            field.onTextChanged = { fText = it }
            field.onSubmit = { fSubmit = it }
            field.onFocusChanged = { fFocus = it }

            field.setText("updated", notifyListener = true)
            expect(fText).toEqual("updated")
            field.setInlineNodes(listOf(WysiwygTextRun("nodes")), notifyListener = true)
            expect(fText).toEqual("nodes")
            field.requestFocus()
            expect(fFocus).toBe(true)
            field.submit()
            expect(fSubmit).toEqual("nodes")
            field.inputField.onValueChanged?.invoke("typed")
            field.inputField.onSubmit?.invoke("submitted")
            expect(fSubmit).toEqual("submitted")

            field.isEnabled = false
            field.requestFocus()
            expect(fFocus).toBe(false)
        } finally {
            field.dispose()
        }
    }

    it("covers WysiwygDocument, HistoryStack, SpanMerger, Codecs, BlockViewRenderer, model data classes, and res/RC/Resource", timeoutMs = 15_000L) {
        // Document edge cases
        val emptyDoc = WysiwygDocument(initialBlocks = emptyList())
        expect(emptyDoc.blockCount).toEqual(1)
        expect(emptyDoc.undo()).toBe(false)
        expect(emptyDoc.redo()).toBe(false)
        expect(emptyDoc.getSelectedText()).toEqual("")
        expect(emptyDoc.clampPosition(WysiwygDocPosition(99, 99)).blockIndex).toEqual(0)
        emptyDoc.applyTransaction(WysiwygTransaction.InsertText(WysiwygDocPosition(0, 0), "line1\n\nline3"))
        expect(emptyDoc.blockCount).toEqual(3)
        val selSpan = WysiwygSelection(WysiwygDocPosition(0, 1), WysiwygDocPosition(2, 2))
        emptyDoc.setSelection(selSpan)
        emptyDoc.applyTransaction(
            WysiwygTransaction.ToggleMark(
                range = selSpan,
                applyStyle = { st, all -> st.copy(bold = !all) },
                hasMark = { it.bold }
            )
        )
        emptyDoc.applyTransaction(WysiwygTransaction.DeleteRange(selSpan))
        emptyDoc.applyTransaction(
            WysiwygTransaction.ReplaceBlocks(
                listOf(
                    WysiwygHeadingBlock("h1", 2, listOf(WysiwygTextRun("H"))),
                    WysiwygCodeBlock("c1", "kt", "val x = 1"),
                    WysiwygTableBlock("t1"),
                    WysiwygDividerBlock("d1"),
                    WysiwygBlockquoteBlock("q1", listOf(WysiwygParagraphBlock("qp"))),
                    WysiwygEmbeddedComponentBlock("e1", "slot", Container(), mapOf("k" to "v"))
                )
            )
        )
        emptyDoc.selectAll()
        expect(emptyDoc.undo()).toBe(true)
        expect(emptyDoc.redo()).toBe(true)

        // History stack coalescing & empty bounds
        val stack = WysiwygHistoryStack(coalesceWindowMs = 500L)
        val snap1 = WysiwygHistoryStack.Snapshot(emptyList(), WysiwygSelection(), coalesceKey = "typing", timestampMs = 100L)
        val snap2 = WysiwygHistoryStack.Snapshot(emptyList(), WysiwygSelection(), coalesceKey = "typing", timestampMs = 200L)
        expect(stack.undo(snap1)).toBeNull()
        expect(stack.redo(snap1)).toBeNull()
        stack.record(snap1)
        stack.record(snap2)
        expect(stack.undoCount).toEqual(1)

        // Model data classes & SpanMerger
        val pos = WysiwygDocPosition()
        expect(pos.blockIndex).toEqual(0)
        expect(pos.offset).toEqual(0)
        val cell = WysiwygTableCell()
        expect(cell.toPlainText()).toEqual("")
        val item = WysiwygListItem("li1")
        expect(item.toPlainText()).toEqual("")
        val comp = WysiwygInlineComponent("s1", component = Container(), plainTextFallback = "")
        expect(comp.toPlainText()).toEqual("\uFFFC")
        expect(comp.metadata.isEmpty()).toBe(true)
        val st1 = WysiwygInlineStyle(cssClasses = setOf("a"))
        val st2 = st1.mergeWith(WysiwygInlineStyle(cssClasses = setOf("b")))
        expect(st2.hasVisualMarks()).toBe(true)
        expect(st2.cssClasses.size).toEqual(2)

        val compSeg = WysiwygMergedSegment.ComponentSegment(comp, 0, 1, isSelected = false)
        val caretSeg = WysiwygMergedSegment.CaretSegment(0)
        expect(compSeg.endOffset).toEqual(1)
        expect(caretSeg.offset).toEqual(0)

        val merged = WysiwygSpanMerger.merge(
            runs = listOf(WysiwygTextRun("hello")),
            decorations = listOf(
                WysiwygDecorationSpan(10, 20), // empty after clamp
                WysiwygDecorationSpan(1, 3, WysiwygInlineStyle(bold = true))
            ),
            selectionRange = 5..10 // empty after clamp
        )
        expect(merged.isNotEmpty()).toBe(true)

        // Markdown & HTML codecs
        expect(WysiwygMarkdownCodec.decode("").blockCount).toEqual(1)
        val mdDoc = WysiwygMarkdownCodec.decode("```kotlin\nfun f() {}\n```")
        expect(WysiwygMarkdownCodec.encode(mdDoc)).toContain("```kotlin")

        expect(WysiwygHtmlCodec.decode("").blockCount).toEqual(1)
        val htmlDoc = WysiwygHtmlCodec.decode(
            """
            <h3>Sub</h3>
            <pre><code class="language-ts">let x = 1;</code></pre>
            <table><thead><tr><th>Col</th></tr></thead><tbody><tr><td>Val</td></tr></tbody></table>
            <p><span style="color:#ff0000;background-color:#00ff00" onclick="evil()">hi</span><a href="https://example.com">go</a><span data-wysiwyg-inline-slot="s" data-fallback="">x</span><hr/></p>
            """.trimIndent()
        )
        val htmlOut = WysiwygHtmlCodec.encode(htmlDoc)
        expect(htmlOut).toContain("<pre><code")
        expect(htmlOut).toContain("<table>")
        expect(htmlOut).toContain("color:#ff0000")
        expect(htmlOut).toContain("background-color:#00ff00")

        // Renderer coverage (code block + decorator, wavy warning, task checkbox callback, table headers/rows)
        val decorator = WysiwygTextDecorator { _, txt ->
            if (txt.isEmpty()) emptyList()
            else listOf(
                WysiwygDecorationSpan(
                    0,
                    txt.length.coerceAtMost(2),
                    WysiwygInlineStyle(
                        underlineDecoration = WysiwygUnderlineStyle.WAVY,
                        underlineColor = RgbaColor(230, 150, 10, 255),
                        backgroundColor = RgbaColor(20, 30, 40, 255)
                    )
                )
            )
        }
        val renderer = WysiwygBlockViewRenderer()
        var taskToggled = false
        renderer.renderBlock(
            blockIndex = 0,
            block = WysiwygCodeBlock("cb", "kt", "val a = 1"),
            decorator = decorator,
            selection = WysiwygSelection(),
            showCaret = false
        )
        renderer.renderBlock(
            blockIndex = 1,
            block = WysiwygListBlock("lb", WysiwygListKind.TASK, listOf(WysiwygListItem("i1", listOf(WysiwygTextRun("todo")), checked = false))),
            decorator = decorator,
            selection = WysiwygSelection(WysiwygDocPosition(1, 0), WysiwygDocPosition(1, 2)),
            showCaret = true,
            onTaskCheckedChanged = { _, next -> taskToggled = next }
        )
        renderer.renderBlock(
            blockIndex = 2,
            block = WysiwygTableBlock("tb", listOf(WysiwygTableCell(listOf(WysiwygTextRun("H")))), listOf(listOf(WysiwygTableCell(listOf(WysiwygTextRun("V")))))),
            decorator = decorator,
            selection = WysiwygSelection(),
            showCaret = false
        )
        expect(taskToggled).toBe(false)

        // DocumentChangeEvent constructor
        val ev = WysiwygDocumentChangeEvent(0..0, 1, 1, WysiwygSelection())
        expect(ev.transaction).toBeNull()

        // Generated R / RC / Resource / GeneratedResourceRegistry
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0D51, ResourceType.STRING, "w14_wysiwyg_str")
        val rawId = ResourceID(0x709F0D52, ResourceType.RAW, "w14_wysiwyg_raw")
        expect(Resource.getString(strId)).toEqual("w14_wysiwyg_str")
        expect(RC.getString(strId)).toEqual("w14_wysiwyg_str")
        expect(RC.getString(strId, "arg")).toEqual("w14_wysiwyg_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(RC.icon(rawId).startsWith("res://")).toBe(true)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}

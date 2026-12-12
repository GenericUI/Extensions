package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W12InspectableEditor(
    initialText: String = "",
    mode: WysiwygEditMode = WysiwygEditMode.USER_STYLED
) : WysiwygEditor(
    initialText = initialText,
    mode = mode
) {
    fun inspectChildren() = compositeChildren
}

private fun w12FindClickableTextChild(container: AbstractContainer): Text? {
    for (child in container.children) {
        if (child is Text && child.onPointerDown != null) return child
        if (child is AbstractContainer) {
            w12FindClickableTextChild(child)?.let { return it }
        }
    }
    return null
}

@JestSuite
val wave12WysiwygCoverageSuite: JestSuiteNode = jestSuite("Wave12WysiwygCoverageTest") {

    afterEach {
        GenericUI.resetForTests()
    }

    it("covers WysiwygEditor defaults, fontFamily, onKeyDown/onPointerDown, setText, virtualized empty window, and block pointer down", timeoutMs = 15_000L) {
        val defaultEditor = WysiwygEditor()
        try {
            expect(defaultEditor.isTextInputComponent).toBe(true)
            defaultEditor.fontFamily = "JetBrains Mono"
            expect(defaultEditor.fontFamily).toEqual("JetBrains Mono")
            defaultEditor.setText("hello")
            expect(defaultEditor.text).toEqual("hello")
            defaultEditor.onPointerDown?.invoke(PointerEvent())
            expect(defaultEditor.isFocused).toBe(true)
            defaultEditor.onKeyDown?.invoke(KeyEvent("a", "KeyA"))
            expect(defaultEditor.text.contains("a")).toBe(true)
        } finally {
            defaultEditor.dispose()
        }

        // Virtualized editor (> 30 blocks) with no viewport update yet + onBlockPointerDown across block types
        val manyLines = (1..35).joinToString("\n") { "line $it" }
        val virtEditor = W12InspectableEditor(initialText = manyLines, mode = WysiwygEditMode.PROGRAMMATIC_STYLED)
        val richEditor = W12InspectableEditor(initialText = "", mode = WysiwygEditMode.USER_STYLED)
        try {
            expect(virtEditor.visibleBlockIndices().first).toEqual(0)
            richEditor.document.applyTransaction(
                WysiwygTransaction.ReplaceBlocks(
                    listOf(
                        WysiwygParagraphBlock(id = "p0", runs = listOf(WysiwygTextRun("para"))),
                        WysiwygHeadingBlock(id = "h0", level = 2, runs = listOf(WysiwygTextRun("head"))),
                        WysiwygCodeBlock(id = "c0", language = "kt", text = "val a = 1"),
                        WysiwygListBlock(
                            id = "l0",
                            kind = WysiwygListKind.BULLET,
                            items = listOf(WysiwygListItem(id = "li0", runs = listOf(WysiwygTextRun("item"))))
                        )
                    )
                ),
                recordUndo = false
            )
            for (child in richEditor.inspectChildren()) {
                if (child is AbstractContainer) {
                    val t = w12FindClickableTextChild(child)
                    t?.onPointerDown?.invoke(PointerEvent())
                }
            }
            expect(richEditor.isFocused).toBe(true)
        } finally {
            virtEditor.dispose()
            richEditor.dispose()
        }
    }

    it("covers WysiwygBlockViewRenderer bullet list, link class, solid underline, and pointer callbacks across block kinds", timeoutMs = 15_000L) {
        val renderer = WysiwygBlockViewRenderer()
        val clicked = mutableListOf<Pair<Int, Int>>()

        val paraView = renderer.renderBlock(
            blockIndex = 0,
            block = WysiwygParagraphBlock(
                id = "p",
                runs = listOf(
                    WysiwygTextRun(
                        "link",
                        style = WysiwygInlineStyle(
                            linkHref = "https://example.com",
                            underline = true,
                            underlineDecoration = WysiwygUnderlineStyle.SOLID
                        )
                    )
                )
            ),
            selection = WysiwygSelection(),
            showCaret = false,
            onBlockPointerDown = { b, o -> clicked.add(b to o) }
        )
        w12FindClickableTextChild(paraView)?.onPointerDown?.invoke(PointerEvent())

        val headView = renderer.renderBlock(
            blockIndex = 1,
            block = WysiwygHeadingBlock(id = "h", level = 1, runs = listOf(WysiwygTextRun("Title"))),
            selection = WysiwygSelection(),
            showCaret = false,
            onBlockPointerDown = { b, o -> clicked.add(b to o) }
        )
        w12FindClickableTextChild(headView)?.onPointerDown?.invoke(PointerEvent())

        val codeView = renderer.renderBlock(
            blockIndex = 2,
            block = WysiwygCodeBlock(id = "c", language = "kt", text = "code"),
            selection = WysiwygSelection(),
            showCaret = false,
            onBlockPointerDown = { b, o -> clicked.add(b to o) }
        )
        w12FindClickableTextChild(codeView)?.onPointerDown?.invoke(PointerEvent())

        val bulletView = renderer.renderBlock(
            blockIndex = 3,
            block = WysiwygListBlock(
                id = "lb",
                kind = WysiwygListKind.BULLET,
                items = listOf(WysiwygListItem("i0", listOf(WysiwygTextRun("bulleted"))))
            ),
            selection = WysiwygSelection(),
            showCaret = false,
            onBlockPointerDown = { b, o -> clicked.add(b to o) }
        )
        w12FindClickableTextChild(bulletView)?.onPointerDown?.invoke(PointerEvent())
        expect(clicked.size).toEqual(4)
    }

    it("covers WysiwygField, WysiwygCommandController, WysiwygSpanMerger, WysiwygDocument, WysiwygHtmlCodec, WysiwygMarkdownCodec, WysiwygPlatformClipboard, and WysiwygExtension", timeoutMs = 15_000L) {
        // WysiwygField default constructor, selectAllOnFocus, setText(1 arg), setInlineNodes(1 arg), segment pointerDown
        val field = WysiwygField()
        try {
            field.selectAllOnFocus = true
            expect(field.selectAllOnFocus).toBe(true)
            field.setText("one\ntwo")
            expect(field.text).toEqual("one two")
            field.setInlineNodes(listOf(WysiwygTextRun("inline")))
            expect(field.text).toEqual("inline")
            w12FindClickableTextChild(field.displayRow)?.onPointerDown?.invoke(PointerEvent())
            expect(field.isFocused).toBe(true)
        } finally {
            field.dispose()
        }

        // WysiwygDocument empty initialBlocks -> default paragraph, setText(1 arg), hasInlineStyle false, styleAtOffset with WysiwygInlineComponent
        val emptyDoc = WysiwygDocument(emptyList())
        expect(emptyDoc.blockCount).toEqual(1)
        emptyDoc.setText("hello")
        expect(emptyDoc.plainText).toEqual("hello")

        val compDoc = WysiwygDocument(
            listOf(
                WysiwygParagraphBlock(
                    id = "p-comp",
                    runs = listOf(
                        WysiwygTextRun("ab"),
                        WysiwygInlineComponent(
                            slotKey = "slot",
                            component = Text("S"),
                            plainTextFallback = "S",
                            style = WysiwygInlineStyle(bold = true)
                        )
                    )
                )
            )
        )
        compDoc.setSelection(WysiwygSelection(WysiwygDocPosition(0, 2), WysiwygDocPosition(0, 3)))
        val compCmd = WysiwygCommandController(compDoc)
        expect(compCmd.toggleBold()).toBe(true)
        compDoc.applyTransaction(WysiwygTransaction.InsertText(WysiwygDocPosition(0, 3), "x"))
        expect(compDoc.plainText.endsWith("x")).toBe(true)

        // WysiwygCommandController default mode, non-collapsed deleteBackward/Forward, edge false returns, insertTable() default
        val cmdDoc = WysiwygDocument()
        val cmd = WysiwygCommandController(cmdDoc)
        expect(cmd.deleteBackward()).toBe(false)
        expect(cmd.deleteForward()).toBe(false)
        cmdDoc.setText("abcd")
        cmdDoc.setSelection(WysiwygSelection(WysiwygDocPosition(0, 1), WysiwygDocPosition(0, 3)))
        expect(cmd.deleteBackward()).toBe(true)
        expect(cmdDoc.plainText).toEqual("ad")
        cmdDoc.setSelection(WysiwygSelection(WysiwygDocPosition(0, 0), WysiwygDocPosition(0, 1)))
        expect(cmd.deleteForward()).toBe(true)
        expect(cmdDoc.plainText).toEqual("d")
        expect(cmd.insertTable()).toBe(true)
        expect(cmdDoc.blockCount).toBeGreaterThan(1)

        // WysiwygSpanMerger mergeToTextRuns default + coalescing identical adjacent runs
        val mergedRuns = WysiwygSpanMerger.mergeToTextRuns(
            listOf(
                WysiwygTextRun("foo", style = WysiwygInlineStyle.DEFAULT, semanticClass = "c1"),
                WysiwygTextRun("bar", style = WysiwygInlineStyle.DEFAULT, semanticClass = "c1")
            )
        )
        expect(mergedRuns.size).toEqual(1)
        expect(mergedRuns.first().text).toEqual("foobar")

        // WysiwygHtmlCodec: top-level inline slot, trailing plain text, unclosed tag, reconstructTokens with attrs
        val htmlDoc = WysiwygHtmlCodec.decode(
            """<span data-wysiwyg-inline-slot="s1" data-fallback="F"/><div><span id="k">v</span></div><p>a</p>tail<p>unclosed"""
        )
        expect(htmlDoc.blockCount).toBeGreaterThan(1)

        // WysiwygMarkdownCodec decodeInline default resolver
        val mdNodes = WysiwygMarkdownCodec.decodeInline("**bold**")
        expect(mdNodes.isNotEmpty()).toBe(true)

        // WysiwygPlatformClipboard
        WysiwygPlatformClipboard.setText("w12-clip")
        expect(WysiwygPlatformClipboard.getText()).toEqual("w12-clip")

        // WysiwygExtension lifecycle hook
        WysiwygExtension.ensureStyleSheetRegistered()
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(WysiwygExtension.DEFAULT_STYLE_MODULE_ID)
        val app = Application(title = "W12Wysiwyg")
        try {
            GenericUiExtensionRegistry.dispatchAppPrepared(app, GenericUiAppDescriptor())
            expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == WysiwygExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)
        } finally {
            app.dispose()
        }
    }
}

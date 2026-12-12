package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wysiwygEditorFieldAndHtmlCoverageSuite: JestSuiteNode = jestSuite("WysiwygEditorFieldAndHtmlCoverageTest") {

    it("WysiwygEditor supports USER_STYLED & PROGRAMMATIC_STYLED modes, keyboard shortcuts, navigation, clipboard, and decorators") {
        val decorator = WysiwygTextDecorator { _, text ->
            if (text.startsWith("val")) {
                listOf(WysiwygDecorationSpan(0, 3, WysiwygInlineStyle(bold = true, foregroundColor = RgbaColor.BLUE)))
            } else {
                emptyList()
            }
        }
        val editor = WysiwygEditor(
            initialText = "val alpha = 1\nval beta = 2",
            mode = WysiwygEditMode.USER_STYLED,
            focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY,
            decorator = decorator,
            wrapLines = true
        )
        var textChanges = 0
        var lineCountChanges = 0
        var scrollCalls = 0
        editor.onTextChanged = { textChanges++ }
        editor.onLineCountChanged = { lineCountChanges++ }
        editor.onScrollChanged = { _, _ -> scrollCalls++ }

        editor.requestFocus()
        expect(editor.isFocused).toBe(true)
        editor.fontFamily = "JetBrains Mono"
        editor.fontSizePx = 15f
        editor.lineHeightPx = 24f
        editor.wrapLines = false
        editor.scrollToBlock(1)
        expect(scrollCalls).toBe(1)
        expect(editor.renderedLineCount() >= 2).toBe(true)
        expect(editor.visibleBlockIndices().count() >= 2).toBe(true)
        expect(editor.renderedSegmentsForBlock(0).isNotEmpty()).toBe(true)

        // Key navigation + editing
        editor.setCaretPosition(WysiwygDocPosition(0, 0))
        expect(editor.handleKeyEvent(KeyEvent("ArrowRight", "ArrowRight"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("ArrowLeft", "ArrowLeft"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("ArrowDown", "ArrowDown"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("ArrowUp", "ArrowUp"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("End", "End"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("Home", "Home", shiftKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("a", "KeyA", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("c", "KeyC", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("b", "KeyB", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("i", "KeyI", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("u", "KeyU", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("`", "Backquote", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("x", "KeyX", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("v", "KeyV", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("z", "KeyZ", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("y", "KeyY", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("z", "KeyZ", ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("z", "KeyZ", shiftKey = true, ctrlKey = true))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("Tab", "Tab"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("Enter", "Enter"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("k", "KeyK"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("Backspace", "Backspace"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("z", "KeyZ"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("ArrowLeft", "ArrowLeft"))).toBe(true)
        expect(editor.handleKeyEvent(KeyEvent("Delete", "Delete"))).toBe(true)

        // Switch to virtualized PROGRAMMATIC_STYLED viewport
        editor.mode = WysiwygEditMode.PROGRAMMATIC_STYLED
        editor.onViewportScrolled(0f, 100f)
        editor.scrollToBlock(0)
        expect(editor.visibleBlockIndices().first).toBe(0)

        editor.setText("single line", notifyListener = true)
        expect(editor.text).toBe("single line")
        expect(textChanges > 0).toBe(true)
        expect(lineCountChanges > 0).toBe(true)

        editor.readOnly = true
        expect(editor.readOnly).toBe(true)
        expect(editor.cutSelectionToClipboard()).toBeNull()
        expect(editor.pasteFromClipboard()).toBe(false)
        editor.clearFocus()
        expect(editor.isFocused).toBe(false)
    }

    it("WysiwygField manages display/input layers, inline nodes, decorator spans, and submit") {
        val field = WysiwygField(
            initialText = "https://example.com",
            mode = WysiwygEditMode.PROGRAMMATIC_STYLED,
            focusStyleMode = WysiwygFocusStyleMode.PLAIN_ON_FOCUS,
            decorator = WysiwygTextDecorator { _, text ->
                val idx = text.indexOf("://")
                if (idx > 0) listOf(WysiwygDecorationSpan(0, idx, WysiwygInlineStyle(bold = true))) else emptyList()
            },
            placeholder = "Enter URL"
        )
        var submittedVal = ""
        var changedVal = ""
        field.onSubmit = { submittedVal = it }
        field.onTextChanged = { changedVal = it }

        expect(field.isDisplayLayerVisible).toBe(true)
        expect(field.renderedRuns().isNotEmpty()).toBe(true)
        expect(field.renderedSegments().isNotEmpty()).toBe(true)

        field.requestFocus()
        expect(field.isFocused).toBe(true)
        expect(field.isInputLayerVisible).toBe(true)

        field.setText("line1\nline2", notifyListener = true)
        expect(field.value).toBe("line1 line2")
        expect(changedVal).toBe("line1 line2")

        field.submit()
        expect(submittedVal).toBe("line1 line2")
        expect(field.isFocused).toBe(false)

        field.focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY
        field.setInlineNodes(
            listOf(
                WysiwygTextRun("Hi "),
                WysiwygInlineComponent("tag", Badge("OK"), plainTextFallback = "@ok")
            ),
            notifyListener = true
        )
        expect(field.text).toBe("Hi @ok")
        field.readOnly = true
        field.clearFocus()
    }

    it("WysiwygHtmlCodec round-trips rich HTML blocks, inline styles, custom slots, and strips XSS vectors") {
        val html = """
            <script>alert(1)</script>
            <style>body { color: red; }</style>
            <iframe src="https://evil.test"></iframe>
            <h1>Heading <em>One</em></h1>
            <p><strong style="color:#ff0000;background-color:#00ff00">Bold</strong> <s>Strike</s> <u>Under</u> <code>code()</code> <a href="https://example.com">Safe</a> <a href="javascript:alert(2)">Unsafe</a> <span data-wysiwyg-inline-slot="chip" data-fallback="@chip"></span></p>
            <pre><code class="language-kotlin">val x = 1 &lt; 2</code></pre>
            <blockquote><p>Quoted</p></blockquote>
            <ul><li>Bullet</li></ul>
            <ol><li>First</li></ol>
            <ul><li><input type="checkbox" checked>Done</li><li><input type="checkbox">Todo</li></ul>
            <table><thead><tr><th>Col</th></tr></thead><tbody><tr><td>Val</td></tr></tbody></table>
            <hr>
            <div data-wysiwyg-block-slot="card-1"></div>
        """.trimIndent()

        val doc = WysiwygHtmlCodec.decode(
            html,
            inlineComponentResolver = { slot, fb -> WysiwygInlineComponent(slot, Badge(fb), fb) },
            blockComponentResolver = { slot -> WysiwygEmbeddedComponentBlock("emb-$slot", slot, Badge(slot)) }
        )
        val blocks = doc.getBlocks()
        expect(blocks.any { it is WysiwygHeadingBlock && it.level == 1 }).toBe(true)
        expect(blocks.any { it is WysiwygCodeBlock && it.language == "kotlin" && it.text.contains("<") }).toBe(true)
        expect(blocks.any { it is WysiwygBlockquoteBlock }).toBe(true)
        expect(blocks.any { it is WysiwygListBlock && it.kind == WysiwygListKind.BULLET }).toBe(true)
        expect(blocks.any { it is WysiwygListBlock && it.kind == WysiwygListKind.ORDERED }).toBe(true)
        expect(blocks.any { it is WysiwygListBlock && it.kind == WysiwygListKind.TASK }).toBe(true)
        expect(blocks.any { it is WysiwygTableBlock }).toBe(true)
        expect(blocks.any { it is WysiwygDividerBlock }).toBe(true)
        expect(blocks.any { it is WysiwygEmbeddedComponentBlock && it.slotKey == "card-1" }).toBe(true)

        val encoded = WysiwygHtmlCodec.encode(doc)
        expect(encoded.contains("script")).toBe(false)
        expect(encoded.contains("javascript:")).toBe(false)
        expect(encoded.contains("<h1>")).toBe(true)
        expect(encoded.contains("<table>")).toBe(true)
        expect(encoded.contains("data-wysiwyg-block-slot=\"card-1\"")).toBe(true)
    }
}

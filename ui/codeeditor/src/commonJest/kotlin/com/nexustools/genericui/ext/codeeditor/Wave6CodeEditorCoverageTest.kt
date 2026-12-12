package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.wysiwyg.WysiwygUnderlineStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave6CodeEditorCoverageSuite: JestSuiteNode = jestSuite("Wave6CodeEditorCoverageTest") {

    it("covers SyntaxTokenizer multi-line comments, triple-quoted strings, SCSS rules, XML tags, and numbers") {
        val ktTok = SyntaxTokenizer(CodeLanguage.KOTLIN)
        val ktDocs = ktTok.tokenizeDocument(
            listOf(
                "@Composable",
                "/* open block",
                "still in comment",
                "close */ val x = 0xFF_01 + 0b1010 + 1.5e2f + .5",
                "val s = \"\"\"line1",
                "line2\"\"\" + \"escaped \\\"quote\\\"\"",
                "val b = true || false || obj.prop",
                "\"\"\"inline\"\"\""
            )
        )
        expect(ktDocs[0].any { it.type == SyntaxTokenType.ANNOTATION }).toBe(true)
        expect(ktDocs[2].single().type).toEqual(SyntaxTokenType.COMMENT_BLOCK)
        expect(ktDocs[3].any { it.type == SyntaxTokenType.NUMBER_LITERAL && it.text == "0xFF_01" }).toBe(true)
        expect(ktDocs[3].any { it.type == SyntaxTokenType.NUMBER_LITERAL && it.text == "0b1010" }).toBe(true)
        expect(ktDocs[5].any { it.type == SyntaxTokenType.STRING_LITERAL }).toBe(true)
        expect(ktDocs[6].any { it.type == SyntaxTokenType.BOOLEAN_LITERAL && it.text == "true" }).toBe(true)
        expect(ktDocs[6].any { it.type == SyntaxTokenType.PROPERTY && it.text == "prop" }).toBe(true)
        expect(ktDocs[7].any { it.type == SyntaxTokenType.STRING_LITERAL }).toBe(true)
        expect(ktTok.tokenizeLine("val a = 1 // comment").any { it.type == SyntaxTokenType.COMMENT_LINE }).toBe(true)

        // SCSS rules: !important, !unknown, &:hover, :hover, :unknown, #0d6efd, #my-id, genericui:card, CSS units
        val scssTok = SyntaxTokenizer(CodeLanguage.SCSS)
        val scssTokens = scssTok.tokenizeLine(
            "genericui:card #my-id &:hover :active :custom { width: 10px 50% 4unknown; color: #0d6efd !important !custom; }"
        )
        expect(scssTokens.any { it.type == SyntaxTokenType.TAG_NAME && it.text == "genericui:card" }).toBe(true)
        expect(scssTokens.any { it.type == SyntaxTokenType.TAG_NAME && it.text == "#my-id" }).toBe(true)
        expect(scssTokens.any { it.type == SyntaxTokenType.KEYWORD && it.text == "&:hover" }).toBe(true)
        expect(scssTokens.any { it.type == SyntaxTokenType.KEYWORD && it.text == ":active" }).toBe(true)
        expect(scssTokens.any { it.type == SyntaxTokenType.NUMBER_LITERAL && it.text == "10px" }).toBe(true)
        expect(scssTokens.any { it.type == SyntaxTokenType.NUMBER_LITERAL && it.text == "50%" }).toBe(true)
        expect(scssTokens.any { it.type == SyntaxTokenType.NUMBER_LITERAL && it.text == "#0d6efd" }).toBe(true)
        expect(scssTokens.any { it.type == SyntaxTokenType.KEYWORD && it.text == "!important" }).toBe(true)
        expect(scssTokens.any { it.type == SyntaxTokenType.OPERATOR && it.text == "!custom" }).toBe(true)

        // HTML / XML tags and bare '<'
        val htmlTok = SyntaxTokenizer(CodeLanguage.HTML.toDescriptor())
        val htmlTokens = htmlTok.tokenizeLine("<div id=\"main\">x < y</div>")
        expect(htmlTokens.any { it.type == SyntaxTokenType.TAG_NAME && it.text == "<div" }).toBe(true)
        expect(htmlTokens.any { it.type == SyntaxTokenType.TAG_NAME && it.text == "</div" }).toBe(true)
        expect(htmlTokens.any { it.type == SyntaxTokenType.ATTRIBUTE_NAME && it.text == "id" }).toBe(true)
        expect(htmlTokens.any { it.type == SyntaxTokenType.OPERATOR && it.text == "<" }).toBe(true)

        expect(SyntaxTokenizer.keywordsFor(CodeLanguage.SQL).contains("select")).toBe(true)
        expect(SyntaxTokenizer.keywordsFor(CodeLanguage.RUST.toDescriptor()).contains("fn")).toBe(true)
        expect(CodeLanguage.fromIdOrNull("")).toBeNull()
        expect(CodeLanguage.fromFileName("README.md")).toEqual(CodeLanguage.MARKDOWN)
        expect(CodeLanguage.fromFileName("noext")).toEqual(CodeLanguage.PLAIN_TEXT)
        expect(CodeLanguage.fromFenceTag("kts")).toEqual(CodeLanguage.KOTLIN)
        expect(CodeLanguage.fromFenceTag("")).toEqual(CodeLanguage.PLAIN_TEXT)
    }

    it("covers CodeDocumentBuffer multi-line insert, backward/forward line merge, auto-indent, bracket matching, and undo cap") {
        val emptyBuf = CodeDocumentBuffer()
        expect(emptyBuf.getText()).toEqual("")
        expect(emptyBuf.findMatchingBracket()).toBeNull()

        emptyBuf.setText("if ok:\n    pass")
        emptyBuf.setCursorPosition(CursorPosition(0, 6))
        emptyBuf.insertTextAtCursor("\n")
        expect(emptyBuf.getLine(1)).toEqual("    ")
        expect(emptyBuf.primaryCursor).toEqual(CursorPosition(1, 4))

        // Delete backward at col 0 merges with previous line
        emptyBuf.setCursorPosition(CursorPosition(1, 0))
        emptyBuf.deleteBackward()
        expect(emptyBuf.lineCount).toEqual(2)

        // Delete forward at end of line merges with next line
        emptyBuf.setCursorPosition(CursorPosition(0, emptyBuf.getLine(0).length))
        emptyBuf.deleteForward()
        expect(emptyBuf.lineCount).toEqual(1)

        // Multi-line insertTextAtCursor
        emptyBuf.setText("start end")
        emptyBuf.setCursorPosition(CursorPosition(0, 6))
        emptyBuf.insertTextAtCursor("A\nB\nC ")
        expect(emptyBuf.lineCount).toEqual(3)
        expect(emptyBuf.getLine(1)).toEqual("B")
        expect(emptyBuf.getLine(2)).toEqual("C end")

        // Selection deleteBackward and deleteForward
        emptyBuf.selectionRange = TextRange(CursorPosition(0, 0), CursorPosition(2, 2))
        emptyBuf.deleteBackward()
        expect(emptyBuf.getText()).toEqual("end")

        emptyBuf.setText("alpha\nbeta")
        emptyBuf.selectionRange = TextRange(CursorPosition(0, 2), CursorPosition(1, 2))
        emptyBuf.deleteForward()
        expect(emptyBuf.getText()).toEqual("alta")

        // Bracket auto-close variants
        val bracketsBuf = CodeDocumentBuffer("")
        bracketsBuf.insertTextAtCursor("[")
        expect(bracketsBuf.getText()).toEqual("[]")
        bracketsBuf.insertTextAtCursor("{")
        expect(bracketsBuf.getText()).toEqual("[{}]")
        bracketsBuf.insertTextAtCursor("\"")
        expect(bracketsBuf.getText()).toEqual("[{\"\"}]")
        bracketsBuf.insertTextAtCursor("'")
        expect(bracketsBuf.getText()).toEqual("[{\"''\"}]")

        // Matching opening brackets ] and }
        expect(bracketsBuf.findMatchingBracket(CursorPosition(0, 6))).toEqual(CursorPosition(0, 1))
        expect(bracketsBuf.findMatchingBracket(CursorPosition(0, 7))).toEqual(CursorPosition(0, 0))

        // Undo stack > 200 cap + replaceNext miss
        expect(bracketsBuf.replaceNext("notfound", "x")).toBe(false)
        for (i in 0 until 210) {
            bracketsBuf.insertTextAtCursor("a")
        }
        var undoCount = 0
        while (bracketsBuf.undo()) undoCount++
        expect(undoCount).toEqual(200)
        expect(bracketsBuf.redo()).toBe(true)
    }

    it("covers CodeSyntaxWysiwygDecorator bracket caret highlight and INFO/HINT/zero-width diagnostic styles") {
        val decorator = CodeSyntaxWysiwygDecorator(
            theme = CodeEditorTheme.LIGHT_IDE,
            tokenizer = SyntaxTokenizer(CodeLanguage.KOTLIN),
            matchedBracketProvider = { CursorPosition(0, 10) },
            caretPositionProvider = { CursorPosition(0, 0) },
            diagnosticsProvider = {
                listOf(
                    CodeDiagnostic(TextRange(CursorPosition(0, 0), CursorPosition(0, 3)), "info", CodeDiagnosticSeverity.INFO),
                    CodeDiagnostic(TextRange(CursorPosition(0, 4), CursorPosition(0, 7)), "hint", CodeDiagnosticSeverity.HINT),
                    CodeDiagnostic(TextRange(CursorPosition(0, 99), CursorPosition(0, 99)), "eof", CodeDiagnosticSeverity.ERROR)
                )
            }
        )
        val spans = decorator.decorate(0, "(abc + def)")
        expect(spans.count { it.cssClass == "code-bracket-match" }).toEqual(2)
        expect(spans.any { it.cssClass == "code-diagnostic-info" && it.style.underlineDecoration == WysiwygUnderlineStyle.DOTTED }).toBe(true)
        expect(spans.any { it.cssClass == "code-diagnostic-hint" && it.style.underlineDecoration == WysiwygUnderlineStyle.DASHED }).toBe(true)
        expect(spans.any { it.cssClass == "code-diagnostic-error" && it.startOffset == 10 && it.endOffset == 11 }).toBe(true)
    }

    it("covers IdeCodeEditor secondary ctor, property toggles, readOnly guards, key interceptor, gutter, minimap, and completion popover") {
        val customDesc = CodeLanguage.PYTHON.toDescriptor()
        val editor = IdeCodeEditor(
            initialText = "def greet():\n    x = 1\n    return x\n",
            languageDescriptor = customDesc,
            theme = CodeEditorTheme.DARK_IDE,
            width = 800,
            height = 480
        )
        var textEvents = 0
        var cursorEvents = 0
        editor.setOnTextChanged { textEvents++ }
        editor.setOnCursorChanged { cursorEvents++ }

        editor.showGutter = false
        expect(editor.gutterColumn.isVisible).toBe(false)
        editor.showGutter = true
        editor.showMinimap = false
        expect(editor.minimap.isVisible).toBe(false)
        editor.showMinimap = true
        editor.gutterWidthPx = 64f
        editor.fontFamily = "Fira Code"
        editor.fontSizePx = 15f
        editor.lineHeightPx = 22f
        editor.languageDescriptor = CodeLanguage.KOTLIN.toDescriptor()

        // readOnly blocks replaceNext / replaceAll and key editing
        editor.readOnly = true
        expect(editor.replaceNext("greet", "hello")).toBe(false)
        expect(editor.replaceAll("x", "y")).toEqual(0)
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = "Enter", code = "Enter"))).toBe(false)
        editor.readOnly = false

        // toggleBreakpoint on/off, toggleFold non-fold line
        expect(editor.toggleBreakpoint(1)).toBe(true)
        expect(editor.toggleBreakpoint(1)).toBe(false)
        expect(editor.toggleFold(2)).toBe(false)

        // Diagnostics + hover clear on setDiagnostics
        val diag = CodeDiagnostic(TextRange(CursorPosition(1, 4), CursorPosition(1, 5)), "test diag", CodeDiagnosticSeverity.ERROR)
        editor.setDiagnostics(listOf(diag))
        editor.wysiwygEditor.onLineHover?.invoke(1, 0, PointerEvent(0f, 0f))
        expect(editor.getHoveredDiagnostic()).toEqual(diag)
        editor.setDiagnostics(emptyList())
        expect(editor.getHoveredDiagnostic()).toBeNull()

        // Autocomplete key navigation (Ctrl+Space -> ArrowDown -> ArrowUp -> Escape -> Enter)
        editor.setCursorPosition(CursorPosition(2, 4))
        expect(
            editor.wysiwygEditor.onKeyInterceptor?.invoke(
                KeyEvent(key = " ", code = "Space", ctrlKey = true)
            )
        ).toBe(true)
        expect(editor.getActiveCompletions().size > 1).toBe(true)
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = "ArrowDown", code = "ArrowDown"))).toBe(true)
        expect(editor.getSelectedCompletionIndex()).toEqual(1)
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = "ArrowUp", code = "ArrowUp"))).toBe(true)
        expect(editor.getSelectedCompletionIndex()).toEqual(0)
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = "Escape", code = "Escape"))).toBe(true)
        expect(editor.getActiveCompletions().isEmpty()).toBe(true)

        editor.triggerAutocomplete()
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = "Enter", code = "Enter"))).toBe(true)
        expect(textEvents >= 1).toBe(true)
        expect(cursorEvents >= 1).toBe(true)

        // Key interceptor Enter & bracket auto-close & scroll callback
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = "Enter", code = "Enter"))).toBe(true)
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = "(", code = "Digit9"))).toBe(true)
        editor.wysiwygEditor.onScrollChanged?.invoke(1, 0f)
        expect(editor.firstVisibleLine).toEqual(1)

        // Minimap setters, requestRender, and pointer move jump
        val defaultMinimap = CodeMinimap()
        defaultMinimap.document = editor.document
        defaultMinimap.tokenizer = editor.tokenizer
        defaultMinimap.theme = CodeEditorTheme.LIGHT_IDE
        defaultMinimap.requestRender()
        var jumpedLine = -1
        defaultMinimap.onScrollToLineRequested = { jumpedLine = it }
        defaultMinimap.onPointerMove?.invoke(PointerEvent(x = 10f, y = 9f, buttonsMask = 1))
        expect(jumpedLine >= 0).toBe(true)

        // Gutter out-of-range firstVisibleIndex -> 0 rows
        editor.gutterColumn.updateGutter(
            visibleDocLines = listOf(0, 1),
            activeLine = 0,
            breakpoints = emptySet(),
            foldingRegions = emptyList(),
            diagnostics = emptyList(),
            firstVisibleIndex = 10
        )
        expect(editor.gutterColumn.renderedRowCount).toEqual(0)

        // CompletionPopover empty dismiss & filterByPrefix
        val popover = CodeCompletionPopover()
        popover.showCompletions(emptyList())
        popover.updateSelection(0)
        val filtered = popover.filterByPrefix(
            listOf(
                CompletionItem("fun", CompletionItemKind.KEYWORD, detail = "keyword", documentation = "Declares function"),
                CompletionItem("val", CompletionItemKind.KEYWORD)
            ),
            prefix = ""
        )
        expect(filtered.size).toEqual(2)
        editor.dismissPopovers()
    }
}

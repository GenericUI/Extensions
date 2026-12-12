package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val codeEditorFullCoverageSuite: JestSuiteNode = jestSuite("CodeEditorFullCoverageTest") {

    it("ScssLanguageSupport provides context-aware completions, diagnostics, and editor configuration") {
        val scss = """
            ${'$'}primary-accent: #38bdf8;
            @mixin card-surface {
                background-color: ${'$'}primary-accent;
            }
            @macos {
                genericui:card {
                    padding: 8px;
                    content: "escaped \"quote\" }";
                    // comment with }
                    /* inline block comment */
                }
            }
        """.trimIndent()

        val doc = CodeDocumentBuffer(scss)
        val provider = ScssLanguageSupport.createCompletionProvider()

        val varCompletions = provider.computeCompletions(doc, CursorPosition(3, 25), "prim")
        expect(varCompletions.any { it.label == "${'$'}primary-accent" && it.kind == CompletionItemKind.VARIABLE }).toBe(true)

        val mixinCompletions = provider.computeCompletions(doc, CursorPosition(0, 0), "card")
        expect(mixinCompletions.any { it.label == "card-surface" && it.kind == CompletionItemKind.FUNCTION }).toBe(true)

        val dirCompletions = provider.computeCompletions(doc, CursorPosition(4, 3), "mac")
        expect(dirCompletions.any { it.label == "@macos" }).toBe(true)

        val propCompletions = provider.computeCompletions(doc, CursorPosition(6, 10), "backg")
        expect(propCompletions.any { it.label == "background-color" && it.kind == CompletionItemKind.PROPERTY }).toBe(true)

        val tagCompletions = provider.computeCompletions(doc, CursorPosition(5, 8), "card")
        expect(tagCompletions.any { it.label == "genericui:card" && it.kind == CompletionItemKind.CLASS }).toBe(true)

        val htmlCompletions = provider.computeCompletions(doc, CursorPosition(0, 0), "sect")
        expect(htmlCompletions.any { it.label == "section" && it.kind == CompletionItemKind.INTERFACE }).toBe(true)

        expect(ScssLanguageSupport.validateScssDiagnostics(scss).isEmpty()).toBe(true)

        val broken = ".a {\n  color: red;\n}\n}\n.b {\n/* unclosed"
        val diags = ScssLanguageSupport.validateScssDiagnostics(broken)
        expect(diags.any { it.code == "SCSS_UNEXPECTED_CLOSE_BRACE" }).toBe(true)
        expect(diags.any { it.code == "SCSS_UNCLOSED_COMMENT" }).toBe(true)
        expect(diags.any { it.code == "SCSS_UNCLOSED_OPEN_BRACE" }).toBe(true)

        val editor = IdeCodeEditor(initialText = broken, language = CodeLanguage.KOTLIN)
        ScssLanguageSupport.configureAsScssEditor(editor)
        expect(editor.language).toBe(CodeLanguage.SCSS)
        expect(editor.getDiagnostics().size).toBe(3)
    }

    it("SyntaxTokenizer tokenizes Kotlin, SCSS, JSON, XML, Python, SQL, and multi-line comments/strings", timeoutMs = 5000L) {
        val ktTokenizer = SyntaxTokenizer(CodeLanguage.KOTLIN)
        val ktTokens = ktTokenizer.tokenizeDocument(
            listOf(
                "/** doc comment",
                " * continues */",
                "@Composable fun test(): Int {",
                "    val s = \"\"\"multi",
                "line\"\"\"",
                "    return 42 // end",
                "}"
            )
        )
        expect(ktTokens[0].any { it.type == SyntaxTokenType.DOC_COMMENT }).toBe(true)
        expect(ktTokens[1].any { it.type == SyntaxTokenType.COMMENT_BLOCK }).toBe(true)
        expect(ktTokens[2].any { it.type == SyntaxTokenType.ANNOTATION }).toBe(true)
        expect(ktTokens[2].any { it.type == SyntaxTokenType.KEYWORD }).toBe(true)
        expect(ktTokens[4].any { it.type == SyntaxTokenType.STRING_LITERAL }).toBe(true)
        expect(ktTokens[5].any { it.type == SyntaxTokenType.NUMBER_LITERAL }).toBe(true)
        expect(ktTokens[5].any { it.type == SyntaxTokenType.COMMENT_LINE }).toBe(true)

        val scssTokenizer = SyntaxTokenizer(CodeLanguage.SCSS)
        val scssLine = scssTokenizer.tokenizeLine("@include card(\$accent, #ff00aa) !important;")
        expect(scssLine.any { it.type == SyntaxTokenType.ANNOTATION && it.text == "@include" }).toBe(true)
        expect(scssLine.any { it.text.contains("!important") }).toBe(true)

        for (lang in CodeLanguage.entries) {
            val tok = SyntaxTokenizer(lang)
            val res = tok.tokenizeLine("val x = \"abc\" + 123")
            expect(res.isNotEmpty()).toBe(true)
        }
    }

    it("CodeDocumentBuffer handles edits, auto-indent, bracket matching, undo/redo, find, and replace") {
        val buf = CodeDocumentBuffer("fun demo() {", tabSize = 4, autoCloseBrackets = true)
        buf.setCursorPosition(CursorPosition(0, 12))
        buf.insertTextAtCursor("\n")
        expect(buf.lineCount).toBe(2)
        expect(buf.primaryCursor).toEqual(CursorPosition(1, 4))

        buf.insertTextAtCursor("(")
        expect(buf.getLine(1)).toBe("    ()")
        expect(buf.primaryCursor).toEqual(CursorPosition(1, 5))

        buf.insertTextAtCursor("arg")
        expect(buf.getLine(1)).toBe("    (arg)")

        buf.deleteBackward()
        expect(buf.getLine(1)).toBe("    (ar)")
        buf.deleteForward()
        expect(buf.getLine(1)).toBe("    (ar")

        expect(buf.undo()).toBe(true)
        expect(buf.getLine(1)).toBe("    (ar)")
        expect(buf.redo()).toBe(true)
        expect(buf.getLine(1)).toBe("    (ar")

        buf.setText("val a = { x }\nval b = a", recordUndo = true)
        expect(buf.findMatchingBracket(CursorPosition(0, 8))).toEqual(CursorPosition(0, 12))
        expect(buf.findMatchingBracket(CursorPosition(0, 12))).toEqual(CursorPosition(0, 8))

        val matches = buf.findAll("val")
        expect(matches.size).toBe(2)
        expect(buf.replaceNext("val", "var")).toBe(true)
        expect(buf.getLine(0).startsWith("var")).toBe(true)
        expect(buf.replaceAll("a", "z") > 0).toBe(true)
    }

    it("CodeMinimap, CodeGutterColumn, CodeCompletionPopover, and CodeDiagnosticHoverPopover render and dispatch interactions") {
        val doc = CodeDocumentBuffer("fun a() {\n  val x = 1\n  return x\n}")
        val diags = listOf(
            CodeDiagnostic(TextRange(CursorPosition(1, 2), CursorPosition(1, 7)), "Warn", CodeDiagnosticSeverity.WARNING, code = "W1", quickFixes = listOf("Remove")),
            CodeDiagnostic(TextRange(CursorPosition(2, 2), CursorPosition(2, 8)), "Err", CodeDiagnosticSeverity.ERROR),
            CodeDiagnostic(TextRange(CursorPosition(0, 0), CursorPosition(0, 3)), "Info", CodeDiagnosticSeverity.INFO),
            CodeDiagnostic(TextRange(CursorPosition(3, 0), CursorPosition(3, 1)), "Hint", CodeDiagnosticSeverity.HINT)
        )

        var jumpedLine = -1
        val minimap = CodeMinimap(document = doc, theme = CodeEditorTheme.LIGHT_IDE, width = 80, height = 120)
        minimap.diagnostics = diags
        minimap.firstVisibleLine = 1
        minimap.visibleLineCount = 2
        minimap.onScrollToLineRequested = { jumpedLine = it }
        expect(minimap.renderedLineCount).toBe(4)
        minimap.onPointerDown?.invoke(PointerEvent(x = 10f, y = 6f, button = 1))
        expect(jumpedLine >= 0).toBe(true)

        val gutter = CodeGutterColumn(theme = CodeEditorTheme.DRACULA)
        var bpLine = -1
        var foldLine = -1
        var selectedLine = -1
        var hoveredDiag: CodeDiagnostic? = null
        gutter.onToggleBreakpoint = { bpLine = it }
        gutter.onToggleFold = { foldLine = it }
        gutter.onLineSelected = { selectedLine = it }
        gutter.onDiagnosticHover = { _, d -> hoveredDiag = d }
        gutter.updateGutter(
            visibleDocLines = listOf(0, 1, 2, 3),
            activeLine = 1,
            breakpoints = setOf(1),
            foldingRegions = listOf(CodeFoldingRegion(0, 3, isCollapsed = false)),
            diagnostics = diags
        )
        expect(gutter.renderedRowCount).toBe(4)
        expect(gutter.renderedLineNumbers).toEqual(listOf(1, 2, 3, 4))
        expect(bpLine).toBe(-1)
        expect(foldLine).toBe(-1)
        expect(selectedLine).toBe(-1)
        expect(hoveredDiag).toBeNull()

        val compPopover = CodeCompletionPopover(maxVisibleItems = 5)
        val items = listOf(
            CompletionItem("alpha", CompletionItemKind.FUNCTION, detail = "fn", documentation = "Alpha doc"),
            CompletionItem("beta", CompletionItemKind.KEYWORD),
            CompletionItem("gamma", CompletionItemKind.VARIABLE)
        )
        var pickedItem: CompletionItem? = null
        compPopover.onItemSelected = { _, item -> pickedItem = item }
        compPopover.showCompletions(items, selected = 1)
        expect(compPopover.renderedRowCount).toBe(3)
        expect(compPopover.selectedIndex).toBe(1)
        compPopover.updateSelection(2)
        expect(compPopover.selectedIndex).toBe(2)
        val filtered = compPopover.filterByPrefix(items, "be")
        expect(filtered.size).toBe(1)
        compPopover.dismiss()
        expect(compPopover.renderedRowCount).toBe(0)
        expect(pickedItem).toBeNull()

        val diagPopover = CodeDiagnosticHoverPopover()
        for (d in diags) {
            diagPopover.showDiagnostic(d)
            expect(diagPopover.currentDiagnostic).toBe(d)
            expect(diagPopover.severityBadge.text).toBe(d.severity.name)
        }
        diagPopover.dismiss()
        expect(diagPopover.currentDiagnostic).toBeNull()
    }

    it("IdeCodeEditor handles autocomplete, key events, folding, breakpoints, find/replace, and themes") {
        val code = """
            fun hello() {
                val count = 1
                println(count)
            }
        """.trimIndent()
        val editor = IdeCodeEditor(code, CodeLanguage.KOTLIN, CodeEditorTheme.DARK_IDE)
        editor.theme = CodeEditorTheme.LIGHT_IDE
        editor.fontFamily = "Fira Code"
        editor.fontSizePx = 16f
        editor.lineHeightPx = 22f
        editor.gutterWidthPx = 64f
        editor.showGutter = false
        expect(editor.gutterColumn.isVisible).toBe(false)
        editor.showGutter = true
        editor.showMinimap = false
        expect(editor.minimap.isVisible).toBe(false)
        editor.showMinimap = true

        editor.toggleBreakpoint(1)
        expect(editor.breakpoints.contains(1)).toBe(true)
        editor.toggleBreakpoint(1)
        expect(editor.breakpoints.contains(1)).toBe(false)

        expect(editor.toggleFold(0)).toBe(true)
        expect(editor.toggleFold(0)).toBe(true)

        val matches = editor.find("count")
        expect(matches.size).toBe(2)
        expect(editor.replaceNext("count", "total")).toBe(true)
        expect(editor.getText().contains("total")).toBe(true)
        expect(editor.replaceAll("total", "n") >= 1).toBe(true)
        expect(editor.document.undo()).toBe(true)
        expect(editor.document.redo()).toBe(true)

        // Autocomplete popup & keyboard navigation
        editor.setCursorPosition(CursorPosition(1, 6))
        editor.triggerAutocomplete()
        expect(editor.getActiveCompletions().isNotEmpty()).toBe(true)
        expect(editor.completionPopover.isVisible).toBe(true)
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent("ArrowDown", "ArrowDown"))).toBe(true)
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent("ArrowUp", "ArrowUp"))).toBe(true)
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent("Escape", "Escape"))).toBe(true)
        expect(editor.completionPopover.isVisible).toBe(false)

        editor.setCursorPosition(CursorPosition(1, 7))
        editor.triggerAutocomplete()
        expect(editor.acceptSelectedCompletion()).toBe(true)

        editor.readOnly = true
        expect(editor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent("Enter", "Enter"))).toBe(false)
    }

    it("CodeLanguageRegistry and CodeLanguageDescriptor support open custom languages without closed enums", timeoutMs = 5000L) {
        val customLang = CodeLanguageDescriptor(
            id = "wgsl-custom",
            displayName = "Custom Shader",
            extensions = listOf("wshader"),
            fenceTags = listOf("wshader", "customshader"),
            lineCommentPrefix = "--",
            blockCommentStart = "{-",
            blockCommentEnd = "-}",
            keywords = setOf("shader", "kernel", "bind"),
            isStylesheetLanguage = false,
            supportsXmlAttributes = false
        )
        try {
            CodeLanguageRegistry.register(customLang)
            expect(CodeLanguageRegistry.fromFileName("effect.wshader")).toEqual(customLang)
            expect(CodeLanguageRegistry.fromFenceTag("customshader")).toEqual(customLang)

            val tokenizer = SyntaxTokenizer(customLang)
            val tokens = tokenizer.tokenizeLine("kernel main() -- entry")
            expect(tokens.any { it.type == SyntaxTokenType.KEYWORD && it.text == "kernel" }).toBe(true)
            expect(tokens.any { it.type == SyntaxTokenType.COMMENT_LINE && it.text == "-- entry" }).toBe(true)

            val editor = IdeCodeEditor("bind group0;\nshader entry {}", customLang)
            expect(editor.languageDescriptor).toEqual(customLang)
            editor.setCursorPosition(CursorPosition(0, 1))
            editor.triggerAutocomplete()
            expect(editor.getActiveCompletions().any { it.label == "bind" }).toBe(true)
        } finally {
            CodeLanguageRegistry.unregister("wgsl-custom")
        }
    }
}

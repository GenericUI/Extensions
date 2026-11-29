package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.ext.wysiwyg.WysiwygDocPosition
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditMode
import com.nexustools.genericui.ext.wysiwyg.WysiwygMergedSegment
import com.nexustools.genericui.ext.wysiwyg.WysiwygUnderlineStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val ideCodeEditorWysiwygSuite: JestSuiteNode = jestSuite("IdeCodeEditorWysiwygTest") {

    it("decoratorProducesStyledSpansForTokensBracketsSearchAndDiagnostics") {
        val sampleLines = listOf(
            "fun greet(name: String) {",
            "    val msg = \"hello\" // note",
            "}"
        )
        val tokenizer = SyntaxTokenizer(CodeLanguage.KOTLIN)
        val diag = CodeDiagnostic(
            range = TextRange(CursorPosition(1, 8), CursorPosition(1, 11)),
            message = "Unused variable msg",
            severity = CodeDiagnosticSeverity.WARNING,
            code = "W001"
        )
        val decorator = CodeSyntaxWysiwygDecorator(
            theme = CodeEditorTheme.DARK_IDE,
            tokenizer = tokenizer,
            diagnosticsProvider = { listOf(diag) },
            matchedBracketProvider = { CursorPosition(0, 24) },
            caretPositionProvider = { CursorPosition(2, 0) },
            searchHighlightsProvider = {
                listOf(TextRange(CursorPosition(1, 15), CursorPosition(1, 20)))
            }
        )

        val line0Spans = decorator.decorate(0, sampleLines[0])
        expect(line0Spans.any { it.cssClass == "code-token-keyword" && it.style.bold }).toBe(true)
        expect(line0Spans.any { it.cssClass == "code-bracket-match" && it.startOffset == 24 }).toBe(true)

        val line1Spans = decorator.decorate(1, sampleLines[1])
        expect(line1Spans.any { it.cssClass == "code-token-string_literal" }).toBe(true)
        expect(line1Spans.any { it.cssClass == "code-token-comment_line" && it.style.italic }).toBe(true)
        expect(line1Spans.any { it.cssClass == "code-search-match" }).toBe(true)
        val diagSpan = line1Spans.firstOrNull { it.cssClass == "code-diagnostic-warning" }
        expect(diagSpan).toBeNotNull()
        if (diagSpan != null) {
            expect(diagSpan.style.underlineDecoration).toEqual(WysiwygUnderlineStyle.WAVY)
            expect(diagSpan.tooltipText).toEqual("[WARNING] Unused variable msg")
        }
    }

    it("editorSyncsWysiwygEditingFoldingBracketsAndMinimap") {
        val code = """
            fun demo() {
                val x = 42
                println(x)
            }
        """.trimIndent()

        var latestChangedText = ""
        val editor = IdeCodeEditor(
            initialText = code,
            language = CodeLanguage.KOTLIN,
            theme = CodeEditorTheme.DARK_IDE,
            width = 800,
            height = 480
        )
        editor.setOnTextChanged { latestChangedText = it }

        expect(editor.wysiwygEditor.mode).toEqual(WysiwygEditMode.PROGRAMMATIC_STYLED)
        expect(editor.document.lineCount).toEqual(4)
        expect(editor.wysiwygEditor.document.blockCount).toEqual(4)
        expect(editor.gutterColumn.renderedRowCount).toEqual(4)
        expect(editor.minimap.renderedLineCount).toEqual(4)

        // Verify WYSIWYG decorator segments on line 0
        val segs0 = editor.wysiwygEditor.renderedSegmentsForBlock(0)
            .filterIsInstance<WysiwygMergedSegment.TextSegment>()
        expect(segs0.first().text).toEqual("fun")
        expect(segs0.first().style.foregroundColor).toEqual(CodeEditorTheme.DARK_IDE.colorForToken(SyntaxTokenType.KEYWORD))

        // Typing via WYSIWYG syncs back to CodeDocumentBuffer
        editor.wysiwygEditor.setCaretPosition(WysiwygDocPosition(1, 14))
        editor.wysiwygEditor.handleKeyEvent(KeyEvent(key = "0"))
        expect(editor.document.getLine(1)).toEqual("    val x = 420")
        expect(latestChangedText.contains("420")).toBe(true)

        // Folding collapses hidden lines from WYSIWYG viewport and gutter and embeds inline chip
        val folds = editor.getFoldingRegions()
        expect(folds.isNotEmpty()).toBe(true)
        expect(editor.toggleFold(0)).toBe(true)
        expect(editor.wysiwygEditor.document.blockCount).toEqual(1)
        expect(editor.gutterColumn.renderedLineNumbers).toEqual(listOf(1))
        val foldedSegs = editor.wysiwygEditor.renderedSegmentsForBlock(0)
        expect(foldedSegs.any { it is WysiwygMergedSegment.ComponentSegment }).toBe(true)

        // Unfolding restores all 4 lines
        expect(editor.toggleFold(0)).toBe(true)
        expect(editor.wysiwygEditor.document.blockCount).toEqual(4)
        expect(editor.gutterColumn.renderedLineNumbers).toEqual(listOf(1, 2, 3, 4))

        // Minimap scroll interaction updates editor firstVisibleLine
        editor.minimap.onScrollToLineRequested?.invoke(2)
        expect(editor.firstVisibleLine).toEqual(2)
    }

    it("editorSupportsDiagnosticsPopoverAndAutocompleteAccept") {
        val editor = IdeCodeEditor(
            initialText = "fu",
            language = CodeLanguage.KOTLIN
        )
        val diag = CodeDiagnostic(
            range = TextRange(CursorPosition(0, 0), CursorPosition(0, 2)),
            message = "Unresolved token",
            severity = CodeDiagnosticSeverity.ERROR,
            code = "E101",
            quickFixes = listOf("Complete keyword fun")
        )
        editor.setDiagnostics(listOf(diag))
        expect(editor.getDiagnostics()).toHaveLength(1)

        // Hover triggers diagnostic popover
        editor.wysiwygEditor.onLineHover?.invoke(0, 1, com.nexustools.genericui.event.PointerEvent(x = 10f, y = 10f))
        expect(editor.getHoveredDiagnostic()).toEqual(diag)
        expect(editor.diagnosticHoverPopover.isVisible).toBe(true)
        expect(editor.diagnosticHoverPopover.severityBadge.text).toEqual("ERROR")

        // Autocomplete filters & accepts completion
        editor.setCursorPosition(CursorPosition(0, 2))
        editor.triggerAutocomplete()
        val completions = editor.getActiveCompletions()
        expect(completions.any { it.label == "fun" }).toBe(true)
        expect(editor.completionPopover.isVisible).toBe(true)

        val funIdx = completions.indexOfFirst { it.label == "fun" }
        repeat(funIdx) {
            editor.wysiwygEditor.handleKeyEvent(KeyEvent(key = "ArrowDown"))
        }
        expect(editor.getSelectedCompletionIndex()).toEqual(funIdx)
        expect(editor.acceptSelectedCompletion()).toBe(true)
        expect(editor.getText()).toEqual("fun")
        expect(editor.completionPopover.isVisible).toBe(false)
    }
}

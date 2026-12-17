package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.codeeditor.res.RC
import com.nexustools.genericui.ext.codeeditor.res.Resource
import com.nexustools.genericui.ext.wysiwyg.WysiwygDocPosition
import com.nexustools.genericui.ext.wysiwyg.WysiwygMergedSegment
import com.nexustools.genericui.ext.wysiwyg.WysiwygSelection
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun collectDescendants(root: AbstractComponent, out: MutableList<AbstractComponent>) {
    out.add(root)
    if (root is AbstractContainer) {
        for (child in root.children) {
            collectDescendants(child, out)
        }
    }
}

@JestSuite
val wave10CodeEditorSuite: JestSuiteNode = jestSuite("Wave10CodeEditorTest") {

    it("covers IdeCodeEditor gutter/completion/fold/bracket/selection callbacks, SyntaxTokenizer, Registry, Extension, and RC/Resource", timeoutMs = 15_000L) {
        // CodeEditorExtension lifecycle hook when unregistered
        CodeEditorExtension.ensureStyleSheetRegistered()
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(CodeEditorExtension.DEFAULT_STYLE_MODULE_ID)
        val app = Application()
        GenericUiExtensionRegistry.dispatchAppPrepared(app, GenericUiAppDescriptor())
        expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == CodeEditorExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)
        app.dispose()

        // Default IdeCodeEditor() constructor & getters
        val blankEditor = IdeCodeEditor()
        expect(blankEditor.horizontalScrollPx).toEqual(0f)
        expect(blankEditor.readOnly).toBe(false)
        blankEditor.setText("fun a() {\n    val x = 1\n    val y = 2\n}")
        expect(blankEditor.getFoldingRegions().size).toEqual(1)

        // Gutter interactive callbacks: breakpoint button, diagnostic hover enter/leave, line number pointerDown, fold button
        val diag = CodeDiagnostic(
            range = TextRange(CursorPosition(0, 0), CursorPosition(0, 3)),
            message = "Diag msg",
            severity = CodeDiagnosticSeverity.WARNING,
            code = "W10"
        )
        blankEditor.setDiagnostics(listOf(diag))
        val gutterNodes = ArrayList<AbstractComponent>()
        for (row in blankEditor.gutterColumn.renderedRows) {
            collectDescendants(row, gutterNodes)
        }
        val bpBtn = gutterNodes.filterIsInstance<StyledButton>().firstOrNull { it.hasClass("code-gutter-bp") }
        val foldBtn = gutterNodes.filterIsInstance<StyledButton>().firstOrNull { it.hasClass("code-gutter-fold-btn") }
        val diagText = gutterNodes.filterIsInstance<Text>().firstOrNull { it.hasClass("code-gutter-diag") }
        val lineNumText = gutterNodes.filterIsInstance<Text>().firstOrNull { it.hasClass("code-gutter-line-num") }
        expect(bpBtn).toBeNotNull()
        expect(foldBtn).toBeNotNull()
        expect(diagText).toBeNotNull()
        expect(lineNumText).toBeNotNull()

        bpBtn?.triggerClick()
        expect(blankEditor.breakpoints.contains(0)).toBe(true)
        diagText?.onPointerEnter?.invoke(PointerEvent(0f, 0f))
        expect(blankEditor.getHoveredDiagnostic()).toEqual(diag)
        diagText?.onPointerLeave?.invoke(PointerEvent(0f, 0f))
        expect(blankEditor.getHoveredDiagnostic()).toBeNull()
        lineNumText?.onPointerDown?.invoke(PointerEvent(0f, 0f))
        expect(blankEditor.document.primaryCursor.line).toEqual(0)
        foldBtn?.triggerClick()
        expect(blankEditor.getFoldingRegions().first().isCollapsed).toBe(true)

        // Fold chip inline component click expands fold
        val foldChip = blankEditor.wysiwygEditor.renderedSegmentsForBlock(0)
            .filterIsInstance<WysiwygMergedSegment.ComponentSegment>()
            .firstOrNull()?.component
        expect(foldChip).toBeNotNull()

        // Edit via WYSIWYG while fold is collapsed (exercises mergedLines path in syncFromWysiwygToBuffer)
        blankEditor.wysiwygEditor.setCaretPosition(WysiwygDocPosition(0, 0))
        blankEditor.wysiwygEditor.commandController.insertText(" ")
        expect(blankEditor.getText().startsWith(" fun")).toBe(true)

        // Ensure fold 0 is collapsed, then click inline fold chip to expand
        if (!blankEditor.getFoldingRegions().first().isCollapsed) {
            expect(blankEditor.toggleFold(0)).toBe(true)
        }
        expect(blankEditor.getFoldingRegions().first().isCollapsed).toBe(true)
        val chip2 = blankEditor.wysiwygEditor.renderedSegmentsForBlock(0)
            .filterIsInstance<WysiwygMergedSegment.ComponentSegment>()
            .first().component
        chip2.component.triggerClick()
        expect(blankEditor.getFoldingRegions().first().isCollapsed).toBe(false)

        // Non-collapsed selection sync both ways (syncSelectionFromWysiwygInternal & mapBufferSelectionToWysiwyg)
        blankEditor.wysiwygEditor.setSelectionRange(
            WysiwygSelection(WysiwygDocPosition(0, 0), WysiwygDocPosition(1, 3))
        )
        expect(blankEditor.document.selectionRange?.isEmpty).toBe(false)
        blankEditor.document.selectionRange = TextRange(CursorPosition(0, 1), CursorPosition(1, 2))
        blankEditor.setCursorPosition(CursorPosition(1, 2), clearSelection = false)

        // Autocomplete empty result dismissal + popover row click acceptance
        blankEditor.setText("zzzz_nomatch")
        blankEditor.setCursorPosition(CursorPosition(0, 12))
        blankEditor.triggerAutocomplete()
        expect(blankEditor.getActiveCompletions().isEmpty()).toBe(true)

        blankEditor.setText("fu")
        blankEditor.setCursorPosition(CursorPosition(0, 2))
        blankEditor.triggerAutocomplete()
        expect(blankEditor.getActiveCompletions().isNotEmpty()).toBe(true)
        val popoverNodes = ArrayList<AbstractComponent>()
        collectDescendants(blankEditor.completionPopover, popoverNodes)
        val rowBtn = popoverNodes.filterIsInstance<StyledButton>().firstOrNull { it.hasClass("code-completion-item") }
        rowBtn?.triggerClick()
        expect(blankEditor.getActiveCompletions().isEmpty()).toBe(true)

        // Auto-close brackets [, {, ", ' and Enter auto-indent after ':' and plain line
        blankEditor.setText("def f():")
        blankEditor.setCursorPosition(CursorPosition(0, 8))
        expect(blankEditor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = "Enter", code = "Enter"))).toBe(true)
        for (ch in listOf("[", "{", "\"", "'")) {
            expect(blankEditor.wysiwygEditor.onKeyInterceptor?.invoke(KeyEvent(key = ch, code = ch))).toBe(true)
        }
        blankEditor.document.insertNewLineWithAutoIndent()
        expect(blankEditor.document.extractWordPrefixAt().isEmpty()).toBe(true)

        // Minimap & LanguageRegistry & CodeLanguage & Descriptor defaults
        expect(blankEditor.minimap.firstVisibleLine >= 0).toBe(true)
        expect(CodeLanguageRegistry.findById("kotlin")).toBeNotNull()
        expect(CodeLanguageRegistry.fromFileName("no_ext").id).toEqual("PLAIN_TEXT")
        expect(CodeLanguageRegistry.fromFenceTag("unknown_fence_xyz").id).toEqual("PLAIN_TEXT")
        expect(CodeLanguageRegistry.registeredLanguages().isNotEmpty()).toBe(true)
        expect(CodeLanguage.fromFenceTag("unknown_fence_xyz")).toEqual(CodeLanguage.PLAIN_TEXT)
        val defaultDesc = CodeLanguageDescriptor(id = "custom", displayName = "Custom")
        expect(defaultDesc.lineCommentPrefix).toEqual("//")

        // SyntaxTokenizer: unclosed multiline string across lines & single-line block comment
        val tok = SyntaxTokenizer(CodeLanguage.KOTLIN)
        val docTokens = tok.tokenizeDocument(
            listOf(
                "val a = \"\"\"start",
                "still in string",
                "\"\"\" /* single line doc */ val z = 1"
            )
        )
        expect(docTokens[1].single().type).toEqual(SyntaxTokenType.STRING_LITERAL)
        expect(docTokens[2].any { it.type == SyntaxTokenType.COMMENT_BLOCK }).toBe(true)

        // Generated RC / Resource accessors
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

        val strId = ResourceID(0x709F0A01, ResourceType.STRING, "w10_ce_str")
        val rawId = ResourceID(0x709F0A02, ResourceType.RAW, "w10_ce_raw")
        expect(Resource.getString(strId)).toEqual("w10_ce_str")
        expect(RC.getString(strId)).toEqual("w10_ce_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_ce_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}

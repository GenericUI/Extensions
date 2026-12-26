package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.ext.wysiwyg.WysiwygBlock
import com.nexustools.genericui.ext.wysiwyg.WysiwygDocPosition
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditMode
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditor
import com.nexustools.genericui.ext.wysiwyg.WysiwygFocusStyleMode
import com.nexustools.genericui.ext.wysiwyg.WysiwygInlineComponent
import com.nexustools.genericui.ext.wysiwyg.WysiwygInlineNode
import com.nexustools.genericui.ext.wysiwyg.WysiwygParagraphBlock
import com.nexustools.genericui.ext.wysiwyg.WysiwygSelection
import com.nexustools.genericui.ext.wysiwyg.WysiwygTextRun
import com.nexustools.genericui.ext.wysiwyg.WysiwygTransaction
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.ast.model.AstDiagnostic
import com.nexustools.knode.ast.model.AstFoldingRange
import com.nexustools.knode.ast.source.SourceDocument
import com.nexustools.knode.codeanalysis.CodeAnalysisService
import com.nexustools.knode.codeanalysis.LintDiagnostic
import com.nexustools.knode.codeanalysis.SemanticToken
import com.nexustools.knode.nulllogger.NullLogger

/**
 * Full IDE-style Code Editor [Composite] backed by `:extensions:ui:wysiwyg`'s [WysiwygEditor]
 * in [WysiwygEditMode.PROGRAMMATIC_STYLED] mode with pure GenericUI gutter, minimap, diagnostic
 * hover popover, and autocomplete popover (zero Canvas2D, ImageProcessing, Overlay, or Alien deps).
 *
 * Features:
 * - Multi-language lexical syntax highlighting ([SyntaxTokenizer] + [CodeEditorTheme]).
 * - Line-number, breakpoint, diagnostic marker, and code-folding (`{ ... }`) gutter ([CodeGutterColumn]).
 * - Bracket matching, auto-indentation, bracket auto-closing, and undo/redo ([CodeDocumentBuffer]).
 * - Inline compiler/linter diagnostic underlines ([CodeDiagnostic]) and [CodeDiagnosticHoverPopover].
 * - Context-aware IntelliSense autocomplete popup ([CodeCompletionPopover] & [CodeCompletionProvider]).
 * - Find & Replace search highlights and synchronized pure-GenericUI [CodeMinimap] overview.
 */
open class IdeCodeEditor(
    initialText: String = "",
    language: CodeLanguage = CodeLanguage.KOTLIN,
    theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE,
    width: Int = 960,
    height: Int = 640
) : Composite(
    classPrefix = "ide-code-editor",
    tagName = "genericui:ide-code-editor"
) {
    constructor(
        initialText: String = "",
        languageDescriptor: CodeLanguageDescriptor,
        theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE,
        width: Int = 960,
        height: Int = 640
    ) : this(
        initialText = initialText,
        language = CodeLanguage.fromIdOrNull(languageDescriptor.id) ?: CodeLanguage.PLAIN_TEXT,
        theme = theme,
        width = width,
        height = height
    ) {
        this.languageDescriptor = languageDescriptor
    }

    private val logger = NullLogger("codeeditor", "ide-editor")
    val document: CodeDocumentBuffer = CodeDocumentBuffer(initialText)
    val tokenizer: SyntaxTokenizer = SyntaxTokenizer(language)
    private var hasExternalFoldingOverride: Boolean = false
    private var activeAnalysisBridge: CodeAnalysisBridge? = null

    var documentUri: String = "untitled://buffer"

    private val foldingRegions = mutableListOf<CodeFoldingRegion>()
    private var cachedTokens: List<List<SyntaxToken>> = emptyList()
    private var semanticTokenSpans: List<List<SyntaxToken>>? = null
    private var diagnosticsList: List<CodeDiagnostic> = emptyList()
    private var searchHighlights: List<TextRange> = emptyList()
    private var currentSearchMatchIndex: Int = 0
    private var visibleDocLines: List<Int> = emptyList()

    private var activeCompletions: List<CompletionItem> = emptyList()
    private var selectedCompletionIndex: Int = 0
    private var hoveredDiagnostic: CodeDiagnostic? = null
    private var suppressSyncFromWysiwyg: Boolean = false
    private var suppressSyncToWysiwyg: Boolean = false
    private var batchDepth: Int = 0
    private var pendingRebuildSyntax: Boolean = false
    private var pendingDecorRefresh: Boolean = false

    private var onTextChangedListener: ((String) -> Unit)? = null
    private var onCursorChangedListener: ((CursorPosition) -> Unit)? = null

    val breakpoints: MutableSet<Int> = linkedSetOf()
    var completionProvider: CodeCompletionProvider? = null
    var hoverProvider: CodeHoverProvider? = null
    var signatureHelpProvider: CodeSignatureHelpProvider? = null
    var codeActionHandler: CodeActionHandler? = null
    var onGoToDefinition: ((CursorPosition) -> Unit)? = null
    var onCtrlClickDefinition: ((CursorPosition) -> Unit)? = null
    var onRenameRequested: ((CursorPosition) -> Unit)? = null
    var onFormatDocumentRequested: (() -> Unit)? = null

    var firstVisibleLine: Int = 0
        private set
    var horizontalScrollPx: Float = 0f
        private set

    val syntaxDecorator: CodeSyntaxWysiwygDecorator = CodeSyntaxWysiwygDecorator(
        theme = theme,
        tokenizer = tokenizer,
        lineMapper = { blockIndex -> visibleBlockToDocLine(blockIndex) },
        cachedTokensProvider = { docLine -> cachedTokens.getOrNull(docLine) },
        diagnosticsProvider = { diagnosticsList },
        matchedBracketProvider = { document.findMatchingBracket(document.primaryCursor) },
        caretPositionProvider = { document.primaryCursor },
        searchHighlightsProvider = { searchHighlights }
    )

    val wysiwygEditor: WysiwygEditor = WysiwygEditor(
        initialText = "",
        mode = WysiwygEditMode.PROGRAMMATIC_STYLED,
        focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY,
        decorator = syntaxDecorator,
        wrapLines = false
    ).apply {
        addClass("ide-code-wysiwyg")
        batchUpdate {
            fontFamily = "JetBrains Mono"
            fontSizePx = 14f
            lineHeightPx = 20f
            tabSize = this@IdeCodeEditor.document.tabSize
        }
        style.height = CssLength.PERCENT_100
    }

    val gutterColumn: CodeGutterColumn = CodeGutterColumn(
        theme = theme,
        lineHeightPx = 20f,
        gutterWidthPx = 56f
    )

    val minimap: CodeMinimap = CodeMinimap(
        document = document,
        tokenizer = tokenizer,
        theme = theme,
        width = 96,
        height = height,
        deferInitialRender = true
    )

    val diagnosticHoverPopover: CodeDiagnosticHoverPopover = CodeDiagnosticHoverPopover(theme = theme)
    val completionPopover: CodeCompletionPopover = CodeCompletionPopover(theme = theme)
    val hoverPopover: CodeHoverPopover = CodeHoverPopover(theme = theme)
    val signatureHelpPopover: CodeSignatureHelpPopover = CodeSignatureHelpPopover(theme = theme)
    val quickFixMenu: CodeQuickFixMenu = CodeQuickFixMenu(theme = theme)
    val findReplaceBar: CodeFindReplaceBar = CodeFindReplaceBar(theme = theme)

    private val viewportRow: StyledContainer = StyledContainer(
        classPrefix = "ide-code-viewport-row",
        tagName = "genericui:ide-code-viewport-row"
    ).apply {
        addClass("ide-code-viewport-row", "d-flex", "flex-row")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.ROW
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.ROW
        style.width = CssLength.PERCENT_100
        style.height = CssLength.PERCENT_100
        style.backgroundColor = theme.background
    }

    var theme: CodeEditorTheme = theme
        set(value) {
            if (field == value) return
            field = value
            syntaxDecorator.theme = value
            gutterColumn.theme = value
            diagnosticHoverPopover.theme = value
            completionPopover.theme = value
            hoverPopover.theme = value
            signatureHelpPopover.theme = value
            quickFixMenu.theme = value
            findReplaceBar.theme = value
            viewportRow.style.backgroundColor = value.background
            if (batchDepth > 0) {
                pendingDecorRefresh = true
            } else {
                minimap.theme = value
                wysiwygEditor.refreshDecorations()
                refreshGutter()
            }
        }

    var languageDescriptor: CodeLanguageDescriptor
        get() = tokenizer.languageDescriptor
        set(value) {
            if (tokenizer.languageDescriptor == value) return
            tokenizer.languageDescriptor = value
            rebuildSyntaxAndFolding()
        }

    var language: CodeLanguage
        get() = tokenizer.language
        set(value) {
            if (tokenizer.language == value) return
            tokenizer.language = value
            rebuildSyntaxAndFolding()
        }

    var readOnly: Boolean = false
        set(value) {
            field = value
            wysiwygEditor.mode = if (value) {
                WysiwygEditMode.READ_ONLY
            } else {
                WysiwygEditMode.PROGRAMMATIC_STYLED
            }
        }

    var fontFamily: String = "JetBrains Mono"
        set(value) {
            field = value
            wysiwygEditor.fontFamily = value
        }

    var fontSizePx: Float = 14f
        set(value) {
            field = value.coerceAtLeast(6f)
            wysiwygEditor.fontSizePx = field
        }

    var lineHeightPx: Float = 20f
        set(value) {
            field = value.coerceAtLeast(10f)
            wysiwygEditor.lineHeightPx = field
            gutterColumn.lineHeightPx = field
            refreshGutter()
        }

    var charWidthPx: Float = 8.4f

    var gutterWidthPx: Float = 56f
        set(value) {
            field = value.coerceAtLeast(24f)
            gutterColumn.gutterWidthPx = field
        }

    var showGutter: Boolean = true
        set(value) {
            field = value
            gutterColumn.isVisible = value
        }

    var showMinimap: Boolean = true
        set(value) {
            field = value
            minimap.isVisible = value
        }

    override val focusDelegateChild: AbstractComponent
        get() = wysiwygEditor

    init {
        CodeEditorExtension.ensureStyleSheetRegistered()
        addClass("ide-code-editor")
        style.width = CssLength.px(width)
        style.height = CssLength.px(height)

        minimap.visibleLineCount = (height / lineHeightPx).toInt().coerceAtLeast(1)
        minimap.onScrollToLineRequested = { targetLine ->
            scrollToLine(targetLine)
        }

        gutterColumn.onToggleBreakpoint = { docLine ->
            toggleBreakpoint(docLine)
        }
        gutterColumn.onToggleFold = { docLine ->
            toggleFold(docLine)
        }
        gutterColumn.onLineSelected = { docLine ->
            setCursorPosition(CursorPosition(docLine, 0), clearSelection = true)
            wysiwygEditor.requestFocus()
        }
        gutterColumn.onDiagnosticHover = { _, diagnostic ->
            updateHoveredDiagnostic(diagnostic)
        }

        completionPopover.onItemSelected = { idx, _ ->
            selectedCompletionIndex = idx
            acceptSelectedCompletion()
        }

        wireWysiwygListeners()
        wireFindReplaceBar()

        viewportRow.addChild(gutterColumn)
        wysiwygEditor.style.setFlex(1f, 1f, CssLength.percent(0))
        wysiwygEditor.addClass("flex-grow-1")
        viewportRow.addChild(wysiwygEditor)
        viewportRow.addChild(minimap)
        addCompositeChild(findReplaceBar)
        addCompositeChild(viewportRow)

        rebuildSyntaxAndFolding()
    }

    /**
     * Batches language, buffer, theme, or diagnostic mutations into a single syntax/UI rebuild.
     */
    fun batchUpdate(block: () -> Unit) {
        batchDepth++
        try {
            wysiwygEditor.batchUpdate {
                block()
            }
        } finally {
            batchDepth--
            if (batchDepth == 0) {
                if (pendingRebuildSyntax) {
                    pendingRebuildSyntax = false
                    pendingDecorRefresh = false
                    minimap.theme = theme
                    minimap.diagnostics = diagnosticsList
                    rebuildSyntaxAndFolding()
                } else if (pendingDecorRefresh) {
                    pendingDecorRefresh = false
                    minimap.theme = theme
                    val prevDiag = minimap.diagnostics
                    minimap.diagnostics = diagnosticsList
                    if (prevDiag == diagnosticsList) {
                        minimap.refreshMinimap()
                    }
                    wysiwygEditor.refreshDecorations()
                    refreshGutter()
                }
            }
        }
    }

    fun getText(): String = document.getText()

    fun setText(text: String) {
        document.setText(text)
        activeCompletions = emptyList()
        completionPopover.dismiss()
        diagnosticHoverPopover.dismiss()
        rebuildSyntaxAndFolding()
        onTextChangedListener?.invoke(document.getText())
    }

    fun setDiagnostics(diagnostics: List<CodeDiagnostic>) {
        if (diagnosticsList == diagnostics) return
        diagnosticsList = diagnostics
        if (hoveredDiagnostic != null && diagnostics.none { it == hoveredDiagnostic }) {
            updateHoveredDiagnostic(null)
        }
        if (batchDepth > 0) {
            pendingDecorRefresh = true
        } else {
            minimap.diagnostics = diagnostics
            wysiwygEditor.refreshDecorations()
            refreshGutter()
        }
    }

    fun getDiagnostics(): List<CodeDiagnostic> = diagnosticsList

    fun setSemanticTokenSpans(spans: List<List<SyntaxToken>>?) {
        semanticTokenSpans = spans
        if (spans != null) {
            cachedTokens = spans
        } else {
            cachedTokens = tokenizer.tokenizeDocument(document.getLines())
        }
        if (batchDepth > 0) {
            pendingDecorRefresh = true
        } else {
            wysiwygEditor.refreshDecorations()
            minimap.refreshMinimap(pretokenized = cachedTokens)
        }
    }

    fun setExternalFoldingRanges(ranges: List<CodeFoldingRegion>?) {
        hasExternalFoldingOverride = ranges != null
        document.setExternalFoldingRanges(ranges)
        refreshDetectedFoldingRegions()
        syncBlocksToWysiwyg()
        refreshGutter()
    }

    /**
     * Applies `knode:extensions:codeanalysis` [SemanticToken] highlights over the current document.
     */
    fun applySemanticTokens(tokens: List<SemanticToken>) {
        if (tokens.isEmpty()) {
            setSemanticTokenSpans(null)
            return
        }
        val spans = AstTokenMapper.convertSemanticTokens(tokens, document.getLines())
        setSemanticTokenSpans(spans)
    }

    /**
     * Applies `knode:extensions:codeanalysis` [LintDiagnostic] entries to gutter markers and squiggles.
     */
    fun applyLintDiagnostics(lints: List<LintDiagnostic>) {
        setDiagnostics(AstTokenMapper.convertLintDiagnostics(lints, document.getText()))
    }

    /**
     * Applies `knode:extensions:ast` [AstDiagnostic] entries to gutter markers and squiggles.
     */
    fun applyAstDiagnostics(diagnostics: List<AstDiagnostic>) {
        setDiagnostics(AstTokenMapper.convertAstDiagnostics(diagnostics, document.getText()))
    }

    /**
     * Applies `knode:extensions:ast` [AstFoldingRange] entries (1-based) to the editor gutter.
     */
    fun applyAstFoldingRanges(ranges: List<AstFoldingRange>) {
        setExternalFoldingRanges(AstTokenMapper.convertAstFoldingRanges(ranges, document.lineCount))
    }

    /**
     * Handles a `Ctrl+Click` / `Cmd+Click` go-to-definition gesture at [position].
     */
    fun handleCtrlClickAt(position: CursorPosition): Boolean {
        val hook = onCtrlClickDefinition ?: onGoToDefinition ?: return false
        setCursorPosition(position, clearSelection = true)
        hook.invoke(document.primaryCursor)
        return true
    }

    /**
     * Attaches a `knode:extensions:codeanalysis` [CodeAnalysisService] to this editor and returns
     * the active [CodeAnalysisBridge]. Detaches any previously attached bridge.
     */
    fun attachAnalysisService(
        service: CodeAnalysisService,
        uri: String = documentUri
    ): CodeAnalysisBridge {
        activeAnalysisBridge?.detach()
        val bridge = CodeAnalysisBridge(this, uri, service)
        activeAnalysisBridge = bridge
        logger.debug("Attached CodeAnalysisService for", uri)
        return bridge
    }

    fun setOnTextChanged(listener: ((String) -> Unit)?) {
        onTextChangedListener = listener
    }

    fun setOnCursorChanged(listener: ((CursorPosition) -> Unit)?) {
        onCursorChangedListener = listener
    }

    fun setCursorPosition(position: CursorPosition, clearSelection: Boolean = true) {
        document.setCursorPosition(position, clearSelection = clearSelection)
        syncCursorToWysiwyg()
        refreshGutter()
        onCursorChangedListener?.invoke(document.primaryCursor)
    }

    fun scrollToLine(lineIndex: Int) {
        val clampedDoc = lineIndex.coerceIn(0, (document.lineCount - 1).coerceAtLeast(0))
        firstVisibleLine = clampedDoc
        minimap.firstVisibleLine = clampedDoc
        val blockIdx = docLineToVisibleBlock(clampedDoc)
        wysiwygEditor.scrollToBlock(blockIdx)
        refreshGutter()
    }

    fun find(query: String, ignoreCase: Boolean = false): List<TextRange> {
        searchHighlights = document.findAll(query, ignoreCase)
        searchHighlights.firstOrNull()?.let { firstMatch ->
            setCursorPosition(firstMatch.normalizedStart, clearSelection = true)
            scrollToLine((firstMatch.normalizedStart.line - 3).coerceAtLeast(0))
        }
        wysiwygEditor.refreshDecorations()
        return searchHighlights
    }

    fun replaceNext(query: String, replacement: String, ignoreCase: Boolean = false): Boolean {
        if (readOnly) return false
        val replaced = document.replaceNext(query, replacement, ignoreCase)
        if (replaced) {
            searchHighlights = document.findAll(query, ignoreCase)
            rebuildSyntaxAndFolding()
            onTextChangedListener?.invoke(document.getText())
        }
        return replaced
    }

    fun replaceAll(query: String, replacement: String, ignoreCase: Boolean = false): Int {
        if (readOnly) return 0
        val count = document.replaceAll(query, replacement, ignoreCase)
        if (count > 0) {
            searchHighlights = emptyList()
            rebuildSyntaxAndFolding()
            onTextChangedListener?.invoke(document.getText())
        }
        return count
    }

    fun triggerAutocomplete() {
        val provider = completionProvider ?: defaultCompletionProvider()
        val prefix = document.extractWordPrefixAt(document.primaryCursor)
        activeCompletions = provider.computeCompletions(document, document.primaryCursor, prefix)
        selectedCompletionIndex = 0
        if (activeCompletions.isNotEmpty()) {
            completionPopover.showCompletions(
                completions = activeCompletions,
                selected = selectedCompletionIndex,
                anchor = wysiwygEditor
            )
        } else {
            completionPopover.dismiss()
        }
    }

    fun acceptSelectedCompletion(): Boolean {
        val item = activeCompletions.getOrNull(selectedCompletionIndex) ?: return false
        val prefix = document.extractWordPrefixAt(document.primaryCursor)
        repeat(prefix.length) {
            document.deleteBackward()
        }
        document.insertTextAtCursor(item.insertText)
        activeCompletions = emptyList()
        selectedCompletionIndex = 0
        completionPopover.dismiss()
        rebuildSyntaxAndFolding()
        onTextChangedListener?.invoke(document.getText())
        onCursorChangedListener?.invoke(document.primaryCursor)
        return true
    }

    fun getFoldingRegions(): List<CodeFoldingRegion> = foldingRegions.toList()

    fun toggleFold(startLine: Int): Boolean {
        val fold = foldingRegions.firstOrNull { it.startLine == startLine } ?: return false
        fold.isCollapsed = !fold.isCollapsed
        syncBlocksToWysiwyg()
        refreshGutter()
        return true
    }

    fun toggleBreakpoint(lineIndex: Int): Boolean {
        val clamped = lineIndex.coerceIn(0, (document.lineCount - 1).coerceAtLeast(0))
        val added = if (breakpoints.add(clamped)) true else {
            breakpoints.remove(clamped)
            false
        }
        refreshGutter()
        return added
    }

    fun getActiveCompletions(): List<CompletionItem> = activeCompletions

    fun getSelectedCompletionIndex(): Int = selectedCompletionIndex

    fun getHoveredDiagnostic(): CodeDiagnostic? = hoveredDiagnostic

    fun dismissPopovers() {
        activeCompletions = emptyList()
        selectedCompletionIndex = 0
        completionPopover.dismiss()
        hoverPopover.dismiss()
        signatureHelpPopover.dismiss()
        quickFixMenu.dismiss()
        updateHoveredDiagnostic(null)
    }

    fun triggerSignatureHelp() {
        val provider = signatureHelpProvider ?: return
        val signatures = provider.provideSignatureHelp(document, document.primaryCursor)
        if (signatures.isNotEmpty()) {
            signatureHelpPopover.showSignatures(signatures, anchor = wysiwygEditor)
        } else {
            signatureHelpPopover.dismiss()
        }
    }

    fun triggerQuickFixes() {
        val handler = codeActionHandler ?: return
        val actions = handler.getActions(document, document.primaryCursor, diagnosticsList)
        if (actions.isNotEmpty()) {
            quickFixMenu.showActions(actions, anchor = wysiwygEditor)
        } else {
            quickFixMenu.dismiss()
        }
    }

    private fun wireFindReplaceBar() {
        findReplaceBar.onQueryChanged = { query, matchCase, _ ->
            val matches = find(query, ignoreCase = !matchCase)
            currentSearchMatchIndex = 0
            findReplaceBar.updateMatchCount(currentSearchMatchIndex, matches.size)
        }
        findReplaceBar.onFindNext = {
            if (searchHighlights.isNotEmpty()) {
                currentSearchMatchIndex = (currentSearchMatchIndex + 1) % searchHighlights.size
                val target = searchHighlights[currentSearchMatchIndex]
                setCursorPosition(target.normalizedStart, clearSelection = true)
                scrollToLine((target.normalizedStart.line - 3).coerceAtLeast(0))
                findReplaceBar.updateMatchCount(currentSearchMatchIndex, searchHighlights.size)
            }
        }
        findReplaceBar.onFindPrev = {
            if (searchHighlights.isNotEmpty()) {
                currentSearchMatchIndex = (currentSearchMatchIndex - 1 + searchHighlights.size) % searchHighlights.size
                val target = searchHighlights[currentSearchMatchIndex]
                setCursorPosition(target.normalizedStart, clearSelection = true)
                scrollToLine((target.normalizedStart.line - 3).coerceAtLeast(0))
                findReplaceBar.updateMatchCount(currentSearchMatchIndex, searchHighlights.size)
            }
        }
        findReplaceBar.onReplace = { query, replacement, matchCase, _ ->
            replaceNext(query, replacement, ignoreCase = !matchCase)
            findReplaceBar.updateMatchCount(currentSearchMatchIndex, searchHighlights.size)
        }
        findReplaceBar.onReplaceAll = { query, replacement, matchCase, _ ->
            replaceAll(query, replacement, ignoreCase = !matchCase)
            currentSearchMatchIndex = 0
            findReplaceBar.updateMatchCount(0, 0)
        }
        findReplaceBar.onClosed = {
            searchHighlights = emptyList()
            currentSearchMatchIndex = 0
            wysiwygEditor.refreshDecorations()
        }
    }

    private fun wireWysiwygListeners() {
        wysiwygEditor.onTextChanged = { _ ->
            if (!suppressSyncFromWysiwyg) {
                syncFromWysiwygToBuffer()
            }
        }

        wysiwygEditor.onSelectionChanged = { sel ->
            if (!suppressSyncFromWysiwyg) {
                syncSelectionFromWysiwyg(sel)
            }
        }

        wysiwygEditor.onScrollChanged = { firstVisibleBlock, _ ->
            val docLine = visibleBlockToDocLine(firstVisibleBlock)
            firstVisibleLine = docLine
            minimap.firstVisibleLine = docLine
            refreshGutter()
        }

        wysiwygEditor.onLineHover = { blockIndex, offset, _ ->
            val docLine = visibleBlockToDocLine(blockIndex)
            val pos = CursorPosition(docLine, offset)
            val diag = diagnosticsList.firstOrNull { it.range.contains(pos) }
                ?: diagnosticsList.firstOrNull {
                    docLine in it.range.normalizedStart.line..it.range.normalizedEnd.line
                }
            updateHoveredDiagnostic(diag)
            val hoverContent = hoverProvider?.provideHover(document, pos)
            if (!hoverContent.isNullOrBlank()) {
                hoverPopover.showHover(hoverContent, anchor = wysiwygEditor)
            } else {
                hoverPopover.dismiss()
            }
        }

        wysiwygEditor.onKeyInterceptor = { event ->
            handleEditorKey(event)
        }
    }

    private fun handleEditorKey(event: KeyEvent): Boolean {
        if (activeCompletions.isNotEmpty()) {
            when (event.key) {
                "ArrowDown" -> {
                    selectedCompletionIndex = (selectedCompletionIndex + 1) % activeCompletions.size
                    completionPopover.updateSelection(selectedCompletionIndex)
                    return true
                }
                "ArrowUp" -> {
                    selectedCompletionIndex = (selectedCompletionIndex - 1 + activeCompletions.size) % activeCompletions.size
                    completionPopover.updateSelection(selectedCompletionIndex)
                    return true
                }
                "Enter", "Tab" -> {
                    if (acceptSelectedCompletion()) return true
                }
                "Escape" -> {
                    activeCompletions = emptyList()
                    completionPopover.dismiss()
                    return true
                }
            }
        }

        if (event.isCommandOrCtrl && event.key == " ") {
            triggerAutocomplete()
            return true
        }

        if (event.isCommandOrCtrl && event.key.equals("f", ignoreCase = true)) {
            findReplaceBar.showBar(withReplace = false)
            return true
        }

        if (event.isCommandOrCtrl && event.key.equals("h", ignoreCase = true)) {
            findReplaceBar.showBar(withReplace = true)
            return true
        }

        if (event.key == "F12") {
            onGoToDefinition?.invoke(document.primaryCursor)
            return true
        }

        if (event.key == "F2") {
            onRenameRequested?.invoke(document.primaryCursor)
            return true
        }

        if (event.shiftKey && event.altKey && event.key.equals("f", ignoreCase = true)) {
            onFormatDocumentRequested?.invoke()
            return true
        }

        if (event.isCommandOrCtrl && event.key == ".") {
            triggerQuickFixes()
            return true
        }

        if (readOnly) return false

        if (event.key == "Enter") {
            val cur = document.primaryCursor
            val line = document.getLine(cur.line)
            val col = cur.column.coerceIn(0, line.length)
            val before = line.substring(0, col)
            val leadingSpaces = before.takeWhile { it == ' ' || it == '\t' }
            val extraIndent = if (before.trimEnd().endsWith("{") || before.trimEnd().endsWith(":")) {
                " ".repeat(document.tabSize)
            } else {
                ""
            }
            wysiwygEditor.commandController.insertText("\n" + leadingSpaces + extraIndent)
            return true
        }

        if (document.autoCloseBrackets && event.key.length == 1 && !event.isCommandOrCtrl && !event.altKey) {
            val ch = event.key[0]
            val closing = matchingClosingBracket(ch)
            if (closing != null) {
                val curPos = wysiwygEditor.caretPosition
                wysiwygEditor.commandController.insertText("$ch$closing", coalesceKey = "bracket")
                wysiwygEditor.setCaretPosition(
                    WysiwygDocPosition(curPos.blockIndex, curPos.offset + 1),
                    clearSelection = true
                )
                return true
            }
        }

        return false
    }

    private fun syncFromWysiwygToBuffer() {
        val rawBlocks = wysiwygEditor.document.getBlocks()
        val cleanedLines = rawBlocks.map { block ->
            val raw = block.toPlainText()
            val markerIdx = raw.indexOf('\uFFFC')
            if (markerIdx >= 0) raw.substring(0, markerIdx) else raw
        }

        val hasCollapsedFolds = foldingRegions.any { it.isCollapsed }
        if (!hasCollapsedFolds || cleanedLines.size != visibleDocLines.size) {
            for (region in foldingRegions) {
                region.isCollapsed = false
            }
            document.setText(cleanedLines.joinToString("\n"), recordUndo = true)
        } else {
            val mergedLines = document.getLines().toMutableList()
            for ((blockIdx, docLine) in visibleDocLines.withIndex()) {
                if (docLine in mergedLines.indices) {
                    mergedLines[docLine] = cleanedLines[blockIdx]
                }
            }
            document.setText(mergedLines.joinToString("\n"), recordUndo = true)
        }

        syncSelectionFromWysiwygInternal(wysiwygEditor.selection)

        val lines = document.getLines()
        cachedTokens = semanticTokenSpans ?: tokenizer.tokenizeDocument(lines)
        refreshDetectedFoldingRegions()
        if (!hasCollapsedFolds) {
            visibleDocLines = lines.indices.toList()
        }

        suppressSyncToWysiwyg = true
        try {
            wysiwygEditor.refreshDecorations()
            refreshGutter()
            minimap.refreshMinimap(pretokenized = cachedTokens)
        } finally {
            suppressSyncToWysiwyg = false
        }

        onTextChangedListener?.invoke(document.getText())
    }

    private fun syncSelectionFromWysiwyg(sel: WysiwygSelection) {
        syncSelectionFromWysiwygInternal(sel)
        wysiwygEditor.refreshDecorations()
        refreshGutter()
        onCursorChangedListener?.invoke(document.primaryCursor)
    }

    private fun syncSelectionFromWysiwygInternal(sel: WysiwygSelection) {
        val focusDocLine = visibleBlockToDocLine(sel.focus.blockIndex)
        val focusCol = sel.focus.offset.coerceIn(0, document.getLine(focusDocLine).length)
        val focusPos = CursorPosition(focusDocLine, focusCol)
        if (sel.isCollapsed) {
            document.setCursorPosition(focusPos, clearSelection = true)
        } else {
            val anchorDocLine = visibleBlockToDocLine(sel.anchor.blockIndex)
            val anchorCol = sel.anchor.offset.coerceIn(0, document.getLine(anchorDocLine).length)
            document.setCursorPosition(focusPos, clearSelection = false)
            document.selectionRange = TextRange(CursorPosition(anchorDocLine, anchorCol), focusPos)
        }
    }

    private fun rebuildSyntaxAndFolding() {
        if (batchDepth > 0) {
            pendingRebuildSyntax = true
            return
        }
        val lines = document.getLines()
        cachedTokens = semanticTokenSpans ?: tokenizer.tokenizeDocument(lines)
        refreshDetectedFoldingRegions()
        syncBlocksToWysiwyg()
        refreshGutter()
        minimap.refreshMinimap(pretokenized = cachedTokens)
    }

    private fun refreshDetectedFoldingRegions() {
        val detected = if (!hasExternalFoldingOverride) {
            val plugin = tokenizer.activeAstPlugin()
            if (plugin != null) {
                val doc = SourceDocument(documentUri, document.getText())
                val parseResult = plugin.parse(doc)
                val astRegions = AstTokenMapper.convertAstFoldingRanges(
                    parseResult.structuralInfo.foldingRanges,
                    document.lineCount
                )
                if (astRegions.isNotEmpty()) astRegions else document.detectFoldingRegions()
            } else {
                document.detectFoldingRegions()
            }
        } else {
            document.detectFoldingRegions()
        }
        val previouslyCollapsed = foldingRegions.filter { it.isCollapsed }.map { it.startLine }.toSet()
        foldingRegions.clear()
        for (region in detected) {
            region.isCollapsed = region.startLine in previouslyCollapsed
            foldingRegions.add(region)
        }
    }

    private fun syncBlocksToWysiwyg() {
        if (suppressSyncToWysiwyg) return

        val lineCount = document.lineCount
        val visible = ArrayList<Int>(lineCount)
        for (lineIdx in 0 until lineCount) {
            if (foldingRegions.none { it.containsHiddenLine(lineIdx) }) {
                visible.add(lineIdx)
            }
        }
        visibleDocLines = if (visible.isEmpty()) listOf(0) else visible

        val collapsedByStart = foldingRegions.filter { it.isCollapsed }.associateBy { it.startLine }
        val blocks = ArrayList<WysiwygBlock>(visibleDocLines.size)
        for (docLine in visibleDocLines) {
            val lineText = document.getLine(docLine)
            val fold = collapsedByStart[docLine]
            val runs = buildList<WysiwygInlineNode> {
                if (lineText.isNotEmpty()) {
                    add(WysiwygTextRun(lineText))
                }
                if (fold != null) {
                    val chip = StyledButton(
                        text = fold.placeholder,
                        type = BootstrapType.NONE,
                        size = BootstrapSize.SM,
                        styledClassPrefix = "code-fold-chip"
                    ).apply {
                        addClass("code-fold-chip")
                        tooltipText = "Expand ${fold.endLine - fold.startLine} hidden lines"
                        style.color = theme.gutterText
                        style.backgroundColor = theme.activeLineBackground
                        setOnClick {
                            toggleFold(docLine)
                        }
                    }
                    add(
                        WysiwygInlineComponent(
                            slotKey = "fold-$docLine",
                            component = chip,
                            plainTextFallback = "\uFFFC"
                        )
                    )
                }
            }
            blocks.add(WysiwygParagraphBlock(id = "code-line-$docLine", runs = runs))
        }

        val mappedSelection = mapBufferSelectionToWysiwyg()
        suppressSyncFromWysiwyg = true
        try {
            wysiwygEditor.document.applyTransaction(
                WysiwygTransaction.ReplaceBlocks(blocks = blocks, selection = mappedSelection),
                recordUndo = false
            )
        } finally {
            suppressSyncFromWysiwyg = false
        }
    }

    private fun syncCursorToWysiwyg() {
        suppressSyncFromWysiwyg = true
        try {
            val prevSelection = wysiwygEditor.selection
            val nextSelection = mapBufferSelectionToWysiwyg()
            wysiwygEditor.setSelectionRange(nextSelection)
            if (wysiwygEditor.selection == prevSelection) {
                wysiwygEditor.refreshDecorations()
            }
        } finally {
            suppressSyncFromWysiwyg = false
        }
    }

    private fun mapBufferSelectionToWysiwyg(): WysiwygSelection {
        val focusBlock = docLineToVisibleBlock(document.primaryCursor.line)
        val focusLen = document.getLine(visibleBlockToDocLine(focusBlock)).length
        val focusPos = WysiwygDocPosition(focusBlock, document.primaryCursor.column.coerceIn(0, focusLen))
        val selRange = document.selectionRange
        if (selRange == null || selRange.isEmpty) {
            return WysiwygSelection.collapsed(focusPos)
        }
        val anchorBlock = docLineToVisibleBlock(selRange.start.line)
        val anchorLen = document.getLine(visibleBlockToDocLine(anchorBlock)).length
        val anchorPos = WysiwygDocPosition(anchorBlock, selRange.start.column.coerceIn(0, anchorLen))
        return WysiwygSelection(anchor = anchorPos, focus = focusPos)
    }

    private fun visibleBlockToDocLine(blockIndex: Int): Int {
        if (visibleDocLines.isEmpty()) return blockIndex.coerceIn(0, (document.lineCount - 1).coerceAtLeast(0))
        return visibleDocLines[blockIndex.coerceIn(0, visibleDocLines.lastIndex)]
    }

    private fun docLineToVisibleBlock(docLine: Int): Int {
        if (visibleDocLines.isEmpty()) return 0
        val exact = visibleDocLines.indexOf(docLine)
        if (exact >= 0) return exact
        val preceding = visibleDocLines.indexOfLast { it <= docLine }
        return if (preceding >= 0) preceding else 0
    }

    private fun refreshGutter() {
        val visibleStartIdx = docLineToVisibleBlock(firstVisibleLine)
        val maxVisibleRows = (minimap.visibleLineCount + 8).coerceAtLeast(32)
        gutterColumn.updateGutter(
            visibleDocLines = visibleDocLines,
            activeLine = document.primaryCursor.line,
            breakpoints = breakpoints,
            foldingRegions = foldingRegions,
            diagnostics = diagnosticsList,
            firstVisibleIndex = visibleStartIdx,
            maxVisibleRows = maxVisibleRows
        )
    }

    private fun updateHoveredDiagnostic(diagnostic: CodeDiagnostic?) {
        if (hoveredDiagnostic == diagnostic) return
        hoveredDiagnostic = diagnostic
        if (diagnostic != null) {
            diagnosticHoverPopover.showDiagnostic(diagnostic, anchor = wysiwygEditor)
        } else {
            diagnosticHoverPopover.dismiss()
        }
    }

    private fun matchingClosingBracket(ch: Char): Char? = when (ch) {
        '(' -> ')'
        '[' -> ']'
        '{' -> '}'
        '"' -> '"'
        '\'' -> '\''
        else -> null
    }

    private fun defaultCompletionProvider(): CodeCompletionProvider =
        CodeCompletionProvider { _, _, prefix ->
            val keywords = languageDescriptor.keywords
            keywords
                .filter { prefix.isEmpty() || it.startsWith(prefix, ignoreCase = true) }
                .sorted()
                .map { kw -> CompletionItem(label = kw, kind = CompletionItemKind.KEYWORD) }
        }
}

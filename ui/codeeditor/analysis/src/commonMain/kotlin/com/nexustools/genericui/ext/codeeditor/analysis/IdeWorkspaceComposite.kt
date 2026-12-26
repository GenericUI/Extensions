package com.nexustools.genericui.ext.codeeditor.analysis

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.ext.codeeditor.CodeEditorTheme
import com.nexustools.genericui.ext.codeeditor.CodeLanguage
import com.nexustools.genericui.ext.codeeditor.CursorPosition
import com.nexustools.genericui.ext.codeeditor.IdeCodeEditor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.codeanalysis.LintSeverity
import com.nexustools.knode.nulllogger.NullLogger

/**
 * Reusable dock-or-tab IDE workspace [Composite] combining:
 * - Toolbar (sidebar toggle, find bar toggle, analyze action, drawer toggle)
 * - Collapsible sidebar (Files list + Symbol Outline)
 * - Tabbed editor area hosting [IdeCodeEditor] and a find/replace bar
 * - Collapsible Problems / Output drawer
 * - Status bar (active file, language, cursor position, error/warning counts)
 */
open class IdeWorkspaceComposite(
    val controller: IdeWorkspaceController = IdeWorkspaceController(),
    initialTheme: CodeEditorTheme = CodeEditorTheme.DARK_IDE,
    width: Int = 1280,
    height: Int = 800
) : Composite(
    classPrefix = "ide-workspace",
    tagName = "genericui:ide-workspace"
) {
    private val logger = NullLogger("codeeditor", "ide-workspace")
    private var darkMode: Boolean = initialTheme == CodeEditorTheme.DARK_IDE
    private var outputLines = mutableListOf<String>()

    var sidebarVisible: Boolean = true
        set(value) {
            field = value
            sidebar.isVisible = value
        }

    var drawerVisible: Boolean = true
        set(value) {
            field = value
            drawer.isVisible = value
        }

    var findBarVisible: Boolean = false
        set(value) {
            field = value
            findReplaceBar.isVisible = value
        }

    val editor: IdeCodeEditor = IdeCodeEditor(
        initialText = "",
        language = CodeLanguage.KOTLIN,
        theme = initialTheme,
        width = (width - 260).coerceAtLeast(320),
        height = (height - 220).coerceAtLeast(200)
    ).apply {
        addClass("ide-workspace-editor")
    }

    val toolbar: StyledContainer = rowContainer("ide-workspace-toolbar")
    val sidebar: StyledContainer = columnContainer("ide-workspace-sidebar")
    val fileListContainer: StyledContainer = columnContainer("ide-workspace-file-list")
    val symbolOutlineContainer: StyledContainer = columnContainer("ide-workspace-symbol-outline")
    val tabBar: StyledContainer = rowContainer("ide-workspace-tab-bar")
    val findReplaceBar: StyledContainer = rowContainer("ide-workspace-find-bar")
    val findInput: TextField = TextField().apply {
        placeholder = "Find..."
        addClass("ide-workspace-find-input")
    }
    val replaceInput: TextField = TextField().apply {
        placeholder = "Replace..."
        addClass("ide-workspace-replace-input")
    }
    val drawer: StyledContainer = columnContainer("ide-workspace-drawer")
    val drawerContent: StyledContainer = columnContainer("ide-workspace-drawer-content")
    val statusBar: StyledContainer = rowContainer("ide-workspace-status-bar")

    private val toggleSidebarButton = StyledButton("Files").apply {
        addClass("ide-workspace-toolbar-btn")
        setOnClick { sidebarVisible = !sidebarVisible }
    }
    private val toggleFindButton = StyledButton("Find").apply {
        addClass("ide-workspace-toolbar-btn")
        setOnClick { findBarVisible = !findBarVisible }
    }
    private val analyzeButton = StyledButton("Analyze").apply {
        addClass("ide-workspace-toolbar-btn")
        setOnClick { analyzeActiveFile() }
    }
    private val toggleDrawerButton = StyledButton("Problems").apply {
        addClass("ide-workspace-toolbar-btn")
        setOnClick { drawerVisible = !drawerVisible }
    }
    private val themeToggleButton = StyledButton(if (darkMode) "Light" else "Dark").apply {
        addClass("ide-workspace-toolbar-btn")
        setOnClick { setTheme(if (darkMode) CodeEditorTheme.LIGHT_IDE else CodeEditorTheme.DARK_IDE) }
    }

    private val statusFileLabel = Text("No file").apply { addClass("ide-workspace-status-item") }
    private val statusLanguageLabel = Text("plain_text").apply { addClass("ide-workspace-status-item") }
    private val statusCursorLabel = Text("Ln 1, Col 1").apply { addClass("ide-workspace-status-item") }
    private val statusDiagnosticsLabel = Text("0 Errors, 0 Warnings").apply { addClass("ide-workspace-status-item") }

    private val mainRow: StyledContainer = rowContainer("ide-workspace-main-row")
    private val editorColumn: StyledContainer = columnContainer("ide-workspace-editor-column")

    private var activeBridge: CodeAnalysisEditorBridge? = null
    private var showingOutputTab: Boolean = false

    init {
        addClass("ide-workspace")
        addClass(if (darkMode) "ide-workspace-dark" else "ide-workspace-light")
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.COLUMN
        style.width = CssLength.px(width)
        style.height = CssLength.px(height)

        toolbar.addChild(toggleSidebarButton)
        toolbar.addChild(toggleFindButton)
        toolbar.addChild(analyzeButton)
        toolbar.addChild(toggleDrawerButton)
        toolbar.addChild(themeToggleButton)

        val filesHeader = Text("FILES").apply { addClass("ide-workspace-section-header") }
        val symbolsHeader = Text("OUTLINE").apply { addClass("ide-workspace-section-header") }
        sidebar.addChild(filesHeader)
        sidebar.addChild(fileListContainer)
        sidebar.addChild(symbolsHeader)
        sidebar.addChild(symbolOutlineContainer)

        val closeFindButton = StyledButton("Close").apply {
            addClass("ide-workspace-find-btn")
            setOnClick { findBarVisible = false }
        }
        findReplaceBar.addChild(findInput)
        findReplaceBar.addChild(replaceInput)
        findReplaceBar.addChild(closeFindButton)
        findReplaceBar.isVisible = findBarVisible

        editorColumn.addChild(tabBar)
        editorColumn.addChild(findReplaceBar)
        editorColumn.addChild(editor)

        mainRow.addChild(sidebar)
        mainRow.addChild(editorColumn)

        val drawerTabs = rowContainer("ide-workspace-drawer-tabs")
        drawerTabs.addChild(StyledButton("Problems").apply {
            addClass("ide-workspace-drawer-tab")
            setOnClick {
                showingOutputTab = false
                renderDrawer()
            }
        })
        drawerTabs.addChild(StyledButton("Output").apply {
            addClass("ide-workspace-drawer-tab")
            setOnClick {
                showingOutputTab = true
                renderDrawer()
            }
        })
        drawer.addChild(drawerTabs)
        drawer.addChild(drawerContent)

        statusBar.addChild(statusFileLabel)
        statusBar.addChild(statusLanguageLabel)
        statusBar.addChild(statusCursorLabel)
        statusBar.addChild(statusDiagnosticsLabel)

        addChild(toolbar)
        addChild(mainRow)
        addChild(drawer)
        addChild(statusBar)

        editor.setOnCursorChangedListener { cursor ->
            updateCursorStatus(cursor)
        }
        editor.setOnTextChangedListener { newText ->
            val uri = controller.activeFileUri ?: return@setOnTextChangedListener
            controller.updateFileText(uri, newText)
        }

        controller.onStateChanged = {
            syncActiveEditorFromController()
            renderAll()
        }

        syncActiveEditorFromController()
        renderAll()
    }

    fun setTheme(theme: CodeEditorTheme) {
        darkMode = theme == CodeEditorTheme.DARK_IDE
        editor.theme = theme
        removeClass(if (darkMode) "ide-workspace-light" else "ide-workspace-dark")
        addClass(if (darkMode) "ide-workspace-dark" else "ide-workspace-light")
        themeToggleButton.text = if (darkMode) "Light" else "Dark"
    }

    fun appendOutput(message: String) {
        outputLines.add(message)
        logger.debug("Workspace output:", message)
        if (showingOutputTab) {
            renderDrawer()
        }
    }

    fun analyzeActiveFile() {
        val bridge = activeBridge ?: return
        val diagnostics = bridge.syncAndAnalyze()
        appendOutput("Analyzed ${bridge.documentUri}: ${diagnostics.size} diagnostic(s)")
        renderAll()
    }

    fun disposeBridge() {
        activeBridge?.detach()
        activeBridge = null
    }

    private fun syncActiveEditorFromController() {
        val activeFile = controller.activeFile()
        if (activeFile == null) {
            activeBridge?.detach()
            activeBridge = null
            statusFileLabel.text = "No file"
            statusLanguageLabel.text = CodeLanguage.PLAIN_TEXT.name.lowercase()
            return
        }
        val activeText = controller.fileText(activeFile.uri).orEmpty()
        if (activeBridge?.documentUri != activeFile.uri) {
            activeBridge?.detach()
            editor.language = activeFile.language
            if (editor.document.getText() != activeText) {
                editor.setText(activeText)
            }
            activeBridge = CodeAnalysisEditorBridge(
                editor = editor,
                documentUri = activeFile.uri,
                analysisService = controller.analysisService
            )
        } else if (editor.document.getText() != activeText) {
            editor.setText(activeText)
        }
        statusFileLabel.text = if (activeFile.isDirty) "${activeFile.displayName} *" else activeFile.displayName
        statusLanguageLabel.text = activeFile.language.name.lowercase()
    }

    private fun renderAll() {
        renderFileList()
        renderTabs()
        renderSymbolOutline()
        renderDrawer()
        updateDiagnosticsStatus()
    }

    private fun renderFileList() {
        fileListContainer.clearChildren()
        for (file in controller.files()) {
            val isActive = file.uri == controller.activeFileUri
            val label = if (file.isDirty) "${file.displayName} *" else file.displayName
            val btn = StyledButton(label).apply {
                addClass("ide-workspace-file-item")
                if (isActive) addClass("active")
                setOnClick { controller.selectFile(file.uri) }
            }
            fileListContainer.addChild(btn)
        }
    }

    private fun renderTabs() {
        tabBar.clearChildren()
        for (file in controller.files()) {
            val isActive = file.uri == controller.activeFileUri
            val label = if (file.isDirty) "${file.displayName} *" else file.displayName
            val tabBtn = StyledButton(label).apply {
                addClass("ide-workspace-tab")
                if (isActive) addClass("active")
                setOnClick { controller.selectFile(file.uri) }
            }
            tabBar.addChild(tabBtn)
        }
    }

    private fun renderSymbolOutline() {
        symbolOutlineContainer.clearChildren()
        val symbols = controller.activeSymbols()
        if (symbols.isEmpty()) {
            symbolOutlineContainer.addChild(Text("No symbols").apply {
                addClass("ide-workspace-muted")
            })
            return
        }
        for (symbol in symbols) {
            symbolOutlineContainer.addChild(Text("${symbol.symbol.kind.name.lowercase()}: ${symbol.symbol.name}").apply {
                addClass("ide-workspace-symbol-item")
            })
        }
    }

    private fun renderDrawer() {
        drawerContent.clearChildren()
        if (showingOutputTab) {
            if (outputLines.isEmpty()) {
                drawerContent.addChild(Text("No output yet").apply {
                    addClass("ide-workspace-muted")
                })
            } else {
                for (line in outputLines) {
                    drawerContent.addChild(Text(line).apply {
                        addClass("ide-workspace-output-item")
                    })
                }
            }
            return
        }
        val diagnostics = controller.activeDiagnostics()
        if (diagnostics.isEmpty()) {
            drawerContent.addChild(Text("No problems detected").apply {
                addClass("ide-workspace-muted")
            })
            return
        }
        for (diag in diagnostics) {
            drawerContent.addChild(Text("[${diag.severity.name}] ${diag.message}").apply {
                addClass("ide-workspace-problem-item")
            })
        }
    }

    private fun updateCursorStatus(cursor: CursorPosition) {
        statusCursorLabel.text = "Ln ${cursor.line + 1}, Col ${cursor.column + 1}"
    }

    private fun updateDiagnosticsStatus() {
        val diagnostics = controller.activeDiagnostics()
        val errors = diagnostics.count { it.severity == LintSeverity.ERROR }
        val warnings = diagnostics.count { it.severity == LintSeverity.WARNING }
        statusDiagnosticsLabel.text = "$errors Errors, $warnings Warnings"
    }

    private fun rowContainer(className: String): StyledContainer =
        StyledContainer(classPrefix = className, tagName = "genericui:$className").apply {
            addClass(className)
            bootstrap.display = DisplayMode.FLEX
            bootstrap.flexDirection = FlexDirection.ROW
            style.display = CssDisplay.FLEX
            style.flexDirection = FlexDirection.ROW
        }

    private fun columnContainer(className: String): StyledContainer =
        StyledContainer(classPrefix = className, tagName = "genericui:$className").apply {
            addClass(className)
            bootstrap.display = DisplayMode.FLEX
            bootstrap.flexDirection = FlexDirection.COLUMN
            style.display = CssDisplay.FLEX
            style.flexDirection = FlexDirection.COLUMN
        }
}

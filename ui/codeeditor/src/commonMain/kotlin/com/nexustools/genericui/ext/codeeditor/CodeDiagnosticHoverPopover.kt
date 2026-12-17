package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.overlay.Popover
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.ui.Placement
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength

/**
 * Pure GenericUI [Popover] displaying diagnostic severity badge, optional error code, message,
 * source line/column location, and quick-fix hints when hovering a [CodeDiagnostic].
 */
class CodeDiagnosticHoverPopover(
    var theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE
) : Popover(
    title = "Diagnostic",
    placement = Placement.BOTTOM
) {
    private val contentStack = StyledContainer(
        classPrefix = "code-diagnostic-popover-content",
        tagName = "genericui:code-diagnostic-popover-content"
    ).apply {
        addClass("code-diagnostic-popover-content", "d-flex", "flex-column")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.COLUMN
        style.gap = CssLength.px(4)
        style.padding = CssEdgeLengths.px(6, 8)
    }

    private val headerRow = HStack(gapPx = 6).apply {
        bootstrap.alignItems = AlignItems.CENTER
    }

    val severityBadge: Badge = Badge(
        text = "ERROR",
        type = BootstrapType.DANGER,
        pill = true
    ).apply {
        addClass("code-diagnostic-severity-badge")
    }

    val codeBadge: Badge = Badge(
        text = "",
        type = BootstrapType.SECONDARY,
        pill = false
    ).apply {
        addClass("code-diagnostic-code-badge")
        isVisible = false
    }

    val locationLabel: Label = Label("").apply {
        addClass("code-diagnostic-location")
    }

    val messageText: Text = Text("", paragraph = true).apply {
        addClass("code-diagnostic-message")
    }

    private val quickFixesStack = VStack(gapPx = 2).apply {
        addClass("code-diagnostic-quickfixes")
        isVisible = false
    }

    var currentDiagnostic: CodeDiagnostic? = null
        private set

    init {
        addClass("code-diagnostic-popover")
        isVisible = false
        style.maxWidth = CssLength.px(360)

        headerRow.addChild(severityBadge)
        headerRow.addChild(codeBadge)
        headerRow.addChild(locationLabel)

        contentStack.addChild(headerRow)
        contentStack.addChild(messageText)
        contentStack.addChild(quickFixesStack)
        addChild(contentStack)
    }

    fun showDiagnostic(
        diagnostic: CodeDiagnostic,
        anchor: AbstractComponent? = null,
        x: Int = 0,
        y: Int = 0
    ) {
        currentDiagnostic = diagnostic
        title = diagnostic.severity.name
        severityBadge.text = diagnostic.severity.name
        severityBadge.bootstrap.type = when (diagnostic.severity) {
            CodeDiagnosticSeverity.ERROR -> BootstrapType.DANGER
            CodeDiagnosticSeverity.WARNING -> BootstrapType.WARNING
            CodeDiagnosticSeverity.INFO -> BootstrapType.INFO
            CodeDiagnosticSeverity.HINT -> BootstrapType.SECONDARY
        }

        val code = diagnostic.code
        if (!code.isNullOrBlank()) {
            codeBadge.text = code
            codeBadge.isVisible = true
        } else {
            codeBadge.isVisible = false
        }

        val start = diagnostic.range.normalizedStart
        locationLabel.text = "Ln ${start.line + 1}, Col ${start.column + 1}"
        locationLabel.style.color = theme.gutterText

        messageText.text = diagnostic.message
        messageText.style.color = theme.caretColor
        contentStack.style.backgroundColor = theme.gutterBackground

        quickFixesStack.clearChildren()
        if (diagnostic.quickFixes.isNotEmpty()) {
            quickFixesStack.isVisible = true
            for (fix in diagnostic.quickFixes) {
                quickFixesStack.addChild(
                    Text(text = "• $fix").apply {
                        addClass("code-diagnostic-quickfix-item")
                        style.color = theme.infoSquiggle
                    }
                )
            }
        } else {
            quickFixesStack.isVisible = false
        }

        val hasNativeFactory = (anchor?.resolveActiveFactory() ?: resolveActiveFactory() ?: GenericUI.activeFactory) != null
        if (hasNativeFactory) {
            showAnchored(anchor, x, y)
        } else {
            if (parent == null && anchor != null) {
                parent = anchor
            }
            isVisible = true
        }
    }

    fun dismiss() {
        currentDiagnostic = null
        hide()
    }
}

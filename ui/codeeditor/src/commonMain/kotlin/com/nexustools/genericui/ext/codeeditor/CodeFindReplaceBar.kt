package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.typography.Label
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength

/**
 * Collapsible inline Find & Replace toolbar for [IdeCodeEditor] supporting match-case toggle,
 * regex toggle, previous/next navigation, Replace, and Replace All.
 */
class CodeFindReplaceBar(
    var theme: CodeEditorTheme = CodeEditorTheme.DARK_IDE
) : StyledContainer(
    classPrefix = "code-find-replace-bar",
    tagName = "genericui:code-find-replace-bar"
) {
    val findInput: TextField = TextField(placeholder = "Find...").apply {
        addClass("code-find-input")
        style.minWidth = CssLength.px(160)
    }

    val replaceInput: TextField = TextField(placeholder = "Replace...").apply {
        addClass("code-replace-input")
        style.minWidth = CssLength.px(160)
    }

    val matchCaseButton: StyledButton = StyledButton(
        text = "Aa",
        type = BootstrapType.SECONDARY,
        size = BootstrapSize.SM,
        styledClassPrefix = "code-find-toggle"
    ).apply {
        addClass("code-find-match-case")
        setOnClick {
            matchCase = !matchCase
            updateToggleStyles()
            onQueryChanged?.invoke(query, matchCase, useRegex)
        }
    }

    val regexButton: StyledButton = StyledButton(
        text = ".*",
        type = BootstrapType.SECONDARY,
        size = BootstrapSize.SM,
        styledClassPrefix = "code-find-toggle"
    ).apply {
        addClass("code-find-regex")
        setOnClick {
            useRegex = !useRegex
            updateToggleStyles()
            onQueryChanged?.invoke(query, matchCase, useRegex)
        }
    }

    val matchCountLabel: Label = Label("0/0").apply {
        addClass("code-find-match-count")
    }

    val prevButton: StyledButton = StyledButton(
        text = "↑",
        type = BootstrapType.SECONDARY,
        size = BootstrapSize.SM,
        styledClassPrefix = "code-find-nav"
    ).apply {
        addClass("code-find-prev")
        setOnClick { onFindPrev?.invoke() }
    }

    val nextButton: StyledButton = StyledButton(
        text = "↓",
        type = BootstrapType.SECONDARY,
        size = BootstrapSize.SM,
        styledClassPrefix = "code-find-next")
        .apply {
            addClass("code-find-next")
            setOnClick { onFindNext?.invoke() }
        }

    val replaceButton: StyledButton = StyledButton(
        text = "Replace",
        type = BootstrapType.SECONDARY,
        size = BootstrapSize.SM,
        styledClassPrefix = "code-find-action"
    ).apply {
        addClass("code-find-replace")
        setOnClick { onReplace?.invoke(query, replacement, matchCase, useRegex) }
    }

    val replaceAllButton: StyledButton = StyledButton(
        text = "Replace All",
        type = BootstrapType.SECONDARY,
        size = BootstrapSize.SM,
        styledClassPrefix = "code-find-action"
    ).apply {
        addClass("code-find-replace-all")
        setOnClick { onReplaceAll?.invoke(query, replacement, matchCase, useRegex) }
    }

    val closeButton: StyledButton = StyledButton(
        text = "×",
        type = BootstrapType.NONE,
        size = BootstrapSize.SM,
        styledClassPrefix = "code-find-close"
    ).apply {
        addClass("code-find-close")
        setOnClick { hideBar() }
    }

    private val findRow = HStack(gapPx = 4).apply {
        bootstrap.alignItems = AlignItems.CENTER
    }

    private val replaceRow = HStack(gapPx = 4).apply {
        bootstrap.alignItems = AlignItems.CENTER
        isVisible = false
    }

    var matchCase: Boolean = false
        private set

    var useRegex: Boolean = false
        private set

    var showReplaceRow: Boolean = false
        set(value) {
            field = value
            replaceRow.isVisible = value
        }

    val query: String
        get() = findInput.value

    val replacement: String
        get() = replaceInput.value

    var onQueryChanged: ((query: String, matchCase: Boolean, useRegex: Boolean) -> Unit)? = null
    var onFindNext: (() -> Unit)? = null
    var onFindPrev: (() -> Unit)? = null
    var onReplace: ((query: String, replacement: String, matchCase: Boolean, useRegex: Boolean) -> Unit)? = null
    var onReplaceAll: ((query: String, replacement: String, matchCase: Boolean, useRegex: Boolean) -> Unit)? = null
    var onClosed: (() -> Unit)? = null

    init {
        addClass("code-find-replace-bar", "d-flex", "flex-column")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.COLUMN
        style.display = CssDisplay.FLEX
        style.flexDirection = FlexDirection.COLUMN
        style.gap = CssLength.px(4)
        style.padding = CssEdgeLengths.px(4, 8)
        style.width = CssLength.PERCENT_100
        style.backgroundColor = theme.gutterBackground
        isVisible = false

        findInput.onValueChanged = {
            onQueryChanged?.invoke(query, matchCase, useRegex)
        }

        findRow.addChild(findInput, weight = 1f)
        findRow.addChild(matchCaseButton)
        findRow.addChild(regexButton)
        findRow.addChild(matchCountLabel)
        findRow.addChild(prevButton)
        findRow.addChild(nextButton)
        findRow.addChild(closeButton)

        replaceRow.addChild(replaceInput, weight = 1f)
        replaceRow.addChild(replaceButton)
        replaceRow.addChild(replaceAllButton)

        addChild(findRow)
        addChild(replaceRow)
    }

    fun showBar(withReplace: Boolean = false) {
        showReplaceRow = withReplace
        isVisible = true
        findInput.isFocused = true
    }

    fun hideBar() {
        isVisible = false
        onClosed?.invoke()
    }

    fun updateMatchCount(current: Int, total: Int) {
        matchCountLabel.text = if (total <= 0) "0/0" else "${current + 1}/$total"
    }

    private fun updateToggleStyles() {
        matchCaseButton.bootstrap.type = if (matchCase) BootstrapType.PRIMARY else BootstrapType.SECONDARY
        regexButton.bootstrap.type = if (useRegex) BootstrapType.PRIMARY else BootstrapType.SECONDARY
    }
}

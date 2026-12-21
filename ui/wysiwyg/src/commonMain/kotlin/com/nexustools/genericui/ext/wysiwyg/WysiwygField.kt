package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.composite.Composite
import com.nexustools.genericui.component.form.styled.StyledTextField
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.form.TextFieldClearButtonMode
import com.nexustools.genericui.enums.form.TextInputType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadowList

/**
 * Single-line WYSIWYG / programmatically decorated input [Composite] (Omnibox URL fields, Regex/SQL
 * inputs, `@mention` fields) backed strictly by GenericUI's native `LayeredContainer`, `HStack`,
 * `Text`, and `StyledTextField` across all 9 backends.
 */
open class WysiwygField(
    initialText: String = "",
    mode: WysiwygEditMode = WysiwygEditMode.PROGRAMMATIC_STYLED,
    focusStyleMode: WysiwygFocusStyleMode = WysiwygFocusStyleMode.PLAIN_ON_FOCUS,
    decorator: WysiwygTextDecorator? = null,
    placeholder: String = ""
) : Composite(
    classPrefix = "wysiwyg-field",
    tagName = "genericui:wysiwyg-field"
) {
    private val renderer = WysiwygBlockViewRenderer()
    private val layerHost = LayeredContainer(
        tagName = "genericui:wysiwyg-field-layers",
        classPrefix = "wysiwyg-field-layers"
    ).apply {
        style.width = CssLength.PERCENT_100
        style.height = CssLength.PERCENT_100
    }

    val displayRow: HStack = HStack(gapPx = 0).apply {
        addClass("wysiwyg-field-display")
        flexWrap = FlexWrap.NOWRAP
        bootstrap.alignItems = AlignItems.CENTER
        style.overflow = OverflowBehavior.HIDDEN
        style.width = CssLength.PERCENT_100
        style.height = CssLength.PERCENT_100
    }

    val inputField: StyledTextField = ProxyInputField(
        initialValue = initialText,
        initialPlaceholder = placeholder
    )

    private var inlineNodes: List<WysiwygInlineNode> =
        if (initialText.isEmpty()) emptyList() else listOf(WysiwygTextRun(initialText))

    private var currentFocusedState: Boolean = false
    private var suppressInputCallback: Boolean = false
    private var cachedRuns: List<WysiwygTextRun> = emptyList()
    private var cachedSegments: List<WysiwygMergedSegment> = emptyList()

    var mode: WysiwygEditMode = mode
        set(value) {
            if (field == value) return
            field = value
            syncReadOnlyAndMode()
        }

    var focusStyleMode: WysiwygFocusStyleMode = focusStyleMode
        set(value) {
            if (field == value) return
            field = value
            syncLayerVisibility()
        }

    var decorator: WysiwygTextDecorator? = decorator
        set(value) {
            if (field === value) return
            field = value
            refreshDisplay()
        }

    var placeholder: String = placeholder
        set(value) {
            if (field == value) return
            field = value
            inputField.placeholder = value
            refreshDisplay()
        }

    var readOnly: Boolean = (mode == WysiwygEditMode.READ_ONLY)
        set(value) {
            if (field == value) return
            field = value
            syncReadOnlyAndMode()
        }

    var selectAllOnFocus: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            inputField.selectAllOnFocus = value
        }

    var inputType: TextInputType
        get() = inputField.inputType
        set(value) {
            inputField.inputType = value
        }

    var clearButtonMode: TextFieldClearButtonMode
        get() = inputField.clearButtonMode
        set(value) {
            inputField.clearButtonMode = value
        }

    var text: String
        get() = inputField.value
        set(value) {
            setText(value, notifyListener = false)
        }

    var value: String
        get() = text
        set(value) {
            text = value
        }

    var onTextChanged: ((String) -> Unit)? = null
    var onSubmit: ((String) -> Unit)? = null
    var onFocusChanged: ((Boolean) -> Unit)? = null

    override val focusDelegateChild: AbstractComponent?
        get() = inputField

    val isDisplayLayerVisible: Boolean
        get() = displayRow.isVisible

    val isInputLayerVisible: Boolean
        get() = inputField.isVisible

    override var isFocused: Boolean
        get() = currentFocusedState
        set(value) {
            applyFocusState(value, propagateToInput = true)
        }

    init {
        WysiwygExtension.ensureStyleSheetRegistered()
        addClass("wysiwyg-field")

        inputField.apply {
            addClass("wysiwyg-field-input")
            style.width = CssLength.PERCENT_100
            style.height = CssLength.PERCENT_100
            onValueChanged = { updated ->
                if (!suppressInputCallback) {
                    val singleLine = sanitizeSingleLine(updated)
                    if (singleLine != updated) {
                        suppressInputCallback = true
                        try {
                            value = singleLine
                        } finally {
                            suppressInputCallback = false
                        }
                    }
                    inlineNodes = if (singleLine.isEmpty()) emptyList() else listOf(WysiwygTextRun(singleLine))
                    refreshDisplay()
                    onTextChanged?.invoke(singleLine)
                }
            }
            onSubmit = { submitted ->
                val clean = sanitizeSingleLine(submitted)
                setText(clean, notifyListener = false)
                if (this@WysiwygField.focusStyleMode == WysiwygFocusStyleMode.PLAIN_ON_FOCUS) {
                    applyFocusState(focused = false, propagateToInput = true)
                }
                this@WysiwygField.onSubmit?.invoke(clean)
            }
            onFocusChanged = { focused ->
                applyFocusState(focused, propagateToInput = false)
            }
        }

        displayRow.setOnPointerDown {
            if (isEnabled && !isReadOnlyEffective()) {
                requestFocus()
            }
        }
        displayRow.setOnClick {
            if (isEnabled && !isReadOnlyEffective()) {
                requestFocus()
            }
        }

        layerHost.addFillLayer(displayRow, zIndex = 1, passThroughPointerEvents = false)
        layerHost.addFillLayer(inputField, zIndex = 2, passThroughPointerEvents = false)
        addCompositeChild(layerHost)

        syncReadOnlyAndMode()
        syncLayerVisibility()
        refreshDisplay()
    }

    fun setText(newText: String, notifyListener: Boolean = false) {
        val sanitized = sanitizeSingleLine(newText)
        val changed = inputField.value != sanitized
        inlineNodes = if (sanitized.isEmpty()) emptyList() else listOf(WysiwygTextRun(sanitized))
        if (changed) {
            suppressInputCallback = true
            try {
                inputField.value = sanitized
            } finally {
                suppressInputCallback = false
            }
        }
        refreshDisplay()
        if (notifyListener && changed) {
            onTextChanged?.invoke(sanitized)
        }
    }

    fun setInlineNodes(nodes: List<WysiwygInlineNode>, notifyListener: Boolean = false) {
        inlineNodes = nodes
        val plain = sanitizeSingleLine(nodes.joinToString("") { it.toPlainText() })
        val changed = inputField.value != plain
        if (changed) {
            suppressInputCallback = true
            try {
                inputField.value = plain
            } finally {
                suppressInputCallback = false
            }
        }
        refreshDisplay()
        if (notifyListener && changed) {
            onTextChanged?.invoke(plain)
        }
    }

    fun requestFocus() {
        applyFocusState(focused = true, propagateToInput = true)
    }

    fun clearFocus() {
        applyFocusState(focused = false, propagateToInput = true)
    }

    fun submit() {
        val clean = sanitizeSingleLine(text)
        if (focusStyleMode == WysiwygFocusStyleMode.PLAIN_ON_FOCUS) {
            applyFocusState(focused = false, propagateToInput = true)
        }
        onSubmit?.invoke(clean)
    }

    /**
     * Returns the latest decorated [WysiwygTextRun] list produced for the current text and [decorator].
     */
    fun renderedRuns(): List<WysiwygTextRun> = cachedRuns

    /**
     * Returns all merged segments (text runs + inline components + optional caret) for inspectability.
     */
    fun renderedSegments(): List<WysiwygMergedSegment> = cachedSegments

    fun refreshDisplay() {
        val currentText = inputField.value
        val activeDecorator = decorator
        val decs = activeDecorator?.decorate(0, currentText).orEmpty()
        val caret = if (currentFocusedState && focusStyleMode == WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY) {
            currentText.length
        } else {
            null
        }
        val merged = WysiwygSpanMerger.merge(
            runs = inlineNodes,
            decorations = decs,
            selectionRange = null,
            caretOffset = caret
        )
        cachedSegments = merged
        cachedRuns = merged.filterIsInstance<WysiwygMergedSegment.TextSegment>().map { seg ->
            WysiwygTextRun(
                text = seg.text,
                style = seg.style,
                semanticClass = seg.cssClasses.firstOrNull()
            )
        }
        renderer.populateInlineRow(
            targetRow = displayRow,
            segments = merged,
            placeholder = placeholder,
            onSegmentPointerDown = {
                if (isEnabled && !isReadOnlyEffective()) {
                    requestFocus()
                }
            }
        )
    }

    private fun isReadOnlyEffective(): Boolean =
        readOnly || mode == WysiwygEditMode.READ_ONLY

    private fun syncReadOnlyAndMode() {
        inputField.isReadOnly = isReadOnlyEffective()
    }

    private fun applyFocusState(focused: Boolean, propagateToInput: Boolean) {
        val next = if (!isEnabled || !isFocusable) false else focused
        if (next && !inputField.isVisible) {
            inputField.isVisible = true
        }
        if (propagateToInput && inputField.isFocused != next) {
            inputField.isFocused = next
        }
        if (currentFocusedState == next) {
            syncLayerVisibility()
            return
        }
        currentFocusedState = next
        if (next) {
            addClass("wysiwyg-focused")
        } else {
            removeClass("wysiwyg-focused")
        }
        syncLayerVisibility()
        refreshDisplay()
        onFocusChanged?.invoke(next)
    }

    private fun syncLayerVisibility() {
        when (focusStyleMode) {
            WysiwygFocusStyleMode.PLAIN_ON_FOCUS -> {
                if (currentFocusedState) {
                    displayRow.isVisible = false
                    inputField.isVisible = true
                    inputField.removeClass("wysiwyg-overlay-transparent")
                } else {
                    inputField.isVisible = false
                    displayRow.isVisible = true
                }
            }
            WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY -> {
                displayRow.isVisible = true
                inputField.isVisible = true
                inputField.addClass("wysiwyg-overlay-transparent")
            }
        }
    }

    private fun sanitizeSingleLine(raw: String): String =
        raw.replace('\r', ' ').replace('\n', ' ')

    private inner class ProxyInputField(
        initialValue: String,
        initialPlaceholder: String
    ) : StyledTextField(
        value = initialValue,
        placeholder = initialPlaceholder,
        multilineMode = false,
        styledClassPrefix = "wysiwyg-field-input"
    ) {
        init {
            style.update {
                backgroundColor = RgbaColor.TRANSPARENT
                borderWidth = CssEdgeLengths.ZERO
                borderStyle = CssBorderStyle.NONE
                borderRadius = CssCornerRadii.ZERO
                outlineWidth = CssLength.ZERO
                outlineStyle = CssBorderStyle.NONE
                focusRingWidth = CssLength.ZERO
                boxShadow = CssShadowList.NONE
            }
        }

        override var isFocused: Boolean
            get() = super.isFocused
            set(value) {
                super.isFocused = value
                this@WysiwygField.applyFocusState(super.isFocused, propagateToInput = false)
            }
    }
}

package com.nexustools.genericui.ext.wysiwyg.dsl

import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.ext.dsl.GenericUiDslMarker
import com.nexustools.genericui.ext.wysiwyg.WysiwygCommandController
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditMode
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditor
import com.nexustools.genericui.ext.wysiwyg.WysiwygField
import com.nexustools.genericui.ext.wysiwyg.WysiwygFocusStyleMode
import com.nexustools.genericui.ext.wysiwyg.WysiwygTextDecorator
import com.nexustools.genericui.ext.wysiwyg.WysiwygToolbar

/**
 * In-place [WysiwygField] single-line decorated/editable field builder.
 */
fun AbstractContainer.wysiwygField(
    initialText: String = "",
    mode: WysiwygEditMode = WysiwygEditMode.PROGRAMMATIC_STYLED,
    focusStyleMode: WysiwygFocusStyleMode = WysiwygFocusStyleMode.PLAIN_ON_FOCUS,
    decorator: WysiwygTextDecorator? = null,
    placeholder: String = "",
    readOnly: Boolean = (mode == WysiwygEditMode.READ_ONLY),
    id: String? = null,
    classes: String? = null,
    onTextChanged: ((String) -> Unit)? = null,
    onSubmit: ((String) -> Unit)? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    block: (@GenericUiDslMarker WysiwygField.() -> Unit)? = null
): WysiwygField {
    val field = WysiwygField(
        initialText = initialText,
        mode = mode,
        focusStyleMode = focusStyleMode,
        decorator = decorator,
        placeholder = placeholder
    )
    field.readOnly = readOnly
    if (onTextChanged != null) {
        field.onTextChanged = onTextChanged
    }
    if (onSubmit != null) {
        field.onSubmit = onSubmit
    }
    if (onFocusChanged != null) {
        field.onFocusChanged = onFocusChanged
    }
    if (!classes.isNullOrBlank()) {
        field.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        field.id = id
    }
    if (block != null) {
        field.block()
    }
    addChild(field)
    return field
}

/**
 * In-place [WysiwygEditor] multi-line rich-text / programmatic editor builder.
 */
fun AbstractContainer.wysiwygEditor(
    initialText: String = "",
    mode: WysiwygEditMode = WysiwygEditMode.USER_STYLED,
    focusStyleMode: WysiwygFocusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY,
    decorator: WysiwygTextDecorator? = null,
    wrapLines: Boolean = (mode == WysiwygEditMode.USER_STYLED),
    readOnly: Boolean = (mode == WysiwygEditMode.READ_ONLY),
    id: String? = null,
    classes: String? = null,
    onTextChanged: ((String) -> Unit)? = null,
    block: (@GenericUiDslMarker WysiwygEditor.() -> Unit)? = null
): WysiwygEditor {
    val editor = WysiwygEditor(
        initialText = initialText,
        mode = mode,
        focusStyleMode = focusStyleMode,
        decorator = decorator,
        wrapLines = wrapLines
    )
    if (readOnly) {
        editor.readOnly = true
    }
    if (onTextChanged != null) {
        editor.onTextChanged = onTextChanged
    }
    if (!classes.isNullOrBlank()) {
        editor.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        editor.id = id
    }
    if (block != null) {
        editor.block()
    }
    addChild(editor)
    return editor
}

/**
 * In-place [WysiwygToolbar] rich-text formatting toolbar builder.
 */
fun AbstractContainer.wysiwygToolbar(
    controller: WysiwygCommandController? = null,
    editor: WysiwygEditor? = null,
    id: String? = null,
    classes: String? = null,
    block: (@GenericUiDslMarker WysiwygToolbar.() -> Unit)? = null
): WysiwygToolbar {
    val toolbar = WysiwygToolbar(controller = controller ?: editor?.commandController)
    if (!classes.isNullOrBlank()) {
        toolbar.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        toolbar.id = id
    }
    if (block != null) {
        toolbar.block()
    }
    addChild(toolbar)
    return toolbar
}

package com.nexustools.genericui.ext.wysiwyg.dsl

import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditMode
import com.nexustools.genericui.ext.wysiwyg.WysiwygFocusStyleMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val dslWysiwygBuildersExtendedSuite: JestSuiteNode = jestSuite("DslWysiwygBuildersExtendedTest") {

    it("wires wysiwygField callbacks, wysiwygEditor readOnly/onTextChanged, and wysiwygToolbar controller/classes") {
        val root = VStack()
        var fieldChanged = ""
        var fieldSubmitted = ""
        var fieldFocused: Boolean? = null
        var editorChanged = ""

        val field = root.wysiwygField(
            initialText = "initial",
            mode = WysiwygEditMode.PROGRAMMATIC_STYLED,
            focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY,
            placeholder = "Type...",
            readOnly = false,
            id = "f1",
            classes = "field-cls",
            onTextChanged = { fieldChanged = it },
            onSubmit = { fieldSubmitted = it },
            onFocusChanged = { fieldFocused = it }
        )
        expect(field.hasClass("field-cls")).toBe(true)
        field.requestFocus()
        expect(fieldFocused).toBe(true)
        field.setText("updated", notifyListener = true)
        expect(fieldChanged).toBe("updated")
        field.submit()
        expect(fieldSubmitted).toBe("updated")

        val editor = root.wysiwygEditor(
            initialText = "doc",
            mode = WysiwygEditMode.USER_STYLED,
            wrapLines = false,
            readOnly = false,
            id = "e1",
            classes = "editor-cls",
            onTextChanged = { editorChanged = it }
        )
        expect(editor.hasClass("editor-cls")).toBe(true)
        editor.commandController.insertText("!")
        expect(editorChanged).toBe("!doc")

        val roEditor = root.wysiwygEditor(
            initialText = "locked",
            readOnly = true,
            id = "e2"
        )
        expect(roEditor.readOnly).toBe(true)

        val toolbar = root.wysiwygToolbar(
            controller = editor.commandController,
            id = "tb1",
            classes = "tb-cls"
        )
        expect(toolbar.hasClass("tb-cls")).toBe(true)
        expect(toolbar.activeController === editor.commandController).toBe(true)
    }
}

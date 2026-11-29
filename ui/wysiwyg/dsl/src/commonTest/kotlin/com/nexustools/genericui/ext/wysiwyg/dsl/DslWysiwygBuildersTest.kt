package com.nexustools.genericui.ext.wysiwyg.dsl

import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val dslWysiwygBuildersSuite: JestSuiteNode = jestSuite("DslWysiwygBuildersTest") {

    it("testDslBuildersMountFieldEditorAndToolbarCleanly") {
        val root = VStack(gapPx = 8)
        val field = root.wysiwygField(
            initialText = "https://example.com",
            mode = WysiwygEditMode.PROGRAMMATIC_STYLED,
            id = "dsl-field"
        )
        val editor = root.wysiwygEditor(
            initialText = "Hello DSL",
            mode = WysiwygEditMode.USER_STYLED,
            id = "dsl-editor"
        )
        val toolbar = root.wysiwygToolbar(
            editor = editor,
            id = "dsl-toolbar"
        )

        expect(root.children.size).toEqual(3)
        expect(field.id).toEqual("dsl-field")
        expect(field.text).toEqual("https://example.com")
        expect(editor.id).toEqual("dsl-editor")
        expect(editor.text).toEqual("Hello DSL")
        expect(toolbar.id).toEqual("dsl-toolbar")
        expect(toolbar.activeController === editor.commandController).toBe(true)
    }
}

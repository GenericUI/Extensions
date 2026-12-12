package com.nexustools.genericui.ext.codeeditor.dsl

import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.ext.codeeditor.CodeEditorTheme
import com.nexustools.genericui.ext.codeeditor.CodeLanguage
import com.nexustools.genericui.ext.codeeditor.IdeCodeEditor
import com.nexustools.genericui.ext.dsl.RgbaColor
import com.nexustools.genericui.ext.dsl.bootstrap
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.dsl.style
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val codeEditorDslSuite: JestSuiteNode = jestSuite("CodeEditorDslTest") {

    it("testCodeEditorDslBuilder") {

        val root = buildDiv {
            codeEditor(
                initialText = "fun main() = println(\"Hello\")",
                language = CodeLanguage.KOTLIN,
                theme = CodeEditorTheme.DRACULA,
                id = "main-editor"
            ) {
                style {
                    backgroundColor = RgbaColor(30, 30, 46, 1.0)
                }
                bootstrap {
                    borderRadius = BorderRadiusStyle.LARGE
                    padding = SpacingScale.TWO
                }
            }
        }
        expect(root.children.size).toEqual(1)
        val editor = root.children[0] as IdeCodeEditor
        expect(editor.id).toEqual("main-editor")
        expect(editor.language).toEqual(CodeLanguage.KOTLIN)
        expect(editor.getText()).toEqual("fun main() = println(\"Hello\")")
        expect(editor.style.backgroundColor).toEqual(RgbaColor(30, 30, 46, 1.0))
        expect(editor.bootstrap.borderRadius).toEqual(BorderRadiusStyle.LARGE)
        expect(editor.bootstrap.padding).toEqual(SpacingScale.TWO)
        expect(editor.hasClass("rounded-3")).toBe(false)

    }
}

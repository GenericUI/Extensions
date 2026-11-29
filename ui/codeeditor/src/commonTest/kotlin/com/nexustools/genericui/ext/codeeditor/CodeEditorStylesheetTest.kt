package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.ext.codeeditor.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val codeEditorStylesheetSuite: JestSuiteNode = jestSuite("CodeEditorStylesheetTest") {

    it("defaultStyleSheetCompilesCleanlyAndAppliesEditorAndMinimapClasses") {

        val sheet = CodeEditorExtension.defaultStyleSheet()
        expect(sheet.rules.isNotEmpty()).toBe(true)

        val rawScss = Resources.getRawText(R.style.style)
        expect(rawScss).toBeNotNull(); if (rawScss == null) throw AssertionError("Expected rawScss to be non-null")
        expect(rawScss.contains("\$primary")).toBe(false)
        expect(rawScss.contains("\$accent")).toBe(false)

        val editor = IdeCodeEditor(initialText = "fun main() {}").apply { applyStyleSheet(sheet) }
        expect(editor.hasClass("ide-code-editor")).toBe(true)
        expect(editor.computedStyle?.overflow).toEqual(OverflowBehavior.HIDDEN)
        expect(editor.computedStyle?.borderRadius).toEqual(CssCornerRadii.px(4f))
        expect(editor.minimap.hasClass("code-minimap")).toBe(true)

    }
}

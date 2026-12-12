package com.nexustools.genericui.ext.codeeditor.dsl

import com.nexustools.genericui.ext.codeeditor.CodeDocumentBuffer
import com.nexustools.genericui.ext.codeeditor.CodeEditorTheme
import com.nexustools.genericui.ext.codeeditor.CodeLanguage
import com.nexustools.genericui.ext.codeeditor.CodeMinimap
import com.nexustools.genericui.ext.codeeditor.CursorPosition
import com.nexustools.genericui.ext.codeeditor.IdeCodeEditor
import com.nexustools.genericui.ext.codeeditor.SyntaxTokenizer
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val codeEditorDslExtendedSuite: JestSuiteNode = jestSuite("CodeEditorDslExtendedTest") {

    it("exercises ideCodeEditor alias, readOnly, classes, listeners, and codeMinimap DSL builder", timeoutMs = 5000L) {
        var latestText = ""
        var latestCursor: CursorPosition? = null
        val doc = CodeDocumentBuffer("body { color: red; }")

        val root = buildDiv {
            ideCodeEditor(
                initialText = "body { color: red; }",
                language = CodeLanguage.SCSS,
                theme = CodeEditorTheme.LIGHT_IDE,
                width = 600,
                height = 400,
                readOnly = true,
                id = "scss-ed",
                classes = "scss-pane",
                onTextChanged = { latestText = it },
                onCursorChanged = { latestCursor = it }
            )
            codeMinimap(
                document = doc,
                tokenizer = SyntaxTokenizer(CodeLanguage.SCSS),
                theme = CodeEditorTheme.LIGHT_IDE,
                width = 80,
                height = 300,
                id = "scss-mini",
                classes = "mini-pane"
            )
        }

        expect(root.children.size).toBe(2)
        val editor = root.children[0] as IdeCodeEditor
        expect(editor.id).toBe("scss-ed")
        expect(editor.hasClass("scss-pane")).toBe(true)
        expect(editor.readOnly).toBe(true)
        editor.setText("body { color: blue; }")
        expect(latestText).toBe("body { color: blue; }")
        editor.setCursorPosition(CursorPosition(0, 4))
        expect(latestCursor).toEqual(CursorPosition(0, 4))

        val minimap = root.children[1] as CodeMinimap
        expect(minimap.id).toBe("scss-mini")
        expect(minimap.hasClass("mini-pane")).toBe(true)
        expect(minimap.renderedLineCount).toBe(1)

        var blockApplied = false
        var miniBlockApplied = false
        val root2 = buildDiv {
            codeEditor(initialText = "val a = 1") {
                blockApplied = true
                toggleBreakpoint(0)
            }
            ideCodeEditor(initialText = "val b = 2") {
                fontSizePx = 18f
            }
            codeMinimap {
                miniBlockApplied = true
                firstVisibleLine = 0
            }
        }
        expect(root2.children.size).toBe(3)
        expect(blockApplied).toBe(true)
        expect(miniBlockApplied).toBe(true)
        expect((root2.children[0] as IdeCodeEditor).breakpoints.contains(0)).toBe(true)
        expect((root2.children[1] as IdeCodeEditor).fontSizePx).toBe(18f)
    }
}

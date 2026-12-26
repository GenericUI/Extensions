package com.nexustools.genericui.ext.codeeditor

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.tests.JestElectricRunner
import com.nexustools.knode.ast.css.CssAstLanguagePlugin
import com.nexustools.knode.ast.javascript.JavaScriptAstLanguagePlugin
import com.nexustools.knode.ast.kotlin.KotlinAstLanguagePlugin
import com.nexustools.knode.ast.model.AstDiagnostic
import com.nexustools.knode.ast.model.AstDiagnosticSeverity
import com.nexustools.knode.ast.model.AstFoldingKind
import com.nexustools.knode.ast.model.AstFoldingRange
import com.nexustools.knode.ast.model.AstLanguageId
import com.nexustools.knode.ast.python.PythonAstLanguagePlugin
import com.nexustools.knode.ast.registry.AstLanguageRegistry
import com.nexustools.knode.ast.source.TextRange as AstTextRange
import com.nexustools.knode.codeanalysis.CodeAnalysisService
import com.nexustools.knode.codeanalysis.LintCode
import com.nexustools.knode.codeanalysis.LintDiagnostic
import com.nexustools.knode.codeanalysis.LintSeverity
import com.nexustools.knode.codeanalysis.SemanticToken
import com.nexustools.knode.codeanalysis.SemanticTokenType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode

@JestSuite
val codeEditorAstAnalysisSuite: JestSuiteNode = JestElectricRunner.suite("CodeEditorAstAnalysis") {
    beforeAll {
        KotlinAstLanguagePlugin.register()
        JavaScriptAstLanguagePlugin.register()
        PythonAstLanguagePlugin.register()
        CssAstLanguagePlugin.register()
    }

    it("delegates syntax tokenization to registered AST plugins") {
        val ktTokenizer = SyntaxTokenizer(CodeLanguage.KOTLIN)
        expect(ktTokenizer.activeAstPlugin()?.id).toEqual(AstLanguageId.KOTLIN)

        val ktLines = listOf(
            "fun greet(name: String): String {",
            "    return \"hi\"",
            "}"
        )
        val ktTokens = ktTokenizer.tokenizeDocument(ktLines)
        expect(ktTokens.size).toEqual(3)
        expect(ktTokens[0].any { it.text == "fun" && it.type == SyntaxTokenType.KEYWORD }).toBe(true)
        expect(ktTokens[1].any { it.text == "return" && it.type == SyntaxTokenType.KEYWORD }).toBe(true)
        expect(ktTokens[1].any { it.text.contains("hi") && it.type == SyntaxTokenType.STRING_LITERAL }).toBe(true)

        val jsTokenizer = SyntaxTokenizer(CodeLanguage.JAVASCRIPT)
        expect(jsTokenizer.activeAstPlugin()?.id).toEqual(AstLanguageId.JAVASCRIPT)
        val jsLine = jsTokenizer.tokenizeLine("const answer = 42;")
        expect(jsLine.any { it.text == "const" && it.type == SyntaxTokenType.KEYWORD }).toBe(true)
        expect(jsLine.any { it.text == "42" && it.type == SyntaxTokenType.NUMBER_LITERAL }).toBe(true)

        val cssTokenizer = SyntaxTokenizer(CodeLanguage.SCSS)
        expect(cssTokenizer.activeAstPlugin()?.id).toEqual(AstLanguageId.CSS)
        val cssTokens = cssTokenizer.tokenizeDocument(listOf(".card { color: #ff00aa; }"))
        expect(cssTokens[0].any { it.text == "#ff00aa" && it.type == SyntaxTokenType.NUMBER_LITERAL }).toBe(true)
    }

    it("applies AST folding ranges and automatic AST folding detection") {
        val kotlinCode = """
            class Sample {
                fun run() {
                    val value = 1
                }
            }
        """.trimIndent()
        val editor = IdeCodeEditor(
            initialText = kotlinCode,
            language = CodeLanguage.KOTLIN
        )
        val folds = editor.getFoldingRegions()
        expect(folds.isNotEmpty()).toBe(true)
        expect(folds.first().startLine).toEqual(0)

        editor.applyAstFoldingRanges(
            listOf(
                AstFoldingRange(
                    range = AstTextRange.of(0, kotlinCode.length),
                    startLine = 2,
                    endLine = 4,
                    kind = AstFoldingKind.BLOCK,
                    placeholder = "{...}"
                )
            )
        )
        val updatedFolds = editor.getFoldingRegions()
        expect(updatedFolds.size).toEqual(1)
        expect(updatedFolds[0].startLine).toEqual(1)
        expect(updatedFolds[0].endLine).toEqual(3)
        expect(updatedFolds[0].placeholder).toEqual("{...}")
    }

    it("applies semantic tokens, AST diagnostics, and lint diagnostics to decorator and gutter") {
        val code = "val greeting = \"hello\""
        val editor = IdeCodeEditor(
            initialText = code,
            language = CodeLanguage.KOTLIN
        )
        editor.applySemanticTokens(
            listOf(
                SemanticToken(
                    range = AstTextRange.of(4, 12),
                    type = SemanticTokenType.PROPERTY
                )
            )
        )
        val spans = editor.syntaxDecorator.decorate(0, code)
        expect(spans.any { it.startOffset == 4 && it.endOffset == 12 && it.cssClass == "code-token-property" }).toBe(true)

        editor.applyAstDiagnostics(
            listOf(
                AstDiagnostic(
                    range = AstTextRange.of(4, 12),
                    severity = AstDiagnosticSeverity.ERROR,
                    code = "AST_ERR",
                    message = "Sample AST error"
                )
            )
        )
        expect(editor.getDiagnostics().size).toEqual(1)
        expect(editor.getDiagnostics()[0].severity).toEqual(CodeDiagnosticSeverity.ERROR)
        expect(editor.getDiagnostics()[0].code).toEqual("AST_ERR")

        editor.applyLintDiagnostics(
            listOf(
                LintDiagnostic(
                    uri = "memory:///Sample.kt",
                    range = AstTextRange.of(4, 12),
                    severity = LintSeverity.WARNING,
                    code = LintCode.UNUSED_LOCAL,
                    message = "Unused property greeting",
                    source = "codeanalysis"
                )
            )
        )
        expect(editor.getDiagnostics().size).toEqual(1)
        expect(editor.getDiagnostics()[0].severity).toEqual(CodeDiagnosticSeverity.WARNING)
        val diagSpans = editor.syntaxDecorator.decorate(0, code)
        expect(diagSpans.any { it.cssClass == "code-diagnostic-warning" }).toBe(true)
    }

    it("wires CodeAnalysisBridge for definition, Ctrl+Click, hover, rename, format, and detach") {
        val code = """
            fun greet(name: String): String {
                return name
            }

            fun main() {
                greet("world")
            }
        """.trimIndent()
        val editor = IdeCodeEditor(
            initialText = code,
            language = CodeLanguage.KOTLIN
        )
        val service = CodeAnalysisService()
        val bridge = editor.attachAnalysisService(service, "memory:///Main.kt")

        var resolvedCount = -1
        bridge.onDefinitionResolved = { locs -> resolvedCount = locs.size }

        val callPos = CursorPosition(5, 6)
        expect(editor.handleCtrlClickAt(callPos)).toBe(true)
        expect(resolvedCount >= 0).toBe(true)

        var renameTriggered = false
        bridge.onRenameEditPrepared = { renameTriggered = true }
        editor.setCursorPosition(callPos)
        editor.wysiwygEditor.handleKeyEvent(KeyEvent(key = "F2"))
        expect(renameTriggered).toBe(true)

        val symbols = bridge.documentSymbols()
        expect(symbols.any { it.symbol.name == "greet" }).toBe(true)

        val lints = bridge.syncAndAnalyze()
        expect(lints.size).toEqual(editor.getDiagnostics().size)

        bridge.detach()
        expect(editor.completionProvider).toBeNull()
        expect(editor.hoverProvider).toBeNull()
        expect(editor.onCtrlClickDefinition).toBeNull()
        expect(AstLanguageRegistry.getById(AstLanguageId.KOTLIN)).toBeNotNull()
    }
}

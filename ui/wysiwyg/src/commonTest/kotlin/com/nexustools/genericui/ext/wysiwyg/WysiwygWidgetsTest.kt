package com.nexustools.genericui.ext.wysiwyg

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.ext.wysiwyg.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wysiwygWidgetsSuite: JestSuiteNode = jestSuite("WysiwygWidgetsTest") {

    it("testDefaultStyleSheetCompilesCleanlyWithCaretKeyframesAndNoThemeTokens") {
        val sheet = WysiwygExtension.ensureStyleSheetRegistered()
        expect(sheet.rules.isNotEmpty()).toBe(true)
        expect(sheet.keyframes.containsKey("wysiwygCaretBlink")).toBe(true)

        val rawStyle = Resources.getRawText(R.style.style)
        expect(rawStyle).toBeNotNull()
        if (rawStyle != null) {
            expect(rawStyle.contains("\$primary")).toBe(false)
            expect(rawStyle.contains("\$accent")).toBe(false)
        }
    }

    it("testWysiwygFieldPlainOnFocusVsLiveStyledOverlay") {
        val urlDecorator = WysiwygTextDecorator { _, text ->
            val idx = text.indexOf("://")
            if (idx < 0) {
                emptyList()
            } else {
                val schemeEnd = idx + 3
                val slashIdx = text.indexOf('/', schemeEnd).let { if (it < 0) text.length else it }
                buildList {
                    add(
                        WysiwygDecorationSpan(
                            startOffset = 0,
                            endOffset = schemeEnd,
                            style = WysiwygInlineStyle(foregroundColor = RgbaColor(142, 145, 143)),
                            cssClass = "url-muted"
                        )
                    )
                    if (slashIdx > schemeEnd) {
                        add(
                            WysiwygDecorationSpan(
                                startOffset = schemeEnd,
                                endOffset = slashIdx,
                                style = WysiwygInlineStyle(foregroundColor = RgbaColor(232, 234, 237)),
                                cssClass = "url-host"
                            )
                        )
                    }
                    if (slashIdx < text.length) {
                        add(
                            WysiwygDecorationSpan(
                                startOffset = slashIdx,
                                endOffset = text.length,
                                style = WysiwygInlineStyle(foregroundColor = RgbaColor(142, 145, 143)),
                                cssClass = "url-muted"
                            )
                        )
                    }
                }
            }
        }

        var submittedText = ""
        var focusEvents = 0
        val field = WysiwygField(
            initialText = "https://github.com/nexustools",
            mode = WysiwygEditMode.PROGRAMMATIC_STYLED,
            focusStyleMode = WysiwygFocusStyleMode.PLAIN_ON_FOCUS,
            decorator = urlDecorator
        ).apply {
            onFocusChanged = { focusEvents++ }
            onSubmit = { submittedText = it }
        }

        // Blurred: display layer visible, input hidden, shaded runs materialized
        expect(field.isDisplayLayerVisible).toBe(true)
        expect(field.isInputLayerVisible).toBe(false)
        val runs = field.renderedRuns()
        expect(runs.size).toEqual(3)
        expect(runs[0].text).toEqual("https://")
        expect(runs[1].text).toEqual("github.com")
        expect(runs[2].text).toEqual("/nexustools")

        // Focus: display hides, native StyledTextField becomes visible
        field.requestFocus()
        expect(field.isFocused).toBe(true)
        expect(field.isDisplayLayerVisible).toBe(false)
        expect(field.isInputLayerVisible).toBe(true)
        expect(focusEvents).toEqual(1)

        // Submit restores shaded display layer in PLAIN_ON_FOCUS mode
        field.setText("https://example.org/docs", notifyListener = true)
        field.submit()
        expect(submittedText).toEqual("https://example.org/docs")
        expect(field.isFocused).toBe(false)
        expect(field.isDisplayLayerVisible).toBe(true)
        expect(field.isInputLayerVisible).toBe(false)

        // LIVE_STYLED_OVERLAY keeps display layer visible while focused
        field.focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY
        field.requestFocus()
        expect(field.isDisplayLayerVisible).toBe(true)
        expect(field.isInputLayerVisible).toBe(true)
        expect(field.renderedSegments().any { it is WysiwygMergedSegment.CaretSegment }).toBe(true)
    }

    it("testWysiwygEditorModesInlineBlockComponentsClipboardAndToolbar") {
        val foldButton = StyledButton("...")
        val embeddedCard = Badge("Embedded Widget")
        val syntaxDecorator = WysiwygTextDecorator { _, line ->
            val spans = mutableListOf<WysiwygDecorationSpan>()
            val kwIdx = line.indexOf("fun ")
            if (kwIdx >= 0) {
                spans.add(
                    WysiwygDecorationSpan(
                        startOffset = kwIdx,
                        endOffset = kwIdx + 3,
                        style = WysiwygInlineStyle(bold = true, foregroundColor = RgbaColor(198, 120, 221)),
                        cssClass = "token-keyword"
                    )
                )
            }
            if (line.contains("TODO")) {
                val tIdx = line.indexOf("TODO")
                spans.add(
                    WysiwygDecorationSpan(
                        startOffset = tIdx,
                        endOffset = tIdx + 4,
                        style = WysiwygInlineStyle(
                            underlineDecoration = WysiwygUnderlineStyle.WAVY,
                            underlineColor = RgbaColor(239, 68, 68)
                        ),
                        tooltipText = "Pending TODO"
                    )
                )
            }
            spans
        }

        val codeEditor = WysiwygEditor(
            initialText = "fun main() {\n    // TODO\n}",
            mode = WysiwygEditMode.PROGRAMMATIC_STYLED,
            focusStyleMode = WysiwygFocusStyleMode.LIVE_STYLED_OVERLAY,
            decorator = syntaxDecorator
        )
        expect(codeEditor.document.blockCount).toEqual(3)
        expect(codeEditor.renderedSegmentsForBlock(0).filterIsInstance<WysiwygMergedSegment.TextSegment>().first().text)
            .toEqual("fun")

        // Formatting shortcuts are ignored in PROGRAMMATIC_STYLED
        codeEditor.setSelectionRange(WysiwygSelection(WysiwygDocPosition(0, 0), WysiwygDocPosition(0, 3)))
        expect(codeEditor.handleKeyEvent(KeyEvent(key = "b", ctrlKey = true))).toBe(false)

        // Clipboard copy/paste works cleanly
        expect(codeEditor.copySelectionToClipboard()).toEqual("fun")
        codeEditor.setCaretPosition(WysiwygDocPosition(0, 0))
        expect(codeEditor.pasteFromClipboard()).toBe(true)
        expect(codeEditor.document.getLineText(0).startsWith("funfun")).toBe(true)
        expect(codeEditor.undo()).toBe(true)
        expect(codeEditor.document.getLineText(0)).toEqual("fun main() {")

        // USER_STYLED rich editor + WysiwygToolbar + inline & block embedded components
        val richEditor = WysiwygEditor(
            initialText = "Rich text",
            mode = WysiwygEditMode.USER_STYLED
        )
        val toolbar = WysiwygToolbar().apply {
            bindEditor(richEditor)
        }
        expect(toolbar.boldButton.isEnabled).toBe(true)

        richEditor.setSelectionRange(WysiwygSelection(WysiwygDocPosition(0, 0), WysiwygDocPosition(0, 4)))
        toolbar.boldButton.onClick?.invoke()
        expect(toolbar.boldButton.hasClass("active")).toBe(true)

        val inlineChip = WysiwygInlineComponent("fold", foldButton, plainTextFallback = "...")
        expect(richEditor.commandController.insertInlineComponent(inlineChip)).toBe(true)
        expect(richEditor.commandController.insertBlockComponent(WysiwygEmbeddedComponentBlock("b-card", "card", embeddedCard))).toBe(true)
        expect(richEditor.document.blockCount).toEqual(2)
        expect(richEditor.renderedLineCount()).toEqual(2)

        // Switching toolbar to PROGRAMMATIC_STYLED disables formatting buttons
        toolbar.bindEditor(codeEditor)
        expect(toolbar.boldButton.isEnabled).toBe(false)
    }
}

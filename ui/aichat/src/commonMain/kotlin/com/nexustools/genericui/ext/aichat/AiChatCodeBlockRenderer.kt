package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.style.css.CssLength

/**
 * Pluggable renderer for fenced markdown code blocks and JSON tool payloads inside
 * [AiChatMessageView] and [AiChatToolCallCard].
 *
 * Defaults to [MONOSPACE] so `:extensions:ui:aichat` works out of the box without coupling to
 * `:extensions:ui:codeeditor`. Richer editors can be plugged into [AiChatExtension.codeBlockRenderer]
 * or passed per [AiChatContainer].
 */
fun interface AiChatCodeBlockRenderer {

    fun renderCodeBlock(
        code: String,
        languageTag: String,
        widthPx: Int,
        heightPx: Int
    ): AiChatRenderedCodeBlock

    companion object {
        /**
         * Lightweight built-in fallback renderer using core [VStack] and monospace [Text].
         */
        val MONOSPACE: AiChatCodeBlockRenderer = AiChatCodeBlockRenderer { code, languageTag, widthPx, heightPx ->
            MonospaceAiChatCodeBlockView(
                initialCode = code,
                languageTag = languageTag,
                widthPx = widthPx,
                heightPx = heightPx
            ).toRenderedBlock()
        }
    }
}

private class MonospaceAiChatCodeBlockView(
    initialCode: String,
    languageTag: String,
    widthPx: Int,
    heightPx: Int
) : VStack() {
    private val headerLabel = Text(languageTag.trim())
    private val codeContainer = Container("pre", "ai-chat-monospace-code")
    private val codeText = Text(initialCode)

    init {
        addClass("ai-chat-code-block")
        headerLabel.addClass("ai-chat-code-language")
        headerLabel.isVisible = languageTag.isNotBlank()
        style.width = CssLength.px(widthPx)
        codeContainer.style.height = CssLength.px(heightPx)
        codeContainer.addChild(codeText)
        addChild(headerLabel)
        addChild(codeContainer)
    }

    fun toRenderedBlock(): AiChatRenderedCodeBlock = AiChatRenderedCodeBlock(
        component = this,
        updateCode = { updatedCode, updatedLanguage ->
            codeText.text = updatedCode
            val normalizedLang = updatedLanguage.trim()
            headerLabel.text = normalizedLang
            headerLabel.isVisible = normalizedLang.isNotBlank()
        }
    )
}

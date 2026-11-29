package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.ext.aichat.res.R
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val aiChatStylesheetSuite: JestSuiteNode = jestSuite("AiChatStylesheetTest") {

    it("defaultStyleSheetCompilesCleanlyAndAppliesRoleAndStatusClasses") {

        val sheet = AiChatExtension.defaultStyleSheet()
        expect(sheet.rules.isNotEmpty()).toBe(true)

        val rawScss = Resources.getRawText(R.style.style)
        expect(rawScss).toBeNotNull(); if (rawScss == null) throw AssertionError("Expected rawScss to be non-null")
        expect(rawScss.contains("\$primary")).toBe(false)
        expect(rawScss.contains("\$accent")).toBe(false)

        val chat = AiChatContainer().apply { applyStyleSheet(sheet) }
        expect(chat.hasClass("ai-chat-container")).toBe(true)

        val msgView = AiChatMessageView(
            AiChatMessage(id = "m1", role = AiMessageRole.ASSISTANT, content = "Hello", reasoningContent = "Thinking")
        ).apply { applyStyleSheet(sheet) }
        expect(msgView.hasClass("ai-chat-message-view")).toBe(true)
        expect(msgView.hasClass("ai-message-role-assistant")).toBe(true)
        expect(msgView.computedStyle?.borderRadius).toEqual(CssCornerRadii.px(8f))
        expect(msgView.reasoningAccordion.hasClass("ai-reasoning-accordion")).toBe(true)

        msgView.bindMessage(AiChatMessage(id = "m2", role = AiMessageRole.USER, content = "Hi"))
        expect(msgView.hasClass("ai-message-role-assistant")).toBe(false)
        expect(msgView.hasClass("ai-message-role-user")).toBe(true)

        val toolCard = AiChatToolCallCard(
            AiToolCall(id = "t1", name = "run", argumentsJson = "{}", status = AiToolCallStatus.COMPLETED)
        ).apply { applyStyleSheet(sheet) }
        expect(toolCard.hasClass("ai-tool-call-card")).toBe(true)
        expect(toolCard.hasClass("ai-tool-status-completed")).toBe(true)

    }
}

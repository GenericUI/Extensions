package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val aiChatStylesheetSuite: JestSuiteNode = jestSuite("AiChatStylesheetTest") {

    it("defaultStyleSheetCompilesCleanlyAndAppliesRoleAndStatusClasses") {
        val sheet = AiChatExtension.defaultStyleSheet()
        expect(sheet.rules.isNotEmpty()).toBe(true)

        val chat = AiChatContainer().apply { applyStyleSheet(sheet) }
        expect(chat.hasClass("ai-chat-container")).toBe(true)

        val msgView = AiChatMessageView(
            AiChatMessage(role = "assistant", content = "<think>Thinking</think>\nHello")
        ).apply { applyStyleSheet(sheet) }
        expect(msgView.hasClass("ai-chat-message-view")).toBe(true)
        expect(msgView.hasClass("ai-message-role-assistant")).toBe(true)
        expect(msgView.computedStyle?.borderRadius).toEqual(CssCornerRadii.px(8f))
        expect(msgView.reasoningAccordion.hasClass("ai-reasoning-accordion")).toBe(true)

        msgView.bindMessage(AiChatMessage(role = "user", content = "Hi"))
        expect(msgView.hasClass("ai-message-role-assistant")).toBe(false)
        expect(msgView.hasClass("ai-message-role-user")).toBe(true)

        val toolCard = AiChatToolCallCard(
            AiChatToolCallInfo(id = "t1", name = "run", rawArgs = "{}", status = AiToolCallStatus.COMPLETED)
        ).apply { applyStyleSheet(sheet) }
        expect(toolCard.hasClass("ai-tool-call-card")).toBe(true)
        expect(toolCard.hasClass("ai-tool-status-completed")).toBe(true)
    }
}

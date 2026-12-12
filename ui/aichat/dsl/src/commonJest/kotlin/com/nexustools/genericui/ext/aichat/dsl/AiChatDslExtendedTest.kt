package com.nexustools.genericui.ext.aichat.dsl

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.aichat.AiChatContainer
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningLevel
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.providers.AiStreamEvent
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val aiChatDslExtendedSuite: JestSuiteNode = jestSuite("AiChatDslExtendedTest") {

    var savedStreamHandler: (suspend (
        com.nexustools.knode.aitooling.providers.AiStreamRequestPayload,
        String,
        suspend (AiStreamEvent) -> Unit,
        com.nexustools.knode.events.KNodeAbortSignal?
    ) -> Unit)? = null

    beforeEach {
        savedStreamHandler = LmStudioAiClient.customStreamHandler
    }

    afterEach {
        LmStudioAiClient.customStreamHandler = savedStreamHandler
        GenericUI.resetForTests()
    }

    it("exercises aiChatContainer alias, welcomeMessage, 3-arg quickPrompt, disabled reasoning controls, and onPromptExecuted", timeoutMs = 5000L) {
        var executedMsg: AiChatMessage? = null
        val root = buildDiv {
            aiChatContainer(id = "alias-chat") {
                provider(ProviderType.GEMINI, model = "gemini-2.5-flash", apiKey = "k")
                promptPlaceholder("Custom DSL placeholder")
                welcomeMessage("Hello studio!")
                reasoning(level = AiReasoningLevel.MAX, fastSend = true, showControls = false)
                quickPrompt(label = "Greet", prompt = "Say hi", tooltip = "Sends hi")
                tool("ping", "Ping tool") { "pong" }
                onPromptExecuted { executedMsg = it }
            }
        }
        val chat = root.children[0] as AiChatContainer
        expect(chat.id).toBe("alias-chat")
        expect(chat.promptPlaceholder).toBe("Custom DSL placeholder")
        expect(chat.promptInput.placeholder).toBe("Custom DSL placeholder")
        expect(chat.showReasoningControls).toBe(false)
        expect(chat.reasoningControls.isFastSendEnabled).toBe(true)
        expect(chat.reasoningControls.effectiveReasoningMode).toBe(AiReasoningMode.NONE)
        expect(chat.getTimelineEntries().size).toBe(1)
        expect(chat.getTimelineEntries()[0].content).toBe("Hello studio!")
        expect(chat.getQuickPromptChips().size).toBe(1)
        expect(chat.onPromptExecutedCallback).toBeNotNull()

        LmStudioAiClient.customStreamHandler = { _, _, onEvent, _ ->
            onEvent(AiStreamEvent.Delta(content = "Gemini mock reply."))
            onEvent(AiStreamEvent.Done)
        }
        val reply = chat.submitPrompt("Test prompt")
        expect(reply?.role).toBe("assistant")
        expect(reply?.content).toBe("Gemini mock reply.")
        chat.onPromptExecutedCallback?.invoke(reply)
        expect(executedMsg?.content).toBe("Gemini mock reply.")
    }
}

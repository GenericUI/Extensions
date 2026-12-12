package com.nexustools.genericui.ext.aichat.dsl

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.aichat.AiChatContainer
import com.nexustools.genericui.ext.aichat.AiChatToolCallInfo
import com.nexustools.genericui.ext.aichat.AiProviderProfile
import com.nexustools.genericui.ext.aichat.AiProviderSetupPanel
import com.nexustools.genericui.ext.aichat.AiToolCallStatus
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.knode.aitooling.config.AiToolingSettingsSchema
import com.nexustools.knode.aitooling.config.PlainConfigSecretStore
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningLevel
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.aitooling.session.AiLiveChatSession
import com.nexustools.knode.aitooling.tools.ContextualToolRegistry
import com.nexustools.knode.aitooling.tools.Tool
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave7AiChatDslSuite: JestSuiteNode = jestSuite("Wave7AiChatDslTest") {

    afterEach {
        GenericUI.resetForTests()
    }

    it("covers default-arg DSL builders, ContextualToolRegistry wiring, aiProviderSetupPanel, and AiChatDslConfigScope paths", timeoutMs = 5000L) {
        val preProfile = AiProviderProfile(
            profileId = "pre-pop",
            appName = "Wave7DslApp",
            secretStore = PlainConfigSecretStore()
        )
        val prePopulatedSession = AiLiveChatSession(
            state = Unit,
            aiClient = LmStudioAiClient(preProfile.createHostContext()),
            toolRegistry = ContextualToolRegistry<Unit>().apply {
                registerTool(
                    Tool(
                        name = "noop",
                        description = "Default handler tool",
                        executor = { _, _ -> """{"status":"ok"}""" }
                    )
                )
            }
        )
        prePopulatedSession.messages.add(AiChatMessage(role = "user", content = "Existing message"))

        val customRegistry = ContextualToolRegistry<Unit>().apply {
            registerTool(
                Tool(
                    name = "reg_tool",
                    description = "Registry tool",
                    executor = { _, _ -> "ok" }
                )
            )
        }

        val root = buildDiv {
            val defaultChat = aiChat()
            expect(defaultChat.id).toBeNull()

            val aliasChat = aiChatContainer(
                session = prePopulatedSession,
                profile = preProfile,
                width = 640,
                height = 480,
                classes = "alias-cls"
            ) {
                provider(ProviderType.OPENAI, apiKey = "sk-w7")
                welcomeMessage("Should not clear non-empty session")
                reasoning(level = AiReasoningLevel.MEDIUM)
                quickPrompt(id = "q-no-icon", label = "Summarize", prompt = "Summarize this", icon = null)
                quickPrompt(label = "Explain", prompt = "Explain this")
            }
            expect(aliasChat.hasClass("alias-cls")).toBe(true)
            expect(aliasChat.session.messages.size).toEqual(1)
            expect(aliasChat.session.aiClient.getActiveProvider()).toEqual("openai")
            expect(aliasChat.getQuickPromptChips().size).toEqual(2)
            expect(aliasChat.getQuickPromptChips()[0].label).toEqual("Summarize")
            expect(aliasChat.getQuickPromptChips()[1].tooltip).toBeNull()

            val msgDefault = aiChatMessageView(
                message = AiChatMessage(role = "user", content = "Hi")
            )
            expect(msgDefault.id).toBeNull()

            val msgStyled = aiChatMessageView(
                message = AiChatMessage(role = "assistant", content = "Hello"),
                id = "msg-styled",
                classes = "msg-extra"
            ) {
                isVisible = false
            }
            expect(msgStyled.hasClass("msg-extra")).toBe(true)
            expect(msgStyled.isVisible).toBe(false)

            val toolDefault = aiChatToolCallCard(
                toolCall = AiChatToolCallInfo("c-def", "noop", "{}", status = AiToolCallStatus.PENDING)
            )
            expect(toolDefault.id).toBeNull()

            val toolStyled = aiChatToolCallCard(
                toolCall = AiChatToolCallInfo(
                    id = "c-sty",
                    name = "noop",
                    rawArgs = "{}",
                    status = AiToolCallStatus.COMPLETED,
                    resultText = """{"ok":true}""",
                    durationMs = 10L
                ),
                initiallyExpanded = true,
                id = "tool-styled",
                classes = "tool-extra"
            ) {
                isVisible = true
            }
            expect(toolStyled.hasClass("tool-extra")).toBe(true)
            expect(toolStyled.currentToolCall.resultText).toEqual("""{"ok":true}""")

            val reasoningDefault = aiChatReasoningAccordion()
            expect(reasoningDefault.id).toBeNull()

            val reasoningStyled = aiChatReasoningAccordion(
                reasoningText = "Thinking...",
                isStreaming = true,
                initiallyExpanded = true,
                reasoningMode = "medium",
                id = "reason-styled",
                classes = "reason-extra"
            ) {
                isVisible = true
            }
            expect(reasoningStyled.hasClass("reason-extra")).toBe(true)

            val setupPanel = aiProviderSetupPanel(
                profile = preProfile,
                id = "setup-panel",
                classes = "setup-extra"
            )
            expect(setupPanel.hasClass("setup-extra")).toBe(true)
            expect(setupPanel.schemaForm.schema.id).toEqual(AiToolingSettingsSchema.SCHEMA_ID)
        }

        expect(root.children.size).toEqual(9)

        val standalone = AiChatContainer()
        val scope = AiChatDslConfigScope(standalone)
        scope.provider(ProviderType.CLAUDE, apiKey = "")
        scope.quickPrompt(id = "q-blank-icon", label = "Blank", prompt = "Do work", icon = "   ")
        scope.tool("default_tool", "Uses default handler")
        scope.tools(customRegistry)
        expect(scope.session === standalone.session).toBe(true)
        expect(standalone.getQuickPromptChips()[0].label).toEqual("Blank")
        expect(standalone.session.toolRegistry.getTool("default_tool")).toBeNotNull()
        expect(standalone.session.toolRegistry.getTool("reg_tool")).toBeNotNull()
    }
}

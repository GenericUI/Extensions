package com.nexustools.genericui.ext.aichat.dsl

import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.ShadowElevation
import com.nexustools.genericui.ext.aichat.AiBackendType
import com.nexustools.genericui.ext.aichat.AiChatContainer
import com.nexustools.genericui.ext.aichat.AiChatMessage
import com.nexustools.genericui.ext.aichat.AiMessageRole
import com.nexustools.genericui.ext.aichat.AiToolCall
import com.nexustools.genericui.ext.aichat.AiToolCallStatus
import com.nexustools.genericui.ext.aichat.ReasoningEffort
import com.nexustools.genericui.ext.dsl.RgbaColor
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val aiChatDslSuite: JestSuiteNode = jestSuite("AiChatDslTest") {

    it("testAiChatDslBuildersAndConfigScope") {

        var providerSettingsOpened = false
        var toolsInspectorOpened = false
        var conversationCleared = false

        val root = buildDiv(classes = "workspace-root") {
            aiChat(id = "studio-ai-chat", classes = "custom-chat") {
                backend(
                    type = AiBackendType.ANTHROPIC,
                    baseUrl = "https://api.anthropic.com/v1",
                    model = "claude-3-7-sonnet-latest",
                    apiKey = "test-key"
                )
                systemPrompt("You are an AI Studio assistant.")
                reasoning(effort = ReasoningEffort.HIGH, enabled = true)
                quickPrompt(
                    id = "starter-1",
                    label = "Draw Star",
                    prompt = "Draw a 5-pointed vector star",
                    icon = "⭐",
                    reasoningEffort = ReasoningEffort.MEDIUM
                )
                tool(
                    name = "create_vector_shape",
                    description = "Creates a vector shape on the canvas",
                    parametersJsonSchema = """{"type":"object","properties":{"shape":{"type":"string"}}}"""
                )
                onOpenProviderSettings { providerSettingsOpened = true }
                onOpenToolsInspector { toolsInspectorOpened = true }
                onClearConversation { conversationCleared = true }
                style {
                    backgroundColor = RgbaColor(20, 30, 45, 1.0)
                }
                bootstrap {
                    borderRadius = BorderRadiusStyle.LARGE
                    shadow = ShadowElevation.SMALL
                }
            }

            aiChatMessageView(
                message = AiChatMessage(
                    id = "msg-1",
                    role = AiMessageRole.ASSISTANT,
                    content = "Hello from AI Studio!",
                    reasoningContent = "Evaluating request..."
                ),
                id = "msg-view-1"
            )

            aiChatToolCallCard(
                toolCall = AiToolCall(
                    id = "call-1",
                    name = "create_vector_shape",
                    argumentsJson = """{"shape":"star"}""",
                    status = AiToolCallStatus.COMPLETED
                ),
                initiallyExpanded = true,
                id = "tool-card-1"
            )

            aiChatReasoningAccordion(
                reasoningText = "Step 1: Analyze canvas bounds.",
                isStreaming = false,
                initiallyExpanded = true,
                id = "reasoning-1"
            )
        }

        expect(root.children.size).toEqual(4)

        val chat = root.children[0] as com.nexustools.genericui.ext.aichat.AiChatContainer
        expect(chat.id).toEqual("studio-ai-chat")
        expect(chat.hasClass("custom-chat")).toBe(true)
        expect(chat.bootstrap.borderRadius).toEqual(BorderRadiusStyle.LARGE)
        expect(chat.bootstrap.shadow).toEqual(ShadowElevation.SMALL)
        expect(chat.hasClass("rounded-3")).toBe(false)
        expect(chat.style.backgroundColor).toEqual(RgbaColor(20, 30, 45, 1.0))
        expect(chat.session.config.backendType).toEqual(AiBackendType.ANTHROPIC)
        expect(chat.session.config.model).toEqual("claude-3-7-sonnet-latest")
        expect(chat.session.config.systemPrompt).toEqual("You are an AI Studio assistant.")
        expect(chat.session.config.reasoningConfig.effort).toEqual(ReasoningEffort.HIGH)
        expect(chat.getQuickPromptChips().size).toEqual(1)
        expect(chat.session.toolExecutor.hasTool("create_vector_shape")).toBe(true)

        chat.providerSettingsButton.onClick?.invoke()
        expect(providerSettingsOpened).toBe(true)

        chat.toolsCatalogButton.onClick?.invoke()
        expect(toolsInspectorOpened).toBe(true)

        chat.clearChatButton.onClick?.invoke()
        expect(conversationCleared).toBe(true)

    }


    it("testBindHeaderActionsToTitleBarSinglePlacement") {

        val chat = AiChatContainer()
        val titleBar = TitleBar()

        // Initially buttons are in headerToolbar in the body
        expect(chat.headerToolbar.children.size).toEqual(3)
        expect(chat.headerToolbar.isVisible).toBe(true)
        expect(chat.providerConfigButton.mountedInTitleBar).toBe(false)
        expect(chat.mcpToolsButton.mountedInTitleBar).toBe(false)
        expect(chat.clearHistoryButton.mountedInTitleBar).toBe(false)

        // Bind to TitleBar when capabilities support embedding components
        val bound = chat.bindHeaderActionsToTitleBar(titleBar, TitleCapabilities())
        expect(bound).toBe(true)
        expect(chat.areHeaderActionsInTitleBar).toBe(true)
        expect(chat.boundHeaderTitleBar === titleBar).toBe(true)
        expect(chat.headerToolbar.children.size).toEqual(0)
        expect(chat.headerToolbar.isVisible).toBe(false)
        expect(titleBar.trailingComponents.size).toEqual(3)
        expect(chat.providerConfigButton.mountedInTitleBar).toBe(true)
        expect(chat.mcpToolsButton.mountedInTitleBar).toBe(true)
        expect(chat.clearHistoryButton.mountedInTitleBar).toBe(true)

        // When capabilities do not support embedding, buttons return to headerToolbar
        val reboundUnsupported = chat.bindHeaderActionsToTitleBar(titleBar, TitleCapabilities.UNSUPPORTED)
        expect(reboundUnsupported).toBe(false)
        expect(chat.areHeaderActionsInTitleBar).toBe(false)
        expect(chat.boundHeaderTitleBar).toBeNull()
        expect(titleBar.trailingComponents.size).toEqual(0)
        expect(chat.headerToolbar.children.size).toEqual(3)
        expect(chat.headerToolbar.isVisible).toBe(true)
        expect(chat.providerConfigButton.mountedInTitleBar).toBe(false)
        expect(chat.mcpToolsButton.mountedInTitleBar).toBe(false)
        expect(chat.clearHistoryButton.mountedInTitleBar).toBe(false)

        // Re-bind and then unbind with no-arg unbindHeaderActionsFromTitleBar()
        expect(chat.bindHeaderActionsToTitleBar(titleBar, TitleCapabilities())).toBe(true)
        expect(chat.providerConfigButton.mountedInTitleBar).toBe(true)
        chat.unbindHeaderActionsFromTitleBar()
        expect(chat.areHeaderActionsInTitleBar).toBe(false)
        expect(titleBar.trailingComponents.size).toEqual(0)
        expect(chat.headerToolbar.children.size).toEqual(3)
        expect(chat.headerToolbar.isVisible).toBe(true)
        expect(chat.providerConfigButton.mountedInTitleBar).toBe(false)

    }
}

package com.nexustools.genericui.ext.aichat.dsl

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.ShadowElevation
import com.nexustools.genericui.ext.aichat.AiChatContainer
import com.nexustools.genericui.ext.aichat.AiChatRole
import com.nexustools.genericui.ext.aichat.AiChatTimelineEntry
import com.nexustools.genericui.ext.aichat.AiChatToolCallInfo
import com.nexustools.genericui.ext.aichat.AiToolCallStatus
import com.nexustools.genericui.ext.dsl.RgbaColor
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningLevel
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val aiChatDslSuite: JestSuiteNode = jestSuite("AiChatDslTest") {

    afterEach {
        GenericUI.resetForTests()
    }

    it("testAiChatDslBuildersAndConfigScope", timeoutMs = 5000L) {
        var providerSettingsOpened = false
        var toolsInspectorOpened = false
        var conversationCleared = false

        val root = buildDiv(classes = "workspace-root") {
            aiChat(
                profileId = "dsl-studio",
                appName = "DslStudioApp",
                id = "studio-ai-chat",
                classes = "custom-chat"
            ) {
                provider(
                    type = ProviderType.CLAUDE,
                    model = "claude-3-7-sonnet-latest",
                    apiKey = "test-key"
                )
                systemPrompt("You are an AI Studio assistant.")
                reasoning(level = AiReasoningLevel.MAX, fastSend = false, showControls = true)
                quickPrompt(
                    id = "starter-1",
                    label = "Draw Star",
                    prompt = "Draw a 5-pointed vector star",
                    icon = "⭐",
                    reasoningMode = AiReasoningMode.MEDIUM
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
                entry = AiChatTimelineEntry(
                    id = "msg-1",
                    role = AiChatRole.ASSISTANT,
                    content = "Hello from AI Studio!",
                    reasoningText = "Evaluating request..."
                ),
                id = "msg-view-1"
            )

            aiChatToolCallCard(
                toolCall = AiChatToolCallInfo(
                    id = "call-1",
                    name = "create_vector_shape",
                    rawArgs = """{"shape":"star"}""",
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

        val chat = root.children[0] as AiChatContainer
        expect(chat.id).toEqual("studio-ai-chat")
        expect(chat.profile?.profileId).toEqual("dsl-studio")
        expect(chat.profile?.appName).toEqual("DslStudioApp")
        expect(chat.hasClass("custom-chat")).toBe(true)
        expect(chat.bootstrap.borderRadius).toEqual(BorderRadiusStyle.LARGE)
        expect(chat.bootstrap.shadow).toEqual(ShadowElevation.SMALL)
        expect(chat.hasClass("rounded-3")).toBe(false)
        expect(chat.style.backgroundColor).toEqual(RgbaColor(20, 30, 45, 1.0))
        expect(chat.session.aiClient.getActiveProvider()).toEqual("claude")
        expect(chat.session.aiClient.getModelName()).toEqual("claude-3-7-sonnet-latest")
        expect(chat.systemPrompt).toEqual("You are an AI Studio assistant.")
        expect(chat.activeReasoningLevel).toEqual(AiReasoningLevel.MAX)
        expect(chat.getQuickPromptChips().size).toEqual(1)
        expect(chat.session.toolRegistry.getTool("create_vector_shape")).toBeNotNull()

        chat.providerSettingsButton.onClick?.invoke()
        expect(providerSettingsOpened).toBe(true)

        chat.toolsCatalogButton.onClick?.invoke()
        expect(toolsInspectorOpened).toBe(true)

        chat.clearChatButton.onClick?.invoke()
        expect(conversationCleared).toBe(true)
    }

    it("testBindHeaderActionsToTitleBarSinglePlacement", timeoutMs = 5000L) {
        val chat = AiChatContainer()
        val titleBar = TitleBar()

        expect(chat.headerToolbar.children.size).toEqual(3)
        expect(chat.headerToolbar.isVisible).toBe(true)
        expect(chat.providerSettingsButton.mountedInTitleBar).toBe(false)
        expect(chat.toolsCatalogButton.mountedInTitleBar).toBe(false)
        expect(chat.clearChatButton.mountedInTitleBar).toBe(false)

        val bound = chat.bindHeaderActionsToTitleBar(titleBar, TitleCapabilities())
        expect(bound).toBe(true)
        expect(chat.areHeaderActionsInTitleBar).toBe(true)
        expect(chat.boundHeaderTitleBar === titleBar).toBe(true)
        expect(chat.headerToolbar.children.size).toEqual(0)
        expect(chat.headerToolbar.isVisible).toBe(false)
        expect(titleBar.trailingComponents.size).toEqual(3)
        expect(chat.providerSettingsButton.mountedInTitleBar).toBe(true)
        expect(chat.toolsCatalogButton.mountedInTitleBar).toBe(true)
        expect(chat.clearChatButton.mountedInTitleBar).toBe(true)

        val reboundUnsupported = chat.bindHeaderActionsToTitleBar(titleBar, TitleCapabilities.UNSUPPORTED)
        expect(reboundUnsupported).toBe(false)
        expect(chat.areHeaderActionsInTitleBar).toBe(false)
        expect(chat.boundHeaderTitleBar).toBeNull()
        expect(titleBar.trailingComponents.size).toEqual(0)
        expect(chat.headerToolbar.children.size).toEqual(3)
        expect(chat.headerToolbar.isVisible).toBe(true)
        expect(chat.providerSettingsButton.mountedInTitleBar).toBe(false)
        expect(chat.toolsCatalogButton.mountedInTitleBar).toBe(false)
        expect(chat.clearChatButton.mountedInTitleBar).toBe(false)

        expect(chat.bindHeaderActionsToTitleBar(titleBar, TitleCapabilities())).toBe(true)
        expect(chat.providerSettingsButton.mountedInTitleBar).toBe(true)
        chat.unbindHeaderActionsFromTitleBar()
        expect(chat.areHeaderActionsInTitleBar).toBe(false)
        expect(titleBar.trailingComponents.size).toEqual(0)
        expect(chat.headerToolbar.children.size).toEqual(3)
        expect(chat.headerToolbar.isVisible).toBe(true)
        expect(chat.providerSettingsButton.mountedInTitleBar).toBe(false)
    }
}

package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.aichat.res.RC
import com.nexustools.genericui.ext.aichat.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.genericui.window.TitleBar
import com.nexustools.knode.aitooling.config.AppConfig
import com.nexustools.knode.aitooling.config.PlainConfigSecretStore
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.providers.AiStreamEvent
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave10AiChatSuite: JestSuiteNode = jestSuite("Wave10AiChatTest") {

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

    it("covers AiChatContainer/MessageView/ToolCallCard/Accordion/Extension branches and RC/Resource accessors", timeoutMs = 10_000L) {
        AiChatExtension.ensureStyleSheetRegistered()
        val app = Application()
        GenericUiExtensionRegistry.dispatchAppPrepared(app, GenericUiAppDescriptor())
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(AiChatExtension.DEFAULT_STYLE_MODULE_ID)
        GenericUiExtensionRegistry.dispatchAppPrepared(app, GenericUiAppDescriptor())
        expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == AiChatExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)
        app.dispose()

        val profile = AiProviderProfile(
            profileId = "wave10",
            appName = "Wave10AiChat",
            secretStore = PlainConfigSecretStore()
        )
        profile.setTransientConfig(
            AppConfig(
                activeProvider = ProviderType.OPENAI.wireId,
                openai = AppConfig().openai.copy(apiKey = "sk-w10", model = "gpt-4o")
            )
        )

        val chat = AiChatContainer(profile = profile, width = 500, height = 400)
        chat.appendToolsCatalogMessage()
        expect(chat.getTimelineEntries().last().content).toContain("No tools currently registered")

        val tb1 = TitleBar()
        val tb2 = TitleBar()
        expect(chat.bindHeaderActionsToTitleBar(tb1)).toBe(true)
        chat.unbindHeaderActionsFromTitleBar(tb2)
        expect(chat.areHeaderActionsInTitleBar).toBe(false)
        chat.unbindHeaderActionsFromTitleBar()

        chat.setQuickPromptChips(listOf(AiQuickPromptChip("Run", "Hello")))
        expect(chat.getQuickPromptChips().single().tooltip).toBeNull()

        val beforeCount = chat.session.messages.size
        chat.submitPromptAsync()
        expect(chat.session.messages.size).toEqual(beforeCount)

        LmStudioAiClient.customStreamHandler = { _, _, onEvent, _ ->
            onEvent(AiStreamEvent.Delta(content = "Done"))
            onEvent(AiStreamEvent.Done)
        }
        val resultMsg = chat.submitPrompt("Ping", AiReasoningMode.NONE)
        expect(resultMsg?.content).toEqual("Done")

        val sysMsg = AiChatMessage(
            role = "system",
            content = "System notice"
        )
        val sysEntry = AiChatTimelineEntry.fromMessage(sysMsg, id = "sys-1").copy(
            toolCalls = listOf(
                AiChatToolCallInfo(
                    id = "tc-err",
                    name = "fail_tool",
                    rawArgs = "{}",
                    status = AiToolCallStatus.FAILED,
                    errorMessage = "boom"
                )
            )
        )
        val msgView = AiChatMessageView(sysEntry)
        expect(msgView.hasClass("ai-message-role-system")).toBe(true)
        expect(msgView.getToolCallCards().size).toEqual(1)
        expect(msgView.getToolCallCards().single().summaryLabel).toContain("✕")

        val failedCard = AiChatToolCallCard(
            toolCall = AiChatToolCallInfo(id = "tc-blank", name = "noop", rawArgs = "   ", status = AiToolCallStatus.FAILED)
        )
        expect(failedCard.summaryLabel).toContain("✕")
        expect(
            AiChatToolCallCard.formatInspectorPayload(
                AiChatToolCallInfo(id = "tc-b", name = "noop", rawArgs = "")
            )
        ).toContain("{}")

        val acc = AiChatReasoningAccordion()
        acc.updateReasoning("Step 1")
        acc.toggleExpanded()
        expect(acc.isExpanded).toBe(true)

        val block = AiChatCodeBlockRenderer.MONOSPACE.renderCodeBlock("val x = 1", "", 300, 100)
        block.updateCode("val y = 2", "kotlin")
        block.updateCode("plain", "")

        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0701, ResourceType.STRING, "w10_ai_str")
        val rawId = ResourceID(0x709F0702, ResourceType.RAW, "w10_ai_raw")
        expect(Resource.getString(strId)).toEqual("w10_ai_str")
        expect(RC.getString(strId)).toEqual("w10_ai_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_ai_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}

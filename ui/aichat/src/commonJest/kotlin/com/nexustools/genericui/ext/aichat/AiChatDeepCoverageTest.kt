package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.aitooling.config.AppConfig
import com.nexustools.knode.aitooling.config.PlainConfigSecretStore
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningLevel
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.providers.AiStreamEvent
import com.nexustools.knode.aitooling.providers.AiToolCallDelta
import com.nexustools.knode.aitooling.providers.AiToolCallDeltaFunction
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.aitooling.session.DEFAULT_REASONING_LEVEL_OPTIONS
import com.nexustools.knode.aitooling.tools.AbstractAiTool
import com.nexustools.knode.aitooling.tools.AiToolCategory
import com.nexustools.knode.aitooling.tools.OpenAiToolFunctionParameters
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

@JestSuite
val aiChatDeepCoverageSuite: JestSuiteNode = jestSuite("AiChatDeepCoverageTest") {
    var savedRenderer: AiChatCodeBlockRenderer? = null
    var savedStreamHandler: (suspend (
        com.nexustools.knode.aitooling.providers.AiStreamRequestPayload,
        String,
        suspend (AiStreamEvent) -> Unit,
        com.nexustools.knode.events.KNodeAbortSignal?
    ) -> Unit)? = null

    beforeEach {
        savedRenderer = AiChatExtension.codeBlockRenderer
        savedStreamHandler = LmStudioAiClient.customStreamHandler
    }

    afterEach {
        savedRenderer?.let { AiChatExtension.codeBlockRenderer = it }
        LmStudioAiClient.customStreamHandler = savedStreamHandler
        GenericUI.resetForTests()
    }

    it("AiChatContainer embeds header actions into TitleBar slots, re-homes cleanly, and falls back to headerToolbar", timeoutMs = 5000L) {
        val chat = AiChatContainer(width = 640, height = 480)
        val firstBar = TitleBar()
        val existingLeading = Text("Brand")
        val existingCenter = Text("Title")
        val existingTrailing = Text("Status")
        firstBar.addLeading(existingLeading)
        firstBar.addCenter(existingCenter)
        firstBar.addTrailing(existingTrailing)

        val unsupported = TitleCapabilities(supportsCustomComponents = false)
        expect(chat.bindHeaderActionsToTitleBar(firstBar, unsupported)).toBe(false)
        expect(chat.areHeaderActionsInTitleBar).toBe(false)
        expect(chat.boundHeaderTitleBar).toBeNull()
        expect(chat.headerToolbar.isVisible).toBe(true)
        expect(chat.headerToolbar.children.size).toBe(3)

        expect(chat.bindHeaderActionsToTitleBar(firstBar, TitleCapabilities())).toBe(true)
        expect(chat.areHeaderActionsInTitleBar).toBe(true)
        expect(chat.boundHeaderTitleBar === firstBar).toBe(true)
        expect(chat.headerToolbar.isVisible).toBe(false)
        expect(chat.headerToolbar.children.isEmpty()).toBe(true)
        expect(firstBar.trailingComponents.size).toBe(4)
        expect(firstBar.trailingComponents[0] === existingTrailing).toBe(true)
        expect(chat.headerActionButtons.all { it.mountedInTitleBar }).toBe(true)
        expect(chat.headerActionButtons.all { it.getAttribute("data-mounted-in-titlebar") == "true" }).toBe(true)

        expect(chat.bindHeaderActionsToTitleBar(firstBar, TitleCapabilities())).toBe(true)
        expect(firstBar.trailingComponents.size).toBe(4)

        val leadingOnly = TitleCapabilities(supportsTrailingComponents = false, supportsLeadingComponents = true)
        expect(chat.bindHeaderActionsToTitleBar(firstBar, leadingOnly)).toBe(true)
        expect(firstBar.trailingComponents.size).toBe(1)
        expect(firstBar.leadingComponents.size).toBe(4)
        expect(firstBar.leadingComponents[0] === existingLeading).toBe(true)

        val centerOnly = TitleCapabilities(
            supportsTrailingComponents = false,
            supportsLeadingComponents = false,
            supportsCenterComponents = true
        )
        expect(chat.bindHeaderActionsToTitleBar(firstBar, centerOnly)).toBe(true)
        expect(firstBar.leadingComponents.size).toBe(1)
        expect(firstBar.centerComponents.size).toBe(4)
        expect(firstBar.centerComponents[0] === existingCenter).toBe(true)

        val secondBar = TitleBar()
        expect(chat.bindHeaderActionsToTitleBar(secondBar, TitleCapabilities())).toBe(true)
        expect(chat.boundHeaderTitleBar === secondBar).toBe(true)
        expect(firstBar.centerComponents.size).toBe(1)
        expect(firstBar.centerComponents[0] === existingCenter).toBe(true)
        expect(secondBar.trailingComponents.size).toBe(3)

        chat.unbindHeaderActionsFromTitleBar()
        expect(chat.areHeaderActionsInTitleBar).toBe(false)
        expect(chat.boundHeaderTitleBar).toBeNull()
        expect(secondBar.trailingComponents.isEmpty()).toBe(true)
        expect(chat.headerToolbar.isVisible).toBe(true)
        expect(chat.headerToolbar.children.size).toBe(3)
        expect(chat.headerActionButtons.none { it.mountedInTitleBar }).toBe(true)
        expect(chat.headerActionButtons.all { it.getAttribute("data-mounted-in-titlebar") == null }).toBe(true)
    }

    it("AiChatContainer handles toolbar buttons, reasoning controls, tools catalog, and welcome reset", timeoutMs = 5000L) {
        val profile = AiProviderProfile(
            profileId = "deep-cov",
            appName = "AiChatTestApp",
            secretStore = PlainConfigSecretStore()
        )
        profile.setTransientConfig(
            AppConfig(
                activeProvider = ProviderType.LM_STUDIO.wireId,
                lmStudioTarget = AppConfig.DEFAULT_LM_STUDIO_TARGET.copy(
                    baseUrl = "http://localhost:1234",
                    model = "local-model"
                )
            )
        )

        val chat = AiChatContainer(profile = profile, promptPlaceholder = "Custom prompt")
        expect(chat.promptPlaceholder).toBe("Custom prompt")
        expect(chat.isProviderConfigured).toBe(true)
        expect(chat.unconfiguredBanner.isVisible).toBe(false)
        expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == AiChatExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)

        chat.registerSimpleTool("echo_tool", "Echoes input") { args, _ -> args.toString() }
        chat.toolsCatalogButton.triggerClick()
        expect(chat.getTimelineEntries().last().content.contains("echo_tool")).toBe(true)

        chat.welcomeMessageMarkdown = "Reset ready"
        chat.clearChatButton.triggerClick()
        expect(chat.getTimelineEntries().size).toBe(1)
        expect(chat.getTimelineEntries()[0].content).toBe("Reset ready")
        expect(chat.getMessageViews().size).toBe(1)

        var settingsOpened = 0
        var catalogOpened = 0
        chat.onOpenProviderSettings = { settingsOpened++ }
        chat.onOpenToolsCatalog = { catalogOpened++ }
        chat.providerSettingsButton.triggerClick()
        chat.toolsCatalogButton.triggerClick()
        expect(settingsOpened).toBe(1)
        expect(catalogOpened).toBe(1)

        chat.promptInput.onValueChanged?.invoke("Updated draft")
        expect(chat.draftPromptText).toBe("Updated draft")
        chat.promptInput.onValueChanged?.invoke("   ")

        expect(chat.reasoningLevelSelect.options.size).toBe(DEFAULT_REASONING_LEVEL_OPTIONS.size)
        chat.activeReasoningLevel = AiReasoningLevel.LOW
        expect(chat.brainSendButton.text).toBe("🧠 Low")
        chat.brainSendButton.triggerClick()
        expect(chat.activeReasoningLevel).toBe(AiReasoningLevel.MEDIUM)
        expect(chat.brainSendButton.text).toBe("🧠 Med")
        chat.brainSendButton.triggerClick()
        expect(chat.activeReasoningLevel).toBe(AiReasoningLevel.MAX)
        expect(chat.brainSendButton.text).toBe("🧠 Max")
        chat.brainSendButton.triggerClick()
        expect(chat.activeReasoningLevel).toBe(AiReasoningLevel.LOW)

        chat.reasoningLevelSelect.onSelectionChanged?.invoke("max")
        expect(chat.activeReasoningLevel).toBe(AiReasoningLevel.MAX)
        chat.fastSendToggle.isSelected = true
        expect(chat.reasoningControls.isFastSendEnabled).toBe(true)
        expect(chat.reasoningControls.effectiveReasoningMode).toBe(AiReasoningMode.NONE)
        chat.fastSendToggle.isSelected = false
        expect(chat.reasoningControls.effectiveReasoningMode).toBe(AiReasoningMode.MAX)
    }

    it("AiChatContainer streams multi-turn tool calls with live/completed labels, partial-JSON pills, and abort", timeoutMs = 8000L) {
        val profile = AiProviderProfile(
            profileId = "stream-cov",
            appName = "AiChatStreamApp",
            secretStore = PlainConfigSecretStore()
        )
        profile.setTransientConfig(
            AppConfig(
                activeProvider = ProviderType.OPENAI.wireId,
                openai = AppConfig().openai.copy(apiKey = "sk-test", model = "gpt-4o")
            )
        )

        val chat = AiChatContainer(profile = profile)
        val spawnTool = object : AbstractAiTool<Unit>() {
            override val name: String = "spawn_mesh"
            override val category: AiToolCategory = AiToolCategory.CANVAS
            override val icon: String = "🧊"
            override val description: String = "Spawns a mesh"
            override val parameters: OpenAiToolFunctionParameters = OpenAiToolFunctionParameters(
                properties = mapOf("shape" to BinaryValue.ofObject(mapOf("type" to BinaryValue.ofString("string"))))
            )

            override fun getLiveStatusLabel(partialArgs: BinaryValue, rawArgsStr: String): String =
                "Spawning ${partialArgs["shape"]?.asString() ?: "..."}"

            override fun getCompletedStatusLabel(args: BinaryValue, result: Any?): String =
                "Spawned ${args["shape"]?.asString() ?: "mesh"}"

            override suspend fun execute(context: Unit, args: BinaryValue): Any =
                mapOf("status" to "ok", "shape" to (args["shape"]?.asString() ?: "box"))
        }
        chat.registerAiTool(spawnTool)

        val seenEfforts = mutableListOf<String?>()
        val completed = mutableListOf<AiChatMessage?>()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var blockOnGate = false
        var turn = 0

        LmStudioAiClient.customStreamHandler = { payload, _, onEvent, signal ->
            seenEfforts.add(payload.reasoningEffort)
            if (blockOnGate) {
                started.complete(Unit)
                gate.await()
            }
            if (signal?.aborted != true) {
                val lastUser = payload.messages.lastOrNull { it.role == "user" }?.content.orEmpty()
                if (lastUser == "Use tool" && turn == 0) {
                    turn++
                    onEvent(AiStreamEvent.Delta(reasoningContent = "Planning mesh creation"))
                    onEvent(
                        AiStreamEvent.Delta(
                            toolCalls = listOf(
                                AiToolCallDelta(
                                    index = 0,
                                    id = "tc_1",
                                    function = AiToolCallDeltaFunction(name = "spawn_mesh", arguments = "{\"shape\":\"cu")
                                )
                            )
                        )
                    )
                    onEvent(
                        AiStreamEvent.Delta(
                            toolCalls = listOf(
                                AiToolCallDelta(
                                    index = 0,
                                    function = AiToolCallDeltaFunction(arguments = "be\"}")
                                )
                            )
                        )
                    )
                    onEvent(AiStreamEvent.Done)
                } else {
                    val lastMsg = payload.messages.lastOrNull()
                    val reply = if (lastMsg?.role == "tool") "Tool done: ${lastMsg.content}" else "Reply: $lastUser"
                    onEvent(AiStreamEvent.Delta(content = reply))
                    onEvent(AiStreamEvent.Done)
                }
            }
        }
        chat.onPromptExecutedCallback = { completed.add(it) }

        // Fast send uses NONE
        chat.draftPromptText = "Fast prompt"
        chat.fastSendButton.triggerClick()
        var tries = 0
        while (completed.size < 1 && tries < 100) {
            delay(10)
            tries++
        }
        expect(completed.size).toBe(1)
        expect(seenEfforts.last()).toBe("none")
        expect(chat.stopButton.isVisible).toBe(false)

        // Brain send with multi-turn tool call
        chat.activeReasoningLevel = AiReasoningLevel.MAX
        chat.draftPromptText = "Use tool"
        chat.brainSendButton.triggerClick()
        tries = 0
        while (completed.size < 2 && tries < 100) {
            delay(10)
            tries++
        }
        expect(completed.size).toBe(2)
        expect(seenEfforts.contains("high")).toBe(true)
        val views = chat.getMessageViews()
        val toolCards = views.flatMap { it.getToolCallCards() }
        expect(toolCards.size).toBe(1)
        expect(toolCards.single().currentToolCall.status).toBe(AiToolCallStatus.COMPLETED)
        expect(toolCards.single().summaryLabel).toContain("Spawned cube")
        expect(toolCards.single().getArgPills().any { it.text == "shape: cube" }).toBe(true)

        // Quick chip triggerClick dispatches chip.prompt
        chat.setQuickPromptChips(listOf(AiQuickPromptChip("Chip", "Chip prompt", "Tip")))
        expect(chat.quickChipsToolbar.children.size).toBe(1)
        chat.quickChipsToolbar.children[0].triggerClick()
        tries = 0
        while (completed.size < 3 && tries < 100) {
            delay(10)
            tries++
        }
        expect(completed.size).toBe(3)
        expect(completed.last()?.content).toBe("Reply: Chip prompt")

        // In-flight streaming shows stopButton; stopButton.triggerClick aborts streaming
        blockOnGate = true
        try {
            chat.submitPromptAsync("Long prompt", AiReasoningMode.MEDIUM)
            started.await()
            expect(chat.stopButton.isVisible).toBe(true)
            expect(chat.session.isStreaming).toBe(true)
            chat.stopButton.triggerClick()
            expect(chat.stopButton.isVisible).toBe(false)
            expect(chat.session.isStreaming).toBe(false)
        } finally {
            gate.complete(Unit)
        }
        tries = 0
        while (completed.size < 4 && tries < 100) {
            delay(10)
            tries++
        }
    }
}

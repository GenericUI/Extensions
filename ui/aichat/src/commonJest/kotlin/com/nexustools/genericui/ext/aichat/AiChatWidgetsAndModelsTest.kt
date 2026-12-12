package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.knode.aitooling.config.AppConfig
import com.nexustools.knode.aitooling.config.PlainConfigSecretStore
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.parser.ToolCallEnd
import com.nexustools.knode.aitooling.parser.ToolParser
import com.nexustools.knode.aitooling.parser.parsePartialJson
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningLevel
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.providers.AiStreamEvent
import com.nexustools.knode.aitooling.providers.AiToolCallEntry
import com.nexustools.knode.aitooling.providers.AiToolCallFunction
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private const val ONE_BY_ONE_PNG_BASE64 =
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+ip1sAAAAASUVORK5CYII="

@JestSuite
val aiChatWidgetsAndModelsSuite: JestSuiteNode = jestSuite("AiChatWidgetsAndModelsTest") {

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

    it("AiChatContainer supports tools catalog, welcome reset, chips, and submitPrompt with aitooling", timeoutMs = 5000L) {
        val profile = AiProviderProfile(
            profileId = "widgets-models",
            appName = "AiChatWidgetsTest",
            secretStore = PlainConfigSecretStore()
        )
        profile.setTransientConfig(
            AppConfig(
                activeProvider = ProviderType.OPENAI.wireId,
                openai = AppConfig().openai.copy(apiKey = "sk-mock", model = "gpt-4o")
            )
        )

        val chat = AiChatContainer(profile = profile)
        expect(chat.promptPlaceholder).toBe("Ask a question or enter a prompt... (Enter to send)")
        chat.promptPlaceholder = "Enter prompt..."
        expect(chat.promptInput.placeholder).toBe("Enter prompt...")

        chat.welcomeMessageMarkdown = "Welcome!"
        chat.resetToWelcomeMessage()
        expect(chat.getTimelineEntries().size).toBe(1)
        expect(chat.getTimelineEntries()[0].content).toBe("Welcome!")

        chat.registerSimpleTool("sample_tool", "Sample description") { _, _ -> "ok" }
        chat.appendToolsCatalogMessage()
        expect(chat.getTimelineEntries().last().content.contains("Registered Tools")).toBe(true)
        expect(chat.getTimelineEntries().last().content.contains("sample_tool")).toBe(true)

        chat.activeReasoningLevel = AiReasoningLevel.MAX
        expect(chat.brainSendButton.text).toBe("🧠 Max")

        chat.showReasoningControls = false
        expect(chat.reasoningControls.isVisible).toBe(false)
        expect(chat.brainSendButton.isVisible).toBe(false)

        chat.setQuickPromptChips(listOf(AiQuickPromptChip("Hello", "Say hello", "Quick greeting")))
        expect(chat.getQuickPromptChips().size).toBe(1)

        LmStudioAiClient.customStreamHandler = { _, _, onEvent, _ ->
            onEvent(AiStreamEvent.Delta(content = "Inspected scene cleanly."))
            onEvent(AiStreamEvent.Done)
        }
        chat.draftPromptText = "Inspect scene"
        val reply = chat.submitPrompt()
        expect(reply?.role).toBe("assistant")
        expect(reply?.content).toBe("Inspected scene cleanly.")
        expect(chat.getMessageViews().isNotEmpty()).toBe(true)
    }

    it("AiChatMessageView formats markdown, extracts <think>, renders partial-JSON pills and previewBase64 images", timeoutMs = 5000L) {
        val formatted = AiChatMarkdownFormatter.formatMarkdown(
            "<think>Hidden</think>\r\n\r\n\r\nHello **world**\r\n```kotlin\nval x = 1"
        )
        expect(formatted.contains("<think>")).toBe(false)
        expect(formatted.endsWith("```")).toBe(true)

        val msg = AiChatMessage(
            role = "assistant",
            content = "<think>Thought through Kotlin syntax.</think>\nHere is Kotlin:\n```kotlin\nval x = 1\n```\nAnd done.",
            toolCalls = listOf(
                AiToolCallEntry(
                    id = "tc1",
                    function = AiToolCallFunction(name = "run", arguments = """{"x":1,"mode":"fast"}""")
                )
            )
        )
        val entry = AiChatTimelineEntry.fromMessage(msg)
        expect(entry.hasReasoning).toBe(true)
        expect(entry.hasToolCalls).toBe(true)
        expect(entry.reasoningText).toBe("Thought through Kotlin syntax.")

        val view = AiChatMessageView(entry)
        expect(view.getToolCallCards().size).toBe(1)
        expect(view.getRenderedProseViews().size).toBe(2)
        expect(view.getRenderedCodeBlocks().size).toBe(1)
        expect(view.reasoningAccordion.isVisible).toBe(true)
        expect(view.reasoningAccordion.headerTitle.contains("Thought Process")).toBe(true)

        view.reasoningAccordion.toggleExpanded()
        expect(view.reasoningAccordion.isExpanded).toBe(true)
        view.reasoningAccordion.updateReasoning("More thought", streaming = true, reasoningMode = "max")
        expect(view.reasoningAccordion.headerTitle.contains("Thinking...")).toBe(true)
        expect(view.reasoningAccordion.headerTitle.contains("[max]")).toBe(true)

        val card = view.getToolCallCards()[0]
        expect(card.getArgPills().any { it.text == "x: 1" }).toBe(true)
        expect(card.getArgPills().any { it.text == "mode: fast" }).toBe(true)
        card.toggleDetails()
        expect(card.isDetailsExpanded).toBe(true)

        val partial = parsePartialJson("""{"shape":"star","count":""")
        card.updateToolCall(
            AiChatToolCallInfo(
                id = "tc1",
                name = "draw_shape",
                rawArgs = """{"shape":"star"}""",
                partialArgs = partial,
                status = AiToolCallStatus.COMPLETED,
                statusLabel = "Drew star",
                resultText = """{"ok":true}""",
                previewBase64 = "data:image/png;base64,$ONE_BY_ONE_PNG_BASE64",
                durationMs = 25L
            )
        )
        expect(card.summaryLabel.contains("Drew star")).toBe(true)
        expect(card.summaryLabel.contains("25ms")).toBe(true)
        expect(card.getArgPills().any { it.text == "shape: star" }).toBe(true)
        expect(card.previewImageView.isVisible).toBe(true)
        expect(card.lastPreviewImageSource).toBeNotNull()
        expect(card.lastPreviewImageSource?.encodedBytes?.isNotEmpty()).toBe(true)

        card.updateToolCall(
            AiChatToolCallInfo(
                id = "tc1",
                name = "run",
                rawArgs = "{}",
                status = AiToolCallStatus.FAILED,
                errorMessage = "boom"
            )
        )
        expect(card.hasClass("ai-tool-status-failed")).toBe(true)
    }

    it("ToolParser parses inline tool calls and AiChatCodeBlockRenderer supports custom renderers", timeoutMs = 5000L) {
        val parser = ToolParser(listOf("inspect_node"))
        val ended = mutableListOf<ToolCallEnd>()
        parser.on("toolEnd") { args ->
            (args.firstOrNull() as? ToolCallEnd)?.let { ended.add(it) }
        }
        parser.feed("Before ")
        parser.feed("inspect_node({\"id\":")
        parser.feed("\"n1\"})")
        parser.end()
        expect(ended.size).toBe(1)
        expect(ended.single().name).toBe("inspect_node")
        expect(parsePartialJson(ended.single().args)["id"]?.asString()).toBe("n1")

        val capturedCalls = mutableListOf<Pair<String, String>>()
        val customRenderer = AiChatCodeBlockRenderer { code, lang, _, _ ->
            capturedCalls.add(lang to code)
            val label = Text("custom:$lang:$code")
            AiChatRenderedCodeBlock(
                component = label,
                updateCode = { updatedCode, updatedLang ->
                    capturedCalls.add(updatedLang to updatedCode)
                    label.text = "custom:$updatedLang:$updatedCode"
                }
            )
        }

        val view = AiChatMessageView(
            entry = AiChatTimelineEntry(
                id = "m-custom",
                role = AiChatRole.ASSISTANT,
                content = "Snippet:\n```python\nprint('ok')\n```",
                toolCalls = listOf(
                    AiChatToolCallInfo(
                        id = "c1",
                        name = "run_py",
                        rawArgs = """{"line":1}""",
                        partialArgs = BinaryValue.ofObject(mapOf("line" to BinaryValue.ofInt(1))),
                        status = AiToolCallStatus.COMPLETED
                    )
                )
            ),
            codeBlockRenderer = customRenderer
        )
        expect(view.getRenderedCodeBlocks().size).toBe(1)
        expect(capturedCalls.any { it.first == "python" && it.second == "print('ok')" }).toBe(true)
        expect(capturedCalls.any { it.first == "json" && it.second.contains("run_py") }).toBe(true)

        val defaultView = AiChatMessageView(
            AiChatMessage(
                role = "assistant",
                content = "```kotlin\nval a = 1\n```"
            )
        )
        expect(defaultView.getRenderedCodeBlocks().size).toBe(1)
        expect(defaultView.getRenderedCodeBlocks()[0].component.hasClass("ai-chat-code-block")).toBe(true)
    }
}

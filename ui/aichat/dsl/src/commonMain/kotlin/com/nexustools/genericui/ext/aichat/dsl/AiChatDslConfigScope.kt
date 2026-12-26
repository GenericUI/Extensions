package com.nexustools.genericui.ext.aichat.dsl

import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.genericui.ext.aichat.AiChatContainer
import com.nexustools.genericui.ext.aichat.AiProviderProfile
import com.nexustools.genericui.ext.aichat.AiQuickPromptChip
import com.nexustools.genericui.ext.dsl.GenericUiDslMarker
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.knode.aitooling.config.AppConfig
import com.nexustools.knode.aitooling.config.CustomProviderSelection
import com.nexustools.knode.aitooling.config.CustomTargetEntry
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningLevel
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.session.AiLiveChatSession
import com.nexustools.knode.aitooling.tools.AbstractAiTool
import com.nexustools.knode.aitooling.tools.ContextualToolRegistry
import com.nexustools.knode.aitooling.tools.OpenAiToolFunctionParameters
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue

/**
 * Fluent DSL configuration scope for an [AiChatContainer], its [AiProviderProfile], and its
 * backing [AiLiveChatSession].
 */
@GenericUiDslMarker
class AiChatDslConfigScope(
    val container: AiChatContainer,
    val session: AiLiveChatSession<*> = container.session,
    val profile: AiProviderProfile? = container.profile
) {
    /**
     * Applies an in-memory [AppConfig] transformation to the container's [AiProviderProfile].
     */
    fun config(transform: (AppConfig) -> AppConfig) {
        val targetProfile = profile ?: throw GenericUiException(
            "Cannot apply DSL AppConfig without an AiProviderProfile."
        )
        val updated = transform(targetProfile.currentConfig())
        targetProfile.setTransientConfig(updated)
        container.activeReasoningLevel = updated.defaultReasoningLevel
        container.refreshToolbarSummary()
    }

    /**
     * Configures the active AI provider on the container's [AiProviderProfile].
     */
    fun provider(
        type: ProviderType,
        model: String? = null,
        apiKey: String = "",
        baseUrl: String? = null
    ) {
        config { cur ->
            when (type) {
                ProviderType.OPENAI -> cur.copy(
                    activeProvider = type.wireId,
                    openai = cur.openai.copy(
                        apiKey = apiKey.ifBlank { cur.openai.apiKey },
                        model = model?.takeIf { it.isNotBlank() } ?: cur.openai.model
                    )
                )
                ProviderType.CLAUDE -> cur.copy(
                    activeProvider = type.wireId,
                    claude = cur.claude.copy(
                        apiKey = apiKey.ifBlank { cur.claude.apiKey },
                        model = model?.takeIf { it.isNotBlank() } ?: cur.claude.model
                    )
                )
                ProviderType.GEMINI -> cur.copy(
                    activeProvider = type.wireId,
                    gemini = cur.gemini.copy(
                        apiKey = apiKey.ifBlank { cur.gemini.apiKey },
                        model = model?.takeIf { it.isNotBlank() } ?: cur.gemini.model
                    )
                )
                ProviderType.GROK -> cur.copy(
                    activeProvider = type.wireId,
                    grok = cur.grok.copy(
                        apiKey = apiKey.ifBlank { cur.grok.apiKey },
                        model = model?.takeIf { it.isNotBlank() } ?: cur.grok.model
                    )
                )
                ProviderType.LM_STUDIO -> cur.copy(
                    activeProvider = type.wireId,
                    lmStudioTarget = cur.lmStudioTarget.copy(
                        baseUrl = baseUrl?.takeIf { it.isNotBlank() } ?: cur.lmStudioTarget.baseUrl,
                        apiKey = apiKey.ifBlank { cur.lmStudioTarget.apiKey },
                        model = model?.takeIf { it.isNotBlank() } ?: cur.lmStudioTarget.model
                    )
                )
                ProviderType.CUSTOM_OPENAI -> {
                    val target = CustomTargetEntry(
                        id = "dsl-openai",
                        label = "DSL Custom OpenAI",
                        baseUrl = baseUrl?.takeIf { it.isNotBlank() } ?: "http://localhost:1234",
                        apiKey = apiKey,
                        model = model?.takeIf { it.isNotBlank() } ?: "local-model"
                    )
                    cur.copy(
                        activeProvider = type.wireId,
                        customOpenAI = CustomProviderSelection(target.id),
                        customOpenAITargets = listOf(target)
                    )
                }
                ProviderType.CUSTOM_CLAUDE -> {
                    val target = CustomTargetEntry(
                        id = "dsl-claude",
                        label = "DSL Custom Claude",
                        baseUrl = baseUrl?.takeIf { it.isNotBlank() } ?: "http://localhost:8080",
                        apiKey = apiKey,
                        model = model?.takeIf { it.isNotBlank() } ?: "custom-claude"
                    )
                    cur.copy(
                        activeProvider = type.wireId,
                        customClaude = CustomProviderSelection(target.id),
                        customClaudeTargets = listOf(target)
                    )
                }
                ProviderType.ANTIGRAVITY,
                ProviderType.ANTIGRAVITY_CLI,
                ProviderType.ANTIGRAVITY_PYTHON,
                ProviderType.COPILOT -> cur.copy(activeProvider = type.wireId)
                ProviderType.NONE -> cur.copy(activeProvider = "")
            }
        }
    }

    /**
     * Sets the system prompt override on the underlying [AiChatContainer] session builder.
     */
    fun systemPrompt(prompt: String) {
        container.systemPrompt = prompt
    }

    /**
     * Sets the placeholder hint displayed in the chat prompt input composer.
     */
    fun promptPlaceholder(placeholder: String) {
        container.promptPlaceholder = placeholder
    }

    /**
     * Sets the initial markdown welcome message shown when the chat session is empty or cleared.
     */
    fun welcomeMessage(markdown: String) {
        container.welcomeMessageMarkdown = markdown
        if (session.messages.isEmpty() && container.getTimelineEntries().isEmpty()) {
            container.resetToWelcomeMessage()
        }
    }

    /**
     * Configures the default reasoning level, Fast Send toggle, and reasoning controls visibility.
     */
    fun reasoning(
        level: AiReasoningLevel = AiReasoningLevel.MEDIUM,
        fastSend: Boolean = false,
        showControls: Boolean = true
    ) {
        container.showReasoningControls = showControls
        container.activeReasoningLevel = level
        container.reasoningControls.isFastSendEnabled = fastSend
    }

    /**
     * Appends a quick-action starter prompt chip to the chat container's toolbar.
     */
    fun quickPrompt(
        id: String,
        label: String,
        prompt: String,
        icon: String? = null,
        reasoningMode: AiReasoningMode? = null
    ) {
        val displayLabel = if (!icon.isNullOrBlank()) "$icon $label" else label
        val updated = container.getQuickPromptChips().toMutableList()
        updated.add(
            AiQuickPromptChip(
                label = displayLabel,
                prompt = prompt,
                tooltip = null,
                reasoningMode = reasoningMode
            )
        )
        container.setQuickPromptChips(updated)
    }

    /**
     * Convenience overload to append a quick-action starter prompt chip using label and prompt text.
     */
    fun quickPrompt(
        label: String,
        prompt: String,
        tooltip: String? = null,
        reasoningMode: AiReasoningMode? = null
    ) {
        val updated = container.getQuickPromptChips().toMutableList()
        updated.add(
            AiQuickPromptChip(
                label = label,
                prompt = prompt,
                tooltip = tooltip,
                reasoningMode = reasoningMode
            )
        )
        container.setQuickPromptChips(updated)
    }

    /**
     * Registers a callable AI tool with JSON Schema parameters into the session's tool registry.
     */
    fun tool(
        name: String,
        description: String,
        parametersJsonSchema: String = """{"type":"object","properties":{}}""",
        handler: suspend (BinaryValue) -> String = { """{"status":"ok"}""" }
    ) {
        val parsed = BinaryObjectCodec.jsonToValue(parametersJsonSchema)
        val props = parsed["properties"]?.mapEntries ?: emptyMap()
        val required = parsed["required"]?.arrayElements?.mapNotNull { it.asString() }
        container.registerSimpleTool(
            name = name,
            description = description,
            parameters = OpenAiToolFunctionParameters(
                type = parsed["type"]?.asString() ?: "object",
                properties = props,
                required = required
            ),
            executor = { args, _ -> handler(args) }
        )
    }

    /**
     * Registers a structured [AbstractAiTool] with live and completed status labels.
     */
    fun aiTool(tool: AbstractAiTool<Unit>) {
        container.registerAiTool(tool)
    }

    /**
     * Copies all tools and structured AI tools from [registry] into the container's session.
     */
    fun tools(registry: ContextualToolRegistry<Unit>) {
        for (aiTool in registry.getAllAiTools()) {
            container.registerAiTool(aiTool)
        }
        val aiNames = registry.getAllAiTools().map { it.name }.toSet()
        for (stdTool in registry.getAllTools()) {
            if (stdTool.name !in aiNames) {
                container.registerTool(stdTool)
            }
        }
    }

    /**
     * Registers a callback invoked when the user clicks the AI Provider settings button.
     */
    fun onOpenProviderSettings(handler: () -> Unit) {
        container.onOpenProviderSettings = handler
    }

    /**
     * Registers a callback invoked when the user clicks the Tools catalog inspector button.
     */
    fun onOpenToolsInspector(handler: () -> Unit) {
        container.onOpenToolsCatalog = handler
    }

    /**
     * Registers a callback invoked when the conversation history is cleared.
     */
    fun onClearConversation(handler: () -> Unit) {
        container.clearChatButton.setOnClick {
            container.resetToWelcomeMessage()
            handler()
        }
    }

    /**
     * Registers a callback invoked whenever an assistant turn finishes executing.
     */
    fun onPromptExecuted(handler: (AiChatMessage?) -> Unit) {
        container.onPromptExecutedCallback = handler
    }

    /**
     * Applies inline CSS component styles (`ComponentStyle`) to the [AiChatContainer].
     */
    fun style(block: (@GenericUiDslMarker ComponentStyle).() -> Unit) {
        container.style.block()
    }

    /**
     * Applies Bootstrap 5 design-system utilities (`ComponentBootstrap`) to the [AiChatContainer].
     */
    fun bootstrap(block: (@GenericUiDslMarker ComponentBootstrap).() -> Unit) {
        container.bootstrap.block()
    }
}

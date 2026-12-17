package com.nexustools.genericui.ext.aichat

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.ToggleButton
import com.nexustools.genericui.component.feedback.Alert
import com.nexustools.genericui.component.form.Select
import com.nexustools.genericui.component.form.TextField
import com.nexustools.genericui.component.layout.Divider
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.ScrollView
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.providers.AiReasoningLevel
import com.nexustools.knode.aitooling.providers.AiReasoningMode
import com.nexustools.knode.aitooling.providers.AiStreamClientHostContext
import com.nexustools.knode.aitooling.providers.LmStudioAiClient
import com.nexustools.knode.aitooling.session.AiLiveChatSession
import com.nexustools.knode.aitooling.session.AiLiveChatSessionListener
import com.nexustools.knode.aitooling.session.AiProviderSelectOptions
import com.nexustools.knode.aitooling.tools.AbstractAiTool
import com.nexustools.knode.aitooling.tools.ContextualToolRegistry
import com.nexustools.knode.aitooling.tools.OpenAiToolFunctionParameters
import com.nexustools.knode.aitooling.tools.Tool
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Complete cross-platform AI Chat UI container built on `knode`'s [AiLiveChatSession] and
 * [AiProviderProfile], featuring:
 * - Single-placement window `TitleBar` action binding (`bindHeaderActionsToTitleBar`)
 * - Live connection status badge and "Configure AI provider" CTA opening [AiProviderSetupModal]
 * - Quick-action starter prompt chips ([AiQuickPromptChip])
 * - Streaming timeline ([AiChatMessageView]) with collapsible [AiChatReasoningAccordion],
 *   live [AiChatToolCallCard] partial-JSON pills, and decoded `previewBase64` snapshots
 * - Composer with [AiReasoningControls] (Fast Send toggle + reasoning level dropdown),
 *   Fast Send (`➡️`), Brain Send (`🧠`), and Stop (`⏹`) controls
 */
class AiChatContainer private constructor(
    val session: AiLiveChatSession<*>,
    val profile: AiProviderProfile?,
    private val unitToolRegistry: ContextualToolRegistry<Unit>?,
    val googleOAuthCredentials: GoogleOAuthClientCredentials?,
    width: Int,
    height: Int,
    var codeBlockRenderer: AiChatCodeBlockRenderer,
    promptPlaceholder: String,
    private val promptHolder: MutableSystemPromptHolder
) : VStack() {

    private class MutableSystemPromptHolder(
        var text: String? = null
    )

    private class UnitSessionBundle(
        val session: AiLiveChatSession<Unit>,
        val promptHolder: MutableSystemPromptHolder
    )

    private constructor(
        bundle: UnitSessionBundle,
        profile: AiProviderProfile,
        unitToolRegistry: ContextualToolRegistry<Unit>,
        googleOAuthCredentials: GoogleOAuthClientCredentials?,
        width: Int,
        height: Int,
        codeBlockRenderer: AiChatCodeBlockRenderer,
        promptPlaceholder: String
    ) : this(
        session = bundle.session,
        profile = profile,
        unitToolRegistry = unitToolRegistry,
        googleOAuthCredentials = googleOAuthCredentials,
        width = width,
        height = height,
        codeBlockRenderer = codeBlockRenderer,
        promptPlaceholder = promptPlaceholder,
        promptHolder = bundle.promptHolder
    )

    constructor(
        session: AiLiveChatSession<*>,
        profile: AiProviderProfile? = null,
        googleOAuthCredentials: GoogleOAuthClientCredentials? = null,
        width: Int = 720,
        height: Int = 800,
        codeBlockRenderer: AiChatCodeBlockRenderer = AiChatExtension.codeBlockRenderer,
        promptPlaceholder: String = DEFAULT_PROMPT_PLACEHOLDER
    ) : this(
        session = session,
        profile = profile,
        unitToolRegistry = null,
        googleOAuthCredentials = googleOAuthCredentials,
        width = width,
        height = height,
        codeBlockRenderer = codeBlockRenderer,
        promptPlaceholder = promptPlaceholder,
        promptHolder = MutableSystemPromptHolder()
    )

    constructor(
        profile: AiProviderProfile = AiProviderProfile(
            profileId = DEFAULT_PROFILE_ID,
            appName = GenericUI.applicationName
        ),
        toolRegistry: ContextualToolRegistry<Unit> = ContextualToolRegistry(),
        googleOAuthCredentials: GoogleOAuthClientCredentials? = null,
        width: Int = 720,
        height: Int = 800,
        codeBlockRenderer: AiChatCodeBlockRenderer = AiChatExtension.codeBlockRenderer,
        promptPlaceholder: String = DEFAULT_PROMPT_PLACEHOLDER,
        systemPromptBuilder: ((AiStreamClientHostContext, AiReasoningMode) -> String)? = null
    ) : this(
        bundle = createUnitSessionBundle(
            profile = profile,
            toolRegistry = toolRegistry,
            externalPromptBuilder = systemPromptBuilder
        ),
        profile = profile,
        unitToolRegistry = toolRegistry,
        googleOAuthCredentials = googleOAuthCredentials,
        width = width,
        height = height,
        codeBlockRenderer = codeBlockRenderer,
        promptPlaceholder = promptPlaceholder
    )

    private val asyncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val headerToolbar: HStack = HStack(gap = SpacingScale.S1)
    val connectionStatusBar: HStack = HStack(gap = SpacingScale.S1)
    val unconfiguredBanner: HStack = HStack(gap = SpacingScale.S2).apply {
        addClass("ai-chat-unconfigured-banner")
        bootstrap.alignItems = AlignItems.CENTER
        isVisible = false
    }
    val unconfiguredAlert: Alert = Alert(
        message = "AI provider is not configured. Configure a provider and credentials to start chatting.",
        type = BootstrapType.WARNING,
        dismissible = false
    )
    val configureProviderButton: Button = Button(
        text = "Configure AI provider",
        type = BootstrapType.PRIMARY,
        size = BootstrapSize.SM
    )

    val quickChipsToolbar: HStack = HStack(gap = SpacingScale.S1)
    val messageScrollView: ScrollView = ScrollView()
    private val messageListColumn: VStack = VStack(gap = SpacingScale.S1)
    val composerToolbar: HStack = HStack(gap = SpacingScale.S1).apply {
        bootstrap.alignItems = AlignItems.CENTER
    }

    val connectionStatusBadge: Text = Text()
    val providerSettingsButton: Button = Button("⚙️ AI Provider", BootstrapType.SECONDARY, BootstrapSize.SM)
    val toolsCatalogButton: Button = Button("🧰 Tools", BootstrapType.SECONDARY, BootstrapSize.SM)
    val clearChatButton: Button = Button("🗑️ Clear", BootstrapType.DANGER, BootstrapSize.SM)

    val promptInput: TextField = TextField(placeholder = promptPlaceholder)
    var promptPlaceholder: String = promptPlaceholder
        set(value) {
            field = value
            promptInput.placeholder = value
        }

    val reasoningControls: AiReasoningControls = AiReasoningControls(
        initialLevel = session.selectedReasoningLevel
    )
    val fastSendToggle: ToggleButton
        get() = reasoningControls.fastSendToggle
    val reasoningLevelSelect: Select
        get() = reasoningControls.reasoningLevelSelect

    val fastSendButton: Button = Button("➡️", BootstrapType.PRIMARY, BootstrapSize.SM)
    val brainSendButton: Button = Button(
        text = formatBrainButtonLabel(session.selectedReasoningLevel),
        type = BootstrapType.INFO,
        size = BootstrapSize.SM
    )
    val stopButton: Button = Button("⏹", BootstrapType.DANGER, BootstrapSize.SM)

    var activeReasoningLevel: AiReasoningLevel
        get() = session.selectedReasoningLevel
        set(value) {
            session.selectReasoningLevel(value)
            reasoningControls.selectedReasoningLevel = value
            brainSendButton.text = formatBrainButtonLabel(value)
            refreshToolbarSummary()
        }

    var showReasoningControls: Boolean = true
        set(value) {
            field = value
            reasoningControls.isVisible = value
            brainSendButton.isVisible = value
            refreshToolbarSummary()
        }

    var systemPrompt: String?
        get() = promptHolder.text
        set(value) {
            promptHolder.text = value
        }

    var welcomeMessageMarkdown: String = ""
    private val quickPromptChips = mutableListOf<AiQuickPromptChip>()

    var onOpenProviderSettings: (() -> Unit)? = null
    var onOpenToolsCatalog: (() -> Unit)? = null
    var onPromptExecutedCallback: ((AiChatMessage?) -> Unit)? = null
    var onSetupModalCreated: ((AiProviderSetupModal) -> Unit)? = null

    var activeSetupModal: AiProviderSetupModal? = null
        private set

    var draftPromptText: String = ""
        get() = promptInput.value.ifEmpty { field }
        set(value) {
            field = value
            if (promptInput.value != value) {
                promptInput.value = value
            }
        }

    private val timelineEntries = mutableListOf<AiChatTimelineEntry>()
    private val messageViews = mutableListOf<AiChatMessageView>()
    private var currentAssistantIndex: Int? = null
    private var entrySeq: Long = 0L

    val isProviderConfigured: Boolean
        get() = profile?.isConfigReady()
            ?: (session.aiClient.getConfig().activeProvider?.trim()?.isNotEmpty() == true)

    init {
        AiChatExtension.ensureStyleSheetRegistered()
        addClass("ai-chat-container")
        style.width = CssLength.px(width)
        style.height = CssLength.px(height)

        configureProviderButton.setOnClick {
            openProviderSetupModal()
        }
        unconfiguredBanner.addChild(unconfiguredAlert, weight = 1f)
        unconfiguredBanner.addChild(configureProviderButton)

        providerSettingsButton.setOnClick {
            val customHandler = onOpenProviderSettings
            if (customHandler != null) {
                customHandler()
            } else {
                openProviderSetupModal()
            }
        }

        toolsCatalogButton.setOnClick {
            val customHandler = onOpenToolsCatalog
            if (customHandler != null) {
                customHandler()
            } else {
                appendToolsCatalogMessage()
            }
        }

        clearChatButton.setOnClick {
            resetToWelcomeMessage()
        }

        headerToolbar.addChild(providerSettingsButton)
        headerToolbar.addChild(toolsCatalogButton)
        headerToolbar.addChild(clearChatButton)

        connectionStatusBar.addChild(connectionStatusBadge)

        promptInput.onValueChanged = { text ->
            draftPromptText = text
        }
        promptInput.onSubmit = { text ->
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                submitPromptAsync(trimmed, reasoningControls.effectiveReasoningMode)
            }
        }

        reasoningControls.onReasoningLevelChanged = { level ->
            session.selectReasoningLevel(level)
            brainSendButton.text = formatBrainButtonLabel(level)
            refreshToolbarSummary()
        }

        fastSendButton.setOnClick {
            val text = draftPromptText.trim()
            if (text.isNotEmpty()) {
                submitPromptAsync(text, AiReasoningMode.NONE)
            }
        }

        brainSendButton.setOnClick {
            val text = draftPromptText.trim()
            if (text.isNotEmpty()) {
                submitPromptAsync(text, AiReasoningMode.fromLevel(activeReasoningLevel))
            } else {
                activeReasoningLevel = when (activeReasoningLevel) {
                    AiReasoningLevel.LOW -> AiReasoningLevel.MEDIUM
                    AiReasoningLevel.MEDIUM -> AiReasoningLevel.MAX
                    AiReasoningLevel.MAX -> AiReasoningLevel.LOW
                }
            }
        }

        stopButton.isVisible = false
        stopButton.setOnClick {
            session.abortActiveStream()
            stopButton.isVisible = false
            refreshToolbarSummary()
        }

        composerToolbar.addChild(promptInput, weight = 1f)
        composerToolbar.addChild(reasoningControls)
        composerToolbar.addChild(fastSendButton)
        composerToolbar.addChild(brainSendButton)
        composerToolbar.addChild(stopButton)

        messageScrollView.addChild(messageListColumn)

        addChild(headerToolbar)
        addChild(connectionStatusBar)
        addChild(unconfiguredBanner)
        addChild(quickChipsToolbar)
        addChild(Divider())
        addChild(messageScrollView, weight = 1f)
        addChild(Divider())
        addChild(composerToolbar)

        attachSessionListener()
        syncInitialHistory()
        refreshToolbarSummary()
    }

    var boundHeaderTitleBar: TitleBar? = null
        private set

    val areHeaderActionsInTitleBar: Boolean
        get() = boundHeaderTitleBar != null

    val headerActionButtons: List<Button>
        get() = listOf(providerSettingsButton, toolsCatalogButton, clearChatButton)

    fun bindHeaderActionsToTitleBar(
        titleBar: TitleBar,
        capabilities: TitleCapabilities = TitleCapabilities()
    ): Boolean {
        if (!capabilities.canEmbedComponentsInTitleBar) {
            unbindHeaderActionsFromTitleBar(titleBar)
            return false
        }

        val previous = boundHeaderTitleBar
        if (previous != null && previous !== titleBar) {
            removeHeaderActionsFrom(previous)
        }

        for (button in headerActionButtons) {
            headerToolbar.removeChild(button)
        }
        if (headerToolbar.children.isEmpty()) {
            headerToolbar.isVisible = false
        }

        titleBar.setHostEmbedsComponents(true)
        val buttons: List<AbstractComponent> = headerActionButtons
        val alreadyPlaced = when {
            capabilities.supportsTrailingComponents -> titleBar.trailingComponents
            capabilities.supportsLeadingComponents -> titleBar.leadingComponents
            else -> titleBar.centerComponents
        }
        val placedInOtherSlot = (titleBar.leadingComponents + titleBar.centerComponents + titleBar.trailingComponents)
            .count { comp -> buttons.any { it === comp } } != alreadyPlaced.count { comp -> buttons.any { it === comp } }
        val inExpectedOrder = alreadyPlaced.filter { comp -> buttons.any { it === comp } }
            .let { placed -> placed.size == buttons.size && placed.indices.all { placed[it] === buttons[it] } }
        if (placedInOtherSlot || !inExpectedOrder) {
            removeHeaderActionsFrom(titleBar)
            titleBar.setHostEmbedsComponents(true)
            for (button in buttons) {
                when {
                    capabilities.supportsTrailingComponents -> titleBar.addTrailing(button)
                    capabilities.supportsLeadingComponents -> titleBar.addLeading(button)
                    else -> titleBar.addCenter(button)
                }
            }
        }
        for (button in headerActionButtons) {
            button.mountedInTitleBar = true
            button.setAttribute("data-mounted-in-titlebar", "true")
        }
        boundHeaderTitleBar = titleBar
        return true
    }

    fun unbindHeaderActionsFromTitleBar(titleBar: TitleBar? = boundHeaderTitleBar) {
        if (titleBar != null) {
            removeHeaderActionsFrom(titleBar)
        }
        val previous = boundHeaderTitleBar
        if (previous != null && previous !== titleBar) {
            removeHeaderActionsFrom(previous)
        }
        boundHeaderTitleBar = null

        val buttons = headerActionButtons
        for (button in buttons) {
            button.mountedInTitleBar = false
            button.removeAttribute("data-mounted-in-titlebar")
        }
        val alreadyInOrder = headerToolbar.children.size >= buttons.size &&
            buttons.indices.all { headerToolbar.children[it] === buttons[it] }
        if (!alreadyInOrder) {
            for (button in buttons) {
                headerToolbar.removeChild(button)
            }
            buttons.forEachIndexed { index, button ->
                headerToolbar.addChild(button, index)
            }
        }
        if (!headerToolbar.isVisible) {
            headerToolbar.isVisible = true
        }
    }

    private fun removeHeaderActionsFrom(titleBar: TitleBar) {
        val buttons: List<AbstractComponent> = headerActionButtons
        val isHeaderAction: (AbstractComponent) -> Boolean = { comp -> buttons.any { it === comp } }
        val leading = titleBar.leadingComponents.toList()
        val center = titleBar.centerComponents.toList()
        val trailing = titleBar.trailingComponents.toList()
        val allExisting = leading + center + trailing
        if (allExisting.none(isHeaderAction)) {
            for (button in buttons) {
                button.mountedInTitleBar = false
                button.removeAttribute("data-mounted-in-titlebar")
            }
            return
        }
        val wasEmbedding = allExisting.any { it.mountedInTitleBar }
        titleBar.clearComponents()
        titleBar.setHostEmbedsComponents(wasEmbedding)
        leading.filterNot(isHeaderAction).forEach { titleBar.addLeading(it) }
        center.filterNot(isHeaderAction).forEach { titleBar.addCenter(it) }
        trailing.filterNot(isHeaderAction).forEach { titleBar.addTrailing(it) }
        for (button in buttons) {
            button.mountedInTitleBar = false
            button.removeAttribute("data-mounted-in-titlebar")
            if (button.parent != null && button.parent !== headerToolbar) {
                (button.parent as? AbstractContainer)?.removeChild(button)
            }
        }
    }

    fun getMessageViews(): List<AiChatMessageView> = messageViews.toList()

    fun getTimelineEntries(): List<AiChatTimelineEntry> = timelineEntries.toList()

    fun getQuickPromptChips(): List<AiQuickPromptChip> = quickPromptChips.toList()

    fun setQuickPromptChips(chips: List<AiQuickPromptChip>) {
        quickPromptChips.clear()
        quickPromptChips.addAll(chips)
        quickChipsToolbar.clearChildren()
        for (chip in chips) {
            val chipBtn = Button(chip.label, BootstrapType.SECONDARY, BootstrapSize.SM).apply {
                tooltipText = chip.tooltip
                setOnClick {
                    val mode = chip.reasoningMode ?: reasoningControls.effectiveReasoningMode
                    submitPromptAsync(chip.prompt, mode)
                }
            }
            quickChipsToolbar.addChild(chipBtn)
        }
    }

    fun registerTool(tool: Tool<Unit>) {
        val registry = unitToolRegistry ?: throw GenericUiException(
            "Cannot register Unit-scoped tool '${tool.name}' on an AiChatContainer with an external typed session."
        )
        registry.registerTool(tool)
        refreshToolbarSummary()
    }

    fun registerAiTool(aiTool: AbstractAiTool<Unit>) {
        val registry = unitToolRegistry ?: throw GenericUiException(
            "Cannot register Unit-scoped AI tool '${aiTool.name}' on an AiChatContainer with an external typed session."
        )
        registry.registerAiTool(aiTool)
        refreshToolbarSummary()
    }

    fun registerSimpleTool(
        name: String,
        description: String,
        parameters: OpenAiToolFunctionParameters = OpenAiToolFunctionParameters(),
        executor: suspend (BinaryValue, Unit?) -> String
    ) {
        registerTool(
            Tool(
                name = name,
                description = description,
                jsonSchema = parameters.toBinaryValue(),
                executor = executor
            )
        )
    }

    fun resetToWelcomeMessage() {
        session.clearConversation()
        val welcome = welcomeMessageMarkdown
        GenericUI.runOnUiThread {
            if (welcome.isNotBlank()) {
                appendTimelineEntry(
                    AiChatTimelineEntry(
                        id = "welcome_assistant",
                        role = AiChatRole.ASSISTANT,
                        content = welcome,
                        modelName = session.aiClient.getModelName()
                    )
                )
            }
            refreshToolbarSummary()
        }
    }

    fun appendToolsCatalogMessage() {
        val tools = session.toolRegistry.getAllTools()
        val body = buildString {
            appendLine("### 🧰 Registered Tools (${tools.size} Ready)")
            if (tools.isEmpty()) {
                appendLine("No tools currently registered.")
            } else {
                for (tool in tools) {
                    appendLine("- **`${tool.name}`** — ${tool.description}")
                }
            }
        }.trim()
        GenericUI.runOnUiThread {
            appendTimelineEntry(
                AiChatTimelineEntry(
                    id = nextEntryId("tools_catalog"),
                    role = AiChatRole.ASSISTANT,
                    content = body,
                    modelName = session.aiClient.getModelName()
                )
            )
        }
    }

    fun openProviderSetupModal(): AiProviderSetupModal {
        val targetProfile = profile ?: throw GenericUiException(
            "AiChatContainer has no AiProviderProfile bound for interactive setup."
        )
        val modal = AiProviderSetupModal(
            profile = targetProfile,
            googleOAuthCredentials = googleOAuthCredentials,
            closeOnSave = true,
            onSaved = { saved ->
                activeReasoningLevel = saved.defaultReasoningLevel
                refreshToolbarSummary()
            }
        )
        activeSetupModal = modal
        onSetupModalCreated?.invoke(modal)
        modal.open()
        return modal
    }

    suspend fun refreshConfigurationState(): Boolean {
        val configured = profile?.isConfigured() ?: isProviderConfigured
        GenericUI.withUiThread {
            refreshToolbarSummary()
        }
        return configured
    }

    fun submitPromptAsync(
        promptText: String = draftPromptText,
        reasoningMode: AiReasoningMode = reasoningControls.effectiveReasoningMode
    ) {
        val text = promptText.trim()
        if (text.isEmpty() || session.isStreaming) return
        draftPromptText = ""
        promptInput.value = ""
        asyncScope.launch {
            val result = submitPrompt(text, reasoningMode)
            GenericUI.runOnUiThread {
                onPromptExecutedCallback?.invoke(result)
            }
        }
    }

    suspend fun submitPrompt(
        promptText: String = draftPromptText,
        reasoningMode: AiReasoningMode = reasoningControls.effectiveReasoningMode
    ): AiChatMessage? {
        val text = promptText.trim()
        if (text.isEmpty() || session.isStreaming) return null
        GenericUI.withUiThread {
            draftPromptText = ""
            promptInput.value = ""
        }

        if (!isProviderConfigured && LmStudioAiClient.customStreamHandler == null) {
            GenericUI.withUiThread {
                refreshToolbarSummary()
                appendTimelineEntry(
                    AiChatTimelineEntry(
                        id = nextEntryId("unconfigured"),
                        role = AiChatRole.SYSTEM,
                        content = "⚠️ **AI provider is not configured.** Click **Configure AI provider** above to choose a provider and configure credentials.",
                        isError = true
                    )
                )
            }
            return null
        }

        session.sendMessage(reasoningMode = reasoningMode, text = text)
        return session.messages.lastOrNull()
    }

    fun refreshToolbarSummary() {
        val configured = isProviderConfigured
        unconfiguredBanner.isVisible = !configured

        val toolCount = session.toolRegistry.getAllAiTools().size.let { aiCount ->
            if (aiCount > 0) aiCount else session.toolRegistry.getAllTools().size
        }

        if (!configured) {
            connectionStatusBadge.text = "🔌 Provider Not Configured • $toolCount Tools Ready"
            return
        }

        val activeId = session.aiClient.getConfig().activeProvider?.trim().orEmpty()
        val selectLabel = AiProviderSelectOptions.list().firstOrNull { it.value == activeId }?.label
        val baseBadge = session.getConnectionBadgeText()
        connectionStatusBadge.text = if (selectLabel != null && !baseBadge.contains(session.aiClient.getProviderDisplayName())) {
            "🔌 $selectLabel (${session.aiClient.getModelName()}) • $toolCount Tools Ready"
        } else {
            baseBadge
        }
    }

    private fun attachSessionListener() {
        val previousListener = session.listener
        session.listener = object : AiLiveChatSessionListener {
            override fun onUserMessage(text: String, reasoningMode: String) {
                previousListener?.onUserMessage(text, reasoningMode)
                GenericUI.runOnUiThread {
                    currentAssistantIndex = null
                    appendTimelineEntry(
                        AiChatTimelineEntry(
                            id = nextEntryId("user"),
                            role = AiChatRole.USER,
                            content = text,
                            reasoningMode = reasoningMode
                        )
                    )
                }
            }

            override fun onReasoningUpdated(
                thinkingText: String,
                reasoningMode: String,
                isFinished: Boolean
            ) {
                previousListener?.onReasoningUpdated(thinkingText, reasoningMode, isFinished)
                GenericUI.runOnUiThread {
                    val idx = ensureCurrentAssistantEntryIndex()
                    val current = timelineEntries[idx]
                    updateTimelineEntry(
                        idx,
                        current.copy(
                            reasoningText = thinkingText,
                            reasoningMode = reasoningMode,
                            isReasoningStreaming = !isFinished
                        )
                    )
                }
            }

            override fun onAssistantTextUpdated(visibleReplyText: String, rawText: String) {
                previousListener?.onAssistantTextUpdated(visibleReplyText, rawText)
                GenericUI.runOnUiThread {
                    val idx = ensureCurrentAssistantEntryIndex()
                    val current = timelineEntries[idx]
                    updateTimelineEntry(
                        idx,
                        current.copy(
                            content = visibleReplyText,
                            rawContent = rawText
                        )
                    )
                }
            }

            override fun onToolStarted(toolCallId: String, toolName: String) {
                previousListener?.onToolStarted(toolCallId, toolName)
                GenericUI.runOnUiThread {
                    val idx = ensureCurrentAssistantEntryIndex()
                    val current = timelineEntries[idx]
                    val updatedCalls = current.toolCalls.toMutableList()
                    if (updatedCalls.none { it.id == toolCallId }) {
                        updatedCalls.add(
                            AiChatToolCallInfo(
                                id = toolCallId,
                                name = toolName,
                                status = AiToolCallStatus.STREAMING_ARGS,
                                statusLabel = if (toolName.isNotBlank()) "Running $toolName..." else "Starting tool..."
                            )
                        )
                    }
                    updateTimelineEntry(idx, current.copy(toolCalls = updatedCalls))
                }
            }

            override fun onToolUpdated(
                toolCallId: String,
                toolName: String,
                liveLabel: String,
                partialArgs: BinaryValue,
                rawArgs: String
            ) {
                previousListener?.onToolUpdated(toolCallId, toolName, liveLabel, partialArgs, rawArgs)
                GenericUI.runOnUiThread {
                    val idx = ensureCurrentAssistantEntryIndex()
                    val current = timelineEntries[idx]
                    val updatedCalls = upsertToolCall(
                        calls = current.toolCalls,
                        toolCallId = toolCallId
                    ) { existing ->
                        existing.copy(
                            name = toolName.ifBlank { existing.name },
                            rawArgs = rawArgs.ifBlank { existing.rawArgs },
                            partialArgs = partialArgs,
                            status = AiToolCallStatus.STREAMING_ARGS,
                            statusLabel = liveLabel
                        )
                    }
                    updateTimelineEntry(idx, current.copy(toolCalls = updatedCalls))
                }
            }

            override fun onToolCompleted(
                toolCallId: String,
                toolName: String,
                args: BinaryValue,
                result: Any?,
                completedLabel: String,
                previewBase64: String?
            ) {
                previousListener?.onToolCompleted(toolCallId, toolName, args, result, completedLabel, previewBase64)
                val serializedResult = formatToolResult(result)
                GenericUI.runOnUiThread {
                    val idx = ensureCurrentAssistantEntryIndex()
                    val current = timelineEntries[idx]
                    val updatedCalls = upsertToolCall(
                        calls = current.toolCalls,
                        toolCallId = toolCallId
                    ) { existing ->
                        existing.copy(
                            name = toolName.ifBlank { existing.name },
                            partialArgs = args,
                            status = AiToolCallStatus.COMPLETED,
                            statusLabel = completedLabel,
                            resultText = serializedResult,
                            previewBase64 = previewBase64
                        )
                    }
                    updateTimelineEntry(idx, current.copy(toolCalls = updatedCalls))
                }
            }

            override fun onToolFailed(toolCallId: String, toolName: String, errorMessage: String) {
                previousListener?.onToolFailed(toolCallId, toolName, errorMessage)
                GenericUI.runOnUiThread {
                    val idx = ensureCurrentAssistantEntryIndex()
                    val current = timelineEntries[idx]
                    val updatedCalls = upsertToolCall(
                        calls = current.toolCalls,
                        toolCallId = toolCallId
                    ) { existing ->
                        existing.copy(
                            name = toolName.ifBlank { existing.name },
                            status = AiToolCallStatus.FAILED,
                            statusLabel = "Failed: $errorMessage",
                            errorMessage = errorMessage
                        )
                    }
                    updateTimelineEntry(idx, current.copy(toolCalls = updatedCalls))
                }
            }

            override fun onError(providerDisplayName: String, message: String) {
                previousListener?.onError(providerDisplayName, message)
                GenericUI.runOnUiThread {
                    appendTimelineEntry(
                        AiChatTimelineEntry(
                            id = nextEntryId("error"),
                            role = AiChatRole.SYSTEM,
                            content = "⚠️ **$providerDisplayName Error:** $message",
                            isError = true
                        )
                    )
                }
            }

            override fun onStatusChanged(status: String) {
                previousListener?.onStatusChanged(status)
                GenericUI.runOnUiThread {
                    refreshToolbarSummary()
                }
            }

            override fun onStreamingChanged(isStreaming: Boolean) {
                previousListener?.onStreamingChanged(isStreaming)
                GenericUI.runOnUiThread {
                    stopButton.isVisible = isStreaming
                    if (!isStreaming) {
                        val idx = currentAssistantIndex
                        if (idx != null && idx in timelineEntries.indices) {
                            val current = timelineEntries[idx]
                            updateTimelineEntry(
                                idx,
                                current.copy(
                                    isStreaming = false,
                                    isReasoningStreaming = false
                                )
                            )
                        }
                        currentAssistantIndex = null
                    }
                    refreshToolbarSummary()
                }
            }

            override fun onCleared() {
                previousListener?.onCleared()
                GenericUI.runOnUiThread {
                    timelineEntries.clear()
                    messageViews.clear()
                    messageListColumn.clearChildren()
                    currentAssistantIndex = null
                    refreshToolbarSummary()
                }
            }
        }
    }

    private fun syncInitialHistory() {
        for (msg in session.messages) {
            appendTimelineEntry(
                AiChatTimelineEntry.fromMessage(
                    message = msg,
                    id = nextEntryId(msg.role)
                )
            )
        }
    }

    private fun ensureCurrentAssistantEntryIndex(): Int {
        val existingIdx = currentAssistantIndex
        if (existingIdx != null && existingIdx in timelineEntries.indices) {
            val existing = timelineEntries[existingIdx]
            val allToolsFinished = existing.toolCalls.isNotEmpty() && existing.toolCalls.all {
                it.status == AiToolCallStatus.COMPLETED || it.status == AiToolCallStatus.FAILED
            }
            if (!allToolsFinished) {
                return existingIdx
            }
            if (existing.isStreaming || existing.isReasoningStreaming) {
                updateTimelineEntry(
                    existingIdx,
                    existing.copy(isStreaming = false, isReasoningStreaming = false)
                )
            }
        }
        val created = AiChatTimelineEntry(
            id = nextEntryId("assistant"),
            role = AiChatRole.ASSISTANT,
            isStreaming = true,
            modelName = session.aiClient.getModelName()
        )
        appendTimelineEntry(created)
        val idx = timelineEntries.lastIndex
        currentAssistantIndex = idx
        return idx
    }

    private fun upsertToolCall(
        calls: List<AiChatToolCallInfo>,
        toolCallId: String,
        transform: (AiChatToolCallInfo) -> AiChatToolCallInfo
    ): List<AiChatToolCallInfo> {
        val out = calls.toMutableList()
        val idx = out.indexOfFirst { it.id == toolCallId }
        if (idx >= 0) {
            out[idx] = transform(out[idx])
        } else {
            out.add(transform(AiChatToolCallInfo(id = toolCallId, name = "")))
        }
        return out
    }

    private fun appendTimelineEntry(entry: AiChatTimelineEntry) {
        timelineEntries.add(entry)
        val view = AiChatMessageView(entry, codeBlockRenderer = codeBlockRenderer)
        messageViews.add(view)
        messageListColumn.addChild(view)
        messageScrollView.scrollToBottom()
        refreshToolbarSummary()
    }

    private fun updateTimelineEntry(index: Int, updated: AiChatTimelineEntry) {
        if (index !in timelineEntries.indices) return
        timelineEntries[index] = updated
        messageViews[index].codeBlockRenderer = codeBlockRenderer
        messageViews[index].bindEntry(updated)
        messageScrollView.scrollToBottom()
    }

    private fun formatToolResult(result: Any?): String? = when (result) {
        null -> null
        is BinaryValue -> BinaryObjectCodec.valueToJson(result)
        is String -> result
        else -> result.toString()
    }

    private fun nextEntryId(prefix: String): String {
        entrySeq++
        return "${prefix}_$entrySeq"
    }

    override fun dispose() {
        if (isDisposed) return
        asyncScope.cancel()
        super.dispose()
    }

    companion object {
        const val DEFAULT_PROFILE_ID: String = AiProviderProfile.DEFAULT_PROFILE_ID
        const val DEFAULT_PROMPT_PLACEHOLDER: String =
            "Ask a question or enter a prompt... (Enter to send)"

        private fun formatBrainButtonLabel(level: AiReasoningLevel): String = when (level) {
            AiReasoningLevel.LOW -> "🧠 Low"
            AiReasoningLevel.MEDIUM -> "🧠 Med"
            AiReasoningLevel.MAX -> "🧠 Max"
        }

        private fun createUnitSessionBundle(
            profile: AiProviderProfile,
            toolRegistry: ContextualToolRegistry<Unit>,
            externalPromptBuilder: ((AiStreamClientHostContext, AiReasoningMode) -> String)?
        ): UnitSessionBundle {
            val promptHolder = MutableSystemPromptHolder()
            val client = profile.createClient(
                toolsSchemaGetter = { toolRegistry.getOpenAiToolsSchema(Unit) },
                systemPromptBuilder = { ctx, mode ->
                    promptHolder.text
                        ?: externalPromptBuilder?.invoke(ctx, mode)
                        ?: "You are a helpful AI Assistant with full tool access. Reasoning mode: ${mode.wireValue}."
                }
            )
            val session = AiLiveChatSession(
                state = Unit,
                aiClient = client,
                toolRegistry = toolRegistry,
                defaultReasoningLevel = profile.currentConfig().defaultReasoningLevel
            )
            return UnitSessionBundle(session = session, promptHolder = promptHolder)
        }

        fun <TContext> createForProfile(
            profile: AiProviderProfile,
            state: TContext,
            toolRegistry: ContextualToolRegistry<TContext> = ContextualToolRegistry(),
            googleOAuthCredentials: GoogleOAuthClientCredentials? = null,
            width: Int = 720,
            height: Int = 800,
            codeBlockRenderer: AiChatCodeBlockRenderer = AiChatExtension.codeBlockRenderer,
            promptPlaceholder: String = DEFAULT_PROMPT_PLACEHOLDER,
            systemPromptBuilder: ((AiStreamClientHostContext, AiReasoningMode) -> String)? = null
        ): AiChatContainer {
            val promptHolder = MutableSystemPromptHolder()
            val client = profile.createClient(
                toolsSchemaGetter = { toolRegistry.getOpenAiToolsSchema(state) },
                systemPromptBuilder = { ctx, mode ->
                    promptHolder.text
                        ?: systemPromptBuilder?.invoke(ctx, mode)
                        ?: "You are a helpful AI Assistant with full tool access. Reasoning mode: ${mode.wireValue}."
                }
            )
            val liveSession = AiLiveChatSession(
                state = state,
                aiClient = client,
                toolRegistry = toolRegistry,
                defaultReasoningLevel = profile.currentConfig().defaultReasoningLevel
            )
            return AiChatContainer(
                session = liveSession,
                profile = profile,
                unitToolRegistry = null,
                googleOAuthCredentials = googleOAuthCredentials,
                width = width,
                height = height,
                codeBlockRenderer = codeBlockRenderer,
                promptPlaceholder = promptPlaceholder,
                promptHolder = promptHolder
            )
        }
    }
}

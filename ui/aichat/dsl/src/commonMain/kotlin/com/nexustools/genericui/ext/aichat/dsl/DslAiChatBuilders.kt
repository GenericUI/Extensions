package com.nexustools.genericui.ext.aichat.dsl

import com.nexustools.genericui.core.AbstractContainer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.aichat.AiChatContainer
import com.nexustools.genericui.ext.aichat.AiChatMessageView
import com.nexustools.genericui.ext.aichat.AiChatReasoningAccordion
import com.nexustools.genericui.ext.aichat.AiChatTimelineEntry
import com.nexustools.genericui.ext.aichat.AiChatToolCallCard
import com.nexustools.genericui.ext.aichat.AiChatToolCallInfo
import com.nexustools.genericui.ext.aichat.AiProviderProfile
import com.nexustools.genericui.ext.aichat.AiProviderSetupPanel
import com.nexustools.genericui.ext.aichat.GoogleOAuthClientCredentials
import com.nexustools.genericui.ext.dsl.GenericUiDslMarker
import com.nexustools.genericui.ext.schema.SchemaLayoutMode
import com.nexustools.knode.aitooling.providers.AiChatMessage
import com.nexustools.knode.aitooling.session.AiLiveChatSession

/**
 * In-place [AiChatContainer] builder configured via [AiChatDslConfigScope].
 */
fun AbstractContainer.aiChat(
    session: AiLiveChatSession<*>? = null,
    profile: AiProviderProfile? = null,
    profileId: String = AiChatContainer.DEFAULT_PROFILE_ID,
    appName: String = GenericUI.applicationName,
    googleOAuthCredentials: GoogleOAuthClientCredentials? = null,
    width: Int = 720,
    height: Int = 800,
    id: String? = null,
    classes: String? = null,
    block: (@GenericUiDslMarker AiChatDslConfigScope.() -> Unit)? = null
): AiChatContainer {
    val resolvedProfile = profile ?: if (session == null) {
        AiProviderProfile(profileId = profileId, appName = appName)
    } else {
        null
    }
    val chatContainer = if (session != null) {
        AiChatContainer(
            session = session,
            profile = resolvedProfile,
            googleOAuthCredentials = googleOAuthCredentials,
            width = width,
            height = height
        )
    } else {
        AiChatContainer(
            profile = resolvedProfile!!,
            googleOAuthCredentials = googleOAuthCredentials,
            width = width,
            height = height
        )
    }
    if (!classes.isNullOrBlank()) {
        chatContainer.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        chatContainer.id = id
    }
    if (block != null) {
        AiChatDslConfigScope(chatContainer).block()
    }
    addChild(chatContainer)
    return chatContainer
}

/**
 * Alias for [aiChat] that mounts and configures an [AiChatContainer].
 */
fun AbstractContainer.aiChatContainer(
    session: AiLiveChatSession<*>? = null,
    profile: AiProviderProfile? = null,
    profileId: String = AiChatContainer.DEFAULT_PROFILE_ID,
    appName: String = GenericUI.applicationName,
    googleOAuthCredentials: GoogleOAuthClientCredentials? = null,
    width: Int = 720,
    height: Int = 800,
    id: String? = null,
    classes: String? = null,
    block: (@GenericUiDslMarker AiChatDslConfigScope.() -> Unit)? = null
): AiChatContainer = aiChat(
    session = session,
    profile = profile,
    profileId = profileId,
    appName = appName,
    googleOAuthCredentials = googleOAuthCredentials,
    width = width,
    height = height,
    id = id,
    classes = classes,
    block = block
)

/**
 * In-place [AiChatMessageView] builder for rendering a single [AiChatMessage].
 */
fun AbstractContainer.aiChatMessageView(
    message: AiChatMessage,
    id: String? = null,
    classes: String? = null,
    block: (@GenericUiDslMarker AiChatMessageView.() -> Unit)? = null
): AiChatMessageView = aiChatMessageView(
    entry = AiChatTimelineEntry.fromMessage(message),
    id = id,
    classes = classes,
    block = block
)

/**
 * In-place [AiChatMessageView] builder for rendering a single [AiChatTimelineEntry].
 */
fun AbstractContainer.aiChatMessageView(
    entry: AiChatTimelineEntry,
    id: String? = null,
    classes: String? = null,
    block: (@GenericUiDslMarker AiChatMessageView.() -> Unit)? = null
): AiChatMessageView {
    val view = AiChatMessageView(entry = entry)
    if (!classes.isNullOrBlank()) {
        view.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        view.id = id
    }
    if (block != null) {
        view.block()
    }
    addChild(view)
    return view
}

/**
 * In-place [AiChatToolCallCard] builder for rendering a tool invocation and its optional preview/result.
 */
fun AbstractContainer.aiChatToolCallCard(
    toolCall: AiChatToolCallInfo,
    initiallyExpanded: Boolean = false,
    id: String? = null,
    classes: String? = null,
    block: (@GenericUiDslMarker AiChatToolCallCard.() -> Unit)? = null
): AiChatToolCallCard {
    val card = AiChatToolCallCard(
        toolCall = toolCall,
        initiallyExpanded = initiallyExpanded
    )
    if (!classes.isNullOrBlank()) {
        card.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        card.id = id
    }
    if (block != null) {
        card.block()
    }
    addChild(card)
    return card
}

/**
 * In-place [AiChatReasoningAccordion] builder for rendering collapsible chain-of-thought content.
 */
fun AbstractContainer.aiChatReasoningAccordion(
    reasoningText: String = "",
    isStreaming: Boolean = false,
    initiallyExpanded: Boolean = false,
    reasoningMode: String = "",
    id: String? = null,
    classes: String? = null,
    block: (@GenericUiDslMarker AiChatReasoningAccordion.() -> Unit)? = null
): AiChatReasoningAccordion {
    val accordion = AiChatReasoningAccordion(
        reasoningText = reasoningText,
        isStreaming = isStreaming,
        initiallyExpanded = initiallyExpanded,
        reasoningMode = reasoningMode
    )
    if (!classes.isNullOrBlank()) {
        accordion.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        accordion.id = id
    }
    if (block != null) {
        accordion.block()
    }
    addChild(accordion)
    return accordion
}

/**
 * In-place [AiProviderSetupPanel] builder rendering `AiToolingSettingsSchema` via `SchemaForm`.
 */
fun AbstractContainer.aiProviderSetupPanel(
    profile: AiProviderProfile,
    googleOAuthCredentials: GoogleOAuthClientCredentials? = null,
    layoutMode: SchemaLayoutMode = SchemaLayoutMode.STACKED,
    id: String? = null,
    classes: String? = null,
    block: (@GenericUiDslMarker AiProviderSetupPanel.() -> Unit)? = null
): AiProviderSetupPanel {
    val panel = AiProviderSetupPanel(
        profile = profile,
        googleOAuthCredentials = googleOAuthCredentials,
        layoutMode = layoutMode
    )
    if (!classes.isNullOrBlank()) {
        panel.addClass(classes)
    }
    if (!id.isNullOrBlank()) {
        panel.id = id
    }
    if (block != null) {
        panel.block()
    }
    addChild(panel)
    return panel
}

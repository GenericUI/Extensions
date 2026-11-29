package com.nexustools.genericui.ext.remote.protocol

/**
 * Synchronizes visibility, enabled/focus state, CSS classes, attributes, tooltip,
 * Bootstrap styling, computed CSS layout/visuals, and styled-component visuals.
 */
data class RemoteUpdateStyleMessage(
    val componentId: String,
    val customClasses: String = "",
    val visible: Boolean = true,
    val enabled: Boolean = true,
    val focusable: Boolean = true,
    val tooltipText: String? = null,
    val attributes: Map<String, String> = emptyMap(),
    val stylePayload: RemoteStylePayload? = null
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.UPDATE_STYLE
}

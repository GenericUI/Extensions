package com.nexustools.genericui.ext.remote.protocol

/**
 * User interaction or lifecycle event dispatched from client to server for [componentId].
 */
data class RemoteEventMessage(
    val componentId: String,
    val eventKind: RemoteEventKind,
    val stringValue: String? = null,
    val boolValue: Boolean = false,
    val intValue: Int = 0,
    val doubleValue: Double = 0.0,
    val x: Float = 0f,
    val y: Float = 0f,
    val deltaX: Float = 0f,
    val deltaY: Float = 0f,
    val button: Int = 0,
    val key: String = "",
    val keyCode: Int = 0,
    val shiftKey: Boolean = false,
    val ctrlKey: Boolean = false,
    val altKey: Boolean = false,
    val metaKey: Boolean = false,
    val width: Int = 0,
    val height: Int = 0
) : RemoteMessage {
    override val messageType: RemoteMessageType
        get() = RemoteMessageType.EVENT
}

package com.nexustools.genericui.ext.remote.spi

import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessage
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry

/**
 * Bridge exposed to server-side component peers and companion extension proxies so they can
 * allocate unique component IDs, emit protocol messages, and subscribe to client events.
 */
interface RemoteServerSessionBridge {
    val sessionId: String
    val clientCapabilities: RemoteClientCapabilitiesSnapshot

    fun allocateComponentId(prefix: String = "cmp"): String
    fun send(message: RemoteMessage)
    fun registerEventListener(componentId: String, listener: (RemoteEventMessage) -> Unit)
    fun unregisterEventListener(componentId: String)
    fun emitCreateComponent(
        componentId: String,
        kind: RemoteComponentKind,
        classPrefix: String,
        htmlTag: String,
        extensionKey: String? = null,
        initProps: List<RemotePropEntry> = emptyList()
    )
    fun emitExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray)
}

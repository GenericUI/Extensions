package com.nexustools.genericui.ext.remote.spi

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage

/**
 * Bridge exposed to client-side extension proxies so they can resolve realized client components
 * and forward events or binary commands back to the remote server.
 */
interface RemoteClientSessionBridge {
    fun findComponent(componentId: String): AbstractComponent?
    fun sendEvent(event: RemoteEventMessage)
    fun sendExtensionCommand(extensionKey: String, componentId: String, payload: ByteArray)
}

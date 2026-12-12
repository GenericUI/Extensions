package com.nexustools.genericui.ext.remote.spi

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry

/**
 * Extension SPI implemented by companion `:remote` modules (`canvas2d:remote`, `canvas3d:remote`,
 * `svg:remote`, `media:remote`) so `:extensions:ui:remote` delegates extension widgets cleanly
 * without direct module dependencies.
 */
interface RemoteComponentProxyHandler {
    val extensionKey: String

    fun supportsServerComponent(component: AbstractComponent): Boolean

    fun createServerNativeImpl(
        component: AbstractComponent,
        session: RemoteServerSessionBridge
    ): NativeImpl<*>?

    fun createClientComponent(
        componentId: String,
        classPrefix: String,
        htmlTag: String,
        initProps: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): AbstractComponent?

    fun handleClientExtensionCommand(
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    )

    fun applyClientProps(
        componentId: String,
        component: AbstractComponent,
        props: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): Boolean = false

    fun handleServerExtensionCommand(
        componentId: String,
        payload: ByteArray,
        session: RemoteServerSessionBridge
    ) {}

    fun onClientConnected(session: RemoteClientSessionBridge) {}

    fun onClientDisconnected(session: RemoteClientSessionBridge) {}

    fun handleClientServiceCommand(
        serviceId: String,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {}

    fun onServerSessionStarted(session: RemoteServerSessionBridge) {}

    fun onServerSessionClosed(session: RemoteServerSessionBridge) {}
}

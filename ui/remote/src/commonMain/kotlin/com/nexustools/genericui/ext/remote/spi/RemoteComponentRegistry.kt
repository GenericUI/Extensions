@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.remote.spi

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import kotlin.concurrent.atomics.AtomicReference

/**
 * Thread-safe global registry of [RemoteComponentProxyHandler]s for companion `:remote` extensions.
 */
object RemoteComponentRegistry {

    private val handlersRef = AtomicReference<List<RemoteComponentProxyHandler>>(emptyList())

    fun registerHandler(handler: RemoteComponentProxyHandler) {
        while (true) {
            val current = handlersRef.load()
            if (current.any { it === handler || it.extensionKey == handler.extensionKey }) return
            val updated = ArrayList<RemoteComponentProxyHandler>(current.size + 1).apply {
                addAll(current)
                add(handler)
            }
            if (handlersRef.compareAndSet(current, updated)) return
        }
    }

    fun unregisterHandler(handler: RemoteComponentProxyHandler) {
        while (true) {
            val current = handlersRef.load()
            if (current.none { it === handler || it.extensionKey == handler.extensionKey }) return
            val updated = current.filter { it !== handler && it.extensionKey != handler.extensionKey }
            if (handlersRef.compareAndSet(current, updated)) return
        }
    }

    fun unregisterByKey(extensionKey: String) {
        while (true) {
            val current = handlersRef.load()
            if (current.none { it.extensionKey == extensionKey }) return
            val updated = current.filter { it.extensionKey != extensionKey }
            if (handlersRef.compareAndSet(current, updated)) return
        }
    }

    fun registeredExtensionKeys(): Set<String> =
        handlersRef.load().map { it.extensionKey }.toSet()

    fun findByKey(extensionKey: String): RemoteComponentProxyHandler? =
        handlersRef.load().firstOrNull { it.extensionKey == extensionKey }

    fun createServerNativeImpl(
        component: AbstractComponent,
        session: RemoteServerSessionBridge
    ): NativeImpl<*>? {
        val handlers = handlersRef.load()
        for (handler in handlers) {
            if (handler.supportsServerComponent(component)) {
                val created = handler.createServerNativeImpl(component, session)
                if (created != null) return created
            }
        }
        return null
    }

    fun createClientComponent(
        extensionKey: String,
        componentId: String,
        classPrefix: String,
        htmlTag: String,
        initProps: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): AbstractComponent? =
        findByKey(extensionKey)?.createClientComponent(
            componentId = componentId,
            classPrefix = classPrefix,
            htmlTag = htmlTag,
            initProps = initProps,
            session = session
        )

    fun dispatchClientCommand(
        extensionKey: String,
        componentId: String,
        component: AbstractComponent,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        findByKey(extensionKey)?.handleClientExtensionCommand(
            componentId = componentId,
            component = component,
            payload = payload,
            session = session
        )
    }

    fun applyClientProps(
        componentId: String,
        component: AbstractComponent,
        props: List<RemotePropEntry>,
        session: RemoteClientSessionBridge
    ): Boolean {
        for (handler in handlersRef.load()) {
            if (handler.applyClientProps(componentId, component, props, session)) {
                return true
            }
        }
        return false
    }

    fun dispatchServerCommand(
        extensionKey: String,
        componentId: String,
        payload: ByteArray,
        session: RemoteServerSessionBridge
    ) {
        findByKey(extensionKey)?.handleServerExtensionCommand(
            componentId = componentId,
            payload = payload,
            session = session
        )
    }

    fun dispatchClientServiceCommand(
        extensionKey: String,
        serviceId: String,
        payload: ByteArray,
        session: RemoteClientSessionBridge
    ) {
        findByKey(extensionKey)?.handleClientServiceCommand(
            serviceId = serviceId,
            payload = payload,
            session = session
        )
    }

    fun notifyClientConnected(session: RemoteClientSessionBridge) {
        for (handler in handlersRef.load()) {
            handler.onClientConnected(session)
        }
    }

    fun notifyClientDisconnected(session: RemoteClientSessionBridge) {
        for (handler in handlersRef.load()) {
            handler.onClientDisconnected(session)
        }
    }

    fun notifyServerSessionStarted(session: RemoteServerSessionBridge) {
        for (handler in handlersRef.load()) {
            handler.onServerSessionStarted(session)
        }
    }

    fun notifyServerSessionClosed(session: RemoteServerSessionBridge) {
        for (handler in handlersRef.load()) {
            handler.onServerSessionClosed(session)
        }
    }

    fun clearForTests() {
        handlersRef.store(emptyList())
    }
}

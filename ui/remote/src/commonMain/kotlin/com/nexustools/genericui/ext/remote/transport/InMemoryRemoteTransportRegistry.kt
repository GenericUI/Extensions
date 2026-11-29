package com.nexustools.genericui.ext.remote.transport

import com.nexustools.genericui.threading.PlatformReentrantLock
import com.nexustools.genericui.threading.withLock

/**
 * Registry of named [InMemoryRemoteTransportListener] endpoints for embedded loopback and unit tests.
 */
object InMemoryRemoteTransportRegistry {
    private val lock = PlatformReentrantLock()
    private val listeners = LinkedHashMap<String, InMemoryRemoteTransportListener>()

    fun bind(endpointName: String): InMemoryRemoteTransportListener {
        val clean = endpointName.trim().ifEmpty { "local-loopback" }
        return lock.withLock {
            listeners[clean]?.takeIf { it.isListening }?.close()
            InMemoryRemoteTransportListener(clean).also { listeners[clean] = it }
        }
    }

    fun connect(endpointName: String): InMemoryRemoteTransportConnection {
        val clean = endpointName.trim().ifEmpty { "local-loopback" }
        val listener = lock.withLock { listeners[clean] }
            ?: throw IllegalStateException("No in-memory remote UI server bound at '$clean'.")
        return listener.acceptClient()
    }

    fun unregister(endpointName: String, listener: InMemoryRemoteTransportListener) {
        lock.withLock {
            if (listeners[endpointName] === listener) {
                listeners.remove(endpointName)
            }
        }
    }

    fun clearForTests() {
        val copy = lock.withLock { listeners.values.toList().also { listeners.clear() } }
        for (l in copy) {
            l.close()
        }
    }
}

package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl

/**
 * Server-side [NetworkMonitorNativeImpl] failing honestly when the Remote UI host does not relay
 * OS-local network connectivity monitoring.
 */
internal class RemoteNetworkMonitorNativeImpl(
    private val backendName: String = "Remote"
) : NetworkMonitorNativeImpl {
    override fun isOnline(): Boolean {
        throw UnsupportedBackendCapabilityException("networkMonitor", backendName)
    }

    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {
        throw UnsupportedBackendCapabilityException("networkMonitor", backendName)
    }

    override fun dispose() {}
}

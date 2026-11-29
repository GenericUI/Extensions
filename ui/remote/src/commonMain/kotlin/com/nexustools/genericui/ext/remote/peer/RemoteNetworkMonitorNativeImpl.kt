package com.nexustools.genericui.ext.remote.peer

import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl

/**
 * Server-side [NetworkMonitorNativeImpl] reflecting active remote transport link availability.
 */
class RemoteNetworkMonitorNativeImpl(
    private val onlineProvider: () -> Boolean = { true }
) : NetworkMonitorNativeImpl {
    override fun isOnline(): Boolean = onlineProvider()
    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
    override fun dispose() {}
}

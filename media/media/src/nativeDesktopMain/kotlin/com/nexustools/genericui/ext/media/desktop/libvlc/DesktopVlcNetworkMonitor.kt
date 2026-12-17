package com.nexustools.genericui.ext.media.desktop.libvlc

internal expect object DesktopVlcNetworkMonitor {
    fun ensureStarted()
    fun addListener(listener: (isOnline: Boolean) -> Unit): () -> Unit
    fun notifyConnectivityForTest(isOnline: Boolean)
}

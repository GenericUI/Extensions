package com.nexustools.genericui.swing

import com.nexustools.genericui.ext.media.MediaExtension

/**
 * Shared JVM/Swing network connectivity monitor connected to [MediaExtension]
 * so [SwingVideoPlayerImpl] shares the same network-recovery state machine.
 */
internal object SwingVlcNetworkMonitor {
    fun ensureStarted() = Unit

    fun addListener(listener: (isOnline: Boolean) -> Unit): () -> Unit {
        ensureStarted()
        val mediaDisposable = MediaExtension.addNetworkConnectivityListener(listener)
        return { mediaDisposable.dispose() }
    }

    fun notifyConnectivityForTest(isOnline: Boolean) {
        MediaExtension.notifyNetworkConnectivityChanged(isOnline)
    }
}

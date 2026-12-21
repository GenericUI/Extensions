@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.knode.runtime.KNodePlatformLock
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_monitor_t
import platform.Network.nw_path_status_satisfied
import platform.darwin.dispatch_queue_create

internal actual object DesktopVlcNetworkMonitor {
    private val lock = KNodePlatformLock()
    private var started = false
    private var pathMonitor: nw_path_monitor_t = null
    private var hasInitialUpdate = false
    private var lastOnline = false
    private val monitorQueue = dispatch_queue_create("com.nexustools.genericui.vlc.netmon", null)

    private fun dispatchConnectivity(isOnline: Boolean) {
        MediaExtension.notifyNetworkConnectivityChanged(isOnline)
    }

    internal fun onNativeConnectivityUpdate(satisfied: Boolean) {
        val shouldEmit = lock.withLock {
            if (!hasInitialUpdate) {
                hasInitialUpdate = true
                lastOnline = satisfied
                false
            } else {
                val changed = lastOnline != satisfied
                lastOnline = satisfied
                changed
            }
        }
        if (shouldEmit) {
            dispatchConnectivity(satisfied)
        }
    }

    actual fun ensureStarted() {
        lock.withLock {
            if (started) return
            started = true
            val monitor = nw_path_monitor_create() ?: return
            pathMonitor = monitor
            nw_path_monitor_set_queue(monitor, monitorQueue)
            nw_path_monitor_set_update_handler(monitor) { path ->
                val satisfied = path != null && nw_path_get_status(path) == nw_path_status_satisfied
                onNativeConnectivityUpdate(satisfied)
            }
            nw_path_monitor_start(monitor)
        }
    }

    actual fun addListener(listener: (isOnline: Boolean) -> Unit): () -> Unit {
        ensureStarted()
        val mediaDisposable = MediaExtension.addNetworkConnectivityListener(listener)
        return { mediaDisposable.dispose() }
    }

    actual fun notifyConnectivityForTest(isOnline: Boolean) {
        MediaExtension.notifyNetworkConnectivityChanged(isOnline)
    }
}

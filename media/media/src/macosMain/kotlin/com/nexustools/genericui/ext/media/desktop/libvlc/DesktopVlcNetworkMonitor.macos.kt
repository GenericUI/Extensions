@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.toKString
import platform.Network.nw_interface_get_index
import platform.Network.nw_interface_get_name
import platform.Network.nw_interface_get_type
import platform.Network.nw_path_enumerate_interfaces
import platform.Network.nw_path_get_status
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_monitor_t
import platform.Network.nw_path_status_satisfied
import platform.Network.nw_path_t
import platform.darwin.dispatch_queue_create

internal actual object DesktopVlcNetworkMonitor {
    private val lock = KNodePlatformLock()
    private var started = false
    private var pathMonitor: nw_path_monitor_t = null
    private var hasInitialUpdate = false
    private var lastOnline = false
    private var lastInterfaceSignature = ""
    private val monitorQueue = dispatch_queue_create("com.nexustools.genericui.vlc.netmon", null)

    private fun buildInterfaceSignature(path: nw_path_t?): String {
        if (path == null) return ""
        val entries = mutableListOf<String>()
        nw_path_enumerate_interfaces(path) { iface ->
            if (iface != null) {
                val name = nw_interface_get_name(iface)?.toKString().orEmpty()
                val idx = nw_interface_get_index(iface)
                val type = nw_interface_get_type(iface)
                entries.add("$name:$idx:$type")
            }
            true
        }
        return entries.sorted().joinToString(",")
    }

    private fun dispatchConnectivity(isOnline: Boolean) {
        MediaExtension.notifyNetworkConnectivityChanged(isOnline)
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
                val sig = if (satisfied) buildInterfaceSignature(path) else ""
                val shouldEmit = lock.withLock {
                    if (!hasInitialUpdate) {
                        hasInitialUpdate = true
                        lastOnline = satisfied
                        lastInterfaceSignature = sig
                        false
                    } else {
                        val changed = (lastOnline != satisfied) || (satisfied && sig != lastInterfaceSignature)
                        lastOnline = satisfied
                        lastInterfaceSignature = sig
                        changed
                    }
                }
                if (shouldEmit) {
                    dispatchConnectivity(satisfied)
                }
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

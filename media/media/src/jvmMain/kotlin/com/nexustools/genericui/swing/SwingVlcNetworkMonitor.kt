package com.nexustools.genericui.swing

import com.nexustools.genericui.ext.media.MediaExtension
import java.net.NetworkInterface
import java.net.SocketException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared JVM/Swing network connectivity monitor connected to [MediaExtension]
 * so [SwingVideoPlayerImpl] shares the same network-recovery state machine.
 */
internal object SwingVlcNetworkMonitor {
    private const val POLL_INTERVAL_MS = 2_000L

    private val lock = Any()
    private val started = AtomicBoolean(false)
    private var lastOnline: Boolean = true

    private fun isVirtualInterface(iface: NetworkInterface): Boolean {
        val name = iface.name.orEmpty().lowercase()
        val display = iface.displayName.orEmpty().lowercase()
        return name == "lo" ||
            iface.isVirtual ||
            isVirtualToken(name) ||
            isVirtualToken(display)
    }

    private fun isVirtualToken(value: String): Boolean =
        value.startsWith("docker") ||
            value.startsWith("orb") ||
            value.startsWith("br-") ||
            value.startsWith("veth") ||
            value.startsWith("tun") ||
            value.startsWith("tap") ||
            value.startsWith("utun") ||
            value.startsWith("wg") ||
            value.startsWith("virbr") ||
            value.startsWith("vmnet") ||
            value.startsWith("vboxnet") ||
            value.contains("hyper-v") ||
            value.contains("vethernet") ||
            value.contains("wsl") ||
            value.contains("vmware") ||
            value.contains("virtualbox") ||
            value.contains("tailscale") ||
            value.contains("zerotier") ||
            value.contains("loopback") ||
            value.contains("teredo") ||
            value.contains("isatap") ||
            value.contains("bridge")

    internal fun inspectOnlineState(): Boolean = try {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return true
        var online = false
        while (interfaces.hasMoreElements()) {
            val iface = interfaces.nextElement()
            if (!iface.isUp || iface.isLoopback || isVirtualInterface(iface)) continue
            val addrs = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (!addr.isLoopbackAddress && !addr.isAnyLocalAddress && addr.hostAddress.isNotBlank()) {
                    online = true
                    break
                }
            }
            if (online) break
        }
        online
    } catch (_: SocketException) {
        true
    }

    fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        val initialOnline = inspectOnlineState()
        synchronized(lock) {
            lastOnline = initialOnline
        }
        val thread = Thread({
            while (!Thread.currentThread().isInterrupted) {
                try {
                    Thread.sleep(POLL_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
                val online = inspectOnlineState()
                val changed = synchronized(lock) {
                    val diff = online != lastOnline
                    lastOnline = online
                    diff
                }
                if (changed) {
                    MediaExtension.notifyNetworkConnectivityChanged(online)
                }
            }
        }, "SwingVlcNetworkMonitor")
        thread.isDaemon = true
        thread.start()
    }

    fun addListener(listener: (isOnline: Boolean) -> Unit): () -> Unit {
        ensureStarted()
        val mediaDisposable = MediaExtension.addNetworkConnectivityListener(listener)
        return { mediaDisposable.dispose() }
    }

    fun notifyConnectivityForTest(isOnline: Boolean) {
        MediaExtension.notifyNetworkConnectivityChanged(isOnline)
    }
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.linux.freeifaddrs
import platform.linux.getifaddrs
import platform.linux.ifaddrs
import platform.posix.AF_INET
import platform.posix.AF_INET6
import platform.posix.AF_NETLINK
import platform.posix.EINTR
import platform.posix.IFF_LOOPBACK
import platform.posix.IFF_RUNNING
import platform.posix.IFF_UP
import platform.posix.SOCK_RAW
import platform.posix.bind
import platform.posix.close
import platform.posix.errno
import platform.posix.memset
import platform.posix.recv
import platform.posix.socket

internal actual object DesktopVlcNetworkMonitor {
    private const val NETLINK_ROUTE = 0
    private const val RTMGRP_LINK = 1
    private const val RTMGRP_IPV4_IFADDR = 0x10
    private const val RTMGRP_IPV6_IFADDR = 0x100

    private val lock = KNodePlatformLock()
    private var started = false
    private var lastOnline = false

    private fun isVirtualInterfaceName(name: String): Boolean {
        val lower = name.lowercase()
        return lower == "lo" ||
            lower.startsWith("docker") ||
            lower.startsWith("orb") ||
            lower.startsWith("br-") ||
            lower.startsWith("veth") ||
            lower.startsWith("tun") ||
            lower.startsWith("tap") ||
            lower.startsWith("utun") ||
            lower.startsWith("wg") ||
            lower.startsWith("virbr") ||
            lower.startsWith("vmnet") ||
            lower.startsWith("vboxnet") ||
            lower.startsWith("flannel") ||
            lower.startsWith("cni") ||
            lower.startsWith("calico") ||
            lower.startsWith("tailscale") ||
            lower.startsWith("zt")
    }

    private fun inspectOnlineState(): Boolean = memScoped {
        val ifap = alloc<CPointerVar<ifaddrs>>()
        if (getifaddrs(ifap.ptr) != 0) {
            return@memScoped true
        }
        var online = false
        try {
            var cur = ifap.value
            val requiredFlags = (IFF_UP or IFF_RUNNING).toUInt()
            val loopbackFlag = IFF_LOOPBACK.toUInt()
            while (cur != null) {
                val flags = cur.pointed.ifa_flags
                val isUpRunning = (flags and requiredFlags) == requiredFlags
                val isLoopback = (flags and loopbackFlag) != 0u
                val name = cur.pointed.ifa_name?.toKString().orEmpty()
                val addr = cur.pointed.ifa_addr
                if (isUpRunning && !isLoopback && !isVirtualInterfaceName(name) && addr != null) {
                    val family = addr.pointed.sa_family.toInt()
                    if (family == AF_INET || family == AF_INET6) {
                        online = true
                        break
                    }
                }
                cur = cur.pointed.ifa_next
            }
        } finally {
            freeifaddrs(ifap.value)
        }
        online
    }

    private fun dispatchConnectivity(isOnline: Boolean) {
        MediaExtension.notifyNetworkConnectivityChanged(isOnline)
    }

    private fun runNetlinkMonitorLoop() {
        val fd = socket(AF_NETLINK, SOCK_RAW, NETLINK_ROUTE)
        if (fd < 0) return
        try {
            val bound = memScoped {
                val nlAddr = allocArray<ByteVar>(12)
                memset(nlAddr, 0, 12.convert())
                nlAddr.reinterpret<UShortVar>()[0] = AF_NETLINK.toUShort()
                nlAddr.reinterpret<UIntVar>()[2] = (RTMGRP_LINK or RTMGRP_IPV4_IFADDR or RTMGRP_IPV6_IFADDR).toUInt()
                bind(fd, nlAddr.reinterpret(), 12u)
            }
            if (bound < 0) return

            val initialOnline = inspectOnlineState()
            lock.withLock {
                lastOnline = initialOnline
            }

            memScoped {
                val buf = allocArray<ByteVar>(8192)
                while (true) {
                    val n = recv(fd, buf, 8192.convert(), 0)
                    if (n < 0) {
                        if (errno == EINTR) continue
                        break
                    }
                    if (n == 0L) break

                    val online = inspectOnlineState()
                    val changed = lock.withLock {
                        val diff = online != lastOnline
                        lastOnline = online
                        diff
                    }
                    if (changed) {
                        dispatchConnectivity(online)
                    }
                }
            }
        } finally {
            close(fd)
        }
    }

    actual fun ensureStarted() {
        val shouldStart = lock.withLock {
            if (started) {
                false
            } else {
                started = true
                true
            }
        }
        if (shouldStart) {
            startLibVlcDaemonThread("LibVlcNetlinkMonitor") {
                runNetlinkMonitorLoop()
            }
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

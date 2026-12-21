@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.knode.exception.KNodeSystemException
import com.nexustools.knode.modules.os.KNodeOs
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.value
import platform.posix.memset
import platform.windows.CloseHandle
import platform.windows.CreateEventA
import platform.windows.ERROR_IO_PENDING
import platform.windows.GetProcAddress
import platform.windows.HANDLE
import platform.windows.HANDLEVar
import platform.windows.INFINITE
import platform.windows.INVALID_HANDLE_VALUE
import platform.windows.LoadLibraryA
import platform.windows.NO_ERROR
import platform.windows.OVERLAPPED
import platform.windows.WAIT_OBJECT_0
import platform.windows.WaitForSingleObject

internal actual object DesktopVlcNetworkMonitor {
    private const val AF_UNSPEC_U: UShort = 0u

    private val lock = KNodePlatformLock()
    private var started = false
    private var lastOnline = true
    private var notificationHandle: HANDLE? = null

    private val iphlpapiModule by lazy {
        LoadLibraryA("iphlpapi.dll")
    }

    private val fnNotifyIpInterfaceChange: CPointer<
        CFunction<(UShort, COpaquePointer?, COpaquePointer?, UByte, CPointer<HANDLEVar>) -> Int>
    >? by lazy {
        iphlpapiModule?.let { mod ->
            GetProcAddress(mod, "NotifyIpInterfaceChange")?.reinterpret()
        }
    }

    private val fnNotifyAddrChange: CPointer<
        CFunction<(CPointer<HANDLEVar>?, CPointer<OVERLAPPED>?) -> UInt>
    >? by lazy {
        iphlpapiModule?.let { mod ->
            GetProcAddress(mod, "NotifyAddrChange")?.reinterpret()
        }
    }

    private fun isVirtualInterfaceName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("loopback") ||
            lower.contains("docker") ||
            lower.contains("orb") ||
            lower.contains("hyper-v") ||
            lower.contains("vethernet") ||
            lower.contains("wsl") ||
            lower.contains("vmware") ||
            lower.contains("virtualbox") ||
            lower.contains("vbox") ||
            lower.contains("tailscale") ||
            lower.contains("zerotier") ||
            lower.contains("teredo") ||
            lower.contains("isatap") ||
            lower.contains("bridge") ||
            lower.startsWith("tap") ||
            lower.startsWith("tun") ||
            lower.startsWith("wg")
    }

    private fun inspectOnlineState(): Boolean = try {
        val ifaces = KNodeOs.networkInterfaces()
        ifaces.entries.any { (name, addrs) ->
            !isVirtualInterfaceName(name) &&
                addrs.any { entry -> !entry.internal && entry.address.isNotBlank() }
        }
    } catch (_: KNodeSystemException) {
        true
    }

    internal fun onNativeConnectivityChange() {
        val online = inspectOnlineState()
        val changed = lock.withLock {
            val diff = online != lastOnline
            lastOnline = online
            diff
        }
        if (changed) {
            MediaExtension.notifyNetworkConnectivityChanged(online)
        }
    }

    private fun runNotifyAddrChangeLoop() {
        val notifyAddr = fnNotifyAddrChange ?: return
        val eventHandle = CreateEventA(null, 0, 0, null)
        if (eventHandle == null || eventHandle == INVALID_HANDLE_VALUE) return
        try {
            memScoped {
                val handleVar = alloc<HANDLEVar>()
                val overlapped = alloc<OVERLAPPED>()
                while (true) {
                    handleVar.value = null
                    memset(overlapped.ptr, 0, sizeOf<OVERLAPPED>().convert())
                    overlapped.hEvent = eventHandle
                    val rc = notifyAddr(handleVar.ptr, overlapped.ptr)
                    if (rc == 0u) {
                        onNativeConnectivityChange()
                        continue
                    }
                    if (rc != ERROR_IO_PENDING.toUInt()) {
                        break
                    }
                    val waitRc = WaitForSingleObject(eventHandle, INFINITE)
                    if (waitRc != WAIT_OBJECT_0) {
                        break
                    }
                    onNativeConnectivityChange()
                }
            }
        } finally {
            CloseHandle(eventHandle)
        }
    }

    actual fun ensureStarted() {
        val shouldInit = lock.withLock {
            if (started) {
                false
            } else {
                started = true
                true
            }
        }
        if (!shouldInit) return

        val initialOnline = inspectOnlineState()
        lock.withLock {
            lastOnline = initialOnline
        }

        val fnNotifyIp = fnNotifyIpInterfaceChange
        if (fnNotifyIp != null) {
            val registered = memScoped {
                val hVar = alloc<HANDLEVar>()
                val status = fnNotifyIp(
                    AF_UNSPEC_U,
                    staticCFunction(::winVlcIpInterfaceChangedTrampoline),
                    null,
                    0u.toUByte(),
                    hVar.ptr
                )
                if (status == NO_ERROR) {
                    lock.withLock { notificationHandle = hVar.value }
                    true
                } else {
                    false
                }
            }
            if (registered) return
        }

        if (fnNotifyAddrChange != null) {
            startLibVlcDaemonThread("LibVlcWinNetMon") {
                runNotifyAddrChangeLoop()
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

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun winVlcIpInterfaceChangedTrampoline(
    @Suppress("UNUSED_PARAMETER") callerContext: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") row: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") notificationType: Int
) {
    DesktopVlcNetworkMonitor.onNativeConnectivityChange()
}

package com.nexustools.genericui.ext.daemongui

/**
 * `webMain` IPC transport factory returning [UnsupportedDaemonIpcTransport].
 */
actual object PlatformDaemonIpcTransportFactory {
    actual val isSupported: Boolean = false

    actual fun createTransport(): DaemonIpcTransport = UnsupportedDaemonIpcTransport()
}

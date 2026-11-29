package com.nexustools.genericui.ext.daemongui

/**
 * `systemMain` IPC transport factory backed by `knode:extensions:ipc` ([KNodeDaemonIpcTransport]).
 */
actual object PlatformDaemonIpcTransportFactory {
    actual val isSupported: Boolean = true

    actual fun createTransport(): DaemonIpcTransport = KNodeDaemonIpcTransport()
}

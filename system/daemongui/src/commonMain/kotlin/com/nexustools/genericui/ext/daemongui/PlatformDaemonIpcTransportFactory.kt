package com.nexustools.genericui.ext.daemongui

/**
 * Platform factory creating local IPC transports (`knode:extensions:ipc` on system targets,
 * unsupported stub on web targets).
 */
expect object PlatformDaemonIpcTransportFactory {
    val isSupported: Boolean

    fun createTransport(): DaemonIpcTransport
}

package com.nexustools.genericui.ext.daemongui.supervisor

/**
 * Platform-resolved [DaemonProcessSpawner] implementation.
 */
expect object PlatformDaemonProcessSpawner : DaemonProcessSpawner {
    override val isSupported: Boolean

    override fun spawn(spec: DaemonSpec): DaemonProcessHandle
}

package com.nexustools.genericui.ext.daemongui

/**
 * `webMain` stub [DaemonProcessSpawner] cleanly reporting process spawning as unsupported in browser targets.
 */
actual object PlatformDaemonProcessSpawner : DaemonProcessSpawner {
    actual override val isSupported: Boolean = false

    actual override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        throw DaemonGuiUnsupportedException("Local daemon process spawning is unsupported on Web targets.")
    }
}

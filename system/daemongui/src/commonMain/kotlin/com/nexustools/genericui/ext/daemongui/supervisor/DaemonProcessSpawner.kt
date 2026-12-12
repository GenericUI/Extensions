package com.nexustools.genericui.ext.daemongui.supervisor

/**
 * Abstraction for spawning and supervising a local daemon process from [DaemonSpec].
 * Backed by `knode:modules:child-process` on desktop/JVM targets and fails fast with
 * [com.nexustools.genericui.exception.UnsupportedBackendCapabilityException] on
 * mobile and browser targets.
 */
interface DaemonProcessSpawner {
    val isSupported: Boolean

    fun spawn(spec: DaemonSpec): DaemonProcessHandle
}

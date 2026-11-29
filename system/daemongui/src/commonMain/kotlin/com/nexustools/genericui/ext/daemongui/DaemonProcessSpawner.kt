package com.nexustools.genericui.ext.daemongui

/**
 * Abstraction for spawning and supervising a local daemon process from [DaemonSpec].
 * Backed by `knode:modules:child-process` on desktop/JVM system targets and stubbed on
 * unsupported mobile/web targets.
 */
interface DaemonProcessSpawner {
    val isSupported: Boolean

    fun spawn(spec: DaemonSpec): DaemonProcessHandle
}

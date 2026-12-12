package com.nexustools.genericui.ext.daemongui.supervisor

/**
 * Handle to a spawned local daemon child process managed by [DaemonSupervisor].
 */
interface DaemonProcessHandle {
    val pid: Long?
    val isAlive: Boolean

    fun writeStdin(bytes: ByteArray): Boolean

    fun onStdoutLine(listener: (String) -> Unit): () -> Unit

    fun onStderrLine(listener: (String) -> Unit): () -> Unit

    fun onExit(listener: (exitCode: Int?, signal: String?) -> Unit): () -> Unit

    fun kill(signal: String = "SIGTERM"): Boolean

    fun close()
}

package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.api.KNodeChildProcess
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.daemon.DaemonLineSplitter
import com.nexustools.knode.runtime.KNodePlatformLock

/**
 * Shared [DaemonProcessHandle] wrapping a [KNodeChildProcess] with thread-safe line splitting
 * for stdout/stderr and exit notification forwarding.
 */
internal class KNodeDaemonProcessHandle(
    private val child: KNodeChildProcess
) : DaemonProcessHandle {
    private val lock = KNodePlatformLock()
    private val stdoutSplitter = DaemonLineSplitter(lock)
    private val stderrSplitter = DaemonLineSplitter(lock)
    private val stdoutListeners = mutableListOf<(String) -> Unit>()
    private val stderrListeners = mutableListOf<(String) -> Unit>()
    private val exitListeners = mutableListOf<(Int?, String?) -> Unit>()
    private var exited: Boolean = false

    init {
        child.stdout?.onData { chunk ->
            emitLines(stdoutSplitter.appendAndExtractLines(chunk.toString(KNodeBufferEncoding.UTF8)), stdoutListeners)
        }
        child.stderr?.onData { chunk ->
            emitLines(stderrSplitter.appendAndExtractLines(chunk.toString(KNodeBufferEncoding.UTF8)), stderrListeners)
        }
        child.onExit { code, sig ->
            stdoutSplitter.flushTail()?.takeIf { it.isNotEmpty() }?.let { emitLines(listOf(it), stdoutListeners) }
            stderrSplitter.flushTail()?.takeIf { it.isNotEmpty() }?.let { emitLines(listOf(it), stderrListeners) }
            val listenersCopy = lock.withLock {
                exited = true
                exitListeners.toList()
            }
            for (listener in listenersCopy) {
                listener(code, sig)
            }
        }
        child.stdout?.resume()
        child.stderr?.resume()
    }

    override val pid: Long?
        get() = child.pid?.toLong()

    override val isAlive: Boolean
        get() = lock.withLock { !exited && child.exitCode == null }

    override fun writeStdin(bytes: ByteArray): Boolean =
        child.stdin?.write(bytes) ?: false

    override fun onStdoutLine(listener: (String) -> Unit): () -> Unit {
        lock.withLock { stdoutListeners.add(listener) }
        return { lock.withLock { stdoutListeners.remove(listener) } }
    }

    override fun onStderrLine(listener: (String) -> Unit): () -> Unit {
        lock.withLock { stderrListeners.add(listener) }
        return { lock.withLock { stderrListeners.remove(listener) } }
    }

    override fun onExit(listener: (Int?, String?) -> Unit): () -> Unit {
        lock.withLock { exitListeners.add(listener) }
        return { lock.withLock { exitListeners.remove(listener) } }
    }

    override fun kill(signal: String): Boolean = child.kill(signal)

    override fun close() {
        child.dispose()
    }

    private fun emitLines(lines: List<String>, targets: MutableList<(String) -> Unit>) {
        if (lines.isEmpty()) return
        val snapshot = lock.withLock { targets.toList() }
        for (line in lines) {
            for (listener in snapshot) {
                listener(line)
            }
        }
    }
}

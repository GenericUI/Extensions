package com.nexustools.genericui.ext.daemongui

import com.nexustools.knode.api.KNodeChildProcess
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.model.KNodeSpawnOptions
import com.nexustools.knode.modules.childprocess.KNodeChildProcessModuleImpl
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.knode.runtime.KNodeProcess

/**
 * `systemMain` [DaemonProcessSpawner] backed by `knode:modules:child-process` on desktop/JVM
 * targets and cleanly disabled on mobile app sandboxes (`ios`/`android`).
 */
actual object PlatformDaemonProcessSpawner : DaemonProcessSpawner {

    actual override val isSupported: Boolean
        get() {
            val plat = KNodeProcess.platform.trim().lowercase()
            return plat != "ios" && plat != "android"
        }

    actual override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        if (!isSupported) {
            throw DaemonGuiUnsupportedException(
                "Daemon process spawning is unsupported on platform '${KNodeProcess.platform}'."
            )
        }
        val exe = spec.executablePath.trim()
        if (exe.isEmpty()) {
            throw DaemonGuiUnsupportedException("DaemonSpec.executablePath must not be blank.")
        }
        val options = KNodeSpawnOptions(
            cwd = spec.workingDir,
            env = spec.env.takeIf { it.isNotEmpty() },
            windowsHide = true
        )
        val child = KNodeChildProcessModuleImpl.spawn(exe, spec.args, options)
        return KNodeDaemonProcessHandle(child)
    }

    private class KNodeDaemonProcessHandle(
        private val child: KNodeChildProcess
    ) : DaemonProcessHandle {
        private val lock = KNodePlatformLock()
        private val stdoutListeners = mutableListOf<(String) -> Unit>()
        private val stderrListeners = mutableListOf<(String) -> Unit>()
        private val exitListeners = mutableListOf<(Int?, String?) -> Unit>()
        private val stdoutLineBuf = StringBuilder()
        private val stderrLineBuf = StringBuilder()
        private var exited: Boolean = false

        init {
            child.stdout?.onData { chunk ->
                dispatchLines(chunk.toString(KNodeBufferEncoding.UTF8), stdoutLineBuf, stdoutListeners)
            }
            child.stderr?.onData { chunk ->
                dispatchLines(chunk.toString(KNodeBufferEncoding.UTF8), stderrLineBuf, stderrListeners)
            }
            child.onExit { code, sig ->
                flushRemaining(stdoutLineBuf, stdoutListeners)
                flushRemaining(stderrLineBuf, stderrListeners)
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

        private fun dispatchLines(
            chunkText: String,
            buffer: StringBuilder,
            targets: MutableList<(String) -> Unit>
        ) {
            val completed = mutableListOf<String>()
            lock.withLock {
                buffer.append(chunkText)
                while (true) {
                    val nlIdx = buffer.indexOf("\n")
                    if (nlIdx < 0) break
                    val line = buffer.substring(0, nlIdx).trimEnd('\r')
                    buffer.deleteRange(0, nlIdx + 1)
                    completed.add(line)
                }
            }
            if (completed.isNotEmpty()) {
                val snapshot = lock.withLock { targets.toList() }
                for (line in completed) {
                    for (listener in snapshot) {
                        listener(line)
                    }
                }
            }
        }

        private fun flushRemaining(
            buffer: StringBuilder,
            targets: MutableList<(String) -> Unit>
        ) {
            val tail = lock.withLock {
                if (buffer.isEmpty()) null else buffer.toString().also { buffer.clear() }
            }
            if (!tail.isNullOrEmpty()) {
                val snapshot = lock.withLock { targets.toList() }
                for (listener in snapshot) {
                    listener(tail)
                }
            }
        }
    }
}

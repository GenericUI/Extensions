@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.ipc

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import platform.Foundation.NSBundle
import platform.Foundation.NSCondition
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSTask
import platform.Foundation.NSURL
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.waitUntilExit
import platform.posix.F_OK
import platform.posix.SIGKILL
import platform.posix.access
import platform.posix.getcwd
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.kill
import platform.posix.stat
import kotlin.concurrent.atomics.AtomicBoolean

internal actual object NativeWorkerPlatformSupport {
    actual fun currentPid(): Long = getpid().toLong()

    actual fun resolveExecutableDirectory(): String? {
        val exePath = NSBundle.mainBundle.executablePath?.takeIf { it.isNotBlank() }
            ?: (NSProcessInfo.processInfo.arguments.firstOrNull() as? String)
                ?.takeIf { it.isNotBlank() && '/' in it }
            ?: return null
        val sepIdx = exePath.lastIndexOf('/')
        if (sepIdx < 0) return null
        return if (sepIdx == 0) "/" else exePath.substring(0, sepIdx)
    }

    actual fun resolveHelperCandidates(exeDir: String, exeNames: List<String>): List<String> {
        val dir = exeDir.trimEnd('/')
        if (!dir.endsWith("/Contents/MacOS")) return emptyList()
        val helpersDir = dir.removeSuffix("/MacOS") + "/Helpers"
        val result = ArrayList<String>(exeNames.size * 2)
        for (name in exeNames) {
            result.add("$helpersDir/$name")
        }
        val helperApps = NSFileManager.defaultManager
            .contentsOfDirectoryAtPath(helpersDir, null)
            ?.filterIsInstance<String>()
            ?.filter { it.endsWith(".app") }
            ?.sortedWith(
                compareBy<String>(
                    { !it.contains("WebView", ignoreCase = true) },
                    { it }
                )
            )
            .orEmpty()
        for (entry in helperApps) {
            for (name in exeNames) {
                result.add("$helpersDir/$entry/Contents/MacOS/$name")
            }
        }
        return result
    }

    actual fun resolveCurrentWorkingDirectory(): String? = memScoped {
        val buf = allocArray<ByteVar>(4096)
        getcwd(buf, 4095.convert())?.toKString()
    }

    actual fun resolveTempBaseDir(): String =
        getenv("TMPDIR")?.toKString()?.trim()?.takeIf { it.isNotEmpty() } ?: "/tmp"

    actual fun fileExists(path: String): Boolean = memScoped {
        if (access(path, F_OK) != 0) return@memScoped false
        val st = alloc<stat>()
        if (stat(path, st.ptr) != 0) return@memScoped false
        (st.st_mode.toInt() and 0xF000) == 0x8000
    }

    actual fun ensureDirectoryExists(path: String): Boolean =
        NSFileManager.defaultManager.createDirectoryAtPath(
            path = path,
            withIntermediateDirectories = true,
            attributes = null,
            error = null
        )

    actual fun spawnExecutable(executablePath: String, args: List<String>): WebViewWorkerProcessHandle {
        val exitCondition = NSCondition()
        val terminated = AtomicBoolean(false)
        val exitCallbacks = ArrayList<() -> Unit>()
        val task = NSTask()
        task.executableURL = NSURL.fileURLWithPath(executablePath)
        task.arguments = args
        task.terminationHandler = { _ ->
            var pending: List<() -> Unit> = emptyList()
            exitCondition.lock()
            try {
                terminated.store(true)
                if (exitCallbacks.isNotEmpty()) {
                    pending = exitCallbacks.toList()
                    exitCallbacks.clear()
                }
                exitCondition.broadcast()
            } finally {
                exitCondition.unlock()
            }
            for (cb in pending) {
                cb()
            }
        }
        memScoped {
            val errPtr = alloc<ObjCObjectVar<NSError?>>()
            if (!task.launchAndReturnError(errPtr.ptr)) {
                task.terminationHandler = null
                val desc = errPtr.value?.localizedDescription ?: "unknown launch error"
                throw IllegalStateException("NSTask launch failed for '$executablePath': $desc")
            }
        }
        return MacosWorkerProcessHandle(task, executablePath, exitCondition, terminated, exitCallbacks)
    }

    private class MacosWorkerProcessHandle(
        private val task: NSTask,
        private val executablePath: String,
        private val exitCondition: NSCondition,
        private val terminated: AtomicBoolean,
        private val exitCallbacks: ArrayList<() -> Unit>
    ) : WebViewWorkerProcessHandle {
        override val pid: Long = task.processIdentifier.toLong()

        override fun isAlive(): Boolean = !terminated.load() && task.isRunning()

        override fun killForcibly() {
            if (!isAlive()) return
            kill(task.processIdentifier, SIGKILL)
            task.waitUntilExit()
        }

        override fun waitForExit(timeoutMs: Int): Boolean {
            if (!isAlive()) return true
            val deadline = NSDate.dateWithTimeIntervalSinceNow(timeoutMs.coerceAtLeast(0).toDouble() / 1000.0)
            exitCondition.lock()
            try {
                while (!terminated.load() && task.isRunning()) {
                    if (!exitCondition.waitUntilDate(deadline)) {
                        break
                    }
                }
            } finally {
                exitCondition.unlock()
            }
            return !isAlive()
        }

        override fun watchExit(scope: CoroutineScope, onExit: () -> Unit): () -> Unit {
            val cancelled = AtomicBoolean(false)
            val callbackRef: () -> Unit = {
                if (!cancelled.load()) {
                    onExit()
                }
            }
            var invokeNow = false
            exitCondition.lock()
            try {
                if (terminated.load() || !task.isRunning()) {
                    invokeNow = true
                } else {
                    exitCallbacks.add(callbackRef)
                }
            } finally {
                exitCondition.unlock()
            }
            if (invokeNow) {
                onExit()
                return {}
            }
            return {
                cancelled.store(true)
                exitCondition.lock()
                try {
                    exitCallbacks.remove(callbackRef)
                } finally {
                    exitCondition.unlock()
                }
            }
        }

        override fun exitCodeOrNull(): Int? =
            if (isAlive()) null else task.terminationStatus

        override fun diagnosticsSummary(): String =
            "pid=$pid exe=$executablePath alive=${isAlive()} exitCode=${exitCodeOrNull()}"
    }
}

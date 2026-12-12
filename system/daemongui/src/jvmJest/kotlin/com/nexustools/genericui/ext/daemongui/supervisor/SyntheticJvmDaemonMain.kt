package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonHost
import com.nexustools.knode.daemon.DaemonIpcService
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.daemon.DaemonMetricsSnapshot
import com.nexustools.knode.jvm.KNodeJvmRuntime
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.modules.fs.KNodeFsModuleProvider
import com.nexustools.knode.modules.os.KNodeOsModuleProvider
import com.nexustools.knode.modules.path.KNodePathModuleProvider
import com.nexustools.knode.runtime.KNodeModuleRegistry
import com.nexustools.knode.runtime.KNodeProcess
import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess

/**
 * Tiny pure-KNode JVM daemon entrypoint used by [daemonJvmLocatorAndSpawnSuite] to verify
 * real child-JVM spawning from a JAR via [DaemonHost] and [com.nexustools.knode.daemon.DaemonIpcBridge]
 * without referencing GenericUI or AWT classes.
 */
fun main(args: Array<String>) {
    KNodeJvmRuntime.install(KNodeEventLoop.default, lazyDynamicLoading = false)
    KNodeModuleRegistry.registerProvider(KNodeFsModuleProvider)
    KNodeModuleRegistry.registerProvider(KNodePathModuleProvider)
    KNodeModuleRegistry.registerProvider(KNodeOsModuleProvider)

    val bufferRef = arrayOfNulls<com.nexustools.knode.daemon.DaemonLogBuffer>(1)
    val service = object : DaemonIpcService {
        override suspend fun health(): DaemonHealthSnapshot = DaemonHealthSnapshot(
            state = DaemonLifecycleState.RUNNING,
            healthy = true,
            pid = KNodeProcess.pid.toLong(),
            message = "synthetic-jvm-daemon-ok"
        )

        override suspend fun metrics(): DaemonMetricsSnapshot = DaemonMetricsSnapshot(
            daemonId = "synthetic-jvm-daemon",
            state = DaemonLifecycleState.RUNNING,
            pid = KNodeProcess.pid.toLong(),
            ipcConnected = true
        )

        override suspend fun logs(
            minimumLevel: DaemonLogLevel,
            searchQuery: String,
            limit: Int
        ): List<DaemonLogEntry> =
            bufferRef[0]?.filter(minimumLevel, searchQuery)?.takeLast(limit.coerceAtLeast(1)).orEmpty()

        override suspend fun getConfig(): Map<String, Any?> = emptyMap()

        override suspend fun updateConfig(values: Map<String, Any?>): Boolean = true

        override suspend fun triggerAction(actionId: String, payload: BinaryValue): Boolean = true

        override suspend fun shutdown(gracefulTimeoutMs: Long): Boolean = true
    }

    val exitCode = runBlocking {
        DaemonHost.run(
            args = args.toList(),
            service = service,
            registerSignalHandlers = true
        )
    }
    exitProcess(exitCode)
}

package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.daemon.DaemonActionIds
import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonIpcService
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.daemon.DaemonMetricsSnapshot

/**
 * [DaemonIpcService] adapter backed by a [DaemonSupervisor], serving supervisor health,
 * metrics, logs, configuration, and lifecycle actions for curses and remote attach.
 */
open class DaemonSupervisorIpcService(
    val supervisor: DaemonSupervisor,
    private val actionHandler: (suspend (actionId: String, args: Map<String, String>) -> Boolean)? = null
) : DaemonIpcService {

    override suspend fun health(): DaemonHealthSnapshot = supervisor.healthSnapshot()

    override suspend fun metrics(): DaemonMetricsSnapshot = supervisor.metricsSnapshot()

    override suspend fun logs(
        minimumLevel: DaemonLogLevel,
        searchQuery: String,
        limit: Int
    ): List<DaemonLogEntry> = supervisor.logs(minimumLevel, searchQuery).takeLast(limit.coerceAtLeast(1))

    override suspend fun getConfig(): Map<String, Any?> = supervisor.currentSettingsSnapshot()

    override suspend fun updateConfig(values: Map<String, Any?>): Boolean =
        supervisor.applySettingsUpdate(values)

    override suspend fun triggerAction(actionId: String, payload: BinaryValue): Boolean {
        return when (actionId) {
            DaemonActionIds.START -> {
                supervisor.start()
                true
            }
            DaemonActionIds.STOP -> {
                supervisor.stop("IPC stop requested")
                true
            }
            DaemonActionIds.RESTART -> {
                supervisor.restart("IPC restart requested")
                true
            }
            else -> {
                val args = payload.mapEntries
                    ?.mapNotNull { (k, v) -> v.asString()?.let { k to it } }
                    ?.toMap()
                    ?: emptyMap()
                actionHandler?.invoke(actionId, args) ?: false
            }
        }
    }

    override suspend fun shutdown(gracefulTimeoutMs: Long): Boolean {
        supervisor.stop("IPC shutdown requested")
        return true
    }
}

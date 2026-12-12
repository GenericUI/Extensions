package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogEntry
import com.nexustools.knode.daemon.DaemonMetricsSnapshot

/**
 * Observer interface for [DaemonSupervisor] lifecycle transitions, logs, health probes,
 * metrics updates, and crash events.
 */
interface DaemonSupervisorListener {
    fun onStateChanged(
        previous: DaemonLifecycleState,
        current: DaemonLifecycleState,
        reason: String? = null
    ) {}

    fun onLogAppended(entry: DaemonLogEntry) {}

    fun onHealthUpdated(snapshot: DaemonHealthSnapshot) {}

    fun onMetricsUpdated(snapshot: DaemonMetricsSnapshot) {}

    fun onCrashDetected(
        exitCode: Int?,
        signal: String?,
        attempt: Int,
        willRestart: Boolean
    ) {}

    fun onStartupError(failure: DaemonStartupFailure) {}
}

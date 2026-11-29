package com.nexustools.genericui.ext.daemongui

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
}

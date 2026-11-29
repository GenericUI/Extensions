package com.nexustools.genericui.ext.daemongui

/**
 * All 11 lifecycle states managed by [DaemonSupervisor].
 */
enum class DaemonLifecycleState(
    val displayName: String,
    val isActive: Boolean,
    val isTerminal: Boolean
) {
    UNCONFIGURED(displayName = "Unconfigured", isActive = false, isTerminal = false),
    INITIALIZING(displayName = "Initializing", isActive = true, isTerminal = false),
    STARTING(displayName = "Starting", isActive = true, isTerminal = false),
    CONNECTED_IDLE(displayName = "Connected (Idle)", isActive = true, isTerminal = false),
    RUNNING(displayName = "Running", isActive = true, isTerminal = false),
    PAUSED(displayName = "Paused", isActive = true, isTerminal = false),
    DEGRADED(displayName = "Degraded", isActive = true, isTerminal = false),
    STOPPING(displayName = "Stopping", isActive = false, isTerminal = false),
    STOPPED(displayName = "Stopped", isActive = false, isTerminal = true),
    CRASHED(displayName = "Crashed", isActive = false, isTerminal = true),
    RESTARTING(displayName = "Restarting", isActive = true, isTerminal = false)
}

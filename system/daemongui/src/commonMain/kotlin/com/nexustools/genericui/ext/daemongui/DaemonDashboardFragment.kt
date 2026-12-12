package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.component.surface.Card
import com.nexustools.genericui.component.typography.Badge
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorListener
import com.nexustools.knode.daemon.DaemonHealthSnapshot
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonMetricsSnapshot

/**
 * Built-in dashboard [Fragment] displaying live daemon lifecycle status, Start/Stop/Restart/Pause
 * controls, PID/uptime/restart metrics, and navigation actions to Settings and Logs.
 */
open class DaemonDashboardFragment(
    initialSupervisor: DaemonSupervisor? = null
) : Fragment() {

    val titleHeading: Heading = Heading("Daemon Dashboard", level = 4)
    val statusBadge: Badge = Badge("Unconfigured", type = BootstrapType.SECONDARY, pill = true)
    val pidLabel: Text = Text("PID: —")
    val uptimeLabel: Text = Text("Uptime: 0s")
    val restartsLabel: Text = Text("Restarts: 0")
    val ipcStatusLabel: Text = Text("IPC: Disconnected")
    val healthMessageLabel: Text = Text("No health data yet")

    val startButton: Button = Button("Start", type = BootstrapType.SUCCESS, size = BootstrapSize.SM)
    val stopButton: Button = Button("Stop", type = BootstrapType.DANGER, size = BootstrapSize.SM)
    val restartButton: Button = Button("Restart", type = BootstrapType.WARNING, size = BootstrapSize.SM)
    val pauseResumeButton: Button = Button("Pause", type = BootstrapType.SECONDARY, size = BootstrapSize.SM)
    val openSettingsButton: Button = Button("Settings", type = BootstrapType.PRIMARY, size = BootstrapSize.SM)
    val openLogsButton: Button = Button("Logs", type = BootstrapType.INFO, size = BootstrapSize.SM)

    var onOpenSettings: (() -> Unit)? = null
    var onOpenLogs: (() -> Unit)? = null

    private var boundSupervisor: DaemonSupervisor? = null
    private var listenerDispose: (() -> Unit)? = null
    private var currentState: DaemonLifecycleState = DaemonLifecycleState.UNCONFIGURED

    init {
        routeKey = "dashboard"
        pageTitle = "Daemon Dashboard"
        addClass("gui-daemon-dashboard")

        val root = VStack(SpacingScale.S3).apply {
            addChild(
                HStack(SpacingScale.S2).apply {
                    addChild(titleHeading)
                    addChild(statusBadge)
                }
            )
            addChild(
                Card(title = "Process & Metrics").apply {
                    addChild(
                        VStack(SpacingScale.S2).apply {
                            addChild(pidLabel)
                            addChild(uptimeLabel)
                            addChild(restartsLabel)
                            addChild(ipcStatusLabel)
                            addChild(healthMessageLabel)
                        }
                    )
                }
            )
            addChild(
                HStack(SpacingScale.S2).apply {
                    addChild(startButton)
                    addChild(stopButton)
                    addChild(restartButton)
                    addChild(pauseResumeButton)
                }
            )
            addChild(
                HStack(SpacingScale.S2).apply {
                    addChild(openSettingsButton)
                    addChild(openLogsButton)
                }
            )
        }
        addChild(root)

        startButton.onClick = { boundSupervisor?.start() }
        stopButton.onClick = { boundSupervisor?.stop() }
        restartButton.onClick = { boundSupervisor?.restart() }
        pauseResumeButton.onClick = {
            val sup = boundSupervisor
            if (sup != null) {
                if (sup.state == DaemonLifecycleState.PAUSED) {
                    sup.resume()
                } else {
                    sup.pause()
                }
            }
        }
        openSettingsButton.onClick = {
            val callback = onOpenSettings
            if (callback != null) {
                callback()
            } else {
                startFragment<DaemonSettingsFragment>()
            }
        }
        openLogsButton.onClick = {
            val callback = onOpenLogs
            if (callback != null) {
                callback()
            } else {
                startFragment<DaemonLogViewerFragment>()
            }
        }

        if (initialSupervisor != null) {
            bindSupervisor(initialSupervisor)
        } else {
            applyState(DaemonLifecycleState.UNCONFIGURED)
        }
    }

    fun bindSupervisor(supervisor: DaemonSupervisor) {
        listenerDispose?.invoke()
        boundSupervisor = supervisor
        val spec = supervisor.currentSpec
        if (spec != null && spec.displayName.isNotBlank()) {
            titleHeading.text = spec.displayName
        }
        applyMetrics(supervisor.metricsSnapshot())
        applyHealth(supervisor.healthSnapshot())

        listenerDispose = supervisor.addListener(object : DaemonSupervisorListener {
            override fun onStateChanged(
                previous: DaemonLifecycleState,
                current: DaemonLifecycleState,
                reason: String?
            ) {
                applyState(current)
                if (!reason.isNullOrBlank()) {
                    healthMessageLabel.text = reason
                }
            }

            override fun onHealthUpdated(snapshot: DaemonHealthSnapshot) {
                applyHealth(snapshot)
            }

            override fun onMetricsUpdated(snapshot: DaemonMetricsSnapshot) {
                applyMetrics(snapshot)
            }
        })
    }

    fun applyState(state: DaemonLifecycleState) {
        currentState = state
        statusBadge.text = state.displayName
        statusBadge.bootstrap.type = badgeTypeForState(state)

        val canStart = state == DaemonLifecycleState.STOPPED ||
            state == DaemonLifecycleState.CRASHED ||
            state == DaemonLifecycleState.UNCONFIGURED
        val canStop = state.isActive
        val canRestart = state != DaemonLifecycleState.UNCONFIGURED && state != DaemonLifecycleState.STOPPING
        val canPauseOrResume = state == DaemonLifecycleState.RUNNING ||
            state == DaemonLifecycleState.CONNECTED_IDLE ||
            state == DaemonLifecycleState.DEGRADED ||
            state == DaemonLifecycleState.PAUSED

        startButton.isEnabled = canStart
        stopButton.isEnabled = canStop
        restartButton.isEnabled = canRestart
        pauseResumeButton.isEnabled = canPauseOrResume
        pauseResumeButton.text = if (state == DaemonLifecycleState.PAUSED) "Resume" else "Pause"
    }

    fun applyMetrics(metrics: DaemonMetricsSnapshot) {
        applyState(metrics.state)
        pidLabel.text = "PID: ${metrics.pid?.toString() ?: "—"}"
        uptimeLabel.text = "Uptime: ${formatUptime(metrics.uptimeMs)}"
        restartsLabel.text = "Restarts: ${metrics.restartCount} (crashes: ${metrics.consecutiveCrashCount})"
        ipcStatusLabel.text = if (metrics.ipcConnected) "IPC: Connected" else "IPC: Disconnected"
    }

    fun applyHealth(health: DaemonHealthSnapshot) {
        applyState(health.state)
        val latency = if (health.latencyMs > 0L) " (${health.latencyMs} ms)" else ""
        healthMessageLabel.text = (health.message ?: if (health.healthy) "Healthy" else "Unhealthy") + latency
    }

    override fun onDestroy() {
        listenerDispose?.invoke()
        listenerDispose = null
        super.onDestroy()
    }

    companion object {
        fun badgeTypeForState(state: DaemonLifecycleState): BootstrapType = when (state) {
            DaemonLifecycleState.RUNNING -> BootstrapType.SUCCESS
            DaemonLifecycleState.CONNECTED_IDLE,
            DaemonLifecycleState.STARTING,
            DaemonLifecycleState.INITIALIZING -> BootstrapType.INFO
            DaemonLifecycleState.DEGRADED,
            DaemonLifecycleState.PAUSED,
            DaemonLifecycleState.RESTARTING -> BootstrapType.WARNING
            DaemonLifecycleState.CRASHED -> BootstrapType.DANGER
            DaemonLifecycleState.STOPPING,
            DaemonLifecycleState.STOPPED,
            DaemonLifecycleState.UNCONFIGURED -> BootstrapType.SECONDARY
        }

        fun formatUptime(uptimeMs: Long): String {
            val totalSecs = (uptimeMs / 1_000L).coerceAtLeast(0L)
            val hours = totalSecs / 3_600L
            val mins = (totalSecs % 3_600L) / 60L
            val secs = totalSecs % 60L
            return when {
                hours > 0L -> "${hours}h ${mins}m ${secs}s"
                mins > 0L -> "${mins}m ${secs}s"
                else -> "${secs}s"
            }
        }
    }
}

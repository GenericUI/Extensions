package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorIpcService
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogBuffer
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.BooleanFieldSpec
import com.nexustools.knode.schema.IntFieldSpec
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.StringFieldSpec

@JestSuite
val daemonFragmentsAndIpcSuite: JestSuiteNode = jestSuite("DaemonFragmentsAndIpcTest") {

    it("DaemonLogViewerFragment filters logs by severity/search, toggles followTail, and invokes clear/export callbacks") {
        val buffer = DaemonLogBuffer(capacity = 10)
        val viewer = DaemonLogViewerFragment(buffer)

        viewer.appendLog(DaemonLogLevel.DEBUG, "ipc", "ping sent", 100L)
        viewer.appendLog(DaemonLogLevel.INFO, "daemon", "ready on port 9090", 200L)
        viewer.appendLog(DaemonLogLevel.WARN, "daemon", "slow response", 300L)
        viewer.appendLog(DaemonLogLevel.ERROR, "daemon", "crash detected", 400L)

        expect(viewer.filteredEntries.size).toEqual(4)
        expect(viewer.emptyLabel.isVisible).toBe(false)

        viewer.setSeverityFilter(DaemonLogLevel.WARN)
        expect(viewer.filteredEntries.size).toEqual(2)

        viewer.setSearchFilter("crash")
        expect(viewer.filteredEntries.size).toEqual(1)
        expect(viewer.filteredEntries[0].level).toEqual(DaemonLogLevel.ERROR)

        viewer.setFollowTailEnabled(false)
        expect(viewer.followTail).toBe(false)
        expect(viewer.followTailSwitch.isChecked).toBe(false)

        var exportedPayload = ""
        var clearedCount = 0
        viewer.onExportRequested = { exportedPayload = it }
        viewer.onClearRequested = { clearedCount++ }

        exportedPayload = viewer.exportFilteredLogs()
        expect(exportedPayload.contains("crash detected")).toBe(true)

        viewer.clearLogs()
        expect(clearedCount).toEqual(1)
        expect(viewer.filteredEntries.size).toEqual(0)
        expect(viewer.emptyLabel.isVisible).toBe(true)
        viewer.onDestroy()
    }

    it("DaemonSettingsFragment validates SchemaForm values, tracks dirty state, and applies settings over DaemonIpcBridge") {
        val schema = ObjectSchema(
            id = "daemon_cfg",
            title = "Daemon Config",
            nodes = listOf(
                StringFieldSpec(key = "endpointName", label = "Endpoint Name", defaultValue = "caster", required = true),
                IntFieldSpec(key = "port", label = "Listen Port", defaultValue = 9090, min = 1024, max = 65535),
                BooleanFieldSpec(key = "verboseLogs", label = "Verbose Logs", defaultValue = false)
            )
        )

        val supervisor = DaemonSupervisor()
        supervisor.configure(
            DaemonSpec(
                daemonId = "caster",
                displayName = "Episode Caster",
                initialSettings = mapOf("endpointName" to "caster", "port" to 9090, "verboseLogs" to false)
            )
        )

        val bridge = DaemonIpcBridge.createInMemory()
        bridge.serve(DaemonSupervisorIpcService(supervisor))
        expect(bridge.startServer("caster-cfg-ipc")).toBe(true)
        expect(bridge.connectClient("caster-cfg-ipc")).toBe(true)

        DaemonGuiExtension.resetForTesting()
        DaemonGuiExtension.install(DaemonGuiOptions(daemonId = "caster", settingsSchema = schema))
        try {
            val settingsFragment = DaemonSettingsFragment(
                initialValues = supervisor.currentSettingsSnapshot(),
                ipcBridge = bridge
            )

            expect(settingsFragment.isDirty).toBe(false)
            settingsFragment.schemaForm!!.findField("endpointName")!!.value = "caster-prod"
            settingsFragment.schemaForm!!.findField("port")!!.value = 9444
            expect(settingsFragment.isDirty).toBe(true)

            var savedSnapshot: Map<String, Any?>? = null
            settingsFragment.onSaved = { savedSnapshot = it }

            val validResult = settingsFragment.validate()
            expect(validResult.isValid).toBe(true)

            val applied = settingsFragment.saveAndApply()
            expect(applied).toBe(true)
            expect(settingsFragment.isDirty).toBe(false)
            expect(savedSnapshot?.get("endpointName")).toBe("caster-prod")
            expect((supervisor.currentSettingsSnapshot()["port"] as? Number)?.toInt()).toEqual(9444)

            settingsFragment.schemaForm!!.findField("endpointName")!!.value = ""
            expect(settingsFragment.validate().isValid).toBe(false)
            expect(settingsFragment.saveAndApply()).toBe(false)

            settingsFragment.resetChanges()
            expect(settingsFragment.isDirty).toBe(false)

            settingsFragment.onDestroy()
        } finally {
            DaemonGuiExtension.resetForTesting()
            bridge.close()
            supervisor.dispose()
        }
    }

    it("DaemonTrayManager and DaemonDashboardFragment wire management controls cleanly", timeoutMs = 5000L) {
        val supervisor = DaemonSupervisor()
        supervisor.configure(DaemonSpec(daemonId = "caster", displayName = "Caster Daemon", ipcEndpoint = "caster-ipc"))

        val dashboard = DaemonDashboardFragment(supervisor)
        expect(dashboard.titleHeading.text).toBe("Caster Daemon")
        expect(dashboard.statusBadge.text).toBe("Stopped")
        expect(dashboard.startButton.isEnabled).toBe(true)
        expect(dashboard.stopButton.isEnabled).toBe(false)

        val tray = DaemonTrayManager(supervisor)
        val stoppedActions = tray.buildActions(DaemonLifecycleState.STOPPED)
        expect(stoppedActions.first { it.id == DaemonTrayMenuAction.ACTION_START }.enabled).toBe(true)
        expect(stoppedActions.first { it.id == DaemonTrayMenuAction.ACTION_STOP }.enabled).toBe(false)
        expect(stoppedActions.any { it.id == DaemonTrayMenuAction.ACTION_QUIT }).toBe(true)
        expect(tray.resolveTooltip(DaemonLifecycleState.RUNNING)).toBe("Caster Daemon — Running")

        dashboard.onDestroy()
        supervisor.dispose()
    }
}

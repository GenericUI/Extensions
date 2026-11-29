package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.schema.BooleanFieldSpec
import com.nexustools.genericui.ext.schema.IntFieldSpec
import com.nexustools.genericui.ext.schema.ObjectSchema
import com.nexustools.genericui.ext.schema.StringFieldSpec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val daemonFragmentsAndIpcSuite: JestSuiteNode = jestSuite("DaemonFragmentsAndIpcTest") {

    it("DaemonLogBuffer enforces ring-buffer capacity, filters by severity and query, and exports text") {
        val buffer = DaemonLogBuffer(capacity = 3)
        buffer.append(DaemonLogLevel.TRACE, "net", "trace frame", 10L)
        buffer.append(DaemonLogLevel.DEBUG, "ipc", "debug handshake", 20L)
        buffer.append(DaemonLogLevel.INFO, "worker", "started job alpha", 30L)
        buffer.append(DaemonLogLevel.ERROR, "worker", "failed job beta", 40L)

        // Oldest TRACE entry evicted by capacity=3
        expect(buffer.size).toEqual(3)
        expect(buffer.snapshot().first().level).toEqual(DaemonLogLevel.DEBUG)

        val warnAndAbove = buffer.filter(minimumLevel = DaemonLogLevel.WARN)
        expect(warnAndAbove.size).toEqual(1)
        expect(warnAndAbove[0].message).toBe("failed job beta")

        val searchMatches = buffer.filter(minimumLevel = DaemonLogLevel.DEBUG, searchQuery = "ALPHA")
        expect(searchMatches.size).toEqual(1)
        expect(searchMatches[0].source).toBe("worker")

        val exported = buffer.exportText(minimumLevel = DaemonLogLevel.INFO)
        expect(exported.contains("started job alpha")).toBe(true)
        expect(exported.contains("failed job beta")).toBe(true)
        expect(exported.contains("debug handshake")).toBe(false)

        buffer.clear()
        expect(buffer.size).toEqual(0)
    }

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
                settingsSchema = schema,
                initialSettings = mapOf("endpointName" to "caster", "port" to 9090, "verboseLogs" to false)
            )
        )

        val bridge = DaemonIpcBridge.createInMemory()
        bridge.bindSupervisor(supervisor)
        expect(bridge.startServer("caster-cfg-ipc")).toBe(true)
        expect(bridge.connectClient("caster-cfg-ipc")).toBe(true)

        val settingsFragment = DaemonSettingsFragment(
            initialSchema = schema,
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

        // Invalid required field prevents saveAndApply()
        settingsFragment.schemaForm!!.findField("endpointName")!!.value = ""
        expect(settingsFragment.validate().isValid).toBe(false)
        expect(settingsFragment.saveAndApply()).toBe(false)

        settingsFragment.resetChanges()
        expect(settingsFragment.isDirty).toBe(false)

        settingsFragment.onDestroy()
        bridge.close()
        supervisor.dispose()
    }

    it("DaemonIpcBridge performs full RPC exchange, event relay, and graceful shutdown cleanly over in-memory transport") {
        val bridge = DaemonIpcBridge.createInMemory()
        val supervisor = DaemonSupervisor(ipcBridge = bridge)
        supervisor.configure(DaemonSpec(daemonId = "ipc-unit", displayName = "IPC Unit"))
        supervisor.appendLog(DaemonLogLevel.INFO, "unit", "hello over ipc")

        val receivedEvents = mutableListOf<String>()
        bridge.bindSupervisor(
            supervisor = supervisor,
            actionHandler = { actionId, _ -> actionId == "reload" }
        )
        bridge.onEvent { ev -> receivedEvents += ev.eventName }

        expect(bridge.startServer("ipc-unit-channel")).toBe(true)
        expect(bridge.connectClient("ipc-unit-channel")).toBe(true)

        val health = bridge.ping()
        expect(health.state).toEqual(DaemonLifecycleState.STOPPED)

        val metrics = bridge.getStatus()
        expect(metrics.daemonId).toBe("ipc-unit")
        expect(metrics.ipcConnected).toBe(true)

        val logs = bridge.getLogs(minimumLevel = DaemonLogLevel.INFO)
        expect(logs.any { it.message == "hello over ipc" }).toBe(true)

        expect(bridge.updateConfig(mapOf("mode" to "fast"))).toBe(true)
        expect(bridge.getConfig()["mode"]).toBe("fast")
        expect(bridge.triggerAction("reload")).toBe(true)
        expect(bridge.shutdown()).toBe(true)

        supervisor.appendLog(DaemonLogLevel.WARN, "unit", "streamed event log")
        expect(DaemonIpcOp.EVENT_LOG in receivedEvents).toBe(true)

        bridge.close()
        supervisor.dispose()
    }

    it("DaemonTrayManager, DaemonDashboardFragment, DaemonCursesSession, and DaemonRemoteBridge wire management controls cleanly over supported transports") {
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

        val bridge = DaemonIpcBridge.createInMemory()
        val remote = DaemonRemoteBridge(supervisor = supervisor, ipcBridge = bridge)
        expect(remote.supportedTransports.contains(RemoteTransportKind.TCP)).toBe(true)
        expect(remote.supportedTransports.contains(RemoteTransportKind.TLS)).toBe(true)
        expect(remote.supportedTransports.contains(RemoteTransportKind.IPC)).toBe(true)
        expect(remote.supportedTransports.contains(RemoteTransportKind.WEBSOCKET)).toBe(true)
        expect(remote.supportedTransports.contains(RemoteTransportKind.IN_MEMORY)).toBe(true)

        val serverCfg = remote.buildServerConfig(
            transport = RemoteTransportKind.IN_MEMORY,
            inMemoryEndpointName = "caster-test-loopback"
        )
        expect(remote.start(serverCfg)).toBe(true)
        expect(remote.isListening).toBe(true)
        expect(remote.activeRoute()).toBe("dashboard")

        remote.openSettings()
        expect(remote.activeRoute()).toBe("settings")
        remote.openLogs()
        expect(remote.activeRoute()).toBe("logs")
        remote.openDashboard()
        expect(remote.activeRoute()).toBe("dashboard")

        remote.dispose()
        dashboard.onDestroy()
        bridge.close()
        supervisor.dispose()
    }
}

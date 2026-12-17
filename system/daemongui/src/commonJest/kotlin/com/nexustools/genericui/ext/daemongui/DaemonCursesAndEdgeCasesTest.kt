package com.nexustools.genericui.ext.daemongui

import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisorIpcService
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.ObjectSchema
import com.nexustools.knode.schema.StringFieldSpec

@JestSuite
val daemonCursesAndEdgeCasesSuite: JestSuiteNode = jestSuite("DaemonCursesAndEdgeCasesTest") {

    it("DaemonCursesSession navigates routes, connects IPC, and disposes cleanly") {
        val schema = ObjectSchema(
            id = "curses_cfg",
            title = "Curses Config",
            nodes = listOf(StringFieldSpec(key = "host", label = "Host", defaultValue = "127.0.0.1"))
        )
        val supervisor = DaemonSupervisor()
        supervisor.configure(DaemonSpec(daemonId = "curses-d", displayName = "Curses Daemon"))
        val bridge = DaemonIpcBridge.createInMemory()
        bridge.serve(DaemonSupervisorIpcService(supervisor))
        expect(bridge.startServer("curses-chan")).toBe(true)

        val session = DaemonCursesSession(supervisor, bridge, settingsSchema = schema)
        expect(session.isDisposed).toBe(false)
        expect(session.activeRoute).toBe("dashboard")
        expect(session.settingsFragment.schemaForm).toBeNotNull()
        expect(session.connectIpc("curses-chan")).toBe(true)

        session.openSettings()
        expect(session.activeRoute).toBe("settings")
        session.openLogs()
        expect(session.activeRoute).toBe("logs")
        session.openDashboard()
        expect(session.activeRoute).toBe("dashboard")

        session.dispose()
        expect(session.isDisposed).toBe(true)
        session.navigateTo("logs")
        expect(session.activeRoute).toBeNull()

        bridge.close()
        supervisor.dispose()
    }

    it("DaemonTrayManager supports custom actions, sorting, removal, and tooltip variants") {
        val supervisor = DaemonSupervisor()
        val tray = DaemonTrayManager(supervisor)
        expect(tray.resolveTooltip(DaemonLifecycleState.UNCONFIGURED)).toBe("DaemonGui — Unconfigured")

        supervisor.configure(DaemonSpec(daemonId = "tray-d", displayName = "Tray Daemon"))
        tray.addCustomAction(DaemonTrayMenuAction(id = "z-act", label = "Z", order = 90))
        tray.addCustomAction(DaemonTrayMenuAction(id = "a-act", label = "A", order = 5))
        val actions = tray.buildActions(DaemonLifecycleState.RUNNING)
        expect(actions.any { it.id == "a-act" }).toBe(true)
        expect(actions.any { it.id == "z-act" }).toBe(true)
        expect(actions.first { it.id == DaemonTrayMenuAction.ACTION_START }.enabled).toBe(false)
        expect(actions.first { it.id == DaemonTrayMenuAction.ACTION_STOP }.enabled).toBe(true)

        tray.removeCustomAction("a-act")
        expect(tray.buildActions().none { it.id == "a-act" }).toBe(true)
        tray.clearCustomActions()
        expect(tray.buildActions().none { it.id == "z-act" }).toBe(true)
        supervisor.dispose()
    }

    it("DaemonGuiOptions, DaemonGuiExtension, and DaemonGuiServiceWorker cover schema wiring and worker lifecycle") {
        val schema = ObjectSchema(
            id = "svc_cfg",
            title = "Service Config",
            nodes = listOf(StringFieldSpec(key = "endpoint", label = "Endpoint", defaultValue = "bg-ep"))
        )
        DaemonGuiExtension.resetForTesting()
        try {
            val opts = DaemonGuiOptions(
                daemonId = "bg-svc",
                daemonDisplayName = "Background Service",
                daemonExecutableName = "",
                ipcEndpointName = "bg-ep",
                settingsSchema = schema
            )
            DaemonGuiExtension.install(opts)
            val spec = opts.toDaemonSpec()
            expect(spec.daemonId).toBe("bg-svc")
            expect(spec.ipcEndpoint).toBe("bg-ep")
            expect(DaemonGuiExtension.resolveSettingsSchema()?.id).toBe("svc_cfg")

            DaemonGuiExtension.registerFragmentDescriptor(
                DaemonGuiFragmentDescriptor("dash", "Dashboard", "/dashboard", DaemonDashboardFragment::class)
            )
            expect(DaemonGuiExtension.registeredFragmentDescriptors().size).toBe(1)
            DaemonGuiExtension.onAppShutdown(null)

            val worker = object : DaemonGuiServiceWorker() {
                override fun configureCustomTrayActions(): List<DaemonTrayMenuAction> =
                    listOf(DaemonTrayMenuAction("custom", "Custom"))
            }
            worker.onStart()
            expect(worker.supervisor.currentSpec?.daemonId).toBe("bg-svc")
            expect(worker.trayManager.buildActions().any { it.id == "custom" }).toBe(true)
            worker.onStop()
            expect(worker.supervisor.state != DaemonLifecycleState.RUNNING).toBe(true)
            expect(worker.ipcBridge.isServerRunning).toBe(false)
        } finally {
            DaemonGuiExtension.resetForTesting()
        }
    }
}

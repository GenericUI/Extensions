package com.nexustools.genericui.ext.daemongui

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.modules.os.KNodeOs
import com.nexustools.knode.modules.path.KNodePath
import com.nexustools.knode.runtime.KNodeProcess

@JestSuite
val daemonSystemIpcAndSpawnerSuite: JestSuiteNode = jestSuite("DaemonSystemIpcAndSpawnerTest") {

    it("KNodeDaemonIpcTransport exchanges typed RPC requests and events over local knode ipc") {
        if (KNodeProcess.platform == "ios" || KNodeProcess.platform == "android") {
            expect(PlatformDaemonIpcTransportFactory.isSupported).toBe(false)
            return@it
        }

        val runtimeDir = KNodePath.join(
            KNodeOs.tmpdir(),
            "genericui-daemongui-ipc-${KNodeProcess.pid}"
        )
        val endpoint = "daemongui-sys-test-${KNodeProcess.pid}"

        val serverBridge = DaemonIpcBridge(PlatformDaemonIpcTransportFactory.createTransport())
        val clientBridge = DaemonIpcBridge(PlatformDaemonIpcTransportFactory.createTransport())

        try {
            expect(serverBridge.isSupported).toBe(true)

            val supervisor = DaemonSupervisor()
            supervisor.configure(
                DaemonSpec(
                    daemonId = "sys-daemon",
                    displayName = "System Test Daemon",
                    ipcEndpoint = endpoint,
                    autoStart = false,
                    healthCheckIntervalMs = 0L
                )
            )
            supervisor.appendLog(DaemonLogLevel.INFO, source = "ipc-test", message = "system ipc boot log")
            var observedAction: String? = null
            var observedForce: String? = null
            serverBridge.bindSupervisor(
                supervisor = supervisor,
                actionHandler = { actionId, args ->
                    if (actionId == "custom-refresh") {
                        observedAction = actionId
                        observedForce = args["force"]
                        true
                    } else {
                        false
                    }
                }
            )

            expect(serverBridge.startServer(endpoint, runtimeDir)).toBe(true)
            expect(clientBridge.connectClient(endpoint, runtimeDir)).toBe(true)

            val healthSnap = clientBridge.ping(timeoutMs = 3_000L)
            expect(healthSnap.state).toEqual(DaemonLifecycleState.STOPPED)

            val metricsSnap = clientBridge.getStatus(timeoutMs = 3_000L)
            expect(metricsSnap.daemonId).toBe("sys-daemon")
            expect(metricsSnap.state).toEqual(DaemonLifecycleState.STOPPED)

            val logs = clientBridge.getLogs(minimumLevel = DaemonLogLevel.INFO, timeoutMs = 3_000L)
            expect(logs.any { it.message == "system ipc boot log" }).toBe(true)

            val updated = clientBridge.updateConfig(mapOf("port" to 9091), timeoutMs = 3_000L)
            expect(updated).toBe(true)
            expect((supervisor.currentSettingsSnapshot()["port"] as? Number)?.toInt()).toEqual(9091)

            val actionOk = clientBridge.triggerAction(
                actionId = "custom-refresh",
                args = mapOf("force" to "true"),
                timeoutMs = 3_000L
            )
            expect(actionOk).toBe(true)
            expect(observedAction).toBe("custom-refresh")
            expect(observedForce).toBe("true")

            supervisor.dispose()
        } finally {
            clientBridge.close()
            serverBridge.close()
        }
    }

    it("PlatformDaemonProcessSpawner reports accurate platform capability without touching java APIs") {
        val isMobileSandbox = KNodeProcess.platform == "ios" || KNodeProcess.platform == "android"
        expect(PlatformDaemonProcessSpawner.isSupported).toEqual(!isMobileSandbox)
    }
}

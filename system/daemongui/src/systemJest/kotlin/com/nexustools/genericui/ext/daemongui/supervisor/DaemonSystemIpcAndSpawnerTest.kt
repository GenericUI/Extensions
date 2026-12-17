package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.daemon.DaemonLogLevel
import com.nexustools.knode.daemon.PlatformDaemonIpcTransportFactory
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.modules.os.KNodeOs
import com.nexustools.knode.modules.path.KNodePath
import com.nexustools.knode.runtime.KNodeProcess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

@JestSuite
val daemonSystemIpcAndSpawnerSuite: JestSuiteNode = jestSuite("DaemonSystemIpcAndSpawnerTest") {

    it("DaemonSupervisorIpcService exchanges typed RPC requests over local knode ipc", timeoutMs = 10_000L) {
        val plat = KNodeOs.platform().trim().lowercase()
        if (plat == "ios" || plat == "android") {
            expect(PlatformDaemonIpcTransportFactory.isSupported).toBe(false)
            return@it
        }

        val runtimeDir = KNodePath.join(
            KNodeOs.tmpdir(),
            "daemongui-ipc-${KNodeProcess.pid}"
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
            serverBridge.serve(
                DaemonSupervisorIpcService(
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

    it("PlatformDaemonProcessSpawner spawns a real child process and streams stdout lines on desktop/JVM", timeoutMs = 10_000L) {
        val plat = KNodeOs.platform().trim().lowercase()
        val isMobileSandbox = plat == "ios" || plat == "android"
        expect(PlatformDaemonProcessSpawner.isSupported).toEqual(!isMobileSandbox)
        if (isMobileSandbox) return@it

        val isWindows = plat == "win32" || plat.startsWith("win")
        val spec = if (isWindows) {
            DaemonSpec(
                daemonId = "echo-test",
                displayName = "Echo Test",
                executablePath = "cmd.exe",
                args = listOf("/d", "/s", "/c", "echo daemongui-spawn-ok")
            )
        } else {
            DaemonSpec(
                daemonId = "echo-test",
                displayName = "Echo Test",
                executablePath = "/bin/sh",
                args = listOf("-c", "echo daemongui-spawn-ok")
            )
        }

        val handle = PlatformDaemonProcessSpawner.spawn(spec)
        val stdoutLines = mutableListOf<String>()
        val exitCodeDeferred = CompletableDeferred<Int?>()
        val unsubOut = handle.onStdoutLine { line -> stdoutLines += line }
        val unsubExit = handle.onExit { code, _ -> exitCodeDeferred.complete(code) }

        val exitCode = withTimeout(5_000L) { exitCodeDeferred.await() }
        expect(exitCode).toEqual(0)
        expect(stdoutLines.any { it.contains("daemongui-spawn-ok") }).toBe(true)

        unsubOut()
        unsubExit()
        handle.close()
    }
}

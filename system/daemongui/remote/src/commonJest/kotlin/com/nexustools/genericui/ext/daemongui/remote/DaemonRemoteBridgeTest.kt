package com.nexustools.genericui.ext.daemongui.remote

import com.nexustools.genericui.ext.daemongui.DaemonDashboardFragment
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val daemonRemoteBridgeSuite: JestSuiteNode = jestSuite("DaemonRemoteBridgeTest") {

    it("DaemonRemoteBridge hosts RemoteUiServer and tracks RemoteClientSession connections over in-memory transport", timeoutMs = 5000L) {
        val supervisor = DaemonSupervisor()
        supervisor.configure(DaemonSpec(daemonId = "rem-d", displayName = "Remote Daemon"))
        val bridge = DaemonIpcBridge.createInMemory()
        val remote = DaemonRemoteBridge(supervisor, bridge)

        var connectedCount = 0
        var disconnectedCount = 0
        remote.onClientSessionConnected = { connectedCount++ }
        remote.onClientSessionDisconnected = { disconnectedCount++ }

        val serverCfg = remote.buildServerConfig(
            transport = RemoteTransportKind.IN_MEMORY,
            inMemoryEndpointName = "daemon-rem-ep"
        )
        expect(remote.start(serverCfg)).toBe(true)
        val connectCfg = remote.buildConnectConfig()
        val client = RemoteUiClient(
            connectCfg,
            RemoteClientCapabilitiesSnapshot(viewportWidth = 800, viewportHeight = 600)
        )
        client.connect()
        expect(client.isConnected).toBe(true)
        expect(connectedCount).toBe(1)
        expect(remote.activeConnectionCount).toBe(1)
        expect(remote.activeSessions().size).toBe(1)
        expect(remote.activeSessions().first().hostedFragment is DaemonDashboardFragment).toBe(true)

        client.close()
        expect(disconnectedCount).toBe(1)
        expect(remote.activeConnectionCount).toBe(0)

        remote.dispose()
        expect(remote.isDisposed).toBe(true)
        bridge.close()
        supervisor.dispose()
    }

    it("DaemonRemoteBridge wires routes and transport capabilities cleanly over supported transports", timeoutMs = 5000L) {
        val supervisor = DaemonSupervisor()
        supervisor.configure(DaemonSpec(daemonId = "caster", displayName = "Caster Daemon", ipcEndpoint = "caster-ipc"))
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
        bridge.close()
        supervisor.dispose()
    }
}

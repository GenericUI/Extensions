package com.nexustools.genericui.ext.daemongui.remote

import com.nexustools.genericui.ext.daemongui.DaemonCursesSession
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSpec
import com.nexustools.genericui.ext.daemongui.supervisor.DaemonSupervisor
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.spi.RemoteClientCapabilitiesSnapshot
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave7DaemonRemoteBridgeCoverageSuite: JestSuiteNode = jestSuite("Wave7DaemonRemoteBridgeCoverageTest") {

    it("covers unconfigured defaults, config builders, bound properties, and pre-start state", timeoutMs = 5000L) {
        val supervisor = DaemonSupervisor()
        var factoryCalls = 0
        val remote = DaemonRemoteBridge(
            supervisor = supervisor,
            ipcBridge = null,
            sessionFactory = {
                factoryCalls++
                DaemonCursesSession(supervisor = supervisor, ipcBridge = null)
            }
        )

        expect(remote.isListening).toBe(false)
        expect(remote.boundPort).toBe(0)
        expect(remote.boundAddress).toBe("")
        expect(remote.activeRoute()).toBe(null)
        expect(remote.activeServerConfig).toBe(null)
        expect(remote.activeConnectConfig).toBe(null)
        expect(remote.onError).toBe(null)

        val defaultServerCfg = remote.buildServerConfig()
        expect(defaultServerCfg.transport).toBe(RemoteTransportKind.IPC)
        expect(defaultServerCfg.ipcChannelName).toBe("daemongui-remote")
        expect(defaultServerCfg.inMemoryEndpointName).toBe("daemongui-remote-loopback")
        expect(defaultServerCfg.serverName).toBe("DaemonGui Remote")

        val defaultConnectCfg = remote.buildConnectConfig()
        expect(defaultConnectCfg.transport).toBe(RemoteTransportKind.IPC)
        expect(defaultConnectCfg.host).toBe("127.0.0.1")
        expect(defaultConnectCfg.port).toBe(RemoteTransportKind.IPC.defaultPort)
        expect(defaultConnectCfg.ipcChannelName).toBe("daemongui-remote")
        expect(defaultConnectCfg.inMemoryEndpointName).toBe("daemongui-remote-loopback")
        expect(defaultConnectCfg.sessionToken).toBe("")

        // Blank displayName/ipcEndpoint/daemonId fallbacks
        supervisor.configure(DaemonSpec(daemonId = "", displayName = "", ipcEndpoint = ""))
        val blankSpecServerCfg = remote.buildServerConfig()
        expect(blankSpecServerCfg.ipcChannelName).toBe("daemongui-remote")
        expect(blankSpecServerCfg.inMemoryEndpointName).toBe("daemongui-remote-loopback")
        expect(blankSpecServerCfg.serverName).toBe("DaemonGui Remote")

        // Configured daemonId fallback when ipcEndpoint is blank
        supervisor.configure(DaemonSpec(daemonId = "my-daemon", displayName = "My Daemon", ipcEndpoint = ""))
        val idFallbackCfg = remote.buildServerConfig()
        expect(idFallbackCfg.ipcChannelName).toBe("my-daemon-remote")
        expect(idFallbackCfg.inMemoryEndpointName).toBe("my-daemon-remote-loopback")
        expect(idFallbackCfg.serverName).toBe("My Daemon")

        expect(factoryCalls).toBe(0)
        remote.dispose()
        // Idempotent second dispose
        remote.dispose()
        expect(remote.isDisposed).toBe(true)
        // Start after dispose returns false
        expect(remote.start(defaultServerCfg)).toBe(false)
        supervisor.dispose()
    }

    it("covers startFromConnectConfig, active connection cleanup on stop, and TCP boundPort/boundAddress", timeoutMs = 5000L) {
        val supervisor = DaemonSupervisor()
        supervisor.configure(DaemonSpec(daemonId = "w7-rem", displayName = "", ipcEndpoint = "w7-ep"))
        val bridge = DaemonIpcBridge.createInMemory()
        val remote = DaemonRemoteBridge(supervisor = supervisor, ipcBridge = bridge)

        val errors = mutableListOf<Throwable>()
        remote.onError = { errors += it }

        val connectCfgIn = RemoteConnectConfig(
            transport = RemoteTransportKind.IN_MEMORY,
            host = "127.0.0.1",
            port = 0,
            ipcChannelName = "w7-ipc",
            inMemoryEndpointName = "w7-daemon-remote-ep",
            sessionToken = "tok-123"
        )
        expect(remote.startFromConnectConfig(connectCfgIn)).toBe(true)
        expect(remote.activeServerConfig?.requireToken).toBe("tok-123")
        expect(remote.activeServerConfig?.serverName).toBe("DaemonGui Remote")
        expect(remote.activeConnectConfig?.sessionToken).toBe("tok-123")

        val client = RemoteUiClient(
            remote.buildConnectConfig(),
            RemoteClientCapabilitiesSnapshot(viewportWidth = 800, viewportHeight = 600)
        )
        client.connect()
        expect(remote.activeConnectionCount).toBe(1)

        // stop() while client connection is still open closes active sessions
        remote.stop()
        expect(remote.isListening).toBe(false)
        expect(remote.activeConnectionCount).toBe(0)
        client.close()

        // startFromConnectConfig with blank token maps requireToken to null and starts over TCP ephemeral port
        val tcpCfg = RemoteConnectConfig(
            transport = RemoteTransportKind.TCP,
            host = "127.0.0.1",
            port = 0,
            sessionToken = "   "
        )
        expect(remote.startFromConnectConfig(tcpCfg)).toBe(true)
        expect(remote.activeServerConfig?.requireToken).toBe(null)
        expect(remote.boundPort > 0).toBe(true)
        expect(remote.boundAddress.isNotEmpty()).toBe(true)

        val rebuilt = remote.buildConnectConfig()
        expect(rebuilt.port).toBe(remote.boundPort)
        expect(rebuilt.wsUrl.contains(":${remote.boundPort}")).toBe(true)

        remote.dispose()
        expect(remote.isDisposed).toBe(true)
        bridge.close()
        supervisor.dispose()
    }
}

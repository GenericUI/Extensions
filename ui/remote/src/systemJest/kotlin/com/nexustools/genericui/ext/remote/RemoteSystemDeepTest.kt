package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

@JestSuite
val remoteSystemDeepSuite: JestSuiteNode = jestSuite("RemoteSystemDeepTest") {

    it("covers TCP server shutdown goodbye, disconnect callback, and WebSocket unbound failure") {
        val prevFactory = GenericUI.activeFactory
        try {
            val server = RemoteUiServer(
                RemoteServerConfig(
                    transport = RemoteTransportKind.TCP,
                    host = "127.0.0.1",
                    port = 0,
                    serverName = "Shutdown Test TCP"
                )
            ) {
                object : Fragment() {
                    init {
                        pageTitle = "TCP Deep"
                        addChild(Text("TCP Body"))
                    }
                }
            }.start()

            try {
                expect(server.boundAddress.isNotBlank()).toBe(true)
                val port = server.boundPort
                val client = RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.TCP,
                        host = "127.0.0.1",
                        port = port,
                        connectTimeoutMs = 4000L
                    )
                )
                var disconnectReason: String? = null
                client.onDisconnected = { disconnectReason = it }
                client.connect()

                var waited = 0
                while (waited < 100 && client.snapshotComponents().values.none { it is Text }) {
                    delay(20)
                    waited++
                }
                expect(server.activeSessions().size).toBe(1)

                // Shutting down server notifies connected client with goodbye/disconnect
                server.close()
                waited = 0
                while (waited < 100 && disconnectReason == null) {
                    delay(20)
                    waited++
                }
                expect(disconnectReason != null).toBe(true)
                client.close(sendGoodbye = false)
            } finally {
                server.close()
            }

            // Unbound WebSocket & IPC failures fail fast
            var wsFailed = false
            try {
                RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.WEBSOCKET,
                        host = "127.0.0.1",
                        port = 1,
                        wsUrl = "ws://127.0.0.1:1/remote",
                        connectTimeoutMs = 400L
                    )
                ).connect()
            } catch (_: Throwable) {
                wsFailed = true
            }
            expect(wsFailed).toBe(true)
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            }
        }
    }
}

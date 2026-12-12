package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.layout.VStack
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
val remoteSystemTransportSuite: JestSuiteNode = jestSuite("RemoteSystemTransportTest") {

    it("connects over live TCP loopback, enforces token auth, and dispatches remote clicks") {
        val prevFactory = GenericUI.activeFactory
        try {
            var serverClicks = 0
            lateinit var serverLabel: Text
            val server = RemoteUiServer(
                config = RemoteServerConfig(
                    transport = RemoteTransportKind.TCP,
                    host = "127.0.0.1",
                    port = 0,
                    requireToken = "secret-tcp-token",
                    serverName = "TCP Test Server"
                )
            ) {
                object : Fragment() {
                    init {
                        pageTitle = "TCP Studio"
                        serverLabel = Text("count=0")
                        val btn = Button("Increment").apply {
                            setOnClick {
                                serverClicks++
                                serverLabel.text = "count=$serverClicks"
                            }
                        }
                        addChild(VStack().apply {
                            addChild(serverLabel)
                            addChild(btn)
                        })
                    }
                }
            }.start()

            try {
                expect(server.isListening).toBe(true)
                val tcpPort = server.boundPort
                expect(tcpPort > 0).toBe(true)

                // Wrong token must be rejected
                var rejected = false
                try {
                    val badClient = RemoteUiClient(
                        RemoteConnectConfig(
                            transport = RemoteTransportKind.TCP,
                            host = "127.0.0.1",
                            port = tcpPort,
                            sessionToken = "wrong-token",
                            connectTimeoutMs = 3000L
                        )
                    )
                    badClient.connect()
                } catch (_: Throwable) {
                    rejected = true
                }
                expect(rejected).toBe(true)

                // Valid token connects and receives full tree
                val client = RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.TCP,
                        host = "127.0.0.1",
                        port = tcpPort,
                        sessionToken = "secret-tcp-token",
                        connectTimeoutMs = 5000L
                    )
                ).connect()

                try {
                    var waited = 0
                    while (waited < 100 && client.snapshotComponents().values.none { it is Button }) {
                        delay(20)
                        waited++
                    }
                    expect(client.isConnected).toBe(true)
                    expect(client.serverName).toBe("TCP Test Server")

                    val clientBtn = client.snapshotComponents().values.filterIsInstance<Button>().first()
                    val clientText = client.snapshotComponents().values.filterIsInstance<Text>().first()
                    expect(clientText.text).toBe("count=0")

                    client.sendEvent(
                        com.nexustools.genericui.ext.remote.protocol.RemoteEventMessage(
                            componentId = client.snapshotComponents().entries.first { it.value === clientBtn }.key,
                            eventKind = com.nexustools.genericui.ext.remote.protocol.RemoteEventKind.CLICK
                        )
                    )

                    waited = 0
                    while (waited < 100 && clientText.text != "count=1") {
                        delay(20)
                        waited++
                    }
                    expect(serverClicks).toBe(1)
                    expect(clientText.text).toBe("count=1")
                } finally {
                    client.close()
                }
            } finally {
                server.close()
            }
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            }
        }
    }

    it("connects over live WebSocket loopback and synchronizes chrome and widgets") {
        val prevFactory = GenericUI.activeFactory
        try {
            val server = RemoteUiServer(
                config = RemoteServerConfig(
                    transport = RemoteTransportKind.WEBSOCKET,
                    host = "127.0.0.1",
                    port = 0,
                    wsPath = "/remote",
                    serverName = "WS Test Server"
                )
            ) {
                object : Fragment() {
                    init {
                        pageTitle = "WS Remote App"
                        addChild(Text("Hello over WebSocket"))
                    }
                }
            }.start()

            try {
                val port = server.boundPort
                expect(port > 0).toBe(true)
                val client = RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.WEBSOCKET,
                        host = "127.0.0.1",
                        port = port,
                        wsUrl = "ws://127.0.0.1:$port/remote",
                        connectTimeoutMs = 5000L
                    )
                ).connect()

                try {
                    var waited = 0
                    while (
                        waited < 100 &&
                        (client.latestWindowChrome == null ||
                            client.snapshotComponents().values.filterIsInstance<Text>().none { it.text.isNotEmpty() })
                    ) {
                        delay(20)
                        waited++
                    }
                    expect(client.serverName).toBe("WS Test Server")
                    expect(client.latestWindowChrome?.title).toBe("WS Remote App")
                    val txt = client.snapshotComponents().values.filterIsInstance<Text>().firstOrNull()
                    expect(txt?.text).toBe("Hello over WebSocket")
                } finally {
                    client.close()
                }
            } finally {
                server.close()
            }
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            }
        }
    }
}

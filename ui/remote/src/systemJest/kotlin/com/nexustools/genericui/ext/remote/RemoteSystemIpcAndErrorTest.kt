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
val remoteSystemIpcAndErrorSuite: JestSuiteNode = jestSuite("RemoteSystemIpcAndErrorTest") {

    it("connects over live IPC channel and synchronizes components") {
        val prevFactory = GenericUI.activeFactory
        val channelName = "genericui-remote-test-ipc"
        try {
            val server = RemoteUiServer(
                config = RemoteServerConfig(
                    transport = RemoteTransportKind.IPC,
                    ipcChannelName = channelName,
                    serverName = "IPC Test Server"
                )
            ) {
                object : Fragment() {
                    init {
                        pageTitle = "IPC Studio"
                        addChild(Text("Hello over IPC"))
                    }
                }
            }.start()

            try {
                expect(server.isListening).toBe(true)
                val client = RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.IPC,
                        ipcChannelName = channelName,
                        connectTimeoutMs = 5000L
                    )
                ).connect()

                try {
                    var waited = 0
                    while (waited < 100 && client.snapshotComponents().values.none { it is Text && it.text == "Hello over IPC" }) {
                        delay(20)
                        waited++
                    }
                    expect(client.isConnected).toBe(true)
                    expect(client.serverName).toBe("IPC Test Server")
                    val txt = client.snapshotComponents().values.filterIsInstance<Text>().firstOrNull()
                    expect(txt?.text).toBe("Hello over IPC")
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

    it("handles TCP connection failure to unbound port cleanly") {
        var failed = false
        try {
            val client = RemoteUiClient(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.TCP,
                    host = "127.0.0.1",
                    port = 1,
                    connectTimeoutMs = 400L
                )
            )
            client.connect()
        } catch (_: Throwable) {
            failed = true
        }
        expect(failed).toBe(true)
    }
}

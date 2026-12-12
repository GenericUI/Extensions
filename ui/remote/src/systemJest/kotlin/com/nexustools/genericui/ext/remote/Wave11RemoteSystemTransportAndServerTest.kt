package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.ext.remote.transport.SystemRemoteTransportDriver
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

@JestSuite
val wave11RemoteSystemTransportAndServerSuite: JestSuiteNode = jestSuite("Wave11RemoteSystemTransportAndServerTest") {

    it("covers WebSocketClientRemoteTransportConnection disposables/closed-send and SystemRemoteTransportDriver WebSocket & error paths", timeoutMs = 15_000L) {
        val wsListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(
                transport = RemoteTransportKind.WEBSOCKET,
                host = "127.0.0.1",
                port = 0,
                wsPath = "/w11-ws"
            )
        )
        try {
            val srvConnDef = CompletableDeferred<RemoteTransportConnection>()
            val errDisp = wsListener.onError { }
            val connDisp = wsListener.onConnection { srvConnDef.complete(it) }

            val cliConn = SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.WEBSOCKET,
                    host = "127.0.0.1",
                    port = wsListener.boundPort,
                    wsUrl = "ws://127.0.0.1:${wsListener.boundPort}/w11-ws",
                    connectTimeoutMs = 4_000L
                )
            )
            val srvConn = withTimeout(4_000L) { srvConnDef.await() }

            val gotFrame = CompletableDeferred<ByteArray>()
            val fDisp = srvConn.onFrame { frame ->
                if (!gotFrame.isCompleted) gotFrame.complete(frame.payload)
            }
            val cliFDisp = cliConn.onFrame { }
            val cliCDisp = cliConn.onClose { }
            val cliEDisp = cliConn.onError { }

            expect(cliConn.isOpen).toBe(true)
            expect(cliConn.isDisposed).toBe(false)
            cliConn.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(clientName = "w11-ws"), 1L))
            val rx = withTimeout(4_000L) { gotFrame.await() }
            expect(rx.isNotEmpty()).toBe(true)

            // Idempotent dispose of listener & connection disposables
            cliFDisp.dispose(); cliFDisp.dispose()
            cliCDisp.dispose(); cliCDisp.dispose()
            cliEDisp.dispose(); cliEDisp.dispose()
            fDisp.dispose(); errDisp.dispose(); connDisp.dispose()

            cliConn.close()
            expect(cliConn.isDisposed).toBe(true)
            // Post-close sendFrame is a safe no-op
            cliConn.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(clientName = "after-close"), 2L))
            // onClose registered after close fires immediately
            var lateClosed = false
            cliConn.onClose { lateClosed = true }
            expect(lateClosed).toBe(true)
            srvConn.close()
        } finally {
            wsListener.close()
        }
    }

    it("covers RemoteUiServer over WebSocket and SystemRemoteTransportDriver connection failure on closed TCP port", timeoutMs = 15_000L) {
        val server = RemoteUiServer(
            RemoteServerConfig(
                transport = RemoteTransportKind.WEBSOCKET,
                host = "127.0.0.1",
                port = 0,
                wsPath = "/w11-srv",
                serverName = "W11WsServer"
            )
        ) {
            object : Fragment() {
                init { addChild(Text("WS Body")) }
            }
        }.start()

        val wsPort = server.boundPort
        try {
            expect(server.isListening).toBe(true)
            expect(wsPort > 0).toBe(true)
            val client = RemoteUiClient(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.WEBSOCKET,
                    host = "127.0.0.1",
                    port = wsPort,
                    wsUrl = "ws://127.0.0.1:$wsPort/w11-srv",
                    connectTimeoutMs = 4_000L
                )
            ).connect()
            withTimeout(4_000L) {
                while (client.componentCount() == 0) delay(15L)
            }
            expect(client.isConnected).toBe(true)
            expect(client.serverName).toEqual("W11WsServer")
            client.close()
        } finally {
            server.close()
        }

        // Connect to guaranteed unbound loopback port fails cleanly
        var failedConnect = false
        var unexpectedConn: RemoteTransportConnection? = null
        try {
            unexpectedConn = SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.TCP,
                    host = "127.0.0.1",
                    port = 1,
                    connectTimeoutMs = 400L
                )
            )
        } catch (_: Throwable) {
            failedConnect = true
        } finally {
            unexpectedConn?.close()
        }
        expect(failedConnect).toBe(true)
    }
}

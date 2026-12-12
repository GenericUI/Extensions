package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.ext.remote.transport.SystemRemoteTransportDriver
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

@JestSuite
val wave9RemoteSystemCoverageSuite: JestSuiteNode = jestSuite("Wave9RemoteSystemCoverageTest") {

    it("covers SystemRemoteTransportDriver IPC explicit endpoint, TCP blank host, and transport connection/listener dispose branches", timeoutMs = 15_000L) {
        // 1. IPC listen + connect with explicit ipcEndpointAddress + frame/close/error disposables
        val ipcListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(
                transport = RemoteTransportKind.IPC,
                ipcChannelName = "w9-sys-ipc"
            )
        )
        try {
            val accepted = CompletableDeferred<RemoteTransportConnection>()
            val errDisp = ipcListener.onError { }
            errDisp.dispose()
            errDisp.dispose()
            val connDisp = ipcListener.onConnection { accepted.complete(it) }

            val epAddr = ipcListener.boundAddress.removePrefix("ipc://")
            val cliConn = SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.IPC,
                    ipcChannelName = "w9-sys-ipc",
                    ipcEndpointAddress = epAddr,
                    connectTimeoutMs = 3_000L
                )
            )
            val srvConn = withTimeout(3_000L) { accepted.await() }
            val srvFrame = CompletableDeferred<ByteArray>()
            val fDisp = srvConn.onFrame { frame ->
                if (!srvFrame.isCompleted) srvFrame.complete(frame.payload)
            }
            val cDisp = srvConn.onClose { }
            val eDisp = srvConn.onError { }
            expect(cliConn.isOpen).toBe(true)
            cliConn.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(clientName = "w9"), 1L))
            val receivedPayload = withTimeout(3_000L) { srvFrame.await() }
            expect(receivedPayload.isNotEmpty()).toBe(true)

            fDisp.dispose(); cDisp.dispose(); eDisp.dispose()
            cliConn.close()
            expect(cliConn.isOpen).toBe(false)
            cliConn.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(clientName = "w9"), 2L))
            srvConn.close()
            connDisp.dispose()
        } finally {
            ipcListener.close()
        }

        // 2. TCP listen + connect with blank host defaulting to 127.0.0.1 & closed connection sendFrame = false
        val tcpListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(transport = RemoteTransportKind.TCP, host = "", port = 0)
        )
        try {
            val tcpAccepted = CompletableDeferred<RemoteTransportConnection>()
            val tErr = tcpListener.onError { }
            tErr.dispose()
            tcpListener.onConnection { tcpAccepted.complete(it) }

            val tcpCli = SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(transport = RemoteTransportKind.TCP, host = "", port = tcpListener.boundPort, connectTimeoutMs = 3_000L)
            )
            val tcpSrv = withTimeout(3_000L) { tcpAccepted.await() }
            val fD = tcpSrv.onFrame { }
            val cD = tcpSrv.onClose { }
            val eD = tcpSrv.onError { }
            fD.dispose(); cD.dispose(); eD.dispose()
            tcpCli.close()
            expect(tcpCli.isOpen).toBe(false)
            tcpCli.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(clientName = "closed"), 1L))
            tcpSrv.close()
        } finally {
            tcpListener.close()
        }

        // 3. Unbound IPC connect throws cleanly
        var ipcFailed = false
        try {
            SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.IPC,
                    ipcChannelName = "w9-definitely-unbound-ipc-${kotlin.random.Random.nextInt(100000)}",
                    connectTimeoutMs = 300L
                )
            )
        } catch (_: Throwable) {
            ipcFailed = true
        }
        expect(ipcFailed).toBe(true)
    }
}

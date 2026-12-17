package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.ext.remote.client.RemoteUiClient
import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteProtocolFrame
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.server.RemoteUiServer
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.ext.remote.transport.SystemRemoteTransportDriver
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeKeyPairOptions
import com.nexustools.knode.modules.crypto.KNodeCrypto
import com.nexustools.knode.modules.crypto.KNodeCryptoModuleProvider
import com.nexustools.knode.runtime.KNodeModuleId
import com.nexustools.knode.runtime.KNodeModuleRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private suspend fun generateSelfSignedRemoteTestCert(commonName: String = "localhost"): Pair<String, String> {
    if (KNodeModuleRegistry.getOrNull(KNodeModuleId.CRYPTO) == null) {
        KNodeModuleRegistry.registerProvider(KNodeCryptoModuleProvider)
    }
    val kp = KNodeCrypto.generateKeyPair("rsa", KNodeKeyPairOptions(modulusLength = 2048)).await()
    fun extractDer(pem: String): ByteArray {
        val b64 = pem.replace("\r\n", "\n").lineSequence()
            .filter { !it.startsWith("-----") && it.isNotBlank() }
            .joinToString("")
        return KNodeBuffer.from(b64, KNodeBufferEncoding.BASE64).toByteArray()
    }
    fun tlv(tag: Int, content: ByteArray): ByteArray {
        val len = content.size
        val lb = when {
            len < 128 -> byteArrayOf(len.toByte())
            len < 256 -> byteArrayOf(0x81.toByte(), len.toByte())
            else -> byteArrayOf(0x82.toByte(), (len ushr 8).toByte(), len.toByte())
        }
        val out = ByteArray(1 + lb.size + len)
        out[0] = tag.toByte()
        lb.copyInto(out, 1)
        content.copyInto(out, 1 + lb.size)
        return out
    }
    val spkiDer = extractDer(kp.publicKeyPem)
    val algSha256Rsa = tlv(
        0x30,
        tlv(0x06, byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B)) +
            byteArrayOf(0x05, 0x00)
    )
    val version = tlv(0xA0, byteArrayOf(0x02, 0x01, 0x02))
    val serial = tlv(0x02, byteArrayOf(0x01, 0x55, 0x66, 0x79))
    val rdnCn = tlv(0x31, tlv(0x30, tlv(0x06, byteArrayOf(0x55, 0x04, 0x03)) + tlv(0x0C, commonName.encodeToByteArray())))
    val name = tlv(0x30, rdnCn)
    fun utc(epochMillis: Long): String {
        val totalSec = epochMillis / 1000L
        val days = totalSec.floorDiv(86_400L)
        val sec = totalSec.mod(86_400L).toInt()
        val z = days + 719_468L
        val era = (if (z >= 0L) z else z - 146_096L) / 146_097L
        val doe = (z - era * 146_097L).toInt()
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val y = yoe + era.toInt() * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = doy - (153 * mp + 2) / 5 + 1
        val month = mp + (if (mp < 10) 3 else -9)
        val year = y + (if (month <= 2) 1 else 0)
        fun two(v: Int): String = v.toString().padStart(2, '0')
        return "${two(year % 100)}${two(month)}${two(day)}${two(sec / 3600)}${two((sec % 3600) / 60)}${two(sec % 60)}Z"
    }
    val nowMs = KNodeEventLoop.current().hook.currentTimeMillis()
    val dayMs = 86_400_000L
    val validity = tlv(0x30, tlv(0x17, utc(nowMs - 7L * dayMs).encodeToByteArray()) + tlv(0x17, utc(nowMs + 365L * dayMs).encodeToByteArray()))
    val sanVal = tlv(0x30, tlv(0x82, commonName.encodeToByteArray()) + tlv(0x87, byteArrayOf(127, 0, 0, 1)))
    val sanExt = tlv(0x30, tlv(0x06, byteArrayOf(0x55, 0x1D, 0x11)) + tlv(0x04, sanVal))
    val basicConstraints = tlv(
        0x30,
        tlv(0x06, byteArrayOf(0x55, 0x1D, 0x13)) +
            tlv(0x01, byteArrayOf(0xFF.toByte())) +
            tlv(0x04, tlv(0x30, byteArrayOf(0x01, 0x01, 0xFF.toByte())))
    )
    val ekuVal = tlv(0x30, tlv(0x06, byteArrayOf(0x2B, 0x06, 0x01, 0x05, 0x05, 0x07, 0x03, 0x01)))
    val ekuExt = tlv(0x30, tlv(0x06, byteArrayOf(0x55, 0x1D, 0x25)) + tlv(0x04, ekuVal))
    val exts = tlv(0xA3, tlv(0x30, basicConstraints + ekuExt + sanExt))
    val tbs = tlv(0x30, version + serial + algSha256Rsa + name + validity + name + spkiDer + exts)
    val sig = KNodeCrypto.sign("sha256", KNodeBuffer.wrap(tbs), kp.privateKeyPem).toByteArray()
    val certDer = tlv(0x30, tbs + algSha256Rsa + tlv(0x03, byteArrayOf(0x00) + sig))
    val b64 = KNodeBuffer.wrap(certDer).toString(KNodeBufferEncoding.BASE64)
    val certPem = buildString {
        append("-----BEGIN CERTIFICATE-----\n")
        for (i in b64.indices step 64) {
            append(b64, i, minOf(i + 64, b64.length)).append('\n')
        }
        append("-----END CERTIFICATE-----\n")
    }
    return certPem to kp.privateKeyPem
}

@JestSuite
val remoteSystemWave3TransportCoverageSuite: JestSuiteNode = jestSuite("RemoteSystemWave3TransportCoverageTest") {

    it("connects over live TLS loopback and exercises SystemRemoteTransportDriver TLS server/client", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        try {
            val (certPem, keyPem) = generateSelfSignedRemoteTestCert("localhost")
            val server = RemoteUiServer(
                config = RemoteServerConfig(
                    transport = RemoteTransportKind.TLS,
                    host = "127.0.0.1",
                    port = 0,
                    tlsCertPem = certPem,
                    tlsKeyPem = keyPem,
                    tlsCaPem = certPem,
                    requireToken = "tls-secret",
                    serverName = "TLS Remote Server"
                )
            ) {
                object : Fragment() {
                    init {
                        pageTitle = "TLS Page"
                        addChild(Text("Hello TLS"))
                    }
                }
            }.start()

            try {
                expect(server.isListening).toBe(true)
                val tlsPort = server.boundPort
                expect(tlsPort > 0).toBe(true)
                expect(server.boundAddress.startsWith("tls://")).toBe(true)

                val client = RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.TLS,
                        host = "127.0.0.1",
                        port = tlsPort,
                        tlsServerName = "localhost",
                        tlsCaPem = certPem,
                        tlsRejectUnauthorized = true,
                        sessionToken = "tls-secret",
                        connectTimeoutMs = 6_000L
                    )
                ).connect()

                try {
                    var waited = 0
                    while (waited < 100 && client.snapshotComponents().values.none { it is Text && it.text == "Hello TLS" }) {
                        delay(20)
                        waited++
                    }
                    expect(client.isConnected).toBe(true)
                    expect(client.serverName).toBe("TLS Remote Server")
                    expect(client.sessionId.isNotBlank()).toBe(true)
                    val txt = client.snapshotComponents().values.filterIsInstance<Text>().firstOrNull()
                    expect(txt?.text).toBe("Hello TLS")
                } finally {
                    client.close()
                }
            } finally {
                server.close()
            }
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.resetForTests()
            }
        }
    }

    it("connects over live WebSocket loopback and exercises WebSocket transport listener and connection lifecycle", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        try {
            val server = RemoteUiServer(
                config = RemoteServerConfig(
                    transport = RemoteTransportKind.WEBSOCKET,
                    host = "127.0.0.1",
                    port = 0,
                    wsPath = "/remote",
                    serverName = "WS Remote Server"
                )
            ) {
                object : Fragment() {
                    init {
                        pageTitle = "WS Page"
                        addChild(Text("Hello WebSocket"))
                    }
                }
            }.start()

            try {
                expect(server.isListening).toBe(true)
                val wsPort = server.boundPort
                expect(wsPort > 0).toBe(true)
                expect(server.boundAddress.startsWith("ws://")).toBe(true)

                // Empty wsUrl exercises fallback URL construction in SystemRemoteTransportDriver.connectWebSocket
                val client = RemoteUiClient(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.WEBSOCKET,
                        host = "127.0.0.1",
                        port = wsPort,
                        wsUrl = "",
                        connectTimeoutMs = 6_000L
                    )
                ).connect()

                try {
                    var waited = 0
                    while (waited < 100 && client.snapshotComponents().values.none { it is Text && it.text == "Hello WebSocket" }) {
                        delay(20)
                        waited++
                    }
                    expect(client.isConnected).toBe(true)
                    expect(client.serverName).toBe("WS Remote Server")
                    val txt = client.snapshotComponents().values.filterIsInstance<Text>().firstOrNull()
                    expect(txt?.text).toBe("Hello WebSocket")
                } finally {
                    client.close()
                }
            } finally {
                server.close()
            }

            // Low-level WebSocket listener/connection buffering, disposables, and client-initiated close
            val wsListener = SystemRemoteTransportDriver.listen(
                RemoteServerConfig(
                    transport = RemoteTransportKind.WEBSOCKET,
                    host = "127.0.0.1",
                    port = 0,
                    wsPath = "/ws-low"
                )
            )
            try {
                expect(wsListener.isListening).toBe(true)
                expect(wsListener.isDisposed).toBe(false)
                expect(wsListener.boundAddress.contains("/ws-low")).toBe(true)

                val errSub = wsListener.onError { }
                errSub.dispose()
                errSub.dispose()

                val wsClientConn = SystemRemoteTransportDriver.connect(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.WEBSOCKET,
                        host = "127.0.0.1",
                        port = wsListener.boundPort,
                        wsUrl = "ws://127.0.0.1:${wsListener.boundPort}/ws-low",
                        connectTimeoutMs = 5_000L
                    )
                )
                try {
                    // Send a frame before attaching onConnection/onFrame to exercise pendingConnections & bufferedFrames
                    val sampleFrame = RemoteMessageCodec.encodeToFrame(
                        RemoteHelloMessage(sessionToken = "tok", clientName = "raw-ws"),
                        1L
                    )
                    wsClientConn.sendFrame(sampleFrame)
                    delay(80)

                    val accepted = CompletableDeferred<RemoteTransportConnection>()
                    val connSub = wsListener.onConnection { c ->
                        if (!accepted.isCompleted) accepted.complete(c)
                    }
                    val serverConn = withTimeout(5_000L) { accepted.await() }
                    expect(serverConn.isOpen).toBe(true)
                    expect(serverConn.isDisposed).toBe(false)
                    expect(serverConn.transportDescription.startsWith("ws-server://")).toBe(true)

                    val gotFrame = CompletableDeferred<RemoteProtocolFrame>()
                    val frameSub = serverConn.onFrame { f ->
                        if (!gotFrame.isCompleted) gotFrame.complete(f)
                    }
                    withTimeout(5_000L) { gotFrame.await() }

                    val closedDeferred = CompletableDeferred<Unit>()
                    val closeSub = serverConn.onClose {
                        if (!closedDeferred.isCompleted) closedDeferred.complete(Unit)
                    }
                    val sErrSub = serverConn.onError { }

                    // Client-side close triggers server handleClosed()
                    wsClientConn.close()
                    withTimeout(5_000L) { closedDeferred.await() }
                    expect(serverConn.isDisposed).toBe(true)

                    // onClose registered after already closed fires immediately
                    var lateClose = false
                    val lateCloseSub = serverConn.onClose { lateClose = true }
                    expect(lateClose).toBe(true)

                    frameSub.dispose()
                    closeSub.dispose()
                    sErrSub.dispose()
                    lateCloseSub.dispose()
                    connSub.dispose()
                    serverConn.close()
                } finally {
                    wsClientConn.close()
                }
            } finally {
                wsListener.close()
                wsListener.close()
                expect(wsListener.isDisposed).toBe(true)
            }
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.resetForTests()
            }
        }
    }

    it("exercises low-level TCP and IPC connection buffering, disposables, and peer-close handling", timeoutMs = 20_000L) {
        val prevFactory = GenericUI.activeFactory
        try {
            // TCP low-level listener/connection
            val tcpListener = SystemRemoteTransportDriver.listen(
                RemoteServerConfig(transport = RemoteTransportKind.TCP, host = "127.0.0.1", port = 0)
            )
            try {
                expect(tcpListener.isListening).toBe(true)
                expect(tcpListener.isDisposed).toBe(false)
                expect(tcpListener.boundAddress.startsWith("tcp://")).toBe(true)
                val tcpErrSub = tcpListener.onError { }
                tcpErrSub.dispose()

                val tcpClient = SystemRemoteTransportDriver.connect(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.TCP,
                        host = "127.0.0.1",
                        port = tcpListener.boundPort,
                        connectTimeoutMs = 5_000L
                    )
                )
                try {
                    val f1 = RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(sessionToken = "t", clientName = "tcp"), 1L)
                    tcpClient.sendFrame(f1)
                    delay(60)

                    val accepted = CompletableDeferred<RemoteTransportConnection>()
                    val connSub = tcpListener.onConnection { c ->
                        if (!accepted.isCompleted) accepted.complete(c)
                    }
                    val serverConn = withTimeout(5_000L) { accepted.await() }
                    expect(serverConn.transportDescription.startsWith("tcp://")).toBe(true)
                    expect(serverConn.isDisposed).toBe(false)

                    val gotFrame = CompletableDeferred<RemoteProtocolFrame>()
                    val frameSub = serverConn.onFrame { f -> if (!gotFrame.isCompleted) gotFrame.complete(f) }
                    withTimeout(5_000L) { gotFrame.await() }

                    val closedDeferred = CompletableDeferred<Unit>()
                    val closeSub = serverConn.onClose { if (!closedDeferred.isCompleted) closedDeferred.complete(Unit) }
                    val errSub = serverConn.onError { }

                    tcpClient.close()
                    withTimeout(5_000L) { closedDeferred.await() }
                    expect(serverConn.isDisposed).toBe(true)

                    var lateClose = false
                    val lateSub = serverConn.onClose { lateClose = true }
                    expect(lateClose).toBe(true)

                    frameSub.dispose()
                    closeSub.dispose()
                    errSub.dispose()
                    lateSub.dispose()
                    connSub.dispose()
                } finally {
                    tcpClient.close()
                }
            } finally {
                tcpListener.close()
                expect(tcpListener.isDisposed).toBe(true)
            }

            // IPC low-level listener/connection (including ipcEndpointAddress override)
            val channel = "genericui-remote-wave3-ipc"
            val ipcListener = SystemRemoteTransportDriver.listen(
                RemoteServerConfig(transport = RemoteTransportKind.IPC, ipcChannelName = channel)
            )
            try {
                expect(ipcListener.isListening).toBe(true)
                expect(ipcListener.isDisposed).toBe(false)
                expect(ipcListener.boundPort >= 0).toBe(true)
                val ipcErrSub = ipcListener.onError { }
                ipcErrSub.dispose()

                val ipcClient = SystemRemoteTransportDriver.connect(
                    RemoteConnectConfig(
                        transport = RemoteTransportKind.IPC,
                        ipcChannelName = channel,
                        ipcEndpointAddress = ipcListener.boundAddress.removePrefix("ipc://"),
                        connectTimeoutMs = 5_000L
                    )
                )
                try {
                    val f1 = RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(sessionToken = "t", clientName = "ipc"), 1L)
                    ipcClient.sendFrame(f1)
                    delay(80)

                    val accepted = CompletableDeferred<RemoteTransportConnection>()
                    val connSub = ipcListener.onConnection { c ->
                        if (!accepted.isCompleted) accepted.complete(c)
                    }
                    val serverConn = withTimeout(5_000L) { accepted.await() }
                    expect(serverConn.transportDescription.startsWith("ipc://")).toBe(true)
                    expect(serverConn.isDisposed).toBe(false)

                    val gotFrame = CompletableDeferred<RemoteProtocolFrame>()
                    val frameSub = serverConn.onFrame { f -> if (!gotFrame.isCompleted) gotFrame.complete(f) }
                    withTimeout(5_000L) { gotFrame.await() }

                    val closedDeferred = CompletableDeferred<Unit>()
                    val closeSub = serverConn.onClose { if (!closedDeferred.isCompleted) closedDeferred.complete(Unit) }
                    val cErrSub = serverConn.onError { }

                    ipcClient.close()
                    withTimeout(5_000L) { closedDeferred.await() }
                    expect(serverConn.isDisposed).toBe(true)

                    var lateClose = false
                    val lateSub = serverConn.onClose { lateClose = true }
                    expect(lateClose).toBe(true)

                    frameSub.dispose()
                    closeSub.dispose()
                    cErrSub.dispose()
                    lateSub.dispose()
                    connSub.dispose()
                } finally {
                    ipcClient.close()
                }
            } finally {
                ipcListener.close()
                expect(ipcListener.isDisposed).toBe(true)
            }
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.resetForTests()
            }
        }
    }
}

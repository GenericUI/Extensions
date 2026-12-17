package com.nexustools.genericui.ext.remote

import com.nexustools.genericui.ext.remote.protocol.RemoteHelloMessage
import com.nexustools.genericui.ext.remote.protocol.RemoteMessageCodec
import com.nexustools.genericui.ext.remote.protocol.RemoteTransportKind
import com.nexustools.genericui.ext.remote.transport.RemoteConnectConfig
import com.nexustools.genericui.ext.remote.transport.RemoteServerConfig
import com.nexustools.genericui.ext.remote.transport.RemoteTransportConnection
import com.nexustools.genericui.ext.remote.transport.SystemRemoteTransportDriver
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.buffer.KNodeBufferEncoding
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeKeyPairOptions
import com.nexustools.knode.model.KNodeNetConnectOptions
import com.nexustools.knode.modules.crypto.KNodeCrypto
import com.nexustools.knode.modules.crypto.KNodeCryptoModuleProvider
import com.nexustools.knode.modules.net.KNodeNet
import com.nexustools.knode.modules.net.KNodeNetModuleProvider
import com.nexustools.knode.runtime.KNodeModuleId
import com.nexustools.knode.runtime.KNodeModuleRegistry
import com.nexustools.knode.websockets.client.WebSocketClient
import com.nexustools.knode.websockets.client.WebSocketClientOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private suspend fun w12GenerateSelfSignedCert(commonName: String = "localhost"): Pair<String, String> {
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
    val serial = tlv(0x02, byteArrayOf(0x01, 0x55, 0x66, 0x80.toByte()))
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
val wave12RemoteSystemTransportSuite: JestSuiteNode = jestSuite("Wave12RemoteSystemTransport") {

    it("covers SystemRemoteTransportDriver TLS blank host/CA, TLS connect error, and WSS listen/connect", timeoutMs = 20_000L) {
        val (certPem, keyPem) = w12GenerateSelfSignedCert("localhost")

        // 1. TLS listener with blank host & client with blank host + blank CA + rejectUnauthorized=false
        val tlsListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(
                transport = RemoteTransportKind.TLS,
                host = "",
                port = 0,
                tlsCertPem = certPem,
                tlsKeyPem = keyPem
            )
        )
        try {
            val srvConnDef = CompletableDeferred<RemoteTransportConnection>()
            val cSub = tlsListener.onConnection { srvConnDef.complete(it) }
            val tlsClient = SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.TLS,
                    host = "",
                    port = tlsListener.boundPort,
                    tlsCaPem = "",
                    tlsRejectUnauthorized = false,
                    connectTimeoutMs = 4_000L
                )
            )
            try {
                val srvConn = withTimeout(4_000L) { srvConnDef.await() }
                expect(tlsClient.isOpen).toBe(true)
                srvConn.close()
                cSub.dispose()
            } finally {
                tlsClient.close()
            }
        } finally {
            tlsListener.close()
        }

        // 2. TLS connect failure to closed port exercises error callback
        var tlsFailed = false
        try {
            val bad = SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.TLS,
                    host = "127.0.0.1",
                    port = 1,
                    tlsCaPem = certPem,
                    tlsServerName = "localhost",
                    connectTimeoutMs = 500L
                )
            )
            bad.close()
        } catch (_: Throwable) {
            tlsFailed = true
        }
        expect(tlsFailed).toBe(true)

        // 3. WSS listen (blank host & blank wsPath) + connect with wss://
        val wssListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(
                transport = RemoteTransportKind.WEBSOCKET,
                host = "",
                port = 0,
                wsPath = "",
                tlsCertPem = certPem,
                tlsKeyPem = keyPem
            )
        )
        try {
            expect(wssListener.boundAddress.startsWith("wss://")).toBe(true)
            val wssSrvDef = CompletableDeferred<RemoteTransportConnection>()
            val wSub = wssListener.onConnection { wssSrvDef.complete(it) }
            val wssCli = SystemRemoteTransportDriver.connect(
                RemoteConnectConfig(
                    transport = RemoteTransportKind.WEBSOCKET,
                    host = "127.0.0.1",
                    port = wssListener.boundPort,
                    wsUrl = "wss://127.0.0.1:${wssListener.boundPort}/remote",
                    tlsServerName = "localhost",
                    tlsRejectUnauthorized = false,
                    connectTimeoutMs = 5_000L
                )
            )
            try {
                val wssSrv = withTimeout(5_000L) { wssSrvDef.await() }
                val gotFrame = CompletableDeferred<ByteArray>()
                val fSub = wssSrv.onFrame { f -> if (!gotFrame.isCompleted) gotFrame.complete(f.payload) }
                wssCli.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(clientName = "w12-wss"), 1L))
                val rx = withTimeout(4_000L) { gotFrame.await() }
                expect(rx.isNotEmpty()).toBe(true)

                // Idempotent dispose of WebSocketServerRemoteTransportConnection disposables + post-close send
                val cSub = wssSrv.onClose { }
                val eSub = wssSrv.onError { }
                fSub.dispose(); fSub.dispose()
                cSub.dispose(); cSub.dispose()
                eSub.dispose(); eSub.dispose()
                wssSrv.close()
                wssSrv.sendFrame(RemoteMessageCodec.encodeToFrame(RemoteHelloMessage(clientName = "after"), 2L))
                wSub.dispose()
            } finally {
                wssCli.close()
            }
        } finally {
            wssListener.close()
        }
    }

    it("covers NetSocket, WebSocketServer, and IPC decode error paths and idempotent disposables", timeoutMs = 20_000L) {
        if (KNodeModuleRegistry.getOrNull(KNodeModuleId.NET) == null) {
            KNodeModuleRegistry.registerProvider(KNodeNetModuleProvider)
        }
        IpcExtension.registerProviders()

        // 1. NetSocketRemoteTransportConnection malformed frame -> dispatchError & close
        val tcpListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(transport = RemoteTransportKind.TCP, host = "127.0.0.1", port = 0)
        )
        try {
            val srvDef = CompletableDeferred<RemoteTransportConnection>()
            val connSub = tcpListener.onConnection { srvDef.complete(it) }
            val connectedDef = CompletableDeferred<Unit>()
            val rawSock = KNodeNet.connect(
                KNodeNetConnectOptions(port = tcpListener.boundPort, host = "127.0.0.1", noDelay = true, timeoutMs = 3_000L)
            )
            rawSock.onConnect { if (!connectedDef.isCompleted) connectedDef.complete(Unit) }
            try {
                withTimeout(3_000L) { connectedDef.await() }
                val srvConn = withTimeout(3_000L) { srvDef.await() }
                val errDef = CompletableDeferred<Throwable>()
                val fD = srvConn.onFrame { }
                val cD = srvConn.onClose { }
                val eD = srvConn.onError { err -> if (!errDef.isCompleted) errDef.complete(err) }

                // Invalid length-prefixed frame size 0 -> triggers catch/dispatchError/close
                rawSock.write(KNodeBuffer.wrap(byteArrayOf(0, 0, 0, 0)))
                val err = withTimeout(3_000L) { errDef.await() }
                expect(err.message != null).toBe(true)

                fD.dispose(); fD.dispose()
                cD.dispose(); cD.dispose()
                eD.dispose(); eD.dispose()
                connSub.dispose()
                srvConn.close()
            } finally {
                rawSock.destroy()
            }
        } finally {
            tcpListener.close()
        }

        // 2. WebSocketServerRemoteTransportConnection malformed binary -> dispatchError
        val wsListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(transport = RemoteTransportKind.WEBSOCKET, host = "127.0.0.1", port = 0, wsPath = "/w12-err")
        )
        try {
            val srvDef = CompletableDeferred<RemoteTransportConnection>()
            val connSub = wsListener.onConnection { srvDef.complete(it) }
            val rawWs = WebSocketClient(
                WebSocketClientOptions(
                    url = "ws://127.0.0.1:${wsListener.boundPort}/w12-err",
                    protocols = listOf("genericui-remote"),
                    handshakeTimeoutMs = 3_000L
                )
            )
            rawWs.connectAwait()
            try {
                val srvConn = withTimeout(3_000L) { srvDef.await() }
                val errDef = CompletableDeferred<Throwable>()
                val eD = srvConn.onError { err -> if (!errDef.isCompleted) errDef.complete(err) }
                rawWs.send(byteArrayOf(1, 2, 3))
                val err = withTimeout(3_000L) { errDef.await() }
                expect(err.message != null).toBe(true)
                eD.dispose(); eD.dispose()
                connSub.dispose()
                srvConn.close()
            } finally {
                rawWs.close()
            }
        } finally {
            wsListener.close()
        }

        // 3. IpcRemoteTransportConnection malformed body -> dispatchError + idempotent disposables
        val ipcChannel = "w12-ipc-err-${kotlin.random.Random.nextInt(100000)}"
        val ipcListener = SystemRemoteTransportDriver.listen(
            RemoteServerConfig(transport = RemoteTransportKind.IPC, ipcChannelName = ipcChannel)
        )
        try {
            val srvDef = CompletableDeferred<RemoteTransportConnection>()
            val connSub = ipcListener.onConnection { srvDef.complete(it) }
            val addr = IpcChannelAddress.resolveDesktopEndpoint(ipcChannel).copy(
                endpointAddress = ipcListener.boundAddress.removePrefix("ipc://")
            )
            val rawIpc = IpcClient.connectAsync(addr, timeoutMs = 3_000)!!
            try {
                val srvConn = withTimeout(3_000L) { srvDef.await() }
                val errDef = CompletableDeferred<Throwable>()
                val fD = srvConn.onFrame { }
                val cD = srvConn.onClose { }
                val eD = srvConn.onError { err -> if (!errDef.isCompleted) errDef.complete(err) }
                rawIpc.sendBody(byteArrayOf(1, 2, 3))
                val err = withTimeout(3_000L) { errDef.await() }
                expect(err.message != null).toBe(true)
                fD.dispose(); fD.dispose()
                cD.dispose(); cD.dispose()
                eD.dispose(); eD.dispose()
                delay(40L)
                connSub.dispose()
                srvConn.close()
            } finally {
                rawIpc.close()
            }
        } finally {
            ipcListener.close()
        }
    }
}

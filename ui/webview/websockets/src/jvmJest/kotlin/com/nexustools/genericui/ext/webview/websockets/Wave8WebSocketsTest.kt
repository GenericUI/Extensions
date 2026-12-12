package com.nexustools.genericui.ext.webview.websockets

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread

private class Wave8LoopbackWsServer(
    private val rejectHandshakeWith500: Boolean = false
) : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile
    private var running = true
    private val sockets = ArrayList<Socket>()

    private val acceptThread = thread(isDaemon = true, name = "wave8-ws-srv") {
        while (running) {
            val client = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            synchronized(sockets) { sockets.add(client) }
            thread(isDaemon = true, name = "wave8-ws-conn") {
                handle(client)
            }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 5000
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val headers = readHttpHeaders(input) ?: return
            if (rejectHandshakeWith500) {
                output.write("HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n".toByteArray(Charsets.US_ASCII))
                output.flush()
                return
            }
            val key = headers["sec-websocket-key"] ?: return
            val sha1 = MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
            val accept = Base64.getEncoder().encodeToString(sha1)
            val sb = StringBuilder()
                .append("HTTP/1.1 101 Switching Protocols\r\n")
                .append("Upgrade: websocket\r\n")
                .append("Connection: Upgrade\r\n")
                .append("Sec-WebSocket-Accept: ").append(accept).append("\r\n\r\n")
            output.write(sb.toString().toByteArray(Charsets.US_ASCII))
            output.flush()

            while (running && !socket.isClosed) {
                val frame = readFrame(input) ?: break
                when (frame.first) {
                    0x1 -> {
                        val txt = frame.second.toString(Charsets.UTF_8)
                        if (txt == "bye") {
                            val reason = "server-done".toByteArray(Charsets.UTF_8)
                            val closeBody = ByteArray(2 + reason.size)
                            closeBody[0] = ((1000 ushr 8) and 0xFF).toByte()
                            closeBody[1] = (1000 and 0xFF).toByte()
                            reason.copyInto(closeBody, 2)
                            writeFrame(output, 0x8, closeBody)
                            break
                        } else {
                            writeFrame(output, 0x1, frame.second)
                        }
                    }
                    0x2 -> writeFrame(output, 0x2, frame.second)
                    0x8 -> {
                        writeFrame(output, 0x8, frame.second)
                        break
                    }
                    0x9 -> writeFrame(output, 0xA, frame.second)
                }
            }
        } catch (_: Throwable) {
        } finally {
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun readHttpHeaders(input: InputStream): Map<String, String>? {
        val buf = StringBuilder()
        while (buf.length < 16384) {
            val b = input.read()
            if (b < 0) return null
            buf.append(b.toChar())
            if (buf.endsWith("\r\n\r\n")) break
        }
        val map = LinkedHashMap<String, String>()
        for (line in buf.toString().split("\r\n").drop(1)) {
            val c = line.indexOf(':')
            if (c > 0) map[line.substring(0, c).trim().lowercase()] = line.substring(c + 1).trim()
        }
        return map
    }

    private fun readFrame(input: InputStream): Pair<Int, ByteArray>? {
        val b0 = input.read()
        if (b0 < 0) return null
        val b1 = input.read()
        if (b1 < 0) return null
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var len = b1 and 0x7F
        if (len == 126) {
            val h = input.read()
            val l = input.read()
            if (h < 0 || l < 0) return null
            len = (h shl 8) or l
        } else if (len == 127) {
            return null
        }
        val mask = if (masked) readExact(input, 4) ?: return null else null
        val payload = readExact(input, len) ?: return null
        if (mask != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }
        return opcode to payload
    }

    private fun readExact(input: InputStream, n: Int): ByteArray? {
        val out = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(out, off, n - off)
            if (r < 0) return null
            off += r
        }
        return out
    }

    private fun writeFrame(output: OutputStream, opcode: Int, payload: ByteArray) {
        output.write(0x80 or (opcode and 0x0F))
        output.write(payload.size)
        output.write(payload)
        output.flush()
    }

    override fun close() {
        running = false
        try {
            server.close()
        } catch (_: Throwable) {
        }
        synchronized(sockets) {
            for (s in sockets) {
                try {
                    s.close()
                } catch (_: Throwable) {
                }
            }
        }
        acceptThread.join(1000)
    }
}

private class Wave8CaptureWsContextPlugin : WebViewFeaturePlugin {
    override val pluginId: String = "wave8.ws.capture.context"
    var capturedContext: WebViewWorkerPluginContext? = null

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        capturedContext = context
    }
}

private fun createWave8WsRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(
        WebViewCapabilities.FEATURE_WEB_SOCKETS to true
    ),
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave8WebSocketsSuite: JestSuiteNode = jestSuite("Wave8WebSocketsTest") {

    it("covers NjsWebSocketBridge capability SecurityError, invalid receiver getters, connect failure events, and server close", timeoutMs = 25_000L) {
        WebSocketsWebViewExtension.register()

        // 1. Direct NjsWebSocketBridge install with capability disabled throws SecurityError on new WebSocket(...)
        val capturePlugin = Wave8CaptureWsContextPlugin()
        WebViewFeaturePluginRegistry.register(capturePlugin)
        val disabledRuntime = createWave8WsRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_WEB_SOCKETS to false)
        )
        try {
            disabledRuntime.loadHtml("<html><body></body></html>", "https://ws-cap-off.local/")
            val ctx = capturePlugin.capturedContext!!
            val directBridge = NjsWebSocketBridge(
                jsGlobal = ctx.jsGlobal,
                windowObj = ctx.windowObj,
                scheduler = ctx.scheduler,
                events = ctx.events,
                engine = ctx.engine
            )
            directBridge.install()
            val secErr = disabledRuntime.evaluateJavaScript(
                "(function(){ try { new WebSocket('ws://127.0.0.1:9'); return ''; } catch(e){ return e.name; } })()"
            ).second
            expect(secErr).toEqual("SecurityError")
            directBridge.dispose()
            directBridge.dispose()
        } finally {
            WebViewFeaturePluginRegistry.unregister(capturePlugin.pluginId)
            disabledRuntime.dispose()
        }

        // 2. Connect failure (HTTP 500 handshake rejection) fires onerror + onclose(1006, wasClean=false),
        //    plus invalid receiver getters and server-initiated close
        val rejectServer = Wave8LoopbackWsServer(rejectHandshakeWith500 = true)
        val echoServer = Wave8LoopbackWsServer(rejectHandshakeWith500 = false)
        val jsErrors = ArrayList<String>()
        val runtime = createWave8WsRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w8ws = { failErr: false, failClose: '', srvClose: '', gettersOk: false };
                  var fakeObj = {};
                  var proto = WebSocket.prototype;
                  var gUrl = Object.getOwnPropertyDescriptor(proto, 'url').get.call(fakeObj);
                  var gState = Object.getOwnPropertyDescriptor(proto, 'readyState').get.call(fakeObj);
                  var gBuf = Object.getOwnPropertyDescriptor(proto, 'bufferedAmount').get.call(fakeObj);
                  var gExt = Object.getOwnPropertyDescriptor(proto, 'extensions').get.call(fakeObj);
                  var gProto = Object.getOwnPropertyDescriptor(proto, 'protocol').get.call(fakeObj);
                  var gBin = Object.getOwnPropertyDescriptor(proto, 'binaryType').get.call(fakeObj);
                  Object.getOwnPropertyDescriptor(proto, 'binaryType').set.call(fakeObj, 'arraybuffer');
                  window.__w8ws.gettersOk = (gUrl === undefined && gState === undefined && gBuf === 0 && gExt === '' && gProto === '' && gBin === 'blob');

                  var wsFail = new WebSocket('ws://127.0.0.1:${rejectServer.port}');
                  wsFail.onerror = function() { window.__w8ws.failErr = true; };
                  wsFail.onclose = function(e) {
                    window.__w8ws.failClose = e.code + '|' + e.wasClean;
                  };

                  var wsOk = new WebSocket('ws://127.0.0.1:${echoServer.port}');
                  wsOk.onopen = function() {
                    wsOk.send(undefined);
                    wsOk.send('bye');
                  };
                  wsOk.onclose = function(e) {
                    window.__w8ws.srvClose = e.code + '|' + e.reason + '|' + e.wasClean;
                    wsOk.close();
                  };
                </script></body></html>
                """.trimIndent(),
                "https://ws-w8.local/"
            )
            withTimeout(10_000L) {
                var ticks = 0
                while (ticks < 100) {
                    runtime.stepPeriodicTick(10f)
                    val fc = runtime.evaluateJavaScript("window.__w8ws.failClose").second
                    val sc = runtime.evaluateJavaScript("window.__w8ws.srvClose").second
                    if (!fc.isNullOrEmpty() && !sc.isNullOrEmpty()) break
                    delay(20L)
                    ticks++
                }
            }

            expect(runtime.evaluateJavaScript("String(window.__w8ws.gettersOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w8ws.failErr)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w8ws.failClose").second?.endsWith("|false")).toBe(true)
            expect(runtime.evaluateJavaScript("window.__w8ws.srvClose").second).toEqual("1000|server-done|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            runtime.dispose()
            rejectServer.close()
            echoServer.close()
        }
    }

    it("covers KNodeWebSocketNativeAdapter disconnected guards, reconnect replacing previous client, close, and idempotent dispose", timeoutMs = 15_000L) {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val server = Wave8LoopbackWsServer(rejectHandshakeWith500 = false)
        val adapter = KNodeWebSocketNativeAdapter()
        try {
            withTimeout(10_000L) {
                // Before connect
                expect(adapter.bufferedAmount).toEqual(0L)
                expect(adapter.extensions).toEqual("")
                expect(adapter.sendText("not-open")).toBe(false)
                expect(adapter.sendBinary(byteArrayOf(1, 2))).toBe(false)
                adapter.close(1000, "noop")

                // First connection
                expect(adapter.connect("ws://127.0.0.1:${server.port}")).toBe(true)
                expect(adapter.isConnected).toBe(true)
                // Reconnect terminates previousClient cleanly
                expect(adapter.connect("ws://127.0.0.1:${server.port}")).toBe(true)
                expect(adapter.isConnected).toBe(true)

                adapter.close(1000, "client-close")
                // After close
                expect(adapter.sendText("after-close")).toBe(false)
                expect(adapter.sendBinary(byteArrayOf(3))).toBe(false)
                adapter.close(1000, "second-close")
            }
            adapter.dispose()
            adapter.dispose()
            expect(adapter.isDisposed).toBe(true)
            withTimeout(5_000L) {
                expect(adapter.connect("ws://127.0.0.1:${server.port}")).toBe(false)
            }
        } finally {
            adapter.dispose()
            server.close()
        }
    }
}

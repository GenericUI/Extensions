package com.nexustools.genericui.ext.webview.websockets

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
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

private class W14LoopbackWsServer : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile
    private var running = true
    private val sockets = ArrayList<Socket>()

    private val acceptThread = thread(isDaemon = true, name = "w14-ws-srv") {
        while (running) {
            val client = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            synchronized(sockets) { sockets.add(client) }
            thread(isDaemon = true, name = "w14-ws-conn") { handle(client) }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 5000
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val headers = readHttpHeaders(input) ?: return
            val key = headers["sec-websocket-key"] ?: return
            val proto = headers["sec-websocket-protocol"]?.split(',')?.firstOrNull()?.trim()
            val sha1 = MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
            val accept = Base64.getEncoder().encodeToString(sha1)
            val sb = StringBuilder()
                .append("HTTP/1.1 101 Switching Protocols\r\n")
                .append("Upgrade: websocket\r\n")
                .append("Connection: Upgrade\r\n")
                .append("Sec-WebSocket-Accept: ").append(accept).append("\r\n")
            if (!proto.isNullOrEmpty()) {
                sb.append("Sec-WebSocket-Protocol: ").append(proto).append("\r\n")
            }
            sb.append("\r\n")
            output.write(sb.toString().toByteArray(Charsets.US_ASCII))
            output.flush()

            while (running && !socket.isClosed) {
                val frame = readFrame(input) ?: break
                when (frame.first) {
                    0x1 -> {
                        val txt = frame.second.toString(Charsets.UTF_8)
                        if (txt == "drop-now") {
                            socket.close()
                            break
                        }
                        writeFrame(output, 0x1, frame.second)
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
            val hi = input.read()
            val lo = input.read()
            if (hi < 0 || lo < 0) return null
            len = (hi shl 8) or lo
        } else if (len == 127) {
            return null
        }
        val mask = if (masked) ByteArray(4) { input.read().toByte() } else null
        val data = ByteArray(len)
        var off = 0
        while (off < len) {
            val r = input.read(data, off, len - off)
            if (r < 0) return null
            off += r
        }
        if (mask != null) {
            for (i in 0 until len) {
                data[i] = (data[i].toInt() xor mask[i and 3].toInt()).toByte()
            }
        }
        return opcode to data
    }

    private fun writeFrame(output: OutputStream, opcode: Int, payload: ByteArray) {
        synchronized(output) {
            output.write(0x80 or (opcode and 0x0F))
            if (payload.size < 126) {
                output.write(payload.size)
            } else {
                output.write(126)
                output.write((payload.size ushr 8) and 0xFF)
                output.write(payload.size and 0xFF)
            }
            output.write(payload)
            output.flush()
        }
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

private fun createW14WsRuntime(
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_WEB_SOCKETS to true
        ),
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
val wave14WebSocketsCoverageSuite: JestSuiteNode = jestSuite("Wave14WebSocketsCoverageTest") {

    it("covers KNodeWebSocketNativeAdapter isConnected, reconnect, dispose-while-open close notify, and disconnected send guards", timeoutMs = 20_000L) {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val server = W14LoopbackWsServer()
        val adapter = KNodeWebSocketNativeAdapter()
        try {
            // Before connect: not connected, sends return false
            expect(adapter.isConnected).toBe(false)
            expect(adapter.sendText("early")).toBe(false)
            expect(adapter.sendBinary(byteArrayOf(1, 2))).toBe(false)

            val firstOpen = CompletableDeferred<Boolean>()
            adapter.setOnOpen { if (!firstOpen.isCompleted) firstOpen.complete(true) }
            expect(adapter.connect("ws://127.0.0.1:${server.port}", emptyList())).toBe(true)
            withTimeout(4_000L) { firstOpen.await() }
            expect(adapter.isConnected).toBe(true)

            // Re-connect on same adapter terminates previous client & joins previousJob
            val secondOpen = CompletableDeferred<Boolean>()
            val closeReasons = ArrayList<Pair<Int, String>>()
            adapter.setOnOpen { if (!secondOpen.isCompleted) secondOpen.complete(true) }
            adapter.setOnClose { code, reason -> closeReasons.add(code to reason) }
            expect(adapter.connect("ws://127.0.0.1:${server.port}", listOf("v2"))).toBe(true)
            withTimeout(4_000L) { secondOpen.await() }
            expect(adapter.isConnected).toBe(true)

            // Dispose while open triggers shouldNotifyClose -> onClose(1000, "Disposed")
            adapter.dispose()
            expect(adapter.isConnected).toBe(false)
            expect(closeReasons.any { it.second == "Disposed" }).toBe(true)

            // Disposed adapter guards
            expect(adapter.sendText("after-dispose")).toBe(false)
            expect(adapter.sendBinary(byteArrayOf(3))).toBe(false)
            expect(adapter.connect("ws://127.0.0.1:${server.port}", emptyList())).toBe(false)
        } finally {
            adapter.dispose()
            server.close()
        }
    }

    it("covers NjsWebSocketBridge accessors, arraybuffer send, close validation errors, invalid receivers, and abrupt server close", timeoutMs = 20_000L) {
        WebSocketsWebViewExtension.register()
        val server = W14LoopbackWsServer()
        val jsErrors = ArrayList<String>()
        val runtime = createW14WsRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w14 = { errs: [], url: '', ext: '', buf: -1, rs: -1, binType: '', gotArrBuf: false, closed: false, wasClean: true };
                  function cap(fn) { try { fn(); return ''; } catch (e) { return e.name || String(e); } }

                  // Invalid receiver checks on prototype methods
                  window.__w14.errs.push(cap(function() { WebSocket.prototype.send.call({}, 'x'); }));
                  window.__w14.errs.push(cap(function() { WebSocket.prototype.close.call({}); }));

                  var ws = new WebSocket('ws://127.0.0.1:${server.port}', ['chat']);
                  window.__w14.url = ws.url;
                  window.__w14.rs = ws.readyState;
                  window.__w14.buf = ws.bufferedAmount;
                  window.__w14.ext = ws.extensions;

                  // binaryType setter branches
                  ws.binaryType = 'arraybuffer';
                  ws.binaryType = 'invalid-type';
                  window.__w14.binType = ws.binaryType;

                  // Close validation errors (invalid code + >123-byte reason)
                  window.__w14.errs.push(cap(function() { ws.close(1005); }));
                  var longReason = '';
                  for (var i = 0; i < 140; i++) longReason += 'a';
                  window.__w14.errs.push(cap(function() { ws.close(3000, longReason); }));

                  ws.onopen = function() {
                    var ab = new ArrayBuffer(4);
                    var view = new Uint8Array(ab);
                    view[0] = 9; view[1] = 8; view[2] = 7; view[3] = 6;
                    ws.send(ab);
                  };
                  ws.onmessage = function(ev) {
                    if (ev.data instanceof ArrayBuffer) {
                      window.__w14.gotArrBuf = true;
                      ws.send('drop-now');
                    }
                  };
                  ws.onclose = function(ev) {
                    window.__w14.wasClean = !!ev.wasClean;
                    window.__w14.closed = true;
                  };
                </script></body></html>
                """.trimIndent(),
                "https://ws-w14.test/"
            )

            withTimeout(8_000L) {
                while (runtime.evaluateJavaScript("String(window.__w14.closed)").second != "true") {
                    runtime.stepPeriodicTick(10f)
                    delay(20L)
                }
            }

            expect(runtime.evaluateJavaScript("window.__w14.url").second).toEqual("ws://127.0.0.1:${server.port}")
            expect(runtime.evaluateJavaScript("String(window.__w14.rs)").second).toEqual("0")
            expect(runtime.evaluateJavaScript("String(window.__w14.buf)").second).toEqual("0")
            expect(runtime.evaluateJavaScript("window.__w14.binType").second).toEqual("arraybuffer")
            expect(runtime.evaluateJavaScript("String(window.__w14.gotArrBuf)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14.wasClean)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("window.__w14.errs.join(',')").second)
                .toEqual("TypeError,TypeError,InvalidAccessError,SyntaxError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
            server.close()
        }
    }
}

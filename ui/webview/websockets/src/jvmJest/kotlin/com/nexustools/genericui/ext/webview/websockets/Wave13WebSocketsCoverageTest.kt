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

private class W13LoopbackWsServer : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile
    private var running = true
    private val sockets = ArrayList<Socket>()

    private val acceptThread = thread(isDaemon = true, name = "w13-ws-srv") {
        while (running) {
            val client = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            synchronized(sockets) { sockets.add(client) }
            thread(isDaemon = true, name = "w13-ws-conn") { handle(client) }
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
                    0x1 -> writeFrame(output, 0x1, frame.second)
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
            val n = input.read(data, off, len - off)
            if (n < 0) return null
            off += n
        }
        if (mask != null) {
            for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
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

private fun createW13WsRuntime(
    enabled: Boolean = true,
    jsErrors: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_WEB_SOCKETS to enabled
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
val wave13WebSocketsCoverageSuite: JestSuiteNode = jestSuite("Wave13WebSocketsCoverageTest") {

    it("covers NjsWebSocketBridge constructor guards, protocol validation, blob binaryType, send states, close defaults, and drainQueuedActionsSilently", timeoutMs = 20_000L) {
        WebSocketsWebViewExtension.register()
        val server = W13LoopbackWsServer()
        val jsErrors = ArrayList<String>()
        val runtime = createW13WsRuntime(enabled = true, jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w13 = { errs: [], gotBlob: false, gotText: '', closed: false, proto: '' };
                  function cap(fn) { try { fn(); return ''; } catch (e) { return e.name || String(e); } }

                  window.__w13.errs.push(cap(function() { new WebSocket(); }));
                  window.__w13.errs.push(cap(function() { new WebSocket('http://127.0.0.1'); }));
                  window.__w13.errs.push(cap(function() { new WebSocket('ws://127.0.0.1:${server.port}', ''); }));
                  window.__w13.errs.push(cap(function() { new WebSocket('ws://127.0.0.1:${server.port}', 'bad proto'); }));
                  window.__w13.errs.push(cap(function() { new WebSocket('ws://127.0.0.1:${server.port}', ['dup', 'dup']); }));

                  // Invalid URL/port to test connect catch branch
                  var wsBadPort = new WebSocket('ws://127.0.0.1:99999');

                  var ws = new WebSocket('ws://127.0.0.1:${server.port}', 'single-proto');
                  window.__w13.errs.push(cap(function() { ws.send('too-early'); }));
                  ws.binaryType = 'blob';
                  ws.binaryType = undefined;
                  ws.onopen = function() {
                    window.__w13.proto = ws.protocol;
                    ws.send('hello-w13');
                    ws.send(new Uint8Array([11, 22, 33]));
                  };
                  ws.onmessage = function(ev) {
                    if (typeof ev.data === 'string') {
                      window.__w13.gotText = ev.data;
                    } else {
                      window.__w13.gotBlob = true;
                      ws.close(); // no-arg close (default 1000, "")
                      ws.send('while-closing'); // ignored in CLOSING state
                      ws.close(1000); // second close ignored in CLOSING state
                    }
                  };
                  ws.onclose = function() {
                    window.__w13.closed = true;
                  };
                </script></body></html>
                """.trimIndent(),
                "https://ws-w13.test/"
            )

            withTimeout(8_000L) {
                while (runtime.evaluateJavaScript("String(window.__w13.closed)").second != "true") {
                    runtime.stepPeriodicTick(10f)
                    delay(20L)
                }
            }

            expect(runtime.evaluateJavaScript("window.__w13.proto").second).toEqual("single-proto")
            expect(runtime.evaluateJavaScript("window.__w13.gotText").second).toEqual("hello-w13")
            expect(runtime.evaluateJavaScript("String(window.__w13.gotBlob)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w13.errs.join(',')").second)
                .toEqual("TypeError,SyntaxError,SyntaxError,SyntaxError,SyntaxError,InvalidStateError")
            expect(jsErrors).toEqual(emptyList<String>())

            // Open another socket and dispose runtime before pumping ticks so pending actions get drained silently
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  var wsDrain = new WebSocket('ws://127.0.0.1:${server.port}');
                  wsDrain.onopen = function() { wsDrain.send('drain-me'); };
                </script></body></html>
                """.trimIndent(),
                "https://ws-w13-drain.test/"
            )
            delay(150L)
        } finally {
            runtime.dispose()
            server.close()
        }

        // Disabled WebSockets capability -> WebSocketsWebViewFeaturePlugin omits WebSocket global -> TypeError
        val disabledRuntime = createW13WsRuntime(enabled = false)
        try {
            disabledRuntime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w13sec = '';
                  try { new WebSocket('ws://127.0.0.1:8080'); } catch (e) { window.__w13sec = e.name || String(e); }
                </script></body></html>
                """.trimIndent(),
                "https://ws-w13-sec.test/"
            )
            expect(disabledRuntime.evaluateJavaScript("window.__w13sec").second).toEqual("TypeError")
        } finally {
            disabledRuntime.dispose()
        }
    }

    it("covers KNodeWebSocketNativeAdapter text, binary, error listeners, and close when already closed", timeoutMs = 20_000L) {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val server = W13LoopbackWsServer()
        val adapter = KNodeWebSocketNativeAdapter()
        try {
            val openSig = CompletableDeferred<Boolean>()
            val gotText = CompletableDeferred<String>()
            val gotBytes = CompletableDeferred<ByteArray>()
            val errors = ArrayList<Throwable>()
            val closes = ArrayList<Pair<Int, String>>()

            adapter.setOnOpen { if (!openSig.isCompleted) openSig.complete(true) }
            adapter.setOnTextMessage { msg -> if (!gotText.isCompleted) gotText.complete(msg) }
            adapter.setOnBinaryMessage { bytes -> if (!gotBytes.isCompleted) gotBytes.complete(bytes) }
            adapter.setOnError { err -> errors.add(err) }
            adapter.setOnClose { code, reason -> closes.add(code to reason) }

            expect(adapter.connect("ws://127.0.0.1:${server.port}", listOf("echo"))).toBe(true)
            withTimeout(4_000L) { openSig.await() }

            expect(adapter.sendText("w13-text")).toBe(true)
            expect(withTimeout(4_000L) { gotText.await() }).toEqual("w13-text")

            val payload = byteArrayOf(7, 8, 9, 10)
            expect(adapter.sendBinary(payload)).toBe(true)
            expect(withTimeout(4_000L) { gotBytes.await() }.toList()).toEqual(payload.toList())

            adapter.close(1000, "w13-bye")
            // Calling close again after already closed hits early return guard
            adapter.close(1000, "w13-bye-2")
            expect(adapter.isConnected).toBe(false)
            expect(closes.isNotEmpty()).toBe(true)

            // Connect to unreachable port to exercise error/close path
            val errAdapter = KNodeWebSocketNativeAdapter()
            val errClosed = CompletableDeferred<Unit>()
            errAdapter.setOnError { errors.add(it) }
            errAdapter.setOnClose { _, _ -> if (!errClosed.isCompleted) errClosed.complete(Unit) }
            try {
                expect(errAdapter.connect("ws://127.0.0.1:1", emptyList())).toBe(false)
                // Re-close when never opened
                errAdapter.close(1000, "never-opened")
            } finally {
                errAdapter.dispose()
                errAdapter.dispose() // idempotent dispose
            }
        } finally {
            adapter.dispose()
            server.close()
        }
    }
}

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

private class W12LoopbackWsServer : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile
    private var running = true
    private val sockets = ArrayList<Socket>()

    private val acceptThread = thread(isDaemon = true, name = "w12-ws-srv") {
        while (running) {
            val client = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            synchronized(sockets) { sockets.add(client) }
            thread(isDaemon = true, name = "w12-ws-conn") { handle(client) }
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
                        val text = frame.second.toString(Charsets.UTF_8)
                        if (text == "trigger-masked-error") {
                            writeFrame(output, 0x1, frame.second, masked = true)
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

    private fun writeFrame(output: OutputStream, opcode: Int, payload: ByteArray, masked: Boolean = false) {
        synchronized(output) {
            output.write(0x80 or (opcode and 0x0F))
            val maskFlag = if (masked) 0x80 else 0
            if (payload.size < 126) {
                output.write(maskFlag or payload.size)
            } else {
                output.write(maskFlag or 126)
                output.write((payload.size ushr 8) and 0xFF)
                output.write(payload.size and 0xFF)
            }
            if (masked) {
                val mask = byteArrayOf(0x12, 0x34, 0x56, 0x78)
                output.write(mask)
                val maskedPayload = ByteArray(payload.size) { idx ->
                    (payload[idx].toInt() xor mask[idx % 4].toInt()).toByte()
                }
                output.write(maskedPayload)
            } else {
                output.write(payload)
            }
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

private fun createW12WsRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    diagLogs: MutableList<Pair<String, String>> = ArrayList()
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
    ).also { rt ->
        rt.engine.onDiagnosticMessage = { lvl, msg -> diagLogs.add(lvl to msg) }
    }
}

@JestSuite
val wave12WebSocketsSuite: JestSuiteNode = jestSuite("Wave12WebSockets") {

    it("covers NjsWebSocketBridge binaryType arraybuffer, Uint8ClampedArray, array-like protocols, close code validation, no-arg send, and callback diagnostic catch", timeoutMs = 25_000L) {
        WebSocketsWebViewExtension.register()
        val server = W12LoopbackWsServer()
        val jsErrors = ArrayList<String>()
        val diagLogs = ArrayList<Pair<String, String>>()
        val runtime = createW12WsRuntime(jsErrors = jsErrors, diagLogs = diagLogs)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w12ws = {
                    proto: '',
                    ext: '',
                    bufAmt: -1,
                    abLen: -1,
                    errs: [],
                    closedCode: -1
                  };
                  function catchName(fn) { try { fn(); return ''; } catch (e) { return e.name || String(e); } }

                  // Array-like protocols object + binaryType arraybuffer + Uint8ClampedArray + backed byteLength
                  var ws = new WebSocket('ws://127.0.0.1:${server.port}', { length: 1, '0': 'chat' });
                  ws.binaryType = 'arraybuffer';
                  ws.binaryType = 'invalid-ignored';
                  ws.onopen = function() {
                    window.__w12ws.proto = ws.protocol;
                    window.__w12ws.ext = ws.extensions;
                    window.__w12ws.bufAmt = ws.bufferedAmount;
                    ws.send(); // no-arg no-op
                    ws.send(new Uint8ClampedArray([65, 66, 67]));
                    var backing = new Uint8Array([10, 68, 69, 70]);
                    ws.send({ buffer: { __bytes: backing }, byteOffset: 1, byteLength: 2 });
                  };
                  ws.onmessage = function(ev) {
                    if (ev.data instanceof ArrayBuffer) {
                      window.__w12ws.abLen = ev.data.byteLength;
                      window.__w12ws.errs.push(catchName(function() { ws.close(2999); }));
                      window.__w12ws.errs.push(catchName(function() { ws.close(1000, 'x'.repeat(130)); }));
                      ws.close(3000, 'bye');
                    }
                  };
                  ws.onclose = function(e) {
                    window.__w12ws.closedCode = e.code;
                  };
                </script></body></html>
                """.trimIndent(),
                "https://ws-w12.test/"
            )

            withTimeout(8_000L) {
                while (runtime.evaluateJavaScript("String(window.__w12ws.closedCode)").second != "3000") {
                    runtime.stepPeriodicTick(10f)
                    delay(20L)
                }
            }

            expect(runtime.evaluateJavaScript("window.__w12ws.proto").second).toEqual("chat")
            expect(runtime.evaluateJavaScript("Number(window.__w12ws.abLen) > 0").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w12ws.errs.join(',')").second).toEqual("InvalidAccessError,SyntaxError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
            server.close()
        }
    }

    it("covers NjsWebSocketBridge callback exception reporting and error diagnostic logging", timeoutMs = 15_000L) {
        WebSocketsWebViewExtension.register()
        val server = W12LoopbackWsServer()
        val jsErrors = ArrayList<String>()
        val diagLogs = ArrayList<Pair<String, String>>()
        val runtime = createW12WsRuntime(jsErrors = jsErrors, diagLogs = diagLogs)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w12err = { badClosed: false, errFired: false, errClosed: false };
                  var wsBad = new WebSocket('ws://127.0.0.1:1');
                  wsBad.onclose = function() { window.__w12err.badClosed = true; };
                  var wsThrow = new WebSocket('ws://127.0.0.1:${server.port}');
                  wsThrow.onopen = function() { throw new Error('w12-callback-boom'); };
                  var wsErr = new WebSocket('ws://127.0.0.1:${server.port}');
                  wsErr.onopen = function() { wsErr.send('trigger-masked-error'); };
                  wsErr.onerror = function() { window.__w12err.errFired = true; };
                  wsErr.onclose = function() { window.__w12err.errClosed = true; };
                </script></body></html>
                """.trimIndent(),
                "https://ws-w12-err.test/"
            )
            withTimeout(6_000L) {
                while (
                    jsErrors.isEmpty() ||
                    runtime.evaluateJavaScript("String(window.__w12err.badClosed + ',' + window.__w12err.errFired + ',' + window.__w12err.errClosed)").second != "true,true,true" ||
                    diagLogs.none { it.first == "error" }
                ) {
                    runtime.stepPeriodicTick(10f)
                    delay(20L)
                }
            }
            expect(jsErrors).toEqual(listOf("Error: w12-callback-boom"))
            expect(diagLogs.any { it.first == "error" && it.second.contains("WebSocket error") }).toBe(true)
        } finally {
            runtime.dispose()
            server.close()
        }
    }

    it("covers KNodeWebSocketNativeAdapter reconnect, close, dispose-while-open, post-dispose connect, and closed send guards", timeoutMs = 20_000L) {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val server = W12LoopbackWsServer()
        val adapter = KNodeWebSocketNativeAdapter()
        try {
            val open1 = CompletableDeferred<Boolean>()
            val closeCodes = ArrayList<Pair<Int, String>>()
            adapter.setOnOpen { if (!open1.isCompleted) open1.complete(true) }
            adapter.setOnClose { code, reason -> closeCodes.add(code to reason) }

            val ok1 = adapter.connect("ws://127.0.0.1:${server.port}", listOf("sub1"))
            expect(ok1).toBe(true)
            withTimeout(4_000L) { open1.await() }
            expect(adapter.isConnected).toBe(true)
            expect(adapter.extensions.length >= 0).toBe(true)
            expect(adapter.bufferedAmount >= 0L).toBe(true)
            expect(adapter.url).toEqual("ws://127.0.0.1:${server.port}")

            // Reconnect on same adapter exercises previousClient terminate + previousJob.join
            val ok2 = adapter.connect("ws://127.0.0.1:${server.port}", emptyList())
            expect(ok2).toBe(true)
            expect(adapter.sendText("ping")).toBe(true)
            expect(adapter.sendBinary(byteArrayOf(1, 2, 3))).toBe(true)

            // Explicit close
            adapter.close(1000, "done")
            expect(adapter.isConnected).toBe(false)
            expect(adapter.sendText("after-close")).toBe(false)
            expect(adapter.sendBinary(byteArrayOf(4))).toBe(false)

            // Second adapter: dispose while connected -> shouldNotifyClose("Disposed"), and connect after dispose -> false
            val adapter2 = KNodeWebSocketNativeAdapter()
            val dispReasons = ArrayList<String>()
            adapter2.setOnClose { _, reason -> dispReasons.add(reason) }
            try {
                expect(adapter2.connect("ws://127.0.0.1:${server.port}", emptyList())).toBe(true)
                adapter2.dispose()
                expect(dispReasons.contains("Disposed")).toBe(true)
                expect(adapter2.connect("ws://127.0.0.1:${server.port}", emptyList())).toBe(false)
            } finally {
                adapter2.dispose()
            }
        } finally {
            adapter.dispose()
            server.close()
        }
    }
}

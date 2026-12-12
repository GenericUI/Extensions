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
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread

private class LoopbackWsEchoServer : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile
    private var running = true
    private val clientSockets = ArrayList<Socket>()

    private val acceptThread = thread(isDaemon = true, name = "wave6-ws-echo") {
        while (running) {
            val client = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            synchronized(clientSockets) { clientSockets.add(client) }
            thread(isDaemon = true, name = "wave6-ws-client") {
                handleClient(client)
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 5000
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val headers = readHttpHeaders(input) ?: return
            val key = headers["sec-websocket-key"] ?: return
            val accept = computeAccept(key)
            val reqProto = headers["sec-websocket-protocol"]
                ?.split(",")
                ?.firstOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val sb = StringBuilder()
            sb.append("HTTP/1.1 101 Switching Protocols\r\n")
            sb.append("Upgrade: websocket\r\n")
            sb.append("Connection: Upgrade\r\n")
            sb.append("Sec-WebSocket-Accept: ").append(accept).append("\r\n")
            if (reqProto != null) {
                sb.append("Sec-WebSocket-Protocol: ").append(reqProto).append("\r\n")
            }
            sb.append("\r\n")
            output.write(sb.toString().toByteArray(Charsets.US_ASCII))
            output.flush()

            while (running && !socket.isClosed) {
                val frame = readFrame(input) ?: break
                val opcode = frame.first
                val payload = frame.second
                when (opcode) {
                    0x1 -> {
                        val txt = payload.toString(Charsets.UTF_8)
                        if (txt == "trigger-close") {
                            val reason = "server-bye".toByteArray(Charsets.UTF_8)
                            val closeBody = ByteArray(2 + reason.size)
                            closeBody[0] = ((1000 ushr 8) and 0xFF).toByte()
                            closeBody[1] = (1000 and 0xFF).toByte()
                            reason.copyInto(closeBody, 2)
                            writeFrame(output, 0x8, closeBody)
                            break
                        } else {
                            writeFrame(output, 0x1, payload)
                        }
                    }
                    0x2 -> writeFrame(output, 0x2, payload)
                    0x8 -> {
                        writeFrame(output, 0x8, payload)
                        break
                    }
                    0x9 -> writeFrame(output, 0xA, payload)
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
        val lines = buf.toString().split("\r\n")
        for (i in 1 until lines.size) {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon > 0) {
                map[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
        }
        return map
    }

    private fun computeAccept(key: String): String {
        val magic = key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val sha1 = MessageDigest.getInstance("SHA-1").digest(magic.toByteArray(Charsets.US_ASCII))
        return Base64.getEncoder().encodeToString(sha1)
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

    override fun close() {
        running = false
        try {
            server.close()
        } catch (_: Throwable) {
        }
        synchronized(clientSockets) {
            for (s in clientSockets) {
                try {
                    s.close()
                } catch (_: Throwable) {
                }
            }
        }
        acceptThread.join(1000)
    }
}

private fun createWave6WsJvmRuntime(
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
val wave6WebSocketRoundtripSuite: JestSuiteNode = jestSuite("Wave6WebSocketRoundtripTest") {

    it("completes full WebSocket open, text/binary send & receive (blob and arraybuffer), subprotocol, and close", timeoutMs = 20_000L) {
        WebSocketsWebViewExtension.register()
        val server = LoopbackWsEchoServer()
        val jsErrors = ArrayList<String>()
        val runtime = createWave6WsJvmRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__wsLog = { msgs: [], opened: false, closed: false };
                  var ws = new WebSocket('ws://127.0.0.1:${server.port}', ['chat', 'v2']);
                  ws.onopen = function() {
                    window.__wsLog.opened = true;
                    window.__wsLog.protocol = ws.protocol;
                    window.__wsLog.readyOpen = (ws.readyState === WebSocket.OPEN);
                    ws.send('hello-wave6');
                  };
                  var step = 0;
                  ws.onmessage = function(ev) {
                    if (step === 0) {
                      window.__wsLog.textEcho = ev.data;
                      step = 1;
                      ws.binaryType = 'blob';
                      ws.send(new Uint8Array([10, 20, 30]));
                    } else if (step === 1) {
                      window.__wsLog.blobSize = (ev.data && typeof ev.data.size === 'number') ? ev.data.size : -1;
                      step = 2;
                      ws.binaryType = 'arraybuffer';
                      var ab = new ArrayBuffer(3);
                      new Uint8Array(ab).set([41, 42, 43]);
                      ws.send(ab);
                    } else if (step === 2) {
                      var u8 = new Uint8Array(ev.data);
                      window.__wsLog.abEcho = u8[0] + ',' + u8[1] + ',' + u8[2];
                      step = 3;
                      ws.send(new Uint8ClampedArray([7, 8]));
                    } else if (step === 3) {
                      var u8c = new Uint8Array(ev.data);
                      window.__wsLog.clampedEcho = u8c[0] + ',' + u8c[1];
                      step = 4;
                      ws.send(new DataView(new Uint8Array([99, 55, 66]).buffer, 1, 2));
                    } else if (step === 4) {
                      var u8dv = new Uint8Array(ev.data);
                      window.__wsLog.dvEcho = u8dv[0] + ',' + u8dv[1];
                      ws.close(1000, 'done');
                    }
                  };
                  ws.onclose = function(ev) {
                    window.__wsLog.closed = true;
                    window.__wsLog.closeMeta = ev.code + '|' + ev.reason + '|' + ev.wasClean;
                  };
                </script></body></html>
                """.trimIndent(),
                "https://ws-live.local/"
            )

            runBlocking {
                var ticks = 0
                while (ticks < 80) {
                    runtime.stepPeriodicTick(10f)
                    if (runtime.evaluateJavaScript("String(window.__wsLog.closed)").second == "true") break
                    delay(25L)
                    ticks++
                }
            }

            expect(runtime.evaluateJavaScript("String(window.__wsLog.opened)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__wsLog.protocol").second).toEqual("chat")
            expect(runtime.evaluateJavaScript("String(window.__wsLog.readyOpen)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__wsLog.textEcho").second).toEqual("hello-wave6")
            expect(runtime.evaluateJavaScript("String(window.__wsLog.blobSize)").second).toEqual("3")
            expect(runtime.evaluateJavaScript("window.__wsLog.abEcho").second).toEqual("41,42,43")
            expect(runtime.evaluateJavaScript("window.__wsLog.clampedEcho").second).toEqual("7,8")
            expect(runtime.evaluateJavaScript("window.__wsLog.dvEcho").second).toEqual("55,66")
            expect(runtime.evaluateJavaScript("String(window.__wsLog.closed)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__wsLog.closeMeta").second).toEqual("1000|done|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            runtime.dispose()
            server.close()
        }
    }

    it("exercises KNodeWebSocketNativeAdapter direct connect, sendText, sendBinary, and dispose-while-connected", timeoutMs = 15_000L) {
        WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
        val server = LoopbackWsEchoServer()
        val adapter = KNodeWebSocketNativeAdapter()
        val receivedText = ArrayList<String>()
        val receivedBinary = ArrayList<ByteArray>()
        var closedPair: Pair<Int, String>? = null

        adapter.setOnTextMessage { receivedText.add(it) }
        adapter.setOnBinaryMessage { receivedBinary.add(it) }
        adapter.setOnClose { code, reason -> closedPair = code to reason }

        try {
            runBlocking {
                val connected = adapter.connect("ws://127.0.0.1:${server.port}", protocols = listOf("echo"))
                expect(connected).toBe(true)
                expect(adapter.isConnected).toBe(true)
                expect(adapter.protocol).toEqual("echo")
                expect(adapter.sendText("ping-direct")).toBe(true)
                expect(adapter.sendBinary(byteArrayOf(1, 2, 3, 4))).toBe(true)

                var waited = 0
                while ((receivedText.isEmpty() || receivedBinary.isEmpty()) && waited < 40) {
                    delay(25L)
                    waited++
                }
                expect(receivedText).toEqual(listOf("ping-direct"))
                expect(receivedBinary.size).toBe(1)
                expect(receivedBinary[0].contentEquals(byteArrayOf(1, 2, 3, 4))).toBe(true)
            }

            // Dispose while connected notifies onClose cleanly
            adapter.dispose()
            expect(adapter.isDisposed).toBe(true)
            expect(adapter.isConnected).toBe(false)
            expect(closedPair).toBeNotNull()
        } finally {
            adapter.dispose()
            server.close()
        }
    }
}

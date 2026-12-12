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
import kotlinx.coroutines.withTimeout
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import kotlin.concurrent.thread

private class Wave10LoopbackWsServer : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile
    private var running = true
    private val sockets = ArrayList<Socket>()

    private val acceptThread = thread(isDaemon = true, name = "wave10-ws-srv") {
        while (running) {
            val client = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            synchronized(sockets) { sockets.add(client) }
            thread(isDaemon = true, name = "wave10-ws-conn") {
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
                        if (txt == "send-bin") {
                            writeFrame(output, 0x2, byteArrayOf(1, 2, 3, 4))
                        } else if (txt == "burst") {
                            writeFrame(output, 0x1, "b1".toByteArray(Charsets.UTF_8))
                            writeFrame(output, 0x1, "b2".toByteArray(Charsets.UTF_8))
                            writeFrame(output, 0x1, "b3".toByteArray(Charsets.UTF_8))
                        } else if (txt == "drop-abrupt") {
                            socket.close()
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

private fun createWave10WsRuntime(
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
val wave10WebSocketsSuite: JestSuiteNode = jestSuite("Wave10WebSocketsTest") {

    it("covers NjsWebSocketBridge fallback binary payloads, missing globals fallbacks, ctor/fn names, and malformed ws url catch", timeoutMs = 25_000L) {
        WebSocketsWebViewExtension.register()
        val server = Wave10LoopbackWsServer()
        val jsErrors = ArrayList<String>()
        val runtime = createWave10WsRuntime(jsErrors = jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__w10 = {
                    ctorName: WebSocket.name,
                    fnName: WebSocket.prototype.send.name,
                    malformedClosed: false,
                    malformedErr: false,
                    fallbackDomErr: '',
                    echoed: [],
                    abFallback: false,
                    blobFallback: false,
                    openDone: false
                  };

                  // Fallback DOMException when globalThis.DOMException is absent
                  var savedDomEx = globalThis.DOMException;
                  try {
                    delete globalThis.DOMException;
                    try {
                      new WebSocket('http://bad-scheme.local');
                    } catch (e) {
                      window.__w10.fallbackDomErr = (e && e.name ? e.name : '') + ':' + (e && e.message ? e.message : '');
                    }
                  } finally {
                    globalThis.DOMException = savedDomEx;
                  }

                  // Malformed ws:// URL that passes scheme check but throws in WebSocketClient connect
                  var wsBad = new WebSocket('ws://');
                  wsBad.onerror = function() { window.__w10.malformedErr = true; };
                  wsBad.onclose = function(e) { window.__w10.malformedClosed = !e.wasClean; };

                  // Echo socket exercising binary payload fallback branches and ArrayBuffer/Blob fallback branches
                  var savedBlob = globalThis.Blob;
                  var savedAB = globalThis.ArrayBuffer;
                  var ws = new WebSocket('ws://127.0.0.1:${server.port}');
                  ws.onopen = function() {
                    delete globalThis.Blob;
                    delete globalThis.ArrayBuffer;
                    window.__w10.openDone = true;
                    // 1. backed buffer with byteOffset and undefined byteLength
                    var backing = new Uint8Array([10, 65, 66, 67]);
                    ws.send({ buffer: { __bytes: backing }, byteOffset: 1 });
                    // 2. non-Uint8Array __bytes on buffer -> falls back to length
                    ws.send({ buffer: { __bytes: {} }, length: 2, 0: 68, 1: 69 });
                    // 3. non-Uint8Array __bytes on buffer -> falls back to size
                    ws.send({ buffer: { __bytes: {} }, size: 2, 0: 70, 1: 71 });
                    // 4. non-Uint8Array __bytes on buffer -> falls back to toString()
                    ws.send({ buffer: { __bytes: {} }, toString: function() { return 'HI'; } });
                  };
                  ws.onmessage = function(ev) {
                    if (ev.data && ev.data.__bytes) {
                      var len = ev.data.__bytes.length;
                      if (ws.binaryType === 'blob') {
                        window.__w10.blobFallback = (ev.data.size === len && ev.data.type === 'application/octet-stream');
                        ws.binaryType = 'arraybuffer';
                        ws.send('send-bin');
                      } else {
                        window.__w10.abFallback = (ev.data.byteLength === len);
                        ws.close(1000, 'done');
                      }
                    }
                  };
                  ws.onclose = function() {
                    globalThis.Blob = savedBlob;
                    globalThis.ArrayBuffer = savedAB;
                  };
                </script></body></html>
                """.trimIndent(),
                "https://ws-w10.local/"
            )

            try {
                withTimeout(10_000L) {
                    var ticks = 0
                    while (ticks < 180) {
                        runtime.stepPeriodicTick(10f)
                        val done = runtime.evaluateJavaScript("String(window.__w10.abFallback && window.__w10.blobFallback)").second
                        val badDone = runtime.evaluateJavaScript("String(window.__w10.malformedClosed)").second
                        if (done == "true" && badDone == "true") break
                        delay(20L)
                        ticks++
                    }
                }
            } finally {
                runtime.evaluateJavaScript(
                    "if (typeof savedBlob !== 'undefined') globalThis.Blob = savedBlob; if (typeof savedAB !== 'undefined') globalThis.ArrayBuffer = savedAB;"
                )
            }

            expect(runtime.evaluateJavaScript("window.__w10.ctorName").second).toEqual("WebSocket")
            expect(runtime.evaluateJavaScript("window.__w10.fnName").second).toEqual("send")
            expect(runtime.evaluateJavaScript("window.__w10.fallbackDomErr").second?.startsWith("SyntaxError:")).toBe(true)
            expect(runtime.evaluateJavaScript("String(window.__w10.malformedErr)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w10.malformedClosed)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w10.blobFallback)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w10.abFallback)").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            runtime.dispose()
            server.close()
        }
    }

    it("covers queued action silent drain on document dispose and KNodeWebSocketNativeAdapter close completion", timeoutMs = 20_000L) {
        WebSocketsWebViewExtension.register()
        val server = Wave10LoopbackWsServer()
        val runtime = createWave10WsRuntime()
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__burstOpen = false;
                  var ws = new WebSocket('ws://127.0.0.1:${server.port}');
                  ws.onopen = function() {
                    window.__burstOpen = true;
                    ws.send('burst');
                  };
                </script></body></html>
                """.trimIndent(),
                "https://ws-w10-drain.local/"
            )
            withTimeout(10_000L) {
                var ticks = 0
                while (ticks < 100) {
                    runtime.stepPeriodicTick(10f)
                    if (runtime.evaluateJavaScript("String(window.__burstOpen)").second == "true") break
                    delay(15L)
                    ticks++
                }
            }
            // Give server a moment to push burst frames into pendingWsActions before disposing without ticking
            delay(120L)
            expect(WebSocketsWebViewFeaturePlugin.hasPendingAsyncWork(runtime)).toBe(true)
            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            expect(WebSocketsWebViewFeaturePlugin.hasPendingAsyncWork(runtime)).toBe(false)
        } finally {
            WebSocketsWebViewFeaturePlugin.onDocumentDisposed(runtime.engine)
            runtime.dispose()
        }

        // Direct adapter close with full server close-frame handshake echo + post-dispose checks
        val adapter = KNodeWebSocketNativeAdapter()
        try {
            withTimeout(10_000L) {
                expect(adapter.connect("ws://127.0.0.1:${server.port}")).toBe(true)
                expect(adapter.sendText("ping")).toBe(true)
                expect(adapter.sendBinary(byteArrayOf(7, 8))).toBe(true)
                adapter.close(1000, "clean-bye")
                expect(adapter.isConnected).toBe(false)
            }
            adapter.dispose()
            expect(adapter.isDisposed).toBe(true)
        } finally {
            adapter.dispose()
            server.close()
        }
    }
}

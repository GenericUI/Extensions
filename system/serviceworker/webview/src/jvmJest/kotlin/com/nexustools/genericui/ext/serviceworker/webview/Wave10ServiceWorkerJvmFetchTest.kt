package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

private class Wave10SwHttpServer : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val port: Int = server.localPort
    @Volatile
    private var running = true
    private val sockets = ArrayList<Socket>()

    private val acceptThread = thread(isDaemon = true, name = "wave10-sw-http") {
        while (running) {
            val client = try {
                server.accept()
            } catch (_: Throwable) {
                break
            }
            synchronized(sockets) { sockets.add(client) }
            thread(isDaemon = true, name = "wave10-sw-conn") {
                handle(client)
            }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 3000
            val input = socket.getInputStream()
            val reqLine = readRequestLine(input) ?: return
            val path = reqLine.split(" ").getOrNull(1).orEmpty()
            val (status, mime, body) = when (path) {
                "/sw.js" -> Triple(
                    "200 OK",
                    "application/javascript",
                    "self.addEventListener('activate', function(){});"
                )
                "/drop.js" -> Triple("500 Internal Server Error", "text/plain", "")
                else -> Triple("200 OK", "text/html", "<html><body>sw-http</body></html>")
            }
            val bodyBytes = body.toByteArray(Charsets.UTF_8)
            val resp = buildString {
                append("HTTP/1.1 ").append(status).append("\r\n")
                append("Content-Type: ").append(mime).append("\r\n")
                append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(Charsets.US_ASCII)
            val out = socket.getOutputStream()
            out.write(resp)
            out.write(bodyBytes)
            out.flush()
        } catch (_: Throwable) {
        } finally {
            try {
                socket.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun readRequestLine(input: InputStream): String? {
        val buf = StringBuilder()
        while (buf.length < 8192) {
            val b = input.read()
            if (b < 0) break
            buf.append(b.toChar())
            if (buf.endsWith("\r\n\r\n")) break
        }
        return buf.toString().lineSequence().firstOrNull()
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

@JestSuite
val wave10ServiceWorkerJvmFetchSuite: JestSuiteNode = jestSuite("Wave10ServiceWorkerJvmFetchTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true)
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
        ServiceWorkerExtension.resetForTests()
    }

    it("covers async HTTP ServiceWorker fetch path, CompletedSwFetch, and pumpPendingRegistrations", timeoutMs = 20_000L) {
        ServiceWorkerWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin")

        val server = Wave10SwHttpServer()
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "w10-sw-jvm",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SERVICE_WORKER to true),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { err -> jsErrors.add(err) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )

        try {
            // Do NOT set customFetcher so isNetworkFetch == true
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "http://127.0.0.1:${server.port}/index.html")
            runtime.stepPeriodicTick(5f)

            runtime.evaluateJavaScript(
                """
                window.__swNet = { okState: '', dropErr: '' };
                navigator.serviceWorker.register('/sw.js').then(function(reg) {
                  window.__swNet.okState = reg.active ? reg.active.state : 'none';
                });
                navigator.serviceWorker.register('/drop.js').catch(function(e) {
                  window.__swNet.dropErr = e && e.name ? e.name : String(e);
                });
                """.trimIndent()
            )

            withTimeout(12_000L) {
                var ticks = 0
                while (ticks < 300) {
                    runtime.stepPeriodicTick(10f)
                    val okState = runtime.evaluateJavaScript("window.__swNet.okState").second
                    val dropErr = runtime.evaluateJavaScript("window.__swNet.dropErr").second
                    if (!okState.isNullOrEmpty() && !dropErr.isNullOrEmpty()) break
                    delay(20L)
                    ticks++
                }
            }

            expect(runtime.evaluateJavaScript("window.__swNet.okState").second).toEqual("activated")
            expect(runtime.evaluateJavaScript("window.__swNet.dropErr").second).toEqual("TypeError")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
            server.close()
        }
    }
}

package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.modules.http.KNodeHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

private class Wave39LoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
}

private inline fun withWave39SlowServer(
    delayMs: Long,
    block: (port: Int) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = Wave39LoopbackState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val url = req.url.orEmpty()
        if (url == "/slow") {
            serverLoop.setTimeout(delayMs) {
                res.statusCode = 200
                res.setHeader("content-type", "text/plain")
                res.end(KNodeBuffer.from("slow-ok"))
            }
        } else {
            res.statusCode = 200
            res.setHeader("content-type", "text/plain")
            res.end(KNodeBuffer.from("fast"))
        }
    }
    val serverJob = CoroutineScope(Dispatchers.Default).launch {
        try {
            serverLoop.withCurrent {
                server.listen(0, "127.0.0.1") {
                    state.listenPort = server.address()?.port ?: 0
                }
                serverLoop.run()
            }
        } catch (t: Throwable) {
            state.serverError = t
        }
    }
    try {
        runBlocking {
            var waited = 0L
            while (state.listenPort == 0 && state.serverError == null && waited < 5_000L) {
                delay(10L)
                waited += 10L
            }
        }
        expect(state.serverError).toBeNull()
        expect(state.listenPort > 0).toBe(true)
        block(state.listenPort)
    } finally {
        try { server.close() } catch (_: Throwable) {}
        try { serverLoop.stop(0) } catch (_: Throwable) {}
        serverJob.cancel()
    }
}

@JestSuite
val webViewWave39AsyncFetchSuite: JestSuiteNode =
    jestSuite("WebViewWave39AsyncFetchTest") {

        it("httpFetchDoesNotBlockJsThreadAndSettlesAsynchronously", timeoutMs = 20_000L) {
            val jsErrors = ArrayList<String>()
            WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
            val runtime = WebViewWorkerRuntime(
                initialWidth = 640,
                initialHeight = 480,
                enableJavaScript = true,
                allowFileAccess = false,
                capabilities = WebViewResolvedCapabilities(),
                userAgentOverride = null,
                onConsoleMessage = { _, _, _, _ -> },
                onJavaScriptError = { err -> jsErrors.add(err) },
                onPageFinished = { _, _, _ -> },
                onWebMessageToHost = {},
                onHostBridgeCall = { _, _ -> "{}" },
                njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
            )
            withWave39SlowServer(delayMs = 150L) { port ->
                try {
                    runtime.loadHtml(
                        """
                        <!DOCTYPE html>
                        <html><body>
                          <script>
                            window.__fetchState = 'init';
                            window.__fetchText = '';
                            window.kickSlowFetch = function() {
                              fetch('/slow').then(function(r) {
                                return r.text();
                              }).then(function(t) {
                                window.__fetchText = t;
                                window.__fetchState = 'done';
                              });
                              window.__fetchState = 'pending';
                              return window.__fetchState;
                            };
                          </script>
                        </body></html>
                        """.trimIndent(),
                        "http://127.0.0.1:$port/index.html"
                    )

                    val evalStart = TimeSource.Monotonic.markNow()
                    val syncStatus = runtime.evaluateJavaScript("window.kickSlowFetch()").second
                    val evalElapsedMs = evalStart.elapsedNow().inWholeMilliseconds

                    expect(syncStatus).toEqual("pending")
                    expect(evalElapsedMs < 100L).toBe(true)
                    expect(runtime.needsPeriodicTick()).toBe(true)

                    runBlocking {
                        for (i in 0 until 20) {
                            runtime.stepPeriodicTick(16f)
                            if (runtime.evaluateJavaScript("window.__fetchState").second == "done") break
                            delay(25L)
                        }
                    }

                    expect(jsErrors).toEqual(emptyList<String>())
                    expect(runtime.evaluateJavaScript("window.__fetchState").second).toEqual("done")
                    expect(runtime.evaluateJavaScript("window.__fetchText").second).toEqual("slow-ok")
                } finally {
                    runtime.dispose()
                }
            }
        }
    }

@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

private fun createTlaRuntime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true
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

private fun pumpTlaTicks(runtime: WebViewWorkerRuntime, checkExpr: String, maxRounds: Int = 40) {
    for (i in 0 until maxRounds) {
        runtime.stepPeriodicTick(16f)
        val (_, done) = runtime.evaluateJavaScript(checkExpr)
        if (done == "true") break
        Thread.sleep(5L)
    }
}

private fun startTestModuleHttpServer(routes: Map<String, Pair<String, String>>): HttpServer {
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { ex ->
        val path = ex.requestURI.path.orEmpty().ifEmpty { "/" }
        val hit = routes[path]
        if (hit == null) {
            val notFound = "Not Found".toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.set("Content-Type", "text/plain; charset=utf-8")
            ex.sendResponseHeaders(404, notFound.size.toLong())
            ex.responseBody.use { it.write(notFound) }
        } else {
            val bytes = hit.second.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.set("Content-Type", hit.first)
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
    }
    server.start()
    return server
}

@JestSuite
val njsEsModuleTopLevelAwaitSuite: JestSuiteNode = jestSuite("NjsEsModuleTopLevelAwaitTest") {

    it("detects top-level await accurately and keeps nested async/literals synchronous", timeoutMs = 15_000L) {
        val syncSource = """
            // await in comment
            /* await Promise.resolve(1) */
            const s = "await Promise.resolve(2)";
            const t = `template await`;
            const rx = /await\s+foo/;
            const obj = { await: 1, async m() { return await Promise.resolve(3); } };
            export async function runAsync() { return await Promise.resolve(4); }
            export const fn = async () => await Promise.resolve(5);
            export const value = obj.await;
        """.trimIndent()
        expect(NjsEs6Preprocessor.hasTopLevelAwait(syncSource)).toBe(false)

        val tlaSource = """
            let wasmInstance;
            try {
                if (false) {
                    wasmInstance = await Promise.resolve(null);
                } else {
                    wasmInstance = (await instantiateAsync()).instance;
                }
            } catch (e) {}
            const exports = wasmInstance.exports;
            export const { _start } = exports;
            exports._start();
        """.trimIndent()
        expect(NjsEs6Preprocessor.hasTopLevelAwait(tlaSource)).toBe(true)

        val jsErrors = ArrayList<String>()
        val runtime = createTlaRuntime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://tla-unit.test/")
            val ctx = runtime.pluginContext
            val loader = NjsEsModuleLoader(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                events = ctx.events,
                windowObj = ctx.windowObj,
                moduleFetcher = { url, _ ->
                    if (url == "https://tla-unit.test/sync.mjs") {
                        WebResourceResult(url, 200, "OK", "application/javascript", bytes = syncSource.encodeToByteArray())
                    } else {
                        null
                    }
                }
            )
            val ns = loader.executeModuleUrl("https://tla-unit.test/sync.mjs")
            expect(loader.getPendingEvaluationPromise("https://tla-unit.test/sync.mjs")).toBe(null)
            expect(ns.get("value").toInt()).toBe(1)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("executes Kotlin/Wasm wasm-loader TLA try/if/else pattern and defers script load event until after _start", timeoutMs = 20_000L) {
        val loaderMjs = """
            let wasmInstance;
            try {
                if (window.__useAltBranch) {
                    wasmInstance = await Promise.resolve({
                        exports: {
                            _start: function() {
                                window.__events.push("alt:_start");
                            }
                        }
                    });
                } else {
                    wasmInstance = (await window.__fakeInstantiateStreaming("app.wasm", {}, {})).instance;
                }
            } catch (e) {
                window.__events.push("caught:" + String(e));
            }
            const exports = wasmInstance.exports;
            export const { _start } = exports;
            exports._start();
        """.trimIndent()

        val indexHtml = """
            <!DOCTYPE html>
            <html>
            <head><meta charset="UTF-8"></head>
            <body>
            <script>
                window.__events = [];
                window.__useAltBranch = false;
                window.__pendingResolve = null;
                window.__fakeInstantiateStreaming = function(url, imports, opts) {
                    return new Promise(function(resolve) {
                        window.__pendingResolve = function() {
                            resolve({
                                instance: {
                                    exports: {
                                        _start: function() {
                                            window.__events.push("wasm:_start");
                                        }
                                    }
                                }
                            });
                        };
                    });
                };
                var scriptEl = document.createElement("script");
                scriptEl.id = "wasm-loader";
                scriptEl.type = "module";
                scriptEl.src = "/CounterAndThemeSwitcher-test.wasm-loader.mjs";
                scriptEl.addEventListener("load", function() {
                    window.__events.push("script:load");
                });
                scriptEl.addEventListener("error", function() {
                    window.__events.push("script:error");
                });
                document.body.appendChild(scriptEl);
            </script>
            </body>
            </html>
        """.trimIndent()

        val server = startTestModuleHttpServer(
            mapOf(
                "/index.html" to ("text/html; charset=utf-8" to indexHtml),
                "/CounterAndThemeSwitcher-test.wasm-loader.mjs" to ("application/javascript; charset=utf-8" to loaderMjs)
            )
        )
        val jsErrors = ArrayList<String>()
        val runtime = createTlaRuntime(jsErrors)
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}/index.html"
            runtime.loadUrl(baseUrl)

            // Run the dynamically scheduled <script type="module"> task up to the `await` suspension point.
            pumpTlaTicks(runtime, "typeof window.__pendingResolve === 'function'", maxRounds = 15)

            // While top-level await is still pending, neither _start() nor script "load" may have fired!
            val (_, eventsBeforeResolve) = runtime.evaluateJavaScript("JSON.stringify(window.__events)")
            expect(eventsBeforeResolve).toEqual("[]")

            // Complete instantiation asynchronously and drain microtasks.
            runtime.evaluateJavaScript("setTimeout(function() { window.__pendingResolve(); }, 5);")
            pumpTlaTicks(runtime, "window.__events.indexOf('script:load') >= 0", maxRounds = 30)

            val (_, eventsAfterResolve) = runtime.evaluateJavaScript("JSON.stringify(window.__events)")
            expect(eventsAfterResolve).toEqual("""["wasm:_start","script:load"]""")

            // Re-importing via dynamic import() must resolve with exported _start function.
            val dynPromise = runtime.pluginContext.jsGlobal.let { g ->
                val importFn = g.get("__njsDynamicImport", Scopable.OR_NULL) as BaseFunction
                importFn.call(Undefined, g.wrap("/CounterAndThemeSwitcher-test.wasm-loader.mjs")) as JSPromise.Instance
            }
            var dynExportType: String? = null
            dynPromise.then(
                object : com.nexustools.njs.runtime.AbstractFunction(runtime.pluginContext.jsGlobal) {
                    override fun call(_this: com.nexustools.njs.runtime.BaseObject, vararg params: com.nexustools.njs.runtime.BaseObject): com.nexustools.njs.runtime.BaseObject {
                        val ns = params.getOrNull(0) as? GenericObject
                        dynExportType = if (ns?.get("_start") is BaseFunction) "function" else "missing"
                        return Undefined
                    }
                },
                null
            )
            runtime.stepPeriodicTick(16f)
            expect(dynExportType).toBe("function")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
            server.stop(0)
        }
    }

    it("chains dynamicImport on pending TLA and dispatches window error + script error when TLA rejects", timeoutMs = 20_000L) {
        val dynTlaMjs = """
            const resolvedVal = await new Promise(function(resolve) {
                window.__resolveDynTla = resolve;
            });
            export const answer = resolvedVal;
        """.trimIndent()

        val rejectTlaMjs = """
            await new Promise(function(_, reject) {
                window.__rejectTla = reject;
            });
            export const unreachable = true;
        """.trimIndent()

        val indexHtml = """
            <!DOCTYPE html>
            <html>
            <body>
            <script>
                window.__dynDone = false;
                window.__dynAnswer = null;
                window.__resolveDynTla = null;
                window.__rejectTla = null;
                window.__rejectEvents = [];
                window.__winErrors = [];
                window.addEventListener("error", function(ev) {
                    window.__winErrors.push(ev && ev.message ? String(ev.message) : "err");
                });
                var badScript = document.createElement("script");
                badScript.type = "module";
                badScript.src = "/reject-tla.mjs";
                badScript.addEventListener("load", function() {
                    window.__rejectEvents.push("load");
                });
                badScript.addEventListener("error", function() {
                    window.__rejectEvents.push("error");
                });
                document.body.appendChild(badScript);
            </script>
            <script type="module">
                import("/dyn-tla.mjs").then(function(ns) {
                    window.__dynAnswer = ns.answer;
                    window.__dynDone = true;
                });
            </script>
            </body>
            </html>
        """.trimIndent()

        val server = startTestModuleHttpServer(
            mapOf(
                "/index.html" to ("text/html; charset=utf-8" to indexHtml),
                "/dyn-tla.mjs" to ("application/javascript; charset=utf-8" to dynTlaMjs),
                "/reject-tla.mjs" to ("application/javascript; charset=utf-8" to rejectTlaMjs)
            )
        )
        val jsErrors = ArrayList<String>()
        val runtime = createTlaRuntime(jsErrors)
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}/index.html"
            runtime.loadUrl(baseUrl)

            pumpTlaTicks(
                runtime,
                "typeof window.__resolveDynTla === 'function' && typeof window.__rejectTla === 'function'",
                maxRounds = 20
            )

            // Before TLA promises settle, dynamicImport and badScript handlers must still be pending.
            val (_, earlyState) = runtime.evaluateJavaScript(
                "JSON.stringify({ dynDone: window.__dynDone, rejectEvents: window.__rejectEvents })"
            )
            expect(earlyState).toEqual("""{"dynDone":false,"rejectEvents":[]}""")

            runtime.evaluateJavaScript(
                """
                setTimeout(function() {
                    window.__resolveDynTla(42);
                    window.__rejectTla(new Error("wasm instantiate boom"));
                }, 5);
                """.trimIndent()
            )
            pumpTlaTicks(runtime, "window.__dynDone === true && window.__rejectEvents.length > 0", maxRounds = 30)

            val (_, summary) = runtime.evaluateJavaScript(
                "JSON.stringify({ dynDone: window.__dynDone, dynAnswer: window.__dynAnswer, rejectEvents: window.__rejectEvents, winErrCount: window.__winErrors.length })"
            )
            expect(summary).toEqual("""{"dynDone":true,"dynAnswer":42,"rejectEvents":["error"],"winErrCount":1}""")
            expect(jsErrors.any { it.contains("wasm instantiate boom") }).toBe(true)
        } finally {
            runtime.dispose()
            server.stop(0)
        }
    }
}

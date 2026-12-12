@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.ext.webview.desktop.DesktopWebViewTestHarness
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEsModuleLoader
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Scope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

private fun createWave13Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleMsgs: MutableList<String> = ArrayList(),
    enableJavaScript: Boolean = true,
    pageScriptBudgetMs: Long = 10_000L
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = enableJavaScript,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_WORKERS to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleMsgs.add("$lvl:$msg") },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        pageScriptBudgetMs = pageScriptBudgetMs
    )
}

@JestSuite
val wave13WorkerRuntimeHostAndLoaderSuite: JestSuiteNode = jestSuite("Wave13WorkerRuntimeHostAndLoaderTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    it("covers NjsEsModuleLoader scoped importmaps, namespace/side-effect/class/default exports, window.onerror fallback, and deadline checks", timeoutMs = 20_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()
        val runtime = createWave13Runtime(jsErrors, consoleMsgs)
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/pkg/sub/helper.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = """
                            // comment
                            /* block comment */
                            import "./side.js";
                            export const [arrX, arrY = 9] = [4];
                            export function addOne(n) { return n + 1; }
                            export class Box { constructor(v) { this.v = v; } }
                            export default class { value() { return 88; } }
                        """.trimIndent().encodeToByteArray()
                    )
                    reqUrl.endsWith("/pkg/sub/side.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = """window.__w13SideRan = true;""".encodeToByteArray()
                    )
                    reqUrl.endsWith("/pkg/entry.js") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = """
                            import DefCls, * as ns from "helper-pkg";
                            var inst = new DefCls();
                            var b = new ns.Box(5);
                            export const res = [inst.value(), ns.arrX, ns.arrY, ns.addOne(2), b.v, window.__w13SideRan].join(":");
                        """.trimIndent().encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <script type="importmap">
                        {
                            "imports": { "helper-pkg": "/wrong.js" },
                            "scopes": {
                                "/pkg/": { "helper-pkg": "/pkg/sub/helper.js" }
                            }
                        }
                    </script>
                    <script nomodule>window.__w13NoModRan = true;</script>
                    <script type="module">
                        import { res } from "/pkg/entry.js";
                        window.__w13ModResult = res;
                    </script>
                    <script type="module"></script>
                </head>
                <body>mod</body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w13-mod.test/index.html")
            expect(runtime.evaluateJavaScript("window.__w13ModResult").second).toEqual("88:4:9:3:5:true")
            expect(runtime.evaluateJavaScript("String(window.__w13NoModRan)").second).toEqual("undefined")

            // Direct NjsEsModuleLoader edge cases: standalone global with window.onerror fallback, deadline expiration, empty/bare specifier errors
            val standaloneGlobal = Global(RuntimeCompiler(WebViewDiskNjsCompilationCache(enableDiskPersistence = false))).apply {
                initStandards()
                set("window", this)
            }
            val loader = NjsEsModuleLoader(
                jsGlobal = standaloneGlobal,
                windowObj = standaloneGlobal,
                moduleFetcher = { url, _ ->
                    WebResourceResult(url, 200, "OK", "application/javascript", bytes = "export const v = 1;".encodeToByteArray())
                }
            )
            loader.install()
            standaloneGlobal.compiler?.compile("var __onErrCalled = false; window.onerror = function(m, s, l, c, e) { __onErrCalled = true; return true; };", "test", false)
                ?.exec(standaloneGlobal, Scope(standaloneGlobal))
            expect(loader.dispatchWindowError("boom", "https://w13.test/a.js", 10, 2)).toBe(true)
            expect(standaloneGlobal.get("__onErrCalled").toBool()).toBe(true)

            var emptyErr = false
            try { loader.resolveModuleSpecifier("", "https://w13.test/a.js") } catch (_: Throwable) { emptyErr = true }
            expect(emptyErr).toBe(true)

            var bareErr = false
            try { loader.resolveModuleSpecifier("unmapped-bare-spec", "https://w13.test/a.js") } catch (_: Throwable) { bareErr = true }
            expect(bareErr).toBe(true)

            var budgetErr = false
            try {
                loader.executeModuleUrl("https://w13.test/budget.js", deadlineCheck = { true })
            } catch (_: NjsEsModuleLoader.ModuleLoadBudgetExpiredException) {
                budgetErr = true
            }
            expect(budgetErr).toBe(true)
            loader.clearModuleCache()
            loader.clear()
        } finally {
            runtime.dispose()
        }
    }

    it("covers NjsResourceHintsAndPerfBridge performance marks/measures, PerformanceObserver, and link.relList.supports", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave13Runtime(jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <link id="lnkPre" rel="preload stylesheet" as="style" href="/s.css">
                    <link id="lnkPref" rel="prefetch" href="/next.html">
                </head>
                <body>
                    <script>
                        performance.mark("m1", { startTime: 10, detail: { tag: "a" } });
                        performance.mark("m2", { startTime: 35 });
                        var ms1 = performance.measure("dur1", { start: "m1", end: "m2", detail: { k: 1 } });
                        var ms2 = performance.measure("dur2", { start: "m1", duration: 15 });
                        var ms3 = performance.measure("dur3", { end: "m2", duration: 5 });
                        var ms4 = performance.measure("dur4", "navigationStart", 25);

                        var badMark = false;
                        try { performance.mark(); } catch (e) { badMark = true; }
                        var badMeasure = false;
                        try { performance.measure(); } catch (e) { badMeasure = true; }
                        var missingMark = false;
                        try { performance.measure("x", "no_such_mark", "m2"); } catch (e) { missingMark = true; }

                        var obsNoNew = false;
                        try { PerformanceObserver(function(){}); } catch (e) { obsNoNew = true; }
                        var obsNoCb = false;
                        try { new PerformanceObserver(123); } catch (e) { obsNoCb = true; }
                        var obsBadOpts = false;
                        try { new PerformanceObserver(function(){}).observe({}); } catch (e) { obsBadOpts = true; }

                        window.__obsBatch = "";
                        var obs = new PerformanceObserver(function(list) {
                            var all = list.getEntries();
                            var byT = list.getEntriesByType("mark");
                            var byN = list.getEntriesByName("m1", "mark");
                            window.__obsBatch = [all.length, byT.length, byN.length].join(":");
                        });
                        obs.observe({ type: "mark", buffered: true });

                        var obs2 = new PerformanceObserver(function() {});
                        obs2.observe({ entryTypes: ["measure"] });
                        performance.measure("afterObs", "m1", "m2");
                        var taken = obs2.takeRecords();
                        obs2.disconnect();

                        var lnk = document.getElementById("lnkPre");
                        var relSupOk = lnk.relList.supports("preload");
                        var relSupBad = lnk.relList.supports("not-a-rel");
                        var relHasPre = lnk.relList.contains("preload");
                        var relLen = lnk.relList.length;
                        lnk.relList.add("preconnect");
                        var relAfter = lnk.relList.contains("preconnect");

                        var cntAllBefore = performance.getEntries().length;
                        var cntMeasuresByName = performance.getEntriesByName("dur1", "measure").length;
                        performance.clearMarks("m1");
                        performance.clearMeasures("dur1");
                        performance.clearResourceTimings();
                        var perfJson = performance.toJSON();

                        window.__w13Perf = [
                            ms1.duration, ms2.duration, ms3.duration, ms4.duration,
                            badMark, badMeasure, missingMark, obsNoNew, obsNoCb, obsBadOpts,
                            taken.length, relSupOk, relSupBad, relHasPre, relLen, relAfter,
                            cntAllBefore >= 6, cntMeasuresByName, typeof perfJson.timeOrigin
                        ].join("|");
                    </script>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://w13-perf.test/index.html")
            runtime.stepPeriodicTick(16f)

            expect(runtime.evaluateJavaScript("window.__w13Perf").second)
                .toEqual("25|15|5|25|true|true|true|true|true|true|1|true|false|true|2|true|true|1|number")
            expect(runtime.evaluateJavaScript("window.__obsBatch").second).toEqual("2:2:1")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebViewWorkerRuntime pointer/wheel/key/focus input, serialization edges, guest comm, loadUrl errors, and 304 cache", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val consoleMsgs = ArrayList<String>()
        val runtime = createWave13Runtime(jsErrors, consoleMsgs)
        try {
            var mode = "200"
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when (mode) {
                    "throw" -> throw RuntimeException("fetchFailed13")
                    "304" -> WebResourceResult(
                        url = reqUrl,
                        status = 304,
                        statusText = "Not Modified",
                        mimeType = "text/html",
                        bytes = "<html><head><title>Cached304</title></head><body><p>304</p></body></html>".encodeToByteArray()
                    )
                    else -> WebResourceResult(reqUrl, 200, "OK", "text/html", bytes = "<html><head><title>Cached200</title></head><body>ok</body></html>".encodeToByteArray())
                }
            }

            runtime.loadUrl("https://w13-rt.test/page.html")
            expect(runtime.engine.document.title).toEqual("Cached200")
            mode = "304"
            runtime.loadUrl("https://w13-rt.test/cached304.html")
            expect(runtime.engine.document.title).toEqual("Page Load Error")
            mode = "throw"
            runtime.loadUrl("https://w13-rt.test/fail.html")
            expect(consoleMsgs.any { it.contains("fetchFailed13") }).toBe(true)
            expect(runtime.engine.document.title).toEqual("Page Load Error")

            val html = """
                <!DOCTYPE html>
                <html>
                <body style="margin:0;padding:0;">
                    <input id="txt" type="text" value="ab" style="position:absolute;left:10px;top:10px;width:120px;height:30px;">
                    <input id="chk" type="checkbox" style="position:absolute;left:10px;top:50px;width:24px;height:24px;">
                    <textarea id="ta" style="position:absolute;left:10px;top:90px;width:120px;height:40px;">x</textarea>
                    <input id="ro" type="text" readonly value="keep" style="position:absolute;left:10px;top:140px;width:80px;height:20px;">
                    <div id="scroller" style="position:absolute;left:150px;top:10px;width:100px;height:60px;overflow:auto;">
                        <div style="width:300px;height:300px;">Tall</div>
                    </div>
                    <script>
                        window.__w13Events = [];
                        document.getElementById("scroller").addEventListener("scroll", function() { window.__w13Events.push("scroll"); });
                        window.addEventListener("message", function(e) { window.__w13Events.push("msg:" + e.data); });
                        genericUi.registerCommunicationFunction("__guestEcho", function(p) { return "echo:" + p; });
                    </script>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, null)
            expect(runtime.engine.document.url).toEqual("about:blank")

            // Pointer move, down, up on checkbox and text input, context menu (button 2), cancel
            runtime.handlePointerEvent("move", 15f, 55f, 0)
            runtime.handlePointerEvent("down", 15f, 55f, 0)
            runtime.handlePointerEvent("up", 15f, 55f, 0)
            runtime.handlePointerEvent("up", 15f, 55f, 2)
            runtime.handlePointerEvent("down", 20f, 20f, 0)
            runtime.handlePointerEvent("up", 20f, 20f, 0)
            runtime.handleKeyEvent("down", "c", "KeyC", 67, false, false, false, false, "c")
            runtime.handleKeyEvent("down", "Backspace", "Backspace", 8, false, false, false, false, "")

            // Focus textarea & readonly input
            runtime.evaluateJavaScript("document.getElementById('ta').focus();")
            runtime.handleKeyEvent("down", "Enter", "Enter", 13, false, false, false, false, "")
            runtime.evaluateJavaScript("document.getElementById('ro').focus();")
            runtime.handleKeyEvent("down", "z", "KeyZ", 90, false, false, false, false, "z")
            expect(runtime.evaluateJavaScript("document.getElementById('ro').value").second).toEqual("keep")
            expect(runtime.evaluateJavaScript("document.getElementById('chk').checked").second).toEqual("true")

            // Wheel scroll on scrollable container + resizeViewport + setPrefersDarkColorScheme + focus
            runtime.handleWheelEvent(180f, 30f, 15f, 40f)
            runtime.handleFocusEvent(false)
            runtime.handleFocusEvent(true)
            runtime.resizeViewport(700, 500)
            runtime.setPrefersDarkColorScheme(true)
            runtime.handlePointerEvent("cancel", 0f, 0f, 0)

            // Guest comm + host message + serialize edges
            val (found, echoOut) = runtime.callGuestCommunicationFunction("__guestEcho", "hi13")
            expect(found).toBe(true)
            expect(echoOut).toEqual("echo:hi13")
            runtime.deliverHostMessage("host13")
            expect(runtime.evaluateJavaScript("window.__w13Events.join(',')").second?.contains("msg:host13") == true).toBe(true)

            expect(runtime.evaluateJavaScript("NaN").second).toEqual("NaN")
            expect(runtime.evaluateJavaScript("Infinity").second).toEqual("Infinity")
            expect(runtime.evaluateJavaScript("-Infinity").second).toEqual("-Infinity")
            expect(runtime.evaluateJavaScript("1.5").second).toEqual("1.5")
            expect(runtime.evaluateJavaScript("null").second).toEqual("null")
            expect(runtime.evaluateJavaScript("var cyc = {}; cyc.self = cyc; cyc").first).toBe(true)

            runtime.reload()
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("covers WebViewWorkerHostSession async nav, color scheme, devtools, comm functions, crash recovery, and smart disposal", timeoutMs = 35_000L) {
        DesktopWebViewTestHarness.installProvider()
        val serverRunning = AtomicBoolean(true)
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val serverThread = Thread {
            while (serverRunning.get()) {
                val sock = try { server.accept() } catch (_: SocketException) { break } catch (_: Throwable) { break }
                try {
                    val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                    val reqLine = reader.readLine() ?: continue
                    while (true) {
                        val l = reader.readLine() ?: break
                        if (l.isEmpty()) break
                    }
                    val path = reqLine.split(' ').getOrNull(1).orEmpty()
                    val body = if (path.contains("two")) {
                        "<!DOCTYPE html><html><head><title>PageTwo</title><link rel='icon' href='/fav2.ico'></head><body>Two</body></html>"
                    } else {
                        "<!DOCTYPE html><html><head><title>PageOne</title><link rel='icon' href='/fav1.ico'></head><body>One</body></html>"
                    }.encodeToByteArray()
                    val out = sock.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(body)
                    out.flush()
                } catch (_: Throwable) {
                } finally {
                    try { sock.close() } catch (_: Throwable) {}
                }
            }
        }.apply { isDaemon = true; start() }

        WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
        WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
        WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> block() }

        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 400,
            initialHeight = 300
        )
        try {
            val titles = CopyOnWriteArrayList<String>()
            val favicons = CopyOnWriteArrayList<String?>()
            val webMsgs = CopyOnWriteArrayList<String>()
            val consoles = CopyOnWriteArrayList<WebViewConsoleMessage>()
            val jsErrs = CopyOnWriteArrayList<String>()
            val navStates = CopyOnWriteArrayList<Pair<Boolean, Boolean>>()
            val finishedUrls = CopyOnWriteArrayList<String>()
            val restarted = CopyOnWriteArrayList<Pair<Long, Int>>()

            session.onTitleChanged = { titles.add(it) }
            session.onFaviconChanged = { favicons.add(it) }
            session.onWebMessageReceived = { webMsgs.add(it) }
            session.onConsoleMessage = { consoles.add(it) }
            session.onJavaScriptError = { jsErrs.add(it) }
            session.onNavStateChanged = { b, f -> navStates.add(b to f) }
            session.onPageFinished = { finishedUrls.add(it) }
            session.onWorkerRestarted = { pid, cnt -> restarted.add(pid to cnt) }

            session.ensureStartedAsync()
            for (i in 0 until 80) {
                if (session.isWorkerAlive) break
                runBlocking { delay(50L) }
            }
            expect(session.isWorkerAlive).toBe(true)
            expect(session.pingWorker()).toBe(true)

            // Sync + async URL navigation, back/forward, reload
            session.loadUrl("http://127.0.0.1:$port/one")
            session.loadUrlAsync("http://127.0.0.1:$port/two")
            for (i in 0 until 80) {
                if (finishedUrls.any { it.endsWith("/two") }) break
                runBlocking { delay(25L) }
            }
            expect(finishedUrls.any { it.endsWith("/two") }).toBe(true)

            session.goBackAsync()
            for (i in 0 until 60) {
                if (session.getCurrentUrl()?.endsWith("/one") == true) break
                runBlocking { delay(25L) }
            }
            session.goForwardAsync()
            for (i in 0 until 60) {
                if (session.getCurrentUrl()?.endsWith("/two") == true) break
                runBlocking { delay(25L) }
            }
            session.reloadAsync()
            runBlocking { delay(100L) }

            // Bridge communication function + smart resize/colorScheme/focus/tick + console/webMessage/jsError
            session.registerCommunicationFunction("hostPing") { arg -> "pong:$arg" }
            var evalRes: String? = null
            session.evaluateJavascript(
                """
                console.log("w13log");
                document.title = "DynTitle13";
                if (window.GenericUIBridge && window.GenericUIBridge.postMessage) {
                    window.GenericUIBridge.postMessage("w13msg");
                }
                setTimeout(function() { throw new Error("asyncErr13"); }, 0);
                "evalOk13";
                """.trimIndent()
            ) { evalRes = it }
            expect(evalRes).toEqual("evalOk13")

            session.resizeSmart(480, 360)
            session.setColorSchemeSmart(true)
            session.dispatchFocusEventSmart(true)
            session.tickAnimation(16f)
            session.setDevToolsAttached(true)
            val domJson = runBlocking { session.sendDevToolsCommand("DOM.getDocument") }
            expect(domJson.contains("nodeId")).toBe(true)
            session.setDevToolsAttached(false)
            session.unregisterCommunicationFunction("hostPing")

            // Crash recovery
            val oldPid = session.terminateWorkerProcessForCrashRecovery()
            expect(oldPid != null).toBe(true)
            expect(session.waitForRestartRecovery(1, timeoutMs = 15_000)).toBe(true)
            expect(restarted.isNotEmpty()).toBe(true)
            session.stopLoadingSmart()

            session.disposeSmart()
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            session.dispose()
            serverRunning.set(false)
            try { server.close() } catch (_: Throwable) {}
            try { serverThread.join(2_000L) } catch (_: Throwable) {}
        }
    }
}

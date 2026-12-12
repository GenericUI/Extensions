package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEsModuleLoader
import com.nexustools.genericui.ext.webview.desktop.njs.NjsFontLoaderBridge
import com.nexustools.genericui.ext.webview.desktop.njs.NjsResourceHintsAndPerfBridge
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave3Runtime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_CANVAS2D to true),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val wave3FontsPerfModulesSuite: JestSuiteNode = jestSuite("Wave3FontsPerfModulesTest") {

    it("supports W3C FontFace binary & URL loading, FontFaceSet APIs, format detection, and CSS @font-face registration", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave3Runtime(jsErrors)
        try {
            runtime.loadHtml("<!DOCTYPE html><html><head></head><body><div>Fonts</div></body></html>", "https://fonts.test/")
            val ctx = runtime.pluginContext
            val registered = ArrayList<NjsFontLoaderBridge.LoadedFontRecord>()
            val ttfBytes = byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x0A, 0x00, 0x80.toByte())
            val woff2Bytes = byteArrayOf(0x77, 0x4F, 0x46, 0x32, 0x00, 0x01, 0x00, 0x00)

            val fontBridge = NjsFontLoaderBridge(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                windowObj = ctx.windowObj,
                resourceFetcher = { url, _ ->
                    when {
                        url.endsWith("Inter.woff2") -> WebResourceResult(url, 200, "OK", "font/woff2", bytes = woff2Bytes)
                        else -> WebResourceResult(url, 404, "Not Found", "text/plain")
                    }
                },
                onFontRegistered = { rec -> registered.add(rec) }
            )
            fontBridge.install()

            expect(fontBridge.detectFontFormat(ttfBytes)).toEqual(NjsFontLoaderBridge.FontFormat.TTF)
            expect(fontBridge.detectFontFormat(woff2Bytes)).toEqual(NjsFontLoaderBridge.FontFormat.WOFF2)

            val cssCount = fontBridge.registerCssFontFaceRules(
                """
                @font-face {
                    font-family: "CssCustom";
                    src: url("assets/Inter.woff2") format("woff2");
                    font-weight: 600;
                    font-style: italic;
                }
                """.trimIndent(),
                "https://fonts.test/"
            )
            expect(cssCount).toEqual(1)

            val evalRes = runtime.evaluateJavaScript(
                """
                (function() {
                    window.__fontOut = { done: false };
                    var rawTtf = new Uint8Array([0x00, 0x01, 0x00, 0x00, 0x11, 0x22]);
                    var binFace = new FontFace("BinarySans", rawTtf, { weight: "700", style: "normal" });
                    var urlFace = new FontFace("UrlInter", "url('https://fonts.test/assets/Inter.woff2')", { weight: "400" });
                    var badFace = new FontFace("MissingFont", "url('https://fonts.test/missing.woff2')");

                    var preStatus = urlFace.status;
                    document.fonts.add(binFace);
                    document.fonts.add(urlFace);
                    var hasBin = document.fonts.has(binFace);
                    var sizeBefore = document.fonts.size;

                    var visitedFamilies = [];
                    document.fonts.forEach(function(f) { visitedFamilies.push(f.family); });
                    var entriesArr = [...document.fonts.entries()];

                    urlFace.load().then(function(loadedFace) {
                        return document.fonts.ready.then(function() {
                            return badFace.load().then(function() {
                                window.__fontOut.badRejected = false;
                            }, function() {
                                window.__fontOut.badRejected = true;
                            }).then(function() {
                                window.__fontOut.done = true;
                                window.__fontOut.preStatus = preStatus;
                                window.__fontOut.binStatus = binFace.status;
                                window.__fontOut.urlStatus = loadedFace.status;
                                window.__fontOut.badStatus = badFace.status;
                                window.__fontOut.hasBin = hasBin;
                                window.__fontOut.sizeBefore = sizeBefore;
                                window.__fontOut.checkBin = document.fonts.check("16px BinarySans");
                                window.__fontOut.checkUrl = document.fonts.check("14px UrlInter");
                                window.__fontOut.checkMissing = document.fonts.check("14px UnknownFont");
                                window.__fontOut.visitedCount = visitedFamilies.length;
                                window.__fontOut.entriesLen = entriesArr.length;
                            });
                        });
                    });
                    return "started";
                })();
                """.trimIndent()
            )
            expect(evalRes.first).toBe(true)
            for (i in 0 until 10) {
                runtime.stepPeriodicTick(16f)
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__fontOut.done").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__fontOut.preStatus").second).toBe("unloaded")
            expect(runtime.evaluateJavaScript("window.__fontOut.binStatus").second).toBe("loaded")
            expect(runtime.evaluateJavaScript("window.__fontOut.urlStatus").second).toBe("loaded")
            expect(runtime.evaluateJavaScript("window.__fontOut.badStatus").second).toBe("error")
            expect(runtime.evaluateJavaScript("window.__fontOut.badRejected").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__fontOut.hasBin").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__fontOut.checkBin").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__fontOut.checkUrl").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__fontOut.checkMissing").second).toBe("false")
            expect(runtime.evaluateJavaScript("window.__fontOut.visitedCount >= 3 && window.__fontOut.entriesLen >= 3").second).toBe("true")
            expect(registered.any { it.family == "binarysans" && it.format == NjsFontLoaderBridge.FontFormat.TTF }).toBe(true)
            expect(registered.any { it.family == "urlinter" && it.format == NjsFontLoaderBridge.FontFormat.WOFF2 }).toBe(true)
        } finally {
            runtime.dispose()
        }
    }

    it("supports link resource hints, relList.supports, monotonic performance timing, marks/measures, and PerformanceObserver", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave3Runtime(jsErrors)
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <link id="l1" rel="preload" href="/app.js" as="script" crossorigin="anonymous">
                  <link id="l2" rel="prefetch" href="/next.html">
                  <link id="l3" rel="preconnect" href="https://cdn.example.com">
                  <link id="l4" rel="dns-prefetch" href="https://api.example.com">
                  <link id="l5" rel="modulepreload" href="/mod.mjs">
                  <link id="l6" rel="canonical" href="https://perf.test/canon">
                </head>
                <body></body>
                </html>
                """.trimIndent(),
                "https://perf.test/page"
            )
            val ctx = runtime.pluginContext
            val dispatchedHints = ArrayList<String>()
            val perfBridge = NjsResourceHintsAndPerfBridge(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                windowObj = ctx.windowObj,
                onResourceHint = { rel, href, asType, crossorigin ->
                    dispatchedHints.add("$rel|$href|${asType.orEmpty()}|${crossorigin.orEmpty()}")
                }
            )
            perfBridge.install()

            val hints = perfBridge.scanDocumentResourceHints(ctx.engine.document)
            expect(hints.size).toEqual(6)
            expect(dispatchedHints.contains("preload|https://perf.test/app.js|script|anonymous")).toBe(true)
            expect(dispatchedHints.contains("modulepreload|https://perf.test/mod.mjs||")).toBe(true)
            expect(dispatchedHints.contains("canonical|https://perf.test/canon||")).toBe(true)

            val l1Js = ctx.registry.wrapNode(ctx.engine.document.getElementById("l1")!!)
            perfBridge.attachRelListSupports(l1Js, ctx.engine.document.getElementById("l1"))

            perfBridge.recordNavigationTiming(
                url = "https://perf.test/page",
                startMs = 0.0,
                responseStartMs = 4.0,
                responseEndMs = 8.0,
                domInteractiveMs = 12.0,
                domContentLoadedStartMs = 13.0,
                domContentLoadedEndMs = 15.0,
                domCompleteMs = 20.0,
                loadEventStartMs = 21.0,
                loadEventEndMs = 22.0,
                transferSize = 2048L
            )
            perfBridge.recordResourceTiming(
                name = "https://perf.test/app.js",
                initiatorType = "script",
                startMs = 5.0,
                endMs = 14.5,
                transferSize = 512L
            )

            val evalRes = runtime.evaluateJavaScript(
                """
                (function() {
                    var link = document.getElementById("l1");
                    var supportsAll =
                        link.relList.supports("preload") &&
                        link.relList.supports("prefetch") &&
                        link.relList.supports("preconnect") &&
                        link.relList.supports("dns-prefetch") &&
                        link.relList.supports("modulepreload") &&
                        link.relList.supports("canonical") &&
                        !link.relList.supports("nonexistent-hint");

                    var t1 = performance.now();
                    performance.mark("phase-start", { startTime: 10, detail: { step: 1 } });
                    performance.mark("phase-end", { startTime: 25 });
                    var m = performance.measure("phase-total", "phase-start", "phase-end");
                    var t2 = performance.now();

                    window.__obsEntries = [];
                    var obs = new PerformanceObserver(function(list) {
                        var arr = list.getEntries();
                        for (var i = 0; i < arr.length; i++) {
                            window.__obsEntries.push(arr[i].entryType + ":" + arr[i].name);
                        }
                    });
                    obs.observe({ type: "mark", buffered: true });

                    window.__liveEntries = [];
                    var liveObs = new PerformanceObserver(function(list) {
                        var arr = list.getEntries();
                        for (var i = 0; i < arr.length; i++) {
                            window.__liveEntries.push(arr[i].name);
                        }
                    });
                    liveObs.observe({ entryTypes: ["mark", "measure"] });
                    performance.mark("after-observe");
                    var taken = liveObs.takeRecords();

                    var navEntries = performance.getEntriesByType("navigation");
                    var resEntries = performance.getEntriesByType("resource");
                    var measEntries = performance.getEntriesByType("measure");
                    var namedRes = performance.getEntriesByName("https://perf.test/app.js", "resource");

                    return [
                        supportsAll,
                        performance.timeOrigin > 0,
                        t2 >= t1 && t1 >= 0,
                        m.duration,
                        navEntries.length,
                        navEntries[0].domComplete,
                        resEntries.length,
                        resEntries[0].initiatorType,
                        resEntries[0].transferSize,
                        measEntries.length,
                        namedRes.length,
                        taken.length
                    ].join("|");
                })();
                """.trimIndent()
            )
            expect(evalRes.first).toBe(true)
            expect(evalRes.second).toBe("true|true|true|15|1|20|1|script|512|1|1|1")

            for (i in 0 until 4) {
                runtime.stepPeriodicTick(16f)
            }
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__obsEntries.join(',')").second).toBe("mark:phase-start,mark:phase-end,mark:after-observe")
            expect(runtime.evaluateJavaScript("performance.clearMeasures('phase-total'); performance.getEntriesByType('measure').length").second).toBe("0")
        } finally {
            runtime.dispose()
        }
    }

    it("supports importmap bare specifier resolution, ES module graphs, live bindings, dynamic import(), nomodule skipping, and window.onerror", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave3Runtime(jsErrors)
        try {
            val moduleFiles = mapOf(
                "https://mod.test/libs/math-v2.mjs" to """
                    export const PI = 3;
                    export let counter = 10;
                    export function add(a, b) {
                        counter++;
                        return a + b;
                    }
                    export default function multiply(a, b) {
                        return a * b;
                    }
                """.trimIndent(),
                "https://mod.test/reexport.mjs" to """
                    export { add as sum, PI } from "bare-math";
                    export * from "./extra.mjs";
                """.trimIndent(),
                "https://mod.test/extra.mjs" to """
                    export const EXTRA_TAG = "ext-ok";
                    export default "should-not-reexport-default";
                """.trimIndent(),
                "https://mod.test/dynamic-target.mjs" to """
                    export const loadedUrl = import.meta.url;
                    export function greet(name) { return "hi " + name; }
                """.trimIndent(),
                "https://mod.test/scoped/helper.mjs" to """
                    import { version } from "pkg-ver";
                    export const scopedResult = version;
                """.trimIndent(),
                "https://mod.test/libs/ver-v1.mjs" to """
                    export const version = "v1";
                """.trimIndent(),
                "https://mod.test/libs/ver-v2.mjs" to """
                    export const version = "v2-scoped";
                """.trimIndent()
            )

            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                val text = moduleFiles[reqUrl]
                if (text != null) {
                    WebResourceResult(reqUrl, 200, "OK", "application/javascript", bytes = text.encodeToByteArray())
                } else {
                    WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <script>window.__modLoadErrs = []; window.onerror = function(m, s) { window.__modLoadErrs.push(String(m) + '@' + String(s)); };</script>
                  <script type="importmap">
                  {
                    "imports": {
                      "bare-math": "/libs/math-v2.mjs",
                      "pkg-ver": "/libs/ver-v1.mjs"
                    },
                    "scopes": {
                      "/scoped/": {
                        "pkg-ver": "/libs/ver-v2.mjs"
                      }
                    }
                  }
                  </script>
                  <script nomodule id="legacy-skip">window.__nomoduleRan = true;</script>
                  <script type="module" id="entry-mod">
                    import mult, { add } from "bare-math";
                    import * as mathNs from "bare-math";
                    import * as reexp from "./reexport.mjs";
                    import { scopedResult } from "./scoped/helper.mjs";

                    const beforeCount = mathNs.counter;
                    const sumVal = reexp.sum(4, 5);
                    window.__modOut = {
                        multVal: mult(6, 7),
                        sumVal: sumVal,
                        piVal: reexp.PI,
                        extraTag: reexp.EXTRA_TAG,
                        hasDefaultReexport: "default" in reexp,
                        beforeCount: beforeCount,
                        liveCounter: mathNs.counter,
                        scopedResult: scopedResult,
                        metaUrl: import.meta.url,
                        strictThisUndefined: (function() { return this === undefined; })()
                    };
                    import("./dynamic-target.mjs").then(function(ns) {
                        window.__dynOut = ns.greet("NJS") + "@" + ns.loadedUrl;
                    });
                  </script>
                </head>
                <body></body>
                </html>
                """.trimIndent(),
                "https://mod.test/index.html"
            )

            val ctx = runtime.pluginContext
            val moduleLoader = NjsEsModuleLoader(
                jsGlobal = ctx.jsGlobal,
                engine = ctx.engine,
                scheduler = ctx.scheduler,
                events = ctx.events,
                windowObj = ctx.windowObj,
                moduleFetcher = { url, _ ->
                    val text = moduleFiles[url]
                    if (text != null) {
                        WebResourceResult(url, 200, "OK", "application/javascript", bytes = text.encodeToByteArray())
                    } else {
                        WebResourceResult(url, 404, "Not Found", "text/plain")
                    }
                }
            )
            moduleLoader.install()

            val skipEl = ctx.engine.document.getElementById("legacy-skip")!!
            expect(moduleLoader.shouldSkipClassicScriptForNoModule(skipEl)).toBe(true)
            expect(runtime.evaluateJavaScript("typeof window.__nomoduleRan").second).toBe("undefined")

            for (i in 0 until 6) {
                runtime.stepPeriodicTick(16f)
            }

            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__modLoadErrs.join(' | ')").second).toBe("")
            expect(runtime.evaluateJavaScript("window.__modOut.multVal").second).toBe("42")
            expect(runtime.evaluateJavaScript("window.__modOut.sumVal").second).toBe("9")
            expect(runtime.evaluateJavaScript("window.__modOut.piVal").second).toBe("3")
            expect(runtime.evaluateJavaScript("window.__modOut.extraTag").second).toBe("ext-ok")
            expect(runtime.evaluateJavaScript("window.__modOut.hasDefaultReexport").second).toBe("false")
            expect(runtime.evaluateJavaScript("window.__modOut.beforeCount").second).toBe("10")
            expect(runtime.evaluateJavaScript("window.__modOut.liveCounter").second).toBe("11")
            expect(runtime.evaluateJavaScript("window.__modOut.scopedResult").second).toBe("v2-scoped")
            expect(runtime.evaluateJavaScript("window.__modOut.metaUrl.indexOf('https://mod.test/index.html') === 0").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__modOut.strictThisUndefined").second).toBe("true")
            expect(runtime.evaluateJavaScript("window.__dynOut").second).toBe("hi NJS@https://mod.test/dynamic-target.mjs")

            // Verify caching: second import returns exact same module namespace object
            moduleLoader.registerImportMap("""{"imports":{"bare-math":"/libs/math-v2.mjs"}}""", "https://mod.test/index.html")
            val ns1 = moduleLoader.executeModuleUrl("https://mod.test/libs/math-v2.mjs", "https://mod.test/index.html")
            val ns2 = moduleLoader.executeModuleUrl("bare-math", "https://mod.test/index.html")
            expect(ns1 === ns2).toBe(true)

            // Verify window.onerror & ErrorEvent dispatch
            runtime.evaluateJavaScript(
                """
                window.__errLog = [];
                window.onerror = function(msg, src, line, col, err) {
                    window.__errLog.push(msg + "|" + src + "|" + line + "|" + col + "|" + (err && err.message));
                    return true;
                };
                window.addEventListener("error", function(ev) {
                    window.__errEvent = ev.message + "|" + ev.filename + "|" + ev.lineno + "|" + ev.colno;
                });
                """.trimIndent()
            )
            val errObj = ctx.jsGlobal.Error.construct(ctx.jsGlobal.wrap("boom"))
            val handled = moduleLoader.dispatchWindowError("Uncaught boom", "https://mod.test/bad.mjs", 12, 4, errObj)
            expect(handled).toBe(true)
            expect(runtime.evaluateJavaScript("window.__errLog.length + ':' + window.__errLog[0]").second)
                .toBe("1:Uncaught boom|https://mod.test/bad.mjs|12|4|boom")
            expect(runtime.evaluateJavaScript("window.__errEvent").second)
                .toBe("Uncaught boom|https://mod.test/bad.mjs|12|4")
        } finally {
            runtime.dispose()
        }
    }
}

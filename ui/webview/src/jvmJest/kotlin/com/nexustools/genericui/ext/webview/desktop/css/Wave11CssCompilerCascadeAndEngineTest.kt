package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave11CssRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    prefersDark: Boolean = false
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_SVG to true
        ),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        initialPrefersDark = prefersDark
    )
}

@JestSuite
val wave11CssCompilerCascadeAndEngineSuite: JestSuiteNode = jestSuite("Wave11CssCompilerCascadeAndEngineTest") {

    it("covers WebCssStylesheetCompiler escaped selectors/strings, nesting suffixes, pseudos, object-fit/align-self variants, and gradient stops", timeoutMs = 15_000L) {
        val css = """
            .btn {
                align-self: baseline;
                object-fit: fill;
                &-primary { color: rgb(255, 0, 0); }
                &-ghost { object-fit: none; }
            }
            .item\:escaped {
                content: "a\"b\\c";
                background-image: linear-gradient(to right, #112233 0, #445566 2rem, #778899 4em);
            }
            input:focus-visible, input:checked, input:indeterminate, input:in-range, input:out-of-range {
                opacity: 0.9;
            }
            @keyframes moveBox {
                from { display: block; position: relative; opacity: 0; width: 10px; height: 20px; }
                to { display: flex; position: absolute; opacity: 1; width: 110px; height: 120px; }
            }
        """.trimIndent()

        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            cssText = css,
            baseUrl = "https://w11-css.test/styles.css"
        )
        expect(compiled.rules.isNotEmpty()).toBe(true)
        expect(compiled.keyframes.size).toBe(1)

        // Escaped backslash in CSS string + direct trailing backslash escape fallback in decodeCssStringEscapes
        val trailingEscCss = """.trail { content: "abc\\"; }"""
        val compiledTrail = WebCssStylesheetCompiler.compileStyleSheet(
            cssText = trailingEscCss,
            baseUrl = "https://w11-css.test/trail.css"
        )
        expect(compiledTrail.rules.isNotEmpty()).toBe(true)
        expect(WebCssStylesheetCompiler.decodeCssStringEscapes("abc\\")).toEqual("abc\uFFFD")
    }

    it("covers WebCssCascadeResolver @import with ETag/Last-Modified, Shadow DOM :host scoping, @layer !important ties, inherit extra props, and keyframe sampling", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11CssRuntime(jsErrors, prefersDark = false)
        try {
            val tinyPngBase64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            val tinyPngBytes = java.util.Base64.getDecoder().decode(tinyPngBase64)

            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when {
                    reqUrl.endsWith("/imported.css") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/css",
                        headers = mapOf("etag" to "\"v1\"", "last-modified" to "Wed, 21 Oct 2015 07:28:00 GMT"),
                        bytes = ".from-import { color: rgb(12, 34, 56); }".encodeToByteArray()
                    )
                    reqUrl.endsWith("/missing.css") -> WebResourceResult(reqUrl, 404, "Not Found", "text/css")
                    reqUrl.endsWith("/pic-light.png") || reqUrl.endsWith("/pic-dark.png") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "image/png",
                        bytes = tinyPngBytes
                    )
                    reqUrl.endsWith("/bad-mask.bin") -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/octet-stream",
                        bytes = byteArrayOf(1, 2, 3, 4, 5)
                    )
                    reqUrl.endsWith("/throw-img.png") -> throw IllegalStateException("simulated fetch error")
                    else -> WebResourceResult(reqUrl, 404, "Not Found", "text/plain")
                }
            }

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                    <style>
                        @import url("/imported.css");
                        @import url("/missing.css");
                        @layer baseLayer {
                            .tie { color: rgb(10, 10, 10) !important; }
                            .tie.specific { color: rgb(20, 20, 20) !important; }
                        }
                        #parentBox {
                            width: 300px;
                            --extra-token: 42;
                            letter-spacing: 3px;
                        }
                        #childPct {
                            width: 50%;
                            letter-spacing: inherit;
                            --extra-token: inherit;
                        }
                        #attrPseudo::before {
                            content: attr(data-label);
                        }
                        #preLine {
                            white-space: pre;
                            width: 400px;
                        }
                        #maskBox {
                            width: 40px;
                            height: 40px;
                            mask-image: url("/bad-mask.bin");
                        }
                        @keyframes layoutAnim {
                            0% { display: block; position: relative; opacity: 0; width: 20px; height: 40px; }
                            100% { display: flex; position: absolute; opacity: 1; width: 120px; height: 140px; }
                        }
                        .animTarget {
                            width: 20px;
                            height: 20px;
                            opacity: 0.2;
                            transition: opacity 40ms linear;
                            animation: layoutAnim 80ms linear forwards;
                        }
                    </style>
                </head>
                <body>
                    <div id="impEl" class="from-import">imported</div>
                    <div id="tieEl" class="tie specific">tie</div>
                    <div id="parentBox"><div id="childPct">pct</div></div>
                    <div id="attrPseudo" data-label="ATTR_VAL">pseudo</div>
                    <div id="preLine">short line
second line</div>
                    <div id="maskBox">mask</div>
                    <div id="shadowHost" class="active"></div>
                    <div id="animVictim" class="animTarget">anim</div>
                    <div id="transVictim" style="width:30px;height:30px;opacity:1;transition:opacity 40ms linear;">tr</div>
                    <picture>
                        <source srcset="/pic-dark.png" media="(prefers-color-scheme: dark)">
                        <img id="picImg" src="/pic-light.png" width="16" height="16" />
                    </picture>
                    <img id="throwImg" src="/throw-img.png" width="10" height="10" />
                </body>
                </html>
                """.trimIndent(),
                "https://w11-css.test/index.html"
            )

            // Attach shadow DOM with :host, :host(.active), and inner selector rules
            runtime.evaluateJavaScript(
                """
                (function() {
                    var host = document.getElementById("shadowHost");
                    var sr = host.attachShadow({ mode: "open" });
                    sr.innerHTML = "<style>:host { opacity: 0.8; } :host(.active) > span { color: rgb(5, 6, 7); } .inner { opacity: 0.6; }</style><span class='inner'>hi</span>";
                })();
                """.trimIndent()
            )
            runtime.stepPeriodicTick(20f)
            runtime.renderDirtyTiles()

            // Toggle dark mode -> triggers WebAlienDocumentEngine picture reload cache eviction (lines 162-164)
            runtime.setPrefersDarkColorScheme(true)
            runtime.renderDirtyTiles()

            // Keyframe sampling for display/position/width/height (lines 2570-2576)
            val sampled = runtime.engine.cssResolver.sampleKeyframeDeclarations("layoutAnim", 0.5f)
            expect(sampled["opacity"]).toEqual("0.5")
            expect(sampled["width"]).toEqual("70px")
            expect(sampled["height"]).toEqual("90px")

            val jsCheck = runtime.evaluateJavaScript(
                """
                (function() {
                    var imp = window.getComputedStyle(document.getElementById("impEl")).getPropertyValue("color");
                    var tie = window.getComputedStyle(document.getElementById("tieEl")).getPropertyValue("color");
                    var childCs = window.getComputedStyle(document.getElementById("childPct"));
                    var beforeContent = window.getComputedStyle(document.getElementById("attrPseudo"), "::before").getPropertyValue("content");

                    // CSSOM Geometry & Web Animations constructors: DOMRectReadOnly, KeyframeEffect, Animation, matchMedia legacy listeners, offsetLeft/offsetTop
                    var rr = new DOMRectReadOnly(5, 10, 15, 25);
                    var host = document.getElementById("shadowHost");
                    var kf = new KeyframeEffect(host, [{ opacity: 0 }, { opacity: 1 }], 100);
                    var kfTiming = kf.getTiming();
                    var kfFrames = kf.getKeyframes();
                    kf.setKeyframes([]);
                    var anim = new Animation(kf, document.timeline);
                    var cancelCount = 0;
                    var finishCount = 0;
                    anim.addEventListener("cancel", function() { cancelCount++; });
                    anim.addEventListener("finish", function() { finishCount++; });
                    anim.pause();
                    anim.play();
                    anim.reverse();
                    anim.updatePlaybackRate(2);
                    anim.finish();
                    anim.cancel();

                    var mql = window.matchMedia("(min-width: 500px)");
                    var legacyCb = function() {};
                    mql.addListener(legacyCb);
                    mql.removeListener(legacyCb);

                    var tr = document.getElementById("transVictim");
                    tr.style.opacity = "0.2";
                    var offL = tr.offsetLeft;
                    var offT = tr.offsetTop;

                    return JSON.stringify({
                        imp: imp,
                        tie: tie,
                        childLetterSpacing: childCs.getPropertyValue("letter-spacing"),
                        beforeContent: beforeContent,
                        rrRight: rr.right,
                        rrBottom: rr.bottom,
                        kfDur: kfTiming.duration,
                        kfCount: kfFrames.length,
                        animRate: anim.playbackRate,
                        animState: anim.playState,
                        cancelCount: cancelCount,
                        finishCount: finishCount,
                        offNums: typeof offL === "number" && typeof offT === "number"
                    });
                })();
                """.trimIndent()
            ).second.orEmpty()

            // Advance periodic ticks so CSS transition & keyframe animation (display/position/width/height) apply,
            // then remove animVictim so the next tick cleans up the orphan ActiveAnimation
            runtime.stepPeriodicTick(45f)
            runtime.evaluateJavaScript(
                """
                (function() {
                    var victim = document.getElementById("animVictim");
                    if (victim && victim.parentNode) victim.parentNode.removeChild(victim);
                })();
                """.trimIndent()
            )
            runtime.stepPeriodicTick(50f)

            expect(jsErrors).toEqual(emptyList<String>())
            expect(jsCheck.contains("\"imp\":\"rgb(12, 34, 56)\"")).toBe(true)
            expect(jsCheck.contains("\"tie\":\"rgb(20, 20, 20)\"")).toBe(true)
            expect(jsCheck.contains("\"childLetterSpacing\":\"3px\"")).toBe(true)
            expect(jsCheck.contains("\"rrRight\":20")).toBe(true)
            expect(jsCheck.contains("\"rrBottom\":35")).toBe(true)
            expect(jsCheck.contains("\"kfDur\":100")).toBe(true)
            expect(jsCheck.contains("\"kfCount\":2")).toBe(true)
            expect(jsCheck.contains("\"animRate\":2")).toBe(true)
            expect(jsCheck.contains("\"animState\":\"idle\"")).toBe(true)
            expect(jsCheck.contains("\"cancelCount\":1")).toBe(true)
            expect(jsCheck.contains("\"finishCount\":1")).toBe(true)
            expect(jsCheck.contains("\"offNums\":true")).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}

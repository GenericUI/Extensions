package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.alien.AlienScrollbarPainter
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostFramebuffer
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun createScrollTestRuntime(jsErrors: MutableList<String>): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 800,
        initialHeight = 600,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_STORAGE to true,
            WebViewCapabilities.FEATURE_WORKERS to true
        ),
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
val webViewUnderscrollAndScrollBugsSuite: JestSuiteNode = jestSuite("WebViewUnderscrollAndScrollBugsTest") {

    it("initializes dark-theme WebViewHostFramebuffer with dark surface pixels instead of white") {
        val fb = WebViewHostFramebuffer(initialWidth = 8, initialHeight = 8, initialDarkTheme = true)
        val rgba = fb.copyRgbaSnapshot()
        expect(rgba[0].toInt() and 0xFF).toEqual(0x1C)
        expect(rgba[1].toInt() and 0xFF).toEqual(0x1C)
        expect(rgba[2].toInt() and 0xFF).toEqual(0x1E)
        expect(rgba[3].toInt() and 0xFF).toEqual(0xFF)

        val bgra = fb.copyBgraSnapshot()
        expect(bgra[0].toInt() and 0xFF).toEqual(0x1E)
        expect(bgra[1].toInt() and 0xFF).toEqual(0x1C)
        expect(bgra[2].toInt() and 0xFF).toEqual(0x1C)
        expect(bgra[3].toInt() and 0xFF).toEqual(0xFF)
    }

    it("excludes contentInsets from html minHeight and fixes wheel, scrollbar drag, and window/documentElement scroll routing", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createScrollTestRuntime(jsErrors)
        try {
            runtime.setContentInsets(top = 40f, right = 0f, bottom = 60f, left = 0f)

            // 1. Short document: html minHeight = 600 - 40 - 60 = 500, so no spurious vertical overflow
            runtime.loadHtml(
                "<!DOCTYPE html><html><body style='margin:0'><div style='height:40px'>Short</div></body></html>",
                "https://short-insets.test/"
            )
            val (_, shortDims) = runtime.evaluateJavaScript(
                "document.documentElement.clientHeight + ':' + document.documentElement.scrollHeight"
            )
            expect(shortDims).toEqual("500:500")
            expect(runtime.engine.session.rootNode.viewportContentHeight).toEqual(500)

            // 2. Tall document: verify root wheel scroll, window.scrollTo/scrollBy, documentElement.scrollTop, and Alien scrollbar drag
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <body style='margin:0'>
                    <div id='tall' style='width:100%;height:1500px;background:#2563eb'>Tall content</div>
                    <script>
                        window.__scrollEvents = 0;
                        window.addEventListener('scroll', function() { window.__scrollEvents++; });
                    </script>
                </body>
                </html>
                """.trimIndent(),
                "https://scroll-bugs.test/"
            )

            // Root wheel scroll
            val wheelTiles = runtime.handleWheelEvent(100f, 120f, 0f, 200f)
            expect(wheelTiles.isNotEmpty()).toBe(true)
            expect(runtime.engine.session.rootNode.scrollOffsetY).toEqual(200)
            val (_, afterWheel) = runtime.evaluateJavaScript(
                "window.scrollY + ':' + document.documentElement.scrollTop + ':' + (window.__scrollEvents > 0)"
            )
            expect(afterWheel).toEqual("200:200:true")

            // window.scrollTo & window.scrollBy -> rootNode
            runtime.evaluateJavaScript("window.scrollTo(0, 450);")
            expect(runtime.engine.session.rootNode.scrollOffsetY).toEqual(450)
            runtime.evaluateJavaScript("window.scrollBy(0, 50);")
            expect(runtime.engine.session.rootNode.scrollOffsetY).toEqual(500)

            // document.documentElement.scrollTop setter -> rootNode
            runtime.evaluateJavaScript("document.documentElement.scrollTop = 120;")
            expect(runtime.engine.session.rootNode.scrollOffsetY).toEqual(120)

            // Reset to top and drag Alien vertical scrollbar thumb via handlePointerEvent
            runtime.evaluateJavaScript("window.scrollTo(0, 0);")
            expect(runtime.engine.session.rootNode.scrollOffsetY).toEqual(0)

            val rootNode = runtime.engine.session.rootNode
            val rootStyle = rootNode.resolveVisualStyle()
            val sbMetrics = AlienScrollbarPainter.shared.computeMetrics(rootNode, rootStyle)
            val vBar = sbMetrics.verticalBar
            expect(vBar).toBeNotNull()
            if (vBar != null) {
                expect(vBar.trackRect.y).toEqual(40)
                expect(vBar.trackRect.bottom).toEqual(540)
                val tx = (vBar.thumbRect.x + vBar.thumbRect.width / 2).toFloat()
                val ty = (vBar.thumbRect.y + vBar.thumbRect.height / 2).toFloat()
                runtime.handlePointerEvent("down", tx, ty, 0)
                runtime.handlePointerEvent("move", tx, ty + 90f, 0)
                runtime.handlePointerEvent("up", tx, ty + 90f, 0)
                expect(rootNode.scrollOffsetY > 0).toBe(true)
                val (_, domAfterDrag) = runtime.evaluateJavaScript("String(document.documentElement.scrollTop)")
                expect(domAfterDrag).toEqual(rootNode.scrollOffsetY.toString())
            }
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("syncs CMD_SET_CONTENT_INSETS over IPC and replays latestContentInsets in CMD_INIT across worker crash recovery", timeoutMs = 30_000L) {
        DesktopWebViewTestHarness.installProvider()
        val impl = DesktopWebViewTestHarness.createDirectWebViewImpl(
            WebViewConfig(enableJavaScript = true)
        )
        try {
            impl.resizeViewport(400, 300)
            impl.setContentInsets(EdgeInsets(top = 48, right = 0, bottom = 64, left = 0))
            impl.loadHtml(
                "<!DOCTYPE html><html><body style='margin:0'><div style='height:40px'>Hello</div></body></html>",
                "https://insets-ipc.test/"
            )

            var beforeRecoveryClientH: String? = null
            impl.evaluateJavascript("String(document.documentElement.clientHeight)") {
                beforeRecoveryClientH = it
            }
            expect(beforeRecoveryClientH).toEqual("188")

            val crashedPid = DesktopWebViewTestHarness.terminateWorkerProcessForCrashRecovery(impl)
            expect(crashedPid).toBeNotNull()
            val recovered = DesktopWebViewTestHarness.waitForWorkerRestartRecovery(
                impl = impl,
                expectedRestartCount = 1,
                timeoutMs = 20_000
            )
            expect(recovered).toBe(true)

            var afterRecoveryClientH: String? = null
            impl.evaluateJavascript("String(document.documentElement.clientHeight)") {
                afterRecoveryClientH = it
            }
            expect(afterRecoveryClientH).toEqual("188")
        } finally {
            impl.dispose()
        }
    }
}

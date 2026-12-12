package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.roundToInt

private fun createWave5IframeRuntime(
    width: Int = 400,
    height: Int = 300,
    jsErrors: MutableList<String>
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = width,
        initialHeight = height,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_IFRAMES to true),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

private fun queryIframeRect(runtime: WebViewWorkerRuntime): List<Int> {
    val (ok, raw) = runtime.evaluateJavaScript(
        """
        (function() {
          var r = document.querySelector('iframe').getBoundingClientRect();
          return [r.x, r.y, r.width, r.height].join(',');
        })();
        """.trimIndent()
    )
    expect(ok).toBe(true)
    val parts = raw!!.split(',').map { it.trim().toDouble().roundToInt() }
    expect(parts.size).toEqual(4)
    return parts
}

@JestSuite
val webViewIframeCompositingWave5Suite: JestSuiteNode = jestSuite("WebViewIframeCompositingWave5Test") {

    it("rendersSrcdocIframePixelsIntoParentCanvas", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5IframeRuntime(width = 400, height = 300, jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body style="margin:0;background:rgb(255,255,255)">
                  <iframe srcdoc="<html><body style='margin:0;background:rgb(255,100,0)'><div style='width:80px;height:40px;background:rgb(0,120,255)'>Box</div></body></html>" style="width:200px;height:120px;border:0;display:block"></iframe>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://iframe-srcdoc.test/")
            runtime.renderDirtyTiles()

            val rect = queryIframeRect(runtime)
            val ix = rect[0]
            val iy = rect[1]
            expect(rect[2]).toEqual(200)
            expect(rect[3]).toEqual(120)

            val buf = runtime.engine.session.offscreenBuffer
            val boxPx = buf.getPixel(ix + 20, iy + 20)
            expect(boxPx.r).toEqual(0)
            expect(boxPx.g).toEqual(120)
            expect(boxPx.b).toEqual(255)

            val bgPx = buf.getPixel(ix + 140, iy + 80)
            expect(bgPx.r).toEqual(255)
            expect(bgPx.g).toEqual(100)
            expect(bgPx.b).toEqual(0)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("rendersDynamicScriptMutatedIframeDocumentIntoParentCanvas", timeoutMs = 20_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave5IframeRuntime(width = 400, height = 300, jsErrors = jsErrors)
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body style="margin:0;background:rgb(255,255,255)">
                  <iframe srcdoc="<body style='margin:0;background:rgb(10,10,10)'><script>document.body.style.backgroundColor = 'rgb(34, 197, 94)';</script></body>" style="width:160px;height:80px;border:0;display:block"></iframe>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://iframe-script.test/")
            runtime.renderDirtyTiles()

            val rect = queryIframeRect(runtime)
            val ix = rect[0]
            val iy = rect[1]
            expect(rect[2]).toEqual(160)
            expect(rect[3]).toEqual(80)

            val buf = runtime.engine.session.offscreenBuffer
            val greenPx = buf.getPixel(ix + 20, iy + 20)
            expect(greenPx.r).toEqual(34)
            expect(greenPx.g).toEqual(197)
            expect(greenPx.b).toEqual(94)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}

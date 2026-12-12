package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewRuntimeConfigResolver
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewLightweightDefaultsSuite: JestSuiteNode = jestSuite("WebViewLightweightDefaultsTest") {

    it("resolves lightweight capability defaults accurately", timeoutMs = 15_000L) {
        val capKeys = listOf(
            WebViewRuntimeConfigResolver.KEY_CAP_CANVAS2D,
            WebViewRuntimeConfigResolver.KEY_CAP_WEBGL,
            WebViewRuntimeConfigResolver.KEY_CAP_MEDIA,
            WebViewRuntimeConfigResolver.KEY_CAP_SVG,
            WebViewRuntimeConfigResolver.KEY_CAP_WEB_SOCKETS,
            WebViewRuntimeConfigResolver.KEY_CAP_NOTIFICATIONS,
            WebViewRuntimeConfigResolver.KEY_CAP_STORAGE,
            WebViewRuntimeConfigResolver.KEY_CAP_SHADOW_DOM,
            WebViewRuntimeConfigResolver.KEY_CAP_IFRAMES,
            WebViewRuntimeConfigResolver.KEY_CAP_WORKERS
        )
        val prev = capKeys.associateWith { GenericUiExtensionRegistry.getExtensionProperty(it) }
        try {
            for (k in capKeys) {
                GenericUiExtensionRegistry.setExtensionProperty(k, null)
            }

            val directDefaults = WebViewResolvedCapabilities()
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_CANVAS2D)).toBe(true)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_SVG)).toBe(true)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_WEBGL)).toBe(false)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_MEDIA)).toBe(false)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_WEB_SOCKETS)).toBe(false)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_NOTIFICATIONS)).toBe(false)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_STORAGE)).toBe(true)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_SHADOW_DOM)).toBe(true)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_IFRAMES)).toBe(true)
            expect(directDefaults.isEnabled(WebViewCapabilities.FEATURE_WORKERS)).toBe(true)

            val resolved = WebViewRuntimeConfigResolver.resolve(WebViewConfig()).capabilities
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_CANVAS2D)).toBe(true)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_SVG)).toBe(true)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_WEBGL)).toBe(false)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_MEDIA)).toBe(false)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_WEB_SOCKETS)).toBe(false)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_NOTIFICATIONS)).toBe(false)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_STORAGE)).toBe(true)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_SHADOW_DOM)).toBe(true)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_IFRAMES)).toBe(true)
            expect(resolved.isEnabled(WebViewCapabilities.FEATURE_WORKERS)).toBe(true)
        } finally {
            for ((k, v) in prev) {
                GenericUiExtensionRegistry.setExtensionProperty(k, v)
            }
        }
    }

    it("supports Canvas2D while leaving WebGL, WebSocket, Notification, and Media decoupled by default", timeoutMs = 30_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 400,
            initialHeight = 300,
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
        try {
            val html = """
                <!DOCTYPE html>
                <html><body>
                  <canvas id="c2" width="32" height="32"></canvas>
                  <canvas id="cgl" width="32" height="32"></canvas>
                  <video id="vid" width="160" height="90" src="sample.mp4" controls></video>
                  <audio id="aud" src="sample.wav"></audio>
                  <script>
                    const c2 = document.getElementById('c2');
                    const ctx2d = c2.getContext('2d');
                    ctx2d.fillStyle = '#22c55e';
                    ctx2d.fillRect(0, 0, 32, 32);
                    const px = ctx2d.getImageData(4, 4, 1, 1).data;

                    const cgl = document.getElementById('cgl');
                    const gl = cgl.getContext('webgl');
                    const gl2 = cgl.getContext('webgl2');

                    const vid = document.getElementById('vid');
                    const aud = document.getElementById('aud');

                    window.__defaultsProbe = [
                      ctx2d !== null && px[1] === 197 && px[3] === 255,
                      gl === null && gl2 === null,
                      typeof WebSocket === 'undefined',
                      typeof Notification === 'undefined',
                      typeof AudioContext === 'undefined' && typeof webkitAudioContext === 'undefined',
                      vid !== null && vid.tagName === 'VIDEO' && vid instanceof HTMLElement,
                      aud !== null && aud.tagName === 'AUDIO' && aud instanceof HTMLElement,
                      genericUi.capabilities.canvas2d === true,
                      genericUi.capabilities.svg === true,
                      genericUi.capabilities.webgl === false,
                      genericUi.capabilities.media === false,
                      genericUi.capabilities.webSockets === false,
                      genericUi.capabilities.notifications === false
                    ].join('|');
                  </script>
                </body></html>
            """.trimIndent()

            runtime.loadHtml(html, "https://defaults.local/index.html")
            expect(jsErrors).toEqual(emptyList<String>())
            expect(runtime.evaluateJavaScript("window.__defaultsProbe").second).toEqual(
                List(13) { "true" }.joinToString("|")
            )
        } finally {
            runtime.dispose()
        }
    }
}

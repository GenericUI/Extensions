package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewEngineType
import com.nexustools.genericui.ext.webview.WebViewExtension
import com.nexustools.genericui.ext.webview.WebViewRuntimeDiagnostics
import com.nexustools.genericui.ext.webview.desktop.ipc.NativeWorkerPlatformSupport
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@OptIn(ExperimentalAtomicApi::class)

@JestSuite
val desktopAlienNjsWebViewSuite: JestSuiteNode = jestSuite("DesktopAlienNjsWebViewTest") {

    it("testNativeDesktopProviderSpawnsIsolatedProcessesAndCompositesSurface", timeoutMs = 30_000L) {

        DesktopWebViewExtensionProvider.install()
        expect(WebViewExtension.activeEngineType).toEqual(WebViewEngineType.ALIEN_NJS)

        val hostPid = NativeWorkerPlatformSupport.currentPid()
        val impl1 = DesktopAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true))
        val impl2 = DesktopAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true))
        try {
            expect(impl1.nativeWidget.interactiveSurfaceSpec).toBeNotNull()
            val pid1 = impl1.getCapability(WebViewRuntimeDiagnostics::class)?.getWorkerProcessId()
            val pid2 = impl2.getCapability(WebViewRuntimeDiagnostics::class)?.getWorkerProcessId()
            expect(pid1).toBeNotNull(); if (pid1 == null) throw AssertionError("Expected pid1 to be non-null")
            expect(pid2).toBeNotNull(); if (pid2 == null) throw AssertionError("Expected pid2 to be non-null")
            expect(pid1).not.toEqual(hostPid)
            expect(pid2).not.toEqual(hostPid)
            expect(pid2).not.toEqual(pid1)

            impl1.registerCommunicationFunction("tripleNum") { p -> ((p.trim().toIntOrNull() ?: 0) * 3).toString() }
            impl1.loadHtml(
                """
                <html>
                <body style="margin:0;background:#1e293b;">
                  <button id="btn" style="width:160px;height:48px;background:#38bdf8;color:#0f172a;">Click Me</button>
                  <div id="out">0</div>
                  <script>
                    window.__nativeBridgeVal = window.genericUi.callCommunicationFunction('tripleNum', '14');
                    document.getElementById('btn').addEventListener('click', function () {
                      document.getElementById('out').textContent = 'clicked';
                    });
                  </script>
                </body>
                </html>
                """.trimIndent(),
                "https://native.test/"
            )

            var bridgeVal: String? = null
            impl1.evaluateJavascript("window.__nativeBridgeVal") { bridgeVal = it }
            expect(bridgeVal).toEqual("42")

            // Forward pointer down + up on the top-left button over IPC
            impl1.workerSession.dispatchPointerEvent("down", 24f, 24f, 0)
            impl1.workerSession.dispatchPointerEvent("up", 24f, 24f, 0)
            var outText: String? = null
            impl1.evaluateJavascript("document.getElementById('out').textContent") { outText = it }
            expect(outText).toEqual("clicked")

            val surfaceRgba = impl1.nativeWidget.interactiveSurfaceSpec!!.captureRgba!!.invoke()
            expect(surfaceRgba.size).toEqual(1024 * 768 * 4)
            expect(surfaceRgba.any { it != (-1).toByte() }).toBe(true)
        } finally {
            impl1.dispose()
            impl2.dispose()
        }

    }


    it("testNativeDesktopWorkerCrashTriggersAutoRestartAndDocumentReplay", timeoutMs = 30_000L) {

        DesktopWebViewExtensionProvider.install()
        val impl = DesktopAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true))
        try {
            impl.loadHtml(
                "<html><body><span id='badge'>native-recovered</span></body></html>",
                "https://recovery.native/"
            )
            val originalPid = impl.getCapability(WebViewRuntimeDiagnostics::class)?.getWorkerProcessId()
            expect(originalPid).toBeNotNull(); if (originalPid == null) throw AssertionError("Expected originalPid to be non-null")

            val killedPid = impl.workerSession.terminateWorkerProcessForCrashRecovery()
            expect(killedPid).toEqual(originalPid)
            expect(impl.workerSession.waitForRestartRecovery(expectedRestartCount = 1, timeoutMs = 15_000)).toBe(true)
            val newPid = impl.getCapability(WebViewRuntimeDiagnostics::class)?.getWorkerProcessId()
            expect(newPid).toBeNotNull(); if (newPid == null) throw AssertionError("Expected newPid to be non-null")
            expect(newPid).not.toEqual(originalPid)
            expect(impl.workerSession.workerCrashCount >= 1).toBe(true)
            expect(impl.workerSession.workerRestartCount >= 1).toBe(true)

            var replayed: String? = null
            impl.evaluateJavascript("document.getElementById('badge').textContent") { replayed = it }
            expect(replayed).toEqual("native-recovered")
        } finally {
            impl.dispose()
        }

    }


    it("testSurfaceFrameReadyGlobalTriggeredOnWorkerRedrawAndBgraOpaque") {

        DesktopWebViewExtensionProvider.install()
        val impl = DesktopAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true))
        val prevHook = DesktopNativeWidget.onSurfaceFrameReadyGlobal
        val readyCount = AtomicInt(0)
        var lastWidget: DesktopNativeWidget? = null
        DesktopNativeWidget.onSurfaceFrameReadyGlobal = { widget ->
            if (widget === impl.nativeWidget) {
                lastWidget = widget
                readyCount.fetchAndAdd(1)
            }
            prevHook?.invoke(widget)
        }
        try {
            impl.loadHtml(
                "<html><body style='margin:0;background:#1d4ed8;'><div style='width:120px;height:80px;background:#f59e0b;'></div></body></html>",
                "https://surface-ready.test/"
            )
            // Also verify direct workerSession.onViewportRedraw hook (invoked on EVT_FRAME_TILES)
            val before = readyCount.load()
            impl.workerSession.onViewportRedraw?.invoke()
            expect(readyCount.load() > before).toBe(true)
            expect(lastWidget === impl.nativeWidget).toBe(true)

            val spec = impl.nativeWidget.interactiveSurfaceSpec
            expect(spec).toBeNotNull(); if (spec == null) throw AssertionError("Expected spec to be non-null")
            expect(spec.swapCount!!.invoke() > 0L).toBe(true)
            val bgra = spec.captureBgra!!.invoke()
            expect(bgra.size).toEqual(1024 * 768 * 4)
            // Pixel at (20, 20) should be orange #f59e0b (B=0x0b, G=0x9e, R=0xf5, A=0xff)
            val off = (20 * 1024 + 20) * 4
            expect(bgra[off + 3]).toEqual(0xFF.toByte())
            expect(bgra[off] != 0xFF.toByte() || bgra[off + 1] != 0xFF.toByte() || bgra[off + 2] != 0xFF.toByte()).toBe(true)
        } finally {
            DesktopNativeWidget.onSurfaceFrameReadyGlobal = prevHook
            impl.dispose()
        }

    }
}

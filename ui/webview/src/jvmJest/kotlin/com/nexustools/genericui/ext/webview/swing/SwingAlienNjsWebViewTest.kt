package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewEngineType
import com.nexustools.genericui.ext.webview.WebViewExtension
import com.nexustools.genericui.ext.webview.WebViewRuntimeDiagnostics
import javax.swing.JEditorPane
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun containsJEditorPane(c: java.awt.Component): Boolean {
    if (c is JEditorPane) return true
    if (c is java.awt.Container) {
        for (child in c.components) {
            if (containsJEditorPane(child)) return true
        }
    }
    return false
}
private fun containsPanelViewport(c: java.awt.Component): Boolean {
    if (c is WebViewSwingPanel) return true
    if (c is java.awt.Container) {
        for (child in c.components) {
            if (containsPanelViewport(child)) return true
        }
    }
    return false
}

@JestSuite
val swingAlienNjsWebViewSuite: JestSuiteNode = jestSuite("SwingAlienNjsWebViewTest") {

    it("testSwingProviderUsesAlienIpcAndDistinctWorkerPidsAndNoJEditorPane", timeoutMs = 30_000L) {

        SwingWebViewExtensionProvider.install()
        expect(WebViewExtension.activeEngineType).toEqual(WebViewEngineType.ALIEN_NJS)

        val hostPid = ProcessHandle.current().pid()
        val impl1 = SwingAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true))
        val impl2 = SwingAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true))
        try {
            expect(containsJEditorPane(impl1.nativeWidget)).toBe(false)
            expect(containsPanelViewport(impl1.nativeWidget)).toBe(true)

            val pid1 = impl1.getCapability(WebViewRuntimeDiagnostics::class)?.getWorkerProcessId()
            val pid2 = impl2.getCapability(WebViewRuntimeDiagnostics::class)?.getWorkerProcessId()
            expect(pid1).toBeNotNull(); if (pid1 == null) throw AssertionError("Expected pid1 to be non-null")
            expect(pid2).toBeNotNull(); if (pid2 == null) throw AssertionError("Expected pid2 to be non-null")
            expect(pid1).not.toEqual(hostPid)
            expect(pid2).not.toEqual(hostPid)
            expect(pid2).not.toEqual(pid1)

            var finishedUrl: String? = null
            impl1.setOnPageFinished { finishedUrl = it }
            impl1.registerCommunicationFunction("doubleNum") { p -> ((p.trim().toIntOrNull() ?: 0) * 2).toString() }
            impl1.loadHtml(
                "<html><body style='background:#0f172a;color:#38bdf8;'>" +
                    "<h1 id='ttl'>Swing Alien</h1>" +
                    "<script>window.__bridgeOut = window.genericUi.callCommunicationFunction('doubleNum', '21');</script>" +
                    "</body></html>",
                "https://swing.test/"
            )
            expect(finishedUrl).toEqual("https://swing.test/")

            var bridgeVal: String? = null
            impl1.evaluateJavascript("window.__bridgeOut") { bridgeVal = it }
            expect(bridgeVal).toEqual("42")

            val rgba = impl1.captureViewportRgba()
            expect(rgba.size == 1024 * 768 * 4).toBe(true)
            expect(rgba.any { it != (-1).toByte() }).toBe(true)
        } finally {
            impl1.dispose()
            impl2.dispose()
        }

    }


    it("testSwingWorkerCrashTriggersAutoRestartAndDocumentReplay", timeoutMs = 30_000L) {

        SwingWebViewExtensionProvider.install()
        val impl = SwingAlienNjsWebViewImpl(WebViewConfig(enableJavaScript = true))
        try {
            impl.loadHtml(
                "<html><body><div id='state'>survived-recovery</div></body></html>",
                "https://recovery.swing/"
            )
            val originalPid = impl.getCapability(WebViewRuntimeDiagnostics::class)?.getWorkerProcessId()
            expect(originalPid).toBeNotNull(); if (originalPid == null) throw AssertionError("Expected originalPid to be non-null")

            val killedPid = impl.workerSession.terminateWorkerProcessForCrashRecovery()
            expect(killedPid).toEqual(originalPid)
            expect(impl.workerSession.waitForRestartRecovery(expectedRestartCount = 1, timeoutMs = 15_000)).toBe(true)
            val recoveredPid = impl.getCapability(WebViewRuntimeDiagnostics::class)?.getWorkerProcessId()
            expect(recoveredPid).toBeNotNull(); if (recoveredPid == null) throw AssertionError("Expected recoveredPid to be non-null")
            expect(recoveredPid).not.toEqual(originalPid)
            expect(impl.workerSession.workerCrashCount >= 1).toBe(true)
            expect(impl.workerSession.workerRestartCount >= 1).toBe(true)

            var replayedText: String? = null
            impl.evaluateJavascript("document.getElementById('state').textContent") { replayedText = it }
            expect(replayedText).toEqual("survived-recovery")
        } finally {
            impl.dispose()
        }

    }


    it("testPublicWebViewComponentOnSwingIsolatedWorker") {

        SwingWebViewExtensionProvider.install()
        val wv = WebView(config = WebViewConfig(enableJavaScript = true))
        try {
            val msgs = ArrayList<String>()
            wv.onWebMessageReceived = { msgs.add(it) }
            wv.loadHtml("<script>window.genericUi.postMessage('swing-hello');</script>", "https://wv.swing/")
            expect(msgs.contains("swing-hello")).toBe(true)
        } finally {
            wv.dispose()
        }

    }
}

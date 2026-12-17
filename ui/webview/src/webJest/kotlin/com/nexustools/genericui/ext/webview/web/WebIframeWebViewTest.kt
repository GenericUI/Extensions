package com.nexustools.genericui.ext.webview.web

import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewEngineType
import com.nexustools.genericui.ext.webview.WebViewExtension
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webIframeWebViewSuite: JestSuiteNode = jestSuite("WebIframeWebViewTest") {

    it("testWebIframeEngineTypeAndElementTag") {
        WebWebViewExtensionProvider.install()
        expect(WebViewExtension.activeEngineType).toEqual(WebViewEngineType.WEB_IFRAME)
        expect(WebViewExtension.activeEngineType.usesNjsJitRuntime).toBe(false)

        val impl = WebNativeIframeWebViewImpl()
        try {
            expect(impl.nativeWidget.tagName).toEqual("iframe")
            expect(impl.nativeWidget.enumClasses.contains("webview-iframe")).toBe(true)
        } finally {
            impl.dispose()
        }
    }

    it("testIframeUrlNavigationAndHistory") {
        WebWebViewExtensionProvider.install()
        val impl = WebNativeIframeWebViewImpl()
        try {
            val finishedUrls = ArrayList<String>()
            impl.setOnPageFinished { finishedUrls.add(it) }

            expect(impl.canGoBack()).toBe(false)
            expect(impl.canGoForward()).toBe(false)

            impl.loadUrl("https://example.com/page1")
            expect(impl.getUrl()).toEqual("https://example.com/page1")
            expect(impl.nativeWidget.getAttribute("src")).toEqual("https://example.com/page1")

            impl.loadUrl("https://example.com/page2")
            expect(impl.getUrl()).toEqual("https://example.com/page2")
            expect(impl.canGoBack()).toBe(true)
            expect(impl.canGoForward()).toBe(false)

            impl.goBack()
            expect(impl.getUrl()).toEqual("https://example.com/page1")
            expect(impl.nativeWidget.getAttribute("src")).toEqual("https://example.com/page1")
            expect(impl.canGoBack()).toBe(false)
            expect(impl.canGoForward()).toBe(true)

            impl.goForward()
            expect(impl.getUrl()).toEqual("https://example.com/page2")
            expect(impl.nativeWidget.getAttribute("src")).toEqual("https://example.com/page2")
            if (impl.nativeWidget.nativeBrowserPeer == null) {
                expect(finishedUrls.size).toEqual(4)
            }
        } finally {
            impl.dispose()
        }
    }

    it("testIframeSrcdocNoHostEvalBypassAndDisabledJs") {
        WebWebViewExtensionProvider.install()
        val impl = WebNativeIframeWebViewImpl()
        try {
            impl.loadHtml(
                "<!DOCTYPE html><html><head><title>Iframe Test</title></head><body><div id=\"status\">initial</div></body></html>",
                baseUrl = "https://app.local/frame.html"
            )
            expect(impl.getUrl()).toEqual("https://app.local/frame.html")
            expect(impl.nativeWidget.getAttribute("srcdoc")?.contains("Iframe Test") == true).toBe(true)

            // Unmounted iframe has no active contentWindow and must never fall back to host-window eval()
            if (impl.nativeWidget.nativeBrowserPeer == null) {
                var evalResult: String? = "sentinel"
                impl.evaluateJavascript("1 + 1") { evalResult = it }
                expect(evalResult).toBeNull()
            }

            // Missing guest communication function returns null rather than invoking host handler
            impl.registerCommunicationFunction("hostOnly") { "host:$it" }
            var guestRes: String? = "sentinel"
            impl.callCommunicationFunction("hostOnly", "abc") { guestRes = it }
            expect(guestRes).toBeNull()

            // Verify disabled JS config blocks evaluation and communication calls
            val disabledImpl = WebNativeIframeWebViewImpl(WebViewConfig(enableJavaScript = false))
            try {
                var blockedRes: String? = "non-null"
                disabledImpl.evaluateJavascript("1 + 1") { blockedRes = it }
                expect(blockedRes).toBeNull()

                var blockedComm: String? = "non-null"
                disabledImpl.callCommunicationFunction("any", "{}") { blockedComm = it }
                expect(blockedComm).toBeNull()
            } finally {
                disabledImpl.dispose()
            }
        } finally {
            impl.dispose()
        }
    }

    it("testHighLevelWebViewComponentWithWebIframeProvider") {
        WebWebViewExtensionProvider.install()
        val webView = WebView()
        try {
            expect(webView.engineType).toEqual(WebViewEngineType.WEB_IFRAME)
            webView.registerCommunicationFunction("ping") { "pong:$it" }
            expect(webView.invokeCommunicationFunctionFromGuest("ping", "web")).toEqual("pong:web")
        } finally {
            webView.dispose()
        }
    }
}

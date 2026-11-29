package com.nexustools.genericui.ext.webview.web

import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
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
        expect(impl.nativeWidget.tagName).toEqual("iframe")
        expect(impl.nativeWidget.enumClasses.contains("webview-iframe")).toBe(true)

    }


    it("testIframeUrlNavigationAndHistory") {

        WebWebViewExtensionProvider.install()
        val impl = WebNativeIframeWebViewImpl()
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
        expect(finishedUrls.size).toEqual(4)

    }


    it("testIframeSrcdocScriptEvaluationAndBidirectionalBridge") {

        WebWebViewExtensionProvider.install()
        val impl = WebNativeIframeWebViewImpl()

        val consoleLogs = ArrayList<WebViewConsoleMessage>()
        val jsErrors = ArrayList<String>()
        val receivedMessages = ArrayList<String>()
        impl.setOnConsoleMessage { consoleLogs.add(it) }
        impl.setOnJavaScriptError { jsErrors.add(it) }
        impl.setOnWebMessageReceived { receivedMessages.add(it) }

        impl.registerCommunicationFunction("hostFormat") { payload ->
            "formatted:$payload"
        }

        impl.loadHtml(
            """
            <!DOCTYPE html>
            <html>
            <head><title>Iframe Test</title></head>
            <body>
                <div id="status">initial</div>
                <script>
                    console.log("iframe inline script running");
                    var hostOut = window.genericUi.callCommunicationFunction("hostFormat", "42");
                    document.getElementById("status").textContent = hostOut;
                    window.genericUi.registerCommunicationFunction("guestReverse", function(str) {
                        return String(str).split("").reverse().join("");
                    });
                    window.genericUi.postMessage("iframe-ready");
                </script>
            </body>
            </html>
            """.trimIndent(),
            baseUrl = "https://app.local/frame.html"
        )

        expect(impl.getUrl()).toEqual("https://app.local/frame.html")
        expect(impl.nativeWidget.getAttribute("srcdoc")?.contains("Iframe Test") == true).toBe(true)
        expect(consoleLogs.any { it.message.contains("iframe inline script running") }).toBe(true)
        expect(receivedMessages.contains("iframe-ready")).toBe(true)
        expect(jsErrors.isEmpty()).toBe(true)

        var statusText: String? = null
        impl.evaluateJavascript("document.getElementById('status').textContent") { statusText = it }
        expect(statusText).toEqual("formatted:42")

        var mathRes: String? = null
        impl.evaluateJavascript("6 * 7") { mathRes = it }
        expect(mathRes).toEqual("42")

        var guestRes: String? = null
        impl.callCommunicationFunction("guestReverse", "abcde") { guestRes = it }
        expect(guestRes).toEqual("edcba")

        // Verify disabled JS config blocks evaluation
        val disabledImpl = WebNativeIframeWebViewImpl(WebViewConfig(enableJavaScript = false))
        var blockedRes: String? = "non-null"
        disabledImpl.evaluateJavascript("1 + 1") { blockedRes = it }
        expect(blockedRes).toBeNull()

    }


    it("testHighLevelWebViewComponentWithWebIframeProvider") {

        WebWebViewExtensionProvider.install()
        val webView = WebView()
        expect(webView.engineType).toEqual(WebViewEngineType.WEB_IFRAME)

        webView.registerCommunicationFunction("ping") { "pong:$it" }
        var evalOut: String? = null
        webView.evaluateJavascript("window.genericUi.call('ping', 'web')") { evalOut = it }
        expect(evalOut).toEqual("pong:web")

    }
}

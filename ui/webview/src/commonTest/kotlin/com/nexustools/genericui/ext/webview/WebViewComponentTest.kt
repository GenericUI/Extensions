package com.nexustools.genericui.ext.webview

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
@JestSuite
val webViewComponentSuite: JestSuiteNode = jestSuite("WebViewComponentTest") {

    it("testWebViewEngineTypesAndInvariants") {

        expect(WebViewEngineType.ALIEN_NJS.usesNjsJitRuntime).toBe(true)

        expect(WebViewEngineType.ANDROID_WEBVIEW.usesNjsJitRuntime).toBe(false)

        expect(WebViewEngineType.APPLE_WKWEBVIEW.usesNjsJitRuntime).toBe(false)

        expect(WebViewEngineType.WEB_IFRAME.usesNjsJitRuntime).toBe(false)

    }


    it("testWebViewConfigAndCommunicationFunctions") {

        val config = WebViewConfig(
            enableJavaScript = true,
            domStorageEnabled = true,
            enableDevTools = true,
            userAgentOverride = "GenericUI-TestAgent/2.0",
            allowFileAccess = true
        )
        val webView = WebView(initialUrl = "https://example.org", config = config)
        expect(webView.url).toEqual("https://example.org")
        expect(webView.config.enableJavaScript).toBe(true)
        expect(webView.config.domStorageEnabled).toBe(true)
        expect(webView.config.enableDevTools).toBe(true)
        expect(webView.config.allowFileAccess).toBe(true)
        expect(webView.config.userAgentOverride).toEqual("GenericUI-TestAgent/2.0")

        webView.registerCommunicationFunction("sumPair") { payload ->
            val parts = payload.split(",").mapNotNull { it.trim().toIntOrNull() }
            parts.sum().toString()
        }
        expect(webView.hasCommunicationFunction("sumPair")).toBe(true)
        expect(webView.getCommunicationFunctionNames().contains("sumPair")).toBe(true)
        expect(webView.invokeCommunicationFunctionFromGuest("sumPair", "12,18")).toEqual("30")

        webView.unregisterCommunicationFunction("sumPair")
        expect(webView.hasCommunicationFunction("sumPair")).toBe(false)
        expect(webView.invokeCommunicationFunctionFromGuest("sumPair", "12,18")).toEqual("{}")

    }


    it("testWebViewLoadingAndDisabledJsBehavior") {

        val webView = WebView(config = WebViewConfig(enableJavaScript = false))

        webView.loadUrl("https://genericui.dev/docs")
        expect(webView.url).toEqual("https://genericui.dev/docs")
        expect(webView.htmlContent).toBeNull()

        webView.loadHtml("<h1>Hello</h1>", "https://genericui.dev/")
        expect(webView.htmlContent).toEqual("<h1>Hello</h1>")
        expect(webView.htmlBaseUrl).toEqual("https://genericui.dev/")
        expect(webView.url).toBeNull()

        // When enableJavaScript = false, evaluateJavascript and callCommunicationFunction return null to callback
        var evalCallbackInvoked = false
        var evalResult: String? = "non-null"
        webView.evaluateJavascript("1 + 1") { res ->
            evalCallbackInvoked = true
            evalResult = res
        }
        expect(evalCallbackInvoked).toBe(true)
        expect(evalResult).toBeNull()

        var commCallbackInvoked = false
        var commResult: String? = "non-null"
        webView.callCommunicationFunction("anyFn", "{}") { res ->
            commCallbackInvoked = true
            commResult = res
        }
        expect(commCallbackInvoked).toBe(true)
        expect(commResult).toBeNull()

    }
}

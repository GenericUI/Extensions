package com.nexustools.genericui.android

import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewEngineType
import com.nexustools.genericui.ext.webview.WebViewExtension
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val androidNativeWebViewSuite: JestSuiteNode = jestSuite("AndroidNativeWebViewTest") {

    it("testAndroidNativeWebViewEngineAndViewHandle") {

        AndroidWebViewExtensionProvider.install()
        expect(WebViewExtension.activeEngineType).toEqual(WebViewEngineType.ANDROID_WEBVIEW)
        expect(WebViewExtension.activeEngineType.usesNjsJitRuntime).toBe(false)

        val config = WebViewConfig(
            enableJavaScript = true,
            domStorageEnabled = true,
            userAgentOverride = "GenericUI-AndroidTest/1.0",
            allowFileAccess = true
        )
        val impl = AndroidNativeWebViewImpl(config)
        expect(impl.nativeWidget.viewClassName).toEqual("android.webkit.WebView")
        expect(impl.nativeWidget.attributes["javaScriptEnabled"]).toEqual("true")
        expect(impl.nativeWidget.attributes["domStorageEnabled"]).toEqual("true")
        expect(impl.nativeWidget.attributes["allowFileAccess"]).toEqual("true")
        expect(impl.nativeWidget.attributes["userAgent"]).toEqual("GenericUI-AndroidTest/1.0")

    }


    it("testAndroidWebViewNavigationHistoryAndHtmlLoading") {

        AndroidWebViewExtensionProvider.install()
        val impl = AndroidNativeWebViewImpl()
        val finishedPages = ArrayList<String>()
        impl.setOnPageFinished { finishedPages.add(it) }

        impl.loadUrl("https://android.example.com/home")
        expect(impl.getUrl()).toEqual("https://android.example.com/home")
        expect(impl.nativeWidget.attributes["url"]).toEqual("https://android.example.com/home")
        expect(impl.canGoBack()).toBe(false)

        impl.loadUrl("https://android.example.com/details")
        expect(impl.getUrl()).toEqual("https://android.example.com/details")
        expect(impl.canGoBack()).toBe(true)
        expect(impl.canGoForward()).toBe(false)

        impl.goBack()
        expect(impl.getUrl()).toEqual("https://android.example.com/home")
        expect(impl.canGoForward()).toBe(true)

        impl.goForward()
        expect(impl.getUrl()).toEqual("https://android.example.com/details")

        impl.loadHtml("<html><body><h1>Android WebView</h1></body></html>", "https://android.example.com/local")
        expect(impl.getUrl()).toEqual("https://android.example.com/local")
        expect(impl.nativeWidget.attributes["html"]?.contains("Android WebView") == true).toBe(true)
        expect(finishedPages.size).toEqual(5)

    }


    it("testAndroidJavascriptInterfaceAndCommunicationFunctions") {

        AndroidWebViewExtensionProvider.install()
        val impl = AndroidNativeWebViewImpl()
        val receivedMessages = ArrayList<String>()
        impl.setOnWebMessageReceived { receivedMessages.add(it) }

        impl.registerCommunicationFunction("androidEcho") { payload ->
            "android:$payload"
        }

        // Direct @JavascriptInterface invocation
        expect(impl.call("androidEcho", "test-payload")).toEqual("android:test-payload")
        impl.postMessage("from-js-interface")
        expect(receivedMessages.contains("from-js-interface")).toBe(true)

        // Without an attached Android View, evaluateJavascript reports unavailability honestly instead of stubbing via regex
        var evalOut: String? = "non-null"
        impl.evaluateJavascript("window.genericUi.call('androidEcho', 'via-eval')") { evalOut = it }
        expect(evalOut).toBeNull()

        val webView = WebView()
        expect(webView.engineType).toEqual(WebViewEngineType.ANDROID_WEBVIEW)

        // Verify disabled JS blocks evaluation
        val noJs = AndroidNativeWebViewImpl(WebViewConfig(enableJavaScript = false))
        var disabledOut: String? = "non-null"
        noJs.evaluateJavascript("1 + 1") { disabledOut = it }
        expect(disabledOut).toBeNull()

    }
}

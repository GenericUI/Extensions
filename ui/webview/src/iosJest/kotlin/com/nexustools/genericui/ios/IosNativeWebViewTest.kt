@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ios

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewEngineType
import com.nexustools.genericui.ext.webview.WebViewExtension
import platform.WebKit.WKWebView
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@JestSuite
val iosNativeWebViewSuite: JestSuiteNode = jestSuite("IosNativeWebViewTest") {

    it("testIosAndIpadosWkWebViewEngineAndNativeView") {

        expect(IosWebViewExtensionProvider.supportsTarget(BackendTarget.IOS)).toBe(true)
        expect(IosWebViewExtensionProvider.supportsTarget(BackendTarget.IPadOS)).toBe(true)

        IosWebViewExtensionProvider.install()
        expect(WebViewExtension.activeEngineType).toEqual(WebViewEngineType.APPLE_WKWEBVIEW)
        expect(WebViewExtension.activeEngineType.usesNjsJitRuntime).toBe(false)

        val impl = IosNativeWebViewImpl(
            WebViewConfig(
                enableJavaScript = true,
                domStorageEnabled = true,
                userAgentOverride = "GenericUI-iOS/1.0"
            )
        )
        expect(impl.nativeWidget.uiView === impl.wkWebView).toBe(true)
        expect(impl.nativeWidget.uiView is WKWebView).toBe(true)
        expect(impl.wkWebView.configuration.defaultWebpagePreferences.allowsContentJavaScript).toBe(true)
        expect(impl.wkWebView.customUserAgent).toEqual("GenericUI-iOS/1.0")

    }


    it("testIosWkWebViewNavigationAndBridge") {

        IosWebViewExtensionProvider.install()
        val impl = IosNativeWebViewImpl()
        impl.loadUrl("https://apple.example.com/first")
        impl.loadUrl("https://apple.example.com/second")
        expect(impl.canGoBack()).toBe(true)
        impl.goBack()
        expect(impl.getUrl()).toEqual("https://apple.example.com/first")

        impl.registerCommunicationFunction("iosPing") { "ios:$it" }
        var callBlockedWhenJsDisabled: String? = "non-null"
        impl.unregisterCommunicationFunction("iosPing")
        val noJsCall = IosNativeWebViewImpl(WebViewConfig(enableJavaScript = false))
        noJsCall.callCommunicationFunction("iosPing", "wk") { callBlockedWhenJsDisabled = it }
        expect(callBlockedWhenJsDisabled).toBeNull()

        val webView = WebView()
        expect(webView.engineType).toEqual(WebViewEngineType.APPLE_WKWEBVIEW)

        val disabled = IosNativeWebViewImpl(WebViewConfig(enableJavaScript = false))
        expect(disabled.wkWebView.configuration.defaultWebpagePreferences.allowsContentJavaScript).toBe(false)
        var blocked: String? = "non-null"
        disabled.evaluateJavascript("1 + 1") { blocked = it }
        expect(blocked).toBeNull()

    }

    it("testIosWkWebViewClearHttpCacheCompletesPromptly") {
        val impl = IosNativeWebViewImpl()
        val mark = TimeSource.Monotonic.markNow()
        impl.clearHttpCache()
        val elapsed = mark.elapsedNow()
        impl.dispose()
        expect(elapsed < 5.seconds).toBe(true)
    }
}

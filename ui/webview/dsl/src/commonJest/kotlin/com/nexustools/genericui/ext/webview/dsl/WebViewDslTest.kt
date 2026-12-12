package com.nexustools.genericui.ext.webview.dsl

import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewDslSuite: JestSuiteNode = jestSuite("WebViewDslTest") {

    it("testWebViewDsl") {
        val messages = mutableListOf<String>()
        val finishedUrls = mutableListOf<String>()
        val customConfig = WebViewConfig(
            enableJavaScript = false,
            domStorageEnabled = false,
            enableDevTools = true,
            userAgentOverride = "GenericUI-DSL-Agent/1.0",
            allowFileAccess = true
        )

        val root = buildDiv {
            webViewExt(initialUrl = "https://example.com", id = "web-1")
            webView(htmlContent = "<h1>Hello</h1>", id = "web-2")
            webViewExt(
                initialUrl = "https://fallback.example/",
                config = customConfig,
                htmlContent = "<p>Body</p>",
                htmlBaseUrl = "https://base.example/",
                id = "web-3",
                classes = "browser-frame primary",
                onWebMessageReceived = { messages.add(it) },
                onPageFinished = { finishedUrls.add(it) }
            ) {
                registerCommunicationFunction("ping") { "pong:$it" }
            }
            webView(
                initialUrl = "https://alias.example/",
                config = customConfig,
                htmlContent = "<span>Alias</span>",
                htmlBaseUrl = "https://alias-base.example/",
                id = "   ",
                classes = "   ",
                onWebMessageReceived = { messages.add("alias:$it") },
                onPageFinished = { finishedUrls.add("alias:$it") }
            ) {
                registerCommunicationFunction("echo") { it }
            }
        }
        expect(root.children.size).toEqual(4)
        val w1 = root.children[0] as WebView
        val w2 = root.children[1] as WebView
        val w3 = root.children[2] as WebView
        val w4 = root.children[3] as WebView
        expect(w1.url).toEqual("https://example.com")
        expect(w2.htmlContent).toEqual("<h1>Hello</h1>")

        expect(w3.id).toEqual("web-3")
        expect(w3.htmlContent).toEqual("<p>Body</p>")
        expect(w3.htmlBaseUrl).toEqual("https://base.example/")
        expect(w3.config.userAgentOverride).toEqual("GenericUI-DSL-Agent/1.0")
        expect(w3.config.enableDevTools).toBe(true)
        expect(w3.config.allowFileAccess).toBe(true)
        expect(w3.hasClass("browser-frame")).toBe(true)
        expect(w3.hasClass("primary")).toBe(true)
        expect(w3.hasCommunicationFunction("ping")).toBe(true)
        expect(w3.invokeCommunicationFunctionFromGuest("ping", "ok")).toEqual("pong:ok")
        w3.onWebMessageReceived?.invoke("msg-1")
        w3.onPageFinished?.invoke("https://base.example/")
        expect(messages).toEqual(listOf("msg-1"))
        expect(finishedUrls).toEqual(listOf("https://base.example/"))

        expect(w4.id).toBeNull()
        expect(w4.htmlContent).toEqual("<span>Alias</span>")
        expect(w4.htmlBaseUrl).toEqual("https://alias-base.example/")
        expect(w4.hasClass("browser-frame")).toBe(false)
        expect(w4.hasCommunicationFunction("echo")).toBe(true)
        w4.onWebMessageReceived?.invoke("msg-2")
        w4.onPageFinished?.invoke("https://alias-base.example/")
        expect(messages).toEqual(listOf("msg-1", "alias:msg-2"))
        expect(finishedUrls).toEqual(listOf("https://base.example/", "alias:https://alias-base.example/"))
    }
}

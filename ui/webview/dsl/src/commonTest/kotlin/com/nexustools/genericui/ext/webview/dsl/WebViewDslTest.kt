package com.nexustools.genericui.ext.webview.dsl

import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewDslSuite: JestSuiteNode = jestSuite("WebViewDslTest") {

    it("testWebViewDsl") {

        val root = buildDiv {
            webViewExt(initialUrl = "https://example.com", id = "web-1")
            webView(htmlContent = "<h1>Hello</h1>", id = "web-2")
        }
        expect(root.children.size).toEqual(2)
        val w1 = root.children[0] as WebView
        val w2 = root.children[1] as WebView
        expect(w1.url).toEqual("https://example.com")
        expect(w2.htmlContent).toEqual("<h1>Hello</h1>")

    }
}

package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.ext.alien.AlienPrecompiledBootstrapStyleSheet
import com.nexustools.genericui.ext.webview.WebPrecompiledUaStyleSheet
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewUaStylesheetIsolationSuite: JestSuiteNode = jestSuite("WebViewUaStylesheetIsolationTest") {

    it("detaches bootstrap.scss and host style.scss while mounting WebPrecompiledUaStyleSheet at index 0") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                .card { padding: 12px; background-color: #123456; }
              </style>
            </head>
            <body>
              <div id="box" class="card">Hello</div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 640,
            initialHeight = 480,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            // Initial state before document sync
            expect(engine.session.insertApplicationStyleSheets).toEqual(-1)
            expect(engine.session.hasBootstrapStyleSheet).toBe(false)
            expect(engine.session.styleSheets.firstOrNull() === WebPrecompiledUaStyleSheet).toBe(true)

            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://isolation.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            expect(engine.session.insertApplicationStyleSheets).toEqual(-1)
            expect(engine.session.hasBootstrapStyleSheet).toBe(false)
            expect(engine.session.styleSheets.isNotEmpty()).toBe(true)
            expect(engine.session.styleSheets[0] === WebPrecompiledUaStyleSheet).toBe(true)

            val sheetNames = engine.session.styleSheets.map { it.name.lowercase() }
            val sheetPaths = engine.session.styleSheets.map { it.cssResourcePath.lowercase() }
            expect(engine.session.styleSheets.any { it === AlienPrecompiledBootstrapStyleSheet }).toBe(false)
            expect(sheetPaths.any { it.endsWith("bootstrap.scss") || it.endsWith("bootstrap.css") }).toBe(false)
            expect(sheetPaths.any { it.endsWith("style.scss") || it.endsWith("genericui.css") }).toBe(false)
            expect(sheetNames.contains("web-ua")).toBe(true)
            expect(engine.session.styleSheets.size >= 2).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("applies W3C HTML5 UA defaults for div and html via web.scss and WebPrecompiledUaStyleSheet") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head></head>
            <body>
              <div id="plain-div">Plain block</div>
              <img id="replaced-img" />
              <textarea id="ta"></textarea>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 640,
            initialHeight = 480,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://ua-defaults.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val htmlEl = doc.documentElement!!
            val bodyEl = doc.body!!
            val divEl = doc.getElementById("plain-div")!!

            val htmlComputed = engine.getComputedStyleMap(htmlEl)
            expect(htmlComputed["display"]).toEqual("block")
            expect(htmlComputed["box-sizing"]).toEqual("content-box")
            expect(htmlComputed["overflow"]).toEqual("visible")
            expect(htmlComputed["overflow-x"]).toEqual("visible")
            expect(htmlComputed["overflow-y"]).toEqual("visible")
            val rootStyle = engine.session.rootNode.resolveVisualStyle()
            expect(rootStyle.overflowX).toEqual(OverflowBehavior.AUTO)
            expect(rootStyle.overflowY).toEqual(OverflowBehavior.AUTO)

            val bodyComputed = engine.getComputedStyleMap(bodyEl)
            expect(bodyComputed["display"]).toEqual("block")
            expect(bodyComputed["overflow"]).toEqual("visible")
            expect(bodyComputed["margin-top"]).toEqual("8px")
            expect(bodyComputed["margin-left"]).toEqual("8px")

            val divComputed = engine.getComputedStyleMap(divEl)
            expect(divComputed["display"]).toEqual("block")
            expect(divComputed["overflow"]).toEqual("visible")
            expect(divComputed["overflow-x"]).toEqual("visible")
            expect(divComputed["overflow-y"]).toEqual("visible")
            expect(divComputed["box-sizing"]).toEqual("content-box")

            // Verify precompiled typed rules directly in WebPrecompiledUaStyleSheet
            val htmlRule = WebPrecompiledUaStyleSheet.compiledRules.first { it.selector == "html" }
            expect(htmlRule.style.overflow).toEqual(OverflowBehavior.VISIBLE)
            expect(htmlRule.style.boxSizing).toEqual(CssBoxSizing.CONTENT_BOX)
            expect(htmlRule.style.display).toEqual(CssDisplay.BLOCK)

            val divRule = WebPrecompiledUaStyleSheet.compiledRules.first { it.selector == "div" }
            expect(divRule.style.overflow).toEqual(OverflowBehavior.VISIBLE)
            expect(divRule.style.display).toEqual(CssDisplay.BLOCK)

            val imgRule = WebPrecompiledUaStyleSheet.compiledRules.first { it.selector == "img" }
            expect(imgRule.style.overflow).toEqual(OverflowBehavior.CLIP)

            val textareaRule = WebPrecompiledUaStyleSheet.compiledRules.last { it.selector == "textarea" }
            expect(textareaRule.style.overflow).toEqual(OverflowBehavior.AUTO)
        } finally {
            engine.dispose()
        }
    }
}

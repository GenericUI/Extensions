package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webCssWave43SvgPresentationAttrSuite: JestSuiteNode =
    jestSuite("WebCssWave43SvgPresentationAttrTest") {

        it("svgPresentationAttributesOverrideInheritanceWhileYieldingToCssRulesAndInlineStyles") {
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>
                    .cls-css { fill: #00aa55; }
                  </style>
                </head>
                <body>
                  <div id="host" style="color: rgb(0, 0, 0); fill: currentColor;">
                    <svg id="logo" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24">
                      <path id="p1" fill="#FF0033" d="M0 0h10v10z" />
                      <path id="p2" fill="white" d="M2 2h4v4z" />
                      <path id="p3" d="M1 1h2v2z" />
                      <path id="p4" class="cls-css" fill="#FF0033" d="M3 3h2v2z" />
                      <path id="p5" class="cls-css" style="fill: #1122ee;" fill="#FF0033" d="M4 4h2v2z" />
                      <path id="p6" fill="inherit" d="M5 5h2v2z" />
                    </svg>
                  </div>
                  <div id="non-svg" fill="#FF0033">Plain div</div>
                </body>
                </html>
            """.trimIndent()

            val engine = WebAlienDocumentEngine(
                initialWidth = 800,
                initialHeight = 600,
                capabilities = WebViewResolvedCapabilities(),
                allowFileAccess = false
            )
            try {
                val doc = WebDomHtmlParser.toWebDomDocument(
                    DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                    "https://svg-presentation-attr.test/"
                )
                engine.replaceDocument(doc)
                engine.ensureLayoutSynced()

                fun resolvedFillColor(id: String): RgbaColor? {
                    val el = doc.getElementById(id)!!
                    val raw = engine.cssResolver.resolveElementStyle(el, 800, 600).resolvedExtraProperties["fill"] ?: return null
                    return WebCssStylesheetCompiler.parseCssColor(raw)
                }

                // Explicit presentation attributes override inherited fill
                expect(resolvedFillColor("p1")).toEqual(RgbaColor(0xFF, 0x00, 0x33, 255))
                expect(resolvedFillColor("p2")).toEqual(RgbaColor(0xFF, 0xFF, 0xFF, 255))

                // Missing fill attribute or fill="inherit" inherits ancestor black fill
                expect(resolvedFillColor("p3")).toEqual(RgbaColor(0, 0, 0, 255))
                expect(resolvedFillColor("p6")).toEqual(RgbaColor(0, 0, 0, 255))

                // Matched author CSS rule overrides presentation attribute
                expect(resolvedFillColor("p4")).toEqual(RgbaColor(0x00, 0xAA, 0x55, 255))

                // Inline style overrides both presentation attribute and author CSS rule
                expect(resolvedFillColor("p5")).toEqual(RgbaColor(0x11, 0x22, 0xEE, 255))

                // HTML elements must not apply SVG presentation attributes as CSS properties
                expect(resolvedFillColor("non-svg")).toBe(null)
            } finally {
                engine.dispose()
            }
        }
    }

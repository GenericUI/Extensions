package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webCssWave45CalcPercentagePaddingSuite: JestSuiteNode =
    jestSuite("WebCssWave45CalcPercentagePaddingTest") {

        it("purePercentageCalcPaddingTopPreservesPercentLengthAndPreventsSiblingOverlap") {
            val css = """
                * { box-sizing: border-box; margin: 0; padding: 0; }
                #columns {
                    display: flex;
                    flex-direction: row;
                    width: 1000px;
                    align-items: flex-start;
                }
                #primary {
                    flex: 1;
                    flex-basis: 0.000000001px;
                }
                #player-container-inner {
                    --h: 9;
                    --w: 16;
                    position: relative;
                    padding-top: calc(var(--h) / var(--w) * 100%);
                }
                #player-container {
                    position: absolute;
                    top: 0;
                    right: 0;
                    bottom: 0;
                    left: 0;
                }
                #below {
                    height: 120px;
                }
                #secondary {
                    width: 200px;
                    height: 300px;
                }
            """.trimIndent()

            val html = """
                <!DOCTYPE html>
                <html>
                <head><style>$css</style></head>
                <body>
                  <div id="columns">
                    <div id="primary">
                      <div id="player">
                        <div id="player-container-outer">
                          <div id="player-container-inner">
                            <div id="player-container"></div>
                          </div>
                        </div>
                      </div>
                      <div id="below">Metadata below player</div>
                    </div>
                    <div id="secondary">Sidebar</div>
                  </div>
                </body>
                </html>
            """.trimIndent()

            val engine = WebAlienDocumentEngine(
                initialWidth = 1000,
                initialHeight = 800,
                capabilities = WebViewResolvedCapabilities(),
                allowFileAccess = false
            )
            try {
                val doc = WebDomHtmlParser.toWebDomDocument(
                    DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                    "https://calc-percent-padding.test/"
                )
                engine.replaceDocument(doc)
                engine.ensureLayoutSynced()

                val inner = doc.getElementById("player-container-inner")!!
                val absContainer = doc.getElementById("player-container")!!
                val below = doc.getElementById("below")!!

                val resolved = engine.cssResolver.resolveElementStyle(inner, 1000, 800)
                expect(resolved.mergedStyle.paddingTop).toEqual(CssLength(56.25f, CssUnit.PERCENT))
                expect(resolved.mergedStyle.paddingTop?.unit).toBe(CssUnit.PERCENT)

                val innerHeight = inner.alienNode?.bounds?.height ?: inner.cachedLayoutHeight.toInt()
                val absHeight = absContainer.alienNode?.bounds?.height ?: absContainer.cachedLayoutHeight.toInt()
                val belowY = below.alienNode?.bounds?.y ?: below.cachedLayoutY.toInt()

                expect(innerHeight).toBe(450)
                expect(absHeight).toBe(450)
                expect(belowY >= 450).toBe(true)
            } finally {
                engine.dispose()
            }
        }
    }

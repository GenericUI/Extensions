package com.nexustools.genericui.ext.svg.webview

import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.SvgFeColorMatrix
import com.nexustools.genericui.ext.svg.SvgFilter
import com.nexustools.genericui.ext.svg.SvgForeignObject
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave2SvgForeignObjectAndFilterSuite: JestSuiteNode = jestSuite("Wave2SvgForeignObjectAndFilterTest") {

    beforeEach {
        SvgWebViewExtension.register()
    }

    it("exposes SVGForeignObjectElement, SVGFilterElement, filter primitive constants, and SVG geometry factories in JS") {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 400,
            initialHeight = 300,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SVG to true),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { jsErrors.add(it) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                  <svg id="s" width="200" height="100" viewBox="0 0 200 100" xmlns="http://www.w3.org/2000/svg">
                    <defs>
                      <filter id="f1">
                        <feColorMatrix id="cm" type="hueRotate" values="90" />
                        <feGaussianBlur id="gb" stdDeviation="2 4" />
                        <feOffset id="off" dx="5" dy="7" />
                        <feDropShadow id="ds" dx="3" dy="4" stdDeviation="1.5" />
                        <feFlood id="fl" flood-color="#ff0000" flood-opacity="0.5" />
                        <feBlend id="bl" mode="multiply" />
                        <feComposite id="cp" operator="in" />
                      </filter>
                    </defs>
                    <rect id="r" x="10" y="15" width="40" height="25" fill="#22c55e" filter="url(#f1)" />
                    <foreignObject id="fo" x="60" y="20" width="80" height="50">
                      <div xmlns="http://www.w3.org/1999/xhtml">Hello</div>
                    </foreignObject>
                  </svg>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://svg-dom.test/")
            val res = runtime.evaluateJavaScript(
                """
                (function() {
                  var svg = document.getElementById('s');
                  var fo = document.getElementById('fo');
                  var cm = document.getElementById('cm');
                  var gb = document.getElementById('gb');
                  var r = document.getElementById('r');
                  var pt = svg.createSVGPoint();
                  pt.x = 3; pt.y = 4;
                  var m = svg.createSVGMatrix().translate(10, 20).scale(2);
                  var tp = pt.matrixTransform(m);
                  var rc = svg.createSVGRect();
                  var bbox = r.getBBox();
                  return [
                    fo instanceof SVGForeignObjectElement,
                    fo instanceof SVGElement,
                    fo.x.baseVal.value,
                    fo.width.baseVal.value,
                    document.getElementById('f1') instanceof SVGFilterElement,
                    cm instanceof SVGFEColorMatrixElement,
                    SVGFEColorMatrixElement.SVG_FECOLORMATRIX_TYPE_UNKNOWN,
                    SVGFEColorMatrixElement.SVG_FECOLORMATRIX_TYPE_MATRIX,
                    SVGFEColorMatrixElement.SVG_FECOLORMATRIX_TYPE_SATURATE,
                    SVGFEColorMatrixElement.SVG_FECOLORMATRIX_TYPE_HUEROTATE,
                    SVGFEColorMatrixElement.SVG_FECOLORMATRIX_TYPE_LUMINANCETOALPHA,
                    cm.type.baseVal,
                    gb instanceof SVGFEGaussianBlurElement,
                    gb.stdDeviationX.baseVal,
                    gb.stdDeviationY.baseVal,
                    document.getElementById('off') instanceof SVGFEOffsetElement,
                    document.getElementById('ds') instanceof SVGFEDropShadowElement,
                    document.getElementById('fl') instanceof SVGFEFloodElement,
                    document.getElementById('bl') instanceof SVGFEBlendElement,
                    document.getElementById('cp') instanceof SVGFECompositeElement,
                    tp.x,
                    tp.y,
                    typeof rc.width,
                    bbox.x,
                    bbox.width
                  ].join('|');
                })();
                """.trimIndent()
            ).second

            expect(jsErrors).toEqual(emptyList<String>())
            expect(res).toBe(
                "true|true|60|80|true|true|0|1|2|3|4|3|true|2|4|true|true|true|true|true|16|28|number|10|40"
            )
        } finally {
            runtime.dispose()
        }
    }

    it("renders SVG <foreignObject> HTML content pixels inside WebAlienDocumentEngine") {
        val html = """
            <!DOCTYPE html>
            <html>
            <body style="margin:0;background:#ffffff;">
              <svg id="svg-fo" width="120" height="80" viewBox="0 0 120 80" xmlns="http://www.w3.org/2000/svg">
                <rect x="0" y="0" width="120" height="80" fill="#1d4ed8" />
                <foreignObject x="20" y="15" width="70" height="45">
                  <div xmlns="http://www.w3.org/1999/xhtml" style="width:70px;height:45px;background:#ef4444;"></div>
                </foreignObject>
              </svg>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 200,
            initialHeight = 140,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SVG to true),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://fo-render.test/"
            )
            engine.replaceDocument(doc)
            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            val svgRect = engine.computeDomRect(doc.getElementById("svg-fo")!!)
            // Outside foreignObject at (5, 5): blue #1d4ed8 (29, 78, 216)
            val bluePx = engine.session.offscreenBuffer.getPixel(svgRect.x.toInt() + 5, svgRect.y.toInt() + 5)
            expect(bluePx.b > 180 && bluePx.r < 60).toBe(true)

            // Inside foreignObject at (45, 35): red #ef4444 (239, 68, 68)
            val redPx = engine.session.offscreenBuffer.getPixel(svgRect.x.toInt() + 45, svgRect.y.toInt() + 35)
            expect(redPx.r > 200 && redPx.g < 100 && redPx.b < 100).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("executes SVG <filter> primitives (feGaussianBlur, feColorMatrix, feOffset, feDropShadow, feFlood) and round-trips XML") {
        val svgMarkup = """
            <svg xmlns="http://www.w3.org/2000/svg" width="160" height="80" viewBox="0 0 160 80">
              <defs>
                <filter id="blur-f">
                  <feGaussianBlur stdDeviation="3" />
                </filter>
                <filter id="gray-f">
                  <feColorMatrix type="saturate" values="0" />
                </filter>
                <filter id="lum-f">
                  <feColorMatrix type="luminanceToAlpha" />
                </filter>
                <filter id="off-f">
                  <feOffset dx="12" dy="10" />
                </filter>
                <filter id="shadow-f">
                  <feDropShadow dx="8" dy="8" stdDeviation="1" flood-color="#0000ff" flood-opacity="1" />
                </filter>
                <filter id="flood-f">
                  <feFlood flood-color="#00ff00" flood-opacity="1" />
                </filter>
                <filter id="fo-filter">
                  <feColorMatrix type="hueRotate" values="120" />
                </filter>
              </defs>
              <rect x="10" y="10" width="20" height="20" fill="#ff0000" filter="url(#blur-f)" />
              <rect x="45" y="10" width="20" height="20" fill="#ff0000" filter="url(#gray-f)" />
              <rect x="80" y="10" width="20" height="20" fill="#ffffff" filter="url(#lum-f)" />
              <rect x="10" y="45" width="16" height="16" fill="#22c55e" filter="url(#off-f)" />
              <rect x="55" y="45" width="16" height="16" fill="#ff0000" filter="url(#shadow-f)" />
              <rect x="95" y="45" width="16" height="16" fill="#ff0000" filter="url(#flood-f)" />
              <foreignObject x="125" y="10" width="20" height="20"><div>x</div></foreignObject>
            </svg>
        """.trimIndent()

        val svg = Svg.fromXml(svgMarkup)
        expect(svg.defs.findFilter("blur-f") is SvgFilter).toBe(true)
        expect((svg.defs.findFilter("gray-f")?.children?.firstOrNull() as? SvgFeColorMatrix)?.type).toBe("saturate")
        expect(svg.queryByTag("foreignObject").firstOrNull() is SvgForeignObject).toBe(true)

        val reparsed = Svg.fromXml(svg.toXml())
        expect(reparsed.defs.findFilter("shadow-f")).toBeNotNull()
        expect(reparsed.queryByTag("foreignObject").size).toBe(1)

        val buf = svg.renderToImageBuffer(160, 80)

        // 1) Blurred rect extends non-zero alpha outside [10..30)
        val blurEdge = buf.getPixel(32, 20)
        expect(blurEdge.a > 10 && blurEdge.r > 150).toBe(true)

        // 2) Desaturated red (#ff0000 with saturate=0) has equal R/G/B gray channels
        val grayPx = buf.getPixel(55, 20)
        expect(grayPx.a > 240).toBe(true)
        expect(kotlin.math.abs(grayPx.r - grayPx.g) <= 2 && kotlin.math.abs(grayPx.g - grayPx.b) <= 2).toBe(true)

        // 3) luminanceToAlpha on white (#ffffff) yields black RGB with ~255 alpha
        val lumPx = buf.getPixel(90, 20)
        expect(lumPx.r == 0 && lumPx.g == 0 && lumPx.b == 0 && lumPx.a > 245).toBe(true)

        // 4) feOffset dx=12, dy=10 shifts rect [10..26, 45..61) -> [22..38, 55..71)
        expect(buf.getPixel(12, 48).a).toBe(0)
        val shiftedPx = buf.getPixel(30, 62)
        expect(shiftedPx.g > 180 && shiftedPx.a > 240).toBe(true)

        // 5) feDropShadow renders red rect at (60, 50) and blue shadow at (74, 64)
        val fgPx = buf.getPixel(60, 50)
        expect(fgPx.r > 220 && fgPx.b < 30).toBe(true)
        val shadowPx = buf.getPixel(74, 64)
        expect(shadowPx.b > 150 && shadowPx.a > 50).toBe(true)

        // 6) feFlood outputs solid green
        val floodPx = buf.getPixel(100, 50)
        expect(floodPx.g > 240 && floodPx.r < 20).toBe(true)
    }
}

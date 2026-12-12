package com.nexustools.genericui.ext.svg.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave6SvgWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave6SvgWebViewCoverageTest") {

    beforeEach {
        SvgWebViewExtension.register()
    }

    it("covers SvgWebViewExtension.unregister, NjsSvgDomBridge properties/matrix/filter/bbox branches, and WebSvgElementController fallbacks", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 480,
            initialHeight = 320,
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
                  <svg id="s1" width="100%" viewBox="10 20 200 100" xmlns="http://www.w3.org/2000/svg">
                    <defs>
                      <filter id="flt">
                        <feColorMatrix id="cm1" type="matrix" values="1 0 0 0 0  0 1 0 0 0" />
                        <feColorMatrix id="cm2" type="saturate" values="0.5" />
                        <feColorMatrix id="cm3" type="luminanceToAlpha" />
                        <feColorMatrix id="cm4" type="bogus" />
                        <feGaussianBlur id="gb" stdDeviation="2 4" edgeMode="wrap" />
                        <feOffset id="off" dx="5" dy="7" />
                        <feDropShadow id="ds" dx="3" dy="4" stdDeviation="1.5" />
                        <feFlood id="fl" result="floodOut" />
                        <feBlend id="bl" in="SourceGraphic" in2="floodOut" mode="screen" result="blendOut" />
                        <feComposite id="cp" in="blendOut" in2="SourceAlpha" operator="arithmetic" k1="0.1" k2="0.2" k3="0.3" k4="0.4" />
                      </filter>
                    </defs>
                    <circle id="c1" cx="50" cy="40" r="15" />
                    <ellipse id="e1" cx="80" cy="50" rx="20" ry="10" />
                    <line id="l1" x1="10" y1="20" x2="40" y2="60" />
                    <g id="g1"><path d="M0 0 L10 10" /></g>
                  </svg>
                  <svg id="s2" xmlns="http://www.w3.org/2000/svg"></svg>
                </body>
                </html>
            """.trimIndent()

            runtime.loadHtml(html, "https://svg-wave6.test/")
            val jsRes = runtime.evaluateJavaScript(
                """
                (function() {
                  var s1 = document.getElementById('s1');
                  var s2 = document.getElementById('s2');
                  var c1 = document.getElementById('c1');
                  var e1 = document.getElementById('e1');
                  var l1 = document.getElementById('l1');
                  var g1 = document.getElementById('g1');
                  var flt = document.getElementById('flt');
                  var cm1 = document.getElementById('cm1');
                  var gb = document.getElementById('gb');
                  var off = document.getElementById('off');
                  var ds = document.getElementById('ds');
                  var bl = document.getElementById('bl');
                  var cp = document.getElementById('cp');

                  gb.setStdDeviation(3, 6);
                  ds.setStdDeviation(2);

                  var m = s1.createSVGMatrix()
                    .multiply(s1.createSVGMatrix().translate(2, 3))
                    .scaleNonUniform(2, 3)
                    .rotate(90)
                    .flipX()
                    .flipY()
                    .skewX(10)
                    .skewY(5);
                  var inv = m.inverse();

                  var singularErr = false;
                  try {
                    s1.createSVGMatrix().scaleNonUniform(0, 0).inverse();
                  } catch (e) {
                    singularErr = true;
                  }

                  var illegalErr = false;
                  try {
                    new SVGFilterElement();
                  } catch (e) {
                    illegalErr = true;
                  }

                  var cb = c1.getBBox();
                  var eb = e1.getBBox();
                  var lb = l1.getBBox();
                  var gbBox = g1.getBBox();

                  return [
                    c1.ownerSVGElement === s1,
                    c1.viewportElement === s1,
                    s1.ownerSVGElement === null,
                    s1.viewportElement === null,
                    s1.viewBox.baseVal.x,
                    s1.viewBox.baseVal.width,
                    s2.viewBox.baseVal.width,
                    flt.x.baseVal.value,
                    flt.filterUnits.baseVal,
                    flt.primitiveUnits.baseVal,
                    cm1.type.baseVal,
                    document.getElementById('cm2').type.baseVal,
                    document.getElementById('cm3').type.baseVal,
                    document.getElementById('cm4').type.baseVal,
                    cm1.values.baseVal.numberOfItems,
                    cm1.values.baseVal.getItem(0).value,
                    cm1.values.baseVal.getItem(99) === null,
                    gb.stdDeviationX.baseVal,
                    gb.stdDeviationY.baseVal,
                    gb.edgeMode.baseVal,
                    off.dx.baseVal,
                    off.dy.baseVal,
                    ds.stdDeviationX.baseVal,
                    ds.stdDeviationY.baseVal,
                    bl.in1.baseVal,
                    bl.in2.baseVal,
                    bl.mode.baseVal,
                    bl.result.baseVal,
                    cp.operator.baseVal,
                    cp.k1.baseVal,
                    cp.k4.baseVal,
                    cb.x + ':' + cb.width,
                    eb.y + ':' + eb.height,
                    lb.width + ':' + lb.height,
                    typeof gbBox.width,
                    typeof inv.a,
                    singularErr,
                    illegalErr
                  ].join('|');
                })();
                """.trimIndent()
            ).second

            expect(jsErrors).toEqual(emptyList<String>())
            expect(jsRes).toEqual(
                "true|true|true|true|10|200|0|-0.1|objectBoundingBox|userSpaceOnUse|1|2|4|0|10|1|true|3|6|wrap|5|7|2|2|SourceGraphic|floodOut|screen|blendOut|arithmetic|0.1|0.4|35:30|40:20|30:40|number|number|true|true"
            )
        } finally {
            runtime.dispose()
        }

        // WebSvgElementController preferredSize & malformed SVG diagnostics
        val diagnostics = mutableListOf<String>()
        val engine = WebAlienDocumentEngine(
            initialWidth = 300,
            initialHeight = 200,
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SVG to true),
            allowFileAccess = false
        ).apply {
            onDiagnosticMessage = { _, msg -> diagnostics.add(msg) }
        }
        try {
            val docHtml = """
                <html><body>
                  <svg id="pct" width="100%" height="50%" xmlns="http://www.w3.org/2000/svg"><rect width="10" height="10"/></svg>
                  <svg id="wonly" width="80" viewBox="0 0 40 20" xmlns="http://www.w3.org/2000/svg"><rect width="10" height="10"/></svg>
                  <svg id="honly" height="60" viewBox="0 0 40 20" xmlns="http://www.w3.org/2000/svg"><rect width="10" height="10"/></svg>
                  <div id="bad">not an svg</div>
                </body></html>
            """.trimIndent()
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(docHtml, WebDomHtmlParser.HTML_OPTIONS),
                "https://svg-ctrl.test/"
            )
            engine.replaceDocument(doc)
            val pctEl = doc.getElementById("pct")!!
            val wOnlyEl = doc.getElementById("wonly")!!
            val hOnlyEl = doc.getElementById("honly")!!
            val badEl = doc.getElementById("bad")!!

            expect(WebSvgElementController.obtainOrUpdateAlienNode(pctEl, engine)?.preferredSize).toBeNull()
            expect(WebSvgElementController.obtainOrUpdateAlienNode(wOnlyEl, engine)?.preferredSize?.height).toEqual(40)
            expect(WebSvgElementController.obtainOrUpdateAlienNode(hOnlyEl, engine)?.preferredSize?.width).toEqual(120)

            // Re-bind after clearing alienNode reference
            wOnlyEl.alienNode = null
            expect(WebSvgElementController.obtainOrUpdateAlienNode(wOnlyEl, engine) != null).toBe(true)

            // Malformed markup diagnostic path
            expect(WebSvgElementController.obtainOrUpdateAlienNode(badEl, engine)).toBeNull()
            expect(diagnostics.any { it.contains("malformed inline <svg>") }).toBe(true)

            WebSvgElementController.clearAttachments(wOnlyEl)
            expect(WebSvgElementController.getBackingSvg(wOnlyEl)).toBeNull()
        } finally {
            engine.dispose()
        }

        SvgWebViewExtension.unregister()
        expect(SvgWebViewExtension.isRegistered).toBe(false)
        SvgWebViewExtension.register()
        expect(SvgWebViewExtension.isRegistered).toBe(true)
    }
}

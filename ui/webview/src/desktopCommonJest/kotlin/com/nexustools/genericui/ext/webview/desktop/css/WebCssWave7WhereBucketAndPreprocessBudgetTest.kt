package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException
import kotlin.time.TimeSource

@JestSuite
val webCssWave7WhereBucketAndPreprocessBudgetSuite: JestSuiteNode = jestSuite("WebCssWave7WhereBucketAndPreprocessBudgetTest") {

    it("whereAndIsConcreteBranchesIndexIntoSpecificBucketsWhileWhereUniversalStillMatches") {
        val css = """
            :where(.btn-content) { color: #112233; }
            .btn :where(.a, .b) { z-index: 42; }
            :where([data-component="leading"]) { font-size: 18px; }
            :where(*) { position: relative; }
            div { color: #445566; }
            span { z-index: 7; }
        """.trimIndent()

        val html = """
            <!DOCTYPE html>
            <html>
            <head><style>$css</style></head>
            <body>
              <p id="p-btn-content" class="btn-content">Paragraph content</p>
              <div id="div-btn-content" class="btn-content">Div overrides zero-specificity :where</div>
              <div class="btn">
                <span id="child-a" class="a">A</span>
                <span id="child-b" class="b">B</span>
                <span id="child-c" class="c">C</span>
              </div>
              <em id="attr-target" data-component="leading">Leading</em>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 1024,
            initialHeight = 768,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://wave7-where-buckets.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val buckets = engine.cssResolver.normalBucketsForTest()
            val universalSet = buckets.universalBucket.toSet()

            val btnContentBucket = buckets.classBuckets["btn-content"]
            expect(btnContentBucket != null && btnContentBucket.isNotEmpty()).toBe(true)
            expect(btnContentBucket!!.none { it in universalSet }).toBe(true)

            val classABucket = buckets.classBuckets["a"]
            val classBBucket = buckets.classBuckets["b"]
            expect(classABucket != null && classABucket.isNotEmpty()).toBe(true)
            expect(classBBucket != null && classBBucket.isNotEmpty()).toBe(true)
            expect(classABucket!!.none { it in universalSet }).toBe(true)
            expect(classBBucket!!.none { it in universalSet }).toBe(true)

            val attrBucket = buckets.attrBuckets["data-component"]
            expect(attrBucket != null && attrBucket.isNotEmpty()).toBe(true)
            expect(attrBucket!!.none { it in universalSet }).toBe(true)

            val pBtnContent = doc.getElementById("p-btn-content")!!
            val divBtnContent = doc.getElementById("div-btn-content")!!
            val childA = doc.getElementById("child-a")!!
            val childB = doc.getElementById("child-b")!!
            val childC = doc.getElementById("child-c")!!
            val attrTarget = doc.getElementById("attr-target")!!

            // :where(.btn-content) matches <p> with 0 specificity, and loses to `div` (0,0,1) on <div>
            val pResolved = engine.cssResolver.resolveElementStyle(pBtnContent, 1024, 768)
            expect(pResolved.authorStyle.color).toEqual(RgbaColor(0x11, 0x22, 0x33, 255))
            expect(pResolved.authorStyle.position).toBe(CssPosition.RELATIVE)

            val divResolved = engine.cssResolver.resolveElementStyle(divBtnContent, 1024, 768)
            expect(divResolved.authorStyle.color).toEqual(RgbaColor(0x44, 0x55, 0x66, 255))
            expect(divResolved.authorStyle.position).toBe(CssPosition.RELATIVE)

            // .btn :where(.a, .b) has specificity (0,1,0) beating `span` (0,0,1)
            val aResolved = engine.cssResolver.resolveElementStyle(childA, 1024, 768)
            val bResolved = engine.cssResolver.resolveElementStyle(childB, 1024, 768)
            val cResolved = engine.cssResolver.resolveElementStyle(childC, 1024, 768)
            expect(aResolved.authorStyle.zIndex).toBe(42)
            expect(bResolved.authorStyle.zIndex).toBe(42)
            expect(cResolved.authorStyle.zIndex).toBe(7)

            // :where([data-component="leading"]) matches target element via attribute bucket
            expect(engine.getComputedStyleMap(attrTarget)["font-size"]).toBe("18px")
            expect(engine.cssResolver.resolveElementStyle(attrTarget, 1024, 768).authorStyle.position).toBe(CssPosition.RELATIVE)
        } finally {
            engine.dispose()
        }
    }

    it("preprocessThrowsNjsExecutionBudgetExceededExceptionPromptlyWhenDeadlineExceeded") {
        val sb = StringBuilder(200_000)
        for (i in 0 until 5_000) {
            sb.append("const fn_").append(i).append(" = (x) => x + ").append(i).append(";\n")
        }
        val largeScript = sb.toString()

        var deadlineChecks = 0
        var caught: Throwable? = null
        val start = TimeSource.Monotonic.markNow()
        try {
            NjsEs6Preprocessor.preprocess(largeScript) {
                deadlineChecks++
                true
            }
        } catch (t: Throwable) {
            caught = t
        }
        val elapsedMs = start.elapsedNow().inWholeMilliseconds

        expect(caught is NjsExecutionBudgetExceededException).toBe(true)
        expect(deadlineChecks).toBe(1)
        expect(elapsedMs < 2_000L).toBe(true)
    }
}

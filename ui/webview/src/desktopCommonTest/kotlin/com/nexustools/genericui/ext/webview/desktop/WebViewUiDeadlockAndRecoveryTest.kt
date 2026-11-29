@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridge
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webViewUiDeadlockAndRecoverySuite: JestSuiteNode = jestSuite("WebViewUiDeadlockAndRecoveryTest") {
    afterEach {

        WebViewHostUiBridgeTestHooks.reset()

    }


    it("testOnPageFinishedReentrantEvaluateJavascriptAndHostUiStateWithoutDeadlock") {

        DesktopWebViewTestHarness.installProvider()
        val impl = DesktopWebViewTestHarness.createDirectWebViewImpl(
            WebViewConfig(enableJavaScript = true)
        )
        try {
            var finishedUrl: String? = null
            var observedTitle: String? = null
            var reentrantEvalValue: String? = null
            var reentrantViewportSize: Pair<Int, Int>? = null
            val loadingTransitions = ArrayList<Boolean>()

            impl.setOnLoadingChanged { loading -> loadingTransitions.add(loading) }
            impl.setOnPageFinished { url ->
                finishedUrl = url
                observedTitle = impl.getTitle()
                reentrantViewportSize = impl.captureViewportSize()
                impl.evaluateJavascript("document.title + ':' + window.__reentryTag") { value ->
                    reentrantEvalValue = value
                }
            }

            impl.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head><title>Reentry Page</title></head>
                <body>
                  <script>window.__reentryTag = 'ok';</script>
                  <div style="width:120px;height:40px;background:#2563eb;">Hello</div>
                </body>
                </html>
                """.trimIndent(),
                "https://reentry.test/"
            )

            expect(finishedUrl).toEqual("https://reentry.test/")
            expect(observedTitle).toEqual("Reentry Page")
            expect(reentrantEvalValue).toEqual("Reentry Page:ok")
            expect(reentrantViewportSize).toBeNotNull(); if (reentrantViewportSize == null) throw AssertionError("Expected reentrantViewportSize to be non-null")
            expect(impl.isLoading()).toBe(false)
            expect(loadingTransitions.contains(true)).toBe(true)
            expect(loadingTransitions.lastOrNull()).toEqual(false)
        } finally {
            impl.dispose()
        }

    }


    it("testActiveUiLoopMarshalingLoadHtmlNonBlockingAndSerializedOrder") {

        DesktopWebViewTestHarness.installProvider()
        val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
        WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
        WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
        WebViewHostUiBridgeTestHooks.postToUiOverride.store { block ->
            uiQueue.trySend(block)
        }

        expect(WebViewHostUiBridge.isUiLoopActive()).toBe(true)
        expect(WebViewHostUiBridge.isOnUiThread()).toBe(false)

        val impl = DesktopWebViewTestHarness.createDirectWebViewImpl(
            WebViewConfig(enableJavaScript = true)
        )
        try {
            val finishedUrls = ArrayList<String>()
            val titleUpdates = ArrayList<String>()
            val loadingStates = ArrayList<Boolean>()
            var evalResult: String? = null

            impl.setOnPageFinished { url -> finishedUrls.add(url) }
            impl.setOnTitleChanged { title -> titleUpdates.add(title) }
            impl.setOnLoadingChanged { loading -> loadingStates.add(loading) }

            impl.loadHtml(
                "<html><head><title>First</title></head><body><h1>One</h1></body></html>",
                "https://seq1.test/"
            )
            impl.loadHtml(
                "<html><head><title>Second</title></head><body><h1>Two</h1></body></html>",
                "https://seq2.test/"
            )

            // Both calls must return immediately without blocking on IPC/worker completion.
            expect(finishedUrls.isEmpty()).toBe(true)

            runBlocking {
                withTimeout(25_000L) {
                    while (finishedUrls.size < 2) {
                        val uiTask = uiQueue.receive()
                        uiTask()
                    }
                    // Drain any trailing redraw/title/loading UI tasks before asserting.
                    while (true) {
                        val trailing = uiQueue.tryReceive().getOrNull() ?: break
                        trailing()
                    }
                }
            }

            expect(finishedUrls).toEqual(listOf("https://seq1.test/", "https://seq2.test/"))
            expect(titleUpdates).toEqual(listOf("First", "Second"))
            expect(loadingStates.contains(true)).toBe(true)
            expect(loadingStates.lastOrNull()).toEqual(false)
            expect(impl.isLoading()).toBe(false)
            expect(impl.getTitle()).toEqual("Second")

            impl.evaluateJavascript("document.title") { value ->
                evalResult = value
            }
            runBlocking {
                withTimeout(15_000L) {
                    while (evalResult == null) {
                        val uiTask = uiQueue.receive()
                        uiTask()
                    }
                }
            }
            expect(evalResult).toEqual("Second")
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            impl.dispose()
        }

    }


    it("testWorkerSubresourceFailureMalformedCssSvgAndScriptRecoverGracefully") {

        DesktopWebViewTestHarness.installProvider()
        val impl = DesktopWebViewTestHarness.createDirectWebViewImpl(
            WebViewConfig(enableJavaScript = true)
        )
        try {
            val finishedUrls = ArrayList<String>()
            val jsErrors = ArrayList<String>()
            impl.setOnPageFinished { url -> finishedUrls.add(url) }
            impl.setOnJavaScriptError { err -> jsErrors.add(err) }

            impl.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <title>Resilient Page</title>
                  <link rel="stylesheet" href="unsupported://broken.invalid/main.css">
                  <style>
                    @import "ftp://bad.invalid/theme.css";
                    .good { color: #0f172a; }
                    .broken { color: red; ??? broken_block { }
                  </style>
                </head>
                <body>
                  <script src="mailto:nobody@example.com"></script>
                  <script>function broken(( { </script>
                  <svg><path d="invalid"><unclosed></svg>
                  <img src="about:blank" alt="empty">
                  <div id="ok" class="good">Survived</div>
                  <script>window.__survived = 42;</script>
                </body>
                </html>
                """.trimIndent(),
                "https://resilient.test/"
            )

            expect(finishedUrls).toEqual(listOf("https://resilient.test/"))
            var survived: String? = null
            impl.evaluateJavascript("String(window.__survived)") { survived = it }
            expect(survived).toEqual("42")

            // Unsupported scheme loadUrl must also fall back cleanly without killing the worker.
            impl.loadUrl("ftp://invalid-scheme.example/nope")
            expect(finishedUrls.size).toEqual(2)

            var fallbackText: String? = null
            impl.evaluateJavascript("document.body.textContent.length > 0 ? 'hasBody' : 'empty'") {
                fallbackText = it
            }
            expect(fallbackText).toEqual("hasBody")
        } finally {
            impl.dispose()
        }

    }


    it("testResourceLoaderSubresourceDeduplicationAndAuthorityResolution") {

        val loader = WebResourceLoader(allowFileAccess = false)
        expect(loader.resolveUrl("sub/a.js", "https://example.com?v=1")).toEqual("https://example.com/sub/a.js")
        expect(loader.resolveUrl("/app.js", "https://example.com#section")).toEqual("https://example.com/app.js")
        expect(loader.resolveUrl("/bundle.js", "https://assets.example.com/index.html")).toEqual("https://assets.example.com/bundle.js")
        expect(loader.resolveUrl("bundle.js", "https://assets.example.com/index.html")).toEqual("https://assets.example.com/bundle.js")

        val blobUrl = loader.registerBlob("application/javascript", "window.x = 1;".encodeToByteArray())
        loader.beginSubresourceSession(budgetMs = 5_000L)
        val r1 = loader.loadSubresourceSync(blobUrl, "https://assets.example.com/index.html")
        // Revoke source blob to prove subsequent lookups within the same session hit the deduplicated session cache.
        loader.revokeBlob(blobUrl)
        val r2 = loader.loadSubresourceSync(blobUrl, "https://assets.example.com/index.html")
        val r3 = loader.loadSubresourceSync("  $blobUrl  ", "https://assets.example.com/index.html")
        loader.endSubresourceSession()

        expect(r1.ok).toBe(true)
        expect(r2.ok).toBe(true)
        expect(r3.ok).toBe(true)
        expect(r2.decodeUtf8Text()).toEqual("window.x = 1;")
        expect(loader.loadSubresourceSync(blobUrl).ok).toBe(false)

    }


    it("testUtf8BomStylesheetAndMalformedSelectorsAndAsyncAwaitPreprocessWithoutHang") {

        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + ":root { --c: rgb(1, 2, 3); }".encodeToByteArray()
        val bomRes = WebResourceResult(
            url = "https://example.com/bom.css",
            status = 200,
            statusText = "OK",
            mimeType = "text/css",
            bytes = bomBytes
        )
        expect(bomRes.decodeUtf8Text()).toEqual(":root { --c: rgb(1, 2, 3); }")

        // Malformed / BOM / nesting selectors must never hang or throw OutOfBounds
        val el = WebDomElement("div").apply {
            id = "box"
            className = "item"
        }
        for (sel in listOf("\uFEFF:root", "a:not(", "& > .foo", "div%bar")) {
            val compiled = WebDomSelectorMatcher.compileSelectorList(sel)
            WebDomSelectorMatcher.computeSpecificity(sel)
            WebDomSelectorMatcher.maxMatchingSpecificity(el, compiled)
        }
        expect(WebDomSelectorMatcher.matches(el, "a:not(")).toBe(false)
        expect(WebDomSelectorMatcher.matches(el, "& > .foo")).toBe(false)
        expect(WebDomSelectorMatcher.matches(el, "div%bar")).toBe(false)

        // Malformed async/await must terminate cleanly without StackOverflowError
        val malformedAsync = NjsEs6Preprocessor.preprocess("async function f() { await ; }")
        expect(malformedAsync.contains("function f")).toBe(true)
        val inlineReturnAwait = NjsEs6Preprocessor.preprocess("async function g() { return await foo() + 1; }")
        expect(inlineReturnAwait.contains("Promise.resolve")).toBe(true)

        // End-to-end WebView load with BOM stylesheet resolves custom properties cleanly via cascade buckets
        DesktopWebViewTestHarness.installProvider()
        val impl = DesktopWebViewTestHarness.createDirectWebViewImpl(
            WebViewConfig(enableJavaScript = true)
        )
        try {
            impl.loadHtml(
                "<!DOCTYPE html><html><head><title>BOM CSS</title>" +
                    "<style>\uFEFF:root { --c: rgb(1, 2, 3); } #box { color: var(--c); }</style>" +
                    "</head><body><div id=\"box\" class=\"item\">Hi</div></body></html>",
                "https://bom.test/"
            )
            var resolvedColor: String? = null
            impl.evaluateJavascript("getComputedStyle(document.getElementById('box')).color") { resolvedColor = it }
            expect(resolvedColor).toEqual("rgb(1, 2, 3)")

            impl.loadHtml(
                "<!DOCTYPE html><html><head><title>Prepend Self</title></head>" +
                    "<body><p id=\"en\">English lead paragraph</p><p id=\"es\">Segundo parrafo</p></body></html>",
                "https://prepend-self.test/"
            )
            var prependCheck: String? = null
            impl.evaluateJavascript(
                "(function(){ var B = document.body; B.prepend(B.children[0]); return B.children.length + ':' + B.children[0].textContent; })()"
            ) { prependCheck = it }
            expect(prependCheck).toEqual("2:English lead paragraph")
        } finally {
            impl.dispose()
        }

    }
}

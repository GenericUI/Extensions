package com.nexustools.genericui.ext.webview.desktop.engine

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.system.SystemAlienBootstrap
import com.nexustools.genericui.ext.webview.desktop.css.WebCssStylesheetCompiler
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomSelectorMatcher
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeFsRmOptions
import com.nexustools.knode.modules.http.KNodeHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.Volatile

private class EngineLoopbackState {
    @Volatile var listenPort: Int = 0
    @Volatile var serverError: Throwable? = null
    @Volatile var requestCount: Int = 0
}

private inline fun withEngineLoopbackServer(
    block: (port: Int, state: EngineLoopbackState) -> Unit
) {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    val state = EngineLoopbackState()
    val serverLoop = KNodeEventLoop()
    val server = KNodeHttp.createServer { req, res ->
        val chunks = ArrayList<Byte>()
        req.onData { buf ->
            for (b in buf.toByteArray()) chunks.add(b)
        }
        req.onEnd {
            state.requestCount++
            val url = req.url.orEmpty()
            val ifNoneMatch = req.headers.entries.firstOrNull { it.key.equals("if-none-match", ignoreCase = true) }?.value
            if (url == "/cached" && ifNoneMatch == "\"v1\"") {
                res.statusCode = 304
                res.setHeader("etag", "\"v1\"")
                res.end()
            } else if (url == "/cached") {
                res.statusCode = 200
                res.setHeader("content-type", "text/plain")
                res.setHeader("etag", "\"v1\"")
                res.setHeader("last-modified", "Wed, 21 Oct 2026 07:28:00 GMT")
                res.setHeader("set-cookie", "srv=ok; Path=/; HttpOnly")
                res.end(KNodeBuffer.from("cached-body"))
            } else {
                res.statusCode = 200
                res.setHeader("content-type", "text/plain")
                res.end(KNodeBuffer.from("echo:${chunks.size}"))
            }
        }
    }
    val job = CoroutineScope(Dispatchers.Default).launch {
        try {
            serverLoop.withCurrent {
                server.listen(0, "127.0.0.1") {
                    state.listenPort = server.address()?.port ?: 0
                }
                serverLoop.run()
            }
        } catch (t: Throwable) {
            state.serverError = t
        }
    }
    try {
        runBlocking {
            var waited = 0L
            while (state.listenPort == 0 && state.serverError == null && waited < 5_000L) {
                delay(10L)
                waited += 10L
            }
        }
        expect(state.serverError).toBeNull()
        expect(state.listenPort > 0).toBe(true)
        block(state.listenPort, state)
    } finally {
        try { server.close() } catch (_: Throwable) {}
        try { serverLoop.stop(0) } catch (_: Throwable) {}
        job.cancel()
    }
}

@JestSuite
val webEngineResourceCookieAndDomDepthSuite: JestSuiteNode = jestSuite("WebEngineResourceCookieAndDomDepthTest") {

    it("webCookieJarHandlesRfc6265ParsingDatesDomainsHttpOnlySameSiteAndEviction") {
        var fakeNow = 1_700_000_000_000L
        val jar = WebCookieJar(nowMillisProvider = { fakeNow })

        jar.storeFromSetCookieHeader(
            "https://sub.example.test/app/page",
            "a=1; Domain=.example.test; Path=/app; Secure; HttpOnly; SameSite=Strict; Expires=Wed, 21 Oct 2035 07:28:00 GMT, " +
                "b=2; Path=/app/page; Expires=21-Oct-35 07:28:00 GMT, " +
                "old=0; Expires=21-Oct-99 07:28:00 GMT"
        )
        expect(jar.size()).toBe(2)

        // Document cookie cannot overwrite HttpOnly 'a'
        jar.setDocumentCookie("https://sub.example.test/app/page", "a=hacked")
        expect(jar.cookieHeaderForUrl("https://sub.example.test/app/page").contains("a=1")).toBe(true)
        expect(jar.documentCookieString("https://sub.example.test/app/page")).toBe("b=2")

        // Cross-site excludes SameSite=Strict ('a')
        expect(jar.cookieHeaderForUrl("https://sub.example.test/app/page", isCrossSite = true)).toBe("b=2")

        // Non-HTTPS skips Secure cookie 'a'
        expect(jar.cookieHeaderForUrl("http://sub.example.test/app/page")).toBe("b=2")

        // Single-label domain rejected unless exact host
        jar.storeFromSetCookieHeader("https://sub.example.test/", "bad=1; Domain=com")
        expect(jar.size()).toBe(2)

        // Update existing cookie 'b' (matching Path=/app/page) and delete via Max-Age=0
        jar.setDocumentCookie("https://sub.example.test/app/page", "b=22; Path=/app/page")
        expect(jar.documentCookieString("https://sub.example.test/app/page")).toBe("b=22")
        jar.setDocumentCookie("https://sub.example.test/app/page", "b=gone; Path=/app/page; Max-Age=0")
        expect(jar.size()).toBe(1)

        // IPv6 host
        jar.storeFromSetCookieHeader("http://[::1]:8080/api", "v6=yes; Max-Age=60")
        expect(jar.cookieHeaderForUrl("http://[::1]:8080/api")).toBe("v6=yes")

        jar.clear()
        expect(jar.size()).toBe(0)
    }

    it("webResourceLoaderCoversBlobsFilesSubresourceBudgetsAndLoopback304Caching", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val loader = WebResourceLoader(allowFileAccess = false)

        // Blob register, fetch, revoke
        val blobUrl = loader.registerBlob("text/plain", "blob-data".encodeToByteArray())
        val blobRes = loader.loadSync(blobUrl)
        expect(blobRes.status).toBe(200)
        expect(blobRes.decodeUtf8Text()).toBe("blob-data")
        loader.revokeBlob(blobUrl)
        expect(loader.loadSync(blobUrl).status).toBe(404)

        // about:, bad data:, unsupported scheme
        expect(loader.loadSync("about:blank").status).toBe(200)
        expect(loader.loadSync("data:invalid").status).toBe(400)
        expect(loader.loadSync("ftp://example.test/a").status).toBe(400)

        // file:// access control + temp file read
        val base = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
        base.ensureDirectoryExists()
        val tempDir = KNode.fs.mkdtempSync("${base.directoryPath.trimEnd('/', '\\')}${base.fileSeparator}wrl-")
        try {
            val sep = if (tempDir.contains('\\')) '\\' else '/'
            val filePath = "$tempDir${sep}hello.txt"
            KNode.fs.writeFileSync(filePath, KNodeBuffer.from("local-file-ok"))
            val fileUri = "file:///${filePath.replace('\\', '/').trimStart('/')}"

            expect(loader.loadSync(fileUri).status).toBe(403)
            loader.allowFileAccess = true
            val okFile = loader.loadSync(fileUri)
            expect(okFile.status).toBe(200)
            expect(okFile.decodeUtf8Text()).toBe("local-file-ok")
            expect(loader.loadSync("file:///${tempDir.replace('\\', '/').trimStart('/')}/missing.txt").status).toBe(404)
        } finally {
            KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
        }

        // Subresource session caching, budget exhaustion, and abort
        loader.beginSubresourceSession(budgetMs = 5000L)
        loader.cacheSubresourceResult("https://cache.test/s.js", WebResourceResult("https://cache.test/s.js", 200, "OK", "application/javascript", bytes = "1".encodeToByteArray()))
        expect(loader.getCachedSubresourceOrNull("https://cache.test/s.js")?.status).toBe(200)
        expect(loader.loadSubresourceSync("https://cache.test/s.js").status).toBe(200)
        loader.capRemainingSubresourceBudget(0L)
        expect(loader.loadSubresourceSync("https://cache.test/exhausted.js").status).toBe(408)
        loader.endSubresourceSession()

        loader.isAbortedProvider = { true }
        expect(loader.loadSubresourceSync("https://cache.test/aborted.js").status).toBe(499)
        loader.isAbortedProvider = null

        // Error catching in loadSubresourceSync
        loader.customFetcher = { _, _ -> throw RuntimeException("boom") }
        expect(loader.loadSubresourceSync("https://cache.test/err.js").status).toBe(504)
        loader.customFetcher = null

        // Loopback HTTP with ETag, Set-Cookie, FetchCache disk hit, 304 revalidation, clearHttpCache, and POST
        val loaderCacheSubdir = "wrl_cache_${kotlin.random.Random.nextInt(100_000, 999_999)}"
        val cachedLoader = WebResourceLoader(
            allowFileAccess = false,
            httpCacheConfig = com.nexustools.genericui.ext.webview.WebViewHttpCacheConfig(
                enabled = true,
                subdirectory = loaderCacheSubdir
            )
        )
        runBlocking { cachedLoader.clearHttpCache() }
        withEngineLoopbackServer { port, state ->
            val cachedUrl = "http://127.0.0.1:$port/cached"
            val r1 = cachedLoader.loadSync(cachedUrl)
            expect(r1.status).toBe(200)
            expect(r1.decodeUtf8Text()).toBe("cached-body")
            expect(cachedLoader.fetchCacheStats.stores).toBe(1L)
            expect(cachedLoader.cookieJar.cookieHeaderForUrl(cachedUrl).contains("srv=ok")).toBe(true)

            val hitsAfterFirst = state.requestCount
            // Fresh cache hit serves without contacting upstream server
            val r2 = cachedLoader.loadSync(cachedUrl)
            expect(r2.status).toBe(200)
            expect(r2.decodeUtf8Text()).toBe("cached-body")
            expect(state.requestCount).toBe(hitsAfterFirst)
            expect(cachedLoader.fetchCacheStats.hits).toBe(1L)

            // Conditional ETag revalidation (no-cache triggers 304 Not Modified via FetchCache)
            val r3 = cachedLoader.loadSync(cachedUrl, headers = mapOf("cache-control" to "no-cache"))
            expect(r3.status).toBe(200)
            expect(r3.decodeUtf8Text()).toBe("cached-body")
            expect(cachedLoader.fetchCacheStats.revalidations).toBe(1L)

            // clearHttpCache removes cached entries so next load hits network again
            runBlocking { cachedLoader.clearHttpCache() }
            val hitsBeforeClear = state.requestCount
            val r4 = cachedLoader.loadSync(cachedUrl)
            expect(r4.status).toBe(200)
            expect(state.requestCount).toBe(hitsBeforeClear + 1)

            val postRes = cachedLoader.loadSync("http://127.0.0.1:$port/post", method = "POST", bodyBytes = "abc".encodeToByteArray())
            expect(postRes.status).toBe(200)
            expect(postRes.decodeUtf8Text()).toBe("echo:3")
        }
        runBlocking { cachedLoader.clearHttpCache() }
    }

    it("workerAlienHostFactoryCreatesWidgetsAndThrowsForUnsupportedHostDialogs") {
        val prevFactory = GenericUI.activeFactory
        try {
            val factory = WorkerAlienHostFactory()
            expect(factory.backendName.isNotEmpty()).toBe(true)
            expect(factory.supportsNativeHtmlLabelFor).toBe(false)
            expect(factory.createContainer("box") != null).toBe(true)
            expect(factory.createContainer("box", "div") != null).toBe(true)
            expect(factory.createStyledContainer("box", "div") != null).toBe(true)
            expect(factory.createStyledComponent("comp", "span") != null).toBe(true)
            expect(factory.createText("p", "txt") != null).toBe(true)
            expect(factory.createImage() != null).toBe(true)
            expect(factory.createButton("btn") != null).toBe(true)
            expect(factory.createStyledButton("sbtn") != null).toBe(true)
            expect(factory.createDropdown() != null).toBe(true)
            expect(factory.createTextInput(false) != null).toBe(true)
            expect(factory.createStyledTextInput(true, "ta") != null).toBe(true)
            expect(factory.createSelect() != null).toBe(true)
            expect(factory.createCheckbox(false, false) != null).toBe(true)
            expect(factory.createRangeSlider() != null).toBe(true)
            expect(factory.createTab(true) != null).toBe(true)
            expect(factory.createTabContainer() != null).toBe(true)
            expect(factory.createNavbar() != null).toBe(true)
            expect(factory.createBottomNavigationBar() != null).toBe(true)
            expect(factory.createProgressBar() != null).toBe(true)
            expect(factory.createSpinner() != null).toBe(true)
            expect(factory.createPopover() != null).toBe(true)
            expect(factory.createDialogWindow() != null).toBe(true)
            expect(factory.createMenuBar() != null).toBe(true)
            expect(factory.createMenu() != null).toBe(true)
            expect(factory.createMenuItem(true, false) != null).toBe(true)
            expect(factory.createContextMenu() != null).toBe(true)
            expect(factory.createDockWorkspace() != null).toBe(true)
            expect(factory.createDockArea() != null).toBe(true)
            expect(factory.createDockGroup() != null).toBe(true)
            expect(factory.createDockPanel() != null).toBe(true)
            expect(factory.createDockWindow() != null).toBe(true)
            expect(factory.createToolPalette() != null).toBe(true)
            expect(factory.createBookContainer() != null).toBe(true)
            expect(factory.createScrollView() != null).toBe(true)
            expect(factory.createDivider() != null).toBe(true)
            expect(factory.createMarkdownView() != null).toBe(true)
            expect(factory.createTable() != null).toBe(true)
            expect(factory.createLazyList() != null).toBe(true)
            expect(factory.createLazyGrid() != null).toBe(true)
            expect(factory.createTreeView() != null).toBe(true)
            expect(factory.createUiThreadDispatcher() != null).toBe(true)
            expect(factory.createUiTimerScheduler() != null).toBe(true)
            expect(factory.createAnimationScheduler() != null).toBe(true)
            expect(factory.createPreferenceStore("wv-test") != null).toBe(true)
            expect(factory.createConfigDirectory("wv-test", "cfg") != null).toBe(true)
            expect(factory.createCacheDirectory("wv-test", "cache") != null).toBe(true)
            expect(factory.createDatabase("wv-test", null, 1) != null).toBe(true)
            expect(factory.createResourceResolver() != null).toBe(true)

            val unsupported = listOf<() -> Any>(
                { factory.createApplication() },
                { factory.createWindow() },
                { factory.createFileBrowserDialog() },
                { factory.createStandardDialogs() },
                { factory.createPermissionManager() },
                { factory.createSystemTray() },
                { factory.createNetworkMonitor() }
            )
            for (fn in unsupported) {
                var threw = false
                try { fn() } catch (_: UnsupportedBackendCapabilityException) { threw = true }
                expect(threw).toBe(true)
            }
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }

    it("webDomElementFormControlsShadowDomAndCompiledSelectorMatcherEdgeCases") {
        val doc = WebDomDocument("https://dom.test/")
        val html = doc.createElement("html")
        val body = doc.createElement("body")
        doc.appendChild(html)
        html.appendChild(body)

        val fs = doc.createElement("fieldset").apply { setAttribute("disabled", "") }
        val legend = doc.createElement("legend")
        val legendInput = doc.createElement("input").apply { setAttribute("type", "text"); setAttribute("required", "") }
        val disabledInput = doc.createElement("input").apply { setAttribute("type", "email"); setAttribute("value", "bad-email") }
        legend.appendChild(legendInput)
        fs.appendChild(legend)
        fs.appendChild(disabledInput)
        body.appendChild(fs)

        expect(legendInput.isEffectivelyDisabled()).toBe(false)
        expect(disabledInput.isEffectivelyDisabled()).toBe(true)

        val select = doc.createElement("select")
        val opt1 = doc.createElement("option").apply { setAttribute("value", "a"); textContent = "A" }
        val opt2 = doc.createElement("option").apply { setAttribute("value", "b"); textContent = "B" }
        select.appendChild(opt1)
        select.appendChild(opt2)
        body.appendChild(select)
        expect(select.inputType).toBe("select-one")
        select.value = "b"
        expect(opt2.checked).toBe(true)
        opt1.checked = true
        expect(opt2.checked).toBe(false)
        select.resetFormControl()

        val ta = doc.createElement("textarea").apply { defaultValue = "init" }
        ta.value = "edited"
        expect(ta.value).toBe("edited")
        ta.resetFormControl()
        expect(ta.value).toBe("init")

        val btn = doc.createElement("button")
        expect(btn.inputType).toBe("submit")
        btn.setPluginAttachment("k", "v")
        expect(btn.getPluginAttachment("k")).toBe("v")
        expect(btn.removePluginAttachment("k")).toBe("v")

        // Shadow DOM validation
        val host = doc.createElement("div")
        body.appendChild(host)
        val sr = host.attachShadow("open")
        expect(sr.mode).toBe("open")
        var invalidMode = false
        try { doc.createElement("div").attachShadow("bad") } catch (_: IllegalArgumentException) { invalidMode = true }
        expect(invalidMode).toBe(true)

        // Compiled selector matching across combinators, attrs, pseudo-classes, :nth-child(of ...), :has(...)
        val listWrap = doc.createElement("div").apply { id = "wrap"; setAttribute("data-tags", "alpha beta"); setAttribute("lang", "en-US") }
        val item1 = doc.createElement("span").apply { className = "row active"; setAttribute("data-code", "pre-mid-end") }
        val item2 = doc.createElement("span").apply { className = "row"; setAttribute("data-code", "other") }
        val tail = doc.createElement("b")
        val link = doc.createElement("a").apply { setAttribute("href", "https://dom.test/") }
        val emptyDiv = doc.createElement("div")
        listWrap.appendChild(item1)
        listWrap.appendChild(item2)
        listWrap.appendChild(tail)
        listWrap.appendChild(link)
        listWrap.appendChild(emptyDiv)
        body.appendChild(listWrap)

        item1.isHoveredState = true
        item1.isActiveState = true
        doc.activeElement = item1

        fun matchesCompiled(el: WebDomElement, selText: String, scope: WebDomElement? = null): Boolean {
            val sels = WebCssStylesheetCompiler.compileSelectorList(selText)
            return WebDomSelectorMatcher.matchesCompiledList(el, sels, scope)
        }

        expect(matchesCompiled(html, ":root")).toBe(true)
        expect(matchesCompiled(listWrap, ":scope", listWrap)).toBe(true)
        expect(matchesCompiled(emptyDiv, ":empty")).toBe(true)
        expect(matchesCompiled(item1, "div#wrap > span.row.active:hover:active:focus")).toBe(true)
        expect(matchesCompiled(listWrap, "div:focus-within")).toBe(true)
        expect(matchesCompiled(item2, "span.row + span.row")).toBe(true)
        expect(matchesCompiled(tail, "span.active ~ b")).toBe(true)
        expect(matchesCompiled(link, "a:link:first-of-type:last-of-type:only-of-type")).toBe(true)
        expect(matchesCompiled(listWrap, "[data-tags~=\"beta\"][lang|=\"en\"]")).toBe(true)
        expect(matchesCompiled(item1, "[data-code^=\"pre\"][data-code$=\"end\"][data-code*=\"-mid-\"]")).toBe(true)
        expect(matchesCompiled(item1, "span:nth-child(1 of .active)")).toBe(true)
        expect(matchesCompiled(listWrap, "div:has(> span.active)")).toBe(true)
        expect(matchesCompiled(item1, "span:has(+ span)")).toBe(true)
        expect(matchesCompiled(item1, "span:has(~ b)")).toBe(true)
        expect(matchesCompiled(legendInput, "input:enabled:required:invalid")).toBe(true)
        legendInput.value = "ok"
        expect(matchesCompiled(legendInput, "input:enabled:required:valid")).toBe(true)
        legendInput.setCustomValidity("bad")
        expect(matchesCompiled(legendInput, "input:invalid")).toBe(true)
        legendInput.setCustomValidity("")
        expect(matchesCompiled(disabledInput, "input:disabled:optional:valid")).toBe(true)
        expect(matchesCompiled(host, ":host")).toBe(true)

        val compiledRaw = WebDomSelectorMatcher.compileSelectorList("div#wrap > span.row")
        expect(WebDomSelectorMatcher.maxMatchingSpecificity(item1, compiledRaw) != null).toBe(true)
    }

    it("webAlienDocumentEngineComputesSvgMathMlTransformRectsAndEncodesCanvas") {
        val prevFactory = GenericUI.activeFactory
        SystemAlienBootstrap.install()
        AlienExtension.useSystemCanvasRenderer()
        val engine = WebAlienDocumentEngine(400, 300, WebViewResolvedCapabilities())
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body style="margin:0;padding:0;">
                  <div id="xform" style="width:100px;height:40px;transform:translate(10px, 5px) scale(2, 1) rotate(90deg);">x</div>
                  <svg id="svgRoot" width="200" height="100" viewBox="0 0 200 100" style="display:block;width:200px;height:100px;">
                    <g id="grp">
                      <circle id="c" cx="50" cy="50" r="20"/>
                      <ellipse id="e" cx="100" cy="50" rx="15" ry="10"/>
                      <rect id="r" x="10" y="10" width="30" height="20"/>
                      <line id="l" x1="0" y1="0" x2="40" y2="20"/>
                      <polygon id="pg" points="10,10 50,10 30,40"/>
                      <path id="pt" d="M 5 5 L 25 35"/>
                      <text id="tx" x="10" y="30" font-size="12">Hi</text>
                    </g>
                  </svg>
                  <math id="m"><mfrac id="mf"><mi id="mi1">a</mi><mi id="mi2">b</mi></mfrac></math>
                  <canvas id="cnv" width="16" height="16"></canvas>
                </body>
                </html>
                """.trimIndent()
            engine.replaceDocument(
                WebDomHtmlParser.toWebDomDocument(
                    DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                    "https://engine-depth.test/"
                )
            )
            engine.renderAndConsumeDirtyTiles(fullFrame = true)

            val doc = engine.document
            val xformRect = engine.computeDomRect(doc.getElementById("xform")!!)
            expect(xformRect.width > 0.0 && xformRect.height > 0.0).toBe(true)

            for (svgId in listOf("grp", "c", "e", "r", "l", "pg", "pt", "tx")) {
                val sr = engine.computeDomRect(doc.getElementById(svgId)!!)
                expect(sr.width > 0.0 && sr.height > 0.0).toBe(true)
            }
            val mfRect = engine.computeDomRect(doc.getElementById("mf")!!)
            expect(mfRect.width >= 0.0).toBe(true)

            val cnv = doc.getElementById("cnv")!!
            val ctx2d = engine.ensureCanvas2DContext(cnv)
            expect(ctx2d != null).toBe(true)
            expect(engine.encodeCanvasBytes(cnv, "image/png").second).toBe("image/png")
            expect(engine.encodeCanvasBytes(cnv, "image/webp").second).toBe("image/webp")
            expect(engine.encodeCanvasBytes(cnv, "image/jpeg", 0.8f).second).toBe("image/jpeg")
            expect(engine.canvasToDataUrl(cnv, "image/png").startsWith("data:image/png")).toBe(true)
            expect(engine.resolveCanvasBackingBuffer(cnv) != null).toBe(true)
            expect(engine.hitTestElements(20.0, 20.0).isNotEmpty()).toBe(true)
        } finally {
            engine.dispose()
            GenericUI.activeFactory = prevFactory
        }
    }
}

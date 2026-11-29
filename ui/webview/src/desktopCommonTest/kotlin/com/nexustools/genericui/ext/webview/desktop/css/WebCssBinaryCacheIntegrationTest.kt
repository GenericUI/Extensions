package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.ext.webview.WebPrecompiledUaStyleSheet
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCache
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCodec
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssEnumSchemaHash
import com.nexustools.genericui.ext.webview.desktop.dom.WebCssStyleSheetModel
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions

@JestSuite
val webCssBinaryCacheIntegrationSuite: JestSuiteNode = jestSuite("WebCssBinaryCacheIntegrationTest") {

    fun withTempCacheDir(block: (dir: String) -> Unit) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val base = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
        base.ensureDirectoryExists()
        val prefix = "${base.directoryPath.trimEnd('/', '\\')}${base.fileSeparator}guic-test-"
        val tempDir = KNode.fs.mkdtempSync(prefix)
        try {
            block(tempDir)
        } finally {
            KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
        }
    }

    it("coldMissThenWarmL1AndColdRestartL2HitsSkipCssReparse") {
        withTempCacheDir { dir ->
            val css = """
                :root { --accent: #ff5500; }
                .box {
                    width: 240px;
                    padding: 12px 18px;
                    color: var(--accent) !important;
                    background-color: #102030;
                }
            """.trimIndent()
            val url = "https://app.local/theme.css"

            val cache1 = WebCssBinaryCache(customDiskCacheDir = dir)
            val coldCompiled = cache1.getOrCompile(
                sourceUrl = url,
                cssText = css,
                etag = "\"v1\"",
                lastModified = "Mon, 01 Jan 2026 00:00:00 GMT"
            )
            expect(cache1.cssParseCount).toBe(1)
            expect(cache1.l1Hits).toBe(0)
            expect(cache1.l2Hits).toBe(0)
            expect(cache1.diskWrites).toBe(1)

            // Warm L1 hit
            val warmL1 = cache1.getOrCompile(sourceUrl = url, cssText = css)
            expect(cache1.cssParseCount).toBe(1)
            expect(cache1.l1Hits).toBe(1)
            expect(warmL1.rules).toEqual(coldCompiled.rules)

            // Fresh cache instance simulating worker process restart -> must hit L2 binary cache
            val cache2 = WebCssBinaryCache(customDiskCacheDir = dir)
            val warmL2 = cache2.getOrCompile(sourceUrl = url, cssText = css)
            expect(cache2.cssParseCount).toBe(0)
            expect(cache2.l1Hits).toBe(0)
            expect(cache2.l2Hits).toBe(1)
            expect(warmL2.rules).toEqual(coldCompiled.rules)
            val validators = cache2.getCachedHttpValidators(url)
            expect(validators?.first).toBe("\"v1\"")
        }
    }

    it("invalidatesOnImportHashChangeSelfHealsCorruptGuicAndEnforcesBoundedLru") {
        withTempCacheDir { dir ->
            var importedCss = ":root { --imp: #00aa44; }"
            val mainCss = "@import \"base.css\"; .card { color: var(--imp); }"
            val mainUrl = "https://app.local/main.css"

            fun resolveImp(spec: String, @Suppress("UNUSED_PARAMETER") base: String): Pair<WebCompiledImportRef, String>? {
                if (spec != "base.css") return null
                return WebCompiledImportRef(
                    resolvedUrl = "https://app.local/base.css",
                    contentSha256Hex = WebCssEnumSchemaHash.sha256Hex(importedCss.encodeToByteArray())
                ) to importedCss
            }

            fun validateImp(ref: WebCompiledImportRef): Boolean {
                return ref.contentSha256Hex == WebCssEnumSchemaHash.sha256Hex(importedCss.encodeToByteArray())
            }

            val cache = WebCssBinaryCache(customDiskCacheDir = dir, maxL1Entries = 2, maxDiskBytes = 1024L)
            cache.getOrCompile(mainUrl, mainCss, importResolver = ::resolveImp, importHashValidator = ::validateImp)
            expect(cache.cssParseCount).toBe(1)

            // Changing imported dependency hash invalidates cached entry
            importedCss = ":root { --imp: #aa0044; }"
            cache.getOrCompile(mainUrl, mainCss, importResolver = ::resolveImp, importHashValidator = ::validateImp)
            expect(cache.cssParseCount).toBe(2)

            // Corrupt the .guic file on disk and verify fresh cache rejects & self-heals
            val key = cache.computeCacheKey(mainUrl, WebCssEnumSchemaHash.sha256Hex(mainCss.encodeToByteArray()))
            val sep = if (dir.contains('\\')) '\\' else '/'
            val guicFile = "$dir$sep$key.guic"
            val bytes = KNode.fs.readFileSync(guicFile).toByteArray()
            bytes[WebCssBinaryCodec.HEADER_SIZE_BYTES + 1] = (bytes[WebCssBinaryCodec.HEADER_SIZE_BYTES + 1].toInt() xor 0xFF).toByte()
            KNode.fs.writeFileSync(guicFile, KNodeBuffer.wrap(bytes))

            val healedCache = WebCssBinaryCache(customDiskCacheDir = dir)
            healedCache.getOrCompile(mainUrl, mainCss, importResolver = ::resolveImp, importHashValidator = ::validateImp)
            expect(healedCache.corruptRejections).toBe(1)
            expect(healedCache.cssParseCount).toBe(1)

            // Bounded L1 + disk eviction check
            val lruCache = WebCssBinaryCache(customDiskCacheDir = dir, maxL1Entries = 2, maxDiskBytes = 900L)
            for (i in 1..6) {
                lruCache.getOrCompile("https://app.local/s$i.css", ".c$i { width: ${i * 10}px; }")
            }
            expect(lruCache.evictions > 0).toBe(true)
        }
    }

    it("njsEs6PreprocessorIsByteDeterministicAcrossRepeatedInvocations") {
        expect(NjsEs6Preprocessor.PREPROCESSOR_VERSION >= 1).toBe(true)
        val jsSource = """
            class Widget {
                constructor(opts = {}) {
                    this.opts = opts;
                }
                async render({ items = [], ...rest }) {
                    const out = [];
                    for (const [idx, item] of items.entries()) {
                        const label = item?.label ?? `row-${'$'}{idx}`;
                        out.push({ ...rest, label });
                    }
                    return await Promise.resolve(out);
                }
            }
        """.trimIndent()
        val first = NjsEs6Preprocessor.preprocess(jsSource)
        val second = NjsEs6Preprocessor.preprocess(jsSource)
        val third = NjsEs6Preprocessor.preprocess(jsSource)
        expect(second).toBe(first)
        expect(third).toBe(first)
    }

    it("engineResolvesTypedAuthorAndInlineStylesDirectlyWithoutParseInlineStyle") {
        withTempCacheDir { dir ->
            val doc = WebDomDocument("https://app.local/index.html")
            val htmlEl = doc.createElement("html")
            val headEl = doc.createElement("head")
            val bodyEl = doc.createElement("body")
            val cardEl = doc.createElement("div")
            cardEl.id = "card"
            cardEl.className = "panel"
            cardEl.setAttribute("style", "--accent: #ff5500; padding: 10px 20px; width: 320px;")
            bodyEl.appendChild(cardEl)
            htmlEl.appendChild(headEl)
            htmlEl.appendChild(bodyEl)
            doc.appendChild(htmlEl)

            val cssText = """
                body { background-color: #123456; color: #222222; }
                #card.panel {
                    color: var(--accent) !important;
                    background-color: #eeeeee;
                    border-radius: 6px;
                }
            """.trimIndent()
            doc.styleSheets.add(WebCssStyleSheetModel(href = "https://app.local/app.css", initialCss = cssText))

            val engine = WebAlienDocumentEngine(
                initialWidth = 800,
                initialHeight = 600,
                capabilities = WebViewResolvedCapabilities(),
                allowFileAccess = false,
                cssBinaryCache = WebCssBinaryCache(customDiskCacheDir = dir)
            )
            try {
                engine.replaceDocument(doc)
                engine.ensureLayoutSynced()

                // Wave 3 W3C isolation preserved
                expect(engine.session.insertApplicationStyleSheets).toBe(-1)
                expect(engine.session.styleSheets.first() === WebPrecompiledUaStyleSheet).toBe(true)

                // Typed ComputedStyle transferred directly to AlienWidgetNode & rootNode
                expect(engine.session.rootNode.authorComputedStyle?.backgroundColor).toEqual(RgbaColor(0x12, 0x34, 0x56, 255))
                val alienCard = cardEl.alienNode!!
                expect(alienCard.authorComputedStyle != null).toBe(true)
                expect(alienCard.authorComputedStyle!!.textColor).toEqual(RgbaColor(0xFF, 0x55, 0x00, 255))
                expect(alienCard.authorComputedStyle!!.backgroundColor).toEqual(RgbaColor(0xEE, 0xEE, 0xEE, 255))

                // Lazy computed map formatting still matches CSSOM queries cleanly
                val computed = engine.getComputedStyleMap(cardEl)
                expect(computed["color"]).toBe("rgb(255, 85, 0)")
                expect(computed["padding-top"]).toBe("10px")
                expect(computed["padding-left"]).toBe("20px")
                expect(engine.cssResolver.binaryCache.cssParseCount >= 1).toBe(true)
            } finally {
                engine.dispose()
            }
        }
    }
}

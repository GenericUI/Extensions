package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.ext.alien.AlienCssStyleResolver
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions
import kotlin.math.abs

@JestSuite
val webCssWave6LineHeightAndCacheSuite: JestSuiteNode = jestSuite("WebCssWave6LineHeightAndCacheTest") {

    fun withTempCacheDir(prefixName: String, block: (dir: String) -> Unit) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val base = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
        base.ensureDirectoryExists()
        val prefix = "${base.directoryPath.trimEnd('/', '\\')}${base.fileSeparator}$prefixName-"
        val tempDir = KNode.fs.mkdtempSync(prefix)
        try {
            block(tempDir)
        } finally {
            KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
        }
    }

    fun joinPath(dir: String, child: String): String {
        val sep = if (dir.contains('\\')) '\\' else '/'
        return "${dir.trimEnd('/', '\\')}$sep$child"
    }

    fun populateDummyGuicFiles(dir: String, count: Int, fileBytes: Int): List<String> {
        val payload = KNodeBuffer.wrap(ByteArray(fileBytes) { 0x47 })
        val paths = ArrayList<String>(count)
        for (i in 0 until count) {
            val filePath = joinPath(dir, "dummy_$i.guic")
            KNode.fs.writeFileSync(filePath, payload)
            paths.add(filePath)
        }
        return paths
    }

    it("lineHeightCalcWithLengthUnitsPreservesPxWhileUnitlessCalcRemainsMultiplier") {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                :root { --spacing: 0.25rem; }
                #px-lh { font-size: 12px; line-height: calc(var(--spacing) * 5); }
                #unitless-lh { font-size: 14px; line-height: calc(1.25 / 0.875); }
              </style>
            </head>
            <body>
              <div id="px-lh">Length line height</div>
              <div id="unitless-lh">Unitless line height</div>
            </body>
            </html>
        """.trimIndent()

        val engine = WebAlienDocumentEngine(
            initialWidth = 1280,
            initialHeight = 800,
            capabilities = WebViewResolvedCapabilities(),
            allowFileAccess = false
        )
        try {
            val directPx = engine.cssResolver.resolveCssValue(
                prop = "line-height",
                rawValue = "calc(var(--spacing) * 5)",
                scopeVars = mapOf("--spacing" to "0.25rem"),
                fontSizePx = 12f,
                rootFontSizePx = 16f,
                viewportWidth = 1280,
                viewportHeight = 800
            )
            expect(directPx).toBe("20px")

            val directUnitless = engine.cssResolver.resolveCssValue(
                prop = "line-height",
                rawValue = "calc(1.25 / 0.875)",
                scopeVars = emptyMap(),
                fontSizePx = 14f,
                rootFontSizePx = 16f,
                viewportWidth = 1280,
                viewportHeight = 800
            )
            expect(directUnitless).toBe("1.429")

            val doc = WebDomHtmlParser.toWebDomDocument(
                DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
                "https://wave6-lh.test/"
            )
            engine.replaceDocument(doc)
            engine.ensureLayoutSynced()

            val pxEl = doc.getElementById("px-lh")!!
            expect(engine.getComputedStyleMap(pxEl)["line-height"]).toBe("20px")
            val pxAlienStyle = AlienCssStyleResolver.resolve(pxEl.alienNode!!)
            expect(pxAlienStyle.lineHeightPx).toBe(20f)
            expect(pxAlienStyle.lineHeightMultiplier).toBeNull()

            val unitlessEl = doc.getElementById("unitless-lh")!!
            val unitlessAlienStyle = AlienCssStyleResolver.resolve(unitlessEl.alienNode!!)
            expect(unitlessAlienStyle.lineHeightMultiplier != null).toBe(true)
            expect(abs(unitlessAlienStyle.lineHeightMultiplier!! - 1.429f) < 0.002f).toBe(true)
            expect(unitlessAlienStyle.lineHeightPx != null).toBe(true)
            expect(abs(unitlessAlienStyle.lineHeightPx!! - (1.429f * 14f)) < 0.05f).toBe(true)
        } finally {
            engine.dispose()
        }
    }

    it("incrementalBatchedIndexingBoundsFirstWriteAndCompletesAcrossSubsequentWrites") {
        withTempCacheDir("w6-guic-180") { dir ->
            val dummyPaths = populateDummyGuicFiles(dir, count = 180, fileBytes = 100)
            val cache = WebCssBinaryCache(
                customDiskCacheDir = dir,
                maxL1Entries = 4,
                maxDiskBytes = 10_000L
            )

            cache.getOrCompile("https://wave6.local/s1.css", ".c1 { width: 100px; }")
            expect(cache.diskWrites).toBe(1)
            expect(cache.diskIndexLoaded).toBe(false)
            expect(cache.indexedDiskEntryCount <= 33).toBe(true)
            expect(cache.indexedDiskEntryCount >= 1).toBe(true)
            expect(cache.evictions).toBe(0)

            for (i in 2..6) {
                cache.getOrCompile("https://wave6.local/s$i.css", ".c$i { width: ${i * 100}px; }")
            }
            expect(cache.diskWrites).toBe(6)
            expect(cache.diskIndexLoaded).toBe(true)
            expect(cache.evictions > 0).toBe(true)

            val remainingDummyCount = dummyPaths.count { KNode.fs.existsSync(it) }
            expect(remainingDummyCount < dummyPaths.size).toBe(true)

            cache.clearMemoryCache()
            cache.getOrCompile("https://wave6.local/s6.css", ".c6 { width: 600px; }")
            expect(cache.l2Hits).toBe(1)
        }
    }

    it("smallDirectoryExceedingBudgetImmediatelyIndexesAndEvictsOnFirstWrite") {
        withTempCacheDir("w6-guic-5") { dir ->
            val dummyPaths = populateDummyGuicFiles(dir, count = 5, fileBytes = 500)
            val cache = WebCssBinaryCache(
                customDiskCacheDir = dir,
                maxL1Entries = 4,
                maxDiskBytes = 1_200L
            )

            cache.getOrCompile("https://wave6.local/small.css", ".small { width: 42px; }")

            expect(cache.diskWrites).toBe(1)
            expect(cache.diskIndexLoaded).toBe(true)
            expect(cache.evictions > 0).toBe(true)

            val remainingDummyCount = dummyPaths.count { KNode.fs.existsSync(it) }
            expect(remainingDummyCount <= 2).toBe(true)

            cache.clearMemoryCache()
            cache.getOrCompile("https://wave6.local/small.css", ".small { width: 42px; }")
            expect(cache.l2Hits).toBe(1)
            expect(cache.cssParseCount).toBe(1)
        }
    }
}

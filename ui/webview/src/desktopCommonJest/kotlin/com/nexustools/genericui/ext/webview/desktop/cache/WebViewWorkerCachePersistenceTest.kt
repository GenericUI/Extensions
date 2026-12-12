package com.nexustools.genericui.ext.webview.desktop.cache

import com.nexustools.genericui.ext.webview.desktop.NjsPlatformCompilerBootstrap
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCache
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.compiler.cache.NjsCodeRelocation
import com.nexustools.njs.compiler.cache.NjsCompilationCache
import com.nexustools.njs.compiler.cache.NjsCompilationCacheKey
import com.nexustools.njs.compiler.cache.NjsNativeCodeCacheArtifact
import com.nexustools.njs.compiler.cache.NjsRelocationKind
import com.nexustools.njs.compiler.cache.NjsSha256Hasher
import com.nexustools.njs.compiler.cache.NjsSymbolicShapeDescriptor

@JestSuite
val webViewWorkerCachePersistenceSuite: JestSuiteNode = jestSuite("WebViewWorkerCachePersistenceTest") {

    fun withTempDir(prefixName: String, block: (dir: String) -> Unit) {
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

    fun withCleanNjsCompilerState(block: () -> Unit) {
        val prevCache = RuntimeCompiler.compilationCache
        val prevAbi = RuntimeCompiler.activeBackendAbiVersion
        try {
            RuntimeCompiler.stats.reset()
            block()
        } finally {
            RuntimeCompiler.compilationCache = prevCache
            RuntimeCompiler.activeBackendAbiVersion = prevAbi
            NjsPlatformCompilerBootstrap.ensureInitialized(prevCache)
            RuntimeCompiler.stats.reset()
        }
    }

    fun newRuntime(cache: NjsCompilationCache): WebViewWorkerRuntime {
        return WebViewWorkerRuntime(
            initialWidth = 320,
            initialHeight = 240,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = { },
            onHostBridgeCall = { _, _ -> "" },
            njsCompilationCache = cache
        )
    }

    it("njsEs6PreprocessorDeterministicHashingAndVersionScopedCacheKeys") {
        withTempDir("njs-pre-key") { dir ->
            val rawEs6 = """
                class Multiplier {
                    constructor(factor = 3) {
                        this.factor = factor;
                    }
                    compute(base) {
                        return base * this.factor;
                    }
                }
                const fn = (x) => `val=${'$'}{new Multiplier(4).compute(x)}`;
                fn(7);
            """.trimIndent()

            val pass1 = NjsEs6Preprocessor.preprocess(rawEs6)
            val pass2 = NjsEs6Preprocessor.preprocess(rawEs6)
            expect(pass2).toBe(pass1)
            expect(NjsSha256Hasher.sha256Hex(pass2)).toBe(NjsSha256Hasher.sha256Hex(pass1))

            val key = NjsCompilationCacheKey(
                sourceSha256Hex = NjsSha256Hasher.sha256Hex(pass1),
                canonicalUrl = "https://app.local/widget.js",
                inFunction = false,
                isNodeModule = false,
                engineAbiVersion = 1L
            )
            val cacheV1 = WebViewDiskNjsCompilationCache(customDiskCacheRoot = dir, preprocessorVersion = 1)
            val cacheV2 = WebViewDiskNjsCompilationCache(customDiskCacheRoot = dir, preprocessorVersion = 2)
            expect(cacheV1.computeFileKey(key) != cacheV2.computeFileKey(key)).toBe(true)
        }
    }

    it("persistsBinaryCssAndNjsCompilationAcrossWorkerRuntimeRestarts") {
        withTempDir("wv-persist") { dir ->
            val sep = if (dir.contains('\\')) '\\' else '/'
            val cssDir = "$dir${sep}css-bin-v1"
            val njsDir = "$dir${sep}njs-cache"

            // 1. GUIC v1 Binary CSS persistence across fresh cache instances
            val cssText = """
                :root { --bg: #0f172a; --fg: #38bdf8; }
                .hero { width: 280px; padding: 12px; color: var(--fg); background-color: var(--bg); }
            """.trimIndent()
            val cssCache1 = WebCssBinaryCache(customDiskCacheDir = cssDir)
            val compiledCss1 = cssCache1.getOrCompile("https://app.local/site.css", cssText, etag = "\"css-v1\"")
            expect(cssCache1.cssParseCount).toBe(1)
            expect(cssCache1.diskWrites).toBe(1)

            val cssCache2 = WebCssBinaryCache(customDiskCacheDir = cssDir)
            val compiledCss2 = cssCache2.getOrCompile("https://app.local/site.css", cssText)
            expect(cssCache2.cssParseCount).toBe(0)
            expect(cssCache2.l2Hits).toBe(1)
            expect(compiledCss2.rules).toEqual(compiledCss1.rules)

            // 2. NJS Compilation Cache persistence across fresh WebViewWorkerRuntime + fresh cache restarts
            withCleanNjsCompilerState {
                val html = """
                    <!DOCTYPE html>
                    <html>
                    <head>
                      <style>.card { width: 200px; background-color: #112233; }</style>
                    </head>
                    <body>
                      <div id="out" class="card">init</div>
                      <script>
                        class Stepper {
                          constructor(seed = 5) {
                            this.seed = seed;
                          }
                          sumRange(limit) {
                            let acc = this.seed;
                            for (let i = 0; i < limit; i++) {
                              acc += (i % 7);
                            }
                            return acc;
                          }
                        }
                        const stepper = new Stepper(10);
                        window.__runBench = (n) => `sum=${'$'}{stepper.sumRange(n)}`;
                        document.getElementById('out').textContent = window.__runBench(400);
                      </script>
                    </body>
                    </html>
                """.trimIndent()
                val evalExpr = "window.__runBench(400)"

                val njsCache1 = WebViewDiskNjsCompilationCache(customDiskCacheRoot = njsDir)
                val rt1 = newRuntime(njsCache1)
                val firstEval: String?
                try {
                    rt1.loadHtml(html, "https://app.local/index.html")
                    val (hasRes1, res1) = rt1.evaluateJavaScript(evalExpr)
                    expect(hasRes1).toBe(true)
                    expect(res1).toBe("sum=1207")
                    firstEval = res1
                    expect(RuntimeCompiler.stats.parseCount >= 1L).toBe(true)
                } finally {
                    rt1.dispose()
                }

                // Cold worker restart: brand-new cache instance (empty L1) + brand-new WebViewWorkerRuntime
                RuntimeCompiler.stats.reset()
                val njsCache2 = WebViewDiskNjsCompilationCache(customDiskCacheRoot = njsDir)
                val rt2 = newRuntime(njsCache2)
                try {
                    rt2.loadHtml(html, "https://app.local/index.html")
                    val (hasRes2, res2) = rt2.evaluateJavaScript(evalExpr)
                    expect(hasRes2).toBe(true)
                    expect(res2).toBe(firstEval)

                    if (NjsPlatformCompilerBootstrap.activeEngineName() == "JavaTranspiler") {
                        expect(njsCache2.l2Hits >= 2).toBe(true)
                        expect(RuntimeCompiler.stats.parseCount).toBe(0L)
                        expect(RuntimeCompiler.stats.javacCount).toBe(0L)
                    } else if (njsCache1.diskWrites > 0) {
                        expect(njsCache2.l2Hits >= 1).toBe(true)
                        expect(RuntimeCompiler.stats.parseCount).toBe(0L)
                        expect(RuntimeCompiler.stats.jitCompileCount).toBe(0L)
                    }
                } finally {
                    rt2.dispose()
                }
            }
        }
    }

    it("nativeArtifactDiskRoundTripCorruptRejectionAndBoundedLruEviction") {
        withTempDir("njs-nat-lru") { dir ->
            val sha = NjsSha256Hasher.sha256Hex("function hot(n) { return n * 2; }")
            val key = NjsCompilationCacheKey(
                sourceSha256Hex = sha,
                canonicalUrl = "https://app.local/hot.js",
                inFunction = false,
                isNodeModule = false,
                engineAbiVersion = 42L
            )
            val artifact = NjsNativeCodeCacheArtifact(
                sourceSha256Hex = sha,
                cpuArch = 1,
                osAbi = 1,
                pointerWidth = 8,
                requiredCpuFeatures = 3,
                njsRuntimeAbiHash = 0x123456789ABCDEF0L,
                unitCount = 2,
                ignitionSectionBytes = byteArrayOf(1, 2, 3, 4),
                feedbackSectionBytes = byteArrayOf(5, 6),
                nativeSectionBytes = byteArrayOf(0x48, 0x89.toByte(), 0xE5.toByte(), 0xC3.toByte()),
                symbolicShapes = listOf(NjsSymbolicShapeDescriptor(1, listOf("x", "y"), "Object")),
                relocations = listOf(NjsCodeRelocation(0, NjsRelocationKind.ABS64_RUNTIME_HELPER, 7, 16L)),
                rawPayload = byteArrayOf(9, 8, 7)
            )

            val cache1 = WebViewDiskNjsCompilationCache(customDiskCacheRoot = dir, maxL1Entries = 4)
            cache1.putNativeArtifact(key, artifact)
            expect(cache1.diskWrites).toBe(1)

            // Fresh cache instance loads from njs-native-v1/<arch>_<abi>/*.njscnat
            val cache2 = WebViewDiskNjsCompilationCache(customDiskCacheRoot = dir, maxL1Entries = 4)
            val loaded = cache2.getNativeArtifact(key)
            expect(loaded != null).toBe(true)
            expect(cache2.l2Hits).toBe(1)
            expect(loaded!!.sourceSha256Hex).toBe(artifact.sourceSha256Hex)
            expect(loaded.ignitionSectionBytes.contentEquals(artifact.ignitionSectionBytes)).toBe(true)
            expect(loaded.nativeSectionBytes.contentEquals(artifact.nativeSectionBytes)).toBe(true)
            expect(loaded.symbolicShapes).toEqual(artifact.symbolicShapes)
            expect(loaded.relocations).toEqual(artifact.relocations)

            // Corrupt the .njscnat file on disk and verify rejection
            val archDir = cache2.nativeCacheDirectoryPath(1, 1)!!
            val sep = if (archDir.contains('\\')) '\\' else '/'
            val fileKey = cache2.computeFileKey(key)
            val natPath = "$archDir$sep$fileKey.njscnat"
            val diskBytes = KNode.fs.readFileSync(natPath).toByteArray()
            diskBytes[12] = (diskBytes[12].toInt() xor 0xFF).toByte()
            KNode.fs.writeFileSync(natPath, KNodeBuffer.wrap(diskBytes))

            val cache3 = WebViewDiskNjsCompilationCache(customDiskCacheRoot = dir)
            expect(cache3.getNativeArtifact(key)).toBeNull()
            expect(cache3.corruptRejections).toBe(1)

            // Bounded L1 + L2 LRU eviction
            val tinyCache = WebViewDiskNjsCompilationCache(
                customDiskCacheRoot = "$dir${sep}tiny",
                maxL1Entries = 2,
                maxDiskBytes = 300L
            )
            for (i in 1..6) {
                val itemSha = NjsSha256Hasher.sha256Hex("let k$i = $i;")
                val itemKey = NjsCompilationCacheKey(itemSha, "https://app.local/s$i.js", false, false, 1L)
                tinyCache.putNativeArtifact(
                    itemKey,
                    artifact.copy(sourceSha256Hex = itemSha, nativeSectionBytes = ByteArray(120) { i.toByte() })
                )
            }
            expect(tinyCache.evictions > 0).toBe(true)
        }
    }
}

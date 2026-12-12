package com.nexustools.genericui.ext.webview.desktop.cache

import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsMkdirOptions
import com.nexustools.knode.model.KNodeFsRmOptions
import com.nexustools.njs.compiler.cache.NjsCompilationCacheKey
import com.nexustools.njs.compiler.cache.NjsJvmClassCacheArtifact
import com.nexustools.njs.compiler.cache.NjsSha256Hasher
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException

@JestSuite
val webViewDiskCacheColdStartWave5Suite: JestSuiteNode = jestSuite("WebViewDiskCacheColdStartWave5Test") {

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

    fun joinPath(dir: String, child: String): String {
        val sep = if (dir.contains('\\')) '\\' else '/'
        return "${dir.trimEnd('/', '\\')}$sep$child"
    }

    fun makeDummyJvmArtifact(seed: String): Pair<NjsCompilationCacheKey, NjsJvmClassCacheArtifact> {
        val sha = NjsSha256Hasher.sha256Hex("function fn_$seed() { return '$seed'; }")
        val key = NjsCompilationCacheKey(
            sourceSha256Hex = sha,
            canonicalUrl = "https://wave5.local/$seed.js",
            inFunction = false,
            isNodeModule = false,
            engineAbiVersion = 1L
        )
        val artifact = NjsJvmClassCacheArtifact(
            sourceSha256Hex = sha,
            entryClassName = "Script_$seed",
            minJvmClassMajor = 52,
            njsRuntimeAbiHash = 0x1122334455667788L,
            classes = mapOf("Script_$seed" to ByteArray(16) { idx -> (idx + seed.hashCode()).toByte() })
        )
        return key to artifact
    }

    fun populateDummyJvmFiles(cache: WebViewDiskNjsCompilationCache, count: Int, fileBytes: Int): List<String> {
        val jvmDir = cache.jvmCacheDirectoryPath()!!
        if (!KNode.fs.existsSync(jvmDir)) {
            KNode.fs.mkdirSync(jvmDir, KNodeFsMkdirOptions(recursive = true))
        }
        val payload = KNodeBuffer.wrap(ByteArray(fileBytes) { 0x5A })
        val paths = ArrayList<String>(count)
        for (i in 0 until count) {
            val filePath = joinPath(jvmDir, "dummy_$i.njscjvm")
            KNode.fs.writeFileSync(filePath, payload)
            paths.add(filePath)
        }
        return paths
    }

    it("incrementalBatchedIndexingSkipsColdStartFullScanAndEvictsAfterIndexingCompletes") {
        withTempDir("w5-batch-320") { dir ->
            val cache = WebViewDiskNjsCompilationCache(
                customDiskCacheRoot = dir,
                maxL1Entries = 4,
                maxDiskBytes = 10_000L
            )
            val dummyPaths = populateDummyJvmFiles(cache, count = 320, fileBytes = 100)

            val (key1, artifact1) = makeDummyJvmArtifact("one")
            cache.putJvmArtifact(key1, artifact1)

            expect(cache.diskWrites).toBe(1)
            expect(cache.diskIndexLoaded).toBe(false)
            expect(cache.indexedDiskEntryCount <= 16).toBe(true)
            expect(cache.indexedDiskEntryCount >= 1).toBe(true)
            expect(cache.evictions).toBe(0)

            var step = 2
            var lastKey = key1
            while (!cache.diskIndexLoaded && step <= 16) {
                val (k, a) = makeDummyJvmArtifact("put_$step")
                cache.putJvmArtifact(k, a)
                lastKey = k
                step++
            }

            expect(cache.diskIndexLoaded).toBe(true)
            expect(cache.evictions > 0).toBe(true)

            val remainingDummyCount = dummyPaths.count { KNode.fs.existsSync(it) }
            expect(remainingDummyCount < dummyPaths.size).toBe(true)

            cache.clearMemoryCache()
            expect(cache.getJvmArtifact(lastKey) != null).toBe(true)
        }
    }

    it("smallDirectoryExceedingBudgetTriggersImmediateDeterministicEvictionOnFirstPut") {
        withTempDir("w5-small-5") { dir ->
            val cache = WebViewDiskNjsCompilationCache(
                customDiskCacheRoot = dir,
                maxL1Entries = 4,
                maxDiskBytes = 1_200L
            )
            val dummyPaths = populateDummyJvmFiles(cache, count = 5, fileBytes = 500)

            val (key1, artifact1) = makeDummyJvmArtifact("small_one")
            cache.putJvmArtifact(key1, artifact1)

            expect(cache.diskWrites).toBe(1)
            expect(cache.diskIndexLoaded).toBe(true)
            expect(cache.evictions > 0).toBe(true)

            val remainingDummyCount = dummyPaths.count { KNode.fs.existsSync(it) }
            expect(remainingDummyCount <= 2).toBe(true)

            cache.clearMemoryCache()
            expect(cache.getJvmArtifact(key1) != null).toBe(true)
        }
    }

    it("wrappedExecutionBudgetExceededExceptionDuringScriptOrAsyncTimerDoesNotTriggerJsError") {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        val consoleMessages = ArrayList<Pair<String, String>>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 320,
            initialHeight = 240,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = null,
            onConsoleMessage = { level, message, _, _ -> consoleMessages.add(level to message) },
            onJavaScriptError = { err -> jsErrors.add(err) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = { },
            onHostBridgeCall = { name, _ ->
                when (name) {
                    "throwWrappedRuntime" -> throw RuntimeException(
                        "Wrapped runtime budget failure",
                        NjsExecutionBudgetExceededException("budget exceeded")
                    )
                    "throwWrappedJavaException" -> throw JSError.JavaException(
                        "Error",
                        "Wrapped JS budget failure",
                        NjsExecutionBudgetExceededException("budget exceeded")
                    )
                    else -> ""
                }
            },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
        )
        try {
            // 1. Wrapped RuntimeException(NjsExecutionBudgetExceededException) during <script> load
            runtime.loadHtml(
                "<!DOCTYPE html><html><body><script>window.genericUi.callCommunicationFunction('throwWrappedRuntime', '');</script></body></html>",
                "https://budget.test/script-runtime"
            )
            expect(jsErrors.isEmpty()).toBe(true)
            expect(consoleMessages.any { it.first == "warn" }).toBe(true)

            // 2. Wrapped JSError.JavaException(NjsExecutionBudgetExceededException) during async timer
            consoleMessages.clear()
            runtime.loadHtml(
                "<!DOCTYPE html><html><body><script>setTimeout(function() { window.genericUi.callCommunicationFunction('throwWrappedJavaException', ''); }, 0);</script></body></html>",
                "https://budget.test/timer-jserror"
            )
            runtime.stepPeriodicTick(explicitDeltaMs = 16f)
            expect(jsErrors.isEmpty()).toBe(true)
            expect(consoleMessages.any { it.first == "warn" && it.second.contains("budget", ignoreCase = true) }).toBe(true)

            // 3. Wrapped RuntimeException(NjsExecutionBudgetExceededException) during async timer
            consoleMessages.clear()
            runtime.loadHtml(
                "<!DOCTYPE html><html><body><script>setTimeout(function() { window.genericUi.callCommunicationFunction('throwWrappedRuntime', ''); }, 0);</script></body></html>",
                "https://budget.test/timer-runtime"
            )
            runtime.stepPeriodicTick(explicitDeltaMs = 16f)
            expect(jsErrors.isEmpty()).toBe(true)
            expect(consoleMessages.any { it.first == "warn" && it.second.contains("budget", ignoreCase = true) }).toBe(true)

            // 4. Negative control: normal JS error still triggers onJavaScriptError
            runtime.loadHtml(
                "<!DOCTYPE html><html><body><script>throw new Error('real-unhandled-error');</script></body></html>",
                "https://budget.test/real-error"
            )
            expect(jsErrors.isNotEmpty()).toBe(true)
        } finally {
            runtime.dispose()
        }
    }
}

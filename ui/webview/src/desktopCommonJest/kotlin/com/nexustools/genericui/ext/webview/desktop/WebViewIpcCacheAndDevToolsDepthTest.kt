@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.system.SystemAlienBootstrap
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostFramebuffer
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewIpcPacketTypes
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewRuntimeConfigResolver
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.model.KNodeFsRmOptions
import com.nexustools.njs.compiler.cache.NjsCodeRelocation
import com.nexustools.njs.compiler.cache.NjsCompilationCacheKey
import com.nexustools.njs.compiler.cache.NjsJvmClassCacheArtifact
import com.nexustools.njs.compiler.cache.NjsNativeCodeCacheArtifact
import com.nexustools.njs.compiler.cache.NjsRelocationKind
import com.nexustools.njs.compiler.cache.NjsSha256Hasher
import com.nexustools.njs.compiler.cache.NjsSymbolicShapeDescriptor
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

@JestSuite
val webViewIpcCacheAndDevToolsDepthSuite: JestSuiteNode = jestSuite("WebViewIpcCacheAndDevToolsDepthTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
    }

    fun withTempDir(prefixName: String, block: (String) -> Unit) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val base = WorkerPlatformServices.createCacheDirectory("GenericUI", "webview-cache")
        base.ensureDirectoryExists()
        val sep = base.fileSeparator
        val prefix = "${base.directoryPath.trimEnd('/', '\\')}$sep$prefixName-"
        val tempDir = KNode.fs.mkdtempSync(prefix)
        try {
            block(tempDir)
        } finally {
            KNode.fs.rmSync(tempDir, KNodeFsRmOptions(recursive = true, force = true))
        }
    }

    it("WebViewIpcPacketTypes and IpcPacket BinaryValue round-trip all command and event types") {
        val allTypes = listOf(
            WebViewIpcPacketTypes.CMD_INIT,
            WebViewIpcPacketTypes.CMD_LOAD_URL,
            WebViewIpcPacketTypes.CMD_LOAD_HTML,
            WebViewIpcPacketTypes.CMD_RELOAD,
            WebViewIpcPacketTypes.CMD_STOP_LOADING,
            WebViewIpcPacketTypes.CMD_GO_BACK,
            WebViewIpcPacketTypes.CMD_GO_FORWARD,
            WebViewIpcPacketTypes.CMD_EVALUATE_JS,
            WebViewIpcPacketTypes.CMD_CALL_COMM_FN,
            WebViewIpcPacketTypes.CMD_POST_MESSAGE,
            WebViewIpcPacketTypes.CMD_REGISTER_BRIDGE_FN,
            WebViewIpcPacketTypes.CMD_UNREGISTER_BRIDGE_FN,
            WebViewIpcPacketTypes.CMD_RESIZE,
            WebViewIpcPacketTypes.CMD_POINTER_EVENT,
            WebViewIpcPacketTypes.CMD_WHEEL_EVENT,
            WebViewIpcPacketTypes.CMD_KEY_EVENT,
            WebViewIpcPacketTypes.CMD_FOCUS_EVENT,
            WebViewIpcPacketTypes.CMD_TICK,
            WebViewIpcPacketTypes.CMD_REQUEST_FRAME,
            WebViewIpcPacketTypes.CMD_PING,
            WebViewIpcPacketTypes.CMD_SHUTDOWN,
            WebViewIpcPacketTypes.CMD_DEVTOOLS_ATTACH,
            WebViewIpcPacketTypes.CMD_DEVTOOLS_COMMAND,
            WebViewIpcPacketTypes.CMD_CONTEXT_MENU_HIT_TEST,
            WebViewIpcPacketTypes.RES_BRIDGE_CALL,
            WebViewIpcPacketTypes.RES_OK,
            WebViewIpcPacketTypes.RES_ERROR,
            WebViewIpcPacketTypes.RES_DEVTOOLS_RESULT,
            WebViewIpcPacketTypes.RES_CONTEXT_MENU_HIT_TEST,
            WebViewIpcPacketTypes.EVT_READY,
            WebViewIpcPacketTypes.EVT_FRAME_TILES,
            WebViewIpcPacketTypes.EVT_PAGE_FINISHED,
            WebViewIpcPacketTypes.EVT_LOADING_CHANGED,
            WebViewIpcPacketTypes.EVT_TITLE_CHANGED,
            WebViewIpcPacketTypes.EVT_FAVICON_CHANGED,
            WebViewIpcPacketTypes.EVT_WEB_MESSAGE,
            WebViewIpcPacketTypes.EVT_CONSOLE_MESSAGE,
            WebViewIpcPacketTypes.EVT_JS_ERROR,
            WebViewIpcPacketTypes.EVT_BRIDGE_CALL,
            WebViewIpcPacketTypes.EVT_DEVTOOLS_EVENT,
            WebViewIpcPacketTypes.EVT_CONTEXT_MENU_REQUESTED
        )
        expect(allTypes.toSet().size).toBe(allTypes.size)
        for ((idx, pktType) in allTypes.withIndex()) {
            expect(pktType.startsWith("webview.")).toBe(true)
            val pkt = IpcPacket(
                id = idx.toLong() + 1L,
                type = pktType,
                replyToId = if (pktType.startsWith("webview.ok") || pktType.startsWith("webview.error")) 99L else null,
                error = if (pktType == WebViewIpcPacketTypes.RES_ERROR) "boom" else null,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "kind" to BinaryValue.ofString(pktType),
                        "raw" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3, 4))
                    )
                )
            )
            val roundTripped = BinaryObjectCodec.jsonToValue(BinaryObjectCodec.valueToJson(pkt.payload))
            expect(roundTripped["kind"]?.asString()).toBe(pktType)
            expect(pkt.id).toBe(idx.toLong() + 1L)
        }
    }

    it("WebViewHostFramebuffer handles coercion, clipping, invalid tiles, shrink resize, and copyBgraInto") {
        val fb = WebViewHostFramebuffer(initialWidth = 0, initialHeight = -5)
        expect(fb.width).toBe(1)
        expect(fb.height).toBe(1)

        val seq0 = fb.frameSequence
        fb.resize(1, 1) // no-op
        expect(fb.frameSequence).toBe(seq0)

        fb.resize(32, 24)
        expect(fb.width).toBe(32)
        expect(fb.height).toBe(24)
        val seqResize = fb.frameSequence
        expect(seqResize > seq0).toBe(true)

        // Empty tile list with same dimensions does not advance sequenceCounter
        fb.applyDirtyTiles(32, 24, 1L, emptyList())
        expect(fb.frameSequence).toBe(seqResize)

        // Malformed / clipped / out-of-bounds tiles
        val shortTile = BinaryValue.ofObject(
            mapOf("x" to BinaryValue.ofInt(0), "y" to BinaryValue.ofInt(0), "w" to BinaryValue.ofInt(4), "h" to BinaryValue.ofInt(4), "rgba" to BinaryValue.ofBytes(byteArrayOf(1, 2, 3)))
        )
        val zeroTile = BinaryValue.ofObject(
            mapOf("x" to BinaryValue.ofInt(0), "y" to BinaryValue.ofInt(0), "w" to BinaryValue.ofInt(0), "h" to BinaryValue.ofInt(4), "rgba" to BinaryValue.ofBytes(ByteArray(16)))
        )
        val outOfBoundsTile = BinaryValue.ofObject(
            mapOf("x" to BinaryValue.ofInt(40), "y" to BinaryValue.ofInt(40), "w" to BinaryValue.ofInt(4), "h" to BinaryValue.ofInt(4), "rgba" to BinaryValue.ofBytes(ByteArray(64)))
        )
        val clippedPixels = ByteArray(4 * 4 * 4) { idx ->
            when (idx % 4) {
                0 -> 0x11.toByte()
                1 -> 0x22.toByte()
                2 -> 0x33.toByte()
                else -> 0xEE.toByte()
            }
        }
        val negativeClippedTile = BinaryValue.ofObject(
            mapOf("x" to BinaryValue.ofInt(-2), "y" to BinaryValue.ofInt(-2), "w" to BinaryValue.ofInt(4), "h" to BinaryValue.ofInt(4), "rgba" to BinaryValue.ofBytes(clippedPixels))
        )
        // Frame dimension change triggers buffer resize + blits clipped tile
        fb.applyDirtyTiles(16, 12, 50L, listOf(shortTile, zeroTile, outOfBoundsTile, negativeClippedTile))
        expect(fb.copySize()).toEqual(16 to 12)
        expect(fb.frameSequence).toBe(50L)

        val rgba = fb.copyRgbaSnapshot()
        expect(rgba[0]).toBe(0x11.toByte())
        expect(rgba[1]).toBe(0x22.toByte())
        expect(rgba[2]).toBe(0x33.toByte())
        expect(rgba[3]).toBe(0xEE.toByte())

        // Smaller dst buffer clamps copyBgraInto
        val smallDst = ByteArray(8)
        expect(fb.copyBgraInto(smallDst)).toBe(8)
        expect(smallDst[0]).toBe(0x33.toByte())
        expect(smallDst[3]).toBe(0xFF.toByte())
        expect(fb.copyBgraInto(ByteArray(0))).toBe(0)

        // Shrink resize crops cleanly
        fb.resize(4, 4)
        expect(fb.copySize()).toEqual(4 to 4)
    }

    it("WebViewRuntimeConfigResolver handles string, boolean, number, and domStorageEnabled precedence", timeoutMs = 15_000L) {
        val keys = listOf(
            WebViewRuntimeConfigResolver.KEY_DESKTOP_WORKER_BINARY_BASE_NAME,
            WebViewRuntimeConfigResolver.KEY_SWING_WORKER_MAIN_CLASS,
            WebViewRuntimeConfigResolver.KEY_CAP_CANVAS2D,
            WebViewRuntimeConfigResolver.KEY_CAP_WEBGL,
            WebViewRuntimeConfigResolver.KEY_CAP_MEDIA,
            WebViewRuntimeConfigResolver.KEY_CAP_SVG,
            WebViewRuntimeConfigResolver.KEY_CAP_WEB_SOCKETS,
            WebViewRuntimeConfigResolver.KEY_CAP_NOTIFICATIONS,
            WebViewRuntimeConfigResolver.KEY_CAP_STORAGE,
            WebViewRuntimeConfigResolver.KEY_CAP_SHADOW_DOM,
            WebViewRuntimeConfigResolver.KEY_CAP_IFRAMES,
            WebViewRuntimeConfigResolver.KEY_CAP_WORKERS
        )
        val prev = keys.associateWith { GenericUiExtensionRegistry.getExtensionProperty(it) }
        try {
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_DESKTOP_WORKER_BINARY_BASE_NAME, "   ")
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_SWING_WORKER_MAIN_CLASS, "custom.SwingMain")
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_CANVAS2D, "false")
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_WEBGL, "invalid-bool")
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_MEDIA, 0)
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_SVG, 1)
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_WEB_SOCKETS, "TRUE")
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_NOTIFICATIONS, true)
            GenericUiExtensionRegistry.setExtensionProperty(WebViewRuntimeConfigResolver.KEY_CAP_STORAGE, true)

            val resolved = WebViewRuntimeConfigResolver.resolve(
                WebViewConfig(
                    domStorageEnabled = false,
                    capabilities = WebViewCapabilities.of(WebViewCapabilities.FEATURE_STORAGE to true)
                )
            )
            expect(resolved.workerBinaryBaseName).toBe(WebViewRuntimeConfigResolver.DEFAULT_DESKTOP_WORKER_BINARY_BASE_NAME)
            expect(resolved.swingWorkerMainClass).toBe("custom.SwingMain")
            expect(resolved.capabilities.isEnabled(WebViewCapabilities.FEATURE_CANVAS2D)).toBe(false)
            expect(resolved.capabilities.isEnabled(WebViewCapabilities.FEATURE_WEBGL)).toBe(false) // invalid-bool -> default false
            expect(resolved.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA)).toBe(false) // 0 -> false
            expect(resolved.capabilities.isEnabled(WebViewCapabilities.FEATURE_SVG)).toBe(true) // 1 -> true
            expect(resolved.capabilities.isEnabled(WebViewCapabilities.FEATURE_WEB_SOCKETS)).toBe(true)
            expect(resolved.capabilities.isEnabled(WebViewCapabilities.FEATURE_NOTIFICATIONS)).toBe(true)
            expect(resolved.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE)).toBe(false) // domStorageEnabled = false wins
        } finally {
            for ((k, v) in prev) {
                GenericUiExtensionRegistry.setExtensionProperty(k, v)
            }
        }
    }

    it("WebViewDiskNjsCompilationCache covers JVM .njscjvm persistence, corruption, invalidation, clearAll, and memory-only mode") {
        withTempDir("njs-jvm-cache") { dir ->
            val sep = if (dir.contains('\\')) '\\' else '/'
            val sha1 = NjsSha256Hasher.sha256Hex("function add(a,b){return a+b;}")
            val key1 = NjsCompilationCacheKey(sha1, "https://cache.test/add.js", inFunction = false, isNodeModule = false, engineAbiVersion = 10L)
            val jvmArt1 = NjsJvmClassCacheArtifact(
                sourceSha256Hex = sha1,
                entryClassName = "njs/gen/AddScript",
                minJvmClassMajor = 55,
                njsRuntimeAbiHash = 0xCAFEBABEL,
                classes = mapOf(
                    "njs/gen/AddScript" to byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte(), 1, 2),
                    "njs/gen/Helper" to byteArrayOf(1, 2, 3, 4)
                )
            )

            // Memory-only mode (enableDiskPersistence = false)
            val memOnly = WebViewDiskNjsCompilationCache(customDiskCacheRoot = dir, maxL1Entries = 2, enableDiskPersistence = false)
            expect(memOnly.cacheRootPath()).toBeNull()
            expect(memOnly.jvmCacheDirectoryPath()).toBeNull()
            memOnly.putJvmArtifact(key1, jvmArt1)
            expect(memOnly.diskWrites).toBe(0)
            expect(memOnly.getJvmArtifact(key1)?.entryClassName).toBe("njs/gen/AddScript")
            expect(memOnly.l1Hits).toBe(1)
            memOnly.clearMemoryCache()
            expect(memOnly.getJvmArtifact(key1)).toBeNull()
            memOnly.invalidate(key1)
            memOnly.clearAll()

            // Disk persistence for .njscjvm
            val diskCache = WebViewDiskNjsCompilationCache(customDiskCacheRoot = dir, maxL1Entries = 2, maxDiskBytes = 10_000L)
            diskCache.putJvmArtifact(key1, jvmArt1)
            expect(diskCache.diskWrites).toBe(1)
            expect(diskCache.getJvmArtifact(key1)?.classes?.size).toBe(2) // L1 hit
            expect(diskCache.l1Hits).toBe(1)
            diskCache.clearMemoryCache()
            val fromDisk = diskCache.getJvmArtifact(key1)
            expect(fromDisk != null).toBe(true)
            expect(diskCache.l2Hits).toBe(1)
            expect(fromDisk!!.classes["njs/gen/Helper"]!!.contentEquals(byteArrayOf(1, 2, 3, 4))).toBe(true)

            // Corrupt .njscjvm on disk -> rejected and deleted
            val jDir = diskCache.jvmCacheDirectoryPath()!!
            val jPath = "$jDir$sep${diskCache.computeFileKey(key1)}.njscjvm"
            val corrupted = KNode.fs.readFileSync(jPath).toByteArray()
            corrupted[8] = (corrupted[8].toInt() xor 0xFF).toByte()
            KNode.fs.writeFileSync(jPath, KNodeBuffer.wrap(corrupted))
            diskCache.clearMemoryCache()
            expect(diskCache.getJvmArtifact(key1)).toBeNull()
            expect(diskCache.corruptRejections).toBe(1)

            // Native artifact with unknown arch/abi + null rawPayload + null prototypeKind + invalidate + clearAll
            val sha2 = NjsSha256Hasher.sha256Hex("let n = 42;")
            val key2 = NjsCompilationCacheKey(sha2, "https://cache.test/n.js", inFunction = true, isNodeModule = true, engineAbiVersion = 11L)
            val natNullPayload = NjsNativeCodeCacheArtifact(
                sourceSha256Hex = sha2,
                cpuArch = 9,
                osAbi = 9,
                pointerWidth = 8,
                requiredCpuFeatures = 0,
                njsRuntimeAbiHash = 99L,
                unitCount = 1,
                ignitionSectionBytes = ByteArray(0),
                feedbackSectionBytes = ByteArray(0),
                nativeSectionBytes = byteArrayOf(0xC3.toByte()),
                symbolicShapes = listOf(NjsSymbolicShapeDescriptor(2, emptyList(), null)),
                relocations = listOf(NjsCodeRelocation(0, NjsRelocationKind.ABS64_RUNTIME_HELPER, 1, 0L)),
                rawPayload = null
            )
            diskCache.putNativeArtifact(key2, natNullPayload)
            expect(diskCache.nativeCacheDirectoryPath(9, 9)!!.endsWith("arch9_abi9")).toBe(true)
            expect(diskCache.getNativeArtifact(key2)?.rawPayload).toBeNull() // L1 hit
            diskCache.clearMemoryCache()
            expect(diskCache.getNativeArtifact(key2)?.symbolicShapes?.first()?.prototypeKind).toBeNull() // L2 hit
            diskCache.invalidate(key2)
            expect(diskCache.getNativeArtifact(key2)).toBeNull()

            // Put again and verify clearAll + resetStats
            diskCache.putJvmArtifact(key1, jvmArt1)
            diskCache.putNativeArtifact(key2, natNullPayload)
            diskCache.clearAll()
            expect(diskCache.getJvmArtifact(key1)).toBeNull()
            expect(diskCache.getNativeArtifact(key2)).toBeNull()
            diskCache.resetStats()
            expect(diskCache.l1Hits).toBe(0)
            expect(diskCache.l2Hits).toBe(0)
            expect(diskCache.diskWrites).toBe(0)
            expect(diskCache.corruptRejections).toBe(0)
            expect(diskCache.evictions).toBe(0)
        }
    }

    it("DevToolsNetworkDomain, DevToolsRuntimeDomain, and WebViewDevToolsAgent cover CDP domains and JS edge cases") {
        SystemAlienBootstrap.install()
        AlienExtension.useSystemCanvasRenderer()

        val emittedEvents = mutableListOf<Pair<String, String>>()
        val runtime = WebViewWorkerRuntime(
            initialWidth = 480,
            initialHeight = 320,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities(),
            userAgentOverride = "DevToolsDepth/1.0",
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = { },
            onHostBridgeCall = { _, _ -> "{}" },
            onDevToolsEvent = { method, paramsJson -> emittedEvents.add(method to paramsJson) }
        )
        try {
            runtime.setDevToolsAttached(true)
            runtime.handleDevToolsCommand("Network.enable", "{}")
            runtime.handleDevToolsCommand("Runtime.enable", "{}")

            // HTML with <link rel="stylesheet">, loaded/unloaded <img>, console, and DOM mutations
            val dataPng = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <style>#box { color: #112233; width: 100px; height: 40px; }</style>
                </head>
                <body>
                  <div id="box">hi</div>
                  <img id="goodImg" src="$dataPng" width="10" height="10"/>
                  <img id="badImg" src="http://127.0.0.1:1/missing.png" width="10" height="10"/>
                  <script>
                    console.log("hello-dt");
                    window.__guiTestFn = function(x) { return x + 1; };
                    if (typeof __guiDevToolsNetBegin === 'function') {
                      var rid1 = __guiDevToolsNetBegin("https://api.test/ok", "POST", "Fetch");
                      __guiDevToolsNetEnd(rid1, 200, "OK", "application/json", "{\"ok\":true}", false, "");
                      var rid2 = __guiDevToolsNetBegin("https://api.test/fail", "GET", "XHR");
                      __guiDevToolsNetEnd(rid2, 0, "", "", "", true, "SimulatedNetErr");
                    }
                  </script>
                </body>
                </html>
                """.trimIndent(),
                "https://dt-depth.local/index.html"
            )

            // Network domain checks
            val netReqs = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Network.getRequests", "{}"))
            val reqArr = netReqs["requests"]?.arrayElements.orEmpty()
            expect(reqArr.any { it["url"]?.asString() == "https://api.test/ok" }).toBe(true)
            expect(reqArr.any { it["url"]?.asString() == "https://api.test/fail" && it["failed"]?.asBoolean(false) == true }).toBe(true)
            val okId = reqArr.first { it["url"]?.asString() == "https://api.test/ok" }["requestId"]?.asString()!!
            val okBody = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Network.getResponseBody", """{"requestId":"$okId"}""")
            )
            expect(okBody["body"]?.asString()).toBe("{\"ok\":true}")

            runtime.handleDevToolsCommand("Network.setCacheDisabled", """{"cacheDisabled":true}""")
            runtime.handleDevToolsCommand("Network.getCookies", "{}")
            runtime.handleDevToolsCommand("Network.clearCapturedRequests", "{}")
            val afterClear = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Network.getRequests", "{}"))
            expect(afterClear["requests"]?.arrayElements.orEmpty().isEmpty()).toBe(true)
            runtime.handleDevToolsCommand("Network.disable", "{}")

            // Runtime domain type serialization & error paths
            val exprResults = listOf(
                "undefined" to "undefined",
                "null" to "object",
                "true" to "boolean",
                "42" to "number",
                "3.14" to "number",
                "NaN" to "number",
                "Infinity" to "number",
                "-Infinity" to "number",
                "'str'" to "string",
                "window.__guiTestFn" to "function",
                "[1, 2]" to "object",
                "({a: 1})" to "object"
            )
            for ((expr, expectedType) in exprResults) {
                val res = BinaryObjectCodec.jsonToValue(
                    runtime.handleDevToolsCommand("Runtime.evaluate", BinaryObjectCodec.valueToJson(BinaryValue.ofObject(mapOf("expression" to BinaryValue.ofString(expr)))))
                )
                expect(res["result"]?.get("type")?.asString()).toBe(expectedType)
            }
            val nanRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Runtime.evaluate", """{"expression":"NaN"}""")
            )
            expect(nanRes["result"]?.get("unserializableValue")?.asString()).toBe("NaN")

            // Thrown JS Error
            val errRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Runtime.evaluate", """{"expression":"throw new TypeError('bad arg')"}""")
            )
            expect(errRes["exceptionDetails"]?.get("text")?.asString().orEmpty().contains("bad arg")).toBe(true)

            // $(), $$() helpers + console history & clear
            val selRes = BinaryObjectCodec.jsonToValue(
                runtime.handleDevToolsCommand("Runtime.evaluate", """{"expression":"$$('div').length"}""")
            )
            expect(selRes["result"]?.get("value")?.asInt(0)).toBe(1)

            val msgsRes = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Runtime.getConsoleMessages", "{}"))
            expect(msgsRes["messages"]?.arrayElements.orEmpty().isNotEmpty()).toBe(true)
            runtime.handleDevToolsCommand("Runtime.clearConsole", "{}")
            val msgsCleared = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("Runtime.getConsoleMessages", "{}"))
            expect(msgsCleared["messages"]?.arrayElements.orEmpty().isEmpty()).toBe(true)
            runtime.handleDevToolsCommand("Runtime.disable", "{}")

            // Agent routing: DOM.setSelectedNode, Page.reload, Unknown domain, invalid JSON
            val docRes = BinaryObjectCodec.jsonToValue(runtime.handleDevToolsCommand("DOM.getDocument", """{"depth":-1}"""))
            val rootId = docRes["root"]?.get("nodeId")?.asInt(0) ?: 0
            expect(rootId > 0).toBe(true)
            runtime.handleDevToolsCommand("DOM.setSelectedNode", """{"nodeId":$rootId}""")
            runtime.handleDevToolsCommand("Page.reload", "{}")
            val unknownRes = runtime.handleDevToolsCommand("UnknownDomain.ping", "{bad-json")
            expect(unknownRes).toBe("{}")
            runtime.setDevToolsAttached(false)
        } finally {
            runtime.dispose()
        }
    }

    it("WebViewWorkerHostSession exercises blocking and non-blocking UI IPC paths, DevTools enrichment, and input events") {
        DesktopWebViewTestHarness.installProvider()

        val prevGpuActive = GenericUiExtensionRegistry.getExtensionProperty("gpu.active")
        val prevGpuMode = GenericUiExtensionRegistry.getExtensionProperty("gpu.executionMode")
        val prevGpuBackend = GenericUiExtensionRegistry.getExtensionProperty("gpu.backend")
        val prevGpuAdapter = GenericUiExtensionRegistry.getExtensionProperty("gpu.adapterName")

        val session = WebViewWorkerHostSession(
            WebViewConfig(enableJavaScript = true, enableDevTools = true),
            initialWidth = 320,
            initialHeight = 240
        )
        try {
            session.ensureStartedSmart()
            session.ensureStartedAsync() // already scheduled -> no-op
            expect(session.isWorkerAlive).toBe(true)
            expect(session.pingWorker()).toBe(true)
            expect(session.engineSummary.isNotBlank()).toBe(true)
            expect(session.currentWorkerPid != null).toBe(true)

            val messages = mutableListOf<String>()
            val consoleMsgs = mutableListOf<WebViewConsoleMessage>()
            val jsErrors = mutableListOf<String>()
            val dtEvents = mutableListOf<Pair<String, String>>()
            var inspectedId = 0

            session.onWebMessageReceived = { messages.add(it) }
            session.onConsoleMessage = { consoleMsgs.add(it) }
            session.onJavaScriptError = { jsErrors.add(it) }
            session.onInspectNodeRequested = { nid, _, _ -> inspectedId = nid }
            val dtListener: (String, String) -> Unit = { m, p -> dtEvents.add(m to p) }
            session.addDevToolsEventListener(dtListener)
            session.addDevToolsEventListener(dtListener) // dedup

            session.registerCommunicationFunction("triple") { s -> ((s.trim().toIntOrNull() ?: 0) * 3).toString() }
            session.loadHtml(
                """
                <!DOCTYPE html>
                <html>
                <head><title>IPC Depth</title></head>
                <body>
                  <button id="btn" style="width:120px;height:40px;">Go</button>
                  <script>
                    window.genericUi.registerCommunicationFunction('echoBack', function(x) { return 'echo:' + x; });
                    window.addEventListener('message', function(e) { window.__lastMsg = e.data; });
                    console.log('depth-log');
                  </script>
                </body>
                </html>
                """.trimIndent(),
                "https://ipc-depth.test/"
            )
            expect(session.getCurrentTitle()).toBe("IPC Depth")
            expect(session.getCurrentUrl()).toBe("https://ipc-depth.test/")
            expect(consoleMsgs.any { it.message.contains("depth-log") }).toBe(true)

            // Communication & JS eval & postWebMessage
            var commOut: String? = null
            session.callCommunicationFunction("echoBack", "hi") { commOut = it }
            expect(commOut).toBe("echo:hi")
            var blankComm: String? = "non-null"
            session.callCommunicationFunction("   ", "hi") { blankComm = it }
            expect(blankComm).toBeNull()

            session.postWebMessage("from-host")
            var lastMsg: String? = null
            session.evaluateJavascript("window.__lastMsg") { lastMsg = it }
            expect(lastMsg).toBe("from-host")

            // Error script triggers onJavaScriptError
            var errEvalOut: String? = "non-null"
            session.evaluateJavascript("throw new Error('eval-boom')") { errEvalOut = it }
            expect(errEvalOut).toBeNull()
            expect(jsErrors.any { it.contains("eval-boom") }).toBe(true)

            // Input, resize, tick, reload, goBack, goForward, stopLoading
            session.resize(320, 240) // same size no-op
            session.resize(400, 300)
            expect(session.framebuffer.copySize()).toEqual(400 to 300)
            session.dispatchPointerEvent("move", 20f, 20f, 0)
            session.dispatchPointerEvent("down", 20f, 20f, 0)
            session.dispatchPointerEvent("up", 20f, 20f, 0)
            session.dispatchWheelEvent(20f, 20f, 0f, 10f)
            session.dispatchKeyEvent("keydown", "a", "KeyA", 65, text = "a")
            session.dispatchFocusEvent(true)
            session.tickAnimation(16f)
            session.reload()
            session.goBack()
            session.goForward()
            session.stopLoading()
            session.unregisterCommunicationFunction("triple")

            // Context menu hit test & DevTools GPU telemetry enrichment
            val hit = session.requestContextMenuHitTest(20f, 20f)
            expect(hit != null).toBe(true)
            GenericUiExtensionRegistry.setExtensionProperty("gpu.active", true)
            GenericUiExtensionRegistry.setExtensionProperty("gpu.executionMode", "OUT_OF_PROCESS")
            GenericUiExtensionRegistry.setExtensionProperty("gpu.backend", "VULKAN")
            GenericUiExtensionRegistry.setExtensionProperty("gpu.adapterName", "MockGpu")
            val perfJson = runBlocking { session.sendDevToolsCommand("Performance.getMetrics", "{}") }
            val perfVal = BinaryObjectCodec.jsonToValue(perfJson)
            val metrics = perfVal["metrics"]?.arrayElements.orEmpty()
            expect(metrics.any { it["name"]?.asString() == "GpuBackend" && it["label"]?.asString() == "VULKAN" }).toBe(true)

            session.setDevToolsAttached(true)
            runBlocking {
                session.sendDevToolsCommand("DOM.enable", "{}")
                session.sendDevToolsCommand("Overlay.setInspectMode", """{"mode":"searchForNode","enabled":true}""")
            }
            session.dispatchPointerEvent("down", 20f, 20f, 0)
            expect(inspectedId >= 0).toBe(true)
            session.removeDevToolsEventListener(dtListener)

            // Non-blocking UI loop Smart/Async paths
            val uiQueue = Channel<() -> Unit>(Channel.UNLIMITED)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block -> uiQueue.trySend(block) }

            var asyncEval: String? = null
            var asyncComm: String? = null
            var asyncCtx: Boolean = false
            session.onWebViewContextMenuRequested = { asyncCtx = true }
            session.registerCommunicationFunctionSmart("smartFn") { "smart:$it" }
            session.postWebMessageSmart("smart-msg")
            session.evaluateJavascriptSmart("10 + 5") { asyncEval = it }
            session.callCommunicationFunctionSmart("echoBack", "smart") { asyncComm = it }
            session.resizeSmart(440, 320)
            session.dispatchPointerEventSmart("move", 10f, 10f, 0)
            session.dispatchPointerEventSmart("move", 15f, 15f, 0) // coalesced
            session.dispatchPointerEventSmart("down", 15f, 15f, 0)
            session.dispatchWheelEventSmart(15f, 15f, 0f, 5f)
            session.dispatchKeyEventSmart("keyup", "a", "KeyA", 65)
            session.dispatchFocusEventSmart(false)
            session.dispatchContextMenuHitTestSmart(15f, 15f)
            session.reloadSmart()
            session.goBackSmart()
            session.goForwardSmart()
            session.stopLoadingSmart()
            session.unregisterCommunicationFunctionSmart("smartFn")

            runBlocking {
                withTimeout(15_000L) {
                    while (asyncEval == null || asyncComm == null || !asyncCtx) {
                        uiQueue.receive().invoke()
                    }
                    while (true) {
                        val trailing = uiQueue.tryReceive().getOrNull() ?: break
                        trailing()
                    }
                }
            }
            expect(asyncEval).toBe("15")
            expect(asyncComm).toBe("echo:smart")
            expect(asyncCtx).toBe(true)

            session.disposeSmart()
        } finally {
            WebViewHostUiBridgeTestHooks.reset()
            if (prevGpuActive != null) GenericUiExtensionRegistry.setExtensionProperty("gpu.active", prevGpuActive)
            if (prevGpuMode != null) GenericUiExtensionRegistry.setExtensionProperty("gpu.executionMode", prevGpuMode)
            if (prevGpuBackend != null) GenericUiExtensionRegistry.setExtensionProperty("gpu.backend", prevGpuBackend)
            if (prevGpuAdapter != null) GenericUiExtensionRegistry.setExtensionProperty("gpu.adapterName", prevGpuAdapter)
            session.dispose()
        }
    }
}

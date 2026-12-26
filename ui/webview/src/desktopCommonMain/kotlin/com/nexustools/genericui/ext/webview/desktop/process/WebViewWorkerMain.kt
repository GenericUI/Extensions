@file:OptIn(
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class
)

package com.nexustools.genericui.ext.webview.desktop.process

import com.nexustools.genericui.ext.alien.AlienDirtyTile
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.webview.WebViewHttpCacheConfig
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcConfig
import com.nexustools.knode.ipc.IpcConnection
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.genericui.ext.webview.desktop.NjsPlatformCompilerBootstrap
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewIpcPacketTypes
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerLauncher
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewCoreFeaturePlugins
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlin.jvm.JvmStatic

/**
 * Isolated OS worker process entry point shared by Native Desktop (`webviewProcess` executable)
 * and JVM Swing (`java -cp <classpath> WebViewWorkerMain`).
 *
 * Registers IPC + Alien + `canvas2d` + registered [WebViewFeaturePluginRegistry] extensions,
 * connects over `knode:extensions:ipc` BinaryJson, executes commands single-threadedly inside a
 * dedicated [WebViewWorkerRuntime], and streams dirty RGBA8888 viewport tiles directly as raw
 * binary chunks.
 */
object WebViewWorkerMain {
    private const val IPC_CONNECT_TIMEOUT_MS: Int = 15_000
    private const val IPC_MAX_PACKET_BYTES: Int = 32 * 1024 * 1024
    private const val BRIDGE_RPC_TIMEOUT_MS: Long = 10_000L

    @JvmStatic
    fun main(args: Array<String>) {
        var ipcKind = ""
        var ipcEndpoint = ""
        var webViewId = ""
        for (arg in args) {
            when {
                arg.startsWith("--ipc-kind=") -> ipcKind = arg.substringAfter("--ipc-kind=")
                arg.startsWith("--ipc-endpoint=") -> ipcEndpoint = arg.substringAfter("--ipc-endpoint=")
                arg.startsWith("--webview-id=") -> webViewId = arg.substringAfter("--webview-id=")
            }
        }

        if (ipcKind.isBlank() || ipcEndpoint.isBlank()) {
            throw IllegalArgumentException(
                "WebViewWorkerMain requires --ipc-kind and --ipc-endpoint CLI arguments"
            )
        }

        IpcExtension.registerProviders()
        WorkerPlatformServices.configureKNodeRuntime()
        WebViewCoreFeaturePlugins.ensureRegistered()
        WebViewFeaturePluginRegistry.all().forEach { it.registerAlienExtensions() }
        AlienExtension.useSystemCanvasRenderer()
        val sharedNjsCache = WebViewDiskNjsCompilationCache()
        NjsPlatformCompilerBootstrap.ensureInitialized(sharedNjsCache)

        val address = IpcChannelAddress(ipcKind, ipcEndpoint)
        val connection = IpcClient.connect(
            address = address,
            timeoutMs = IPC_CONNECT_TIMEOUT_MS,
            config = IpcConfig(
                connectTimeoutMs = IPC_CONNECT_TIMEOUT_MS,
                maxPacketBytes = IPC_MAX_PACKET_BYTES,
                pipeBufferSizeBytes = 65_536
            )
        ) ?: throw IllegalStateException(
            "WebView worker '$webViewId' failed to connect to host IPC endpoint $address"
        )

        val workerDaemon = WorkerSessionDaemon(connection, webViewId, sharedNjsCache)
        workerDaemon.runUntilShutdown()
    }

    private class WorkerSessionDaemon(
        private val connection: IpcConnection,
        private val webViewId: String,
        private val sharedNjsCache: WebViewDiskNjsCompilationCache
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val pendingLock = KNodePlatformLock()
        private val sendLock = KNodePlatformLock()
        private val inboundCommands = Channel<IpcPacket>(Channel.UNLIMITED)
        private val queuedCommandCount = AtomicInt(0)
        private val pendingBridgeReplies = LinkedHashMap<Long, CompletableDeferred<IpcPacket>>()
        private val nextPacketId = AtomicLong(1L)
        private val shutdownFlag = AtomicBoolean(false)
        private val runtimeRef = AtomicReference<WebViewWorkerRuntime?>(null)

        private var runtime: WebViewWorkerRuntime? = null
        private var activeCommandId: Long? = null
        private var bufferedPageFinished: Triple<String, Boolean, Boolean>? = null
        private var lastReportedTitle: String = ""
        private var lastReportedFaviconUrl: String? = null
        private var hasReportedFaviconUrl: Boolean = false

        fun runUntilShutdown() = runBlocking {
            val engineName = "AlienRenderSession+${NjsPlatformCompilerBootstrap.activeEngineName()}"
            sendEvent(
                WebViewIpcPacketTypes.EVT_READY,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "pid" to BinaryValue.ofLong(WebViewWorkerLauncher.currentOsProcessId()),
                        "webViewId" to BinaryValue.ofString(webViewId),
                        "engineName" to BinaryValue.ofString(engineName)
                    )
                )
            )

            val readerJob = scope.launch {
                try {
                    while (!shutdownFlag.load() && !connection.isClosed) {
                        val packet = connection.receivePacket(timeoutMs = 150) ?: continue
                        when (packet.type) {
                            WebViewIpcPacketTypes.RES_BRIDGE_CALL,
                            WebViewIpcPacketTypes.RES_PLUGIN_REQUEST -> {
                                val replyTo = packet.replyToId ?: continue
                                val waiter = withPendingLock { pendingBridgeReplies.remove(replyTo) }
                                waiter?.complete(packet)
                            }
                            WebViewIpcPacketTypes.CMD_STOP_LOADING -> {
                                runtimeRef.load()?.stopLoading()
                                sendOk(packet, BinaryValue.Null)
                            }
                            else -> {
                                queuedCommandCount.fetchAndAdd(1)
                                if (!inboundCommands.trySend(packet).isSuccess) {
                                    queuedCommandCount.fetchAndAdd(-1)
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    if (!shutdownFlag.load()) {
                        sendEvent(
                            WebViewIpcPacketTypes.EVT_JS_ERROR,
                            BinaryValue.ofObject(
                                mapOf("error" to BinaryValue.ofString("Worker IPC read error: ${t.message}"))
                            )
                        )
                    }
                } finally {
                    failAllBridgeWaiters(IllegalStateException("Worker IPC reader terminated"))
                    shutdownFlag.store(true)
                    inboundCommands.close()
                }
            }

            try {
                while (!shutdownFlag.load() && !connection.isClosed) {
                    val immediate = inboundCommands.tryReceive().getOrNull()
                    if (immediate != null) {
                        queuedCommandCount.fetchAndAdd(-1)
                        handleCommandPacket(immediate)
                        continue
                    }
                    val rt = runtime
                    if (rt != null && rt.needsPeriodicTick()) {
                        val nextCmd = select<IpcPacket?> {
                            inboundCommands.onReceiveCatching { res ->
                                res.getOrNull()?.also { queuedCommandCount.fetchAndAdd(-1) }
                            }
                            onTimeout(16L) { null }
                        }
                        if (nextCmd != null) {
                            handleCommandPacket(nextCmd)
                            continue
                        }
                        if (shutdownFlag.load() || connection.isClosed) break
                        activeCommandId = 0L
                        bufferedPageFinished = null
                        val dirty = try {
                            rt.stepPeriodicTick(
                                explicitDeltaMs = null,
                                shouldYield = { shutdownFlag.load() || queuedCommandCount.load() > 0 }
                            )
                        } catch (t: Throwable) {
                            if (t is CancellationException || t is Error) throw t
                            emitJsError("Worker tick error: ${t.message ?: t::class.simpleName}")
                            emptyList()
                        } finally {
                            activeCommandId = null
                        }
                        val pendingNav = bufferedPageFinished
                        bufferedPageFinished = null
                        if (dirty.isNotEmpty()) {
                            emitDirtyFrameTiles(rt, dirty)
                        }
                        emitTitleChangedIfNeeded(rt)
                        emitFaviconChangedIfNeeded(rt)
                        if (pendingNav != null) {
                            emitPageFinishedEvent(commandId = 0L, rt = rt, finished = pendingNav)
                        }
                    } else {
                        val timerDelayMs = rt?.nextTimerDelayMs()
                        if (timerDelayMs != null) {
                            val waitMs = timerDelayMs.coerceIn(1L, 5_000L)
                            val nextCmd = select<IpcPacket?> {
                                inboundCommands.onReceiveCatching { res ->
                                    res.getOrNull()?.also { queuedCommandCount.fetchAndAdd(-1) }
                                }
                                onTimeout(waitMs) { null }
                            }
                            if (nextCmd != null) {
                                handleCommandPacket(nextCmd)
                            }
                        } else {
                            val received = inboundCommands.receiveCatching().getOrNull() ?: break
                            queuedCommandCount.fetchAndAdd(-1)
                            handleCommandPacket(received)
                        }
                    }
                }
            } finally {
                shutdownFlag.store(true)
                inboundCommands.close()
                runtimeRef.store(null)
                runtime?.dispose()
                runtime = null
                connection.close()
                withTimeoutOrNull(1_000L) { readerJob.join() }
                scope.cancel()
            }
        }

        private suspend fun handleCommandPacket(cmd: IpcPacket) {
            try {
                when (cmd.type) {
                    WebViewIpcPacketTypes.CMD_INIT -> {
                        val width = (cmd.payload["width"]?.asInt(1024) ?: 1024).coerceAtLeast(1)
                        val height = (cmd.payload["height"]?.asInt(768) ?: 768).coerceAtLeast(1)
                        val insetTop = (cmd.payload["contentInsetTop"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val insetRight = (cmd.payload["contentInsetRight"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val insetBottom = (cmd.payload["contentInsetBottom"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val insetLeft = (cmd.payload["contentInsetLeft"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val enableJs = cmd.payload["enableJavaScript"]?.asBoolean(true) ?: true
                        val allowFileAccess = cmd.payload["allowFileAccess"]?.asBoolean(false) ?: false
                        val uaOverride = cmd.payload["userAgentOverride"]?.asString()
                        val prefersDark = cmd.payload["prefersDarkColorScheme"]?.asBoolean(false) ?: false
                        val caps = WebViewResolvedCapabilities.fromBinaryValue(cmd.payload["capabilities"])
                        val httpCacheDefaults = WebViewHttpCacheConfig()
                        val httpCacheCfg = WebViewHttpCacheConfig(
                            enabled = cmd.payload["httpCacheEnabled"]?.asBoolean(httpCacheDefaults.enabled) ?: httpCacheDefaults.enabled,
                            maxTotalBytes = cmd.payload["httpCacheMaxTotalBytes"]?.asLong(httpCacheDefaults.maxTotalBytes) ?: httpCacheDefaults.maxTotalBytes,
                            maxEntryBytes = cmd.payload["httpCacheMaxEntryBytes"]?.asLong(httpCacheDefaults.maxEntryBytes) ?: httpCacheDefaults.maxEntryBytes,
                            maxEntries = cmd.payload["httpCacheMaxEntries"]?.asInt(httpCacheDefaults.maxEntries) ?: httpCacheDefaults.maxEntries,
                            heuristicFreshnessPercent = cmd.payload["httpCacheHeuristicFreshnessPercent"]?.asInt(httpCacheDefaults.heuristicFreshnessPercent)
                                ?: httpCacheDefaults.heuristicFreshnessPercent,
                            maxHeuristicFreshnessSeconds = cmd.payload["httpCacheMaxHeuristicFreshnessSeconds"]?.asLong(httpCacheDefaults.maxHeuristicFreshnessSeconds)
                                ?: httpCacheDefaults.maxHeuristicFreshnessSeconds,
                            staleWhileRevalidate = cmd.payload["httpCacheStaleWhileRevalidate"]?.asBoolean(httpCacheDefaults.staleWhileRevalidate)
                                ?: httpCacheDefaults.staleWhileRevalidate,
                            staleIfError = cmd.payload["httpCacheStaleIfError"]?.asBoolean(httpCacheDefaults.staleIfError)
                                ?: httpCacheDefaults.staleIfError
                        )
                        val httpCacheDirPath = cmd.payload["httpCacheDirectoryPath"]?.asString().orEmpty()
                        val profileDirectory = cmd.payload["profileDirectory"]?.asString()?.takeIf { it.isNotEmpty() }
                        val persistCookies = cmd.payload["persistCookies"]?.asBoolean(true) ?: true

                        runtime?.dispose()
                        val rt = WebViewWorkerRuntime(
                            initialWidth = width,
                            initialHeight = height,
                            enableJavaScript = enableJs,
                            allowFileAccess = allowFileAccess,
                            capabilities = caps,
                            userAgentOverride = uaOverride,
                            initialPrefersDark = prefersDark,
                            httpCacheConfig = httpCacheCfg,
                            httpCacheDirectoryPath = httpCacheDirPath,
                            profileDirectory = profileDirectory,
                            onConsoleMessage = { lvl, msg, srcId, line ->
                                sendEvent(
                                    WebViewIpcPacketTypes.EVT_CONSOLE_MESSAGE,
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "level" to BinaryValue.ofString(lvl),
                                            "message" to BinaryValue.ofString(msg),
                                            "sourceId" to BinaryValue.ofString(srcId),
                                            "line" to BinaryValue.ofInt(line)
                                        )
                                    )
                                )
                            },
                            onJavaScriptError = { err -> emitJsError(err) },
                            onPageFinished = { url, canBack, canFwd ->
                                if (activeCommandId != null) {
                                    bufferedPageFinished = Triple(url, canBack, canFwd)
                                } else {
                                    sendEvent(
                                        WebViewIpcPacketTypes.EVT_PAGE_FINISHED,
                                        BinaryValue.ofObject(
                                            linkedMapOf(
                                                "url" to BinaryValue.ofString(url),
                                                "title" to BinaryValue.ofString(runtime?.currentTitle.orEmpty()),
                                                "faviconUrl" to faviconBinaryValue(runtime?.currentFaviconUrl),
                                                "canGoBack" to BinaryValue.ofBoolean(canBack),
                                                "canGoForward" to BinaryValue.ofBoolean(canFwd)
                                            )
                                        )
                                    )
                                }
                            },
                            onWebMessageToHost = { msg ->
                                sendEvent(
                                    WebViewIpcPacketTypes.EVT_WEB_MESSAGE,
                                    BinaryValue.ofObject(mapOf("message" to BinaryValue.ofString(msg)))
                                )
                            },
                            onHostBridgeCall = { name, payloadJson -> callHostBridgeSynchronously(name, payloadJson) },
                            njsCompilationCache = sharedNjsCache,
                            onDevToolsEvent = { method, paramsJson ->
                                sendEvent(
                                    WebViewIpcPacketTypes.EVT_DEVTOOLS_EVENT,
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "method" to BinaryValue.ofString(method),
                                            "paramsJson" to BinaryValue.ofString(paramsJson)
                                        )
                                    )
                                )
                            },
                            onInspectNodeRequested = { nodeId, ix, iy ->
                                sendEvent(
                                    WebViewIpcPacketTypes.EVT_DEVTOOLS_EVENT,
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "method" to BinaryValue.ofString("Overlay.inspectNodeRequested"),
                                            "paramsJson" to BinaryValue.ofString("{\"nodeId\":$nodeId,\"x\":$ix,\"y\":$iy}")
                                        )
                                    )
                                )
                            },
                            onHostPluginRequest = { pluginId, command, payload ->
                                callHostPluginRequestSynchronously(pluginId, command, payload)
                            }
                        )
                        rt.onProgressiveFrame = { progTiles ->
                            if (progTiles.isNotEmpty()) {
                                emitDirtyFrameTiles(rt, progTiles)
                            }
                        }
                        rt.onFaviconChanged = { _ ->
                            if (activeCommandId == null) {
                                emitFaviconChangedIfNeeded(rt)
                            }
                        }
                        rt.engine.resourceLoader.cookieJar.configurePersistence(profileDirectory, persistCookies)
                        runtime = rt
                        runtimeRef.store(rt)
                        if (insetTop != 0f || insetRight != 0f || insetBottom != 0f || insetLeft != 0f) {
                            rt.setContentInsets(insetTop, insetRight, insetBottom, insetLeft)
                        }
                        val initialTiles = rt.renderDirtyTiles()
                        sendOk(cmd, buildTilesPayload(rt, initialTiles))
                    }
                    WebViewIpcPacketTypes.CMD_LOAD_URL -> {
                        val rt = requireRuntime()
                        val url = cmd.payload["url"]?.asString().orEmpty()
                        executeNavCommand(cmd, rt) { rt.loadUrl(url) }
                    }
                    WebViewIpcPacketTypes.CMD_LOAD_HTML -> {
                        val rt = requireRuntime()
                        val html = cmd.payload["html"]?.asString().orEmpty()
                        val baseUrl = cmd.payload["baseUrl"]?.asString()
                        executeNavCommand(cmd, rt) { rt.loadHtml(html, baseUrl) }
                    }
                    WebViewIpcPacketTypes.CMD_RELOAD -> {
                        val rt = requireRuntime()
                        executeNavCommand(cmd, rt) { rt.reload() }
                    }
                    WebViewIpcPacketTypes.CMD_STOP_LOADING -> {
                        runtime?.stopLoading()
                        sendOk(cmd, BinaryValue.Null)
                    }
                    WebViewIpcPacketTypes.CMD_GO_BACK -> {
                        val rt = requireRuntime()
                        executeNavCommand(cmd, rt) { rt.goBack() }
                    }
                    WebViewIpcPacketTypes.CMD_GO_FORWARD -> {
                        val rt = requireRuntime()
                        executeNavCommand(cmd, rt) { rt.goForward() }
                    }
                    WebViewIpcPacketTypes.CMD_EVALUATE_JS -> {
                        val rt = requireRuntime()
                        val script = cmd.payload["script"]?.asString().orEmpty()
                        val (evalResult, dirty, pendingNav) = executeCapturingNav(cmd) {
                            val res = rt.evaluateJavaScript(script)
                            val tiles = rt.renderDirtyTiles()
                            res to tiles
                        }
                        val (hasResult, resultStr) = evalResult
                        if (dirty.isNotEmpty()) emitDirtyFrameTiles(rt, dirty)
                        sendOk(
                            cmd,
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "hasResult" to BinaryValue.ofBoolean(hasResult),
                                    "result" to (resultStr?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                                    "commandId" to BinaryValue.ofLong(cmd.id),
                                    "url" to BinaryValue.ofString(rt.currentUrl),
                                    "title" to BinaryValue.ofString(rt.currentTitle),
                                    "faviconUrl" to faviconBinaryValue(rt.currentFaviconUrl),
                                    "canGoBack" to BinaryValue.ofBoolean(rt.canGoBack),
                                    "canGoForward" to BinaryValue.ofBoolean(rt.canGoForward),
                                    "pageFinished" to BinaryValue.ofBoolean(pendingNav != null),
                                    "pageFinishedUrl" to BinaryValue.ofString(pendingNav?.first ?: rt.currentUrl)
                                )
                            )
                        )
                        lastReportedFaviconUrl = rt.currentFaviconUrl
                        hasReportedFaviconUrl = true
                        if (pendingNav != null) {
                            emitTitleChangedIfNeeded(rt)
                            emitPageFinishedEvent(cmd.id, rt, pendingNav)
                        } else {
                            emitTitleChangedIfNeeded(rt)
                        }
                    }
                    WebViewIpcPacketTypes.CMD_CALL_COMM_FN -> {
                        val rt = requireRuntime()
                        val name = cmd.payload["name"]?.asString().orEmpty()
                        val payloadJson = cmd.payload["payloadJson"]?.asString().orEmpty()
                        val (callResult, dirty, pendingNav) = executeCapturingNav(cmd) {
                            val res = rt.callGuestCommunicationFunction(name, payloadJson)
                            val tiles = rt.renderDirtyTiles()
                            res to tiles
                        }
                        val (hasResult, resultStr) = callResult
                        if (dirty.isNotEmpty()) emitDirtyFrameTiles(rt, dirty)
                        sendOk(
                            cmd,
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "hasResult" to BinaryValue.ofBoolean(hasResult),
                                    "result" to (resultStr?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                                    "commandId" to BinaryValue.ofLong(cmd.id),
                                    "url" to BinaryValue.ofString(rt.currentUrl),
                                    "title" to BinaryValue.ofString(rt.currentTitle),
                                    "faviconUrl" to faviconBinaryValue(rt.currentFaviconUrl),
                                    "canGoBack" to BinaryValue.ofBoolean(rt.canGoBack),
                                    "canGoForward" to BinaryValue.ofBoolean(rt.canGoForward),
                                    "pageFinished" to BinaryValue.ofBoolean(pendingNav != null),
                                    "pageFinishedUrl" to BinaryValue.ofString(pendingNav?.first ?: rt.currentUrl)
                                )
                            )
                        )
                        lastReportedFaviconUrl = rt.currentFaviconUrl
                        hasReportedFaviconUrl = true
                        if (pendingNav != null) {
                            emitTitleChangedIfNeeded(rt)
                            emitPageFinishedEvent(cmd.id, rt, pendingNav)
                        } else {
                            emitTitleChangedIfNeeded(rt)
                        }
                    }
                    WebViewIpcPacketTypes.CMD_POST_MESSAGE -> {
                        val rt = requireRuntime()
                        val msg = cmd.payload["message"]?.asString().orEmpty()
                        executeActionWithOptionalNav(cmd, rt) {
                            rt.deliverHostMessage(msg)
                            rt.renderDirtyTiles()
                        }
                    }
                    WebViewIpcPacketTypes.CMD_REGISTER_BRIDGE_FN -> {
                        runtime?.registerHostBridgeName(cmd.payload["name"]?.asString().orEmpty())
                        sendOk(cmd, BinaryValue.Null)
                    }
                    WebViewIpcPacketTypes.CMD_UNREGISTER_BRIDGE_FN -> {
                        runtime?.unregisterHostBridgeName(cmd.payload["name"]?.asString().orEmpty())
                        sendOk(cmd, BinaryValue.Null)
                    }
                    WebViewIpcPacketTypes.CMD_ADD_USER_SCRIPT -> {
                        runtime?.addUserScript(cmd.payload["script"]?.asString().orEmpty())
                        sendOk(cmd, BinaryValue.Null)
                    }
                    WebViewIpcPacketTypes.CMD_CLEAR_USER_SCRIPTS -> {
                        runtime?.clearUserScripts()
                        sendOk(cmd, BinaryValue.Null)
                    }
                    WebViewIpcPacketTypes.CMD_CLEAR_HTTP_CACHE -> {
                        val rt = requireRuntime()
                        rt.clearHttpCache()
                        sendOk(cmd, BinaryValue.Null)
                    }
                    WebViewIpcPacketTypes.CMD_RESIZE -> {
                        val rt = requireRuntime()
                        val w = cmd.payload["width"]?.asInt(rt.viewportWidth) ?: rt.viewportWidth
                        val h = cmd.payload["height"]?.asInt(rt.viewportHeight) ?: rt.viewportHeight
                        val tiles = rt.resizeViewport(w, h)
                        sendOk(cmd, buildTilesPayload(rt, tiles))
                    }
                    WebViewIpcPacketTypes.CMD_SET_CONTENT_INSETS -> {
                        val rt = requireRuntime()
                        val top = (cmd.payload["top"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val right = (cmd.payload["right"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val bottom = (cmd.payload["bottom"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val left = (cmd.payload["left"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val tiles = rt.setContentInsets(top, right, bottom, left)
                        sendOk(cmd, buildTilesPayload(rt, tiles))
                    }
                    WebViewIpcPacketTypes.CMD_SET_COLOR_SCHEME -> {
                        val rt = requireRuntime()
                        val prefersDark = cmd.payload["prefersDarkColorScheme"]?.asBoolean(false) ?: false
                        val tiles = rt.setPrefersDarkColorScheme(prefersDark)
                        sendOk(cmd, buildTilesPayload(rt, tiles))
                    }
                    WebViewIpcPacketTypes.CMD_POINTER_EVENT -> {
                        val rt = requireRuntime()
                        val kind = cmd.payload["kind"]?.asString().orEmpty()
                        val x = (cmd.payload["x"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val y = (cmd.payload["y"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val button = cmd.payload["button"]?.asInt(0) ?: 0
                        executeActionWithOptionalNav(cmd, rt) { rt.handlePointerEvent(kind, x, y, button) }
                    }
                    WebViewIpcPacketTypes.CMD_WHEEL_EVENT -> {
                        val rt = requireRuntime()
                        val x = (cmd.payload["x"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val y = (cmd.payload["y"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val dx = (cmd.payload["deltaX"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val dy = (cmd.payload["deltaY"]?.asDouble(0.0) ?: 0.0).toFloat()
                        executeActionWithOptionalNav(cmd, rt) { rt.handleWheelEvent(x, y, dx, dy) }
                    }
                    WebViewIpcPacketTypes.CMD_KEY_EVENT -> {
                        val rt = requireRuntime()
                        executeActionWithOptionalNav(cmd, rt) {
                            rt.handleKeyEvent(
                                kind = cmd.payload["kind"]?.asString().orEmpty(),
                                key = cmd.payload["key"]?.asString().orEmpty(),
                                code = cmd.payload["code"]?.asString().orEmpty(),
                                keyCode = cmd.payload["keyCode"]?.asInt(0) ?: 0,
                                shift = cmd.payload["shift"]?.asBoolean(false) ?: false,
                                ctrl = cmd.payload["ctrl"]?.asBoolean(false) ?: false,
                                alt = cmd.payload["alt"]?.asBoolean(false) ?: false,
                                meta = cmd.payload["meta"]?.asBoolean(false) ?: false,
                                text = cmd.payload["text"]?.asString().orEmpty()
                            )
                        }
                    }
                    WebViewIpcPacketTypes.CMD_FOCUS_EVENT -> {
                        val rt = requireRuntime()
                        val focused = cmd.payload["focused"]?.asBoolean(true) ?: true
                        executeActionWithOptionalNav(cmd, rt) { rt.handleFocusEvent(focused) }
                    }
                    WebViewIpcPacketTypes.CMD_TICK -> {
                        val rt = requireRuntime()
                        val dt = cmd.payload["deltaMs"]?.takeIf { it.isNumber }?.asDouble(0.0)?.toFloat()
                        val tiles = rt.stepPeriodicTick(dt)
                        sendOk(cmd, buildTilesPayload(rt, tiles))
                    }
                    WebViewIpcPacketTypes.CMD_REQUEST_FRAME -> {
                        val rt = requireRuntime()
                        val tiles = rt.renderDirtyTiles()
                        sendOk(cmd, buildTilesPayload(rt, tiles))
                    }
                    WebViewIpcPacketTypes.CMD_DEVTOOLS_ATTACH -> {
                        val rt = requireRuntime()
                        val attached = cmd.payload["attached"]?.asBoolean(false) ?: false
                        rt.setDevToolsAttached(attached)
                        sendOk(cmd, BinaryValue.ofObject(mapOf("attached" to BinaryValue.ofBoolean(attached))))
                    }
                    WebViewIpcPacketTypes.CMD_DEVTOOLS_COMMAND -> {
                        val rt = requireRuntime()
                        val method = cmd.payload["method"]?.asString().orEmpty()
                        val paramsJson = cmd.payload["paramsJson"]?.asString() ?: "{}"
                        val resultJson = rt.handleDevToolsCommand(method, paramsJson)
                        val rendered = rt.renderDirtyTiles()
                        if (rendered.isNotEmpty()) emitDirtyFrameTiles(rt, rendered)
                        sendOk(
                            cmd,
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "type" to BinaryValue.ofString(WebViewIpcPacketTypes.RES_DEVTOOLS_RESULT),
                                    "method" to BinaryValue.ofString(method),
                                    "resultJson" to BinaryValue.ofString(resultJson)
                                )
                            )
                        )
                    }
                    WebViewIpcPacketTypes.CMD_CONTEXT_MENU_HIT_TEST -> {
                        val rt = requireRuntime()
                        val x = (cmd.payload["x"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val y = (cmd.payload["y"]?.asDouble(0.0) ?: 0.0).toFloat()
                        val target = rt.hitTestContextMenu(x, y)
                        sendOk(
                            cmd,
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "type" to BinaryValue.ofString(WebViewIpcPacketTypes.RES_CONTEXT_MENU_HIT_TEST),
                                    "nodeId" to BinaryValue.ofInt(target.nodeId),
                                    "linkUrl" to (target.linkUrl?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                                    "imageUrl" to (target.imageUrl?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                                    "selectedText" to (target.selectedText?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                                    "isEditable" to BinaryValue.ofBoolean(target.isEditable),
                                    "tagName" to BinaryValue.ofString(target.tagName),
                                    "selector" to BinaryValue.ofString(target.selector),
                                    "x" to BinaryValue.ofDouble(target.x.toDouble()),
                                    "y" to BinaryValue.ofDouble(target.y.toDouble())
                                )
                            )
                        )
                    }
                    WebViewIpcPacketTypes.EVT_PLUGIN_EVENT -> {
                        val rt = requireRuntime()
                        val pluginId = cmd.payload["pluginId"]?.asString().orEmpty()
                        val eventName = cmd.payload["eventName"]?.asString().orEmpty()
                        val eventPayload = cmd.payload["payload"]?.takeIf { !it.isNull }
                        rt.dispatchWorkerPluginEvent(pluginId, eventName, eventPayload)
                        val tiles = rt.renderDirtyTiles()
                        if (tiles.isNotEmpty()) emitDirtyFrameTiles(rt, tiles)
                        emitTitleChangedIfNeeded(rt)
                        emitFaviconChangedIfNeeded(rt)
                    }
                    WebViewIpcPacketTypes.CMD_PING -> {
                        sendOk(cmd, BinaryValue.ofObject(mapOf("alive" to BinaryValue.ofBoolean(true))))
                    }
                    WebViewIpcPacketTypes.CMD_SHUTDOWN -> {
                        sendOk(cmd, BinaryValue.Null)
                        shutdownFlag.store(true)
                    }
                    else -> {
                        sendError(cmd, "Unsupported WebView worker command: '${cmd.type}'")
                    }
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                sendError(cmd, t.message ?: t::class.simpleName ?: "WorkerCommandFailed")
            }
        }

        private fun callHostBridgeSynchronously(name: String, payloadJson: String): String {
            val reply = sendHostRpcSynchronously(
                type = WebViewIpcPacketTypes.EVT_BRIDGE_CALL,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "name" to BinaryValue.ofString(name),
                        "payloadJson" to BinaryValue.ofString(payloadJson)
                    )
                ),
                label = "bridge call '$name'"
            )
            return reply.payload["result"]?.asString().orEmpty()
        }

        private fun callHostPluginRequestSynchronously(
            pluginId: String,
            command: String,
            payload: BinaryValue?
        ): BinaryValue? {
            val reply = sendHostRpcSynchronously(
                type = WebViewIpcPacketTypes.CMD_PLUGIN_REQUEST,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "pluginId" to BinaryValue.ofString(pluginId),
                        "command" to BinaryValue.ofString(command),
                        "payload" to (payload ?: BinaryValue.Null)
                    )
                ),
                label = "plugin request '$pluginId.$command'"
            )
            if (reply.error != null) {
                throw IllegalStateException(reply.error)
            }
            return reply.payload["result"]?.takeIf { !it.isNull }
        }

        private fun sendHostRpcSynchronously(
            type: String,
            payload: BinaryValue,
            label: String
        ): IpcPacket {
            val reqId = nextPacketId.fetchAndAdd(1L)
            val deferred = CompletableDeferred<IpcPacket>()
            withPendingLock { pendingBridgeReplies[reqId] = deferred }
            val sent = withSendLock {
                connection.sendPacket(
                    IpcPacket(
                        id = reqId,
                        type = type,
                        payload = payload
                    )
                )
            }
            if (!sent) {
                withPendingLock { pendingBridgeReplies.remove(reqId) }
                throw IllegalStateException("Failed to transmit host $label")
            }
            val reply = runBlocking { withTimeoutOrNull(BRIDGE_RPC_TIMEOUT_MS) { deferred.await() } }
            if (reply == null) {
                withPendingLock { pendingBridgeReplies.remove(reqId) }
                throw IllegalStateException("Timed out waiting for host reply to $label")
            }
            return reply
        }

        private fun emitDirtyFrameTiles(rt: WebViewWorkerRuntime, tiles: List<AlienDirtyTile>) {
            if (tiles.isEmpty()) return
            sendEvent(WebViewIpcPacketTypes.EVT_FRAME_TILES, buildTilesPayload(rt, tiles))
        }

        private fun buildTilesPayload(rt: WebViewWorkerRuntime, tiles: List<AlienDirtyTile>): BinaryValue {
            val tileElements = tiles.map { t ->
                BinaryValue.ofObject(
                    linkedMapOf(
                        "x" to BinaryValue.ofInt(t.x),
                        "y" to BinaryValue.ofInt(t.y),
                        "w" to BinaryValue.ofInt(t.width),
                        "h" to BinaryValue.ofInt(t.height),
                        "rgba" to BinaryValue.ofBytes(t.rgbaBytes)
                    )
                )
            }
            return BinaryValue.ofObject(
                linkedMapOf(
                    "frameWidth" to BinaryValue.ofInt(rt.viewportWidth),
                    "frameHeight" to BinaryValue.ofInt(rt.viewportHeight),
                    "frameSeq" to BinaryValue.ofLong(rt.frameSequence),
                    "tiles" to BinaryValue.ofArray(tileElements)
                )
            )
        }

        private inline fun <T> executeCapturingNav(
            cmd: IpcPacket,
            block: () -> Pair<T, List<AlienDirtyTile>>
        ): Triple<T, List<AlienDirtyTile>, Triple<String, Boolean, Boolean>?> {
            activeCommandId = cmd.id
            bufferedPageFinished = null
            return try {
                val (res, tiles) = block()
                val finished = bufferedPageFinished
                Triple(res, tiles, finished)
            } finally {
                activeCommandId = null
                bufferedPageFinished = null
            }
        }

        private inline fun executeNavCommand(
            cmd: IpcPacket,
            rt: WebViewWorkerRuntime,
            block: () -> List<AlienDirtyTile>
        ) {
            activeCommandId = cmd.id
            bufferedPageFinished = null
            val tiles = try {
                block()
            } catch (t: Throwable) {
                activeCommandId = null
                bufferedPageFinished = null
                throw t
            }
            val finished = bufferedPageFinished
            activeCommandId = null
            bufferedPageFinished = null
            if (tiles.isNotEmpty()) emitDirtyFrameTiles(rt, tiles)
            sendOk(
                cmd,
                navStatePayload(
                    rt = rt,
                    commandId = cmd.id,
                    pageFinished = finished != null,
                    pageFinishedUrl = finished?.first
                )
            )
            // Title and favicon are already delivered in RES_OK; updating snapshots avoids duplicate events.
            lastReportedTitle = rt.currentTitle
            lastReportedFaviconUrl = rt.currentFaviconUrl
            hasReportedFaviconUrl = true
            if (finished != null) {
                emitPageFinishedEvent(cmd.id, rt, finished)
            }
        }

        private inline fun executeActionWithOptionalNav(
            cmd: IpcPacket,
            rt: WebViewWorkerRuntime,
            block: () -> List<AlienDirtyTile>
        ) {
            val (_, tiles, finished) = executeCapturingNav(cmd) { Unit to block() }
            if (tiles.isNotEmpty()) emitDirtyFrameTiles(rt, tiles)
            if (finished != null) {
                sendOk(
                    cmd,
                    navStatePayload(
                        rt = rt,
                        commandId = cmd.id,
                        pageFinished = true,
                        pageFinishedUrl = finished.first
                    )
                )
                emitTitleChangedIfNeeded(rt)
                lastReportedFaviconUrl = rt.currentFaviconUrl
                hasReportedFaviconUrl = true
                emitPageFinishedEvent(cmd.id, rt, finished)
            } else {
                emitTitleChangedIfNeeded(rt)
                emitFaviconChangedIfNeeded(rt)
                sendOk(cmd, BinaryValue.Null)
            }
        }

        private fun navStatePayload(
            rt: WebViewWorkerRuntime,
            commandId: Long = 0L,
            pageFinished: Boolean = false,
            pageFinishedUrl: String? = null
        ): BinaryValue =
            BinaryValue.ofObject(
                linkedMapOf(
                    "commandId" to BinaryValue.ofLong(commandId),
                    "url" to BinaryValue.ofString(rt.currentUrl),
                    "title" to BinaryValue.ofString(rt.currentTitle),
                    "faviconUrl" to faviconBinaryValue(rt.currentFaviconUrl),
                    "canGoBack" to BinaryValue.ofBoolean(rt.canGoBack),
                    "canGoForward" to BinaryValue.ofBoolean(rt.canGoForward),
                    "pageFinished" to BinaryValue.ofBoolean(pageFinished),
                    "pageFinishedUrl" to BinaryValue.ofString(pageFinishedUrl ?: rt.currentUrl)
                )
            )

        private fun faviconBinaryValue(url: String?): BinaryValue =
            url?.takeIf { it.isNotBlank() }?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null

        private fun emitTitleChangedIfNeeded(rt: WebViewWorkerRuntime) {
            val current = rt.currentTitle
            if (current != lastReportedTitle) {
                lastReportedTitle = current
                sendEvent(
                    WebViewIpcPacketTypes.EVT_TITLE_CHANGED,
                    BinaryValue.ofObject(mapOf("title" to BinaryValue.ofString(current)))
                )
            }
        }

        private fun emitFaviconChangedIfNeeded(rt: WebViewWorkerRuntime) {
            val current = rt.currentFaviconUrl
            if (!hasReportedFaviconUrl || current != lastReportedFaviconUrl) {
                if (!hasReportedFaviconUrl && current == null) {
                    return
                }
                hasReportedFaviconUrl = true
                lastReportedFaviconUrl = current
                sendEvent(
                    WebViewIpcPacketTypes.EVT_FAVICON_CHANGED,
                    BinaryValue.ofObject(mapOf("faviconUrl" to faviconBinaryValue(current)))
                )
            }
        }

        private fun emitPageFinishedEvent(
            commandId: Long,
            rt: WebViewWorkerRuntime,
            finished: Triple<String, Boolean, Boolean>
        ) {
            sendEvent(
                WebViewIpcPacketTypes.EVT_PAGE_FINISHED,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "commandId" to BinaryValue.ofLong(commandId),
                        "url" to BinaryValue.ofString(finished.first),
                        "title" to BinaryValue.ofString(rt.currentTitle),
                        "faviconUrl" to faviconBinaryValue(rt.currentFaviconUrl),
                        "canGoBack" to BinaryValue.ofBoolean(finished.second),
                        "canGoForward" to BinaryValue.ofBoolean(finished.third)
                    )
                )
            )
        }

        private fun emitJsError(err: String) {
            sendEvent(
                WebViewIpcPacketTypes.EVT_JS_ERROR,
                BinaryValue.ofObject(mapOf("error" to BinaryValue.ofString(err)))
            )
        }

        private fun sendOk(req: IpcPacket, payload: BinaryValue): Boolean {
            return withSendLock {
                connection.sendPacket(
                    IpcPacket(
                        id = nextPacketId.fetchAndAdd(1L),
                        type = WebViewIpcPacketTypes.RES_OK,
                        replyToId = req.id,
                        payload = payload
                    )
                )
            }
        }

        private fun sendError(req: IpcPacket, message: String) {
            withSendLock {
                connection.sendPacket(
                    IpcPacket(
                        id = nextPacketId.fetchAndAdd(1L),
                        type = WebViewIpcPacketTypes.RES_ERROR,
                        replyToId = req.id,
                        error = message
                    )
                )
            }
        }

        private fun sendEvent(type: String, payload: BinaryValue) {
            withSendLock {
                connection.sendPacket(
                    IpcPacket(
                        id = nextPacketId.fetchAndAdd(1L),
                        type = type,
                        payload = payload
                    )
                )
            }
        }

        private inline fun <T> withSendLock(block: () -> T): T =
            sendLock.withLock(block)

        private fun requireRuntime(): WebViewWorkerRuntime =
            runtime ?: throw IllegalStateException("WebView worker runtime not initialized")

        private fun failAllBridgeWaiters(error: Throwable) {
            val snap = withPendingLock {
                val list = pendingBridgeReplies.values.toList()
                pendingBridgeReplies.clear()
                list
            }
            for (d in snap) {
                d.completeExceptionally(error)
            }
        }

        private inline fun <T> withPendingLock(block: () -> T): T =
            pendingLock.withLock(block)
    }
}

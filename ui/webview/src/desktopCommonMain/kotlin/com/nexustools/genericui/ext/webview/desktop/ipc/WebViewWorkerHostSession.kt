@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.ipc

import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.knode.codecs.BinaryObjectCodec
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcConfig
import com.nexustools.knode.ipc.IpcConnection
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.ipc.IpcServer
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.ext.webview.WebViewContextMenuTarget
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewCoreFeaturePlugins
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.system.SystemWebViewBridgeDispatcher
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

/**
 * Owns the dedicated isolated OS worker process, `knode:extensions:ipc` BinaryJson transport,
 * framebuffer tile receiver, navigation/JS/bridge RPC dispatching, and automatic crash recovery
 * for a single desktop [com.nexustools.genericui.ext.webview.WebView] instance.
 */
class WebViewWorkerHostSession(
    val webViewConfig: WebViewConfig,
    initialWidth: Int = webViewConfig.initialViewportWidth.coerceAtLeast(1),
    initialHeight: Int = webViewConfig.initialViewportHeight.coerceAtLeast(1)
) {
    companion object {
        private const val IPC_MAX_PACKET_BYTES: Int = 32 * 1024 * 1024
        private const val STARTUP_CONNECT_TIMEOUT_MS: Int = 20_000
        private const val DEFAULT_RPC_TIMEOUT_MS: Long = 15_000L
        private const val EVAL_JS_RPC_TIMEOUT_MS: Long = 60_000L
        private const val NAV_RPC_TIMEOUT_MS: Long = 120_000L
        private const val SHUTDOWN_GRACE_MS: Int = 500
        private const val MAX_TRACKED_PAGE_FINISHED_IDS: Int = 128
        private val nextSessionOrdinal = AtomicLong(1L)
    }

    val resolvedRuntimeConfig: WebViewResolvedRuntimeConfig =
        WebViewRuntimeConfigResolver.resolve(webViewConfig)

    private val initialDarkTheme: Boolean =
        com.nexustools.genericui.ext.webview.WebViewThemeResolver.isDark(configMode = webViewConfig.themeMode)
    val sessionId: Long = nextSessionOrdinal.fetchAndAdd(1L)
    val webViewId: String = "wv-${WebViewWorkerLauncher.currentOsProcessId()}-$sessionId"
    val framebuffer: WebViewHostFramebuffer = WebViewHostFramebuffer(
        initialWidth,
        initialHeight,
        initialDarkTheme = initialDarkTheme
    )

    private val bridgeDispatcher = SystemWebViewBridgeDispatcher()
    private val lifecycleMutex = Mutex()
    private val mapLock = KNodePlatformLock()
    private val pendingReplies = LinkedHashMap<Long, WebViewHostRpcWaiter>()
    private val recoveryWaiters = ArrayList<Pair<Int, CompletableDeferred<Boolean>>>()
    private val nextRequestId = AtomicLong(1L)
    private val disposedFlag = AtomicBoolean(false)
    private val hasStartedOnce = AtomicBoolean(false)
    private val restartingFlag = AtomicBoolean(false)
    private val loadingFlag = AtomicBoolean(false)
    private val sessionBoundToUiLoop = AtomicBoolean(false)
    private val startupScheduledFlag = AtomicBoolean(false)
    private val resizeDispatchQueued = AtomicBoolean(false)
    private val pendingResizeW = AtomicInt(initialWidth.coerceAtLeast(1))
    private val pendingResizeH = AtomicInt(initialHeight.coerceAtLeast(1))
    private val syncedResizeW = AtomicInt(-1)
    private val syncedResizeH = AtomicInt(-1)
    private val insetsDispatchQueued = AtomicBoolean(false)
    private val moveDispatchQueued = AtomicBoolean(false)
    private val pendingMoveXBits = AtomicInt(0)
    private val pendingMoveYBits = AtomicInt(0)
    private val pendingMoveButton = AtomicInt(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val commandChannel = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val commandWorkerJob: Job = scope.launch {
        for (task in commandChannel) {
            if (disposedFlag.load()) break
            try {
                task()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                if (!disposedFlag.load()) {
                    val msg = t.message ?: t::class.simpleName ?: "WebViewWorkerCommandError"
                    postCallbackToUi(forceAsync = true) {
                        onJavaScriptError?.invoke("WebView command error: $msg")
                    }
                }
            }
        }
    }

    private var ipcServer: IpcServer? = null
    private var activeConnection: IpcConnection? = null
    private var workerProcess: WebViewWorkerProcessHandle? = null
    private var readerJob: Job? = null
    private var readySignal: kotlinx.coroutines.CompletableDeferred<IpcPacket>? = null
    private var workerEngineNameState: String = "AlienRenderSession+NJS"

    private var viewportWidth: Int = initialWidth.coerceAtLeast(1)
    private var viewportHeight: Int = initialHeight.coerceAtLeast(1)
    private var currentUrlState: String? = null
    private var currentTitleState: String? = null
    private var currentFaviconUrlState: String? = null
    private var lastLoadedHtml: String? = null
    private var lastLoadedBaseUrl: String? = null
    private var lastLoadedWasHtml: Boolean = false
    private var canGoBackState: Boolean = false
    private var canGoForwardState: Boolean = false

    private val registeredBridgeFunctions = LinkedHashSet<String>()
    private val userScripts = ArrayList<String>()
    private val handledPageFinishedCommandIds = LinkedHashSet<Long>()

    var workerCrashCount: Int = 0
        private set
    var workerRestartCount: Int = 0
        private set

    var onWebMessageReceived: ((String) -> Unit)? = null
    var onPageFinished: ((String) -> Unit)? = null
    var onTitleChanged: ((String) -> Unit)? = null
    var onFaviconChanged: ((String?) -> Unit)? = null
    var onLoadingChanged: ((Boolean) -> Unit)? = null
    var onNavStateChanged: ((canGoBack: Boolean, canGoForward: Boolean) -> Unit)? = null
    var onConsoleMessage: ((WebViewConsoleMessage) -> Unit)? = null
    var onJavaScriptError: ((String) -> Unit)? = null
    var onViewportRedraw: (() -> Unit)? = null
    var onWorkerRestarted: ((newPid: Long, restartCount: Int) -> Unit)? = null
    var onInspectNodeRequested: ((nodeId: Int, x: Float, y: Float) -> Unit)? = null
    var onWebViewContextMenuRequested: ((WebViewContextMenuTarget) -> Unit)? = null
    var onFullscreenRequested: ((Boolean) -> Unit)? = null
    var onPointerLockRequested: ((Boolean) -> Unit)? = null

    private val devToolsEventListeners = ArrayList<(method: String, paramsJson: String) -> Unit>()
    private var devToolsAttachedState: Boolean = webViewConfig.enableDevTools
    private var prefersDarkColorSchemeState: Boolean = initialDarkTheme
    var latestContentInsets: EdgeInsets = EdgeInsets.ZERO
        private set
    private var pendingInsetTopPx: Float = 0f
    private var pendingInsetRightPx: Float = 0f
    private var pendingInsetBottomPx: Float = 0f
    private var pendingInsetLeftPx: Float = 0f
    private var syncedInsetTopPx: Float = 0f
    private var syncedInsetRightPx: Float = 0f
    private var syncedInsetBottomPx: Float = 0f
    private var syncedInsetLeftPx: Float = 0f
    private val pluginSessionAttached = AtomicBoolean(false)
    private val hostPluginContext: WebViewHostPluginContext = WebViewHostPluginContext(
        webViewId = webViewId,
        config = webViewConfig,
        workerEventEmitter = { pluginId, eventName, payload ->
            emitWorkerPluginEvent(pluginId, eventName, payload)
        },
        fullscreenRequester = { fs ->
            postCallbackToUi(forceAsync = true) { onFullscreenRequested?.invoke(fs) }
        },
        pointerLockRequester = { locked ->
            postCallbackToUi(forceAsync = true) { onPointerLockRequested?.invoke(locked) }
        }
    )

    init {
        WebViewCoreFeaturePlugins.ensureRegistered()
    }

    private data class NavReplyOutcome(
        val resolvedUrl: String,
        val title: String?,
        val titleChanged: Boolean,
        val faviconUrl: String?,
        val faviconChanged: Boolean,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        val navChanged: Boolean,
        val tilesApplied: Boolean,
        val pageFinished: Boolean,
        val pageFinishedUrl: String,
        val wasLoading: Boolean,
        val errorMessage: String?
    )

    private inline fun <T> withPendingLock(block: () -> T): T =
        mapLock.withLock(block)

    val currentWorkerPid: Long?
        get() = workerProcess?.pid

    val isWorkerAlive: Boolean
        get() = workerProcess?.isAlive() == true && activeConnection?.isClosed == false

    val engineSummary: String
        get() = workerEngineNameState

    fun getCurrentUrl(): String? = withPendingLock { currentUrlState }

    fun getCurrentTitle(): String? = withPendingLock { currentTitleState }

    fun getCurrentFaviconUrl(): String? = withPendingLock { currentFaviconUrlState }

    fun isLoading(): Boolean = loadingFlag.load()

    fun canGoBack(): Boolean = withPendingLock { canGoBackState }

    fun canGoForward(): Boolean = withPendingLock { canGoForwardState }

    private fun shouldMarshalCallbacksToUi(): Boolean =
        sessionBoundToUiLoop.load() || WebViewHostUiBridge.isUiLoopActive()

    private fun shouldUseNonBlockingUiMode(): Boolean {
        if (WebViewHostUiBridge.isUiLoopActive()) {
            sessionBoundToUiLoop.store(true)
            WebViewHostUiBridge.ensureUiThreadBoundIfActive()
            return true
        }
        return sessionBoundToUiLoop.load()
    }

    private fun postCallbackToUi(forceAsync: Boolean = true, block: () -> Unit) {
        if (disposedFlag.load()) return
        if (!shouldMarshalCallbacksToUi()) {
            block()
            return
        }
        WebViewHostUiBridge.postToUi(
            requireUiLoop = true,
            forceAsync = forceAsync,
            block = {
                if (!disposedFlag.load()) {
                    block()
                }
            }
        )
    }

    private fun dispatchBackground(block: suspend () -> Unit) {
        if (disposedFlag.load()) return
        commandChannel.trySend(block)
    }

    fun ensureStarted() {
        check(!disposedFlag.load()) { "WebViewWorkerHostSession($webViewId) is already disposed" }
        startupScheduledFlag.store(true)
        runBlocking {
            lifecycleMutex.withLock {
                ensureStartedLocked()
            }
        }
    }

    fun ensureStartedAsync() {
        if (disposedFlag.load()) return
        if (!startupScheduledFlag.compareAndSet(false, true)) return
        dispatchBackground {
            lifecycleMutex.withLock {
                ensureStartedLocked()
            }
        }
    }

    fun ensureStartedSmart() {
        if (shouldUseNonBlockingUiMode()) {
            ensureStartedAsync()
        } else {
            ensureStarted()
        }
    }

    private suspend fun ensureStartedLocked(replayDocumentOnRecovery: Boolean = true) {
        check(!disposedFlag.load()) { "WebViewWorkerHostSession($webViewId) is already disposed" }
        val conn = activeConnection
        val proc = workerProcess
        if (conn != null && !conn.isClosed && proc != null && proc.isAlive()) {
            return
        }
        if (hasStartedOnce.load()) {
            recoverWorkerIfDeadLocked(replayDocument = replayDocumentOnRecovery)
            return
        }
        cleanupTransportLocked()
        spawnAndInitializeLocked()
    }

    private suspend fun spawnAndInitializeLocked() {
        IpcExtension.registerProviders()

        val attemptOrdinal = workerRestartCount + 1
        val channelName = "$webViewId-ch-$attemptOrdinal-${nextRequestId.load()}"
        val runtimeDir = WebViewWorkerLauncher.resolveRuntimeDirectory(webViewId)
        val ipcConfig = IpcConfig(
            connectTimeoutMs = STARTUP_CONNECT_TIMEOUT_MS,
            maxPacketBytes = IPC_MAX_PACKET_BYTES,
            pipeBufferSizeBytes = 65_536
        )

        val connectedDeferred = kotlinx.coroutines.CompletableDeferred<IpcConnection>()
        val server = IpcServer()
        val started = server.start(
            channelName = channelName,
            runtimeDir = runtimeDir,
            config = ipcConfig
        ) { connection ->
            if (!connectedDeferred.complete(connection)) {
                connection.close()
            }
        }
        if (!started) {
            server.close()
            throw IllegalStateException("Failed to start IPC server for WebView worker '$channelName'")
        }
        val address = server.address
            ?: run {
                server.close()
                throw IllegalStateException("IPC server started without channel address for '$channelName'")
            }

        ipcServer = server
        readySignal = kotlinx.coroutines.CompletableDeferred()

        val proc = try {
            WebViewWorkerLauncher.spawnWorker(
                address = address,
                webViewId = webViewId,
                config = resolvedRuntimeConfig
            )
        } catch (t: Throwable) {
            server.close()
            ipcServer = null
            if (t is CancellationException || t is Error) throw t
            throw IllegalStateException("Failed to spawn isolated WebView worker OS process: ${t.message}", t)
        }
        workerProcess = proc

        val exitedEarly = CompletableDeferred<Unit>()
        val cancelExitWatch = proc.watchExit(scope) {
            exitedEarly.complete(Unit)
        }
        val connection = try {
            withTimeoutOrNull(STARTUP_CONNECT_TIMEOUT_MS.toLong()) {
                select<IpcConnection> {
                    connectedDeferred.onAwait { it }
                    exitedEarly.onAwait {
                        throw IllegalStateException(
                            "WebView worker process exited before IPC connect (${proc.diagnosticsSummary()})"
                        )
                    }
                }
            }
        } catch (t: Throwable) {
            cancelExitWatch()
            if (proc.isAlive()) proc.killForcibly()
            proc.closeHandle()
            server.close()
            ipcServer = null
            workerProcess = null
            throw t
        } ?: run {
            cancelExitWatch()
            val diag = proc.diagnosticsSummary()
            proc.killForcibly()
            proc.closeHandle()
            server.close()
            ipcServer = null
            workerProcess = null
            throw IllegalStateException(
                "Timed out after ${STARTUP_CONNECT_TIMEOUT_MS}ms waiting for worker IPC connection ($diag)"
            )
        }
        cancelExitWatch()

        activeConnection = connection
        readerJob = scope.launch {
            runReaderLoop(connection, proc)
        }

        val readyPkt = withTimeoutOrNull(STARTUP_CONNECT_TIMEOUT_MS.toLong()) {
            readySignal?.await()
        } ?: run {
            val diag = proc.diagnosticsSummary()
            cleanupTransportLocked()
            throw IllegalStateException("Timed out waiting for worker ready handshake ($diag)")
        }
        readyPkt.payload["engineName"]?.asString()?.takeIf { it.isNotBlank() }?.let {
            workerEngineNameState = it
        }

        sendInitLocked(connection)
        hasStartedOnce.store(true)
        if (pluginSessionAttached.compareAndSet(false, true)) {
            for (plugin in WebViewFeaturePluginRegistry.all()) {
                plugin.onHostSessionAttached(hostPluginContext)
            }
        }
    }

    private suspend fun sendInitLocked(connection: IpcConnection) {
        val (insetTop, insetRight, insetBottom, insetLeft) = withPendingLock {
            floatArrayOf(pendingInsetTopPx, pendingInsetRightPx, pendingInsetBottomPx, pendingInsetLeftPx)
        }
        val initPayload = BinaryValue.ofObject(
            linkedMapOf(
                "width" to BinaryValue.ofInt(viewportWidth),
                "height" to BinaryValue.ofInt(viewportHeight),
                "contentInsetTop" to BinaryValue.ofDouble(insetTop.toDouble()),
                "contentInsetRight" to BinaryValue.ofDouble(insetRight.toDouble()),
                "contentInsetBottom" to BinaryValue.ofDouble(insetBottom.toDouble()),
                "contentInsetLeft" to BinaryValue.ofDouble(insetLeft.toDouble()),
                "enableJavaScript" to BinaryValue.ofBoolean(webViewConfig.enableJavaScript),
                "domStorageEnabled" to BinaryValue.ofBoolean(webViewConfig.domStorageEnabled),
                "enableDevTools" to BinaryValue.ofBoolean(webViewConfig.enableDevTools),
                "allowFileAccess" to BinaryValue.ofBoolean(webViewConfig.allowFileAccess),
                "userAgentOverride" to (webViewConfig.userAgentOverride?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "prefersDarkColorScheme" to BinaryValue.ofBoolean(prefersDarkColorSchemeState),
                "capabilities" to resolvedRuntimeConfig.capabilities.toBinaryValue(),
                "httpCacheEnabled" to BinaryValue.ofBoolean(resolvedRuntimeConfig.httpCache.enabled),
                "httpCacheDirectoryPath" to BinaryValue.ofString(resolvedRuntimeConfig.httpCacheDirectoryPath),
                "httpCacheMaxTotalBytes" to BinaryValue.ofLong(resolvedRuntimeConfig.httpCache.maxTotalBytes),
                "httpCacheMaxEntryBytes" to BinaryValue.ofLong(resolvedRuntimeConfig.httpCache.maxEntryBytes),
                "httpCacheMaxEntries" to BinaryValue.ofInt(resolvedRuntimeConfig.httpCache.maxEntries),
                "httpCacheHeuristicFreshnessPercent" to BinaryValue.ofInt(resolvedRuntimeConfig.httpCache.heuristicFreshnessPercent),
                "httpCacheMaxHeuristicFreshnessSeconds" to BinaryValue.ofLong(resolvedRuntimeConfig.httpCache.maxHeuristicFreshnessSeconds),
                "httpCacheStaleWhileRevalidate" to BinaryValue.ofBoolean(resolvedRuntimeConfig.httpCache.staleWhileRevalidate),
                "httpCacheStaleIfError" to BinaryValue.ofBoolean(resolvedRuntimeConfig.httpCache.staleIfError),
                "profileDirectory" to (webViewConfig.profileDirectory?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "persistCookies" to BinaryValue.ofBoolean(webViewConfig.persistCookies)
            )
        )
        val reply = sendRequestOnConnectionSuspend(
            connection = connection,
            type = WebViewIpcPacketTypes.CMD_INIT,
            payload = initPayload,
            timeoutMs = DEFAULT_RPC_TIMEOUT_MS
        )
        if (reply.error != null) {
            throw IllegalStateException("Worker initialization failed: ${reply.error}")
        }
        syncedResizeW.store(viewportWidth)
        syncedResizeH.store(viewportHeight)
        withPendingLock {
            syncedInsetTopPx = insetTop
            syncedInsetRightPx = insetRight
            syncedInsetBottomPx = insetBottom
            syncedInsetLeftPx = insetLeft
        }
        framebuffer.applyDirtyTilesFromPacket(reply)

        val bridgesSnapshot = withPendingLock { registeredBridgeFunctions.toList() }
        for (bridgeName in bridgesSnapshot) {
            sendRequestOnConnectionSuspend(
                connection = connection,
                type = WebViewIpcPacketTypes.CMD_REGISTER_BRIDGE_FN,
                payload = BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString(bridgeName))),
                timeoutMs = DEFAULT_RPC_TIMEOUT_MS
            )
        }
        val userScriptsSnapshot = withPendingLock { userScripts.toList() }
        for (userScript in userScriptsSnapshot) {
            sendRequestOnConnectionSuspend(
                connection = connection,
                type = WebViewIpcPacketTypes.CMD_ADD_USER_SCRIPT,
                payload = BinaryValue.ofObject(mapOf("script" to BinaryValue.ofString(userScript))),
                timeoutMs = DEFAULT_RPC_TIMEOUT_MS
            )
        }
    }

    private suspend fun runReaderLoop(connection: IpcConnection, proc: WebViewWorkerProcessHandle) {
        var unexpectedDisconnect = false
        try {
            while (!disposedFlag.load() && !connection.isClosed) {
                val packet = connection.receivePacket(timeoutMs = 200)
                if (packet == null) {
                    if (connection.isClosed || !proc.isAlive()) {
                        unexpectedDisconnect = !disposedFlag.load()
                        break
                    }
                    continue
                }
                handleIncomingPacket(connection, packet)
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            if (!disposedFlag.load()) {
                unexpectedDisconnect = true
                val errMsg = "Worker IPC channel error: ${t.message ?: t::class.simpleName}"
                postCallbackToUi(forceAsync = true) {
                    onJavaScriptError?.invoke(errMsg)
                }
            }
        } finally {
            failAllPendingWaiters(IllegalStateException("WebView worker IPC connection closed"))
            if (unexpectedDisconnect && !disposedFlag.load()) {
                handleUnexpectedWorkerCrash()
            }
        }
    }

    private fun handleIncomingPacket(connection: IpcConnection, packet: IpcPacket) {
        when (packet.type) {
            WebViewIpcPacketTypes.EVT_READY -> {
                readySignal?.complete(packet)
            }
            WebViewIpcPacketTypes.RES_OK, WebViewIpcPacketTypes.RES_ERROR -> {
                val replyTo = packet.replyToId ?: return
                val waiter = withPendingLock {
                    if (
                        packet.type == WebViewIpcPacketTypes.RES_OK &&
                        (packet.payload["pageFinished"]?.asBoolean(false) == true)
                    ) {
                        if (handledPageFinishedCommandIds.size >= MAX_TRACKED_PAGE_FINISHED_IDS) {
                            val oldest = handledPageFinishedCommandIds.firstOrNull()
                            if (oldest != null) handledPageFinishedCommandIds.remove(oldest)
                        }
                        handledPageFinishedCommandIds.add(replyTo)
                    }
                    pendingReplies.remove(replyTo)
                }
                waiter?.complete(packet)
            }
            WebViewIpcPacketTypes.EVT_FRAME_TILES -> {
                framebuffer.applyDirtyTilesFromPacket(packet)
                postCallbackToUi(forceAsync = true) {
                    onViewportRedraw?.invoke()
                }
            }
            WebViewIpcPacketTypes.EVT_TITLE_CHANGED -> {
                val title = packet.payload["title"]?.asString().orEmpty()
                val changed = withPendingLock {
                    if (currentTitleState == title) {
                        false
                    } else {
                        currentTitleState = title
                        true
                    }
                }
                if (changed) {
                    postCallbackToUi(forceAsync = true) {
                        onTitleChanged?.invoke(title)
                    }
                }
            }
            WebViewIpcPacketTypes.EVT_FAVICON_CHANGED -> {
                val favEl = packet.payload["faviconUrl"]
                val faviconUrl = favEl?.takeIf { !it.isNull }?.asString()?.takeIf { it.isNotEmpty() }
                val changed = withPendingLock {
                    if (currentFaviconUrlState == faviconUrl) {
                        false
                    } else {
                        currentFaviconUrlState = faviconUrl
                        true
                    }
                }
                if (changed) {
                    postCallbackToUi(forceAsync = true) {
                        onFaviconChanged?.invoke(faviconUrl)
                    }
                }
            }
            WebViewIpcPacketTypes.EVT_LOADING_CHANGED -> {
                val loading = packet.payload["loading"]?.asBoolean(false) ?: false
                if (loadingFlag.compareAndSet(!loading, loading)) {
                    postCallbackToUi(forceAsync = true) {
                        onLoadingChanged?.invoke(loading)
                    }
                }
            }
            WebViewIpcPacketTypes.EVT_PAGE_FINISHED -> {
                val cmdId = packet.payload["commandId"]?.asLong(-1L) ?: -1L
                val alreadyHandled = cmdId > 0L && withPendingLock {
                    handledPageFinishedCommandIds.remove(cmdId)
                }
                if (alreadyHandled) {
                    return
                }
                val url = packet.payload["url"]?.asString().orEmpty()
                val title = packet.payload["title"]?.asString()
                val favEl = packet.payload["faviconUrl"]
                val hasFavicon = favEl != null
                val faviconUrl = favEl?.takeIf { !it.isNull }?.asString()?.takeIf { it.isNotEmpty() }
                val rawBack = packet.payload["canGoBack"]
                val rawFwd = packet.payload["canGoForward"]
                var titleChanged = false
                var faviconChanged = false
                var navChanged = false
                var resolvedBack = false
                var resolvedFwd = false
                withPendingLock {
                    if (url.isNotEmpty()) {
                        currentUrlState = url
                    }
                    if (title != null && title != currentTitleState) {
                        currentTitleState = title
                        titleChanged = true
                    }
                    if (hasFavicon && faviconUrl != currentFaviconUrlState) {
                        currentFaviconUrlState = faviconUrl
                        faviconChanged = true
                    }
                    val nextBack = rawBack?.asBoolean(canGoBackState) ?: canGoBackState
                    val nextFwd = rawFwd?.asBoolean(canGoForwardState) ?: canGoForwardState
                    if (nextBack != canGoBackState || nextFwd != canGoForwardState) {
                        canGoBackState = nextBack
                        canGoForwardState = nextFwd
                        navChanged = true
                    }
                    resolvedBack = canGoBackState
                    resolvedFwd = canGoForwardState
                }
                val wasLoading = loadingFlag.compareAndSet(true, false)
                val deliver: () -> Unit = {
                    if (titleChanged && title != null) onTitleChanged?.invoke(title)
                    if (faviconChanged) onFaviconChanged?.invoke(faviconUrl)
                    if (navChanged) onNavStateChanged?.invoke(resolvedBack, resolvedFwd)
                    if (wasLoading) onLoadingChanged?.invoke(false)
                    onPageFinished?.invoke(url)
                }
                if (shouldMarshalCallbacksToUi()) {
                    postCallbackToUi(forceAsync = true, block = deliver)
                } else {
                    // Run unsolicited async pageFinished callbacks off runReaderLoop so re-entrant evaluateJavascript never deadlocks.
                    scope.launch(Dispatchers.Default) {
                        if (!disposedFlag.load()) {
                            deliver()
                        }
                    }
                }
            }
            WebViewIpcPacketTypes.EVT_WEB_MESSAGE -> {
                val message = packet.payload["message"]?.asString() ?: return
                postCallbackToUi(forceAsync = true) {
                    onWebMessageReceived?.invoke(message)
                }
            }
            WebViewIpcPacketTypes.EVT_CONSOLE_MESSAGE -> {
                val msg = WebViewConsoleMessage(
                    level = packet.payload["level"]?.asString("log") ?: "log",
                    message = packet.payload["message"]?.asString().orEmpty(),
                    sourceId = packet.payload["sourceId"]?.asString().orEmpty(),
                    line = packet.payload["line"]?.asInt(0) ?: 0
                )
                postCallbackToUi(forceAsync = true) {
                    onConsoleMessage?.invoke(msg)
                }
            }
            WebViewIpcPacketTypes.EVT_JS_ERROR -> {
                val err = packet.payload["error"]?.asString("Unknown JavaScript error") ?: "Unknown JavaScript error"
                postCallbackToUi(forceAsync = true) {
                    onJavaScriptError?.invoke(err)
                }
            }
            WebViewIpcPacketTypes.EVT_DEVTOOLS_EVENT -> {
                val method = packet.payload["method"]?.asString().orEmpty()
                val paramsJson = packet.payload["paramsJson"]?.asString() ?: "{}"
                if (method.isNotEmpty()) {
                    val snapshot = withPendingLock { devToolsEventListeners.toList() }
                    postCallbackToUi(forceAsync = true) {
                        for (listener in snapshot) {
                            listener(method, paramsJson)
                        }
                        if (method == "Overlay.inspectNodeRequested") {
                            val inspectCb = onInspectNodeRequested
                            if (inspectCb != null) {
                                val parsed = try {
                                    BinaryObjectCodec.jsonToValue(paramsJson)
                                } catch (t: Throwable) {
                                    if (t is CancellationException || t is Error) throw t
                                    println("[GenericUI WebView] Ignoring malformed Overlay.inspectNodeRequested payload: ${t.message}")
                                    BinaryValue.Null
                                }
                                val nodeId = parsed["nodeId"]?.asInt(0) ?: 0
                                val ix = (parsed["x"]?.asDouble(0.0) ?: 0.0).toFloat()
                                val iy = (parsed["y"]?.asDouble(0.0) ?: 0.0).toFloat()
                                if (nodeId > 0) {
                                    inspectCb(nodeId, ix, iy)
                                }
                            }
                        }
                    }
                }
            }
            WebViewIpcPacketTypes.EVT_BRIDGE_CALL -> {
                val fnName = packet.payload["name"]?.asString().orEmpty()
                val payloadJson = packet.payload["payloadJson"]?.asString().orEmpty()
                scope.launch(Dispatchers.Default) {
                    val result = try {
                        bridgeDispatcher.dispatch(fnName, payloadJson)
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is Error) throw t
                        val msg = t.message ?: t::class.simpleName ?: "BridgeHandlerError"
                        "{\"error\":\"${escapeJsonString(msg)}\"}"
                    }
                    connection.sendPacket(
                        IpcPacket(
                            id = nextRequestId.fetchAndAdd(1L),
                            type = WebViewIpcPacketTypes.RES_BRIDGE_CALL,
                            replyToId = packet.id,
                            payload = BinaryValue.ofObject(
                                mapOf("result" to BinaryValue.ofString(result))
                            )
                        )
                    )
                }
            }
            WebViewIpcPacketTypes.CMD_PLUGIN_REQUEST -> {
                val pluginId = packet.payload["pluginId"]?.asString().orEmpty()
                val requestId = packet.payload["command"]?.asString()
                    ?: packet.payload["requestId"]?.asString()
                    ?: ""
                val reqPayload = packet.payload["payload"]?.takeIf { !it.isNull }
                scope.launch(Dispatchers.IO) {
                    var errorMessage: String? = null
                    val result = try {
                        WebViewCoreFeaturePlugins.ensureRegistered()
                        val plugin = WebViewFeaturePluginRegistry.find(pluginId)
                            ?: throw IllegalStateException("No WebViewFeaturePlugin registered for '$pluginId'")
                        plugin.handleHostPluginRequestSuspend(requestId, reqPayload, hostPluginContext)
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is Error) throw t
                        errorMessage = t.message ?: t::class.simpleName ?: "PluginRequestError"
                        null
                    }
                    connection.sendPacket(
                        IpcPacket(
                            id = nextRequestId.fetchAndAdd(1L),
                            type = WebViewIpcPacketTypes.RES_PLUGIN_REQUEST,
                            replyToId = packet.id,
                            error = errorMessage,
                            payload = BinaryValue.ofObject(
                                mapOf("result" to (result ?: BinaryValue.Null))
                            )
                        )
                    )
                }
            }
        }
    }

    private fun handleUnexpectedWorkerCrash() {
        if (disposedFlag.load()) return
        if (!restartingFlag.compareAndSet(false, true)) return
        scope.launch {
            try {
                restartWorkerInternal()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                val msg = "Worker auto-restart failed: ${t.message ?: t::class.simpleName}"
                postCallbackToUi(forceAsync = true) {
                    onJavaScriptError?.invoke(msg)
                }
            } finally {
                restartingFlag.store(false)
                notifyRecoveryWaiters()
            }
        }
    }

    private suspend fun restartWorkerInternal() {
        lifecycleMutex.withLock {
            recoverWorkerIfDeadLocked(replayDocument = true)
        }
    }

    private suspend fun recoverWorkerIfDeadLocked(replayDocument: Boolean) {
        if (disposedFlag.load() || isWorkerAlive) return
        cleanupTransportLocked()
        workerCrashCount++
        workerRestartCount++
        spawnAndInitializeLocked()
        if (replayDocument) {
            replayLastDocumentLocked()
        }
        val newPid = workerProcess?.pid ?: -1L
        val restartCountSnapshot = workerRestartCount
        notifyRecoveryWaiters()
        postCallbackToUi(forceAsync = true) {
            onWorkerRestarted?.invoke(newPid, restartCountSnapshot)
        }
    }

    private suspend fun replayLastDocumentLocked() {
        val conn = activeConnection ?: return
        val wasHtml = withPendingLock { lastLoadedWasHtml }
        val htmlSnapshot = withPendingLock { lastLoadedHtml }
        val baseSnapshot = withPendingLock { lastLoadedBaseUrl }
        val urlSnapshot = withPendingLock { currentUrlState }
        if (wasHtml && htmlSnapshot != null) {
            val pkt = sendRequestOnConnectionSuspend(
                connection = conn,
                type = WebViewIpcPacketTypes.CMD_LOAD_HTML,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "html" to BinaryValue.ofString(htmlSnapshot),
                        "baseUrl" to (baseSnapshot?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null)
                    )
                ),
                timeoutMs = NAV_RPC_TIMEOUT_MS
            )
            val outcome = applyNavStateAndCollectEvents(pkt)
            emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
        } else if (urlSnapshot != null) {
            val pkt = sendRequestOnConnectionSuspend(
                connection = conn,
                type = WebViewIpcPacketTypes.CMD_LOAD_URL,
                payload = BinaryValue.ofObject(
                    mapOf("url" to BinaryValue.ofString(urlSnapshot))
                ),
                timeoutMs = NAV_RPC_TIMEOUT_MS
            )
            val outcome = applyNavStateAndCollectEvents(pkt)
            emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
        }
    }

    private fun notifyLoadingStartedOnCaller() {
        if (loadingFlag.compareAndSet(false, true)) {
            postCallbackToUi(forceAsync = false) {
                onLoadingChanged?.invoke(true)
            }
        }
    }

    private fun ensureLoadingStartedFromBackground() {
        if (loadingFlag.compareAndSet(false, true)) {
            postCallbackToUi(forceAsync = true) {
                onLoadingChanged?.invoke(true)
            }
        }
    }

    fun loadUrl(url: String) {
        withPendingLock {
            currentUrlState = url
            lastLoadedWasHtml = false
            lastLoadedHtml = null
        }
        notifyLoadingStartedOnCaller()
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_LOAD_URL,
            payload = BinaryValue.ofObject(mapOf("url" to BinaryValue.ofString(url))),
            timeoutMs = NAV_RPC_TIMEOUT_MS
        )
        val outcome = applyNavStateAndCollectEvents(reply)
        emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
    }

    fun loadUrlAsync(url: String) {
        if (disposedFlag.load()) return
        withPendingLock {
            currentUrlState = url
            lastLoadedWasHtml = false
            lastLoadedHtml = null
        }
        notifyLoadingStartedOnCaller()
        dispatchBackground {
            ensureLoadingStartedFromBackground()
            try {
                val reply = sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_LOAD_URL,
                    payload = BinaryValue.ofObject(mapOf("url" to BinaryValue.ofString(url))),
                    timeoutMs = NAV_RPC_TIMEOUT_MS
                )
                val outcome = applyNavStateAndCollectEvents(reply)
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            } catch (t: Throwable) {
                handleAsyncNavFailure(url, t)
            }
        }
    }

    fun loadUrlSmart(url: String) {
        if (shouldUseNonBlockingUiMode()) {
            loadUrlAsync(url)
        } else {
            loadUrl(url)
        }
    }

    fun loadHtml(html: String, baseUrl: String? = null) {
        val resolvedBase = baseUrl ?: "about:blank"
        withPendingLock {
            lastLoadedWasHtml = true
            lastLoadedHtml = html
            lastLoadedBaseUrl = baseUrl
            currentUrlState = resolvedBase
        }
        notifyLoadingStartedOnCaller()
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_LOAD_HTML,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "html" to BinaryValue.ofString(html),
                    "baseUrl" to (baseUrl?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null)
                )
            ),
            timeoutMs = NAV_RPC_TIMEOUT_MS
        )
        val outcome = applyNavStateAndCollectEvents(reply)
        emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
    }

    fun loadHtmlAsync(html: String, baseUrl: String? = null) {
        if (disposedFlag.load()) return
        val resolvedBase = baseUrl ?: "about:blank"
        withPendingLock {
            lastLoadedWasHtml = true
            lastLoadedHtml = html
            lastLoadedBaseUrl = baseUrl
            currentUrlState = resolvedBase
        }
        notifyLoadingStartedOnCaller()
        dispatchBackground {
            ensureLoadingStartedFromBackground()
            try {
                val reply = sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_LOAD_HTML,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "html" to BinaryValue.ofString(html),
                            "baseUrl" to (baseUrl?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null)
                        )
                    ),
                    timeoutMs = NAV_RPC_TIMEOUT_MS
                )
                val outcome = applyNavStateAndCollectEvents(reply)
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            } catch (t: Throwable) {
                handleAsyncNavFailure(resolvedBase, t)
            }
        }
    }

    fun loadHtmlSmart(html: String, baseUrl: String? = null) {
        if (shouldUseNonBlockingUiMode()) {
            loadHtmlAsync(html, baseUrl)
        } else {
            loadHtml(html, baseUrl)
        }
    }

    fun reload() {
        notifyLoadingStartedOnCaller()
        val reply = sendRequest(WebViewIpcPacketTypes.CMD_RELOAD, BinaryValue.Null, timeoutMs = NAV_RPC_TIMEOUT_MS)
        val outcome = applyNavStateAndCollectEvents(reply)
        emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
    }

    fun reloadAsync() {
        if (disposedFlag.load()) return
        val fallbackUrl = withPendingLock { currentUrlState.orEmpty() }
        notifyLoadingStartedOnCaller()
        dispatchBackground {
            ensureLoadingStartedFromBackground()
            try {
                val reply = sendRequestSuspend(WebViewIpcPacketTypes.CMD_RELOAD, BinaryValue.Null, timeoutMs = NAV_RPC_TIMEOUT_MS)
                val outcome = applyNavStateAndCollectEvents(reply)
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            } catch (t: Throwable) {
                handleAsyncNavFailure(fallbackUrl, t)
            }
        }
    }

    fun reloadSmart() {
        if (shouldUseNonBlockingUiMode()) reloadAsync() else reload()
    }

    fun stopLoading() {
        if (!isWorkerAlive) return
        sendRequest(WebViewIpcPacketTypes.CMD_STOP_LOADING, BinaryValue.Null)
    }

    fun stopLoadingSmart() {
        if (disposedFlag.load()) return
        val wasLoading = loadingFlag.compareAndSet(true, false)
        if (wasLoading) {
            postCallbackToUi(forceAsync = false) {
                onLoadingChanged?.invoke(false)
            }
        }
        if (!shouldUseNonBlockingUiMode()) {
            stopLoading()
            return
        }
        val conn = activeConnection ?: return
        if (conn.isClosed || workerProcess?.isAlive() != true) return
        scope.launch {
            try {
                sendRequestOnConnectionSuspend(
                    connection = conn,
                    type = WebViewIpcPacketTypes.CMD_STOP_LOADING,
                    payload = BinaryValue.Null,
                    timeoutMs = DEFAULT_RPC_TIMEOUT_MS
                )
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                if (!disposedFlag.load() && isWorkerAlive) {
                    println("[GenericUI WebView] stopLoadingAsync error: ${t.message}")
                }
            }
        }
    }

    fun goBack() {
        val reply = sendRequest(WebViewIpcPacketTypes.CMD_GO_BACK, BinaryValue.Null, timeoutMs = NAV_RPC_TIMEOUT_MS)
        val outcome = applyNavStateAndCollectEvents(reply)
        emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
    }

    fun goBackAsync() {
        if (disposedFlag.load()) return
        val fallbackUrl = withPendingLock { currentUrlState.orEmpty() }
        dispatchBackground {
            try {
                val reply = sendRequestSuspend(WebViewIpcPacketTypes.CMD_GO_BACK, BinaryValue.Null, timeoutMs = NAV_RPC_TIMEOUT_MS)
                val outcome = applyNavStateAndCollectEvents(reply)
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            } catch (t: Throwable) {
                handleAsyncNavFailure(fallbackUrl, t)
            }
        }
    }

    fun goBackSmart() {
        if (shouldUseNonBlockingUiMode()) goBackAsync() else goBack()
    }

    fun goForward() {
        val reply = sendRequest(WebViewIpcPacketTypes.CMD_GO_FORWARD, BinaryValue.Null, timeoutMs = NAV_RPC_TIMEOUT_MS)
        val outcome = applyNavStateAndCollectEvents(reply)
        emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
    }

    fun goForwardAsync() {
        if (disposedFlag.load()) return
        val fallbackUrl = withPendingLock { currentUrlState.orEmpty() }
        dispatchBackground {
            try {
                val reply = sendRequestSuspend(WebViewIpcPacketTypes.CMD_GO_FORWARD, BinaryValue.Null, timeoutMs = NAV_RPC_TIMEOUT_MS)
                val outcome = applyNavStateAndCollectEvents(reply)
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            } catch (t: Throwable) {
                handleAsyncNavFailure(fallbackUrl, t)
            }
        }
    }

    fun goForwardSmart() {
        if (shouldUseNonBlockingUiMode()) goForwardAsync() else goForward()
    }

    fun evaluateJavascript(script: String, callback: ((String?) -> Unit)? = null) {
        if (!webViewConfig.enableJavaScript) {
            callback?.invoke(null)
            return
        }
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_EVALUATE_JS,
            payload = BinaryValue.ofObject(mapOf("script" to BinaryValue.ofString(script))),
            timeoutMs = EVAL_JS_RPC_TIMEOUT_MS
        )
        if (reply.error != null) {
            onJavaScriptError?.invoke(reply.error!!)
            callback?.invoke(null)
            return
        }
        val hasResult = reply.payload["hasResult"]?.asBoolean(false) ?: false
        val value = if (hasResult) reply.payload["result"]?.asString() else null
        val outcome = applyNavStateAndCollectEvents(reply)
        callback?.invoke(value)
        emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
    }

    fun evaluateJavascriptSmart(script: String, callback: ((String?) -> Unit)? = null) {
        if (!webViewConfig.enableJavaScript) {
            callback?.invoke(null)
            return
        }
        if (!shouldUseNonBlockingUiMode()) {
            evaluateJavascript(script, callback)
            return
        }
        dispatchBackground {
            try {
                val reply = sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_EVALUATE_JS,
                    payload = BinaryValue.ofObject(mapOf("script" to BinaryValue.ofString(script))),
                    timeoutMs = EVAL_JS_RPC_TIMEOUT_MS
                )
                if (reply.error != null) {
                    val err = reply.error!!
                    postCallbackToUi(forceAsync = true) {
                        onJavaScriptError?.invoke(err)
                        callback?.invoke(null)
                    }
                    return@dispatchBackground
                }
                val hasResult = reply.payload["hasResult"]?.asBoolean(false) ?: false
                val value = if (hasResult) reply.payload["result"]?.asString() else null
                val outcome = applyNavStateAndCollectEvents(reply)
                postCallbackToUi(forceAsync = true) {
                    callback?.invoke(value)
                }
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                val err = t.message ?: t::class.simpleName ?: "JavaScriptEvaluationError"
                postCallbackToUi(forceAsync = true) {
                    onJavaScriptError?.invoke(err)
                    callback?.invoke(null)
                }
            }
        }
    }

    fun postWebMessage(message: String) {
        if (disposedFlag.load()) return
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_POST_MESSAGE,
            payload = BinaryValue.ofObject(mapOf("message" to BinaryValue.ofString(message)))
        )
        if (reply.payload["pageFinished"]?.asBoolean(false) == true) {
            val outcome = applyNavStateAndCollectEvents(reply)
            emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
        }
    }

    fun postWebMessageSmart(message: String) {
        if (disposedFlag.load()) return
        if (!shouldUseNonBlockingUiMode()) {
            postWebMessage(message)
            return
        }
        dispatchBackground {
            val reply = sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_POST_MESSAGE,
                payload = BinaryValue.ofObject(mapOf("message" to BinaryValue.ofString(message)))
            )
            if (reply.payload["pageFinished"]?.asBoolean(false) == true) {
                val outcome = applyNavStateAndCollectEvents(reply)
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            }
        }
    }

    fun registerCommunicationFunction(name: String, handler: (String) -> String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        bridgeDispatcher.registerHandler(trimmed, handler)
        withPendingLock { registeredBridgeFunctions.add(trimmed) }
        if (isWorkerAlive) {
            sendRequest(
                type = WebViewIpcPacketTypes.CMD_REGISTER_BRIDGE_FN,
                payload = BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString(trimmed)))
            )
        }
    }

    fun registerCommunicationFunctionSmart(name: String, handler: (String) -> String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        if (!shouldUseNonBlockingUiMode()) {
            registerCommunicationFunction(trimmed, handler)
            return
        }
        bridgeDispatcher.registerHandler(trimmed, handler)
        withPendingLock { registeredBridgeFunctions.add(trimmed) }
        dispatchBackground {
            if (isWorkerAlive) {
                sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_REGISTER_BRIDGE_FN,
                    payload = BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString(trimmed)))
                )
            }
        }
    }

    fun unregisterCommunicationFunction(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        bridgeDispatcher.unregisterHandler(trimmed)
        withPendingLock { registeredBridgeFunctions.remove(trimmed) }
        if (isWorkerAlive) {
            sendRequest(
                type = WebViewIpcPacketTypes.CMD_UNREGISTER_BRIDGE_FN,
                payload = BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString(trimmed)))
            )
        }
    }

    fun unregisterCommunicationFunctionSmart(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        if (!shouldUseNonBlockingUiMode()) {
            unregisterCommunicationFunction(trimmed)
            return
        }
        bridgeDispatcher.unregisterHandler(trimmed)
        withPendingLock { registeredBridgeFunctions.remove(trimmed) }
        dispatchBackground {
            if (isWorkerAlive) {
                sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_UNREGISTER_BRIDGE_FN,
                    payload = BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString(trimmed)))
                )
            }
        }
    }

    fun addUserScript(script: String) {
        if (script.isBlank()) return
        withPendingLock { userScripts.add(script) }
        if (isWorkerAlive) {
            sendRequest(
                type = WebViewIpcPacketTypes.CMD_ADD_USER_SCRIPT,
                payload = BinaryValue.ofObject(mapOf("script" to BinaryValue.ofString(script)))
            )
        }
    }

    fun addUserScriptSmart(script: String) {
        if (script.isBlank()) return
        if (!shouldUseNonBlockingUiMode()) {
            addUserScript(script)
            return
        }
        withPendingLock { userScripts.add(script) }
        dispatchBackground {
            if (isWorkerAlive) {
                sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_ADD_USER_SCRIPT,
                    payload = BinaryValue.ofObject(mapOf("script" to BinaryValue.ofString(script)))
                )
            }
        }
    }

    fun clearUserScripts() {
        withPendingLock { userScripts.clear() }
        if (isWorkerAlive) {
            sendRequest(
                type = WebViewIpcPacketTypes.CMD_CLEAR_USER_SCRIPTS,
                payload = BinaryValue.Null
            )
        }
    }

    fun clearUserScriptsSmart() {
        if (!shouldUseNonBlockingUiMode()) {
            clearUserScripts()
            return
        }
        withPendingLock { userScripts.clear() }
        dispatchBackground {
            if (isWorkerAlive) {
                sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_CLEAR_USER_SCRIPTS,
                    payload = BinaryValue.Null
                )
            }
        }
    }

    suspend fun clearHttpCache() {
        val conn = activeConnection
        if (isWorkerAlive && conn != null) {
            sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_CLEAR_HTTP_CACHE,
                payload = BinaryValue.Null
            )
        } else if (resolvedRuntimeConfig.httpCache.enabled) {
            com.nexustools.genericui.util.CacheDirectory(
                appName = com.nexustools.genericui.core.GenericUI.applicationName.ifBlank { "genericui-webview" },
                subdirectory = resolvedRuntimeConfig.httpCache.subdirectory
            ).clear()
        }
    }

    fun callCommunicationFunction(name: String, payloadJson: String = "", callback: ((String?) -> Unit)? = null) {
        val trimmed = name.trim()
        if (!webViewConfig.enableJavaScript || trimmed.isEmpty()) {
            callback?.invoke(null)
            return
        }
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_CALL_COMM_FN,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "name" to BinaryValue.ofString(trimmed),
                    "payloadJson" to BinaryValue.ofString(payloadJson)
                )
            )
        )
        val hasResult = reply.payload["hasResult"]?.asBoolean(false) ?: false
        callback?.invoke(if (hasResult) reply.payload["result"]?.asString() else null)
        if (reply.payload["pageFinished"]?.asBoolean(false) == true) {
            val outcome = applyNavStateAndCollectEvents(reply)
            emitNavOutcomeCallbacks(outcome, forceMarshalToUi = shouldMarshalCallbacksToUi())
        }
    }

    fun callCommunicationFunctionSmart(name: String, payloadJson: String = "", callback: ((String?) -> Unit)? = null) {
        val trimmed = name.trim()
        if (!webViewConfig.enableJavaScript || trimmed.isEmpty()) {
            callback?.invoke(null)
            return
        }
        if (!shouldUseNonBlockingUiMode()) {
            callCommunicationFunction(trimmed, payloadJson, callback)
            return
        }
        dispatchBackground {
            try {
                val reply = sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_CALL_COMM_FN,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "name" to BinaryValue.ofString(trimmed),
                            "payloadJson" to BinaryValue.ofString(payloadJson)
                        )
                    )
                )
                val hasResult = reply.payload["hasResult"]?.asBoolean(false) ?: false
                val value = if (hasResult) reply.payload["result"]?.asString() else null
                postCallbackToUi(forceAsync = true) {
                    callback?.invoke(value)
                }
                if (reply.payload["pageFinished"]?.asBoolean(false) == true) {
                    val outcome = applyNavStateAndCollectEvents(reply)
                    emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                val err = t.message ?: t::class.simpleName ?: "JavaScriptEvaluationError"
                postCallbackToUi(forceAsync = true) {
                    onJavaScriptError?.invoke(err)
                    callback?.invoke(null)
                }
            }
        }
    }

    fun resize(width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (syncedResizeW.load() == w && syncedResizeH.load() == h && viewportWidth == w && viewportHeight == h) {
            return
        }
        viewportWidth = w
        viewportHeight = h
        framebuffer.resize(w, h)
        if (!isWorkerAlive) return
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_RESIZE,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "width" to BinaryValue.ofInt(w),
                    "height" to BinaryValue.ofInt(h)
                )
            )
        )
        syncedResizeW.store(w)
        syncedResizeH.store(h)
        framebuffer.applyDirtyTilesFromPacket(reply)
    }

    fun resizeSmart(width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        if (!shouldUseNonBlockingUiMode()) {
            resize(w, h)
            return
        }
        if (syncedResizeW.load() == w && syncedResizeH.load() == h && viewportWidth == w && viewportHeight == h) {
            return
        }
        viewportWidth = w
        viewportHeight = h
        framebuffer.resize(w, h)
        pendingResizeW.store(w)
        pendingResizeH.store(h)
        if (!resizeDispatchQueued.compareAndSet(false, true)) return
        dispatchBackground {
            resizeDispatchQueued.store(false)
            val targetW = pendingResizeW.load()
            val targetH = pendingResizeH.load()
            if (syncedResizeW.load() == targetW && syncedResizeH.load() == targetH) {
                return@dispatchBackground
            }
            if (!isWorkerAlive && !startupScheduledFlag.load()) {
                return@dispatchBackground
            }
            val reply = sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_RESIZE,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "width" to BinaryValue.ofInt(targetW),
                        "height" to BinaryValue.ofInt(targetH)
                    )
                )
            )
            syncedResizeW.store(targetW)
            syncedResizeH.store(targetH)
            framebuffer.applyDirtyTilesFromPacket(reply)
            postCallbackToUi(forceAsync = true) {
                onViewportRedraw?.invoke()
            }
        }
    }

    fun setContentInsets(top: Float, right: Float, bottom: Float, left: Float) {
        val t = top.coerceAtLeast(0f)
        val r = right.coerceAtLeast(0f)
        val b = bottom.coerceAtLeast(0f)
        val l = left.coerceAtLeast(0f)
        val changed = withPendingLock {
            latestContentInsets = EdgeInsets(t.roundToInt(), r.roundToInt(), b.roundToInt(), l.roundToInt())
            pendingInsetTopPx = t
            pendingInsetRightPx = r
            pendingInsetBottomPx = b
            pendingInsetLeftPx = l
            syncedInsetTopPx != t || syncedInsetRightPx != r || syncedInsetBottomPx != b || syncedInsetLeftPx != l
        }
        if (!changed || !isWorkerAlive) return
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_SET_CONTENT_INSETS,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "top" to BinaryValue.ofDouble(t.toDouble()),
                    "right" to BinaryValue.ofDouble(r.toDouble()),
                    "bottom" to BinaryValue.ofDouble(b.toDouble()),
                    "left" to BinaryValue.ofDouble(l.toDouble())
                )
            )
        )
        withPendingLock {
            syncedInsetTopPx = t
            syncedInsetRightPx = r
            syncedInsetBottomPx = b
            syncedInsetLeftPx = l
        }
        framebuffer.applyDirtyTilesFromPacket(reply)
        onViewportRedraw?.invoke()
    }

    fun setContentInsetsSmart(top: Float, right: Float, bottom: Float, left: Float) {
        val t = top.coerceAtLeast(0f)
        val r = right.coerceAtLeast(0f)
        val b = bottom.coerceAtLeast(0f)
        val l = left.coerceAtLeast(0f)
        if (!shouldUseNonBlockingUiMode()) {
            setContentInsets(t, r, b, l)
            return
        }
        val needsSync = withPendingLock {
            latestContentInsets = EdgeInsets(t.roundToInt(), r.roundToInt(), b.roundToInt(), l.roundToInt())
            val samePending = pendingInsetTopPx == t &&
                pendingInsetRightPx == r &&
                pendingInsetBottomPx == b &&
                pendingInsetLeftPx == l
            val sameSynced = syncedInsetTopPx == t &&
                syncedInsetRightPx == r &&
                syncedInsetBottomPx == b &&
                syncedInsetLeftPx == l
            pendingInsetTopPx = t
            pendingInsetRightPx = r
            pendingInsetBottomPx = b
            pendingInsetLeftPx = l
            !(samePending && sameSynced)
        }
        if (!needsSync) return
        if (!isWorkerAlive && !startupScheduledFlag.load()) return
        if (!insetsDispatchQueued.compareAndSet(false, true)) return
        dispatchBackground {
            insetsDispatchQueued.store(false)
            val target = withPendingLock {
                floatArrayOf(pendingInsetTopPx, pendingInsetRightPx, pendingInsetBottomPx, pendingInsetLeftPx)
            }
            val alreadySynced = withPendingLock {
                syncedInsetTopPx == target[0] &&
                    syncedInsetRightPx == target[1] &&
                    syncedInsetBottomPx == target[2] &&
                    syncedInsetLeftPx == target[3]
            }
            if (alreadySynced) return@dispatchBackground
            if (!isWorkerAlive && !startupScheduledFlag.load()) return@dispatchBackground
            val reply = sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_SET_CONTENT_INSETS,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "top" to BinaryValue.ofDouble(target[0].toDouble()),
                        "right" to BinaryValue.ofDouble(target[1].toDouble()),
                        "bottom" to BinaryValue.ofDouble(target[2].toDouble()),
                        "left" to BinaryValue.ofDouble(target[3].toDouble())
                    )
                )
            )
            withPendingLock {
                syncedInsetTopPx = target[0]
                syncedInsetRightPx = target[1]
                syncedInsetBottomPx = target[2]
                syncedInsetLeftPx = target[3]
            }
            framebuffer.applyDirtyTilesFromPacket(reply)
            postCallbackToUi(forceAsync = true) {
                onViewportRedraw?.invoke()
            }
        }
    }

    fun setColorScheme(prefersDark: Boolean) {
        val prev = withPendingLock {
            val old = prefersDarkColorSchemeState
            prefersDarkColorSchemeState = prefersDark
            old
        }
        framebuffer.setDarkTheme(prefersDark)
        if (prev == prefersDark) return
        if (!isWorkerAlive) return
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_SET_COLOR_SCHEME,
            payload = BinaryValue.ofObject(
                linkedMapOf("prefersDarkColorScheme" to BinaryValue.ofBoolean(prefersDark))
            )
        )
        framebuffer.applyDirtyTilesFromPacket(reply)
        onViewportRedraw?.invoke()
    }

    fun setColorSchemeSmart(prefersDark: Boolean) {
        if (!shouldUseNonBlockingUiMode()) {
            setColorScheme(prefersDark)
            return
        }
        val prev = withPendingLock {
            val old = prefersDarkColorSchemeState
            prefersDarkColorSchemeState = prefersDark
            old
        }
        framebuffer.setDarkTheme(prefersDark)
        if (prev == prefersDark) return
        if (!isWorkerAlive && !startupScheduledFlag.load()) return
        dispatchBackground {
            if (!isWorkerAlive && !startupScheduledFlag.load()) return@dispatchBackground
            val reply = sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_SET_COLOR_SCHEME,
                payload = BinaryValue.ofObject(
                    linkedMapOf("prefersDarkColorScheme" to BinaryValue.ofBoolean(prefersDark))
                )
            )
            framebuffer.applyDirtyTilesFromPacket(reply)
            postCallbackToUi(forceAsync = true) {
                onViewportRedraw?.invoke()
            }
        }
    }

    fun dispatchPointerEvent(kind: String, x: Float, y: Float, button: Int = 0) {
        if (!isWorkerAlive) return
        sendRequest(
            type = WebViewIpcPacketTypes.CMD_POINTER_EVENT,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "kind" to BinaryValue.ofString(kind),
                    "x" to BinaryValue.ofDouble(x.toDouble()),
                    "y" to BinaryValue.ofDouble(y.toDouble()),
                    "button" to BinaryValue.ofInt(button)
                )
            )
        )
    }

    fun dispatchPointerEventSmart(kind: String, x: Float, y: Float, button: Int = 0) {
        if (!shouldUseNonBlockingUiMode()) {
            dispatchPointerEvent(kind, x, y, button)
            return
        }
        if (kind == "move") {
            pendingMoveXBits.store(x.toBits())
            pendingMoveYBits.store(y.toBits())
            pendingMoveButton.store(button)
            if (!moveDispatchQueued.compareAndSet(false, true)) return
            dispatchBackground {
                moveDispatchQueued.store(false)
                if (!isWorkerAlive) return@dispatchBackground
                val targetX = Float.fromBits(pendingMoveXBits.load())
                val targetY = Float.fromBits(pendingMoveYBits.load())
                val targetBtn = pendingMoveButton.load()
                sendRequestSuspend(
                    type = WebViewIpcPacketTypes.CMD_POINTER_EVENT,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "kind" to BinaryValue.ofString("move"),
                            "x" to BinaryValue.ofDouble(targetX.toDouble()),
                            "y" to BinaryValue.ofDouble(targetY.toDouble()),
                            "button" to BinaryValue.ofInt(targetBtn)
                        )
                    )
                )
            }
            return
        }
        dispatchBackground {
            if (!isWorkerAlive) return@dispatchBackground
            val reply = sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_POINTER_EVENT,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "kind" to BinaryValue.ofString(kind),
                        "x" to BinaryValue.ofDouble(x.toDouble()),
                        "y" to BinaryValue.ofDouble(y.toDouble()),
                        "button" to BinaryValue.ofInt(button)
                    )
                )
            )
            if (reply.payload["pageFinished"]?.asBoolean(false) == true) {
                val outcome = applyNavStateAndCollectEvents(reply)
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            }
        }
    }

    fun dispatchWheelEvent(x: Float, y: Float, deltaX: Float, deltaY: Float) {
        if (!isWorkerAlive) return
        sendRequest(
            type = WebViewIpcPacketTypes.CMD_WHEEL_EVENT,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "x" to BinaryValue.ofDouble(x.toDouble()),
                    "y" to BinaryValue.ofDouble(y.toDouble()),
                    "deltaX" to BinaryValue.ofDouble(deltaX.toDouble()),
                    "deltaY" to BinaryValue.ofDouble(deltaY.toDouble())
                )
            )
        )
    }

    fun dispatchWheelEventSmart(x: Float, y: Float, deltaX: Float, deltaY: Float) {
        if (!shouldUseNonBlockingUiMode()) {
            dispatchWheelEvent(x, y, deltaX, deltaY)
            return
        }
        dispatchBackground {
            if (!isWorkerAlive) return@dispatchBackground
            sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_WHEEL_EVENT,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "x" to BinaryValue.ofDouble(x.toDouble()),
                        "y" to BinaryValue.ofDouble(y.toDouble()),
                        "deltaX" to BinaryValue.ofDouble(deltaX.toDouble()),
                        "deltaY" to BinaryValue.ofDouble(deltaY.toDouble())
                    )
                )
            )
        }
    }

    fun dispatchKeyEvent(
        kind: String,
        key: String,
        code: String = key,
        keyCode: Int = 0,
        shift: Boolean = false,
        ctrl: Boolean = false,
        alt: Boolean = false,
        meta: Boolean = false,
        text: String = ""
    ) {
        if (!isWorkerAlive) return
        sendRequest(
            type = WebViewIpcPacketTypes.CMD_KEY_EVENT,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "kind" to BinaryValue.ofString(kind),
                    "key" to BinaryValue.ofString(key),
                    "code" to BinaryValue.ofString(code),
                    "keyCode" to BinaryValue.ofInt(keyCode),
                    "shift" to BinaryValue.ofBoolean(shift),
                    "ctrl" to BinaryValue.ofBoolean(ctrl),
                    "alt" to BinaryValue.ofBoolean(alt),
                    "meta" to BinaryValue.ofBoolean(meta),
                    "text" to BinaryValue.ofString(text)
                )
            )
        )
    }

    fun dispatchKeyEventSmart(
        kind: String,
        key: String,
        code: String = key,
        keyCode: Int = 0,
        shift: Boolean = false,
        ctrl: Boolean = false,
        alt: Boolean = false,
        meta: Boolean = false,
        text: String = ""
    ) {
        if (!shouldUseNonBlockingUiMode()) {
            dispatchKeyEvent(kind, key, code, keyCode, shift, ctrl, alt, meta, text)
            return
        }
        dispatchBackground {
            if (!isWorkerAlive) return@dispatchBackground
            val reply = sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_KEY_EVENT,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "kind" to BinaryValue.ofString(kind),
                        "key" to BinaryValue.ofString(key),
                        "code" to BinaryValue.ofString(code),
                        "keyCode" to BinaryValue.ofInt(keyCode),
                        "shift" to BinaryValue.ofBoolean(shift),
                        "ctrl" to BinaryValue.ofBoolean(ctrl),
                        "alt" to BinaryValue.ofBoolean(alt),
                        "meta" to BinaryValue.ofBoolean(meta),
                        "text" to BinaryValue.ofString(text)
                    )
                )
            )
            if (reply.payload["pageFinished"]?.asBoolean(false) == true) {
                val outcome = applyNavStateAndCollectEvents(reply)
                emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
            }
        }
    }

    fun dispatchFocusEvent(focused: Boolean) {
        if (!isWorkerAlive) return
        sendRequest(
            type = WebViewIpcPacketTypes.CMD_FOCUS_EVENT,
            payload = BinaryValue.ofObject(mapOf("focused" to BinaryValue.ofBoolean(focused)))
        )
    }

    fun dispatchFocusEventSmart(focused: Boolean) {
        if (!shouldUseNonBlockingUiMode()) {
            dispatchFocusEvent(focused)
            return
        }
        dispatchBackground {
            if (!isWorkerAlive) return@dispatchBackground
            sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_FOCUS_EVENT,
                payload = BinaryValue.ofObject(mapOf("focused" to BinaryValue.ofBoolean(focused)))
            )
        }
    }

    suspend fun requestFreshFrameSuspend() {
        ensureStartedLocked(replayDocumentOnRecovery = true)
        if (!isWorkerAlive) return
        val reply = sendRequestSuspend(
            type = WebViewIpcPacketTypes.CMD_REQUEST_FRAME,
            payload = BinaryValue.ofObject(emptyMap()),
            timeoutMs = DEFAULT_RPC_TIMEOUT_MS
        )
        framebuffer.applyDirtyTilesFromPacket(reply)
        onViewportRedraw?.invoke()
    }

    suspend fun dispatchPointerEventSuspend(
        kind: String,
        x: Float,
        y: Float,
        button: Int = 0,
        buttons: Int = 0,
        shift: Boolean = false,
        ctrl: Boolean = false,
        alt: Boolean = false,
        meta: Boolean = false
    ) {
        ensureStartedLocked(replayDocumentOnRecovery = true)
        if (!isWorkerAlive) return
        val reply = sendRequestSuspend(
            type = WebViewIpcPacketTypes.CMD_POINTER_EVENT,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "kind" to BinaryValue.ofString(kind),
                    "x" to BinaryValue.ofDouble(x.toDouble()),
                    "y" to BinaryValue.ofDouble(y.toDouble()),
                    "button" to BinaryValue.ofInt(button),
                    "buttons" to BinaryValue.ofInt(buttons),
                    "shift" to BinaryValue.ofBoolean(shift),
                    "ctrl" to BinaryValue.ofBoolean(ctrl),
                    "alt" to BinaryValue.ofBoolean(alt),
                    "meta" to BinaryValue.ofBoolean(meta)
                )
            ),
            timeoutMs = DEFAULT_RPC_TIMEOUT_MS
        )
        framebuffer.applyDirtyTilesFromPacket(reply)
        onViewportRedraw?.invoke()
        if (reply.payload["pageFinished"]?.asBoolean(false) == true) {
            val outcome = applyNavStateAndCollectEvents(reply)
            emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
        }
    }

    suspend fun dispatchWheelEventSuspend(
        x: Float,
        y: Float,
        deltaX: Float,
        deltaY: Float,
        shift: Boolean = false,
        ctrl: Boolean = false,
        alt: Boolean = false,
        meta: Boolean = false
    ) {
        ensureStartedLocked(replayDocumentOnRecovery = true)
        if (!isWorkerAlive) return
        val reply = sendRequestSuspend(
            type = WebViewIpcPacketTypes.CMD_WHEEL_EVENT,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "x" to BinaryValue.ofDouble(x.toDouble()),
                    "y" to BinaryValue.ofDouble(y.toDouble()),
                    "deltaX" to BinaryValue.ofDouble(deltaX.toDouble()),
                    "deltaY" to BinaryValue.ofDouble(deltaY.toDouble()),
                    "shift" to BinaryValue.ofBoolean(shift),
                    "ctrl" to BinaryValue.ofBoolean(ctrl),
                    "alt" to BinaryValue.ofBoolean(alt),
                    "meta" to BinaryValue.ofBoolean(meta)
                )
            ),
            timeoutMs = DEFAULT_RPC_TIMEOUT_MS
        )
        framebuffer.applyDirtyTilesFromPacket(reply)
        onViewportRedraw?.invoke()
    }

    suspend fun dispatchKeyEventSuspend(
        kind: String,
        key: String,
        code: String = key,
        keyCode: Int = 0,
        shift: Boolean = false,
        ctrl: Boolean = false,
        alt: Boolean = false,
        meta: Boolean = false,
        text: String = ""
    ) {
        ensureStartedLocked(replayDocumentOnRecovery = true)
        if (!isWorkerAlive) return
        val reply = sendRequestSuspend(
            type = WebViewIpcPacketTypes.CMD_KEY_EVENT,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "kind" to BinaryValue.ofString(kind),
                    "key" to BinaryValue.ofString(key),
                    "code" to BinaryValue.ofString(code),
                    "keyCode" to BinaryValue.ofInt(keyCode),
                    "shift" to BinaryValue.ofBoolean(shift),
                    "ctrl" to BinaryValue.ofBoolean(ctrl),
                    "alt" to BinaryValue.ofBoolean(alt),
                    "meta" to BinaryValue.ofBoolean(meta),
                    "text" to BinaryValue.ofString(text)
                )
            ),
            timeoutMs = DEFAULT_RPC_TIMEOUT_MS
        )
        framebuffer.applyDirtyTilesFromPacket(reply)
        onViewportRedraw?.invoke()
        if (reply.payload["pageFinished"]?.asBoolean(false) == true) {
            val outcome = applyNavStateAndCollectEvents(reply)
            emitNavOutcomeCallbacks(outcome, forceMarshalToUi = true)
        }
    }

    suspend fun dispatchFocusEventSuspend(focused: Boolean) {
        ensureStartedLocked(replayDocumentOnRecovery = true)
        if (!isWorkerAlive) return
        val reply = sendRequestSuspend(
            type = WebViewIpcPacketTypes.CMD_FOCUS_EVENT,
            payload = BinaryValue.ofObject(mapOf("focused" to BinaryValue.ofBoolean(focused))),
            timeoutMs = DEFAULT_RPC_TIMEOUT_MS
        )
        framebuffer.applyDirtyTilesFromPacket(reply)
        onViewportRedraw?.invoke()
    }

    fun tickAnimation(deltaMs: Float) {
        if (!isWorkerAlive) return
        sendRequest(
            type = WebViewIpcPacketTypes.CMD_TICK,
            payload = BinaryValue.ofObject(mapOf("deltaMs" to BinaryValue.ofDouble(deltaMs.toDouble())))
        )
    }

    fun pingWorker(timeoutMs: Long = 5_000L): Boolean {
        if (!isWorkerAlive) return false
        val reply = sendRequest(WebViewIpcPacketTypes.CMD_PING, BinaryValue.Null, timeoutMs = timeoutMs)
        return reply.type == WebViewIpcPacketTypes.RES_OK
    }

    /**
     * Abruptly kills the active child OS worker process (`SIGKILL` / `TerminateProcess`) to exercise
     * real out-of-process crash detection and recovery.
     */
    fun terminateWorkerProcessForCrashRecovery(): Long? {
        val proc = workerProcess ?: return null
        val pid = proc.pid
        proc.killForcibly()
        return pid
    }

    fun waitForRestartRecovery(expectedRestartCount: Int, timeoutMs: Int = 15_000): Boolean {
        if (workerRestartCount >= expectedRestartCount && !restartingFlag.load() && isWorkerAlive) {
            return true
        }
        if (disposedFlag.load() || timeoutMs <= 0) {
            return workerRestartCount >= expectedRestartCount && isWorkerAlive
        }
        val waiter = CompletableDeferred<Boolean>()
        val immediateResult: Boolean? = withPendingLock {
            when {
                disposedFlag.load() -> false
                workerRestartCount >= expectedRestartCount && !restartingFlag.load() && isWorkerAlive -> true
                else -> {
                    recoveryWaiters.add(expectedRestartCount to waiter)
                    null
                }
            }
        }
        if (immediateResult != null) return immediateResult
        val completed = runBlocking {
            withTimeoutOrNull(timeoutMs.toLong()) { waiter.await() }
        }
        if (completed == null) {
            withPendingLock { recoveryWaiters.removeAll { it.second === waiter } }
        }
        return (completed == true) || (workerRestartCount >= expectedRestartCount && !restartingFlag.load() && isWorkerAlive)
    }

    private fun notifyRecoveryWaiters() {
        val disposed = disposedFlag.load()
        val liveCount = if (!disposed && !restartingFlag.load() && isWorkerAlive) workerRestartCount else -1
        val completed = withPendingLock {
            if (recoveryWaiters.isEmpty()) return
            val ready = ArrayList<Pair<CompletableDeferred<Boolean>, Boolean>>()
            val remaining = ArrayList<Pair<Int, CompletableDeferred<Boolean>>>(recoveryWaiters.size)
            for (entry in recoveryWaiters) {
                when {
                    disposed -> ready.add(entry.second to false)
                    liveCount >= entry.first -> ready.add(entry.second to true)
                    else -> remaining.add(entry)
                }
            }
            recoveryWaiters.clear()
            recoveryWaiters.addAll(remaining)
            ready
        }
        for ((waiter, outcome) in completed) {
            waiter.complete(outcome)
        }
    }

    private fun applyNavStateAndCollectEvents(reply: IpcPacket): NavReplyOutcome {
        val tilesApplied = (reply.payload["tiles"]?.arrayElements?.isNotEmpty() == true)
        framebuffer.applyDirtyTilesFromPacket(reply)
        val rawUrl = reply.payload["url"]?.asString()?.takeIf { it.isNotEmpty() }
        val title = reply.payload["title"]?.asString()
        val favEl = reply.payload["faviconUrl"]
        val hasFavicon = favEl != null
        val faviconUrl = favEl?.takeIf { !it.isNull }?.asString()?.takeIf { it.isNotEmpty() }
        val rawBack = reply.payload["canGoBack"]
        val rawFwd = reply.payload["canGoForward"]
        var resolvedUrl = ""
        var titleChanged = false
        var faviconChanged = false
        var navChanged = false
        var resolvedBack = false
        var resolvedFwd = false
        withPendingLock {
            if (rawUrl != null) {
                currentUrlState = rawUrl
            }
            resolvedUrl = currentUrlState.orEmpty()
            if (title != null && title != currentTitleState) {
                currentTitleState = title
                titleChanged = true
            }
            if (hasFavicon && faviconUrl != currentFaviconUrlState) {
                currentFaviconUrlState = faviconUrl
                faviconChanged = true
            }
            val nextBack = rawBack?.asBoolean(canGoBackState) ?: canGoBackState
            val nextFwd = rawFwd?.asBoolean(canGoForwardState) ?: canGoForwardState
            if (nextBack != canGoBackState || nextFwd != canGoForwardState) {
                canGoBackState = nextBack
                canGoForwardState = nextFwd
                navChanged = true
            }
            resolvedBack = canGoBackState
            resolvedFwd = canGoForwardState
        }
        val pageFinished = reply.payload["pageFinished"]?.asBoolean(false) ?: false
        val finishedUrl = reply.payload["pageFinishedUrl"]?.asString()?.takeIf { it.isNotEmpty() } ?: resolvedUrl
        val wasLoading = if (pageFinished || reply.error != null) loadingFlag.compareAndSet(true, false) else false
        return NavReplyOutcome(
            resolvedUrl = resolvedUrl,
            title = title,
            titleChanged = titleChanged,
            faviconUrl = faviconUrl,
            faviconChanged = faviconChanged,
            canGoBack = resolvedBack,
            canGoForward = resolvedFwd,
            navChanged = navChanged,
            tilesApplied = tilesApplied,
            pageFinished = pageFinished,
            pageFinishedUrl = finishedUrl,
            wasLoading = wasLoading,
            errorMessage = reply.error
        )
    }

    private fun emitNavOutcomeCallbacks(outcome: NavReplyOutcome, forceMarshalToUi: Boolean) {
        val deliver = {
            if (outcome.tilesApplied) {
                onViewportRedraw?.invoke()
            }
            if (outcome.titleChanged && outcome.title != null) {
                onTitleChanged?.invoke(outcome.title)
            }
            if (outcome.faviconChanged) {
                onFaviconChanged?.invoke(outcome.faviconUrl)
            }
            if (outcome.navChanged) {
                onNavStateChanged?.invoke(outcome.canGoBack, outcome.canGoForward)
            }
            if (outcome.wasLoading) {
                onLoadingChanged?.invoke(false)
            }
            if (outcome.errorMessage != null) {
                onJavaScriptError?.invoke(outcome.errorMessage)
            }
            if (outcome.pageFinished || outcome.errorMessage != null) {
                onPageFinished?.invoke(outcome.pageFinishedUrl)
            }
        }
        if (forceMarshalToUi) {
            postCallbackToUi(forceAsync = true, block = deliver)
        } else {
            deliver()
        }
    }

    private fun handleAsyncNavFailure(fallbackUrl: String, error: Throwable) {
        if (error is CancellationException || error is Error) throw error
        if (disposedFlag.load()) return
        val wasLoading = loadingFlag.compareAndSet(true, false)
        val msg = "Navigation failed for '$fallbackUrl': ${error.message ?: error::class.simpleName}"
        postCallbackToUi(forceAsync = true) {
            if (wasLoading) onLoadingChanged?.invoke(false)
            onJavaScriptError?.invoke(msg)
            onPageFinished?.invoke(fallbackUrl)
        }
    }

    private fun sendRequest(
        type: String,
        payload: BinaryValue,
        timeoutMs: Long = DEFAULT_RPC_TIMEOUT_MS
    ): IpcPacket = runBlocking {
        sendRequestSuspend(type, payload, timeoutMs)
    }

    private suspend fun sendRequestSuspend(
        type: String,
        payload: BinaryValue,
        timeoutMs: Long = DEFAULT_RPC_TIMEOUT_MS
    ): IpcPacket {
        check(!disposedFlag.load()) { "WebViewWorkerHostSession($webViewId) is disposed" }
        val shouldReplay =
            type != WebViewIpcPacketTypes.CMD_LOAD_URL &&
                type != WebViewIpcPacketTypes.CMD_LOAD_HTML
        lifecycleMutex.withLock {
            ensureStartedLocked(replayDocumentOnRecovery = shouldReplay)
        }
        val conn = activeConnection
            ?: throw IllegalStateException("No active IPC connection for WebView($webViewId)")
        val reply = trySendOnConnectionSuspend(conn, type, payload, timeoutMs)
        if (reply != null) return reply

        // Connection may have died mid-call due to subprocess crash -> auto-recover once and retry.
        lifecycleMutex.withLock {
            if (!isWorkerAlive) {
                recoverWorkerIfDeadLocked(replayDocument = shouldReplay)
            }
        }
        val recoveredConn = activeConnection
            ?: throw IllegalStateException("Failed to re-establish WebView($webViewId) worker IPC connection")
        return sendRequestOnConnectionSuspend(recoveredConn, type, payload, timeoutMs)
    }

    private suspend fun trySendOnConnectionSuspend(
        connection: IpcConnection,
        type: String,
        payload: BinaryValue,
        timeoutMs: Long
    ): IpcPacket? {
        if (connection.isClosed || workerProcess?.isAlive() != true) return null
        return try {
            sendRequestOnConnectionSuspend(connection, type, payload, timeoutMs)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            if (disposedFlag.load() || (!connection.isClosed && workerProcess?.isAlive() == true)) {
                throw t
            }
            null
        }
    }

    private suspend fun sendRequestOnConnectionSuspend(
        connection: IpcConnection,
        type: String,
        payload: BinaryValue,
        timeoutMs: Long
    ): IpcPacket {
        val reqId = nextRequestId.fetchAndAdd(1L)
        val waiter = WebViewHostRpcWaiter(reqId)
        withPendingLock {
            pendingReplies[reqId] = waiter
        }
        val packet = IpcPacket(
            id = reqId,
            type = type,
            payload = payload
        )
        if (!connection.sendPacket(packet)) {
            withPendingLock { pendingReplies.remove(reqId) }
            throw IllegalStateException("Failed to transmit IPC packet '$type' (id=$reqId) to worker $webViewId")
        }
        val response = waiter.awaitSuspend(timeoutMs)
        if (response == null) {
            withPendingLock { pendingReplies.remove(reqId) }
            throw IllegalStateException("Timed out after ${timeoutMs}ms waiting for worker reply to '$type' (id=$reqId)")
        }
        return response
    }

    private fun failAllPendingWaiters(error: Throwable) {
        val snapshot = withPendingLock {
            val list = pendingReplies.values.toList()
            pendingReplies.clear()
            list
        }
        for (waiter in snapshot) {
            waiter.fail(error)
        }
    }

    fun emitWorkerPluginEvent(
        pluginId: String,
        eventName: String,
        payload: BinaryValue? = null
    ): Boolean {
        if (disposedFlag.load()) return false
        val conn = activeConnection ?: return false
        if (conn.isClosed || workerProcess?.isAlive() != true) return false
        return conn.sendPacket(
            IpcPacket(
                id = nextRequestId.fetchAndAdd(1L),
                type = WebViewIpcPacketTypes.EVT_PLUGIN_EVENT,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "pluginId" to BinaryValue.ofString(pluginId),
                        "eventName" to BinaryValue.ofString(eventName),
                        "payload" to (payload ?: BinaryValue.Null)
                    )
                )
            )
        )
    }

    private fun cleanupTransportLocked() {
        if (pluginSessionAttached.compareAndSet(true, false)) {
            for (plugin in WebViewFeaturePluginRegistry.all()) {
                plugin.onHostSessionDetached(hostPluginContext)
            }
        }
        readerJob?.cancel()
        readerJob = null
        activeConnection?.close()
        activeConnection = null
        workerProcess?.let { proc ->
            if (proc.isAlive()) {
                proc.killForcibly()
            }
            proc.closeHandle()
        }
        workerProcess = null
        ipcServer?.close()
        ipcServer = null
        readySignal = null
        syncedResizeW.store(-1)
        syncedResizeH.store(-1)
    }

    fun disposeSmart() {
        if (shouldUseNonBlockingUiMode()) {
            if (!disposedFlag.compareAndSet(false, true)) return
            commandChannel.close()
            failAllPendingWaiters(IllegalStateException("WebView($webViewId) disposed"))
            notifyRecoveryWaiters()
            scope.launch(Dispatchers.IO) {
                val conn = activeConnection
                val proc = workerProcess
                if (conn != null && !conn.isClosed) {
                    val shutdownPkt = IpcPacket(
                        id = nextRequestId.fetchAndAdd(1L),
                        type = WebViewIpcPacketTypes.CMD_SHUTDOWN
                    )
                    conn.sendPacket(shutdownPkt)
                    proc?.waitForExit(SHUTDOWN_GRACE_MS)
                }
                lifecycleMutex.withLock {
                    cleanupTransportLocked()
                }
                scope.cancel()
            }
        } else {
            dispose()
        }
    }

    fun dispose() {
        if (!disposedFlag.compareAndSet(false, true)) return
        commandChannel.close()
        failAllPendingWaiters(IllegalStateException("WebView($webViewId) disposed"))
        notifyRecoveryWaiters()
        runBlocking {
            lifecycleMutex.withLock {
                val conn = activeConnection
                val proc = workerProcess
                if (conn != null && !conn.isClosed) {
                    val shutdownPkt = IpcPacket(
                        id = nextRequestId.fetchAndAdd(1L),
                        type = WebViewIpcPacketTypes.CMD_SHUTDOWN
                    )
                    conn.sendPacket(shutdownPkt)
                    proc?.waitForExit(SHUTDOWN_GRACE_MS)
                }
                cleanupTransportLocked()
            }
        }
        scope.cancel()
    }

    private fun WebViewHostFramebuffer.applyDirtyTilesFromPacket(packet: IpcPacket) {
        val tiles = packet.payload["tiles"]?.arrayElements ?: return
        if (tiles.isEmpty()) return
        val w = packet.payload["frameWidth"]?.asInt(viewportWidth) ?: viewportWidth
        val h = packet.payload["frameHeight"]?.asInt(viewportHeight) ?: viewportHeight
        val seq = packet.payload["frameSeq"]?.asLong(0L) ?: 0L
        applyDirtyTiles(w, h, seq, tiles)
    }

    fun setDevToolsAttached(attached: Boolean) {
        withPendingLock { devToolsAttachedState = attached }
        if (!isWorkerAlive) return
        dispatchBackground {
            if (!isWorkerAlive) return@dispatchBackground
            sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_DEVTOOLS_ATTACH,
                payload = BinaryValue.ofObject(mapOf("attached" to BinaryValue.ofBoolean(attached)))
            )
        }
    }

    fun addDevToolsEventListener(listener: (method: String, paramsJson: String) -> Unit) {
        withPendingLock {
            if (!devToolsEventListeners.contains(listener)) {
                devToolsEventListeners.add(listener)
            }
        }
    }

    fun removeDevToolsEventListener(listener: (method: String, paramsJson: String) -> Unit) {
        withPendingLock {
            devToolsEventListeners.remove(listener)
        }
    }

    suspend fun sendDevToolsCommand(method: String, paramsJson: String = "{}"): String {
        if (disposedFlag.load()) return "{}"
        val reply = sendRequestSuspend(
            type = WebViewIpcPacketTypes.CMD_DEVTOOLS_COMMAND,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "method" to BinaryValue.ofString(method),
                    "paramsJson" to BinaryValue.ofString(paramsJson)
                )
            ),
            timeoutMs = DEFAULT_RPC_TIMEOUT_MS
        )
        val rawResult = reply.payload["resultJson"]?.asString() ?: "{}"
        return if (method == "Performance.getMetrics") {
            enrichPerformanceMetricsWithGpuTelemetry(rawResult)
        } else {
            rawResult
        }
    }

    fun requestContextMenuHitTest(x: Float, y: Float): WebViewContextMenuTarget? {
        if (disposedFlag.load() || !isWorkerAlive) return null
        val reply = sendRequest(
            type = WebViewIpcPacketTypes.CMD_CONTEXT_MENU_HIT_TEST,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "x" to BinaryValue.ofDouble(x.toDouble()),
                    "y" to BinaryValue.ofDouble(y.toDouble())
                )
            ),
            timeoutMs = DEFAULT_RPC_TIMEOUT_MS
        )
        return parseContextMenuTargetFromPacket(reply, x, y)
    }

    fun dispatchContextMenuHitTestSmart(x: Float, y: Float) {
        if (disposedFlag.load()) return
        if (!shouldUseNonBlockingUiMode()) {
            val target = requestContextMenuHitTest(x, y) ?: return
            onWebViewContextMenuRequested?.invoke(target)
            return
        }
        dispatchBackground {
            if (!isWorkerAlive) return@dispatchBackground
            val reply = sendRequestSuspend(
                type = WebViewIpcPacketTypes.CMD_CONTEXT_MENU_HIT_TEST,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "x" to BinaryValue.ofDouble(x.toDouble()),
                        "y" to BinaryValue.ofDouble(y.toDouble())
                    )
                ),
                timeoutMs = DEFAULT_RPC_TIMEOUT_MS
            )
            val target = parseContextMenuTargetFromPacket(reply, x, y)
            postCallbackToUi(forceAsync = true) {
                onWebViewContextMenuRequested?.invoke(target)
            }
        }
    }

    private fun parseContextMenuTargetFromPacket(
        packet: IpcPacket,
        fallbackX: Float,
        fallbackY: Float
    ): WebViewContextMenuTarget = WebViewContextMenuTarget(
        nodeId = packet.payload["nodeId"]?.asInt(0) ?: 0,
        linkUrl = packet.payload["linkUrl"]?.takeIf { !it.isNull }?.asString(),
        imageUrl = packet.payload["imageUrl"]?.takeIf { !it.isNull }?.asString(),
        selectedText = packet.payload["selectedText"]?.takeIf { !it.isNull }?.asString(),
        isEditable = packet.payload["isEditable"]?.asBoolean(false) ?: false,
        tagName = packet.payload["tagName"]?.asString().orEmpty(),
        selector = packet.payload["selector"]?.asString().orEmpty(),
        x = (packet.payload["x"]?.asDouble(fallbackX.toDouble()) ?: fallbackX.toDouble()).toFloat(),
        y = (packet.payload["y"]?.asDouble(fallbackY.toDouble()) ?: fallbackY.toDouble()).toFloat()
    )

    private fun enrichPerformanceMetricsWithGpuTelemetry(rawJson: String): String {
        val parsed = try {
            BinaryObjectCodec.jsonToValue(rawJson)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI WebView] Ignoring malformed performance metrics JSON: ${t.message}")
            return rawJson
        }
        val existing = parsed["metrics"]?.arrayElements.orEmpty().toMutableList()
        val gpuActive = (GenericUiExtensionRegistry.getExtensionProperty("gpu.active") as? Boolean)
            ?: (GenericUiExtensionRegistry.getExtensionProperty("gpu.executionMode") != null)
        val gpuMode = GenericUiExtensionRegistry.getExtensionProperty("gpu.executionMode")?.toString() ?: "UNATTACHED"
        val gpuBackend = GenericUiExtensionRegistry.getExtensionProperty("gpu.backend")?.toString() ?: "CPU"
        val gpuAdapter = GenericUiExtensionRegistry.getExtensionProperty("gpu.adapterName")?.toString() ?: "Software Rasterizer"
        val gpuVramBytes = (GenericUiExtensionRegistry.getExtensionProperty("gpu.vramBytes") as? Number)?.toDouble() ?: 0.0
        val gpuRestarts = (GenericUiExtensionRegistry.getExtensionProperty("gpu.restartCount") as? Number)?.toDouble() ?: 0.0

        fun addMetric(name: String, numValue: Double, strValue: String? = null) {
            val map = LinkedHashMap<String, BinaryValue>()
            map["name"] = BinaryValue.ofString(name)
            map["value"] = BinaryValue.ofDouble(numValue)
            if (strValue != null) {
                map["label"] = BinaryValue.ofString(strValue)
            }
            existing.add(BinaryValue.ofObject(map))
        }

        addMetric("GpuActive", if (gpuActive) 1.0 else 0.0, gpuMode)
        addMetric("GpuBackend", 0.0, gpuBackend)
        addMetric("GpuAdapter", 0.0, gpuAdapter)
        addMetric("GpuVramBytes", gpuVramBytes)
        addMetric("GpuRestartCount", gpuRestarts)
        addMetric("WorkerCrashCount", workerCrashCount.toDouble())
        addMetric("WorkerRestartCount", workerRestartCount.toDouble())
        return BinaryObjectCodec.valueToJson(BinaryValue.ofObject(mapOf("metrics" to BinaryValue.ofArray(existing))))
    }

    private fun escapeJsonString(text: String): String =
        text.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
}

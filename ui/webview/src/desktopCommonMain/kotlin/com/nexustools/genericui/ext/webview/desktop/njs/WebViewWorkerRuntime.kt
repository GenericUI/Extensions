@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.ext.alien.AlienDirtyTile
import com.nexustools.genericui.ext.alien.AlienWidgetNode
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewContextMenuTarget
import com.nexustools.genericui.ext.webview.WebViewHttpCacheConfig
import com.nexustools.genericui.ext.webview.desktop.NjsPlatformCompilerBootstrap
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.devtools.WebViewDevToolsAgent
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebFormControlPainter
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewCoreFeaturePlugins
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.compiler.cache.NjsCompilationCache
import com.nexustools.njs.compiler.cache.NjsSha256Hasher
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Undefined
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/**
 * Coordinates one isolated desktop WebView instance inside the worker OS process, binding
 * [WebAlienDocumentEngine] (Alien + Canvas2D + [WebViewFeaturePluginRegistry] hooks) to the NJS
 * runtime, event scheduler, DOM/CSSOM/BOM/Network/IPC bridges, input routing, and navigation state.
 */
class WebViewWorkerRuntime(
    initialWidth: Int,
    initialHeight: Int,
    val enableJavaScript: Boolean,
    val allowFileAccess: Boolean,
    val capabilities: WebViewResolvedCapabilities,
    val userAgentOverride: String?,
    private val onConsoleMessage: (level: String, message: String, sourceId: String, line: Int) -> Unit,
    private val onJavaScriptError: (String) -> Unit,
    private val onPageFinished: (url: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    private val onWebMessageToHost: (String) -> Unit,
    private val onHostBridgeCall: (name: String, payloadJson: String) -> String,
    njsCompilationCache: NjsCompilationCache? = null,
    private val onDevToolsEvent: (method: String, paramsJson: String) -> Unit = { _, _ -> },
    private val onInspectNodeRequested: (nodeId: Int, x: Float, y: Float) -> Unit = { _, _, _ -> },
    private val onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue? = { _, _, _ -> null },
    initialPrefersDark: Boolean = false,
    internal val pageScriptBudgetMs: Long = DEFAULT_PAGE_SCRIPT_BUDGET_MS,
    httpCacheConfig: WebViewHttpCacheConfig = WebViewHttpCacheConfig(),
    httpCacheDirectoryPath: String = "",
    profileDirectory: String? = null
) {
    companion object {
        internal const val DEFAULT_PAGE_SCRIPT_BUDGET_MS: Long = 120_000L
        private const val MAX_TOTAL_PAGE_LOAD_SCRIPT_WINDOW_MS: Long = 180_000L
        private const val PROGRESSIVE_FRAME_INTERVAL_MS: Long = 750L
        private const val PERIODIC_TICK_BUDGET_MS: Long = 1_500L
        private const val PERIODIC_TICK_HARD_BUDGET_MS: Long = 180_000L
        private const val DYNAMIC_SCRIPT_EXEC_BUDGET_MS: Long = 90_000L
        private const val DYNAMIC_SCRIPT_POST_LOAD_BUDGET_MS: Long = 90_000L
        private const val PRE_TIMERS_RESERVE_MS: Long = 14_000L
        private const val PRE_TIMERS_PER_ROUND_HARD_BUDGET_MS: Long = 60_000L
        private const val ONLOAD_GRACE_BUDGET_MS: Long = 18_000L
        private const val POST_TIMERS_GRACE_BUDGET_MS: Long = 60_000L
        private const val EVAL_POST_PUMP_BUDGET_MS: Long = 500L
        private const val LOAD_PHASE_WARN_THRESHOLD_MS: Long = 2_000L
        private const val LOAD_TOTAL_WARN_THRESHOLD_MS: Long = 5_000L
        private const val SCRIPT_PERF_WARN_THRESHOLD_MS: Long = 2_000L
        private const val MAX_PREPROCESSED_CACHE_ENTRIES: Int = 128
    }

    val engine: WebAlienDocumentEngine = WebAlienDocumentEngine(
        initialWidth = initialWidth,
        initialHeight = initialHeight,
        capabilities = capabilities,
        allowFileAccess = allowFileAccess,
        httpCacheConfig = httpCacheConfig,
        httpCacheDirectoryPath = httpCacheDirectoryPath
    ).apply {
        scriptingEnabled = enableJavaScript
        prefersDarkColorScheme = initialPrefersDark
    }
    val activeNjsCompilationCache: NjsCompilationCache = njsCompilationCache
        ?: RuntimeCompiler.compilationCache
        ?: WebViewDiskNjsCompilationCache()
    val runtimeCompiler: RuntimeCompiler = RuntimeCompiler(activeNjsCompilationCache).also { compiler ->
        NjsPlatformCompilerBootstrap.ensureInitialized(activeNjsCompilationCache)
        compiler.compilationCache = activeNjsCompilationCache
    }
    private val preprocessedScriptCache = LinkedHashMap<String, String>(32)
    private val loadedStylesheetLinkHrefs = LinkedHashMap<WebDomElement, String>()
    private val global: Global = Global(runtimeCompiler).apply { initStandards() }
    private var pageScriptScope: Scope = Scope(global)
    private val scheduler: NjsEventScheduler = NjsEventScheduler()
    private val events: NjsDomEventSystem = NjsDomEventSystem(global, scheduler)
    private val windowObj: GenericObject = global
    private val registry: NjsDomNodeRegistry
    private val customElements: NjsCustomElementsRegistry
    private val cssomAndGeometry: NjsCssomAndGeometryBridge
    private val canvas2d: NjsCanvas2DBridge
    private val imageAndElement: NjsImageAndElementBridge
    private val bom: NjsBomApisBridge
    internal val networkAndBridge: NjsNetworkAndHostBridge
    private val indexedDb: NjsIndexedDbBridge
    private val formControls: NjsFormControlsBridge
    private val editingBridge: NjsEditingAndSelectionBridge
    private val clipboardBridge: NjsClipboardAndDnDBridge
    private val offscreenBridge: NjsOffscreenAndBitmapBridge
    private val webAnimations: NjsWebAnimationsBridge
    private val writableStreamBridge: NjsWritableStreamBridge
    private val webCryptoBridge: NjsWebCryptoBridge
    private val cspSecurityEngine: NjsCspAndSriSecurityEngine
    private val originStoragePersistence: NjsOriginStoragePersistence
    private val fontLoaderBridge: NjsFontLoaderBridge
    private val resourceHintsAndPerfBridge: NjsResourceHintsAndPerfBridge
    private val esModuleLoader: NjsEsModuleLoader
    private val sseAndBeaconBridge: NjsEventSourceAndBeaconBridge
    private val fullscreenAndPointerLockBridge: NjsFullscreenAndPointerLockBridge
    private val webWorkersBridge: NjsWebWorkersBridge
    val pluginContext: WebViewWorkerPluginContext
    internal val devToolsAgent: WebViewDevToolsAgent

    var onFaviconChanged: ((String?) -> Unit)? = null
    var onProgressiveFrame: ((List<AlienDirtyTile>) -> Unit)? = null
    var currentFaviconUrl: String? = null
        private set
    private var faviconCheckNeeded: Boolean = false
    private var slowTaskDiagCount: Int = 0
    private var preventedRejectionDiagCount: Int = 0
    private var lastLoadedUrl: String? = null
    private var lastLoadedHtml: String? = null
    private var lastLoadedBaseUrl: String? = null
    private var lastWasHtml: Boolean = false
    private val stopRequested = AtomicBoolean(false)
    private val effectivePostLoadDynamicScriptBudgetMs: Long
        get() = minOf(DYNAMIC_SCRIPT_POST_LOAD_BUDGET_MS, pageScriptBudgetMs.coerceAtLeast(1L))
    private var lastTickMark = TimeSource.Monotonic.markNow()

    private val pointerButtonsDown = HashSet<Int>()
    private var hoveredElement: WebDomElement? = null
    private var activeElementForPointer: WebDomElement? = null
    private var lastDownElement: WebDomElement? = null
    private var lastClickMark: TimeSource.Monotonic.ValueTimeMark? = null
    private var lastClickX: Double = 0.0
    private var lastClickY: Double = 0.0
    private var lastClickButton: Int = -1
    private var clickDetailCount: Int = 0
    private var lastShiftKey: Boolean = false
    private var lastCtrlKey: Boolean = false
    private var lastAltKey: Boolean = false
    private var lastMetaKey: Boolean = false
    private var isWindowFocused: Boolean = true
    private var initialPageLoadActive: Boolean = false
    val isInitialPageLoadActive: Boolean
        get() = initialPageLoadActive
    private val registeredHostFunctions = LinkedHashSet<String>()
    private val userScripts = ArrayList<String>()

    init {
        engine.resourceLoader.isAbortedProvider = { stopRequested.load() }
        engine.onDiagnosticMessage = { level, msg ->
            emitConsoleMessage(level, msg, engine.document.url, 0)
        }
        engine.onExecutionBudgetCheck = {
            if (global.executionDeadlineCheck != null) {
                global.checkExecutionBudget()
            }
        }
        global.microtaskSink = { task -> scheduler.queueMicrotask(task) }
        scheduler.onError = { t ->
            reportAsyncJsError("scheduler", t)
        }
        scheduler.onSlowTask = { kind, durationMs, detail, aborted ->
            if (slowTaskDiagCount < 35) {
                slowTaskDiagCount++
                onConsoleMessage(
                    "warn",
                    "[TimerDiag] slow-$kind duration=${durationMs}ms aborted=$aborted initialLoad=$initialPageLoadActive detail=${detail.take(160)}",
                    lastLoadedUrl ?: engine.document.url,
                    0
                )
            }
        }

        NjsEs6Polyfills.install(global, scheduler)
        events.windowObject = windowObj
        events.attachEventTargetMethods(windowObj, windowObj)
        events.installConstructors()
        global.onUnhandledPromiseRejection = { reason, promise ->
            if (!stopRequested.load()) {
                val notPrevented = events.dispatchSimpleEvent(
                    targetKey = windowObj,
                    type = "unhandledrejection",
                    bubbles = false,
                    cancelable = true
                ) { evt ->
                    evt.set("promise", promise)
                    evt.set("reason", reason)
                }
                if (notPrevented) {
                    reportAsyncJsError("unhandledrejection", JSError.Thrown(reason))
                } else if (preventedRejectionDiagCount < 16) {
                    preventedRejectionDiagCount++
                    val reasonMsg = formatJsThrowable(JSError.Thrown(reason))
                    val stackStr = (reason as? GenericObject)?.get("stack", Scopable.OR_NULL)
                        ?.takeIf { it !== Undefined && it !== Null }
                        ?.toString()
                        ?.replace('\n', ' ')
                        ?.take(300)
                        .orEmpty()
                    onConsoleMessage(
                        "warn",
                        "[RejectionDiag] prevented unhandledrejection reason=${reasonMsg.take(240)} stack=$stackStr",
                        lastLoadedUrl ?: engine.document.url,
                        0
                    )
                }
            }
        }
        val eventTargetProto = (global.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val windowCtor = object : AbstractFunction(global) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun name(): String = "Window"
        }
        windowObj.setPrototypeOf(windowCtor.prototype())
        windowObj.setHidden("Window", windowCtor)
        global.setHidden("Window", windowCtor)

        for (alias in listOf("window", "self", "globalThis", "top", "parent")) {
            windowObj.setHidden(alias, windowObj)
        }

        registry = NjsDomNodeRegistry(global, engine, events).also {
            it.windowObject = windowObj
            it.installConstructors()
        }
        customElements = NjsCustomElementsRegistry(global, engine, registry, windowObj) { t ->
            reportAsyncJsError("customElements", t)
        }.also {
            registry.customElementsRegistry = it
            it.install()
        }
        cssomAndGeometry = NjsCssomAndGeometryBridge(global, engine, registry, events, windowObj).also {
            it.install()
        }
        canvas2d = NjsCanvas2DBridge(global, engine, registry).also {
            it.installConstructors()
        }
        imageAndElement = NjsImageAndElementBridge(global, engine, registry, events, scheduler).also {
            it.install()
        }
        bom = NjsBomApisBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            windowObj = windowObj,
            userAgentOverride = userAgentOverride,
            onNavigateRequest = { url -> loadUrl(url) },
            onReloadRequest = { reload() },
            onConsoleLog = { lvl, msg -> emitConsoleMessage(lvl, msg, engine.document.url, 0) }
        ).also {
            it.install()
        }
        networkAndBridge = NjsNetworkAndHostBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            registry = registry,
            bomBridge = bom,
            windowObj = windowObj,
            onConsoleLog = { lvl, msg -> emitConsoleMessage(lvl, msg, engine.document.url, 0) },
            onPostMessageToHost = onWebMessageToHost,
            onHostBridgeCall = onHostBridgeCall
        ).also {
            it.install()
            it.isInitialPageLoadActiveProvider = { initialPageLoadActive }
            it.wrapAsyncImageApply = { applyBlock -> imageAndElement.runInAsyncImageLoadTask(applyBlock) }
            engine.onAsyncRemoteImageRequested = { el, rawSrc, resolvedUrl, baseUrl ->
                it.scheduleAsyncImageFetch(el, rawSrc, resolvedUrl, baseUrl)
            }
        }
        indexedDb = NjsIndexedDbBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            windowObj = windowObj
        ).also {
            it.install()
        }
        formControls = NjsFormControlsBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            scheduler = scheduler,
            onHostPluginRequest = onHostPluginRequest
        ).also {
            it.install()
        }
        editingBridge = NjsEditingAndSelectionBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            scheduler = scheduler,
            windowObj = windowObj
        ).also {
            it.install()
        }
        clipboardBridge = NjsClipboardAndDnDBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            scheduler = scheduler,
            windowObj = windowObj,
            editingBridge = editingBridge,
            onHostPluginRequest = onHostPluginRequest
        ).also {
            it.install()
        }
        offscreenBridge = NjsOffscreenAndBitmapBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            createContext2DForBuffer = { ownerObj, bufferProvider, onDirty ->
                canvas2d.createContext2DForBuffer(ownerObj, bufferProvider, onDirty)
            }
        ).also {
            it.install()
        }
        webAnimations = NjsWebAnimationsBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events
        ).also {
            it.install()
        }
        WebViewCoreFeaturePlugins.ensureRegistered()
        originStoragePersistence = NjsOriginStoragePersistence(
            customStorageRootDir = profileDirectory,
            storageEnabled = capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true)
        )
        bom.originStoragePersistence = originStoragePersistence
        indexedDb.originStoragePersistence = originStoragePersistence
        writableStreamBridge = NjsWritableStreamBridge(
            jsGlobal = global,
            windowObj = windowObj,
            readableStreamCtorProvider = { global.get("ReadableStream", Scopable.OR_NULL) as? BaseFunction }
        ).also {
            it.install()
        }
        cspSecurityEngine = NjsCspAndSriSecurityEngine().also { sec ->
            sec.installSecurityPolicyViolationEvent(global, events, windowObj) { engine.document }
        }
        networkAndBridge.securityEngine = cspSecurityEngine
        webCryptoBridge = NjsWebCryptoBridge(global, scheduler, windowObj).also {
            it.install()
        }
        resourceHintsAndPerfBridge = NjsResourceHintsAndPerfBridge(global, engine, scheduler, windowObj).also { perf ->
            perf.install()
            networkAndBridge.nowMsProvider = { perf.nowMs() }
            networkAndBridge.resourceTimingRecorder = { url, initiatorType, startMs, endMs, transferSize, _ ->
                perf.recordResourceTiming(
                    name = url,
                    initiatorType = initiatorType,
                    startMs = startMs,
                    endMs = endMs,
                    transferSize = transferSize
                )
            }
            registry.linkBindHook = { el, jsObj ->
                perf.attachRelListSupports(jsObj, el)
            }
        }
        fontLoaderBridge = NjsFontLoaderBridge(global, engine, scheduler, windowObj).also { fonts ->
            fonts.install()
            registry.documentFontsBindHook = { _, docJs ->
                fonts.attachToDocumentObject(docJs)
            }
        }
        esModuleLoader = NjsEsModuleLoader(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            windowObj = windowObj,
            preprocessScript = { raw -> preprocessScript(raw) }
        ).also {
            it.install()
        }
        val installedNav = windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        sseAndBeaconBridge = NjsEventSourceAndBeaconBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            bomBridge = bom,
            windowObj = windowObj
        ).also {
            it.install(installedNav)
        }
        fullscreenAndPointerLockBridge = NjsFullscreenAndPointerLockBridge(
            jsGlobal = global,
            engine = engine,
            registry = registry,
            events = events,
            windowObj = windowObj,
            onFullscreenChange = { fullscreen ->
                onHostPluginRequest(
                    "genericui.core.window",
                    "setFullscreen",
                    BinaryValue.ofObject(mapOf("fullscreen" to BinaryValue.ofBoolean(fullscreen)))
                )
            },
            onPointerLockChange = { locked ->
                onHostPluginRequest(
                    "genericui.core.window",
                    "setPointerLock",
                    BinaryValue.ofObject(mapOf("locked" to BinaryValue.ofBoolean(locked)))
                )
            }
        ).also { fs ->
            val elemProto = (global.get("Element", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject
            fs.install(null, installedNav, elemProto)
        }
        webWorkersBridge = NjsWebWorkersBridge(
            jsGlobal = global,
            engine = engine,
            scheduler = scheduler,
            events = events,
            windowObj = windowObj,
            scriptLoader = { rawUrl, baseUrl ->
                try {
                    val res = engine.resourceLoader.loadSubresourceSync(rawUrl, baseUrl)
                    res.ok to res.decodeUtf8Text()
                } catch (t: Throwable) {
                    false to (t.message ?: "Failed loading worker script")
                }
            },
            onConsoleLog = { lvl, msg -> emitConsoleMessage(lvl, msg, engine.document.url, 0) },
            njsCompilationCache = activeNjsCompilationCache
        ).also {
            it.install()
        }

        canvas2d.externalImageBitmapResolver = { obj -> offscreenBridge.unwrapOffscreenOrBitmapBuffer(obj) }
        registry.canvasTransferOffscreenHandler = { canvasEl -> offscreenBridge.transferControlToOffscreen(canvasEl) }
        registry.documentTimelineProvider = { webAnimations.getDocumentTimeline() }
        registry.documentGetAnimationsHandler = { webAnimations.getDocumentAnimations() }
        registry.elementAnimateHandler = { el, kf, opts -> webAnimations.animateElement(el, kf, opts) }
        registry.elementGetAnimationsHandler = { el -> webAnimations.getElementAnimations(el) }

        pluginContext = WebViewWorkerPluginContext(
            jsGlobal = global,
            runtime = this,
            registry = registry,
            scheduler = scheduler,
            capabilities = capabilities,
            events = events,
            windowObj = windowObj,
            engine = engine,
            consoleLogger = { level, msg -> emitConsoleMessage(level, msg, engine.document.url, 0) },
            hostRequestSender = onHostPluginRequest
        )
        registry.canvasContextFactory = { canvasEl, ctxId, attrs ->
            when (ctxId.lowercase()) {
                "2d" -> if (capabilities.isEnabled(WebViewCapabilities.FEATURE_CANVAS2D, true)) canvas2d.getOrCreateContext2D(canvasEl) else Null
                "bitmaprenderer" -> offscreenBridge.getOrCreateBitmapRendererContext(canvasEl)
                else -> WebViewFeaturePluginRegistry.all().firstNotNullOfOrNull { plugin ->
                    plugin.createCanvasContext(canvasEl, ctxId, attrs, pluginContext)
                } ?: Null
            }
        }
        for (plugin in WebViewFeaturePluginRegistry.all()) {
            plugin.installWorkerApis(pluginContext)
        }
        syncWindowWebAssemblyBinding()

        devToolsAgent = WebViewDevToolsAgent(
            engine = engine,
            jsGlobal = global,
            domNodeRegistry = registry,
            preprocessAndCompileEval = { expr ->
                val code = preprocessScript(expr)
                val s = Scope(global)
                val compiled = NjsCompileSync.withLock {
                    global.compiler?.compile(code, engine.document.url, false)
                }
                compiled?.exec(global, s) ?: Undefined
            },
            pumpAfterEval = { pumpCycle(consumeElapsedMs(), pumpIterations = 2) },
            renderAfterMutation = {
                val dirty = renderDirtyTiles()
                if (dirty.isNotEmpty()) {
                    onProgressiveFrame?.invoke(dirty)
                }
            },
            onNavigate = { targetUrl ->
                val dirty = loadUrl(targetUrl)
                if (dirty.isNotEmpty()) {
                    onProgressiveFrame?.invoke(dirty)
                }
            },
            onReload = {
                val dirty = reload()
                if (dirty.isNotEmpty()) {
                    onProgressiveFrame?.invoke(dirty)
                }
            },
            preprocessedCacheCountProvider = { preprocessedScriptCache.size },
            njsCacheStatsProvider = {
                val disk = activeNjsCompilationCache as? WebViewDiskNjsCompilationCache
                (disk?.l1Hits?.toLong() ?: 0L) to (disk?.l2Hits?.toLong() ?: 0L)
            },
            emitCdpEvent = onDevToolsEvent,
            onInspectNodeRequested = onInspectNodeRequested
        )

        loadHtmlDocument("<html><head></head><body></body></html>", "about:blank", recordHistory = false, emitFinished = false)
    }

    private fun emitConsoleMessage(level: String, message: String, sourceId: String, line: Int) {
        onConsoleMessage(level, message, sourceId, line)
        devToolsAgent.onConsoleMessage(level, message, sourceId, line)
    }

    private fun emitJsError(errorText: String) {
        onJavaScriptError(errorText)
        devToolsAgent.onJavaScriptError(errorText)
    }

    private fun isBudgetExceededThrowable(t: Throwable?): Boolean {
        var cur = t
        var depth = 0
        while (cur != null && depth < 16) {
            if (cur is NjsExecutionBudgetExceededException) return true
            cur = when (cur) {
                is JSError.JavaException -> cur.cause
                else -> cur.cause
            }
            depth++
        }
        return false
    }

    private fun reportAsyncJsError(phase: String, t: Throwable) {
        if (isBudgetExceededThrowable(t)) {
            emitConsoleMessage("warn", "Script execution budget exceeded during $phase", engine.document.url, 0)
            return
        }
        val formatted = formatJsThrowable(t)
        emitJsError(formatted)
    }

    private inline fun <R> withExecutionDeadline(noinline deadlineCheck: (() -> Boolean)?, block: () -> R): R {
        val prev = global.executionDeadlineCheck
        global.executionDeadlineCheck = deadlineCheck
        return try {
            block()
        } finally {
            global.executionDeadlineCheck = prev
        }
    }

    fun setDevToolsAttached(attached: Boolean) {
        devToolsAgent.setAttached(attached)
    }

    fun handleDevToolsCommand(method: String, paramsJson: String): String =
        devToolsAgent.handleCommand(method, paramsJson)

    fun hitTestContextMenu(x: Float, y: Float): WebViewContextMenuTarget =
        devToolsAgent.hitTestContextMenu(x, y)

    fun dispatchWorkerPluginEvent(pluginId: String, eventName: String, payload: BinaryValue? = null) {
        pluginContext.dispatchHostPluginEvent(pluginId, eventName, payload)
    }

    private fun syncWindowWebAssemblyBinding() {
        val wasm = global.get("WebAssembly", Scopable.OR_NULL)
        if (wasm != null && wasm !== Undefined && wasm !== Null) {
            windowObj.setHidden("WebAssembly", wasm)
        }
    }

    val currentUrl: String get() = engine.document.url
    val currentTitle: String get() = engine.document.title
    val canGoBack: Boolean get() = bom.canGoBack()
    val canGoForward: Boolean get() = bom.canGoForward()
    val viewportWidth: Int get() = engine.session.viewportWidth
    val viewportHeight: Int get() = engine.session.viewportHeight
    val frameSequence: Long get() = engine.frameSequence

    fun registerHostBridgeName(name: String) {
        if (name.isNotEmpty()) registeredHostFunctions.add(name)
    }

    fun unregisterHostBridgeName(name: String) {
        registeredHostFunctions.remove(name)
    }

    fun addUserScript(script: String) {
        if (script.isNotBlank()) {
            userScripts.add(script)
        }
    }

    fun clearUserScripts() {
        userScripts.clear()
    }

    suspend fun clearHttpCache() {
        engine.resourceLoader.clearHttpCache()
    }

    fun loadUrl(rawUrl: String, recordHistory: Boolean = true): List<AlienDirtyTile> {
        val target = try {
            engine.resourceLoader.resolveUrl(rawUrl, engine.document.url)
        } catch (t: Throwable) {
            onJavaScriptError("Invalid URL '$rawUrl': ${t.message ?: t::class.simpleName}")
            return buildAndLoadFallbackErrorPage(rawUrl.ifBlank { "about:blank" }, "Page Load Error", t.message ?: "Malformed URL", recordHistory = recordHistory)
        }
        lastWasHtml = false
        lastLoadedUrl = target
        stopRequested.store(false)

        val navReqId = devToolsAgent.networkDomain.beginRequest(target, method = "GET", resourceType = "Document")
        val navStartMark = TimeSource.Monotonic.markNow()
        val res = try {
            engine.resourceLoader.loadSync(target, engine.document.url)
        } catch (t: Throwable) {
            val detail = t.message ?: t::class.simpleName ?: "Network Error"
            devToolsAgent.networkDomain.failRequest(
                navReqId,
                detail,
                navStartMark.elapsedNow().inWholeMicroseconds / 1000.0
            )
            emitConsoleMessage("error", "Navigation error for '$target': $detail", target, 0)
            return buildAndLoadFallbackErrorPage(target, "Page Load Error", detail, recordHistory = recordHistory)
        }
        val finalUrl = res.url.ifBlank { target }
        lastLoadedUrl = finalUrl
        val navElapsedMs = navStartMark.elapsedNow().inWholeMicroseconds / 1000.0
        if (!res.ok) {
            val detail = "HTTP ${res.status} ${res.statusText}".trim()
            devToolsAgent.networkDomain.completeRequest(
                requestId = navReqId,
                status = res.status,
                statusText = res.statusText,
                mimeType = res.mimeType.ifBlank { "text/html" },
                headers = res.headers,
                body = res.decodeUtf8Text(),
                fromDiskCache = false,
                fromMemoryCache = false,
                elapsedMs = navElapsedMs
            )
            emitConsoleMessage("error", "HTTP navigation failure for '$finalUrl': $detail", finalUrl, 0)
            return buildAndLoadFallbackErrorPage(finalUrl, "Page Load Error", detail, recordHistory = recordHistory)
        }
        val html = res.decodeUtf8Text()
        devToolsAgent.networkDomain.completeRequest(
            requestId = navReqId,
            status = res.status.takeIf { it > 0 } ?: 200,
            statusText = res.statusText.ifBlank { "OK" },
            mimeType = res.mimeType.ifBlank { "text/html" },
            headers = res.headers,
            body = html,
            fromDiskCache = res.status == 304,
            fromMemoryCache = finalUrl.startsWith("data:") || finalUrl.startsWith("about:"),
            elapsedMs = navElapsedMs
        )
        return try {
            loadHtmlDocument(html, finalUrl, recordHistory = recordHistory, emitFinished = true, responseHeaders = res.headers)
        } catch (t: Throwable) {
            val detail = t.message ?: t::class.simpleName ?: "Document Render Error"
            emitConsoleMessage("error", "Failed rendering '$finalUrl': $detail\n${t.stackTraceToString().take(1500)}", finalUrl, 0)
            onJavaScriptError("Failed rendering '$finalUrl': $detail")
            buildAndLoadFallbackErrorPage(finalUrl, "Page Load Error", detail, recordHistory = recordHistory)
        }
    }

    private fun buildAndLoadFallbackErrorPage(
        targetUrl: String,
        heading: String,
        detail: String,
        recordHistory: Boolean = true
    ): List<AlienDirtyTile> {
        val safeUrl = escapeHtml(targetUrl)
        val safeHeading = escapeHtml(heading)
        val safeDetail = escapeHtml(detail)
        val fallbackHtml = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8">
              <title>Page Load Error</title>
              <style>
                html, body { margin: 0; padding: 0; background-color: #0f172a; color: #f8fafc; font-family: sans-serif; }
                .error-card { max-width: 680px; margin: 48px auto; padding: 28px; background-color: #1e293b; border: 1px solid #334155; border-radius: 10px; }
                .error-title { margin: 0 0 12px 0; font-size: 24px; color: #f87171; }
                .error-url { margin: 0 0 12px 0; font-size: 14px; color: #93c5fd; }
                .error-detail { margin: 0 0 20px 0; font-size: 14px; color: #cbd5e1; }
                .retry-btn { display: inline-block; padding: 10px 20px; background-color: #2563eb; color: #ffffff; border: 1px solid #3b82f6; border-radius: 6px; font-size: 14px; cursor: pointer; }
              </style>
            </head>
            <body>
              <div class="error-card">
                <h1 class="error-title">$safeHeading</h1>
                <p class="error-url">$safeUrl</p>
                <p class="error-detail">$safeDetail</p>
                <button id="gui-retry-btn" class="retry-btn" type="button" data-gui-retry="1">Retry</button>
              </div>
              <script>
                (function() {
                  var btn = document.getElementById('gui-retry-btn');
                  if (btn) {
                    btn.addEventListener('click', function() { location.reload(); });
                  }
                })();
              </script>
            </body>
            </html>
        """.trimIndent()
        return loadHtmlDocument(fallbackHtml, targetUrl, recordHistory = recordHistory, emitFinished = true)
    }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    fun loadHtml(html: String, baseUrl: String?): List<AlienDirtyTile> {
        lastWasHtml = true
        lastLoadedHtml = html
        lastLoadedBaseUrl = baseUrl
        stopRequested.store(false)
        val effectiveUrl = baseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: "about:blank"
        return try {
            loadHtmlDocument(html, effectiveUrl, recordHistory = true, emitFinished = true)
        } catch (t: Throwable) {
            val detail = t.message ?: t::class.simpleName ?: "HTML Render Error"
            onJavaScriptError("Failed rendering HTML document: $detail")
            buildAndLoadFallbackErrorPage(effectiveUrl, "Render Error", detail)
        }
    }

    fun reload(): List<AlienDirtyTile> {
        return if (lastWasHtml && lastLoadedHtml != null) {
            loadHtmlDocument(lastLoadedHtml!!, lastLoadedBaseUrl ?: engine.document.url, recordHistory = false, emitFinished = true)
        } else if (!lastLoadedUrl.isNullOrEmpty()) {
            loadUrl(lastLoadedUrl!!, recordHistory = false)
        } else {
            renderDirtyTiles()
        }
    }

    fun stopLoading() {
        stopRequested.store(true)
    }

    fun goBack(): List<AlienDirtyTile> {
        val prevBaseUrl = engine.document.url.substringBefore('#')
        val (nextUrl, sameDoc) = bom.historyGoWithSameDocument(-1) ?: return emptyList()
        if (sameDoc || nextUrl.substringBefore('#') == prevBaseUrl) {
            return pumpAndRenderDirtyTiles(0f)
        }
        return loadUrl(nextUrl, recordHistory = false)
    }

    fun goForward(): List<AlienDirtyTile> {
        val prevBaseUrl = engine.document.url.substringBefore('#')
        val (nextUrl, sameDoc) = bom.historyGoWithSameDocument(1) ?: return emptyList()
        if (sameDoc || nextUrl.substringBefore('#') == prevBaseUrl) {
            return pumpAndRenderDirtyTiles(0f)
        }
        return loadUrl(nextUrl, recordHistory = false)
    }

    private fun preprocessScript(rawCode: String, deadlineCheck: (() -> Boolean)? = null): String {
        val cacheKey = "v${NjsEs6Preprocessor.PREPROCESSOR_VERSION}:${NjsSha256Hasher.sha256Hex(rawCode)}"
        preprocessedScriptCache[cacheKey]?.let {
            preprocessedScriptCache.remove(cacheKey)
            preprocessedScriptCache[cacheKey] = it
            return it
        }
        val preprocessed = NjsEs6Preprocessor.preprocess(rawCode, deadlineCheck)
        preprocessedScriptCache[cacheKey] = preprocessed
        while (preprocessedScriptCache.size > MAX_PREPROCESSED_CACHE_ENTRIES) {
            val eldest = preprocessedScriptCache.keys.firstOrNull() ?: break
            preprocessedScriptCache.remove(eldest)
        }
        return preprocessed
    }

    fun evaluateJavaScript(script: String): Pair<Boolean, String?> {
        if (!enableJavaScript) return false to null
        val result = try {
            val code = preprocessScript(script)
            val s = Scope(global)
            val compiled = NjsCompileSync.withLock {
                global.compiler?.compile(code, engine.document.url, false)
            }
            compiled?.exec(global, s) ?: Undefined
        } catch (t: Throwable) {
            throw IllegalStateException(formatJsThrowable(t), t)
        }
        pumpCycle(
            deltaMs = consumeElapsedMs(),
            pumpIterations = 1,
            maxTimersPerIteration = 16,
            budgetMs = EVAL_POST_PUMP_BUDGET_MS,
            hardAbortOnBudget = false,
            hardBudgetMsOverride = PERIODIC_TICK_HARD_BUDGET_MS
        )
        return serializeJsEvalResult(result)
    }

    fun callGuestCommunicationFunction(name: String, payloadJson: String): Pair<Boolean, String?> {
        if (!enableJavaScript) return false to null
        val (found, out) = networkAndBridge.invokeGuestCommunicationFunction(name, payloadJson)
        pumpCycle(consumeElapsedMs(), pumpIterations = 2)
        return if (found) true to out else false to null
    }

    fun deliverHostMessage(message: String) {
        if (!enableJavaScript) return
        networkAndBridge.deliverHostMessageToGuest(message)
        pumpCycle(consumeElapsedMs(), pumpIterations = 2)
    }

    fun resizeViewport(width: Int, height: Int): List<AlienDirtyTile> {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        engine.resizeViewport(w, h)
        cssomAndGeometry.notifyMediaQueryChange()
        events.dispatchSimpleEvent(windowObj, "resize", bubbles = false, cancelable = false)
        return pumpAndRenderDirtyTiles(0f)
    }

    fun setContentInsets(top: Float, right: Float, bottom: Float, left: Float): List<AlienDirtyTile> {
        engine.setContentInsets(top, right, bottom, left)
        return pumpAndRenderDirtyTiles(0f)
    }

    fun setPrefersDarkColorScheme(prefersDark: Boolean): List<AlienDirtyTile> {
        if (engine.prefersDarkColorScheme != prefersDark) {
            engine.prefersDarkColorScheme = prefersDark
            cssomAndGeometry.notifyMediaQueryChange()
        }
        return pumpAndRenderDirtyTiles(0f)
    }

    private fun syncDomScrollFromAlienNode(node: AlienWidgetNode) {
        if (node === engine.session.rootNode) {
            engine.document.documentElement?.let { docEl ->
                docEl.scrollLeftPx = node.scrollOffsetX.toDouble()
                docEl.scrollTopPx = node.scrollOffsetY.toDouble()
                events.dispatchSimpleEvent(docEl, "scroll", bubbles = false, cancelable = false)
            }
            events.dispatchSimpleEvent(windowObj, "scroll", bubbles = false, cancelable = false)
        } else {
            val domEl = engine.findDomElementForAlienNode(node) ?: return
            domEl.scrollLeftPx = node.scrollOffsetX.toDouble()
            domEl.scrollTopPx = node.scrollOffsetY.toDouble()
            events.dispatchSimpleEvent(domEl, "scroll", bubbles = false, cancelable = false)
        }
    }

    private fun currentButtonsMask(): Int {
        var mask = 0
        for (b in pointerButtonsDown) {
            mask = mask or (1 shl b)
        }
        return mask
    }

    private fun elementAncestorChain(el: WebDomElement?): List<WebDomElement> {
        val out = ArrayList<WebDomElement>()
        var cur = el
        while (cur != null) {
            out.add(cur)
            cur = cur.parentNode as? WebDomElement
        }
        return out
    }

    fun handlePointerEvent(kind: String, x: Float, y: Float, button: Int): List<AlienDirtyTile> {
        if (devToolsAgent.interceptPointerEvent(kind, x, y)) {
            return renderDirtyTiles()
        }
        engine.ensureLayoutSynced()
        val sbResult = engine.session.eventDispatcher.dispatchScrollbarPointerEvent(kind, x, y, button)
        if (sbResult.scrolledNode != null) {
            syncDomScrollFromAlienNode(sbResult.scrolledNode!!)
        }
        if (sbResult.handled) {
            return pumpAndRenderDirtyTiles(0f)
        }
        val px = x.toDouble()
        val py = y.toDouble()
        val scrollX = (engine.document.documentElement?.scrollLeftPx ?: 0.0)
        val scrollY = (engine.document.documentElement?.scrollTopPx ?: 0.0)
        val pageX = px + scrollX
        val pageY = py + scrollY
        val buttonsMask = currentButtonsMask()
        val hit = engine.hitTestElement(px, py)
        when (kind.lowercase()) {
            "move", "mousemove", "pointermove" -> {
                if (hit !== hoveredElement) {
                    val prev = hoveredElement
                    val prevChain = elementAncestorChain(prev)
                    val nextChain = elementAncestorChain(hit)
                    val nextSet = nextChain.toHashSet()
                    val prevSet = prevChain.toHashSet()
                    for (node in prevChain) {
                        if (node !in nextSet) {
                            node.isHoveredState = false
                        }
                    }
                    prev?.let {
                        events.dispatchPointerOrMouse(it, "pointerout", px, py, button, bubbles = true, cancelable = true, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                        events.dispatchPointerOrMouse(it, "mouseout", px, py, button, bubbles = true, cancelable = true, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                    }
                    for (node in prevChain) {
                        if (node !in nextSet) {
                            events.dispatchPointerOrMouse(node, "pointerleave", px, py, button, bubbles = false, cancelable = false, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                            events.dispatchPointerOrMouse(node, "mouseleave", px, py, button, bubbles = false, cancelable = false, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                        }
                    }
                    hoveredElement = hit
                    for (node in nextChain) {
                        if (node !in prevSet) {
                            node.isHoveredState = true
                        }
                    }
                    hit?.let { cur ->
                        events.dispatchPointerOrMouse(cur, "pointerover", px, py, button, bubbles = true, cancelable = true, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                        events.dispatchPointerOrMouse(cur, "mouseover", px, py, button, bubbles = true, cancelable = true, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                    }
                    for (i in nextChain.lastIndex downTo 0) {
                        val node = nextChain[i]
                        if (node !in prevSet) {
                            events.dispatchPointerOrMouse(node, "pointerenter", px, py, button, bubbles = false, cancelable = false, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                            events.dispatchPointerOrMouse(node, "mouseenter", px, py, button, bubbles = false, cancelable = false, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                        }
                    }
                }
                val target = hit ?: engine.document.body ?: engine.document.documentElement
                if (target != null) {
                    events.dispatchPointerOrMouse(target, "pointermove", px, py, button, bubbles = true, cancelable = true, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                    events.dispatchPointerOrMouse(target, "mousemove", px, py, button, bubbles = true, cancelable = true, buttons = buttonsMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                }
                clipboardBridge.onPointerMove(px, py, button, hit)
            }
            "down", "mousedown", "pointerdown" -> {
                pointerButtonsDown.add(button)
                val downMask = currentButtonsMask()
                val target = hit ?: engine.document.body ?: engine.document.documentElement
                activeElementForPointer?.isActiveState = false
                activeElementForPointer = hit
                lastDownElement = hit
                hit?.isActiveState = true
                if (hit != null && hit.isFocusable()) {
                    moveFocus(hit)
                } else {
                    moveFocus(null)
                }
                if (target != null) {
                    events.dispatchPointerOrMouse(target, "pointerdown", px, py, button, bubbles = true, cancelable = true, buttons = downMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                    events.dispatchPointerOrMouse(target, "mousedown", px, py, button, bubbles = true, cancelable = true, buttons = downMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                }
                if (button == 0) {
                    clipboardBridge.onPointerDown(px, py, button, hit)
                }
            }
            "up", "mouseup", "pointerup" -> {
                pointerButtonsDown.remove(button)
                val upMask = currentButtonsMask()
                val wasDragging = (button == 0) && clipboardBridge.onPointerUp(px, py, button, hit)
                val target = hit ?: activeElementForPointer ?: engine.document.body ?: engine.document.documentElement
                activeElementForPointer?.isActiveState = false
                if (target != null) {
                    events.dispatchPointerOrMouse(target, "pointerup", px, py, button, bubbles = true, cancelable = true, buttons = upMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                    events.dispatchPointerOrMouse(target, "mouseup", px, py, button, bubbles = true, cancelable = true, buttons = upMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                    if (!wasDragging && button == 0 && (hit === lastDownElement || hit == null && activeElementForPointer == null)) {
                        val prevMark = lastClickMark
                        val isMultiClick = prevMark != null &&
                            lastClickButton == button &&
                            prevMark.elapsedNow().inWholeMilliseconds <= 500L &&
                            kotlin.math.abs(px - lastClickX) <= 6.0 &&
                            kotlin.math.abs(py - lastClickY) <= 6.0
                        clickDetailCount = if (isMultiClick) clickDetailCount + 1 else 1
                        lastClickMark = TimeSource.Monotonic.markNow()
                        lastClickX = px
                        lastClickY = py
                        lastClickButton = button
                        val clickAllowed = events.dispatchPointerOrMouse(target, "click", px, py, button, bubbles = true, cancelable = true, buttons = upMask, detail = clickDetailCount, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                        if (clickDetailCount == 2) {
                            events.dispatchPointerOrMouse(target, "dblclick", px, py, button, bubbles = true, cancelable = true, buttons = upMask, detail = clickDetailCount, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                        }
                        if (hit != null) {
                            val localX = (px - hit.cachedLayoutX).toFloat()
                            val localY = (py - hit.cachedLayoutY).toFloat()
                            WebFormControlPainter.handleControlClick(hit, localX, localY, engine) { changedEl ->
                                events.dispatchSimpleEvent(changedEl, "input", bubbles = true, cancelable = false)
                                events.dispatchSimpleEvent(changedEl, "change", bubbles = true, cancelable = false)
                            }
                            if (clickAllowed) {
                                var anchor: WebDomElement? = hit
                                while (anchor != null && anchor.lowerTagName != "a") {
                                    anchor = anchor.parentNode as? WebDomElement
                                }
                                val href = anchor?.getAttribute("href")?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("javascript:", ignoreCase = true) }
                                if (href != null) {
                                    val resolved = engine.resourceLoader.resolveUrl(href, engine.document.url)
                                    activeElementForPointer = null
                                    lastDownElement = null
                                    return loadUrl(resolved)
                                }
                            }
                        }
                        if (hit?.getAttribute("data-gui-retry") == "1" && !enableJavaScript) {
                            activeElementForPointer = null
                            lastDownElement = null
                            return reload()
                        }
                    } else if (button == 2) {
                        events.dispatchPointerOrMouse(target, "contextmenu", px, py, button, bubbles = true, cancelable = true, buttons = upMask, pageX = pageX, pageY = pageY, shiftKey = lastShiftKey, ctrlKey = lastCtrlKey, altKey = lastAltKey, metaKey = lastMetaKey)
                    }
                }
                activeElementForPointer = null
                lastDownElement = null
            }
            "enter", "mouseenter", "pointerenter" -> {
                val target = hit ?: engine.document.body ?: engine.document.documentElement
                if (target != null) {
                    target.isHoveredState = true
                    hoveredElement = target
                    events.dispatchPointerOrMouse(target, "pointerenter", px, py, button, bubbles = false, cancelable = false)
                    events.dispatchPointerOrMouse(target, "mouseenter", px, py, button, bubbles = false, cancelable = false)
                }
            }
            "leave", "mouseleave", "pointerleave" -> {
                hoveredElement?.let { prev ->
                    prev.isHoveredState = false
                    events.dispatchPointerOrMouse(prev, "pointerleave", px, py, button, bubbles = false, cancelable = false)
                    events.dispatchPointerOrMouse(prev, "mouseleave", px, py, button, bubbles = false, cancelable = false)
                }
                hoveredElement = null
            }
            "cancel", "pointercancel" -> {
                pointerButtonsDown.clear()
                activeElementForPointer?.isActiveState = false
                activeElementForPointer = null
                lastDownElement = null
            }
        }
        return pumpAndRenderDirtyTiles(0f)
    }

    fun handleWheelEvent(x: Float, y: Float, deltaX: Float, deltaY: Float): List<AlienDirtyTile> {
        val hit = engine.hitTestElement(x.toDouble(), y.toDouble())
            ?: engine.document.body
            ?: engine.document.documentElement
            ?: return emptyList()
        events.dispatchWheel(hit, deltaX.toDouble(), deltaY.toDouble())

        var consumed = false
        var cur: WebDomElement? = hit
        while (cur != null) {
            if (cur !== engine.document.documentElement) {
                val node = cur.alienNode
                val nodeStyle = node?.lastResolvedVisualStyle ?: node?.resolveVisualStyle()
                if (node != null && nodeStyle != null &&
                    tryScrollAlienNodeByWheel(node, nodeStyle.overflowX, nodeStyle.overflowY, deltaX, deltaY)
                ) {
                    cur.scrollLeftPx = node.scrollOffsetX.toDouble()
                    cur.scrollTopPx = node.scrollOffsetY.toDouble()
                    events.dispatchSimpleEvent(cur, "scroll", bubbles = false, cancelable = false)
                    consumed = true
                    break
                }
            }
            cur = cur.parentNode as? WebDomElement
        }

        if (!consumed) {
            val rootNode = engine.session.rootNode
            val rootStyle = rootNode.lastResolvedVisualStyle ?: rootNode.resolveVisualStyle()
            if (tryScrollAlienNodeByWheel(rootNode, rootStyle.overflowX, rootStyle.overflowY, deltaX, deltaY)) {
                syncDomScrollFromAlienNode(rootNode)
            }
        }
        return pumpAndRenderDirtyTiles(0f)
    }

    private fun tryScrollAlienNodeByWheel(
        node: AlienWidgetNode,
        overflowX: OverflowBehavior,
        overflowY: OverflowBehavior,
        deltaX: Float,
        deltaY: Float
    ): Boolean {
        val viewW = if (node.viewportContentWidth > 0) node.viewportContentWidth else node.bounds.width
        val viewH = if (node.viewportContentHeight > 0) node.viewportContentHeight else node.bounds.height
        val canScrollY = (overflowY == OverflowBehavior.AUTO || overflowY == OverflowBehavior.SCROLL) &&
            node.scrollHeight > viewH
        val canScrollX = (overflowX == OverflowBehavior.AUTO || overflowX == OverflowBehavior.SCROLL) &&
            node.scrollWidth > viewW
        if (!canScrollY && !canScrollX) return false
        val maxX = if (canScrollX) (node.scrollWidth - viewW).coerceAtLeast(0) else node.scrollOffsetX
        val maxY = if (canScrollY) (node.scrollHeight - viewH).coerceAtLeast(0) else node.scrollOffsetY
        val nextX = if (canScrollX) (node.scrollOffsetX + deltaX.roundToInt()).coerceIn(0, maxX) else node.scrollOffsetX
        val nextY = if (canScrollY) (node.scrollOffsetY + deltaY.roundToInt()).coerceIn(0, maxY) else node.scrollOffsetY
        if (nextX == node.scrollOffsetX && nextY == node.scrollOffsetY) return false
        node.scrollTo(nextX, nextY)
        return true
    }

    fun handleKeyEvent(
        kind: String,
        key: String,
        code: String,
        keyCode: Int,
        shift: Boolean,
        ctrl: Boolean,
        alt: Boolean,
        meta: Boolean,
        text: String
    ): List<AlienDirtyTile> {
        val target = engine.document.activeElement ?: engine.document.body ?: engine.document.documentElement
            ?: return emptyList()
        val kLower = when (kind.lowercase()) {
            "down" -> "keydown"
            "up" -> "keyup"
            else -> kind.lowercase()
        }
        lastShiftKey = shift
        lastCtrlKey = ctrl
        lastAltKey = alt
        lastMetaKey = meta
        val allowed = events.dispatchKeyboard(target, kLower, key, code, keyCode, shift, ctrl, alt, meta)
        if (allowed && kLower == "keydown") {
            val isPrintable = key.length == 1 && !ctrl && !alt && !meta
            if (isPrintable || key == "Enter") {
                events.dispatchKeyboard(target, "keypress", key, code, keyCode, shift, ctrl, alt, meta)
            }
            val handledClipboard = clipboardBridge.handleKeyShortcut(target, key, ctrl, shift, alt, meta)
            if (!handledClipboard) {
                val handledEditing = editingBridge.handleKeyInput(target, key, text, ctrl, shift, alt, meta)
                if (!handledEditing && !ctrl && !alt && !meta) {
                    applyDefaultKeyEditToElement(target, key, text)
                }
            }
        }
        return pumpAndRenderDirtyTiles(0f)
    }

    fun handleFocusEvent(focused: Boolean): List<AlienDirtyTile> {
        isWindowFocused = focused
        if (!focused) {
            events.dispatchFocus(windowObj, "blur")
        } else {
            events.dispatchFocus(windowObj, "focus")
        }
        return pumpAndRenderDirtyTiles(0f)
    }

    fun needsPeriodicTick(): Boolean =
        scheduler.hasPendingAnimationFrames() ||
            scheduler.hasImminentTimers(2000.0) ||
            cssomAndGeometry.hasActiveAnimations() ||
            webAnimations.hasActiveAnimations() ||
            engine.hasActiveAlienAnimations() ||
            webWorkersBridge.hasActiveWorkers() ||
            networkAndBridge.hasPendingAsyncFetches() ||
            sseAndBeaconBridge.activeEventSourceCount() > 0 ||
            WebViewFeaturePluginRegistry.all().any { it.hasPendingAsyncWork(this) }

    fun nextTimerDelayMs(): Long? = scheduler.nextTimerDelayMs()

    private fun consumeElapsedMs(): Float {
        val measured = lastTickMark.elapsedNow().inWholeMicroseconds / 1000f
        lastTickMark = TimeSource.Monotonic.markNow()
        return measured.coerceIn(0f, 5_000f)
    }

    fun stepPeriodicTick(
        explicitDeltaMs: Float? = null,
        shouldYield: () -> Boolean = { false }
    ): List<AlienDirtyTile> {
        val dt = explicitDeltaMs ?: consumeElapsedMs().coerceAtLeast(1f)
        pumpCycle(
            deltaMs = dt,
            pumpIterations = 24,
            maxTimersPerIteration = 32,
            budgetMs = PERIODIC_TICK_BUDGET_MS,
            shouldYield = shouldYield,
            hardAbortOnBudget = false,
            hardBudgetMsOverride = PERIODIC_TICK_HARD_BUDGET_MS
        )
        refreshFaviconIfChanged(forceNotify = false)
        if (shouldYield()) {
            return emptyList()
        }
        return renderDirtyTiles()
    }

    fun renderDirtyTiles(): List<AlienDirtyTile> {
        val layoutMark = TimeSource.Monotonic.markNow()
        engine.ensureLayoutSynced()
        val layoutMs = layoutMark.elapsedNow().inWholeMicroseconds / 1000.0
        devToolsAgent.prepareOverlayForRender()
        val paintMark = TimeSource.Monotonic.markNow()
        val tiles = engine.renderAndConsumeDirtyTiles(fullFrame = false)
        val paintMs = paintMark.elapsedNow().inWholeMicroseconds / 1000.0
        devToolsAgent.recordFrameTiming(layoutMs, paintMs, compositeMs = paintMs * 0.25, dirtyTiles = tiles.size)
        return tiles
    }

    private fun scheduleStylesheetLinkLoadIfNeeded(el: WebDomElement, expectedDoc: WebDomDocument) {
        if (el.lowerTagName != "link" || !el.isConnected || engine.document !== expectedDoc || stopRequested.load()) return
        val relTokens = el.getAttribute("rel")?.trim()?.lowercase()?.split(Regex("\\s+")).orEmpty()
        if ("stylesheet" !in relTokens || "alternate" in relTokens) return
        val href = el.getAttribute("href")?.trim().orEmpty()
        if (href.isEmpty()) return
        val resolvedHref = engine.resourceLoader.resolveUrl(href, engine.resolveDocumentBaseUrl())
        if (loadedStylesheetLinkHrefs[el] == resolvedHref) return
        loadedStylesheetLinkHrefs[el] = resolvedHref
        scheduler.setTimeout(0.0, "linkStylesheet:${resolvedHref.takeLast(48)}") {
            if (!el.isConnected || engine.document !== expectedDoc || stopRequested.load()) return@setTimeout
            val ok = engine.loadStylesheetForLinkElement(el, resolvedHref)
            if (el.isConnected && engine.document === expectedDoc && !stopRequested.load()) {
                events.dispatchSimpleEvent(el, if (ok) "load" else "error", bubbles = false, cancelable = false)
            }
        }
    }

    fun dispose() {
        loadedStylesheetLinkHrefs.clear()
        scheduler.clearAll()
        bom.clearTransientState()
        imageAndElement.clearTransientState()
        formControls.clearTransientState()
        WebFormInputValidator.clearAll()
        editingBridge.resetForNewDocument()
        clipboardBridge.resetForNewDocument()
        offscreenBridge.clearForNewDocument()
        webAnimations.resetForNewDocument()
        writableStreamBridge.dispose()
        sseAndBeaconBridge.dispose()
        fullscreenAndPointerLockBridge.dispose()
        webWorkersBridge.dispose()
        esModuleLoader.clear()
        webCryptoBridge.clearTransientState()
        networkAndBridge.dispose()
        events.clearAll()
        WebViewFeaturePluginRegistry.all().forEach { it.onWorkerDisposed(this) }
        engine.dispose()
    }

    private fun loadHtmlDocument(
        html: String,
        url: String,
        recordHistory: Boolean,
        emitFinished: Boolean,
        responseHeaders: Map<String, String> = emptyMap()
    ): List<AlienDirtyTile> {
        scheduler.clearAll()
        events.clearAll()
        networkAndBridge.clearTransientState()
        formControls.clearTransientState()
        WebFormInputValidator.clearAll()
        editingBridge.resetForNewDocument()
        clipboardBridge.resetForNewDocument()
        offscreenBridge.clearForNewDocument()
        webAnimations.resetForNewDocument()
        writableStreamBridge.clearTransientState()
        sseAndBeaconBridge.clearTransientState()
        fullscreenAndPointerLockBridge.resetForNewDocument()
        webWorkersBridge.clearTransientState()
        esModuleLoader.clear()
        webCryptoBridge.clearTransientState()
        registry.clearCache()
        customElements.clearForNewDocument()
        cssomAndGeometry.clearTransientState()
        imageAndElement.clearTransientState()
        hoveredElement = null
        activeElementForPointer = null
        lastDownElement = null
        pointerButtonsDown.clear()
        faviconCheckNeeded = false
        slowTaskDiagCount = 0
        preventedRejectionDiagCount = 0

        val totalLoadStart = TimeSource.Monotonic.markNow()
        var parseMs = 0L
        var initLayoutMs = 0L
        var scriptsMs = 0L
        var dclMs = 0L
        var asyncScriptsMs = 0L
        var iframesMs = 0L
        var onloadMs = 0L
        var timersMs = 0L
        var finalRenderMs = 0L
        fun checkPhaseThreshold(phaseName: String, ms: Long) {
            if (ms > LOAD_PHASE_WARN_THRESHOLD_MS) {
                onConsoleMessage("warn", "[LoadPhase] $url phase=$phaseName duration=${ms}ms", url, 0)
            }
        }

        val parseStart = TimeSource.Monotonic.markNow()
        val parsedDoc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument(html, WebDomHtmlParser.HTML_OPTIONS),
            url = url,
            allowStorage = capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true)
        )
        parseMs = parseStart.elapsedNow().inWholeMilliseconds
        checkPhaseThreshold("parse", parseMs)

        val initLayoutStart = TimeSource.Monotonic.markNow()
        parsedDoc.readyState = "loading"
        loadedStylesheetLinkHrefs.clear()
        engine.replaceDocument(parsedDoc)
        cspSecurityEngine.applyFromDocumentAndHeaders(parsedDoc, responseHeaders)
        devToolsAgent.onDocumentPrepared(parsedDoc)
        parsedDoc.onElementConnected = { el ->
            customElements.onElementConnected(el)
            val tag = el.lowerTagName
            if (tag == "img" && !el.imageLoadedComplete) {
                imageAndElement.scheduleImageLoadIfNeeded(el)
            }
            if (tag == "link") {
                scheduleStylesheetLinkLoadIfNeeded(el, parsedDoc)
            }
            if (tag == "link" || tag == "base" || tag == "head") {
                faviconCheckNeeded = true
            }
            el.parentNode?.let { parent -> devToolsAgent.onDomChildInserted(parent, el) }
        }
        parsedDoc.onElementDisconnected = { el ->
            customElements.onElementDisconnected(el)
            val tag = el.lowerTagName
            if (tag == "link" || tag == "base") {
                faviconCheckNeeded = true
            }
            el.parentNode?.let { parent -> devToolsAgent.onDomChildRemoved(parent, el) }
        }
        parsedDoc.onAttributeChanged = { el, attrName, oldVal, newVal ->
            customElements.onAttributeChanged(el, attrName, oldVal, newVal)
            val tag = el.lowerTagName
            if (oldVal != newVal) {
                if (tag == "img" && (attrName == "src" || attrName == "srcset" || attrName == "sizes")) {
                    imageAndElement.onImageMutation(el)
                } else if (tag == "source" &&
                    (attrName == "src" || attrName == "srcset" || attrName == "sizes" || attrName == "media" || attrName == "type")
                ) {
                    imageAndElement.onSourceMutation(el)
                } else if (tag == "script" && attrName == "src" && !newVal.isNullOrBlank() && el.isConnected) {
                    parsedDoc.onDynamicScriptInserted?.invoke(el)
                } else if (tag == "link" && (attrName == "href" || attrName == "rel") && el.isConnected) {
                    scheduleStylesheetLinkLoadIfNeeded(el, parsedDoc)
                }
            }
            if ((tag == "link" || tag == "base") && (attrName == "href" || attrName == "rel")) {
                faviconCheckNeeded = true
            }
            devToolsAgent.onDomAttributeModified(el, attrName, newVal)
        }
        cssomAndGeometry.resetStylesheets()
        pageScriptScope = Scope(global)
        bom.syncForNewDocument(url, resetHistory = false, pushHistory = recordHistory && historyEmptyAfterResetCheck(url))

        val docJs = registry.wrapNode(parsedDoc)
        windowObj.setHidden("document", docJs)
        fontLoaderBridge.attachToDocumentObject(docJs)
        val docBaseUrl = engine.resolveDocumentBaseUrl()
        for (styleEl in parsedDoc.querySelectorAll("style")) {
            val cssText = styleEl.textContent
            if (cssText.contains("@font-face", ignoreCase = true)) {
                fontLoaderBridge.registerCssFontFaceRules(cssText, docBaseUrl)
            }
        }
        resourceHintsAndPerfBridge.scanDocumentResourceHints(parsedDoc)

        refreshFaviconIfChanged(forceNotify = true)
        devToolsAgent.onDocumentStylesCollected(parsedDoc)
        devToolsAgent.networkDomain.recordStaticDocumentSubresources()
        if (lastWasHtml) {
            devToolsAgent.networkDomain.recordInlineDocumentLoad(url, html, 0.5)
        }

        val effectivePageScriptBudgetMs = pageScriptBudgetMs.coerceAtLeast(1L)
        engine.resourceLoader.beginSubresourceSession(budgetMs = effectivePageScriptBudgetMs)
        var abortedOrStopped = false
        initialPageLoadActive = true
        var dirty: List<AlienDirtyTile> = emptyList()
        val cancelEarlyWatchdog = WorkerPlatformServices.startLoadWatchdog(timeoutMs = 30_000L) { stack ->
            onConsoleMessage("warn", "[LoadWatchdog] loadUrl still active at 30s ($url): $stack", url, 0)
        }
        val cancelWatchdog = WorkerPlatformServices.startLoadWatchdog(timeoutMs = 60_000L) { stack ->
            onConsoleMessage("warn", "[LoadWatchdog] loadUrl still active at 60s ($url): $stack", url, 0)
        }
        try {
            // Bind DOM geometry/cssom updates first so layout queries work during script startup
            try {
                engine.ensureLayoutSynced()
            } catch (t: Throwable) {
                onConsoleMessage("warn", "Initial layout sync fallback: ${t.message}", url, 0)
            }

            val scripts = if (enableJavaScript) collectDocumentScripts(parsedDoc) else emptyList()
            val blockingScripts = scripts.filter { sc ->
                val isAsync = sc.hasAttribute("async")
                val isDefer = sc.hasAttribute("defer") && !sc.getAttribute("src").isNullOrBlank()
                !isAsync && !isDefer
            }
            val deferScripts = scripts.filter { sc ->
                !sc.hasAttribute("async") && sc.hasAttribute("defer") && !sc.getAttribute("src").isNullOrBlank()
            }
            val asyncScripts = scripts.filter { sc -> sc.hasAttribute("async") }

            if (scripts.isNotEmpty() && !stopRequested.load()) {
                val initDirty = try {
                    engine.renderAndConsumeDirtyTiles(fullFrame = true)
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    onConsoleMessage("warn", "Initial layout render skipped (${t.message ?: t::class.simpleName})", url, 0)
                    emptyList()
                }
                if (initDirty.isNotEmpty()) {
                    onProgressiveFrame?.invoke(initDirty)
                }
            }
            initLayoutMs = initLayoutStart.elapsedNow().inWholeMilliseconds
            checkPhaseThreshold("initLayout", initLayoutMs)

            val executedScripts = HashSet<WebDomElement>()
            val scheduledDynamicScripts = HashSet<WebDomElement>()
            val deferredPastBudget = ArrayList<WebDomElement>()
            val pageLoadScriptStart = TimeSource.Monotonic.markNow()
            fun remainingPageBudgetMs(): Long {
                val scriptRem = effectivePageScriptBudgetMs - pageLoadScriptStart.elapsedNow().inWholeMilliseconds
                val totalRem = MAX_TOTAL_PAGE_LOAD_SCRIPT_WINDOW_MS - totalLoadStart.elapsedNow().inWholeMilliseconds
                return minOf(scriptRem, totalRem).coerceAtLeast(0L)
            }
            fun isPageBudgetExhausted(): Boolean =
                stopRequested.load() || remainingPageBudgetMs() <= 0L
            var budgetWarningLogged = false
            fun warnBudgetExhausted(phase: String) {
                if (!budgetWarningLogged) {
                    budgetWarningLogged = true
                    onConsoleMessage(
                        "warn",
                        "Page script budget (${effectivePageScriptBudgetMs}ms) reached for '$url' during $phase; deferring remaining scripts",
                        url,
                        0
                    )
                }
            }

            // Inline dynamic scripts execute eagerly on insertion while within page load budget;
            // external dynamic <script src> and post-budget dynamic scripts execute asynchronously via task queue
            parsedDoc.onDynamicScriptInserted = { dynScript ->
                if (enableJavaScript && !stopRequested.load() && !executedScripts.contains(dynScript)) {
                    val hasExternalSrc = !dynScript.getAttribute("src")?.trim().isNullOrEmpty()
                    val activeGlobalDeadline = global.executionDeadlineCheck
                    if (initialPageLoadActive && !hasExternalSrc && !isPageBudgetExhausted()) {
                        val dynStart = TimeSource.Monotonic.markNow()
                        val remMs = minOf(remainingPageBudgetMs().coerceAtLeast(1L), DYNAMIC_SCRIPT_EXEC_BUDGET_MS)
                        executeScriptElement(
                            dynScript,
                            executedScripts,
                            deadlineCheck = {
                                stopRequested.load() ||
                                    isPageBudgetExhausted() ||
                                    (activeGlobalDeadline?.invoke() == true) ||
                                    dynStart.elapsedNow().inWholeMilliseconds >= remMs
                            },
                            remainingBudgetMsProvider = {
                                minOf(
                                    remainingPageBudgetMs().coerceAtLeast(1L),
                                    (remMs - dynStart.elapsedNow().inWholeMilliseconds).coerceAtLeast(1L)
                                )
                            }
                        )
                    } else if (!initialPageLoadActive && !hasExternalSrc) {
                        val dynStart = TimeSource.Monotonic.markNow()
                        val postBudgetMs = effectivePostLoadDynamicScriptBudgetMs
                        executeScriptElement(
                            dynScript,
                            executedScripts,
                            deadlineCheck = {
                                stopRequested.load() ||
                                    dynStart.elapsedNow().inWholeMilliseconds >= postBudgetMs
                            },
                            remainingBudgetMsProvider = {
                                (postBudgetMs - dynStart.elapsedNow().inWholeMilliseconds).coerceAtLeast(1L)
                            }
                        )
                    } else if (scheduledDynamicScripts.add(dynScript)) {
                        val dynSrc = dynScript.getAttribute("src")?.trim().orEmpty()
                        scheduler.setTimeout(0.0, "dynScript:$dynSrc") {
                            if (enableJavaScript && !stopRequested.load() && engine.document === parsedDoc && !executedScripts.contains(dynScript)) {
                                val activeTimerDeadline = global.executionDeadlineCheck
                                if (initialPageLoadActive && activeTimerDeadline?.invoke() == true) {
                                    deferredPastBudget.add(dynScript)
                                    return@setTimeout
                                }
                                val dynStart = TimeSource.Monotonic.markNow()
                                val maxDynBudgetMs = if (initialPageLoadActive) {
                                    minOf(DYNAMIC_SCRIPT_EXEC_BUDGET_MS, (remainingPageBudgetMs() - PRE_TIMERS_RESERVE_MS).coerceAtLeast(1_500L)).coerceAtMost(remainingPageBudgetMs().coerceAtLeast(1L))
                                } else {
                                    effectivePostLoadDynamicScriptBudgetMs
                                }
                                val completed = executeScriptElement(
                                    dynScript,
                                    executedScripts,
                                    deadlineCheck = {
                                        stopRequested.load() ||
                                            (initialPageLoadActive && isPageBudgetExhausted()) ||
                                            (initialPageLoadActive && activeTimerDeadline?.invoke() == true) ||
                                            dynStart.elapsedNow().inWholeMilliseconds >= maxDynBudgetMs
                                    },
                                    remainingBudgetMsProvider = {
                                        val localRem = (maxDynBudgetMs - dynStart.elapsedNow().inWholeMilliseconds).coerceAtLeast(1L)
                                        if (initialPageLoadActive) {
                                            minOf(remainingPageBudgetMs().coerceAtLeast(1L), localRem)
                                        } else {
                                            localRem
                                        }
                                    }
                                )
                                if (!completed && initialPageLoadActive && !executedScripts.contains(dynScript)) {
                                    deferredPastBudget.add(dynScript)
                                }
                            }
                        }
                    }
                }
            }

            val scriptsStart = TimeSource.Monotonic.markNow()
            if (enableJavaScript && !stopRequested.load() && userScripts.isNotEmpty()) {
                for (userScript in userScripts.toList()) {
                    if (stopRequested.load() || isPageBudgetExhausted()) break
                    try {
                        withExecutionDeadline(::isPageBudgetExhausted) {
                            val code = preprocessScript(userScript, ::isPageBudgetExhausted)
                            val compiled = NjsCompileSync.withLock {
                                global.compiler?.compile(code, "preload://user-script", false)
                            }
                            compiled?.exec(global, pageScriptScope)
                            if (!stopRequested.load()) {
                                scheduler.drainMicrotasks()
                            }
                        }
                    } catch (t: Throwable) {
                        if (isBudgetExceededThrowable(t)) break
                        reportAsyncJsError("userScript", t)
                    }
                }
            }
            if (enableJavaScript && !stopRequested.load()) {
                var lastProgressiveMark = TimeSource.Monotonic.markNow()
                val deferSet = deferScripts.toHashSet()
                val scheduledScripts = blockingScripts + deferScripts
                for ((idx, sc) in scheduledScripts.withIndex()) {
                    if (stopRequested.load()) {
                        abortedOrStopped = true
                        break
                    }
                    if (isPageBudgetExhausted()) {
                        warnBudgetExhausted("scheduledScripts")
                        for (remIdx in idx until scheduledScripts.size) {
                            val rem = scheduledScripts[remIdx]
                            if (rem in deferSet) deferredPastBudget.add(rem)
                        }
                        break
                    }
                    val completed = executeScriptElement(
                        sc,
                        executedScripts,
                        deadlineCheck = ::isPageBudgetExhausted,
                        remainingBudgetMsProvider = ::remainingPageBudgetMs
                    )
                    if (!completed) {
                        warnBudgetExhausted("scheduledScripts")
                        if (sc in deferSet && sc !in executedScripts) deferredPastBudget.add(sc)
                        for (remIdx in (idx + 1) until scheduledScripts.size) {
                            val rem = scheduledScripts[remIdx]
                            if (rem in deferSet) deferredPastBudget.add(rem)
                        }
                        break
                    }
                    if (lastProgressiveMark.elapsedNow().inWholeMilliseconds >= PROGRESSIVE_FRAME_INTERVAL_MS && !stopRequested.load()) {
                        lastProgressiveMark = TimeSource.Monotonic.markNow()
                        try {
                            engine.ensureLayoutSynced()
                            val progDirty = engine.renderAndConsumeDirtyTiles(fullFrame = false)
                            if (progDirty.isNotEmpty()) {
                                onProgressiveFrame?.invoke(progDirty)
                            }
                        } catch (t: Throwable) {
                            if (t is CancellationException || t is Error) throw t
                            onConsoleMessage("warn", "Progressive render skipped (${t.message ?: t::class.simpleName})", url, 0)
                        }
                    }
                }
            }
            scriptsMs = scriptsStart.elapsedNow().inWholeMilliseconds
            checkPhaseThreshold("scripts", scriptsMs)

            val dclStart = TimeSource.Monotonic.markNow()
            parsedDoc.readyState = "interactive"
            if (!stopRequested.load() && !isPageBudgetExhausted()) {
                try {
                    withExecutionDeadline(::isPageBudgetExhausted) {
                        events.dispatchSimpleEvent(parsedDoc, "readystatechange", bubbles = false, cancelable = false)
                        events.dispatchSimpleEvent(parsedDoc, "DOMContentLoaded", bubbles = true, cancelable = false)
                    }
                } catch (t: Throwable) {
                    reportAsyncJsError("domContentLoaded", t)
                }
            }
            dclMs = dclStart.elapsedNow().inWholeMilliseconds
            checkPhaseThreshold("dcl", dclMs)

            val asyncStart = TimeSource.Monotonic.markNow()
            if (enableJavaScript && !stopRequested.load() && asyncScripts.isNotEmpty()) {
                for ((idx, sc) in asyncScripts.withIndex()) {
                    if (stopRequested.load()) {
                        abortedOrStopped = true
                        break
                    }
                    if (isPageBudgetExhausted()) {
                        warnBudgetExhausted("asyncScripts")
                        deferredPastBudget.addAll(asyncScripts.subList(idx, asyncScripts.size))
                        break
                    }
                    val completed = executeScriptElement(
                        sc,
                        executedScripts,
                        deadlineCheck = ::isPageBudgetExhausted,
                        remainingBudgetMsProvider = ::remainingPageBudgetMs
                    )
                    if (!completed) {
                        warnBudgetExhausted("asyncScripts")
                        if (sc !in executedScripts) deferredPastBudget.add(sc)
                        if (idx + 1 < asyncScripts.size) {
                            deferredPastBudget.addAll(asyncScripts.subList(idx + 1, asyncScripts.size))
                        }
                        break
                    }
                }
            }
            asyncScriptsMs = asyncStart.elapsedNow().inWholeMilliseconds
            checkPhaseThreshold("asyncScripts", asyncScriptsMs)

            // Load iframes & flush queued dynamic external scripts / immediate timers within shared page-load budget
            if (!stopRequested.load() && !isPageBudgetExhausted()) {
                val iframesStart = TimeSource.Monotonic.markNow()
                networkAndBridge.loadOutstandingIframes(shouldStop = { isPageBudgetExhausted() }, deferHiddenIframes = true)
                iframesMs = iframesStart.elapsedNow().inWholeMilliseconds
                checkPhaseThreshold("iframes", iframesMs)

                val preTimersStart = TimeSource.Monotonic.markNow()
                val preTimersReserveMs = PRE_TIMERS_RESERVE_MS
                val preTimersStartElapsedBudget = remainingPageBudgetMs()
                val preTimersShouldYield: () -> Boolean = {
                    stopRequested.load() ||
                        isPageBudgetExhausted() ||
                        (remainingPageBudgetMs() <= preTimersReserveMs && preTimersStartElapsedBudget > preTimersReserveMs)
                }
                val preTimersSoftBudgetMs = (preTimersStartElapsedBudget - preTimersReserveMs).coerceAtLeast(1_500L)
                try {
                    for (round in 0 until 16) {
                        if (preTimersShouldYield()) break
                        var taskStartMark = TimeSource.Monotonic.markNow()
                        val resetTaskClock: () -> Unit = { taskStartMark = TimeSource.Monotonic.markNow() }
                        val roundHardDeadline: () -> Boolean = {
                            stopRequested.load() ||
                                taskStartMark.elapsedNow().inWholeMilliseconds >= PRE_TIMERS_PER_ROUND_HARD_BUDGET_MS
                        }
                        var ranTimers = 0
                        withExecutionDeadline(roundHardDeadline) {
                            scheduler.drainMicrotasks(resetTaskClock)
                            if (!preTimersShouldYield()) {
                                networkAndBridge.pumpAsyncFetches(resetTaskClock)
                                val remBudgetMs = remainingPageBudgetMs()
                                if (remBudgetMs > 0L && !preTimersShouldYield()) {
                                    ranTimers = scheduler.flushReadyTimersAndPump(
                                        maxTimers = 16,
                                        budgetMs = minOf(preTimersSoftBudgetMs, 2_000L),
                                        shouldYield = preTimersShouldYield,
                                        postRafShouldYield = { stopRequested.load() || isPageBudgetExhausted() },
                                        onTaskStart = resetTaskClock,
                                        ensureRafRunsBeforeFrame = true
                                    )
                                    if (!preTimersShouldYield()) {
                                        bom.evaluateObservers()
                                        scheduler.drainMicrotasks(resetTaskClock)
                                    }
                                }
                            }
                        }
                        if (preTimersShouldYield() || (ranTimers == 0 && !scheduler.hasPendingAnimationFrames())) break
                    }
                } catch (t: Throwable) {
                    if (!isBudgetExceededThrowable(t)) throw t
                    warnBudgetExhausted("preTimers")
                }
                timersMs += preTimersStart.elapsedNow().inWholeMilliseconds
            }

            val onloadStart = TimeSource.Monotonic.markNow()
            parsedDoc.readyState = "complete"
            resourceHintsAndPerfBridge.recordNavigationTiming(url = parsedDoc.url)
            if (!stopRequested.load()) {
                val onloadBudgetMs = maxOf(remainingPageBudgetMs(), ONLOAD_GRACE_BUDGET_MS)
                val onloadDeadline: () -> Boolean = {
                    stopRequested.load() || onloadStart.elapsedNow().inWholeMilliseconds >= onloadBudgetMs
                }
                try {
                    withExecutionDeadline(onloadDeadline) {
                        events.dispatchSimpleEvent(parsedDoc, "readystatechange", bubbles = false, cancelable = false)
                        events.dispatchSimpleEvent(windowObj, "load", bubbles = false, cancelable = false)
                    }
                } catch (t: Throwable) {
                    reportAsyncJsError("onload", t)
                }
            }
            onloadMs = onloadStart.elapsedNow().inWholeMilliseconds
            checkPhaseThreshold("onload", onloadMs)
            lastTickMark = TimeSource.Monotonic.markNow()

            // Pump any immediate setTimeout(..., 0) & Promise/rAF chains triggered by onload within remaining shared budget or grace budget
            if (!stopRequested.load()) {
                val postTimersStart = TimeSource.Monotonic.markNow()
                val postTimersBudgetMs = maxOf(remainingPageBudgetMs(), POST_TIMERS_GRACE_BUDGET_MS)
                pumpCycle(
                    0f,
                    pumpIterations = 128,
                    budgetMs = postTimersBudgetMs,
                    shouldYield = { stopRequested.load() },
                    hardAbortOnBudget = false,
                    hardBudgetMsOverride = 60_000L
                )
                timersMs += postTimersStart.elapsedNow().inWholeMilliseconds
            }
            checkPhaseThreshold("timers", timersMs)
            if (deferredPastBudget.isNotEmpty() && !stopRequested.load()) {
                scheduleDeferredScriptsIncrementally(deferredPastBudget, executedScripts, parsedDoc)
            }
            if (abortedOrStopped || stopRequested.load()) {
                val totalMs = totalLoadStart.elapsedNow().inWholeMilliseconds
                if (totalMs > LOAD_TOTAL_WARN_THRESHOLD_MS) {
                    onConsoleMessage(
                        "warn",
                        "[LoadPhase] $url aborted=true total=${totalMs}ms parse=${parseMs}ms initLayout=${initLayoutMs}ms scripts=${scriptsMs}ms dcl=${dclMs}ms asyncScripts=${asyncScriptsMs}ms iframes=${iframesMs}ms onload=${onloadMs}ms timers=${timersMs}ms finalRender=${finalRenderMs}ms",
                        url,
                        0
                    )
                }
            } else {
                initialPageLoadActive = false
                if (!isPageBudgetExhausted() && !stopRequested.load()) {
                    networkAndBridge.flushDeferredIframes(
                        shouldStop = { stopRequested.load() || isPageBudgetExhausted() }
                    )
                }
                engine.resourceLoader.capRemainingSubresourceBudget(
                    minOf(remainingPageBudgetMs().coerceAtLeast(3_000L), 8_000L)
                )
                val finalRenderStart = TimeSource.Monotonic.markNow()
                val elapsedBeforeFinalRender = totalLoadStart.elapsedNow().inWholeMilliseconds
                if (elapsedBeforeFinalRender > 20_000L) {
                    onConsoleMessage(
                        "warn",
                        "[LoadPhase] $url phase=finalRender-start elapsed=${elapsedBeforeFinalRender}ms",
                        url,
                        0
                    )
                }
                val layoutSyncStart = TimeSource.Monotonic.markNow()
                engine.ensureLayoutSynced()
                val ensureLayoutMs = layoutSyncStart.elapsedNow().inWholeMilliseconds
                val renderTilesStart = TimeSource.Monotonic.markNow()
                dirty = engine.renderAndConsumeDirtyTiles(fullFrame = true)
                val renderTilesMs = renderTilesStart.elapsedNow().inWholeMilliseconds
                finalRenderMs = finalRenderStart.elapsedNow().inWholeMilliseconds
                if (finalRenderMs > LOAD_PHASE_WARN_THRESHOLD_MS) {
                    onConsoleMessage(
                        "warn",
                        "[LoadPhase] $url phase=finalRender duration=${finalRenderMs}ms ensureLayout=${ensureLayoutMs}ms renderTiles=${renderTilesMs}ms",
                        url,
                        0
                    )
                }
                val totalMs = totalLoadStart.elapsedNow().inWholeMilliseconds
                if (totalMs > LOAD_TOTAL_WARN_THRESHOLD_MS) {
                    onConsoleMessage(
                        "warn",
                        "[LoadPhase] $url total=${totalMs}ms parse=${parseMs}ms initLayout=${initLayoutMs}ms scripts=${scriptsMs}ms dcl=${dclMs}ms asyncScripts=${asyncScriptsMs}ms iframes=${iframesMs}ms onload=${onloadMs}ms timers=${timersMs}ms finalRender=${finalRenderMs}ms",
                        url,
                        0
                    )
                }
            }
        } finally {
            cancelEarlyWatchdog()
            cancelWatchdog()
            initialPageLoadActive = false
            engine.resourceLoader.endSubresourceSession()
        }
        refreshFaviconIfChanged(forceNotify = false)
        if (emitFinished) {
            onPageFinished(parsedDoc.url, bom.canGoBack(), bom.canGoForward())
        }
        if (abortedOrStopped || stopRequested.load()) {
            return emptyList()
        }
        return dirty
    }

    private fun historyEmptyAfterResetCheck(url: String): Boolean {
        return !lastWasHtml && url != "about:blank"
    }

    private fun collectDocumentScripts(doc: WebDomDocument): List<WebDomElement> {
        val out = ArrayList<WebDomElement>()
        fun visit(el: WebDomElement) {
            val tag = el.lowerTagName
            if (tag == "template" || (enableJavaScript && tag == "noscript")) {
                return
            }
            if (tag == "script") {
                out.add(el)
            } else {
                for (c in el.children) visit(c)
            }
        }
        doc.documentElement?.let { visit(it) }
        return out
    }

    private fun scheduleDeferredScriptsIncrementally(
        pending: List<WebDomElement>,
        executedScripts: MutableSet<WebDomElement>,
        expectedDoc: WebDomDocument
    ) {
        if (pending.isEmpty()) return
        val queue = ArrayDeque(pending)
        fun scheduleNext() {
            if (queue.isEmpty() || stopRequested.load() || engine.document !== expectedDoc) return
            scheduler.setTimeout(0.0) {
                if (!enableJavaScript || stopRequested.load() || engine.document !== expectedDoc) return@setTimeout
                while (queue.isNotEmpty() && !stopRequested.load() && engine.document === expectedDoc) {
                    val nextScript = queue.removeFirst()
                    if (!executedScripts.contains(nextScript)) {
                        val scriptStart = TimeSource.Monotonic.markNow()
                        val postBudgetMs = effectivePostLoadDynamicScriptBudgetMs
                        executeScriptElement(
                            nextScript,
                            executedScripts,
                            deadlineCheck = {
                                stopRequested.load() ||
                                    scriptStart.elapsedNow().inWholeMilliseconds >= postBudgetMs
                            },
                            remainingBudgetMsProvider = {
                                (postBudgetMs - scriptStart.elapsedNow().inWholeMilliseconds).coerceAtLeast(1L)
                            }
                        )
                        break
                    }
                }
                if (queue.isNotEmpty() && !stopRequested.load() && engine.document === expectedDoc) {
                    scheduleNext()
                }
            }
        }
        scheduleNext()
    }

    private fun executeScriptElement(
        scriptEl: WebDomElement,
        executedScripts: MutableSet<WebDomElement>? = null,
        deadlineCheck: (() -> Boolean)? = null,
        remainingBudgetMsProvider: (() -> Long)? = null
    ): Boolean {
        if (deadlineCheck?.invoke() == true) {
            return false
        }
        if (executedScripts != null && !executedScripts.add(scriptEl)) {
            return true
        }
        val baseUrl = engine.resolveDocumentBaseUrl()
        if (esModuleLoader.isImportMapScript(scriptEl)) {
            val mapJson = scriptEl.textContent
            if (mapJson.isNotBlank()) {
                try {
                    esModuleLoader.registerImportMap(mapJson, baseUrl)
                } catch (t: Throwable) {
                    if (isBudgetExceededThrowable(t)) {
                        onConsoleMessage("warn", "Aborted importmap script after page script budget", engine.document.url, 0)
                        return false
                    }
                    val formatted = formatJsThrowable(t)
                    onConsoleMessage("error", "Invalid importmap script: $formatted", engine.document.url, 0)
                    esModuleLoader.dispatchWindowError(formatted, engine.document.url, 0, 0, (t as? JSError.Thrown)?.what ?: Undefined)
                    emitJsError(formatted)
                }
            }
            return true
        }
        if (esModuleLoader.isModuleScript(scriptEl)) {
            val moduleSrc = scriptEl.getAttribute("src")?.trim()
            val moduleNonce = scriptEl.getAttribute("nonce")?.takeIf { it.isNotBlank() }
            if (!moduleSrc.isNullOrEmpty()) {
                val resolvedSrc = engine.resourceLoader.resolveUrl(moduleSrc, baseUrl)
                if (!cspSecurityEngine.allowsScript(resolvedSrc, inlineText = null, nonce = moduleNonce)) {
                    onConsoleMessage("warn", "Blocked module script '$resolvedSrc' by Content-Security-Policy", engine.document.url, 0)
                    scheduler.queueMicrotask { events.dispatchSimpleEvent(scriptEl, "error", bubbles = false, cancelable = false) }
                    return true
                }
            } else if (!cspSecurityEngine.allowsScript(null, inlineText = scriptEl.textContent, nonce = moduleNonce)) {
                onConsoleMessage("warn", "Blocked inline module script by Content-Security-Policy", engine.document.url, 0)
                return true
            }
            val prevCurrentScript = engine.document.currentScript
            engine.document.currentScript = scriptEl
            val sourceUrl = moduleSrc?.let { engine.resourceLoader.resolveUrl(it, baseUrl) } ?: engine.document.url
            var hasPendingAsyncEvaluation = false
            try {
                withExecutionDeadline(deadlineCheck) {
                    esModuleLoader.executeModuleElement(scriptEl, baseUrl, deadlineCheck)
                    val evalPromise = esModuleLoader.consumeLastExecutedModulePromise()
                    if (evalPromise != null) {
                        hasPendingAsyncEvaluation = true
                        evalPromise.then(
                            object : AbstractFunction(global) {
                                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                                    if (!moduleSrc.isNullOrEmpty() && !stopRequested.load()) {
                                        events.dispatchSimpleEvent(scriptEl, "load", bubbles = false, cancelable = false)
                                    }
                                    return Undefined
                                }
                            },
                            object : AbstractFunction(global) {
                                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                                    val reason = params.getOrNull(0) ?: Undefined
                                    val formatted = if (reason !== Undefined && reason !== Null) {
                                        formatJsThrowable(JSError.Thrown(reason))
                                    } else {
                                        "Top-level await rejection"
                                    }
                                    onConsoleMessage("error", "Module script error ($sourceUrl): $formatted", sourceUrl, 0)
                                    esModuleLoader.dispatchWindowError(formatted, sourceUrl, 0, 0, reason)
                                    emitJsError(formatted)
                                    if (!moduleSrc.isNullOrEmpty() && !stopRequested.load()) {
                                        events.dispatchSimpleEvent(scriptEl, "error", bubbles = false, cancelable = false)
                                    }
                                    return Undefined
                                }
                            }
                        )
                    }
                    if (!stopRequested.load()) {
                        scheduler.drainMicrotasks()
                    }
                }
            } catch (e: NjsEsModuleLoader.ModuleLoadBudgetExpiredException) {
                executedScripts?.remove(scriptEl)
                onConsoleMessage("warn", "Deferred module script '${e.moduleUrl}' after page script budget", e.moduleUrl, 0)
                return false
            } catch (t: Throwable) {
                if (isBudgetExceededThrowable(t)) {
                    onConsoleMessage("warn", "Aborted module script '$sourceUrl' after page script budget", sourceUrl, 0)
                    return false
                }
                val formatted = formatJsThrowable(t)
                onConsoleMessage("error", "Module script error ($sourceUrl): $formatted", sourceUrl, 0)
                esModuleLoader.dispatchWindowError(formatted, sourceUrl, 0, 0, (t as? JSError.Thrown)?.what ?: Undefined)
                emitJsError(formatted)
                if (!moduleSrc.isNullOrEmpty()) {
                    scheduler.queueMicrotask { events.dispatchSimpleEvent(scriptEl, "error", bubbles = false, cancelable = false) }
                }
                return true
            } finally {
                engine.document.currentScript = prevCurrentScript
            }
            if (!hasPendingAsyncEvaluation && !moduleSrc.isNullOrEmpty() && !stopRequested.load()) {
                scheduler.queueMicrotask { events.dispatchSimpleEvent(scriptEl, "load", bubbles = false, cancelable = false) }
            }
            return true
        }
        if (esModuleLoader.shouldSkipClassicScriptForNoModule(scriptEl)) {
            return true
        }
        val typeAttr = scriptEl.getAttribute("type")?.trim()?.lowercase().orEmpty()
        if (typeAttr.isNotEmpty() &&
            typeAttr != "text/javascript" &&
            typeAttr != "application/javascript" &&
            typeAttr != "application/ecmascript" &&
            typeAttr != "text/ecmascript"
        ) {
            return true
        }
        val srcAttr = scriptEl.getAttribute("src")?.trim()
        val nonceAttr = scriptEl.getAttribute("nonce")?.takeIf { it.isNotBlank() }
        val integrityAttr = scriptEl.getAttribute("integrity")?.takeIf { it.isNotBlank() }
        val rawCode: String
        val sourceId: String
        var fetchMs = 0L
        if (!srcAttr.isNullOrEmpty()) {
            val resolvedSrc = engine.resourceLoader.resolveUrl(srcAttr, baseUrl)
            if (!cspSecurityEngine.allowsScript(resolvedSrc, inlineText = null, nonce = nonceAttr)) {
                onConsoleMessage("warn", "Blocked script '$resolvedSrc' by Content-Security-Policy", engine.document.url, 0)
                scheduler.queueMicrotask { events.dispatchSimpleEvent(scriptEl, "error", bubbles = false, cancelable = false) }
                return true
            }
            val subTimeoutMs = remainingBudgetMsProvider?.invoke()
                ?.coerceIn(1L, WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS)
                ?: WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS
            if (subTimeoutMs > 5_000L) {
                onConsoleMessage(
                    "warn",
                    "[ScriptTrace] start-fetch src=$resolvedSrc subTimeout=${subTimeoutMs}ms remBudget=${remainingBudgetMsProvider?.invoke() ?: -1L}ms",
                    resolvedSrc,
                    0
                )
            }
            val fetchStart = TimeSource.Monotonic.markNow()
            val res = try {
                engine.resourceLoader.loadSubresourceSync(srcAttr, baseUrl, timeoutMs = subTimeoutMs)
            } catch (t: Throwable) {
                onConsoleMessage("error", "Failed loading script '$srcAttr': ${t.message}", engine.document.url, 0)
                scheduler.queueMicrotask { events.dispatchSimpleEvent(scriptEl, "error", bubbles = false, cancelable = false) }
                return true
            } finally {
                fetchMs = fetchStart.elapsedNow().inWholeMilliseconds
            }
            if (!res.ok) {
                if (fetchMs > 1_000L) {
                    onConsoleMessage(
                        "warn",
                        "[ScriptTrace] after-fetch src=$resolvedSrc status=${res.status} bytes=${res.bytes.size} fetch=${fetchMs}ms remBudget=${remainingBudgetMsProvider?.invoke() ?: -1L}ms",
                        resolvedSrc,
                        0
                    )
                }
                onConsoleMessage("warn", "Script '$srcAttr' returned status ${res.status} (${res.statusText})", engine.document.url, 0)
                scheduler.queueMicrotask { events.dispatchSimpleEvent(scriptEl, "error", bubbles = false, cancelable = false) }
                return true
            }
            if (integrityAttr != null && !cspSecurityEngine.verifyIntegrity(integrityAttr, res.bytes)) {
                onConsoleMessage("error", "Blocked script '$resolvedSrc': failed Subresource Integrity check ('$integrityAttr')", engine.document.url, 0)
                scheduler.queueMicrotask { events.dispatchSimpleEvent(scriptEl, "error", bubbles = false, cancelable = false) }
                return true
            }
            rawCode = res.decodeUtf8Text()
            sourceId = res.url
            if (rawCode.length >= 250_000 || fetchMs > 1_000L) {
                onConsoleMessage(
                    "warn",
                    "[ScriptTrace] after-fetch src=$sourceId status=${res.status} chars=${rawCode.length} fetch=${fetchMs}ms remBudget=${remainingBudgetMsProvider?.invoke() ?: -1L}ms",
                    sourceId,
                    0
                )
            }
        } else {
            rawCode = scriptEl.textContent
            sourceId = engine.document.url
            if (!cspSecurityEngine.allowsScript(null, inlineText = rawCode, nonce = nonceAttr)) {
                onConsoleMessage("warn", "Blocked inline script by Content-Security-Policy", engine.document.url, 0)
                return true
            }
        }

        if (rawCode.isBlank() || stopRequested.load()) {
            if (srcAttr.isNullOrEmpty() && rawCode.isBlank()) {
                executedScripts?.remove(scriptEl)
            }
            return true
        }
        if (deadlineCheck?.invoke() == true) {
            executedScripts?.remove(scriptEl)
            return false
        }
        val traceLargeScript = rawCode.length >= 250_000
        fun traceStage(stage: String) {
            if (traceLargeScript) {
                onConsoleMessage(
                    "warn",
                    "[ScriptTrace] $stage src=$sourceId chars=${rawCode.length} remBudget=${remainingBudgetMsProvider?.invoke() ?: -1L}ms",
                    sourceId,
                    0
                )
            }
        }
        val prevCurrentScript = engine.document.currentScript
        engine.document.currentScript = scriptEl
        var ppMs = 0L
        var compMs = 0L
        var execMs = 0L
        try {
            val cacheKey = "v${NjsEs6Preprocessor.PREPROCESSOR_VERSION}:${NjsSha256Hasher.sha256Hex(rawCode)}"
            val preprocessedHit = preprocessedScriptCache.containsKey(cacheKey)
            val prevCompileDeadline = Global.activeCompileDeadlineCheck
            Global.activeCompileDeadlineCheck = deadlineCheck
            try {
                val remBudgetAtStart = remainingBudgetMsProvider?.invoke()
                if (rawCode.length >= 200 && (remBudgetAtStart ?: Long.MAX_VALUE) < 40_000L) {
                    onConsoleMessage(
                        "warn",
                        "[ScriptTrace] start-script src=$sourceId inline=${srcAttr.isNullOrEmpty()} chars=${rawCode.length} remBudget=${remBudgetAtStart ?: -1L}ms",
                        sourceId,
                        0
                    )
                }
                traceStage("start-pp")
                val ppStart = TimeSource.Monotonic.markNow()
                val preprocessed = try {
                    preprocessScript(rawCode, deadlineCheck)
                } finally {
                    ppMs = ppStart.elapsedNow().inWholeMilliseconds
                }
                devToolsAgent.onScriptExecuted(sourceId, rawCode, isInline = srcAttr.isNullOrEmpty(), cacheHit = preprocessedHit)
                if (stopRequested.load()) return true
                if (deadlineCheck?.invoke() == true) {
                    executedScripts?.remove(scriptEl)
                    return false
                }
                traceStage("start-compile")
                val compStart = TimeSource.Monotonic.markNow()
                val compiled = try {
                    NjsCompileSync.withLock {
                        global.compiler?.compile(preprocessed, sourceId, false)
                    }
                } finally {
                    compMs = compStart.elapsedNow().inWholeMilliseconds
                }
                if (stopRequested.load()) return true
                if (deadlineCheck?.invoke() == true) {
                    executedScripts?.remove(scriptEl)
                    return false
                }
                traceStage("start-exec")
                val execStart = TimeSource.Monotonic.markNow()
                try {
                    withExecutionDeadline(deadlineCheck) {
                        compiled?.exec(global, pageScriptScope)
                        if (!stopRequested.load()) {
                            scheduler.drainMicrotasks()
                        }
                    }
                } finally {
                    execMs = execStart.elapsedNow().inWholeMilliseconds
                }
            } finally {
                Global.activeCompileDeadlineCheck = prevCompileDeadline
            }
        } catch (t: Throwable) {
            if (isBudgetExceededThrowable(t)) {
                executedScripts?.remove(scriptEl)
                onConsoleMessage("warn", "Aborted script '$sourceId' after page script budget", sourceId, 0)
                return false
            }
            val formatted = formatJsThrowable(t)
            esModuleLoader.dispatchWindowError(formatted, sourceId, 0, 0, (t as? JSError.Thrown)?.what ?: Undefined)
            emitJsError(formatted)
        } finally {
            if (ppMs > SCRIPT_PERF_WARN_THRESHOLD_MS ||
                compMs > SCRIPT_PERF_WARN_THRESHOLD_MS ||
                execMs > SCRIPT_PERF_WARN_THRESHOLD_MS ||
                fetchMs > SCRIPT_PERF_WARN_THRESHOLD_MS
            ) {
                onConsoleMessage(
                    "warn",
                    "[ScriptPerf] $sourceId rawLen=${rawCode.length} fetch=${fetchMs}ms preprocess=${ppMs}ms compile=${compMs}ms exec=${execMs}ms",
                    sourceId,
                    0
                )
            }
            engine.document.currentScript = prevCurrentScript
        }
        if (!srcAttr.isNullOrEmpty() && !stopRequested.load()) {
            traceStage("start-load")
            val prevLoadCompileDeadline = Global.activeCompileDeadlineCheck
            Global.activeCompileDeadlineCheck = deadlineCheck
            try {
                withExecutionDeadline(deadlineCheck) {
                    events.dispatchSimpleEvent(scriptEl, "load", bubbles = false, cancelable = false)
                }
            } catch (t: Throwable) {
                if (isBudgetExceededThrowable(t)) {
                    onConsoleMessage("warn", "Aborted script load event '$sourceId' after page script budget", sourceId, 0)
                    return false
                }
                onJavaScriptError(formatJsThrowable(t))
            } finally {
                Global.activeCompileDeadlineCheck = prevLoadCompileDeadline
            }
        }
        return true
    }

    private fun pumpAndRenderDirtyTiles(deltaMs: Float): List<AlienDirtyTile> {
        pumpCycle(deltaMs, pumpIterations = 3)
        refreshFaviconIfChanged(forceNotify = false)
        return renderDirtyTiles()
    }

    private fun refreshFaviconIfChanged(forceNotify: Boolean = false) {
        val next = engine.extractFaviconUrl(engine.document.url)
        faviconCheckNeeded = false
        if (forceNotify || next != currentFaviconUrl) {
            currentFaviconUrl = next
            onFaviconChanged?.invoke(next)
        }
    }

    private fun syncLayoutAndEvaluateObservers() {
        val syncStart = TimeSource.Monotonic.markNow()
        engine.ensureLayoutSynced()
        val syncMs = syncStart.elapsedNow().inWholeMilliseconds
        if (syncMs >= 500L && slowTaskDiagCount < 35) {
            slowTaskDiagCount++
            onConsoleMessage(
                "warn",
                "[TimerDiag] slow-pump-step step=ensureLayoutSynced duration=${syncMs}ms initialLoad=$initialPageLoadActive",
                lastLoadedUrl ?: engine.document.url,
                0
            )
        }
        val obsStart = TimeSource.Monotonic.markNow()
        bom.evaluateObservers()
        val obsMs = obsStart.elapsedNow().inWholeMilliseconds
        if (obsMs >= 500L && slowTaskDiagCount < 35) {
            slowTaskDiagCount++
            onConsoleMessage(
                "warn",
                "[TimerDiag] slow-pump-step step=evaluateObservers duration=${obsMs}ms initialLoad=$initialPageLoadActive",
                lastLoadedUrl ?: engine.document.url,
                0
            )
        }
    }

    private fun runPumpIteration(
        iterationIndex: Int,
        maxTimersPerIteration: Int,
        cycleStart: TimeSource.Monotonic.ValueTimeMark?,
        budgetMs: Long,
        softYield: () -> Boolean,
        hardYield: () -> Boolean = { stopRequested.load() },
        onWorkRan: () -> Unit,
        onTaskStart: () -> Unit = {}
    ): Boolean {
        if (softYield()) return true
        scheduler.drainMicrotasks(onTaskStart)
        sseAndBeaconBridge.pump()
        webWorkersBridge.pump()
        val fetchPumpStart = TimeSource.Monotonic.markNow()
        val settledFetches = networkAndBridge.pumpAsyncFetches(onTaskStart)
        val fetchPumpMs = fetchPumpStart.elapsedNow().inWholeMilliseconds
        if (fetchPumpMs >= 500L && slowTaskDiagCount < 35) {
            slowTaskDiagCount++
            onConsoleMessage(
                "warn",
                "[TimerDiag] slow-pump-step step=pumpAsyncFetches duration=${fetchPumpMs}ms initialLoad=$initialPageLoadActive",
                lastLoadedUrl ?: engine.document.url,
                0
            )
        }
        for (plugin in WebViewFeaturePluginRegistry.all()) {
            plugin.pumpAsyncWork(this)
        }
        resourceHintsAndPerfBridge.flushObserverDeliveries()
        val remainingBudgetMs = if (cycleStart == null) {
            Long.MAX_VALUE
        } else {
            (budgetMs - cycleStart.elapsedNow().inWholeMilliseconds).coerceAtLeast(1L)
        }
        var ranWork = settledFetches
        val allowTimerFlush = !softYield() || (iterationIndex == 0 && !hardYield())
        if (allowTimerFlush) {
            val effectiveBudgetMs = if (iterationIndex == 0 && cycleStart != null) {
                maxOf(remainingBudgetMs, 250L)
            } else {
                remainingBudgetMs
            }
            val effectiveYield: () -> Boolean = if (iterationIndex == 0 && softYield()) hardYield else softYield
            val postRafYield: () -> Boolean = hardYield
            ranWork += scheduler.flushReadyTimersAndPump(
                maxTimers = maxTimersPerIteration,
                budgetMs = effectiveBudgetMs,
                shouldYield = effectiveYield,
                postRafShouldYield = postRafYield,
                onTaskStart = onTaskStart,
                ensureRafRunsBeforeFrame = (iterationIndex == 0)
            )
        }
        if (ranWork > 0) {
            onWorkRan()
        }
        if (!softYield()) {
            networkAndBridge.loadOutstandingIframes(
                deferHiddenIframes = initialPageLoadActive,
                shouldStop = softYield
            )
        }
        return iterationIndex > 0 && ranWork == 0 && !scheduler.hasPendingAnimationFrames() && !scheduler.hasImminentTimers(0.0)
    }

    private fun pumpCycle(
        deltaMs: Float,
        pumpIterations: Int,
        maxTimersPerIteration: Int = 64,
        budgetMs: Long = Long.MAX_VALUE,
        shouldYield: () -> Boolean = { false },
        hardAbortOnBudget: Boolean = true,
        hardBudgetMsOverride: Long? = null
    ) {
        val cycleStart = if (budgetMs < Long.MAX_VALUE) TimeSource.Monotonic.markNow() else null
        if (deltaMs > 0f) {
            engine.stepAlienAnimationsAndLayout(deltaMs, syncLayout = false)
            cssomAndGeometry.stepTransitionsAndKeyframes(deltaMs)
            webAnimations.stepAnimationsByDelta(deltaMs)
        }
        val hardYield: () -> Boolean = {
            shouldYield() || stopRequested.load()
        }
        val softYield: () -> Boolean = {
            hardYield() ||
                (cycleStart != null && cycleStart.elapsedNow().inWholeMilliseconds >= budgetMs)
        }
        val hardBudgetMs: Long = hardBudgetMsOverride ?: if (hardAbortOnBudget) budgetMs else maxOf(budgetMs * 2L, 6_000L)
        val cycleDeadline: (() -> Boolean)? = if (cycleStart != null) {
            {
                stopRequested.load() ||
                    (hardAbortOnBudget && shouldYield()) ||
                    cycleStart.elapsedNow().inWholeMilliseconds >= hardBudgetMs
            }
        } else {
            null
        }
        try {
            var anyWorkRan = false
            if (!hardAbortOnBudget && cycleStart != null) {
                for (i in 0 until pumpIterations) {
                    if (softYield()) break
                    var iterTaskMark = TimeSource.Monotonic.markNow()
                    val resetIterTask: () -> Unit = { iterTaskMark = TimeSource.Monotonic.markNow() }
                    val iterDeadline: () -> Boolean = {
                        stopRequested.load() || iterTaskMark.elapsedNow().inWholeMilliseconds >= hardBudgetMs
                    }
                    val shouldBreak = withExecutionDeadline(iterDeadline) {
                        runPumpIteration(
                            iterationIndex = i,
                            maxTimersPerIteration = maxTimersPerIteration,
                            cycleStart = cycleStart,
                            budgetMs = budgetMs,
                            softYield = softYield,
                            hardYield = hardYield,
                            onWorkRan = { anyWorkRan = true },
                            onTaskStart = resetIterTask
                        )
                    }
                    if (shouldBreak) break
                }
                var cleanupTaskMark = TimeSource.Monotonic.markNow()
                val resetCleanupTask: () -> Unit = { cleanupTaskMark = TimeSource.Monotonic.markNow() }
                val cleanupDeadline: () -> Boolean = {
                    stopRequested.load() || cleanupTaskMark.elapsedNow().inWholeMilliseconds >= hardBudgetMs
                }
                withExecutionDeadline(cleanupDeadline) {
                    if (!hardYield() && bom.hasLayoutObservers()) {
                        syncLayoutAndEvaluateObservers()
                        scheduler.drainMicrotasks(resetCleanupTask)
                        networkAndBridge.pumpAsyncFetches(resetCleanupTask)
                    } else {
                        scheduler.drainMicrotasks(resetCleanupTask)
                    }
                }
            } else {
                withExecutionDeadline(cycleDeadline) {
                    for (i in 0 until pumpIterations) {
                        if (runPumpIteration(
                                iterationIndex = i,
                                maxTimersPerIteration = maxTimersPerIteration,
                                cycleStart = cycleStart,
                                budgetMs = budgetMs,
                                softYield = softYield,
                                hardYield = hardYield,
                                onWorkRan = { anyWorkRan = true }
                            )
                        ) {
                            break
                        }
                    }
                    if (!softYield() && bom.hasLayoutObservers()) {
                        syncLayoutAndEvaluateObservers()
                    }
                    scheduler.drainMicrotasks()
                }
            }
        } catch (t: Throwable) {
            if (!isBudgetExceededThrowable(t)) throw t
            // Periodic/pump cycle hit budget limit; yield gracefully to host tick loop
            if (!initialPageLoadActive) {
                onConsoleMessage(
                    "warn",
                    "[TimerDiag] periodic pump hit hard budget (${hardBudgetMs}ms)",
                    lastLoadedUrl ?: engine.document.url,
                    0
                )
            }
        }
        if (faviconCheckNeeded) {
            refreshFaviconIfChanged(forceNotify = false)
        }
    }

    private fun moveFocus(next: WebDomElement?) {
        val prev = engine.document.activeElement
        if (prev === next) return
        if (prev != null) {
            prev.isFocusedState = false
            events.dispatchFocus(prev, "blur", relatedTarget = next)
            if (prev.lowerTagName == "input" || prev.lowerTagName == "textarea" || prev.lowerTagName == "select") {
                events.dispatchSimpleEvent(prev, "change", bubbles = true, cancelable = false)
            }
        }
        engine.document.activeElement = next
        if (next != null) {
            next.isFocusedState = true
            events.dispatchFocus(next, "focus", relatedTarget = prev)
        }
    }

    private fun applyDefaultKeyEditToElement(el: WebDomElement, key: String, text: String) {
        val tag = el.lowerTagName
        if (tag != "input" && tag != "textarea") return
        if (el.hasAttribute("disabled") || el.hasAttribute("readonly")) return
        if (tag == "input") {
            val t = (el.getAttribute("type") ?: "text").trim().lowercase()
            if (t == "checkbox" || t == "radio" || t == "button" || t == "submit" || t == "reset") return
        }
        val cur = WebFormInputValidator.getValue(el)
        val updated = when (key) {
            "Backspace" -> if (cur.isNotEmpty()) cur.dropLast(1) else cur
            "Enter" -> if (tag == "textarea") "$cur\n" else cur
            else -> {
                val chText = if (text.isNotEmpty()) text else if (key.length == 1) key else ""
                if (chText.isNotEmpty()) cur + chText else cur
            }
        }
        if (updated != cur) {
            WebFormInputValidator.setValue(el, updated)
            el.value = updated
            events.dispatchInput(el, updated)
        }
    }

    private fun serializeJsEvalResult(value: BaseObject): Pair<Boolean, String?> {
        return when {
            value === Undefined -> false to null
            value === Null -> true to "null"
            value is JSString.Instance -> true to value.string
            value is JSBoolean.Instance -> true to value.value.toString()
            value is JSNumber.Instance -> {
                val d = value.value
                val str = when {
                    d.isNaN() -> "NaN"
                    d.isInfinite() -> if (d > 0) "Infinity" else "-Infinity"
                    d == floor(d) && d in -9007199254740991.0..9007199254740991.0 -> d.toLong().toString()
                    else -> d.toString()
                }
                true to str
            }
            value is GenericObject -> {
                val jsonObj = global.get("JSON", Scopable.OR_NULL)
                val stringify = jsonObj?.get("stringify", Scopable.OR_NULL) as? BaseFunction
                val serialized = try {
                    stringify?.call(jsonObj, value)?.takeIf { it !== Undefined }?.toString()
                } catch (t: Throwable) {
                    onConsoleMessage("warn", "JSON serialization fallback (${t.message ?: t::class.simpleName})", engine.document.url, 0)
                    null
                }
                true to (serialized ?: value.toString())
            }
            else -> true to value.toString()
        }
    }

    private fun formatJsThrowable(t: Throwable): String {
        val base = when (t) {
            is JSError.Thrown -> {
                val obj = t.what
                val msg = obj.get("message", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                val name = obj.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (!name.isNullOrEmpty() && !msg.isNullOrEmpty()) "$name: $msg" else obj.toString()
            }
            is JSError.JavaException -> t.message ?: "JavaScriptError"
            else -> t.message ?: t::class.simpleName ?: "JavaScriptError"
        }
        val stack = (t as? JSError.ConvertedException)?.jsStackTrace?.trim().orEmpty()
        if (stack.isEmpty()) return base
        val topFrames = stack.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(5)
            .joinToString(" <- ")
        return if (topFrames.isNotEmpty()) "$base [$topFrames]" else base
    }
}

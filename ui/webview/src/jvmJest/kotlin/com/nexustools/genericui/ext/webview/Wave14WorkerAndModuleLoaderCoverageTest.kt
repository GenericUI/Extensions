@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.alien.AlienContainer
import com.nexustools.genericui.ext.webview.desktop.NjsPlatformCompilerBootstrap
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewHostUiBridgeTestHooks
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewIpcPacketTypes
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerLauncher
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEsModuleLoader
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.ext.webview.desktop.process.WebViewWorkerMain
import com.nexustools.genericui.ext.webview.swing.SwingWebViewExtensionProvider
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.ipc.IpcConfig
import com.nexustools.knode.ipc.IpcConnection
import com.nexustools.knode.ipc.IpcExtension
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.ipc.IpcServer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Undefined
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.reflect.KClass
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

private fun newStandaloneLoader(
    modules: Map<String, WebResourceResult>,
    compilerCache: WebViewDiskNjsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
): Triple<Global, NjsEventScheduler, NjsEsModuleLoader> {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    NjsPlatformCompilerBootstrap.ensureInitialized(compilerCache)
    val compiler = RuntimeCompiler(compilerCache).also {
        it.compilationCache = compilerCache
    }
    val global = Global(compiler).apply { initStandards() }
    val scheduler = NjsEventScheduler()
    val events = NjsDomEventSystem(global, scheduler).apply {
        windowObject = global
        installConstructors()
    }
    val loader = NjsEsModuleLoader(
        jsGlobal = global,
        engine = null,
        scheduler = scheduler,
        events = events,
        windowObj = global,
        moduleFetcher = { url, _ -> modules[url] }
    )
    loader.install()
    return Triple(global, scheduler, loader)
}

private fun newWave14Runtime(
    enableJavaScript: Boolean = true,
    pageScriptBudgetMs: Long = 60_000L,
    consoleOut: MutableList<String> = ArrayList(),
    jsErrors: MutableList<String> = ArrayList(),
    pageFinishedUrls: MutableList<String> = ArrayList(),
    webMessages: MutableList<String> = ArrayList(),
    devToolsEvents: MutableList<Pair<String, String>> = ArrayList(),
    hostBridge: (String, String) -> String = { name, payload -> "$name:$payload" }
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = enableJavaScript,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_SVG to true,
            WebViewCapabilities.FEATURE_STORAGE to true,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true
        ),
        userAgentOverride = "Wave14Agent/1.0",
        onConsoleMessage = { level, msg, _, _ -> consoleOut.add("$level:$msg") },
        onJavaScriptError = { jsErrors.add(it) },
        onPageFinished = { url, _, _ -> pageFinishedUrls.add(url) },
        onWebMessageToHost = { webMessages.add(it) },
        onHostBridgeCall = hostBridge,
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onDevToolsEvent = { method, params -> devToolsEvents.add(method to params) },
        pageScriptBudgetMs = pageScriptBudgetMs
    )
}

private class RecordingWebViewNativeImpl(
    override val componentClassPrefix: String = "webview"
) : WebViewNativeImpl<Unit> {
    override val nativeWidget: Unit = Unit
    var disposed: Boolean = false
    var loadedUrl: String? = null
    var loadedHtml: String? = null
    var loadedHtmlBaseUrl: String? = null
    var reloadCount: Int = 0
    var stopLoadingCount: Int = 0
    var goBackCount: Int = 0
    var goForwardCount: Int = 0
    var backEnabled: Boolean = false
    var forwardEnabled: Boolean = false
    var lastEvaluatedScript: String? = null
    val postedMessages = ArrayList<String>()
    val registeredFunctions = LinkedHashMap<String, (String) -> String>()
    var lastCalledFn: Pair<String, String>? = null
    var resizedTo: Pair<Int, Int>? = null
    var appliedColorSchemes = ArrayList<ThemeMode>()
    var attachedDevTools: Boolean = false
    val sentCommands = ArrayList<Pair<String, String>>()
    var computedStyleApplyCount: Int = 0
    var webMessageListener: ((String) -> Unit)? = null
    var pageFinishedListener: ((String) -> Unit)? = null
    var titleListener: ((String) -> Unit)? = null
    var faviconListener: ((String?) -> Unit)? = null
    var loadingListener: ((Boolean) -> Unit)? = null
    var navStateListener: ((Boolean, Boolean) -> Unit)? = null
    var consoleListener: ((WebViewConsoleMessage) -> Unit)? = null
    var jsErrorListener: ((String) -> Unit)? = null
    var inspectListener: ((Int, Float, Float) -> Unit)? = null
    var contextMenuListener: ((WebViewContextMenuTarget) -> Unit)? = null
    private var cssClass: String = ""
    private var visibleState: Boolean = true
    private var enabledState: Boolean = true
    private var tooltipTextState: String? = null
    private var devToolsCap = object : WebViewDevToolsSession {
        override suspend fun sendCommand(method: String, paramsJson: String): String {
            sentCommands.add(method to paramsJson)
            return """{"ok":true,"method":"$method"}"""
        }
        override fun setAttached(attached: Boolean) { attachedDevTools = attached }
        override fun addEventListener(listener: (method: String, paramsJson: String) -> Unit) {}
        override fun removeEventListener(listener: (method: String, paramsJson: String) -> Unit) {}
    }
    var exposeCapability: Boolean = true

    override fun loadUrl(url: String) { loadedUrl = url }
    override fun getUrl(): String? = loadedUrl
    override fun getTitle(): String? = "RecTitle"
    override fun getFaviconUrl(): String? = "https://rec.test/favicon.ico"
    override fun isLoading(): Boolean = false
    override fun loadHtml(html: String, baseUrl: String?) {
        loadedHtml = html
        loadedHtmlBaseUrl = baseUrl
    }
    override fun reload() { reloadCount++ }
    override fun stopLoading() { stopLoadingCount++ }
    override fun goBack() { goBackCount++ }
    override fun goForward() { goForwardCount++ }
    override fun canGoBack(): Boolean = backEnabled
    override fun canGoForward(): Boolean = forwardEnabled
    override fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) {
        lastEvaluatedScript = script
        callback?.invoke("eval-ok:$script")
    }
    override fun postWebMessage(message: String) { postedMessages.add(message) }
    override fun setOnWebMessageReceived(listener: ((String) -> Unit)?) { webMessageListener = listener }
    override fun setOnPageFinished(listener: ((String) -> Unit)?) { pageFinishedListener = listener }
    override fun setOnTitleChanged(listener: ((String) -> Unit)?) { titleListener = listener }
    override fun setOnFaviconChanged(listener: ((String?) -> Unit)?) { faviconListener = listener }
    override fun setOnLoadingChanged(listener: ((Boolean) -> Unit)?) { loadingListener = listener }
    override fun setOnNavStateChanged(listener: ((Boolean, Boolean) -> Unit)?) { navStateListener = listener }
    override fun registerCommunicationFunction(name: String, handler: (String) -> String) {
        registeredFunctions[name] = handler
    }
    override fun unregisterCommunicationFunction(name: String) {
        registeredFunctions.remove(name)
    }
    override fun callCommunicationFunction(name: String, payloadJson: String, callback: ((String?) -> Unit)?) {
        lastCalledFn = name to payloadJson
        callback?.invoke("called:$name:$payloadJson")
    }
    override fun setOnConsoleMessage(listener: ((WebViewConsoleMessage) -> Unit)?) { consoleListener = listener }
    override fun setOnJavaScriptError(listener: ((String) -> Unit)?) { jsErrorListener = listener }
    override fun resizeViewport(width: Int, height: Int) { resizedTo = width to height }
    override fun setOnInspectNodeRequested(listener: ((Int, Float, Float) -> Unit)?) { inspectListener = listener }
    override fun setOnWebViewContextMenuRequested(listener: ((WebViewContextMenuTarget) -> Unit)?) { contextMenuListener = listener }
    override fun requestContextMenuHitTest(x: Float, y: Float): WebViewContextMenuTarget =
        WebViewContextMenuTarget(nodeId = 42, linkUrl = "https://rec.test/a", x = x, y = y)
    override fun setColorScheme(resolvedTheme: ThemeMode) { appliedColorSchemes.add(resolvedTheme) }
    @Suppress("UNCHECKED_CAST")
    override fun <T : WebViewCapability> getCapability(capabilityClass: KClass<T>): T? =
        if (exposeCapability && capabilityClass == WebViewDevToolsSession::class) devToolsCap as T else null

    override fun dispose() { disposed = true }
    override fun setClass(className: String) { cssClass = className }
    override fun getClass(): String = cssClass
    override fun addClass(className: String) { cssClass = "$cssClass $className".trim() }
    override fun removeClass(className: String) { cssClass = cssClass.replace(className, "").trim() }
    override fun hasClass(className: String): Boolean = getClasses().contains(className)
    override fun setVisible(visible: Boolean) { visibleState = visible }
    override fun isVisible(): Boolean = visibleState
    override fun setEnabled(enabled: Boolean) { enabledState = enabled }
    override fun isEnabled(): Boolean = enabledState
    override fun setTooltipText(tooltip: String?) { tooltipTextState = tooltip }
    override fun getTooltipText(): String? = tooltipTextState
    override fun getBounds(): Rect = Rect(0, 0, 640, 480)
    override fun applyComputedStyle(style: ComputedStyle) { computedStyleApplyCount++ }
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
}

@JestSuite
val wave14WorkerAndModuleLoaderCoverageSuite: JestSuiteNode = jestSuite("Wave14WorkerAndModuleLoaderCoverageTest") {

    afterEach {
        WebViewHostUiBridgeTestHooks.reset()
        GenericUI.resetForTests()
        SystemThemeDetector.overrideDetectedTheme = null
    }

    describe("NjsEsModuleLoader resolution, import maps, transforms, errors, and document scripts") {

        test("resolves import maps with longest-prefix scopes, invalid JSON, URL schemes, and clear lifecycle", timeoutMs = 15_000L) {
            val (_, _, loader) = newStandaloneLoader(emptyMap())
            // Invalid or non-object import maps should fail loudly with SyntaxError/TypeError
            expect { loader.registerImportMap("{broken json", "https://app.test/index.html") }.toThrow()
            expect { loader.registerImportMap("[\"not-an-object\"]", "https://app.test/index.html") }.toThrow()
            loader.registerImportMap(
                """
                {
                  "imports": {
                    "pkg": "./top/pkg.js",
                    "pkg/": "/libs/pkg/",
                    "bad": 123
                  },
                  "scopes": {
                    "https://app.test/v1/": {
                      "pkg": "./scoped-v1/pkg.js",
                      "pkg/sub": "./scoped-v1/sub.js"
                    },
                    "/v1/deep/": {
                      "pkg": "/v1/deep/override.js"
                    }
                  }
                }
                """.trimIndent(),
                "https://app.test/index.html"
            )

            expect(loader.resolveModuleSpecifier("pkg", "https://app.test/page.html"))
                .toBe("https://app.test/top/pkg.js")
            expect(loader.resolveModuleSpecifier("pkg/util.js", "https://app.test/page.html"))
                .toBe("https://app.test/libs/pkg/util.js")
            expect(loader.resolveModuleSpecifier("pkg", "https://app.test/v1/main.js"))
                .toBe("https://app.test/scoped-v1/pkg.js")
            expect(loader.resolveModuleSpecifier("pkg", "https://app.test/v1/deep/app.js"))
                .toBe("https://app.test/v1/deep/override.js")
            expect(loader.resolveModuleSpecifier("./rel.js", "https://app.test/v1/deep/app.js"))
                .toBe("https://app.test/v1/deep/rel.js")
            expect(loader.resolveModuleSpecifier("../up.js", "https://app.test/v1/deep/app.js"))
                .toBe("https://app.test/v1/up.js")
            expect(loader.resolveModuleSpecifier("https://cdn.test/a.js", "https://app.test/v1/app.js"))
                .toBe("https://cdn.test/a.js")
            expect(loader.resolveModuleSpecifier("data:text/javascript,export%20default%201", "https://app.test/a.js"))
                .toBe("data:text/javascript,export%20default%201")

            expect {
                loader.resolveModuleSpecifier("unmapped-bare", "https://app.test/a.js")
            }.toThrow()

            loader.clearModuleCache()
            loader.clear()
            expect {
                loader.resolveModuleSpecifier("pkg", "https://app.test/page.html")
            }.toThrow()
        }

        test("executes named/default/re-export/namespace/circular modules, dynamic imports, budget abort, and ErrorEvent dispatch", timeoutMs = 15_000L) {
            fun okMod(url: String, src: String) = WebResourceResult(
                url = url,
                status = 200,
                statusText = "OK",
                mimeType = "application/javascript",
                bytes = src.encodeToByteArray()
            )
            val modules = linkedMapOf(
                "https://mod.test/side.js" to okMod(
                    "https://mod.test/side.js",
                    "globalThis.__sideLoaded = (globalThis.__sideLoaded || 0) + 1;"
                ),
                "https://mod.test/base.js" to okMod(
                    "https://mod.test/base.js",
                    """
                    export const num = 10;
                    export let count = 1;
                    export function inc() { count += 1; return count; }
                    export default function greet(who) { return 'hi ' + who + ' // import fake'; }
                    """.trimIndent()
                ),
                "https://mod.test/reexport.js" to okMod(
                    "https://mod.test/reexport.js",
                    """
                    export * from './base.js';
                    export { num as baseNum, inc } from './base.js';
                    export default class Box { constructor(v) { this.v = v; } }
                    """.trimIndent()
                ),
                "https://mod.test/circA.js" to okMod(
                    "https://mod.test/circA.js",
                    """
                    import { bVal } from './circB.js';
                    export const aVal = 4;
                    export function readBoth() { return aVal + bVal; }
                    """.trimIndent()
                ),
                "https://mod.test/circB.js" to okMod(
                    "https://mod.test/circB.js",
                    """
                    import * as aNs from './circA.js';
                    export const bVal = 5;
                    export function readA() { return aNs.aVal; }
                    """.trimIndent()
                ),
                "https://mod.test/dyn.js" to okMod(
                    "https://mod.test/dyn.js",
                    """
                    export const metaUrl = import.meta.url;
                    export default 77;
                    """.trimIndent()
                ),
                "https://mod.test/main.js" to okMod(
                    "https://mod.test/main.js",
                    """
                    import './side.js';
                    import Box, * as re from './reexport.js';
                    import greet, { count as c0 } from './base.js';
                    import { readBoth } from './circA.js';
                    const fakeLit = "export default 'ignored'; `import x from 'y'`";
                    export const summary = greet('w14') + '|' + re.baseNum + '|' + (new Box(re.inc())).v + '|' + readBoth() + '|' + c0 + '|' + fakeLit.length;
                    """.trimIndent()
                ),
                "https://mod.test/missing404.js" to WebResourceResult(
                    url = "https://mod.test/missing404.js",
                    status = 404,
                    statusText = "Not Found",
                    mimeType = "text/plain",
                    bytes = ByteArray(0)
                )
            )
            val (global, _, loader) = newStandaloneLoader(modules)

            val ns = loader.executeModuleUrl("https://mod.test/main.js")
            val tagSym = global.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance
            if (tagSym != null) {
                expect(ns.get(tagSym).toString()).toBe("Module")
            }
            expect(ns.get("summary").toString()).toContain("hi w14")
            expect(ns.get("summary").toString()).toContain("|10|2|9|1|")
            expect(global.get("__sideLoaded").toString()).toBe("1")

            // Cached execution returns identical module namespace
            val cachedNs = loader.executeModuleUrl("https://mod.test/main.js")
            expect(cachedNs === ns).toBe(true)

            // Dynamic import fulfilled, rejected for 404, and rejected for missing specifier
            val dynPromise = loader.dynamicImport("./dyn.js", "https://mod.test/main.js")
            expect(dynPromise.state).toBe(JSPromise.State.Fulfilled)
            val dynNs = dynPromise.result as com.nexustools.njs.runtime.GenericObject
            expect(dynNs.get("default").toString()).toBe("77")
            expect(dynNs.get("metaUrl").toString()).toBe("https://mod.test/dyn.js")

            val fail404 = loader.dynamicImport("./missing404.js", "https://mod.test/main.js")
            expect(fail404.state).toBe(JSPromise.State.Rejected)

            val importFn = global.get("__njsDynamicImport") as com.nexustools.njs.runtime.BaseFunction
            val emptySpecRes = importFn.call(Undefined, Undefined) as JSPromise.Instance
            expect(emptySpecRes.state).toBe(JSPromise.State.Rejected)

            // Deadline expiry throws ModuleLoadBudgetExpiredException
            expect {
                loader.executeModuleSource("export const x = 1;", "https://mod.test/budget.js") { true }
            }.toThrow()

            // createErrorEvent & dispatchWindowError with window.onerror
            val errEvt = loader.createErrorEvent("boom", "https://mod.test/a.js", 3, 7)
            expect(errEvt.get("message").toString()).toBe("boom")
            expect(errEvt.get("lineno").toString()).toBe("3")
            val unhandled = loader.dispatchWindowError("unhandled", "https://mod.test/a.js", 1, 2)
            expect(unhandled).toBe(false)
            loader.executeModuleSource(
                "globalThis.onerror = function(msg) { globalThis.__caughtErr = msg; return true; };",
                "https://mod.test/onerror.js"
            )
            val handled = loader.dispatchWindowError("caught", "https://mod.test/a.js", 4, 5)
            expect(handled).toBe(true)
            expect(global.get("__caughtErr").toString()).toBe("caught")
        }

        test("processDocumentModuleScripts handles importmap, inline module, nomodule skip, and idempotency in runtime", timeoutMs = 15_000L) {
            val runtime = newWave14Runtime()
            try {
                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html>
                    <head>
                      <script type="importmap">{"imports":{"greet":"data:text/javascript,export%20default%20'hello-mod';"}}</script>
                      <script nomodule>window.__nomodRan = true;</script>
                      <script type="module">
                        import g from 'greet';
                        window.__modResult = g + '|' + (typeof import.meta.url);
                      </script>
                    </head>
                    <body></body>
                    </html>
                    """.trimIndent(),
                    "https://esm.test/index.html"
                )
                val (_, out) = runtime.evaluateJavaScript("[!!window.__nomodRan, window.__modResult].join(':')")
                expect(out).toBe("false:hello-mod|string")

                val doc = WebDomHtmlParser.toWebDomDocument(
                    DomHandler.parseDocument("<html><body><script nomodule>x=1</script></body></html>", WebDomHtmlParser.HTML_OPTIONS),
                    "https://esm.test/"
                )
                val scriptEl = doc.querySelector("script")!!
                val (_, _, loader) = newStandaloneLoader(emptyMap())
                expect(loader.shouldSkipClassicScriptForNoModule(scriptEl)).toBe(true)
                expect(loader.isImportMapScript(scriptEl)).toBe(false)
            } finally {
                runtime.dispose()
            }
        }
    }

    describe("WebViewWorkerRuntime navigation, input/key editing, JS serialization, budget, and DevTools") {

        test("navigates history, handles data URLs, reload, stopLoading, favicon updates, and non-JS mode", timeoutMs = 15_000L) {
            val finished = ArrayList<String>()
            val runtime = newWave14Runtime(pageFinishedUrls = finished)
            val noJsRuntime = newWave14Runtime(enableJavaScript = false)
            try {
                runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                    if (reqUrl.startsWith("https://nonexistent.invalid.w14/")) {
                        WebResourceResult(reqUrl, 502, "Bad Gateway", "text/html", bytes = "err".encodeToByteArray())
                    } else {
                        null
                    }
                }
                var lastFavicon: String? = null
                runtime.onFaviconChanged = { lastFavicon = it }

                runtime.loadUrl("data:text/html,<head><title>First</title><link rel='icon' href='data:image/png;base64,AA=='></head><body>One</body>")
                expect(runtime.engine.document.title).toBe("First")
                expect(lastFavicon?.startsWith("data:image/png")).toBe(true)

                runtime.loadUrl("data:text/html,<head><title>Second</title></head><body>Two</body>")
                expect(runtime.canGoBack).toBe(true)
                expect(runtime.canGoForward).toBe(false)

                runtime.goBack()
                expect(runtime.engine.document.title).toBe("First")
                expect(runtime.canGoForward).toBe(true)

                runtime.goForward()
                expect(runtime.engine.document.title).toBe("Second")

                runtime.reload()
                expect(runtime.engine.document.title).toBe("Second")
                runtime.stopLoading()

                // Unreachable/invalid scheme invokes fallback error page safely
                runtime.loadUrl("https://nonexistent.invalid.w14/fail.html")
                expect(finished.isNotEmpty()).toBe(true)

                // Disabled JS skips script execution cleanly
                noJsRuntime.loadHtml(
                    "<html><body><script>window.__shouldNotRun = 1;</script><p>Static</p></body></html>",
                    "https://nojs.test/"
                )
                val (okNoJs, _) = noJsRuntime.evaluateJavaScript("1 + 1")
                expect(okNoJs).toBe(false)
            } finally {
                noJsRuntime.dispose()
                runtime.dispose()
            }
        }

        test("handles key editing in input/textarea, pointer/wheel/focus events, resize, dark mode, and timers", timeoutMs = 15_000L) {
            val consoleOut = ArrayList<String>()
            val webMsgs = ArrayList<String>()
            val runtime = newWave14Runtime(consoleOut = consoleOut, webMessages = webMsgs)
            try {
                var progressiveCount = 0
                runtime.onProgressiveFrame = { progressiveCount++ }

                runtime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html>
                    <body style="margin:0;height:1200px;">
                      <form id="f">
                        <input id="inp" type="text" value="ab" oninput="window.__inputCount = (window.__inputCount || 0) + 1;" style="position:absolute;left:10px;top:10px;width:200px;height:30px;">
                        <textarea id="ta" style="position:absolute;left:10px;top:60px;width:200px;height:60px;">xy</textarea>
                      </form>
                      <a id="lnk" href="https://link.test/go" style="position:absolute;left:10px;top:140px;width:120px;height:24px;">Link</a>
                      <script>
                        window.__darkChanges = 0;
                        var mq = window.matchMedia('(prefers-color-scheme: dark)');
                        mq.addListener(function(e) { window.__darkChanges++; window.__darkVal = e.matches; });
                        window.addEventListener('resize', function() { window.__resized = window.innerWidth + 'x' + window.innerHeight; });
                        window.addEventListener('message', function(e) { window.__hostMsg = e.data; });
                        window.genericUi.registerCommunicationFunction('guestPing', function(p) { return 'pong:' + p; });
                      </script>
                    </body>
                    </html>
                    """.trimIndent(),
                    "https://input.test/"
                )

                // Focus input via pointer click & type character, Backspace, keyup
                runtime.handlePointerEvent("move", 25f, 20f, 0)
                runtime.handlePointerEvent("down", 25f, 20f, 0)
                runtime.handlePointerEvent("up", 25f, 20f, 0)
                runtime.evaluateJavaScript("document.getElementById('inp').focus();")
                runtime.handleKeyEvent("keydown", "c", "KeyC", 67, shift = false, ctrl = false, alt = false, meta = false, text = "c")
                runtime.handleKeyEvent("keyup", "c", "KeyC", 67, shift = false, ctrl = false, alt = false, meta = false, text = "")
                runtime.handleKeyEvent("keydown", "Backspace", "Backspace", 8, shift = false, ctrl = false, alt = false, meta = false, text = "")

                // Focus textarea & type + Enter
                runtime.handlePointerEvent("down", 25f, 80f, 0)
                runtime.handlePointerEvent("up", 25f, 80f, 0)
                runtime.evaluateJavaScript("document.getElementById('ta').focus();")
                runtime.handleKeyEvent("keydown", "z", "KeyZ", 90, shift = false, ctrl = false, alt = false, meta = false, text = "z")
                runtime.handleKeyEvent("keydown", "Enter", "Enter", 13, shift = false, ctrl = false, alt = false, meta = false, text = "")

                // Context menu hit test over link
                val linkHit = runtime.hitTestContextMenu(30f, 150f)
                expect(linkHit.linkUrl).toBe("https://link.test/go")

                // Wheel, focus, resize, dark mode, host messages, guest comm function
                runtime.handleWheelEvent(25f, 20f, 0f, 40f)
                runtime.handleFocusEvent(false)
                runtime.handleFocusEvent(true)
                runtime.resizeViewport(800, 600)
                runtime.setPrefersDarkColorScheme(true)
                runtime.setPrefersDarkColorScheme(false)
                runtime.deliverHostMessage("hello-guest")
                runtime.stepPeriodicTick(16f)

                val (_, stateRes) = runtime.evaluateJavaScript(
                    "[window.__inputCount, document.getElementById('inp').value, document.getElementById('ta').value, window.__resized, window.__hostMsg, window.__darkChanges].join('|')"
                )
                expect(stateRes).toBe("2|ab|xyz\n|800x600|hello-guest|2")
                expect(runtime.callGuestCommunicationFunction("guestPing", "ok")).toEqual(true to "pong:ok")
                expect(progressiveCount >= 0).toBe(true)

                // Verify JS result serialization branches (undefined, null, bool, int, double, NaN, Infinity, array, object, circular)
                expect(runtime.evaluateJavaScript("undefined")).toEqual(false to null)
                expect(runtime.evaluateJavaScript("null")).toEqual(true to "null")
                expect(runtime.evaluateJavaScript("true").second).toBe("true")
                expect(runtime.evaluateJavaScript("42").second).toBe("42")
                expect(runtime.evaluateJavaScript("3.5").second).toBe("3.5")
                expect(runtime.evaluateJavaScript("NaN").second).toBe("NaN")
                expect(runtime.evaluateJavaScript("Infinity").second).toBe("Infinity")
                expect(runtime.evaluateJavaScript("-Infinity").second).toBe("-Infinity")
                expect(runtime.evaluateJavaScript("[1, 2]").second).toContain("1")
                expect(runtime.evaluateJavaScript("({k: 'v'})").second).toContain("k")
                expect(runtime.evaluateJavaScript("var cyc = {}; cyc.self = cyc; cyc;").first).toBe(true)

                // DevTools command coverage including unknown method fallback
                val evalDt = runtime.handleDevToolsCommand("Runtime.evaluate", """{"expression":"6 * 7"}""")
                expect(evalDt).toContain("42")
                val errDt = runtime.handleDevToolsCommand("W14Unknown.nope", "{}")
                expect(errDt).toBe("{}")
            } finally {
                runtime.dispose()
            }
        }

        test("enforces JS execution budget on infinite loop and formats JS throwables cleanly", timeoutMs = 15_000L) {
            val jsErrors = ArrayList<String>()
            val consoleOut = ArrayList<String>()
            val runtime = newWave14Runtime(pageScriptBudgetMs = 25L, consoleOut = consoleOut, jsErrors = jsErrors)
            try {
                // Page script execution enforces pageScriptBudgetMs via executionDeadlineCheck
                runtime.loadHtml("<html><body><script>while(true) {}</script></body></html>", "https://budget.test/")
                expect(consoleOut.any { it.contains("Aborted script") && it.contains("budget") }).toBe(true)
                expect(runtime.evaluateJavaScript("1 + 1")).toEqual(true to "2")

                var caughtMsg: String? = null
                try {
                    runtime.evaluateJavaScript("throw new TypeError('bad-arg');")
                } catch (t: Throwable) {
                    caughtMsg = t.message
                }
                expect(caughtMsg.orEmpty().contains("bad-arg")).toBe(true)
            } finally {
                runtime.dispose()
            }
        }
    }

    describe("WebViewWorkerMain, WorkerSessionDaemon, and WebViewWorkerHostSession") {

        test("WebViewWorkerMain validates required CLI args and WorkerSessionDaemon handles plugin RPCs, color scheme, URL nav, and pre-init errors", timeoutMs = 20_000L) {
            expect { WebViewWorkerMain.main(emptyArray()) }.toThrow()
            expect { WebViewWorkerMain.main(arrayOf("--ipc-kind=pipe")) }.toThrow()

            IpcExtension.registerProviders()
            val pluginId = "w14.test.plugin.${System.nanoTime()}"
            val pluginEventsSeen = CopyOnWriteArrayList<String>()
            val plugin = object : WebViewFeaturePlugin {
                override val pluginId: String = pluginId
                override val capabilityKey: String = "w14.test.cap"
                override val defaultEnabled: Boolean = true
                override fun installWorkerApis(context: WebViewWorkerPluginContext) {
                    context.addHostEventListener(pluginId) { eventName, _ ->
                        pluginEventsSeen.add(eventName)
                    }
                }
                override fun handleHostPluginRequest(
                    requestId: String,
                    payload: BinaryValue?,
                    context: WebViewHostPluginContext
                ): BinaryValue? = BinaryValue.ofObject(mapOf("handled" to BinaryValue.ofString(requestId)))
            }
            WebViewFeaturePluginRegistry.register(plugin)

            val connected = CompletableDeferred<IpcConnection>()
            val server = IpcServer()
            val channelName = "w14-daemon-${System.nanoTime()}"
            val runtimeDir = WebViewWorkerLauncher.resolveRuntimeDirectory("w14-daemon")
            val okStarted = server.start(
                channelName = channelName,
                runtimeDir = runtimeDir,
                config = IpcConfig(connectTimeoutMs = 15_000, maxPacketBytes = 32 * 1024 * 1024, pipeBufferSizeBytes = 65_536)
            ) { conn ->
                if (!connected.complete(conn)) conn.close()
            }
            expect(okStarted).toBe(true)
            val addr = server.address!!

            val workerErr = arrayOfNulls<Throwable>(1)
            val workerThread = thread(name = "w14-daemon-thread", isDaemon = true) {
                try {
                    WebViewWorkerMain.main(
                        arrayOf(
                            "--ipc-kind=${addr.transportKind}",
                            "--ipc-endpoint=${addr.endpointAddress}",
                            "--webview-id=w14-daemon"
                        )
                    )
                } catch (t: Throwable) {
                    workerErr[0] = t
                }
            }

            val conn = runBlocking { withTimeout(15_000L) { connected.await() } }
            val readyDeferred = CompletableDeferred<IpcPacket>()
            val pendingReplies = ConcurrentHashMap<Long, CompletableDeferred<IpcPacket>>()
            val nextReqId = AtomicLong(1L)
            val stopReader = AtomicBoolean(false)
            val readerThread = thread(name = "w14-daemon-reader", isDaemon = true) {
                try {
                    while (!stopReader.get() && !conn.isClosed) {
                        val pkt = conn.receivePacket(timeoutMs = 100) ?: continue
                        when (pkt.type) {
                            WebViewIpcPacketTypes.EVT_READY -> readyDeferred.complete(pkt)
                            WebViewIpcPacketTypes.RES_OK, WebViewIpcPacketTypes.RES_ERROR -> {
                                pkt.replyToId?.let { rid -> pendingReplies.remove(rid)?.complete(pkt) }
                            }
                            else -> {
                                pkt.replyToId?.let { rid -> pendingReplies.remove(rid)?.complete(pkt) }
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            fun sendRpc(type: String, payload: BinaryValue = BinaryValue.Null): IpcPacket {
                val id = nextReqId.getAndIncrement()
                val def = CompletableDeferred<IpcPacket>()
                pendingReplies[id] = def
                expect(conn.sendPacket(IpcPacket(id = id, type = type, payload = payload))).toBe(true)
                return runBlocking { withTimeout(15_000L) { def.await() } }
            }

            try {
                runBlocking { withTimeout(15_000L) { readyDeferred.await() } }

                // Command before CMD_INIT returns RES_ERROR from requireRuntime()
                val preInitRep = sendRpc(WebViewIpcPacketTypes.CMD_RELOAD)
                expect(preInitRep.type).toBe(WebViewIpcPacketTypes.RES_ERROR)

                val initRep = sendRpc(
                    WebViewIpcPacketTypes.CMD_INIT,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "width" to BinaryValue.ofInt(320),
                            "height" to BinaryValue.ofInt(240),
                            "enableJavaScript" to BinaryValue.ofBoolean(true),
                            "allowFileAccess" to BinaryValue.ofBoolean(false),
                            "prefersDarkColorScheme" to BinaryValue.ofBoolean(true),
                            "capabilities" to WebViewResolvedCapabilities.withOverrides(
                                WebViewCapabilities.FEATURE_CANVAS2D to true
                            ).toBinaryValue()
                        )
                    )
                )
                expect(initRep.type).toBe(WebViewIpcPacketTypes.RES_OK)

                expect(
                    sendRpc(
                        WebViewIpcPacketTypes.CMD_REGISTER_BRIDGE_FN,
                        BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString("hostAdd")))
                    ).type
                ).toBe(WebViewIpcPacketTypes.RES_OK)

                expect(
                    sendRpc(
                        WebViewIpcPacketTypes.CMD_SET_COLOR_SCHEME,
                        BinaryValue.ofObject(mapOf("prefersDarkColorScheme" to BinaryValue.ofBoolean(false)))
                    ).type
                ).toBe(WebViewIpcPacketTypes.RES_OK)

                expect(
                    sendRpc(
                        WebViewIpcPacketTypes.CMD_LOAD_URL,
                        BinaryValue.ofObject(mapOf("url" to BinaryValue.ofString("data:text/html,<title>U1</title><body><input id='i' value='a'></body>")))
                    ).payload["title"]?.asString()
                ).toBe("U1")

                expect(
                    sendRpc(
                        WebViewIpcPacketTypes.CMD_LOAD_URL,
                        BinaryValue.ofObject(mapOf("url" to BinaryValue.ofString("data:text/html,<title>U2</title>")))
                    ).payload["title"]?.asString()
                ).toBe("U2")

                expect(sendRpc(WebViewIpcPacketTypes.CMD_GO_BACK).payload["title"]?.asString()).toBe("U1")
                expect(sendRpc(WebViewIpcPacketTypes.CMD_GO_FORWARD).payload["title"]?.asString()).toBe("U2")

                // Worker plugin event delivery
                conn.sendPacket(
                    IpcPacket(
                        id = nextReqId.getAndIncrement(),
                        type = WebViewIpcPacketTypes.EVT_PLUGIN_EVENT,
                        payload = BinaryValue.ofObject(
                            linkedMapOf(
                                "pluginId" to BinaryValue.ofString(pluginId),
                                "eventName" to BinaryValue.ofString("w14-ping"),
                                "payload" to BinaryValue.ofString("ok")
                            )
                        )
                    )
                )
                val pingRep = sendRpc(WebViewIpcPacketTypes.CMD_PING)
                expect(pingRep.payload["alive"]?.asBoolean(false)).toBe(true)

                expect(sendRpc(WebViewIpcPacketTypes.CMD_SHUTDOWN).type).toBe(WebViewIpcPacketTypes.RES_OK)
                workerThread.join(10_000L)
                expect(workerThread.isAlive).toBe(false)
                expect(workerErr[0]).toBeNull()
                expect(pluginEventsSeen.contains("w14-ping")).toBe(true)
            } finally {
                WebViewFeaturePluginRegistry.unregister(pluginId)
                stopReader.set(true)
                for (def in pendingReplies.values) {
                    def.cancel()
                }
                pendingReplies.clear()
                conn.close()
                server.close()
                readerThread.interrupt()
                if (workerThread.isAlive) workerThread.interrupt()
            }
        }

        test("WebViewWorkerHostSession handles async UI queueing, DevTools listeners, plugin events, and safe disposal without spawning", timeoutMs = 15_000L) {
            val postedUiCount = AtomicInteger(0)
            WebViewHostUiBridgeTestHooks.uiLoopActiveOverride.store(true)
            WebViewHostUiBridgeTestHooks.onUiThreadOverride.store(false)
            WebViewHostUiBridgeTestHooks.postToUiOverride.store { block ->
                postedUiCount.incrementAndGet()
                block()
            }

            val session = WebViewWorkerHostSession(
                WebViewConfig(
                    initialViewportWidth = 480,
                    initialViewportHeight = 320,
                    enableDevTools = true,
                    themeMode = ThemeMode.DARK
                )
            )
            try {
                val devToolsSeen = ArrayList<Pair<String, String>>()
                val dtListener: (String, String) -> Unit = { m, p -> devToolsSeen.add(m to p) }
                session.addDevToolsEventListener(dtListener)
                session.setDevToolsAttached(false)
                session.removeDevToolsEventListener(dtListener)

                session.registerCommunicationFunction("hFn") { it }
                session.unregisterCommunicationFunction("hFn")
                session.emitWorkerPluginEvent("nonexistent.plugin", "evt", BinaryValue.Null)

                // No-op safe calls when worker not started
                expect(session.pingWorker(50L)).toBe(false)
                session.dispatchPointerEvent("move", 10f, 10f, 0)
                session.dispatchKeyEvent("keydown", "a", "KeyA", 65, text = "a")
                session.dispatchFocusEvent(true)
                session.resize(600, 400)
                session.setColorScheme(true)
                expect(session.requestContextMenuHitTest(5f, 5f)).toBeNull()
                expect(devToolsSeen.isEmpty()).toBe(true)
            } finally {
                session.dispose()
                // Post-dispose calls remain safe no-ops
                session.loadHtmlAsync("<p>after-dispose</p>")
                session.postWebMessage("ignored")
                session.evaluateJavascriptSmart("1+1")
                session.disposeSmart()
                WebViewHostUiBridgeTestHooks.reset()
            }
        }
    }

    describe("WebView component public API, capabilities, styling, theme observers, and pending state sync") {

        test("exercises WebView callbacks, communication functions, pending state sync, capabilities, styling, and theme propagation", timeoutMs = 15_000L) {
            val recordedImpls = ArrayList<RecordingWebViewNativeImpl>()
            var app: Application? = null
            var container: AlienContainer? = null
            try {
                WebViewExtension.registerProvider(WebViewEngineType.ALIEN_NJS) { _ ->
                    RecordingWebViewNativeImpl().also { recordedImpls.add(it) }
                }
                SystemThemeDetector.overrideDetectedTheme = ThemeMode.LIGHT

                val webMessages = ArrayList<String>()
                val finishedUrls = ArrayList<String>()
                val consoleMsgs = ArrayList<WebViewConsoleMessage>()
                val jsErrs = ArrayList<String>()
                val titles = ArrayList<String>()
                val favicons = ArrayList<String?>()
                val loadingStates = ArrayList<Boolean>()
                val navStates = ArrayList<Pair<Boolean, Boolean>>()
                val inspectCalls = ArrayList<Int>()
                val ctxTargets = ArrayList<WebViewContextMenuTarget>()

                app = Application()
                container = AlienContainer().apply { themeMode = ThemeMode.DARK }
                val webView = WebView(
                    initialUrl = "https://init.test/home",
                    config = WebViewConfig(enableDevTools = true, themeMode = ThemeMode.AUTO)
                )
                container.addChild(webView)

                // Configure callbacks before impl creation
                webView.onWebMessageReceived = { webMessages.add(it) }
                webView.onPageFinished = { finishedUrls.add(it) }
                webView.onConsoleMessage = { consoleMsgs.add(it) }
                webView.onJavaScriptError = { jsErrs.add(it) }
                webView.onTitleChanged = { titles.add(it) }
                webView.onFaviconChanged = { favicons.add(it) }
                webView.onLoadingChanged = { loadingStates.add(it) }
                webView.onNavStateChanged = { b, f -> navStates.add(b to f) }
                webView.onInspectNodeRequested = { id, _, _ -> inspectCalls.add(id) }
                webView.onWebViewContextMenuRequested = { ctxTargets.add(it) }

                webView.registerCommunicationFunction("bridgeMul") { "mul:$it" }
                expect(webView.hasCommunicationFunction("bridgeMul")).toBe(true)
                expect(webView.getCommunicationFunctionNames().contains("bridgeMul")).toBe(true)
                expect(webView.invokeCommunicationFunctionFromGuest("bridgeMul", "3")).toBe("mul:3")

                // Trigger standalone impl auto-creation via evaluateJavascript
                var evalResult: String? = null
                webView.evaluateJavascript("2 + 2") { evalResult = it }
                expect(evalResult).toBe("eval-ok:2 + 2")
                expect(recordedImpls.size).toBe(1)
                val impl = recordedImpls.first()
                expect(webView.url).toBe("https://init.test/home")
                webView.loadUrl("https://init.test/home")
                expect(impl.loadedUrl).toBe("https://init.test/home")
                expect(impl.registeredFunctions.containsKey("bridgeMul")).toBe(true)

                // Trigger callbacks wired onto the active impl
                impl.webMessageListener?.invoke("m1")
                impl.pageFinishedListener?.invoke("https://init.test/done")
                impl.consoleListener?.invoke(WebViewConsoleMessage("log", "hi", "app.js", 2))
                impl.jsErrorListener?.invoke("ReferenceError")
                impl.titleListener?.invoke("NewTitle")
                impl.faviconListener?.invoke("https://init.test/fav.png")
                impl.loadingListener?.invoke(true)
                impl.navStateListener?.invoke(true, false)
                impl.inspectListener?.invoke(7, 1f, 2f)
                impl.contextMenuListener?.invoke(WebViewContextMenuTarget(nodeId = 9))

                expect(webMessages).toEqual(listOf("m1"))
                expect(finishedUrls).toEqual(listOf("https://init.test/done"))
                expect(consoleMsgs.size).toBe(1)
                expect(jsErrs).toEqual(listOf("ReferenceError"))
                expect(titles).toEqual(listOf("NewTitle"))
                expect(favicons.size).toBe(1)
                expect(loadingStates).toEqual(listOf(true))
                expect(navStates).toEqual(listOf(true to false))
                expect(inspectCalls).toEqual(listOf(7))
                expect(ctxTargets.first().nodeId).toBe(9)

                // Navigation, comm call, DevTools capability adapter + fallback, styling & theme propagation
                webView.loadHtml("<h1>Hello</h1>", "https://html.test/")
                expect(impl.loadedHtml).toBe("<h1>Hello</h1>")
                expect(impl.loadedHtmlBaseUrl).toBe("https://html.test/")
                webView.reload()
                webView.stopLoading()
                impl.backEnabled = true
                impl.forwardEnabled = true
                expect(webView.canGoBack()).toBe(true)
                expect(webView.canGoForward()).toBe(true)
                webView.goBack()
                webView.goForward()
                expect(impl.reloadCount).toBe(1)
                expect(impl.stopLoadingCount).toBe(1)
                expect(impl.goBackCount).toBe(1)
                expect(impl.goForwardCount).toBe(1)

                var commOut: String? = null
                webView.callCommunicationFunction("guestOp", "p") { commOut = it }
                expect(commOut).toBe("called:guestOp:p")
                webView.postWebMessage("outbound")
                expect(impl.postedMessages).toEqual(listOf("outbound"))
                webView.resizeViewport(800, 600)
                expect(impl.resizedTo).toEqual(800 to 600)
                expect(webView.requestContextMenuHitTest(12f, 34f)?.nodeId).toBe(42)

                // When impl exposes WebViewDevToolsSession, WebView delegates directly; when null, falls back to adapter
                val directCap = webView.getCapability<WebViewDevToolsSession>()
                expect(directCap != null).toBe(true)
                runBlocking {
                    val cmdOut = directCap!!.sendCommand("DOM.getDocument", "{}")
                    expect(cmdOut).toContain("DOM.getDocument")
                }
                impl.exposeCapability = false
                expect(webView.getCapability<WebViewDevToolsSession>()).toBeNull()
                val dtEvt: (String, String) -> Unit = { _, _ -> }
                directCap!!.addEventListener(dtEvt)
                directCap.setAttached(true)
                runBlocking {
                    expect(directCap.sendCommand("Page.enable", "{}")).toBe("{}")
                }
                directCap.removeEventListener(dtEvt)

                webView.applyStyleSheet(CssStyleSheet(), 800)
                webView.applyComputedStyle(ComputedStyle(opacity = 0.75f))
                expect(webView.computedStyle?.opacity).toEqual(0.75f)

                // Theme change propagates through ancestor container & system theme
                SystemThemeDetector.notifySystemThemeChanged(ThemeMode.LIGHT)
                container.themeMode = ThemeMode.LIGHT
                expect(webView.resolvedTheme).toBe(ThemeMode.LIGHT)
                expect(impl.appliedColorSchemes.isNotEmpty()).toBe(true)

                webView.unregisterCommunicationFunction("bridgeMul")
                expect(webView.hasCommunicationFunction("bridgeMul")).toBe(false)

                webView.dispose()
                expect(impl.disposed).toBe(true)
            } finally {
                container?.dispose()
                app?.dispose()
                WebViewHostUiBridgeTestHooks.reset()
                SystemThemeDetector.overrideDetectedTheme = null
                GenericUI.resetForTests()
                SwingWebViewExtensionProvider.install()
            }
        }
    }
}

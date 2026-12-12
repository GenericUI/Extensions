package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Scopable
import kotlinx.coroutines.delay

private class W10CaptureSwContextPlugin : WebViewFeaturePlugin {
    override val pluginId: String = "w10.sw.capture.context"
    var capturedContext: WebViewWorkerPluginContext? = null

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        capturedContext = context
    }
}

private fun createW10SwRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SERVICE_WORKER to true),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val wave10ServiceWorkerWebViewSuite: JestSuiteNode = jestSuite("Wave10ServiceWorkerWebViewTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true)
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
        WebViewFeaturePluginRegistry.unregister("w10.sw.capture.context")
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister("w10.sw.capture.context")
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
        ServiceWorkerExtension.resetForTests()
    }

    it("covers SW Executor timers, Request(obj), Response.text, delayed respondWith, missing SW Request, and budget", timeoutMs = 20_000L) {
        val capturePlugin = W10CaptureSwContextPlugin()
        WebViewFeaturePluginRegistry.register(capturePlugin)
        ServiceWorkerWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "w10-sw-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        val consoleLogs = ArrayList<String>()
        runtime = createW10SwRuntime(jsErrors = jsErrors, consoleLogs = consoleLogs) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            val swScript = """
                self.addEventListener('install', function(e) {
                  var rObj = new Request({ url: 'https://w10sw.test/from-obj' });
                  var resp = new Response('hello-text', { status: 200 });
                  resp.text().then(function(t) { console.info('txt:' + t + ':' + rObj.url + ':' + self.addEventListener.name); });
                  setTimeout('console.log("str-timer");', 0);
                  setTimeout(123, 0);
                  var tid = setTimeout(function() { console.error('should-not-fire'); }, 100);
                  clearTimeout(tid);
                });

                self.addEventListener('fetch', function(e) {
                  if (e.request.url.indexOf('/delayed-ok') >= 0) {
                    e.respondWith(new Promise(function(resolve) {
                      setTimeout(function() { resolve(new Response('delayed-body', { status: 200 })); }, 15);
                    }));
                  } else if (e.request.url.indexOf('/delayed-err') >= 0) {
                    e.respondWith(new Promise(function(_, reject) {
                      setTimeout(function() { reject('delayed-fail'); }, 15);
                    }));
                  } else if (e.request.url.indexOf('/no-req-ctor') >= 0) {
                    e.respondWith(new Response('no-req-ok'));
                  }
                });

                self.addEventListener('message', function(e) {
                  if (e.data === 'drop-req-ctor') {
                    delete self.Request;
                  } else if (e.data === 'send-fn') {
                    e.source.postMessage(function myFn() {});
                  }
                });
            """.trimIndent()

            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when (reqUrl) {
                    "https://w10sw.test/sw.js" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "application/javascript",
                        bytes = swScript.encodeToByteArray()
                    )
                    "https://w10sw.test/sw-throw.js" -> throw IllegalStateException("sync-fetch-error")
                    "https://w10sw.test/sw-404.js" -> WebResourceResult(
                        url = reqUrl, status = 404, statusText = "Not Found", mimeType = "text/plain",
                        bytes = ByteArray(0)
                    )
                    else -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "text/html",
                        bytes = "<html></html>".encodeToByteArray()
                    )
                }
            }

            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w10sw.test/app")
            runtime.stepPeriodicTick(5f)

            // 1. Direct NjsCacheStorageBridge with distinct targetSelfObj != targetGlobal
            val ctx = capturePlugin.capturedContext!!
            val distinctSelf = GenericObject(ctx.jsGlobal)
            NjsCacheStorageBridge(
                targetGlobal = ctx.jsGlobal,
                targetSelfObj = distinctSelf,
                context = ctx,
                originProvider = { "https://w10sw.test" },
                baseUrlProvider = { "https://w10sw.test/app" }
            ).install()
            expect(distinctSelf.get("caches", Scopable.OR_NULL) != null).toBe(true)

            // 2. Direct NjsServiceWorkerExecutor bounded execution with 0ms budget (must return promptly without hanging)
            val budgetExec = NjsServiceWorkerExecutor(
                origin = "https://w10sw.test",
                scope = "https://w10sw.test/",
                scriptURL = "https://w10sw.test/budget.js",
                context = ctx,
                onStateTransition = {},
                onPostMessageToClient = {},
                onClaimClients = {}
            )
            budgetExec.start("const f = (x) => x + 1; for (let i = 0; i < 20000; i++) { f(i); }", budgetMs = 0L)
            expect(budgetExec.hasFetchHandler()).toBe(false)
            budgetExec.terminate()

            // 3. Register SW, dispatch empty push, delayed fetch promises, fallback Request, function marshal, DOMException fallback
            runtime.evaluateJavaScript(
                """
                window.__w10 = { regName: navigator.serviceWorker.register.name, msgs: [], errs: [], delayedOk: '', delayedErr: '', noReq: '', throwRegErr: '' };
                navigator.serviceWorker.onmessage = function(ev) { window.__w10.msgs.push(typeof ev.data + ':' + String(ev.data)); };

                // Delete DOMException briefly to cover fallback domException()
                var savedDomEx = globalThis.DOMException;
                delete globalThis.DOMException;
                navigator.serviceWorker.register('https://other-origin.test/sw.js').catch(function(e) {
                  window.__w10.crossOriginErr = e && e.name ? e.name : String(e);
                  globalThis.DOMException = savedDomEx;
                });

                navigator.serviceWorker.register('/sw-throw.js').catch(function(e) {
                  window.__w10.throwRegErr = (e && e.name ? e.name : '') + ':' + String(e && e.message ? e.message : e);
                });
                navigator.serviceWorker.register('/sw-404.js').catch(function(e) {
                  window.__w10.notFoundRegErr = (e && e.name ? e.name : '') + ':' + String(e && e.message ? e.message : e);
                });

                navigator.serviceWorker.register('/sw.js', { scope: '/' }).then(function(reg) {
                  window.__w10.reg = reg;
                  __genericuiSwDispatchPush();
                  fetch('/delayed-ok').then(function(r) { return r.text(); }).then(function(t) { window.__w10.delayedOk = t; });
                  fetch('/delayed-err').catch(function(e) { window.__w10.delayedErr = String(e); });
                  reg.active.postMessage('send-fn');
                });
                """.trimIndent()
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }

            // Wait >15ms for delayed SW timers, then pump SW via postMessage('drop-req-ctor')
            delay(25L)
            runtime.evaluateJavaScript("window.__w10.reg.active.postMessage('drop-req-ctor');")
            repeat(6) { runtime.stepPeriodicTick(5f) }

            // Now fetch /no-req-ctor while subGlobal.Request is deleted
            runtime.evaluateJavaScript(
                "fetch('/no-req-ctor').then(function(r){ return r.text(); }).then(function(t){ window.__w10.noReq = t; });"
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }

            // Reload second document on same origin so resolveCurrentController() resolves from host record
            runtime.loadHtml("<!DOCTYPE html><html><body>page2</body></html>", "https://w10sw.test/page2")
            runtime.stepPeriodicTick(5f)
            val ctrl2 = runtime.evaluateJavaScript("navigator.serviceWorker.controller ? navigator.serviceWorker.controller.state : 'none'").second

            expect(runtime.evaluateJavaScript("window.__w10.regName").second).toEqual("register")
            expect(runtime.evaluateJavaScript("window.__w10.crossOriginErr").second).toEqual("SecurityError")
            val throwRegErr = runtime.evaluateJavaScript("window.__w10.throwRegErr").second.orEmpty()
            expect(throwRegErr.startsWith("TypeError:") && throwRegErr.length > "TypeError:".length).toBe(true)
            val notFoundRegErr = runtime.evaluateJavaScript("window.__w10.notFoundRegErr").second.orEmpty()
            expect(notFoundRegErr.startsWith("TypeError:") && notFoundRegErr.contains("404")).toBe(true)
            expect(runtime.evaluateJavaScript("window.__w10.delayedOk").second).toEqual("delayed-body")
            expect(runtime.evaluateJavaScript("window.__w10.delayedErr").second).toEqual("delayed-fail")
            expect(runtime.evaluateJavaScript("window.__w10.noReq").second).toEqual("no-req-ok")
            expect(ctrl2).toEqual("activated")
            expect(consoleLogs.any { it.contains("txt:hello-text:https://w10sw.test/from-obj:addEventListener") }).toBe(true)
            expect(consoleLogs.any { it.contains("str-timer") }).toBe(true)
            expect(consoleLogs.any { it.contains("should-not-fire") }).toBe(false)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}

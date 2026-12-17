package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.KNode
import com.nexustools.knode.model.KNodeFsMkdirOptions
import com.nexustools.knode.model.KNodeFsRmOptions
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createSwTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val serviceWorkerWebViewCompanionSuite: JestSuiteNode = jestSuite("ServiceWorkerWebViewCompanionTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerExtension.installLoopbackRuntime(isSupported = true)
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        (WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin)
            ?.clearOriginPersistence("https://app.test")
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
        ServiceWorkerExtension.resetForTests()
    }

    it("gates navigator.serviceWorker and window.caches when capabilities.serviceWorker is false", timeoutMs = 15_000L) {
        ServiceWorkerWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createSwTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SERVICE_WORKER to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                "typeof navigator.serviceWorker + '|' + typeof window.caches + '|' + typeof ServiceWorkerRegistration"
            ).second
            expect(res).toEqual("undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("executes origin-scoped ServiceWorker lifecycle, messaging, fetch interception, and CacheStorage persistence", timeoutMs = 15_000L) {
        ServiceWorkerWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin registered")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-sw-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)
        expect(plugin.isHostModuleRegistered()).toBe(true)

        val jsErrors = ArrayList<String>()
        runtime = createSwTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SERVICE_WORKER to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            val swScript = """
                var swLog = [];
                self.addEventListener('install', function(evt) {
                  swLog.push('install');
                  evt.waitUntil(
                    caches.open('v1').then(function(cache) {
                      return cache.put('https://app.test/hello.txt', new Response('cached-hello', {
                        status: 200,
                        headers: { 'content-type': 'text/plain' }
                      }));
                    })
                  );
                });
                self.addEventListener('activate', function(evt) {
                  swLog.push('activate');
                  evt.waitUntil(clients.claim());
                });
                self.addEventListener('message', function(evt) {
                  if (evt.source) {
                    evt.source.postMessage({ echo: evt.data.ping, log: swLog.join(',') });
                  }
                });
                self.addEventListener('fetch', function(evt) {
                  if (evt.request.url.indexOf('/hello.txt') >= 0) {
                    evt.respondWith(caches.match(evt.request));
                  }
                });
            """.trimIndent()

            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when (reqUrl) {
                    "https://app.test/sw.js" -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = swScript.encodeToByteArray()
                    )
                    "https://app.test/missing.js" -> WebResourceResult(
                        url = reqUrl,
                        status = 404,
                        statusText = "Not Found",
                        mimeType = "text/plain",
                        bytes = ByteArray(0)
                    )
                    else -> WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "text/html",
                        bytes = "<html><body>SW Host</body></html>".encodeToByteArray()
                    )
                }
            }

            runtime.loadHtml("<html><body><p>sw</p></body></html>", "https://app.test/index.html")
            runtime.evaluateJavaScript(
                """
                window.__swResult = '';
                window.__swReadyScope = '';
                window.__swMsgEcho = '';
                window.__swFetchText = '';
                window.__swRegsCount = 0;
                window.__swCacheKeys = '';
                window.__swCrossErr = '';
                window.__swMissingErr = '';

                navigator.serviceWorker.onmessage = function(e) {
                  window.__swMsgEcho = e.data.echo + ':' + e.data.log;
                };

                navigator.serviceWorker.ready.then(function(reg) {
                  window.__swReadyScope = reg.scope;
                });

                navigator.serviceWorker.register('/sw.js', { scope: '/'}).then(function(reg) {
                  window.__swResult = [
                    reg instanceof ServiceWorkerRegistration,
                    reg.scope,
                    reg.active instanceof ServiceWorker,
                    reg.active.state,
                    navigator.serviceWorker.controller === reg.active
                  ].join('|');
                  reg.active.postMessage({ ping: 'hi-sw' });
                  return navigator.serviceWorker.getRegistrations();
                }).then(function(list) {
                  window.__swRegsCount = list.length;
                  return fetch('https://app.test/hello.txt');
                }).then(function(resp) {
                  return resp.text();
                }).then(function(txt) {
                  window.__swFetchText = txt;
                  return window.caches.keys();
                }).then(function(keys) {
                  window.__swCacheKeys = keys.join(',');
                });

                navigator.serviceWorker.register('https://evil.test/sw.js').catch(function(e) {
                  window.__swCrossErr = e.name;
                });
                navigator.serviceWorker.register('/missing.js').catch(function(e) {
                  window.__swMissingErr = e.name;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__swResult").second).toEqual(
                "true|https://app.test/|true|activated|true"
            )
            expect(runtime.evaluateJavaScript("window.__swReadyScope").second).toEqual("https://app.test/")
            expect(runtime.evaluateJavaScript("window.__swMsgEcho").second).toEqual("hi-sw:install,activate")
            expect(runtime.evaluateJavaScript("window.__swFetchText").second).toEqual("cached-hello")
            expect(runtime.evaluateJavaScript("window.__swRegsCount").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__swCacheKeys").second).toEqual("v1")
            expect(runtime.evaluateJavaScript("window.__swCrossErr").second).toEqual("SecurityError")
            expect(runtime.evaluateJavaScript("window.__swMissingErr").second).toEqual("TypeError")
            expect(plugin.activeRegistrationCount("https://app.test")).toEqual(1)

            // Cache match + delete + unregister cleanup
            runtime.evaluateJavaScript(
                """
                window.__cacheHasAfterDel = true;
                window.__unregRes = false;
                window.caches.open('v1').then(function(c) {
                  return c.delete('https://app.test/hello.txt').then(function(ok) {
                    return c.match('https://app.test/hello.txt').then(function(m) {
                      window.__cacheHasAfterDel = (m !== undefined);
                    });
                  });
                });
                navigator.serviceWorker.getRegistration().then(function(r) {
                  return r.unregister();
                }).then(function(ok) {
                  window.__unregRes = ok;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__cacheHasAfterDel)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("String(window.__unregRes)").second).toEqual("true")
            expect(plugin.activeRegistrationCount("https://app.test")).toEqual(0)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("returns pending Promise from register without blocking synchronous execution and completes load safely", timeoutMs = 15_000L) {
        ServiceWorkerWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin registered")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-sw-wave36",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        var swFetchCount = 0
        runtime = createSwTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_SERVICE_WORKER to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                if (reqUrl == "https://app.test/sw-async.js") {
                    swFetchCount++
                    WebResourceResult(
                        url = reqUrl,
                        status = 200,
                        statusText = "OK",
                        mimeType = "application/javascript",
                        bytes = "self.addEventListener('install', function() {});".encodeToByteArray()
                    )
                } else {
                    WebResourceResult(
                        url = reqUrl,
                        status = 404,
                        statusText = "Not Found",
                        mimeType = "text/plain",
                        bytes = ByteArray(0)
                    )
                }
            }

            runtime.loadHtml(
                """
                <html><body>
                  <script>
                    window.__events = [];
                    window.addEventListener('load', function() {
                      window.__events.push('load');
                    });
                    window.__syncOrder = [];
                    var p = navigator.serviceWorker.register('/sw-async.js');
                    window.__syncOrder.push('after-register:' + (p instanceof Promise));
                    p.then(function(reg) {
                      window.__syncOrder.push('then:' + reg.scope);
                    });
                  </script>
                </body></html>
                """.trimIndent(),
                "https://app.test/index.html"
            )

            // Verify inside a single synchronous eval that register() never invokes customFetcher synchronously
            val beforeFetches = swFetchCount
            val immediateSync = runtime.evaluateJavaScript(
                """
                (function() {
                  window.__syncCheck = [];
                  navigator.serviceWorker.register('/sw-async.js').then(function(reg) {
                    window.__syncCheck.push('resolved:' + reg.scope);
                  });
                  window.__syncCheck.push('sync-after-call');
                  return window.__syncCheck.join('|');
                })();
                """.trimIndent()
            ).second
            // Synchronous code inside the IIFE must have finished BEFORE any .then() resolved
            expect(immediateSync).toEqual("sync-after-call")
            // Give periodic tick a cycle so any queued microtask/SW task finishes cleanly
            runtime.stepPeriodicTick(5f)
            expect(swFetchCount > beforeFetches).toBe(true)

            val eventsStr = runtime.evaluateJavaScript("window.__events.join(',')").second
            expect(eventsStr).toEqual("load")
            val orderStr = runtime.evaluateJavaScript("window.__syncOrder[0]").second
            expect(orderStr).toEqual("after-register:true")
            expect(runtime.evaluateJavaScript("window.__syncCheck.join('|')").second)
                .toEqual("sync-after-call|resolved:https://app.test/")

            // Verify evaluateJavaScript post-pump yields softly without throwing when timers run > 500ms
            runtime.evaluateJavaScript(
                """
                window.__slowCount = 0;
                setTimeout(function() {
                  var end = Date.now() + 550;
                  while (Date.now() < end) {}
                  window.__slowCount++;
                }, 0);
                setTimeout(function() {
                  window.__slowCount++;
                }, 0);
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__slowCount)").second).toEqual("2")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("persists ServiceWorker registrations and CacheStorage per origin across plugin restarts and honors domStorageEnabled", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val tempRoot = "${KNode.os.tmpdir().trimEnd('/', '\\')}/sw-persist-${kotlin.random.Random.nextInt(100_000, 999_999)}"
        KNode.fs.mkdirSync(tempRoot, KNodeFsMkdirOptions(recursive = true))
        try {
            val origin = "https://persist.example"
            val plugin1 = ServiceWorkerWebViewFeaturePlugin(customStorageRootDir = tempRoot)
            val ctxPersist = WebViewHostPluginContext(
                webViewId = "wv-p1",
                config = WebViewConfig(domStorageEnabled = true),
                workerEventEmitter = { _, _, _ -> true }
            )
            plugin1.onHostSessionAttached(ctxPersist)
            try {
                val regReply = plugin1.handleHostPluginRequest(
                    ServiceWorkerWebViewFeaturePlugin.CMD_SW_REGISTER,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "origin" to BinaryValue.ofString(origin),
                            "scope" to BinaryValue.ofString("https://persist.example/"),
                            "scriptURL" to BinaryValue.ofString("https://persist.example/sw.js"),
                            "state" to BinaryValue.ofString("activated"),
                            "updateViaCache" to BinaryValue.ofString("imports")
                        )
                    ),
                    ctxPersist
                )
                expect(regReply?.get("scriptURL")?.asString()).toEqual("https://persist.example/sw.js")

                expect(
                    plugin1.handleHostPluginRequest(
                        ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_PUT,
                        BinaryValue.ofObject(
                            linkedMapOf(
                                "origin" to BinaryValue.ofString(origin),
                                "cacheName" to BinaryValue.ofString("offline-v1"),
                                "url" to BinaryValue.ofString("https://persist.example/data.txt"),
                                "method" to BinaryValue.ofString("GET"),
                                "status" to BinaryValue.ofInt(200),
                                "statusText" to BinaryValue.ofString("OK"),
                                "headers" to BinaryValue.ofObject(mapOf("content-type" to BinaryValue.ofString("text/plain"))),
                                "body" to BinaryValue.ofBytes("persisted-payload".encodeToByteArray())
                            )
                        ),
                        ctxPersist
                    )?.asBoolean()
                ).toBe(true)
            } finally {
                plugin1.onHostSessionDetached(ctxPersist)
            }

            // Re-create a brand new plugin instance pointing at the same origin storage directory
            val plugin2 = ServiceWorkerWebViewFeaturePlugin(customStorageRootDir = tempRoot)
            val ctxReload = WebViewHostPluginContext(
                webViewId = "wv-p2",
                config = WebViewConfig(domStorageEnabled = true),
                workerEventEmitter = { _, _, _ -> true }
            )
            plugin2.onHostSessionAttached(ctxReload)
            try {
                val regs = plugin2.handleHostPluginRequest(
                    ServiceWorkerWebViewFeaturePlugin.CMD_SW_GET_REGISTRATIONS,
                    BinaryValue.ofObject(linkedMapOf("origin" to BinaryValue.ofString(origin))),
                    ctxReload
                )?.arrayElements.orEmpty()
                expect(regs.size).toEqual(1)
                expect(regs[0]["scope"]?.asString()).toEqual("https://persist.example/")

                val matched = plugin2.handleHostPluginRequest(
                    ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_MATCH,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "origin" to BinaryValue.ofString(origin),
                            "cacheName" to BinaryValue.ofString("offline-v1"),
                            "url" to BinaryValue.ofString("https://persist.example/data.txt")
                        )
                    ),
                    ctxReload
                )
                expect(matched?.get("body")?.asBytes()?.decodeToString()).toEqual("persisted-payload")
            } finally {
                plugin2.onHostSessionDetached(ctxReload)
            }

            // Ephemeral WebViewConfig(domStorageEnabled = false) must NOT read or write disk state
            val pluginNoDom = ServiceWorkerWebViewFeaturePlugin(customStorageRootDir = tempRoot)
            val ctxNoDom = WebViewHostPluginContext(
                webViewId = "wv-ephem",
                config = WebViewConfig(domStorageEnabled = false),
                workerEventEmitter = { _, _, _ -> true }
            )
            pluginNoDom.onHostSessionAttached(ctxNoDom)
            try {
                val ephemeralRegs = pluginNoDom.handleHostPluginRequest(
                    ServiceWorkerWebViewFeaturePlugin.CMD_SW_GET_REGISTRATIONS,
                    BinaryValue.ofObject(linkedMapOf("origin" to BinaryValue.ofString(origin))),
                    ctxNoDom
                )?.arrayElements.orEmpty()
                expect(ephemeralRegs.size).toEqual(0)
            } finally {
                pluginNoDom.onHostSessionDetached(ctxNoDom)
            }
        } finally {
            KNode.fs.rmSync(tempRoot, KNodeFsRmOptions(recursive = true, force = true))
        }
    }
}

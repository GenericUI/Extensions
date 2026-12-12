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
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay

private class MockNotificationsWebViewPlugin : WebViewFeaturePlugin {
    override val pluginId: String = "genericui.notifications"
    override val capabilityKey: String = WebViewCapabilities.FEATURE_NOTIFICATIONS
    override val defaultEnabled: Boolean = false
    val shownTitles = ArrayList<String>()

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? {
        if (requestId != "show") return null
        val title = payload?.get("title")?.asString().orEmpty()
        shownTitles.add(title)
        return BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
    }
}

private fun createDeepSwRuntime(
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
val wave2ServiceWorkerWebViewDeepSuite: JestSuiteNode = jestSuite("Wave2ServiceWorkerWebViewDeepTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true)
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
        WebViewFeaturePluginRegistry.unregister("genericui.notifications")
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister("genericui.notifications")
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
        ServiceWorkerExtension.resetForTests()
    }

    it("covers CacheStorage and Cache add/addAll/matchAll/keys/ignoreSearch/ignoreMethod/delete/error guards", timeoutMs = 20_000L) {
        ServiceWorkerWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-sw-cache",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createDeepSwRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when (reqUrl) {
                    "https://cache.test/a.txt" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "text/plain",
                        headers = mapOf("X-Item" to "alpha"),
                        bytes = "alpha-body".encodeToByteArray()
                    )
                    "https://cache.test/b.txt" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "text/plain",
                        bytes = "beta-body".encodeToByteArray()
                    )
                    "https://cache.test/missing.txt" -> WebResourceResult(
                        url = reqUrl, status = 404, statusText = "Not Found", mimeType = "text/plain",
                        bytes = ByteArray(0)
                    )
                    else -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "text/html",
                        bytes = "<html></html>".encodeToByteArray()
                    )
                }
            }

            runtime.loadHtml("<html><body></body></html>", "https://cache.test/app/index.html")
            runtime.evaluateJavaScript(
                """
                window.__cacheRes = '';
                window.__cacheErrs = [];
                function expectReject(p, tag) {
                  return p.then(
                    function() { window.__cacheErrs.push(tag + ':unexpected'); },
                    function(e) { window.__cacheErrs.push(tag + ':' + (e && e.name ? e.name : 'err')); }
                  );
                }

                var illegalOk = false;
                try { new Cache(); } catch (e1) {
                  try { new CacheStorage(); } catch (e2) { illegalOk = true; }
                }

                var c1Ref = null;
                Promise.all([
                  expectReject(caches.open(), 'open-empty'),
                  expectReject(caches.match(), 'cs-match-empty')
                ]).then(function() {
                  return caches.has('assets-v1');
                }).then(function(hasBefore) {
                  window.__hasBefore = hasBefore;
                  return caches.open('assets-v1');
                }).then(function(c1) {
                  c1Ref = c1;
                  return Promise.all([
                    expectReject(c1.match(), 'c-match-empty'),
                    expectReject(c1.put('/a.txt'), 'c-put-1arg'),
                    expectReject(c1.add(), 'c-add-empty'),
                    expectReject(c1.addAll('bad'), 'c-addAll-bad'),
                    expectReject(c1.delete(), 'c-del-empty'),
                    expectReject(c1.add('/missing.txt'), 'c-add-404'),
                    expectReject(c1.addAll(['/a.txt', '/missing.txt']), 'c-addAll-404')
                  ]);
                }).then(function() {
                  return c1Ref.addAll([]);
                }).then(function() {
                  return c1Ref.add('/a.txt');
                }).then(function() {
                  return c1Ref.addAll(['/b.txt']);
                }).then(function() {
                  return c1Ref.put(new Request('/query?v=1', { method: 'POST' }), new Response('q-body', { status: 201, headers: { 'x-q': '1' } }));
                }).then(function() {
                  return Promise.all([
                    caches.has('assets-v1'),
                    c1Ref.keys(),
                    c1Ref.keys('/query?v=999', { ignoreSearch: true, ignoreMethod: true }),
                    c1Ref.matchAll(),
                    c1Ref.matchAll('/a.txt'),
                    caches.match('/a.txt'),
                    caches.match('/query?v=2', { cacheName: 'assets-v1', ignoreSearch: true, ignoreMethod: true }),
                    c1Ref.delete('/query?v=2', { ignoreSearch: true, ignoreMethod: true })
                  ]);
                }).then(function(vals) {
                  return vals[5].text().then(function(aTxt) {
                    return vals[6].text().then(function(qTxt) {
                      return caches.delete('assets-v1').then(function(delOk) {
                        return caches.delete('assets-v1').then(function(delAgain) {
                          window.__cacheRes = [
                            illegalOk,
                            window.__hasBefore === false,
                            vals[0] === true,
                            vals[1].length === 3,
                            vals[2].length === 1 && vals[2][0].method === 'POST',
                            vals[3].length === 3,
                            vals[4].length === 1,
                            aTxt === 'alpha-body',
                            qTxt === 'q-body',
                            vals[7] === true,
                            delOk === true,
                            delAgain === false
                          ].join('|');
                        });
                      });
                    });
                  });
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__cacheRes").second).toEqual(List(12) { "true" }.joinToString("|"))
            expect(runtime.evaluateJavaScript("window.__cacheErrs.length").second).toEqual("9")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers SW global scope (fetch, Headers/Request/Response, push, clients, skipWaiting), queued messages, navigationPreload, notifications, and navigation recovery", timeoutMs = 25_000L) {
        ServiceWorkerWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin")
        val notifPlugin = MockNotificationsWebViewPlugin()
        WebViewFeaturePluginRegistry.register(notifPlugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-sw-deep",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        val consoleLogs = ArrayList<String>()
        runtime = createDeepSwRuntime(jsErrors = jsErrors, consoleLogs = consoleLogs) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            val swScript = """
                console.log('sw-boot', self.registration.scope);
                self.addEventListener('install', function(evt) {
                  evt.waitUntil(self.skipWaiting());
                });
                self.addEventListener('activate', function(evt) {
                  evt.waitUntil(
                    clients.matchAll().then(function(list) {
                      if (list.length > 0) {
                        list[0].postMessage({ kind: 'queued-activate', url: list[0].url });
                      }
                      return clients.openWindow('https://sw-deep.test/popup');
                    }).then(function() {
                      return clients.claim();
                    })
                  );
                });
                self.addEventListener('push', function(evt) {
                  var txt = evt.data.text();
                  var obj = evt.data.json();
                  var bytes = evt.data.bytes();
                  evt.waitUntil(
                    clients.matchAll().then(function(list) {
                      if (list.length > 0) {
                        list[0].postMessage({ kind: 'push-ack', txt: txt, val: obj.val, len: bytes.length });
                      }
                    })
                  );
                });
                self.addEventListener('fetch', function(evt) {
                  if (evt.request.url.indexOf('/api/sw-json') >= 0) {
                    var h = new Headers({ 'Content-Type': 'application/json' });
                    h.set('X-Sw-Hdr', h.has('content-type') ? h.get('content-type') : 'none');
                    var r = new Response('{"fromSw":true}', { status: 201, statusText: 'Created', headers: h });
                    evt.respondWith(Promise.resolve(r.clone()));
                  } else if (evt.request.url.indexOf('/api/sw-proxy') >= 0) {
                    evt.respondWith(fetch('/backend.json').then(function(resp) {
                      return resp.json().then(function(d) {
                        return new Response('proxied:' + d.backend, { status: 200 });
                      });
                    }));
                  } else if (evt.request.url.indexOf('/api/sw-sync') >= 0) {
                    evt.respondWith(new Response('sync-sw', { status: 202, statusText: 'Accepted' }));
                  }
                });
            """.trimIndent()

            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when (reqUrl) {
                    "https://sw-deep.test/sw.js" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "application/javascript",
                        bytes = swScript.encodeToByteArray()
                    )
                    "https://sw-deep.test/broken-sw.js" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "application/javascript",
                        bytes = "function ( { broken syntax".encodeToByteArray()
                    )
                    "https://sw-deep.test/backend.json" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "application/json",
                        bytes = "{\"backend\":42}".encodeToByteArray()
                    )
                    "https://sw-deep.test/passthrough.txt" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "text/plain",
                        bytes = "direct-net".encodeToByteArray()
                    )
                    else -> WebResourceResult(
                        url = reqUrl, status = 404, statusText = "Not Found", mimeType = "text/plain",
                        bytes = ByteArray(0)
                    )
                }
            }

            runtime.loadHtml("<html><body></body></html>", "https://sw-deep.test/index.html")
            runtime.evaluateJavaScript(
                """
                window.__swIllegalOk = false;
                try { new ServiceWorker(); } catch (e1) {
                  try { new ServiceWorkerRegistration(); } catch (e2) {
                    try { new ServiceWorkerContainer(); } catch (e3) { window.__swIllegalOk = true; }
                  }
                }
                window.__swRejects = [];
                navigator.serviceWorker.register('').catch(function(e) { window.__swRejects.push('empty:' + e.name); });
                navigator.serviceWorker.register('/sw.js', { scope: 'https://other.test/' }).catch(function(e) { window.__swRejects.push('scope:' + e.name); });
                navigator.serviceWorker.register('/broken-sw.js', { scope: '/broken/' }).catch(function(e) { window.__swRejects.push('broken:' + e.name); });
                navigator.serviceWorker.getRegistration('https://other.test/').catch(function(e) { window.__swRejects.push('getReg:' + e.name); });

                window.__swMsgs = [];
                window.__swEvents = [];
                navigator.serviceWorker.addEventListener('message', function(e) {
                  window.__swMsgs.push(e.data.kind + ':' + (e.data.val || e.data.url || ''));
                });
                navigator.serviceWorker.oncontrollerchange = function() {
                  window.__swEvents.push('controllerchange');
                };

                navigator.serviceWorker.register('/sw.js', { scope: '/' }).then(function(reg) {
                  window.__reg = reg;
                  reg.onupdatefound = function() { window.__swEvents.push('updatefound'); };
                  return reg.navigationPreload.enable().then(function() {
                    return reg.navigationPreload.setHeaderValue('preload-v2');
                  }).then(function() {
                    return reg.navigationPreload.getState();
                  }).then(function(npState) {
                    window.__npOk = npState.enabled + ':' + npState.headerValue;
                    return reg.navigationPreload.disable();
                  }).then(function() {
                    return reg.showNotification('');
                  }).then(function() {
                    return reg.showNotification('SW Alert', { body: 'Ready', tag: 't1' });
                  });
                }).then(function() {
                  navigator.serviceWorker.startMessages();
                  __genericuiSwDispatchPush('{"val":77}');
                  return Promise.all([
                    fetch('https://sw-deep.test/api/sw-json').then(function(r) { return r.text().then(function(t) { return r.status + ':' + t; }); }),
                    fetch('https://sw-deep.test/api/sw-proxy').then(function(r) { return r.text(); }),
                    fetch('https://sw-deep.test/passthrough.txt').then(function(r) { return r.text(); }),
                    fetch('https://sw-deep.test/api/sw-sync').then(function(r) { return r.text().then(function(t) { return r.status + ':' + t; }); })
                  ]);
                }).then(function(fRes) {
                  window.__fetchResults = fRes.join('|');
                  return window.__reg.showNotification();
                }).catch(function(e) {
                  window.__notifMissingTitleErr = e.name;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("String(window.__swIllegalOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__swRejects.length").second).toEqual("4")
            expect(runtime.evaluateJavaScript("window.__npOk").second).toEqual("true:preload-v2")
            expect(runtime.evaluateJavaScript("window.__fetchResults").second).toEqual(
                "201:{\"fromSw\":true}|proxied:42|direct-net|202:sync-sw"
            )
            expect(runtime.evaluateJavaScript("window.__notifMissingTitleErr").second).toEqual("TypeError")
            expect(notifPlugin.shownTitles).toEqual(listOf("", "SW Alert"))

            val msgs = runtime.evaluateJavaScript("window.__swMsgs.join('|')").second.orEmpty()
            expect(msgs.contains("queued-activate:https://sw-deep.test/index.html")).toBe(true)
            expect(msgs.contains("push-ack:77")).toBe(true)
            expect(consoleLogs.any { it.contains("sw-boot") }).toBe(true)

            // reg.update() updates cleanly
            runtime.evaluateJavaScript("window.__updatedScope = ''; window.__reg.update().then(function(r) { window.__updatedScope = r.scope; });")
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__updatedScope").second).toEqual("https://sw-deep.test/")

            // Navigating to another page triggers onDocumentDisposed; host registration remains queryable via getRegistration()
            runtime.loadHtml("<html><body><p>Page 2</p></body></html>", "https://sw-deep.test/sub/page2.html")
            runtime.evaluateJavaScript(
                """
                window.__page2Reg = '';
                navigator.serviceWorker.getRegistration().then(function(r) {
                  window.__page2Reg = r ? (r.scope + '|' + r.active.state) : 'none';
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__page2Reg").second).toEqual("https://sw-deep.test/|activated")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers WebViewServiceWorkerModule lifecycle and ServiceWorkerWebViewFeaturePlugin edge host commands", timeoutMs = 15_000L) {
        val plugin = ServiceWorkerWebViewFeaturePlugin()
        var wakeEvents = 0
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-sw-mod",
            config = WebViewConfig(),
            workerEventEmitter = { _, eventName, _ ->
                if (eventName == ServiceWorkerWebViewFeaturePlugin.EVT_PERIODIC_WAKE) wakeEvents++
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)
        try {
            expect(plugin.isHostModuleRegistered()).toBe(true)
            expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
            val worker = ServiceWorkerExtension.activeWorker()!!
            worker.notifyPeriodicWake()
            for (i in 0 until 50) {
                if (wakeEvents > 0) break
                delay(20L)
            }
            expect(wakeEvents >= 1).toBe(true)
            ServiceWorkerExtension.resetForTests()

            // Unknown command & invalid/missing payloads
            expect(plugin.handleHostPluginRequest("sw.unknown", null, hostCtx)).toBeNull()
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_SW_REGISTER, null, hostCtx)?.isNull).toBe(true)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_SW_UNREGISTER, null, hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_SW_UPDATE_STATE, null, hostCtx)?.asBoolean()).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    ServiceWorkerWebViewFeaturePlugin.CMD_SW_UPDATE_STATE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "origin" to BinaryValue.ofString("https://x.test"),
                            "scope" to BinaryValue.ofString("https://x.test/"),
                            "state" to BinaryValue.ofString("activated")
                        )
                    ),
                    hostCtx
                )?.asBoolean()
            ).toBe(false)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_SW_GET_REGISTRATION, null, hostCtx)?.isNull).toBe(true)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_SW_GET_REGISTRATIONS, null, hostCtx)?.arrayElements?.size).toEqual(0)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_SW_SHOW_NOTIFICATION, null, hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_OPEN, null, hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_HAS, null, hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_DELETE, null, hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_PUT, null, hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_MATCH, null, hostCtx)?.isNull).toBe(true)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_MATCH_ALL, null, hostCtx)?.arrayElements?.size).toEqual(0)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_DELETE_ENTRY, null, hostCtx)?.asBoolean()).toBe(false)
            expect(plugin.handleHostPluginRequest(ServiceWorkerWebViewFeaturePlugin.CMD_CACHE_ENTRY_KEYS, null, hostCtx)?.arrayElements?.size).toEqual(0)

            // Longest-scope-wins resolution for sw.getRegistration
            plugin.handleHostPluginRequest(
                ServiceWorkerWebViewFeaturePlugin.CMD_SW_REGISTER,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString("https://scope.test"),
                        "scope" to BinaryValue.ofString("https://scope.test/"),
                        "scriptURL" to BinaryValue.ofString("https://scope.test/sw-root.js")
                    )
                ),
                hostCtx
            )
            plugin.handleHostPluginRequest(
                ServiceWorkerWebViewFeaturePlugin.CMD_SW_REGISTER,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString("https://scope.test"),
                        "scope" to BinaryValue.ofString("https://scope.test/app/"),
                        "scriptURL" to BinaryValue.ofString("https://scope.test/app/sw-app.js")
                    )
                ),
                hostCtx
            )
            val bestMatch = plugin.handleHostPluginRequest(
                ServiceWorkerWebViewFeaturePlugin.CMD_SW_GET_REGISTRATION,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString("https://scope.test"),
                        "clientURL" to BinaryValue.ofString("https://scope.test/app/sub/page.html")
                    )
                ),
                hostCtx
            )
            expect(bestMatch?.get("scope")?.asString()).toEqual("https://scope.test/app/")
        } finally {
            plugin.onHostSessionDetached(hostCtx)
        }
    }
}

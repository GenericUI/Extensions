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
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.genericui.system.SystemKNodeBootstrap
import kotlinx.coroutines.delay

private class W7NullShowNotifPlugin : WebViewFeaturePlugin {
    override val pluginId: String = "genericui.notifications"
    override val capabilityKey: String = WebViewCapabilities.FEATURE_NOTIFICATIONS
    override val defaultEnabled: Boolean = false
    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = null
}

private fun createW7SwRuntime(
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
val wave7ServiceWorkerWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave7ServiceWorkerWebViewCoverageTest") {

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

    it("covers NjsCacheStorageBridge miss/hit, illegal ctors, custom Response/Headers/body extractors, and fetch error paths", timeoutMs = 20_000L) {
        ServiceWorkerWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "w7-sw-cache",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)
        // Second attach exercises already-registered branch in ensureServiceWorkerModuleRegistered
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createW7SwRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w7cache.test/app")
            runtime.stepPeriodicTick(5f)

            runtime.evaluateJavaScript(
                """
                window.__cacheRes = {};
                window.__cacheRes.names = [Cache.name, CacheStorage.name, caches.open.name].join('|');
                try { Cache(); window.__cacheRes.cacheCallErr = false; } catch (e) { window.__cacheRes.cacheCallErr = (e.name === 'TypeError'); }
                try { CacheStorage(); window.__cacheRes.csCallErr = false; } catch (e) { window.__cacheRes.csCallErr = (e.name === 'TypeError'); }

                // Cache miss via caches.match -> undefined
                caches.match('/does-not-exist').then(function(r) {
                  window.__cacheRes.miss = (r === undefined);
                });

                caches.open('w7-v1').then(function(c) {
                  // Put with plain object headers, no arrayBuffer(), and direct Uint8Array / custom forEach headers
                  var fakeRespNoAb = { status: 201, statusText: 'Created', headers: { 'X-Plain': 'pv' } };
                  var fakeRespForEach = {
                    status: 202,
                    statusText: 'Accepted',
                    headers: { forEach: function(cb) { cb('fv', 'X-FE'); } },
                    arrayBuffer: function() { return Promise.resolve(new Uint8Array([65, 66])); }
                  };
                  var fakeRespClamped = {
                    status: 200,
                    statusText: 'OK',
                    headers: {},
                    arrayBuffer: function() { return Promise.resolve(new Uint8ClampedArray([67, 68])); }
                  };
                  var fakeRespStr = {
                    status: 200,
                    statusText: 'OK',
                    headers: {},
                    arrayBuffer: function() { return Promise.resolve('EF'); }
                  };
                  var fakeRespAbErr = {
                    status: 200,
                    headers: {},
                    arrayBuffer: function() { return Promise.reject('ab-err'); }
                  };

                  Promise.all([
                    c.put('/noab', fakeRespNoAb),
                    c.put('/fe', fakeRespForEach),
                    c.put('/clamped', fakeRespClamped),
                    c.put('/str', fakeRespStr)
                  ]).then(function() {
                    return c.match('/fe');
                  }).then(function(hit) {
                    window.__cacheRes.hitStatus = hit ? hit.status : -1;
                    return c.put('/aberr', fakeRespAbErr).catch(function(e) { window.__cacheRes.abErr = String(e); });
                  }).then(function() {
                    // Cache.add with missing fetch or non-promise fetch
                    var origFetch = globalThis.fetch;
                    globalThis.fetch = function() { return { notAPromise: true }; };
                    return c.add('/non-promise').catch(function(e) {
                      window.__cacheRes.nonPromiseErr = e.name;
                      globalThis.fetch = function() { return Promise.reject('net-boom'); };
                      return c.add('/net-err').catch(function(e2) {
                        window.__cacheRes.netErr = String(e2);
                        globalThis.fetch = undefined;
                        return c.add('/no-fetch').catch(function(e3) {
                          window.__cacheRes.noFetchErr = e3.name;
                          globalThis.fetch = origFetch;
                        });
                      });
                    });
                  }).then(function() {
                    // Test fallback decodeCachedResponse & cache.keys() when Response/Request are absent
                    var origResp = globalThis.Response;
                    var origReq = globalThis.Request;
                    globalThis.Response = undefined;
                    globalThis.Request = undefined;
                    return c.match('/fe').then(function(plainHit) {
                      return plainHit.text().then(function(txt) {
                        window.__cacheRes.plainHitTxt = txt;
                        return c.keys();
                      });
                    }).then(function(keysArr) {
                      window.__cacheRes.plainKeyCount = keysArr.length;
                      globalThis.Response = origResp;
                      globalThis.Request = origReq;
                    });
                  });
                });
                """.trimIndent()
            )
            repeat(8) {
                runtime.stepPeriodicTick(5f)
            }

            expect(runtime.evaluateJavaScript("window.__cacheRes.names").second).toEqual("Cache|CacheStorage|open")
            expect(runtime.evaluateJavaScript("String(window.__cacheRes.cacheCallErr)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__cacheRes.csCallErr)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__cacheRes.miss)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__cacheRes.hitStatus)").second).toEqual("202")
            expect(runtime.evaluateJavaScript("window.__cacheRes.abErr").second).toEqual("ab-err")
            expect(runtime.evaluateJavaScript("window.__cacheRes.nonPromiseErr").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__cacheRes.netErr").second).toEqual("net-boom")
            expect(runtime.evaluateJavaScript("window.__cacheRes.noFetchErr").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("window.__cacheRes.plainHitTxt").second).toEqual("AB")
            expect(runtime.evaluateJavaScript("String(window.__cacheRes.plainKeyCount >= 4)").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers NjsServiceWorkerExecutor networking/marshaling/fetch rejection/budget, NjsServiceWorkerBridge & Plugin edge branches", timeoutMs = 20_000L) {
        val nullNotifPlugin = W7NullShowNotifPlugin()
        WebViewFeaturePluginRegistry.register(nullNotifPlugin)
        ServiceWorkerWebViewExtension.register()
        val plugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            as? ServiceWorkerWebViewFeaturePlugin
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "w7-sw-exec",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        val consoleLogs = ArrayList<String>()
        runtime = createW7SwRuntime(jsErrors = jsErrors, consoleLogs = consoleLogs) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            val swScript = """
                self.addEventListener('install', function(e) {
                  // Exercise Headers(), Request(), Response() call-without-new, methods, clone, json, timer pump
                  var h = Headers({ 'X-One': '1' });
                  h.set('X-Two', '2');
                  var r = Request('/sub', { method: 'post', headers: h });
                  var resp = Response(new Uint8Array([123, 34, 97, 34, 58, 49, 125]), { status: 201, headers: h });
                  var cloned = resp.clone();
                  cloned.json().then(function(j) {
                    console.info('sw-json:' + j.a + ':' + Headers.name + ':' + Request.name + ':' + Response.name + ':' + h.get('x-two'));
                  });
                  // Trigger SW fetch rejection
                  fetch('https://w7sw.test/sw-fail').catch(function(err) {
                    console.warn('sw-fetch-err:' + err);
                  });
                  setTimeout(function() { console.log('sw-timer-pumped'); }, 0);
                });

                self.addEventListener('fetch', function(e) {
                  if (e.request.url.indexOf('/resolve-null') >= 0) {
                    e.respondWith(Promise.resolve(null));
                  } else if (e.request.url.indexOf('/reject-sw') >= 0) {
                    e.respondWith(Promise.reject('sw-rejected'));
                  } else if (e.request.url.indexOf('/plain-resp') >= 0) {
                    e.respondWith({ status: 204, statusText: 'No Content', headers: {} });
                  }
                });

                self.addEventListener('message', function(e) {
                  // Marshal array, Uint8Array, nested object back to host client
                  e.source.postMessage({
                    arr: [1, true, 'hi', null, undefined],
                    bytes: new Uint8Array([9, 8, 7]),
                    nested: { ok: true }
                  });
                });
            """.trimIndent()

            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                when (reqUrl) {
                    "https://w7sw.test/sw.js" -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "application/javascript",
                        bytes = swScript.encodeToByteArray()
                    )
                    "https://w7sw.test/sw-fail" -> throw IllegalStateException("sw-loader-boom")
                    else -> WebResourceResult(
                        url = reqUrl, status = 200, statusText = "OK", mimeType = "text/html",
                        bytes = "<html></html>".encodeToByteArray()
                    )
                }
            }

            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://w7sw.test/index.html")
            runtime.stepPeriodicTick(5f)

            runtime.evaluateJavaScript(
                """
                window.__swRes = {};
                window.__swRes.ctorName = ServiceWorker.name + '|' + ServiceWorkerContainer.name;
                try { ServiceWorker(); window.__swRes.callNoNew = false; } catch (e) { window.__swRes.callNoNew = (e.name === 'TypeError'); }
                try { ServiceWorker.apply(null); } catch (e2) {}

                var origMsgEvt = globalThis.MessageEvent;
                navigator.serviceWorker.onmessage = function(ev) {
                  window.__swRes.msgBytesLen = ev.data.bytes.length;
                  window.__swRes.msgArrLen = ev.data.arr.length;
                  window.__swRes.msgNestedOk = ev.data.nested.ok;
                };

                navigator.serviceWorker.register('/sw.js', { updateViaCache: 'none' }).then(function(reg) {
                  window.__swRes.regOk = true;
                  // showNotification when notifications plugin returns null -> rejects
                  reg.showNotification('Hi').catch(function(err) {
                    window.__swRes.notifErr = err.message || String(err);
                  });

                  // Send Uint8Array & array to SW and receive reply without MessageEvent global
                  globalThis.MessageEvent = undefined;
                  reg.active.postMessage({ buf: new Uint8Array([1, 2]), list: [10, 20] });

                  // Intercepted fetch branches: resolve null, reject, plain response without arrayBuffer
                  fetch('/resolve-null').catch(function(e) { window.__swRes.nullFetchErr = String(e); });
                  fetch('/reject-sw').catch(function(e) { window.__swRes.rejFetchErr = String(e); });
                  fetch('/plain-resp').then(function(r) { window.__swRes.plainFetchStatus = r.status; });
                });
                """.trimIndent()
            )
            repeat(10) {
                runtime.stepPeriodicTick(5f)
            }

            expect(runtime.evaluateJavaScript("window.__swRes.ctorName").second).toEqual("ServiceWorker|ServiceWorkerContainer")
            expect(runtime.evaluateJavaScript("String(window.__swRes.callNoNew)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__swRes.regOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__swRes.notifErr").second).toEqual("Notification show request rejected")
            expect(runtime.evaluateJavaScript("String(window.__swRes.msgBytesLen)").second).toEqual("3")
            expect(runtime.evaluateJavaScript("String(window.__swRes.msgArrLen)").second).toEqual("5")
            expect(runtime.evaluateJavaScript("String(window.__swRes.msgNestedOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__swRes.nullFetchErr").second).toContain("null")
            expect(runtime.evaluateJavaScript("window.__swRes.rejFetchErr").second).toEqual("sw-rejected")
            expect(runtime.evaluateJavaScript("String(window.__swRes.plainFetchStatus)").second).toEqual("204")
            expect(consoleLogs.any { it.contains("sw-json:1:Headers:Request:Response:2") }).toBe(true)
            expect(consoleLogs.any { it.contains("sw-fetch-err:sw-loader-boom") }).toBe(true)
            expect(consoleLogs.any { it.contains("sw-timer-pumped") }).toBe(true)

            // Plugin edge branches: missing scriptURL, getRegistration with empty clientURL, hasPendingAsyncWork
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)
            expect(plugin.handleHostPluginRequest(
                ServiceWorkerWebViewFeaturePlugin.CMD_SW_REGISTER,
                BinaryValue.ofObject(mapOf("origin" to BinaryValue.ofString("https://w7sw.test"), "scope" to BinaryValue.ofString("https://w7sw.test/"))),
                hostCtx
            )?.isNull).toBe(true)
            val emptyClientReg = plugin.handleHostPluginRequest(
                ServiceWorkerWebViewFeaturePlugin.CMD_SW_GET_REGISTRATION,
                BinaryValue.ofObject(mapOf("origin" to BinaryValue.ofString("https://w7sw.test"), "clientURL" to BinaryValue.ofString(""))),
                hostCtx
            )
            expect(emptyClientReg?.get("scope")?.asString()).toEqual("https://w7sw.test/")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}

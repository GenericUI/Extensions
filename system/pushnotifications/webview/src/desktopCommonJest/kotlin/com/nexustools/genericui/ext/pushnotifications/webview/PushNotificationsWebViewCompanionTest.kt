package com.nexustools.genericui.ext.pushnotifications.webview

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.pushnotifications.PushEnvironment
import com.nexustools.genericui.ext.pushnotifications.PushMessage
import com.nexustools.genericui.ext.pushnotifications.PushNotificationCategory
import com.nexustools.genericui.ext.pushnotifications.PushNotificationsExtension
import com.nexustools.genericui.ext.pushnotifications.PushNotificationsProvider
import com.nexustools.genericui.ext.pushnotifications.PushProvider
import com.nexustools.genericui.ext.pushnotifications.PushRegistration
import com.nexustools.genericui.ext.pushnotifications.WebPushKeys
import com.nexustools.genericui.ext.serviceworker.ServiceWorkerExtension
import com.nexustools.genericui.ext.serviceworker.webview.ServiceWorkerWebViewExtension
import com.nexustools.genericui.ext.serviceworker.webview.ServiceWorkerWebViewFeaturePlugin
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
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class FakePushProvider(
    var supported: Boolean = true,
    var permission: PermissionStatus = PermissionStatus.PROMPT_REQUIRED
) : PushNotificationsProvider {
    var currentReg: PushRegistration? = null
    var unregisterCount: Int = 0

    override fun isSupported(): Boolean = supported

    override fun permissionStatus(): PermissionStatus = permission

    override suspend fun requestPermissionAndRegister(): PushRegistration {
        if (!supported) {
            throw IllegalStateException("Push unsupported")
        }
        permission = PermissionStatus.GRANTED
        val reg = PushRegistration(
            provider = PushProvider.WEB_PUSH,
            token = "https://push.test/sub/abc123",
            environment = PushEnvironment.PRODUCTION,
            webPushKeys = WebPushKeys(
                p256dh = "SGVsbG8tcDI1NmRo",
                auth = "YXV0aC1rZXk"
            )
        )
        currentReg = reg
        return reg
    }

    override suspend fun getCurrentRegistration(): PushRegistration? = currentReg

    override suspend fun unregister() {
        unregisterCount++
        currentReg = null
    }

    override fun registerCategories(categories: List<PushNotificationCategory>) {}
}

private fun createPushTestRuntime(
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
val pushNotificationsWebViewCompanionSuite: JestSuiteNode = jestSuite("PushNotificationsWebViewCompanionTest") {

    beforeEach {
        PushNotificationsExtension.resetForTesting()
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = true)
        WebViewFeaturePluginRegistry.unregister(PushNotificationsWebViewFeaturePlugin.PLUGIN_ID)
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(PushNotificationsWebViewFeaturePlugin.PLUGIN_ID)
        WebViewFeaturePluginRegistry.unregister(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
        ServiceWorkerExtension.resetForTests()
        PushNotificationsExtension.resetForTesting()
    }

    it("gates Push APIs when capabilities.pushNotifications is false", timeoutMs = 15_000L) {
        PushNotificationsWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(PushNotificationsWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createPushTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_PUSH_NOTIFICATIONS to false
            ),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                "typeof PushManager + '|' + typeof PushSubscription + '|' + typeof PushMessageData"
            ).second
            expect(res).toEqual("undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("exposes Push API cleanly even when ServiceWorker companion is disabled", timeoutMs = 15_000L) {
        PushNotificationsWebViewExtension.register()
        val jsErrors = ArrayList<String>()
        val runtime = createPushTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_SERVICE_WORKER to false,
                WebViewCapabilities.FEATURE_PUSH_NOTIFICATIONS to true
            ),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                """
                (function() {
                  var enc = PushManager.supportedContentEncodings.join(',');
                  var d = new PushMessageData('{"k":42}');
                  return [
                    typeof PushManager,
                    enc,
                    typeof navigator.serviceWorker,
                    d.text(),
                    d.json().k,
                    d.bytes().length
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(res).toEqual("function|aes128gcm,aesgcm|undefined|{\"k\":42}|42|8")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges ServiceWorkerRegistration.pushManager subscribe, getSubscription, permissionState, unsubscribe, and PushEvent to PushNotifications", timeoutMs = 15_000L) {
        val fakeProvider = FakePushProvider(supported = true, permission = PermissionStatus.PROMPT_REQUIRED)
        PushNotificationsExtension.install(fakeProvider)
        // Register PushNotifications BEFORE ServiceWorker to verify order-independent prototype attachment
        PushNotificationsWebViewExtension.register()
        ServiceWorkerWebViewExtension.register()

        val pushPlugin = WebViewFeaturePluginRegistry.find(PushNotificationsWebViewFeaturePlugin.PLUGIN_ID)
            ?: throw AssertionError("Expected PushNotificationsWebViewFeaturePlugin registered")
        val swPlugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)
            ?: throw AssertionError("Expected ServiceWorkerWebViewFeaturePlugin registered")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-push-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        swPlugin.onHostSessionAttached(hostCtx)
        pushPlugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createPushTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_SERVICE_WORKER to true,
                WebViewCapabilities.FEATURE_PUSH_NOTIFICATIONS to true
            ),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            val swScript = """
                self.addEventListener('push', function(evt) {
                  var payload = evt.data ? evt.data.json() : null;
                  clients.matchAll().then(function(list) {
                    if (list.length > 0 && payload) {
                      list[0].postMessage({ pushTitle: payload.title, pushBody: payload.body });
                    }
                  });
                });
            """.trimIndent()
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                WebResourceResult(
                    url = reqUrl,
                    status = 200,
                    statusText = "OK",
                    mimeType = "application/javascript",
                    bytes = swScript.encodeToByteArray()
                )
            }

            runtime.loadHtml("<html><body></body></html>", "https://push.test/app")
            runtime.evaluateJavaScript(
                """
                window.__pushInfo = '';
                window.__pushJson = '';
                window.__receivedPush = '';
                window.__unsubRes = false;

                navigator.serviceWorker.onmessage = function(e) {
                  if (e.data && e.data.pushTitle) {
                    window.__receivedPush = e.data.pushTitle + ':' + e.data.pushBody;
                  }
                };

                navigator.serviceWorker.register('/sw.js').then(function(reg) {
                  window.__reg = reg;
                  var pm = reg.pushManager;
                  return pm.permissionState().then(function(permBefore) {
                    return pm.getSubscription().then(function(subBefore) {
                      return pm.subscribe({ userVisibleOnly: true, applicationServerKey: new Uint8Array([1, 2, 3, 4]) })
                        .then(function(sub) {
                          window.__sub = sub;
                          return pm.permissionState().then(function(permAfter) {
                            return pm.getSubscription().then(function(subAfter) {
                              window.__pushInfo = [
                                pm instanceof PushManager,
                                permBefore,
                                subBefore === null,
                                sub instanceof PushSubscription,
                                sub.options instanceof PushSubscriptionOptions,
                                sub.options.userVisibleOnly,
                                sub.options.applicationServerKey.byteLength,
                                sub.endpoint,
                                sub.getKey('p256dh').byteLength > 0,
                                sub.getKey('auth').byteLength > 0,
                                sub.getKey('unknown') === null,
                                permAfter,
                                subAfter !== null && subAfter.endpoint === sub.endpoint
                              ].join('|');
                              window.__pushJson = JSON.stringify(sub.toJSON());
                            });
                          });
                        });
                    });
                  });
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__pushInfo").second).toEqual(
                "true|prompt|true|true|true|true|4|https://push.test/sub/abc123|true|true|true|granted|true"
            )
            expect(runtime.evaluateJavaScript("window.__pushJson").second?.contains("SGVsbG8tcDI1NmRo") == true).toBe(true)

            // Dispatch incoming PushMessage from host PushNotificationsExtension -> SW PushEvent
            PushNotificationsExtension.dispatchMessage(
                PushMessage(
                    messageId = "m-1",
                    title = "Alert",
                    body = "New Update",
                    data = mapOf("k" to "v"),
                    receivedInForeground = true
                )
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__receivedPush").second).toEqual("Alert:New Update")

            // Unsubscribe forwards to PushNotifications.unregister()
            runtime.evaluateJavaScript(
                """
                window.__sub.unsubscribe().then(function(ok) {
                  window.__unsubRes = ok;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__unsubRes)").second).toEqual("true")
            expect(fakeProvider.unregisterCount).toEqual(1)
            expect(fakeProvider.currentReg).toBeNull()
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            pushPlugin.onHostSessionDetached(hostCtx)
            swPlugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}

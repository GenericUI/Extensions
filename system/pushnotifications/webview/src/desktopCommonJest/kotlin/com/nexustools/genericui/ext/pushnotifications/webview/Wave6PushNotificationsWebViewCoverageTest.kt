package com.nexustools.genericui.ext.pushnotifications.webview

import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.pushnotifications.PushEnvironment
import com.nexustools.genericui.ext.pushnotifications.PushMessage
import com.nexustools.genericui.ext.pushnotifications.PushNotificationCategory
import com.nexustools.genericui.ext.pushnotifications.PushNotificationsExtension
import com.nexustools.genericui.ext.pushnotifications.PushNotificationsProvider
import com.nexustools.genericui.ext.pushnotifications.PushProvider
import com.nexustools.genericui.ext.pushnotifications.PushRegistration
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

private class Wave6FakePushProvider(
    var supported: Boolean = true,
    var permission: PermissionStatus = PermissionStatus.DENIED,
    var throwUnsupportedOnSubscribe: Boolean = false
) : PushNotificationsProvider {
    override fun isSupported(): Boolean = supported
    override fun permissionStatus(): PermissionStatus = permission
    override suspend fun requestPermissionAndRegister(): PushRegistration {
        if (throwUnsupportedOnSubscribe) {
            throw UnsupportedBackendCapabilityException("pushNotifications", "wave6-push")
        }
        return PushRegistration(PushProvider.WEB_PUSH, "https://push.wave6/sub", PushEnvironment.PRODUCTION)
    }
    override suspend fun getCurrentRegistration(): PushRegistration? =
        if (supported) throw IllegalStateException("storage read failed") else null
    override suspend fun unregister() {
        throw IllegalStateException("unregister failed")
    }
    override fun registerCategories(categories: List<PushNotificationCategory>) {}
}

@JestSuite
val wave6PushNotificationsWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave6PushNotificationsWebViewCoverageTest") {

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

    it("covers PushMessageData/PushEvent/illegal constructors, userVisibleOnly rejection, string key, and host error/permission branches", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val fakeProvider = Wave6FakePushProvider(supported = false, permission = PermissionStatus.DENIED)
        PushNotificationsExtension.install(fakeProvider)
        PushNotificationsWebViewExtension.register()
        ServiceWorkerWebViewExtension.register()

        val pushPlugin = WebViewFeaturePluginRegistry.find(PushNotificationsWebViewFeaturePlugin.PLUGIN_ID)!!
        val swPlugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)!!

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-push-wave6",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        swPlugin.onHostSessionAttached(hostCtx)
        pushPlugin.onHostSessionAttached(hostCtx)

        // Unsupported / permission branches
        expect(pushPlugin.handleHostPluginRequest("unknown", null, hostCtx)).toBeNull()
        expect(pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_PERMISSION_STATE, null, hostCtx)?.asString()).toEqual("denied")
        expect(pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_GET_SUBSCRIPTION, null, hostCtx)?.isNull).toBe(true)
        expect(pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_UNSUBSCRIBE, null, hostCtx)?.asBoolean(true)).toBe(false)
        val unsubReply = pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_SUBSCRIBE, null, hostCtx)
        expect(unsubReply?.get("errorName")?.asString()).toEqual("NotSupportedError")

        fakeProvider.supported = true
        fakeProvider.permission = PermissionStatus.PERMANENTLY_DENIED
        expect(pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_PERMISSION_STATE, null, hostCtx)?.asString()).toEqual("denied")
        expect(pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_GET_SUBSCRIPTION, null, hostCtx)?.isNull).toBe(true)
        expect(pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_UNSUBSCRIBE, null, hostCtx)?.asBoolean(true)).toBe(false)

        fakeProvider.throwUnsupportedOnSubscribe = true
        val throwReply = pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_SUBSCRIBE, null, hostCtx)
        expect(throwReply?.get("errorName")?.asString()).toEqual("NotSupportedError")
        fakeProvider.throwUnsupportedOnSubscribe = false

        val jsErrors = ArrayList<String>()
        runtime = WebViewWorkerRuntime(
            initialWidth = 640,
            initialHeight = 480,
            enableJavaScript = true,
            allowFileAccess = false,
            capabilities = WebViewResolvedCapabilities.withOverrides(
                WebViewCapabilities.FEATURE_SERVICE_WORKER to true,
                WebViewCapabilities.FEATURE_PUSH_NOTIFICATIONS to true
            ),
            userAgentOverride = null,
            onConsoleMessage = { _, _, _, _ -> },
            onJavaScriptError = { jsErrors.add(it) },
            onPageFinished = { _, _, _ -> },
            onWebMessageToHost = {},
            onHostBridgeCall = { _, _ -> "{}" },
            njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.engine.resourceLoader.customFetcher = { reqUrl, _ ->
                WebResourceResult(
                    url = reqUrl,
                    status = 200,
                    statusText = "OK",
                    mimeType = "application/javascript",
                    bytes = "self.addEventListener('push', function(e) {});".encodeToByteArray()
                )
            }
            runtime.loadHtml("<html><body></body></html>", "https://push-wave6.test/")
            val jsChecks = runtime.evaluateJavaScript(
                """
                (function() {
                  var emptyData = new PushMessageData();
                  var u8Data = new PushMessageData(new Uint8Array([65, 66]));
                  var abLen = u8Data.arrayBuffer().byteLength;
                  var b = u8Data.blob();
                  var pe1 = new PushEvent('push');
                  var pe2 = new PushEvent('push', { data: new Uint8Array([72, 105]) });
                  pe2.waitUntil(Promise.resolve());

                  var errs = 0;
                  var bad = [
                    function() { PushManager(); },
                    function() { new PushManager(); },
                    function() { PushSubscription(); },
                    function() { new PushSubscription(); },
                    function() { PushSubscriptionOptions(); },
                    function() { new PushSubscriptionOptions(); },
                    function() { PushMessageData(); },
                    function() { PushEvent('push'); }
                  ];
                  for (var i = 0; i < bad.length; i++) {
                    try { bad[i](); } catch (e) { errs++; }
                  }

                  return [
                    emptyData.text(),
                    u8Data.text(),
                    abLen,
                    b.size,
                    pe1.data === null,
                    pe2.data.text(),
                    errs
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(jsChecks).toEqual("|AB|2|2|true|Hi|8")

            // userVisibleOnly: false rejection & base64url applicationServerKey subscription
            runtime.evaluateJavaScript(
                """
                window.__subFail = '';
                window.__subKeyLen = -1;
                window.__winPush = '';
                window.addEventListener('push', function(e) {
                  window.__winPush = e.data ? e.data.json().categoryId : '';
                });
                navigator.serviceWorker.register('/sw.js').then(function(reg) {
                  reg.pushManager.subscribe({ userVisibleOnly: false }).catch(function(err) {
                    window.__subFail = err.name;
                  });
                  reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: 'SGVsbG8' }).then(function(sub) {
                    window.__subKeyLen = sub.options.applicationServerKey.byteLength;
                  });
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__subFail").second).toEqual("NotAllowedError")
            expect(runtime.evaluateJavaScript("String(window.__subKeyLen)").second).toEqual("5")

            // Dispatch PushMessage with categoryId to verify categoryId + window push event
            PushNotificationsExtension.dispatchMessage(
                PushMessage(
                    messageId = "w6-1",
                    title = "T",
                    body = "B",
                    data = mapOf("x" to "1"),
                    receivedInForeground = true,
                    categoryId = "cat-1"
                )
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__winPush").second).toEqual("cat-1")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            pushPlugin.onHostSessionDetached(hostCtx)
            swPlugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}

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

private class Wave14FakePushProvider : PushNotificationsProvider {
    var throwOnSubscribe: Boolean = false
    var currentReg: PushRegistration? = null

    override fun isSupported(): Boolean = true
    override fun permissionStatus(): PermissionStatus = PermissionStatus.GRANTED
    override suspend fun requestPermissionAndRegister(): PushRegistration {
        if (throwOnSubscribe) throw IllegalStateException("Subscribe boom")
        val reg = PushRegistration(
            provider = PushProvider.WEB_PUSH,
            token = "https://push.w14/sub",
            environment = PushEnvironment.PRODUCTION,
            webPushKeys = WebPushKeys(p256dh = "SGVsbG8", auth = "V29ybGQ")
        )
        currentReg = reg
        return reg
    }

    override suspend fun getCurrentRegistration(): PushRegistration? = currentReg
    override suspend fun unregister() {
        currentReg = null
    }
    override fun registerCategories(categories: List<PushNotificationCategory>) {}
}

@JestSuite
val wave14PushWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave14PushWebViewCoverageTest") {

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

    it("covers PushNotificationsWebViewFeaturePlugin lifecycle/errors and NjsPushBridge PushManager/PushSubscription/PushMessageData/PushEvent", timeoutMs = 15_000L) {
        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val fakeProvider = Wave14FakePushProvider()
        PushNotificationsExtension.install(fakeProvider)
        PushNotificationsWebViewExtension.register()
        ServiceWorkerWebViewExtension.register()

        val pushPlugin = WebViewFeaturePluginRegistry.find(PushNotificationsWebViewFeaturePlugin.PLUGIN_ID)!!
        val swPlugin = WebViewFeaturePluginRegistry.find(ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID)!!

        // Dispatch message with no active WebView contexts -> early return
        PushNotificationsExtension.dispatchMessage(
            PushMessage(
                messageId = "no-ctx",
                title = "T",
                body = "B",
                data = emptyMap(),
                receivedInForeground = true
            )
        )

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-14-push",
            config = WebViewConfig(),
            workerEventEmitter = { pId, eName, payload ->
                runtime.dispatchWorkerPluginEvent(pId, eName, payload)
                true
            }
        )
        swPlugin.onHostSessionAttached(hostCtx)
        pushPlugin.onHostSessionAttached(hostCtx)

        // Generic throwable in subscribe -> NotAllowedError
        fakeProvider.throwOnSubscribe = true
        val errReply = pushPlugin.handleHostPluginRequest(PushNotificationsWebViewFeaturePlugin.CMD_SUBSCRIBE, null, hostCtx)
        expect(errReply?.get("errorName")?.asString()).toEqual("NotAllowedError")
        fakeProvider.throwOnSubscribe = false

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
            runtime.loadHtml("<html><body></body></html>", "https://push-w14.test/")

            runtime.evaluateJavaScript(
                """
                window.__w14p = { done: false, err: '', perm: '', initialNull: false, nullKey: false, subJson: '', p256Len: 0, authLen: 0, unknownNull: false, unsubOk: false, bytesLen: 0, jsonVal: 0, evtCancel: false, pushedBytes: '' };
                window.addEventListener('push', function(e) {
                  if (e.data) window.__w14p.pushedBytes = e.data.text();
                });
                var strMsg = new PushMessageData('{"v":42}');
                window.__w14p.bytesLen = strMsg.bytes().length;
                window.__w14p.jsonVal = strMsg.json().v;

                var pe = new PushEvent('push', { data: 'abc' });
                pe.waitUntil(Promise.resolve());
                window.__w14p.evtCancel = (pe.type === 'push' && pe.data.text() === 'abc' && pe.defaultPrevented === false);

                navigator.serviceWorker.register('/sw.js').then(function(reg) {
                  return reg.pushManager.permissionState().then(function(perm) {
                    window.__w14p.perm = perm;
                    return reg.pushManager.getSubscription();
                  }).then(function(curSub) {
                    window.__w14p.initialNull = (curSub === null);
                    return reg.pushManager.subscribe();
                  }).then(function(sub1) {
                    window.__w14p.nullKey = (sub1.options.applicationServerKey === null);
                    return reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: new Uint8Array([1, 2, 3, 4]) });
                  }).then(function(sub2) {
                    window.__w14p.p256Len = sub2.getKey('p256dh').byteLength;
                    window.__w14p.authLen = sub2.getKey('auth').byteLength;
                    window.__w14p.unknownNull = (sub2.getKey('other') === null);
                    window.__w14p.subJson = JSON.stringify(sub2.toJSON());
                    return reg.pushManager.getSubscription().then(function(cur) {
                      if (!cur) throw new Error('Expected active subscription');
                      return sub2.unsubscribe();
                    });
                  }).then(function(unsub) {
                    window.__w14p.unsubOk = unsub;
                    return reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: '!!not-base64!!' });
                  }).then(function() {
                    window.__w14p.done = true;
                  });
                }).catch(function(e) {
                  window.__w14p.err = String(e && (e.stack || e.message || e));
                });
                """.trimIndent()
            )

            repeat(30) {
                runtime.stepPeriodicTick(10f)
                if (runtime.evaluateJavaScript("String(window.__w14p.done)").second == "true") return@repeat
            }

            expect(runtime.evaluateJavaScript("window.__w14p.err").second).toEqual("")
            expect(runtime.evaluateJavaScript("String(window.__w14p.done)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w14p.perm").second).toEqual("granted")
            expect(runtime.evaluateJavaScript("String(window.__w14p.initialNull)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14p.nullKey)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14p.p256Len > 0)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14p.authLen > 0)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14p.unknownNull)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14p.unsubOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14p.bytesLen)").second).toEqual("8")
            expect(runtime.evaluateJavaScript("String(window.__w14p.jsonVal)").second).toEqual("42")
            expect(runtime.evaluateJavaScript("String(window.__w14p.evtCancel)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w14p.subJson").second).toContain("https://push.w14/sub")

            // Dispatch EVT_PUSH_MESSAGE with raw bytes
            runtime.dispatchWorkerPluginEvent(
                PushNotificationsWebViewFeaturePlugin.PLUGIN_ID,
                PushNotificationsWebViewFeaturePlugin.EVT_PUSH_MESSAGE,
                BinaryValue.ofObject(linkedMapOf("bytes" to BinaryValue.ofBytes("raw-w14".encodeToByteArray())))
            )
            runtime.stepPeriodicTick(10f)
            expect(runtime.evaluateJavaScript("window.__w14p.pushedBytes").second).toEqual("raw-w14")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            pushPlugin.onHostSessionDetached(hostCtx)
            swPlugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}

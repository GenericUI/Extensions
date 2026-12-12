package com.nexustools.genericui.ext.notifications.webview

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.notifications.LocalNotification
import com.nexustools.genericui.ext.notifications.LocalNotificationChannel
import com.nexustools.genericui.ext.notifications.NotificationInteractionEvent
import com.nexustools.genericui.ext.notifications.NotificationInteractionKind
import com.nexustools.genericui.ext.notifications.NotificationProvider
import com.nexustools.genericui.ext.notifications.NotificationsExtension
import com.nexustools.genericui.ext.notifications.NotificationsUnsupportedException
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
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

private class W7WebViewNotificationProvider(
    override val isSupported: Boolean = true,
    override val backendTarget: BackendTarget = BackendTarget.Swing,
    var permission: PermissionStatus = PermissionStatus.GRANTED,
    var throwOnRequestPermission: Boolean = false,
    var throwOnShow: Boolean = false,
    var throwOnDismiss: Boolean = false
) : NotificationProvider {
    val shown = mutableListOf<LocalNotification>()
    val dismissed = mutableListOf<String>()
    private val callbacks = linkedMapOf<String, (NotificationInteractionKind, NotificationInteractionEvent) -> Unit>()

    override fun permissionStatus(): PermissionStatus = permission

    override suspend fun requestPermission(): PermissionStatus {
        if (throwOnRequestPermission) {
            throw NotificationsUnsupportedException("test-unsupported")
        }
        return permission
    }

    override fun ensureChannel(channel: LocalNotificationChannel) {}

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        if (throwOnShow) {
            throw IllegalStateException("show-boom")
        }
        shown.add(notification)
        if (onInteraction != null) {
            callbacks[notification.id] = onInteraction
        }
    }

    override fun dismissNotification(notificationId: String) {
        if (throwOnDismiss) {
            throw IllegalStateException("dismiss-boom")
        }
        dismissed.add(notificationId)
        callbacks.remove(notificationId)
    }

    override fun dismissAllNotifications() {
        callbacks.clear()
    }

    fun emitInteraction(notificationId: String, kind: NotificationInteractionKind, actionId: String? = null) {
        val cb = callbacks[notificationId] ?: return
        val notif = shown.lastOrNull { it.id == notificationId }
        cb(
            kind,
            NotificationInteractionEvent(
                notificationId = notificationId,
                actionId = actionId,
                payload = notif?.payload ?: emptyMap()
            )
        )
    }
}

private fun createW7NotificationsTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_NOTIFICATIONS to true),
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
val wave7NotificationsWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave7NotificationsWebViewCoverageTest") {

    beforeEach {
        NotificationsExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(NotificationsWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(NotificationsWebViewFeaturePlugin.PLUGIN_ID)
        NotificationsExtension.resetForTesting()
    }

    it("covers NjsNotificationBridge call-without-new, EventTarget options/once/remove/dispatch, primitive data, and host exception handling", timeoutMs = 30_000L) {
        val provider = W7WebViewNotificationProvider(permission = PermissionStatus.GRANTED)
        NotificationsExtension.installProviderOverrideForTests(provider)
        NotificationsWebViewExtension.register()

        val plugin = WebViewFeaturePluginRegistry.find(NotificationsWebViewFeaturePlugin.PLUGIN_ID)
            ?: throw AssertionError("Expected NotificationsWebViewFeaturePlugin registered")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "w7-wv-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        var throwHostShow = false
        var throwHostClose = false
        val jsErrors = ArrayList<String>()
        runtime = createW7NotificationsTestRuntime(
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                if (throwHostShow && command == NotificationsWebViewFeaturePlugin.CMD_SHOW) {
                    throw IllegalStateException("host-ipc-show-fail")
                }
                if (throwHostClose && command == NotificationsWebViewFeaturePlugin.CMD_CLOSE) {
                    throw IllegalStateException("host-ipc-close-fail")
                }
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html><body><script>
                  window.__fnNames = [
                    Notification.name,
                    Notification.requestPermission.name,
                    Notification.prototype.close.name,
                    Notification.prototype.addEventListener.name,
                    Notification.prototype.removeEventListener.name,
                    Notification.prototype.dispatchEvent.name
                  ].join('|');

                  window.__callWithoutNewErr = false;
                  try {
                    Notification('DirectCall');
                  } catch (e) {
                    window.__callWithoutNewErr = (e.name === 'TypeError');
                  }

                  window.__log = [];
                  window.__n = new Notification('Alpha', {
                    dir: 'invalid-dir',
                    tag: 't-alpha',
                    data: 'primitive-string-data'
                  });
                  var onceFn = function(e) { window.__log.push('once:' + e.type); };
                  var capFn = function(e) { window.__log.push('cap:' + e.type); };
                  var remFn = function(e) { window.__log.push('rem:' + e.type); };
                  var abortedSig = { aborted: true };
                  var liveSig = {
                    aborted: false,
                    _cb: null,
                    addEventListener: function(t, cb) { if (t === 'abort') this._cb = cb; }
                  };
                  var sigFn = function(e) { window.__log.push('sig:' + e.type); };

                  window.__n.addEventListener('ping', onceFn, { once: true, capture: true });
                  window.__n.addEventListener('ping', capFn, true);
                  window.__n.addEventListener('ping', remFn, { capture: true });
                  window.__n.addEventListener('ping', function() { window.__log.push('aborted'); }, { signal: abortedSig });
                  window.__n.addEventListener('ping', sigFn, { signal: liveSig });
                  window.__n.removeEventListener('ping', remFn, { capture: true });
                  window.__n.removeEventListener('ping', remFn, false);

                  var mkEv = function(t) { return (typeof Event === 'function') ? new Event(t) : { type: t }; };
                  window.__dispatchInvalid = window.__n.dispatchEvent(null);
                  window.__dispatchOk = window.__n.dispatchEvent(mkEv('ping'));
                  // Second dispatch: onceFn should not fire; abort signal then third dispatch: sigFn should not fire
                  if (liveSig._cb) liveSig._cb();
                  window.__n.removeEventListener('ping', capFn, true);
                  window.__n.dispatchEvent(mkEv('ping'));

                  window.__closedEvt = false;
                  window.__n.addEventListener('close', function() { window.__closedEvt = true; });
                </script></body></html>
            """.trimIndent()
            runtime.loadHtml(html, "https://notif-w7.test/")
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__fnNames").second).toEqual(
                "Notification|requestPermission|close|addEventListener|removeEventListener|dispatchEvent"
            )
            expect(runtime.evaluateJavaScript("String(window.__callWithoutNewErr)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__n.dir").second).toEqual("auto")
            expect(runtime.evaluateJavaScript("String(window.__dispatchInvalid)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("String(window.__dispatchOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__log.join(',')").second).toEqual("once:ping,cap:ping,sig:ping")
            expect(provider.shown.size).toEqual(1)
            expect(provider.shown[0].payload["value"]).toEqual("primitive-string-data")

            // Host DISMISSED event triggers EVT_CLOSE -> onclose in JS without throwing
            val firstId = provider.shown[0].id
            provider.emitInteraction(firstId, NotificationInteractionKind.DISMISSED)
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__closedEvt)").second).toEqual("true")

            // Host IPC exceptions during show (with tag cleanup) and close are caught safely
            throwHostShow = true
            runtime.evaluateJavaScript(
                """
                window.__ipcErr = false;
                var nErr = new Notification('FailShow', { tag: 'err-tag' });
                nErr.onerror = function() { window.__ipcErr = true; };
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__ipcErr)").second).toEqual("true")

            throwHostShow = false
            throwHostClose = true
            runtime.evaluateJavaScript(
                """
                var nClose = new Notification('CloseThrow', { body: 'x' });
                nClose.close();
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers NotificationsWebViewFeaturePlugin error branches, unsupported provider, and DISMISSED host callbacks", timeoutMs = 30_000L) {
        val plugin = NotificationsWebViewFeaturePlugin()
        val emitted = mutableListOf<Triple<String, String, BinaryValue?>>()
        val hostCtx = WebViewHostPluginContext(
            webViewId = "w7-plugin-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                emitted.add(Triple(pluginId, eventName, payload))
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        // Unknown requestId -> null
        expect(plugin.handleHostPluginRequest("unknownCmd", null, hostCtx)).toBe(null)

        // Unsupported provider branch
        val unsupportedProvider = W7WebViewNotificationProvider(isSupported = false)
        NotificationsExtension.installProviderOverrideForTests(unsupportedProvider)
        expect(plugin.handleHostPluginRequest(NotificationsWebViewFeaturePlugin.CMD_PERMISSION, null, hostCtx)?.asString()).toEqual("denied")
        expect(plugin.handleHostPluginRequest(NotificationsWebViewFeaturePlugin.CMD_REQUEST_PERMISSION, null, hostCtx)?.asString()).toEqual("denied")
        val unsupShow = plugin.handleHostPluginRequest(
            NotificationsWebViewFeaturePlugin.CMD_SHOW,
            BinaryValue.ofObject(mapOf("id" to BinaryValue.ofString("n-unsup"), "title" to BinaryValue.ofString("T"))),
            hostCtx
        )
        expect(unsupShow?.get("ok")?.asBoolean(true)).toBe(false)
        expect(plugin.handleHostPluginRequest(
            NotificationsWebViewFeaturePlugin.CMD_CLOSE,
            BinaryValue.ofObject(mapOf("id" to BinaryValue.ofString("n-unsup"))),
            hostCtx
        )?.asBoolean(false)).toBe(true)

        // Missing/blank id in show and close
        val supportedProvider = W7WebViewNotificationProvider(
            isSupported = true,
            permission = PermissionStatus.PERMANENTLY_DENIED,
            throwOnRequestPermission = true
        )
        NotificationsExtension.installProviderOverrideForTests(supportedProvider)
        expect(plugin.handleHostPluginRequest(NotificationsWebViewFeaturePlugin.CMD_PERMISSION, null, hostCtx)?.asString()).toEqual("denied")
        expect(plugin.handleHostPluginRequest(NotificationsWebViewFeaturePlugin.CMD_REQUEST_PERMISSION, null, hostCtx)?.asString()).toEqual("denied")
        expect(plugin.handleHostPluginRequest(NotificationsWebViewFeaturePlugin.CMD_SHOW, null, hostCtx)?.get("ok")?.asBoolean(true)).toBe(false)
        expect(plugin.handleHostPluginRequest(
            NotificationsWebViewFeaturePlugin.CMD_SHOW,
            BinaryValue.ofObject(mapOf("id" to BinaryValue.ofString("   "))),
            hostCtx
        )?.get("ok")?.asBoolean(true)).toBe(false)
        expect(plugin.handleHostPluginRequest(NotificationsWebViewFeaturePlugin.CMD_CLOSE, null, hostCtx)?.asBoolean(true)).toBe(false)

        // NOT_APPLICABLE permission mapping
        supportedProvider.permission = PermissionStatus.NOT_APPLICABLE
        expect(plugin.handleHostPluginRequest(NotificationsWebViewFeaturePlugin.CMD_PERMISSION, null, hostCtx)?.asString()).toEqual("denied")

        // Granted + throwOnShow catches exception and cleans up tracking maps
        supportedProvider.permission = PermissionStatus.GRANTED
        supportedProvider.throwOnShow = true
        val showFail = plugin.handleHostPluginRequest(
            NotificationsWebViewFeaturePlugin.CMD_SHOW,
            BinaryValue.ofObject(mapOf("id" to BinaryValue.ofString("n-boom"), "tag" to BinaryValue.ofString("boom-tag"))),
            hostCtx
        )
        expect(showFail?.get("ok")?.asBoolean(true)).toBe(false)
        expect(showFail?.get("error")?.asString()).toEqual("show-boom")

        // Normal show + throwOnDismiss during tag replacement and close + DISMISSED callback
        supportedProvider.throwOnShow = false
        supportedProvider.throwOnDismiss = true
        val showOk1 = plugin.handleHostPluginRequest(
            NotificationsWebViewFeaturePlugin.CMD_SHOW,
            BinaryValue.ofObject(mapOf("id" to BinaryValue.ofString("n-1"), "tag" to BinaryValue.ofString("t1"), "title" to BinaryValue.ofString("One"))),
            hostCtx
        )
        expect(showOk1?.get("ok")?.asBoolean(false)).toBe(true)

        // Replace tag t1 while throwOnDismiss = true (swallowed)
        val showOk2 = plugin.handleHostPluginRequest(
            NotificationsWebViewFeaturePlugin.CMD_SHOW,
            BinaryValue.ofObject(mapOf("id" to BinaryValue.ofString("n-2"), "tag" to BinaryValue.ofString("t1"), "title" to BinaryValue.ofString("Two"))),
            hostCtx
        )
        expect(showOk2?.get("ok")?.asBoolean(false)).toBe(true)

        // DISMISSED interaction callback emits EVT_CLOSE
        supportedProvider.emitInteraction("n-2", NotificationInteractionKind.DISMISSED)
        expect(emitted.any { it.second == NotificationsWebViewFeaturePlugin.EVT_CLOSE && it.third?.get("id")?.asString() == "n-2" }).toBe(true)

        // handleClose with throwOnDismiss = true still returns true
        expect(plugin.handleHostPluginRequest(
            NotificationsWebViewFeaturePlugin.CMD_CLOSE,
            BinaryValue.ofObject(mapOf("id" to BinaryValue.ofString("n-2"))),
            hostCtx
        )?.asBoolean(false)).toBe(true)

        plugin.onHostSessionDetached(hostCtx)
    }
}

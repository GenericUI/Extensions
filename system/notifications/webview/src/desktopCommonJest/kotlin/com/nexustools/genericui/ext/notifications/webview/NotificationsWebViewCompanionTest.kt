package com.nexustools.genericui.ext.notifications.webview

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
import com.nexustools.genericui.ext.notifications.LocalNotification
import com.nexustools.genericui.ext.notifications.LocalNotificationChannel
import com.nexustools.genericui.ext.notifications.NotificationInteractionEvent
import com.nexustools.genericui.ext.notifications.NotificationInteractionKind
import com.nexustools.genericui.ext.notifications.NotificationProvider
import com.nexustools.genericui.ext.notifications.NotificationsExtension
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

private class MockWebViewNotificationProvider(
    override val isSupported: Boolean = true,
    override val backendTarget: BackendTarget = BackendTarget.Swing,
    var permission: PermissionStatus = PermissionStatus.PROMPT_REQUIRED,
    var permissionAfterRequest: PermissionStatus = PermissionStatus.GRANTED
) : NotificationProvider {
    val shown = mutableListOf<LocalNotification>()
    val dismissed = mutableListOf<String>()
    private val callbacks = linkedMapOf<String, (NotificationInteractionKind, NotificationInteractionEvent) -> Unit>()

    override fun permissionStatus(): PermissionStatus = permission

    override suspend fun requestPermission(): PermissionStatus {
        permission = permissionAfterRequest
        return permission
    }

    override fun ensureChannel(channel: LocalNotificationChannel) {}

    override fun showNotification(
        notification: LocalNotification,
        onInteraction: ((NotificationInteractionKind, NotificationInteractionEvent) -> Unit)?
    ) {
        shown.add(notification)
        if (onInteraction != null) {
            callbacks[notification.id] = onInteraction
        }
    }

    override fun dismissNotification(notificationId: String) {
        dismissed.add(notificationId)
        callbacks.remove(notificationId)
    }

    override fun dismissAllNotifications() {
        callbacks.clear()
    }

    fun emitClick(notificationId: String, actionId: String? = null) {
        val cb = callbacks[notificationId] ?: return
        val notif = shown.lastOrNull { it.id == notificationId }
        val kind = if (actionId != null) NotificationInteractionKind.ACTION else NotificationInteractionKind.CLICKED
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

private fun createNotificationsTestRuntime(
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
val notificationsWebViewCompanionSuite: JestSuiteNode = jestSuite("NotificationsWebViewCompanionTest") {

    beforeEach {
        NotificationsExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(NotificationsWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(NotificationsWebViewFeaturePlugin.PLUGIN_ID)
        NotificationsExtension.resetForTesting()
    }

    it("gates window.Notification when capabilities.notifications is false", timeoutMs = 30_000L) {
        NotificationsWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(NotificationsWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createNotificationsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_NOTIFICATIONS to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript("typeof Notification + '|' + typeof window.Notification").second
            expect(res).toEqual("undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges W3C window.Notification to host Notifications over IPC including permissions, events, tag replacement, and session detach", timeoutMs = 30_000L) {
        val provider = MockWebViewNotificationProvider(
            permission = PermissionStatus.PROMPT_REQUIRED,
            permissionAfterRequest = PermissionStatus.GRANTED
        )
        NotificationsExtension.installProviderOverrideForTests(provider)
        NotificationsWebViewExtension.register()

        val plugin = WebViewFeaturePluginRegistry.find(NotificationsWebViewFeaturePlugin.PLUGIN_ID)
            ?: throw AssertionError("Expected NotificationsWebViewFeaturePlugin registered")

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-notif-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createNotificationsTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_NOTIFICATIONS to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            val html = """
                <!DOCTYPE html>
                <html>
                <body>
                  <script>
                    window.__initialPerm = Notification.permission;
                    window.__maxActions = Notification.maxActions;
                    window.__missingTitleTypeError = false;
                    try {
                      new Notification();
                    } catch (e) {
                      window.__missingTitleTypeError = (e.name === 'TypeError');
                    }

                    window.__cbPerm = '';
                    window.__promisePerm = '';
                    Notification.requestPermission(function(p) {
                      window.__cbPerm = p;
                    }).then(function(p) {
                      window.__promisePerm = p;
                    });
                  </script>
                </body>
                </html>
            """.trimIndent()
            runtime.loadHtml(html, "https://notif.test/")
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__initialPerm").second).toEqual("default")
            expect(runtime.evaluateJavaScript("String(window.__maxActions > 0)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__missingTitleTypeError)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__cbPerm").second).toEqual("granted")
            expect(runtime.evaluateJavaScript("window.__promisePerm").second).toEqual("granted")
            expect(runtime.evaluateJavaScript("Notification.permission").second).toEqual("granted")

            // Show notification with full options + EventTarget inheritance + show/click/close listeners
            runtime.evaluateJavaScript(
                """
                window.__events = [];
                window.__n1 = new Notification('Deploy Complete', {
                  body: 'v2.0 is live',
                  dir: 'ltr',
                  lang: 'en-US',
                  tag: 'deploy',
                  icon: 'https://notif.test/icon.png',
                  badge: 'https://notif.test/badge.png',
                  silent: true,
                  requireInteraction: true,
                  renotify: true,
                  timestamp: 1700000000000,
                  data: { env: 'prod' },
                  actions: [{ action: 'open', title: 'Open', icon: 'https://notif.test/open.png' }]
                });
                window.__protoOk = (window.__n1 instanceof Notification) && (window.__n1 instanceof EventTarget);
                window.__propsOk = window.__n1.title === 'Deploy Complete' &&
                  window.__n1.body === 'v2.0 is live' &&
                  window.__n1.dir === 'ltr' &&
                  window.__n1.lang === 'en-US' &&
                  window.__n1.tag === 'deploy' &&
                  window.__n1.silent === true &&
                  window.__n1.requireInteraction === true &&
                  window.__n1.renotify === true &&
                  window.__n1.timestamp === 1700000000000 &&
                  window.__n1.data.env === 'prod' &&
                  window.__n1.actions.length === 1 &&
                  window.__n1.actions[0].action === 'open';
                window.__n1.onshow = function() { window.__events.push('onshow'); };
                window.__n1.addEventListener('show', function() { window.__events.push('add:show'); });
                window.__n1.onclick = function() { window.__events.push('onclick'); };
                window.__n1.addEventListener('click', function(e) { window.__events.push('add:click:' + (e.action || '')); });
                window.__n1.onclose = function() { window.__events.push('n1:onclose'); };
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("String(window.__protoOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__propsOk)").second).toEqual("true")
            expect(provider.shown.size).toEqual(1)
            val firstHostNotif = provider.shown[0]
            expect(firstHostNotif.title).toEqual("Deploy Complete")
            expect(firstHostNotif.body).toEqual("v2.0 is live")
            expect(firstHostNotif.tag).toEqual("deploy")
            expect(firstHostNotif.silent).toBe(true)
            expect(firstHostNotif.requireInteraction).toBe(true)
            expect(firstHostNotif.renotify).toBe(true)
            expect(firstHostNotif.timestampEpochMs).toEqual(1700000000000L)
            expect(firstHostNotif.payload["env"]).toEqual("prod")
            expect(firstHostNotif.actions.single().id).toEqual("open")

            // Host click event -> worker onclick + addEventListener('click')
            provider.emitClick(firstHostNotif.id, actionId = "open")
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__events.join(',')").second).toEqual(
                "add:show,onshow,add:click:open,onclick"
            )

            // Same-tag replacement closes n1 and shows n2
            runtime.evaluateJavaScript(
                """
                window.__n2 = new Notification('Deploy v2', { body: 'Updated', tag: 'deploy' });
                window.__n2.onclose = function() { window.__events.push('n2:onclose'); };
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(provider.shown.size).toEqual(2)
            expect(provider.dismissed).toEqual(listOf(firstHostNotif.id))
            expect(runtime.evaluateJavaScript("window.__events.indexOf('n1:onclose') >= 0").second).toEqual("true")

            // Explicit close() on n2 -> host dismiss + n2:onclose
            runtime.evaluateJavaScript("window.__n2.close();")
            runtime.stepPeriodicTick(5f)
            expect(provider.dismissed).toEqual(listOf(firstHostNotif.id, provider.shown[1].id))
            expect(runtime.evaluateJavaScript("window.__events.indexOf('n2:onclose') >= 0").second).toEqual("true")

            // Session detach prevents further host interaction callbacks from emitting to worker
            runtime.evaluateJavaScript(
                """
                window.__n3 = new Notification('Detached Test', { body: 'Check' });
                window.__n3Clicks = 0;
                window.__n3.onclick = function() { window.__n3Clicks++; };
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            val thirdId = provider.shown[2].id
            plugin.onHostSessionDetached(hostCtx)
            provider.emitClick(thirdId)
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__n3Clicks)").second).toEqual("0")

            // Denied permission -> fires onerror instead of onshow
            plugin.onHostSessionAttached(hostCtx)
            provider.permission = PermissionStatus.DENIED
            runtime.evaluateJavaScript(
                """
                window.__deniedErr = false;
                window.__nDenied = new Notification('Blocked', { body: 'Nope' });
                window.__nDenied.onerror = function() { window.__deniedErr = true; };
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__deniedErr)").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}

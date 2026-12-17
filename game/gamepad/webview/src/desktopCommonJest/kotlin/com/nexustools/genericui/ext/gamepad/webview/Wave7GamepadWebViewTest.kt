package com.nexustools.genericui.ext.gamepad.webview

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.gamepad.ControllerHardwareProfile
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.gamepad.GamepadManager
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private fun w7GamepadRuntime(
    capabilities: WebViewResolvedCapabilities,
    consoleLogs: MutableList<String>,
    jsErrors: MutableList<String>,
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
        onConsoleMessage = { level, msg, _, _ -> consoleLogs.add("$level:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val wave7GamepadWebViewSuite: JestSuiteNode = jestSuite("Wave7GamepadWebViewTest") {

    beforeEach {
        GamepadManager.shared.clearSyntheticControllers()
        GamepadManager.shared.pollAll()
        WebViewFeaturePluginRegistry.unregister(GamepadWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(GamepadWebViewFeaturePlugin.PLUGIN_ID)
        GamepadManager.shared.clearSyntheticControllers()
        GamepadManager.shared.pollAll()
    }

    it("covers GamepadEvent/illegal constructors, reset, invalid-state rumble, async connect, event-driven sync, and plugin lifecycle", timeoutMs = 15_000L) {
        val manager = GamepadManager()
        val plugin = GamepadWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        val consoleLogs = ArrayList<String>()
        val jsErrors = ArrayList<String>()
        var failNextPoll = false

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx1 = WebViewHostPluginContext(
            webViewId = "wv-w7-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        val hostCtx2 = WebViewHostPluginContext(
            webViewId = "wv-w7-2",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )

        // Attaching two sessions covers connectionListenerInstalled == true branch
        plugin.onHostSessionAttached(hostCtx1)
        plugin.onHostSessionAttached(hostCtx2)
        expect(plugin.handleHostPluginRequest("unknown.cmd", null, hostCtx1)).toBeNull()

        runtime = w7GamepadRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_GAMEPAD to true),
            consoleLogs = consoleLogs,
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                if (failNextPoll && command == GamepadWebViewFeaturePlugin.CMD_POLL) {
                    throw IllegalStateException("simulated host poll failure")
                }
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx1)
            }
        )

        try {
            // Event-driven bridge registers no background polling timers.
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__asyncEvents = [];
                  window.addEventListener('gamepadconnected', function(e) {
                    window.__asyncEvents.push('connected:' + e.gamepad.index);
                  });
                </script></body></html>
                """.trimIndent(),
                "https://gamepad.w7.test/"
            )

            // Test constructor errors, GamepadEvent construction & methods, and function names
            val ctorRes = runtime.evaluateJavaScript(
                """
                (function() {
                  var out = [];
                  try { Gamepad(); out.push('noerr'); } catch (e) { out.push(e.name); }
                  try { new Gamepad(); out.push('noerr'); } catch (e) { out.push(e.name); }
                  try { GamepadButton(); out.push('noerr'); } catch (e) { out.push(e.name); }
                  try { new GamepadButton(); out.push('noerr'); } catch (e) { out.push(e.name); }
                  try { GamepadHapticActuator(); out.push('noerr'); } catch (e) { out.push(e.name); }
                  try { new GamepadHapticActuator(); out.push('noerr'); } catch (e) { out.push(e.name); }
                  try { GamepadEvent('gamepadconnected'); out.push('noerr'); } catch (e) { out.push(e.name); }
                  try { new GamepadEvent(); out.push('noerr'); } catch (e) { out.push(e.name); }
                  var evt0 = new GamepadEvent('gamepadconnected');
                  evt0.preventDefault();
                  var evt1 = new GamepadEvent('gamepadconnected', { bubbles: true, cancelable: true, composed: true });
                  evt1.preventDefault();
                  evt1.stopPropagation();
                  evt1.stopImmediatePropagation();
                  out.push(Gamepad.name);
                  out.push(GamepadButton.name);
                  out.push(GamepadHapticActuator.name);
                  out.push(GamepadEvent.name);
                  out.push(navigator.getGamepads.name);
                  out.push(evt0.defaultPrevented);
                  out.push(evt1.defaultPrevented);
                  out.push(evt1.bubbles);
                  out.push(evt1.composed);
                  out.push(evt1.gamepad === null);
                  return out.join('|');
                })();
                """.trimIndent()
            ).second
            expect(ctorRes).toEqual(
                "TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|Gamepad|GamepadButton|GamepadHapticActuator|GamepadEvent|getGamepads|false|true|true|true|true"
            )

            // Connect synthetic controller WITHOUT pollHostAndEmit; navigator.getGamepads() dispatches async microtask
            manager.setSyntheticController(
                GamepadFrameSnapshot(
                    playerIndex = 1,
                    connected = true,
                    deviceId = "pad-1",
                    deviceName = "",
                    vendorId = 0,
                    productId = 0,
                    profile = ControllerHardwareProfile.XBOX_ONE_SERIES
                )
            )
            expect(runtime.evaluateJavaScript("navigator.getGamepads()[1].connected").second).toEqual("true")
            runtime.stepPeriodicTick(20f)
            expect(runtime.evaluateJavaScript("window.__asyncEvents.join(',')").second).toEqual("connected:1")

            // Test actuator reset() and invalid-state after disconnect
            runtime.evaluateJavaScript(
                """
                window.__resetRes = '';
                window.__invalidStateRes = '';
                window.__pad1 = navigator.getGamepads()[1];
                window.__pad1.vibrationActuator.reset().then(function(r) { window.__resetRes = r; });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__resetRes").second).toEqual("complete")

            manager.clearSyntheticController(1)
            plugin.pollHostAndEmit()
            runtime.evaluateJavaScript(
                """
                window.__pad1.vibrationActuator.playEffect('dual-rumble', {
                  duration: 100,
                  strongMagnitude: 0.5,
                  weakMagnitude: 0.5
                }).then(function(r) { window.__invalidStateRes = r; });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__invalidStateRes").second).toEqual("invalid-state")

            // Simulate host request failure caught in pollAndSync
            failNextPoll = true
            runtime.evaluateJavaScript("navigator.getGamepads();")
            failNextPoll = false
            expect(consoleLogs.any { it.contains("Gamepad poll host request failed") }).toBe(true)

            // Document disposal resets bridge cleanly without starting background polling timers.
            plugin.onDocumentDisposed(runtime.engine)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx2)
            plugin.onHostSessionDetached(hostCtx1)
            runtime.dispose()
        }
    }
}

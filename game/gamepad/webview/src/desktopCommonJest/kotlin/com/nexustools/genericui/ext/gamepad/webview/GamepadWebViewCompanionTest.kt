package com.nexustools.genericui.ext.gamepad.webview

import com.nexustools.knode.gamepad.ControllerHardwareProfile
import com.nexustools.knode.gamepad.GamepadAxis2D
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.gamepad.GamepadManager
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

private fun createGamepadTestRuntime(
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
val gamepadWebViewCompanionSuite: JestSuiteNode = jestSuite("GamepadWebViewCompanionTest") {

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

    it("gates Gamepad APIs when capabilities.gamepad is false", timeoutMs = 15_000L) {
        GamepadWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(GamepadWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createGamepadTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_GAMEPAD to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                "typeof Gamepad + '|' + typeof GamepadButton + '|' + typeof GamepadEvent + '|' + typeof navigator.getGamepads"
            ).second
            expect(res).toEqual("undefined|undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges navigator.getGamepads, GamepadEvent connect/disconnect, axes/buttons, and dual-rumble haptic effect to GamepadManager", timeoutMs = 15_000L) {
        val manager = GamepadManager()
        val plugin = GamepadWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-gamepad-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createGamepadTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_GAMEPAD to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__padEvents = [];
                  window.addEventListener('gamepadconnected', function(e) {
                    window.__padEvents.push('connected:' + e.gamepad.index + ':' + e.gamepad.connected + ':' + (e instanceof GamepadEvent));
                  });
                  window.ongamepaddisconnected = function(e) {
                    window.__padEvents.push('disconnected:' + e.gamepad.index + ':' + e.gamepad.connected);
                  };
                </script></body></html>
                """.trimIndent(),
                "https://gamepad.test/"
            )

            // Initially 4 null slots
            expect(
                runtime.evaluateJavaScript(
                    "var g0 = navigator.getGamepads(); g0.length + '|' + (g0[0] === null)"
                ).second
            ).toEqual("4|true")

            // Connect synthetic Xbox controller on player 0
            manager.setSyntheticController(
                GamepadFrameSnapshot(
                    playerIndex = 0,
                    connected = true,
                    deviceId = "xbox-0",
                    deviceName = "Xbox Series X Controller",
                    vendorId = 0x045E,
                    productId = 0x0B12,
                    profile = ControllerHardwareProfile.XBOX_ONE_SERIES,
                    pressedButtonsMask = GamepadButton.A.bitMask or GamepadButton.RIGHT_TRIGGER_BUTTON.bitMask,
                    leftStick = GamepadAxis2D(0.5f, 0.75f),
                    rightStick = GamepadAxis2D(-0.25f, -0.5f),
                    leftTrigger = 0.2f,
                    rightTrigger = 0.85f
                )
            )
            plugin.pollHostAndEmit()

            val inspectRes = runtime.evaluateJavaScript(
                """
                (function() {
                  var pads = navigator.getGamepads();
                  var p = pads[0];
                  return [
                    p instanceof Gamepad,
                    p.buttons[0] instanceof GamepadButton,
                    p.index,
                    p.connected,
                    p.mapping,
                    p.id.indexOf('Xbox Series X Controller') >= 0,
                    p.buttons[0].pressed,
                    p.buttons[0].value,
                    p.buttons[1].pressed,
                    p.buttons[7].pressed,
                    Math.round(p.buttons[7].value * 100),
                    Math.round(p.axes[0] * 100),
                    Math.round(p.axes[1] * 100),
                    Math.round(p.axes[2] * 100),
                    Math.round(p.axes[3] * 100),
                    p.vibrationActuator.type
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(inspectRes).toEqual("true|true|0|true|standard|true|true|1|false|true|85|50|-75|-25|50|dual-rumble")
            expect(runtime.evaluateJavaScript("window.__padEvents.join(',')").second).toEqual(
                "connected:0:true:true"
            )

            // Play dual-rumble haptic effect and test invalid effect rejection
            runtime.evaluateJavaScript(
                """
                window.__rumbleRes = '';
                window.__badRumbleErr = '';
                var pad = navigator.getGamepads()[0];
                pad.vibrationActuator.playEffect('dual-rumble', {
                  duration: 200,
                  strongMagnitude: 0.7,
                  weakMagnitude: 0.4
                }).then(function(r) { window.__rumbleRes = r; });
                pad.vibrationActuator.playEffect('unsupported-effect', {}).catch(function(e) {
                  window.__badRumbleErr = e.name;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__rumbleRes").second).toEqual("complete")
            expect(runtime.evaluateJavaScript("window.__badRumbleErr").second).toEqual("TypeError")

            // Disconnect controller -> emits gamepaddisconnected and clears slot
            manager.clearSyntheticController(0)
            plugin.pollHostAndEmit()
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("navigator.getGamepads()[0] === null").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__padEvents.join(',')").second).toEqual(
                "connected:0:true:true,disconnected:0:false"
            )
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}

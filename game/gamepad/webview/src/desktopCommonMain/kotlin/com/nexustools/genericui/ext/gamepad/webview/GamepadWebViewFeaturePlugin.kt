@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.gamepad.webview

import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.knode.gamepad.GamepadManager
import com.nexustools.knode.gamepad.GamepadRumbleRequest
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import kotlin.concurrent.atomics.AtomicInt

/**
 * [WebViewFeaturePlugin] (`genericui.gamepad`) bridging W3C Gamepad API (`navigator.getGamepads()`,
 * `Gamepad`, `GamepadButton`, `GamepadEvent`, `gamepadconnected`/`gamepaddisconnected`, and
 * `vibrationActuator.playEffect("dual-rumble", ...)`) to [GamepadManager].
 */
class GamepadWebViewFeaturePlugin(
    private val gamepadManager: GamepadManager = GamepadManager.shared
) : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_GAMEPAD
    override val defaultEnabled: Boolean = false

    private val lock = AtomicInt(0)
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsGamepadBridge>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsGamepadBridge>()
    private var connectionListenerInstalled = false

    private inline fun <T> withLock(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {
            // Brief spin protecting host session and bridge maps across IPC threads.
        }
        return try {
            block()
        } finally {
            lock.store(0)
        }
    }

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsGamepadBridge(context)
        withLock {
            bridgesByRuntime[context.runtime] = bridge
            bridgesByEngine[context.engine] = bridge
        }
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        bridge.ensurePollingTimerForCurrentDocument()
        return bridge.hasPendingAsyncWork()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        val bridge = withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        val needListener = withLock {
            activeContextsByWebView[context.webViewId] = context
            if (!connectionListenerInstalled) {
                connectionListenerInstalled = true
                true
            } else {
                false
            }
        }
        if (needListener) {
            gamepadManager.addConnectionListener(
                onConnect = { _, _ -> broadcastSnapshotsToAttachedSessions() },
                onDisconnect = { _, _ -> broadcastSnapshotsToAttachedSessions() }
            )
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_POLL -> handlePoll()
        CMD_RUMBLE -> handleRumble(payload)
        else -> null
    }

    /**
     * Polls [GamepadManager.pollAll] on the host and emits updated snapshots to all attached
     * WebView worker sessions so `gamepadconnected`/`gamepaddisconnected` events fire proactively.
     */
    fun pollHostAndEmit(): BinaryValue {
        val encoded = handlePoll()
        val contexts = withLock { activeContextsByWebView.values.toList() }
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_SNAPSHOTS, encoded)
        }
        return encoded
    }

    private fun broadcastSnapshotsToAttachedSessions() {
        val contexts = withLock { activeContextsByWebView.values.toList() }
        if (contexts.isEmpty()) return
        val encoded = encodeSnapshots(
            (0 until GamepadManager.MAX_PLAYERS).map { gamepadManager.snapshot(it) }
        )
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_SNAPSHOTS, encoded)
        }
    }

    private fun handlePoll(): BinaryValue {
        val snapshots = gamepadManager.pollAll()
        return encodeSnapshots(snapshots)
    }

    private fun handleRumble(payload: BinaryValue?): BinaryValue {
        val index = payload?.get("index")?.asInt() ?: return BinaryValue.ofBoolean(false)
        val stop = payload["stop"]?.asBoolean(false) == true
        val req = if (stop) {
            GamepadRumbleRequest.STOP
        } else {
            GamepadRumbleRequest(
                lowFrequency = (payload["strongMagnitude"]?.asDouble() ?: 0.0).toFloat(),
                highFrequency = (payload["weakMagnitude"]?.asDouble() ?: 0.0).toFloat(),
                leftTrigger = (payload["leftTrigger"]?.asDouble() ?: 0.0).toFloat(),
                rightTrigger = (payload["rightTrigger"]?.asDouble() ?: 0.0).toFloat(),
                durationMs = (payload["duration"]?.asInt() ?: 0).coerceIn(0, 60_000)
            )
        }
        val accepted = gamepadManager.setRumble(index, req)
        return BinaryValue.ofBoolean(accepted)
    }

    private fun encodeSnapshots(snapshots: List<GamepadFrameSnapshot>): BinaryValue {
        val items = snapshots.map { snap ->
            val buttons = (0 until GamepadButton.STANDARD_BUTTON_COUNT).map { btnIdx ->
                val btn = GamepadButton.entries[btnIdx]
                val pressed = snap.connected && snap.isButtonDown(btn)
                val value = when {
                    !snap.connected -> 0.0
                    btn == GamepadButton.LEFT_TRIGGER_BUTTON -> snap.leftTrigger.toDouble().coerceIn(0.0, 1.0)
                    btn == GamepadButton.RIGHT_TRIGGER_BUTTON -> snap.rightTrigger.toDouble().coerceIn(0.0, 1.0)
                    pressed -> 1.0
                    else -> 0.0
                }
                BinaryValue.ofObject(
                    linkedMapOf(
                        "pressed" to BinaryValue.ofBoolean(pressed),
                        "touched" to BinaryValue.ofBoolean(pressed || value > 0.0),
                        "value" to BinaryValue.ofDouble(value)
                    )
                )
            }
            val axes = listOf(
                normalizeAxis(snap.leftStick.x),
                normalizeAxis(-snap.leftStick.y),
                normalizeAxis(snap.rightStick.x),
                normalizeAxis(-snap.rightStick.y)
            ).map { BinaryValue.ofDouble(it) }
            val padId = formatW3cGamepadId(snap)
            BinaryValue.ofObject(
                linkedMapOf(
                    "index" to BinaryValue.ofInt(snap.playerIndex),
                    "connected" to BinaryValue.ofBoolean(snap.connected),
                    "id" to BinaryValue.ofString(padId),
                    "mapping" to BinaryValue.ofString("standard"),
                    "axes" to BinaryValue.ofArray(axes),
                    "buttons" to BinaryValue.ofArray(buttons)
                )
            )
        }
        return BinaryValue.ofArray(items)
    }

    private fun normalizeAxis(value: Float): Double =
        if (value == 0f) 0.0 else value.toDouble().coerceIn(-1.0, 1.0)

    private fun formatW3cGamepadId(snap: GamepadFrameSnapshot): String {
        val baseName = snap.deviceName.ifBlank { snap.profile.name }
        if (snap.vendorId == 0 && snap.productId == 0) return baseName
        val vid = snap.vendorId.and(0xFFFF).toString(16).padStart(4, '0')
        val pid = snap.productId.and(0xFFFF).toString(16).padStart(4, '0')
        return "$baseName (STANDARD GAMEPAD Vendor: $vid Product: $pid)"
    }

    companion object {
        const val PLUGIN_ID: String = "genericui.gamepad"
        const val CMD_POLL: String = "poll"
        const val CMD_RUMBLE: String = "rumble"
        const val EVT_SNAPSHOTS: String = "snapshots"
    }
}

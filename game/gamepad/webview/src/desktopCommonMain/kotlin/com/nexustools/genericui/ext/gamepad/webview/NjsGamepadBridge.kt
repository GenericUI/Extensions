package com.nexustools.genericui.ext.gamepad.webview

import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadManager
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * Installs W3C `Gamepad`, `GamepadButton`, `GamepadHapticActuator`, `GamepadEvent`,
 * `navigator.getGamepads()`, and `gamepadconnected` / `gamepaddisconnected` window events onto
 * an isolated NJS WebView worker runtime.
 */
internal class NjsGamepadBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private class SlotState(
        val index: Int,
        var connected: Boolean = false,
        var jsGamepad: GenericObject? = null
    )

    private val slots = Array(GamepadManager.MAX_PLAYERS) { SlotState(it) }
    private lateinit var gamepadCtor: AbstractFunction
    private lateinit var gamepadButtonCtor: AbstractFunction
    private lateinit var gamepadHapticActuatorCtor: AbstractFunction
    private lateinit var gamepadEventCtor: AbstractFunction

    private var lastObservedDocument: Any? = null
    private var pollTimerId: Int? = null
    private var disposed: Boolean = false

    fun install() {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction

        gamepadButtonCtor = illegalCtor("GamepadButton")
        gamepadHapticActuatorCtor = illegalCtor("GamepadHapticActuator")
        gamepadCtor = illegalCtor("Gamepad")

        gamepadEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to construct 'GamepadEvent': Please use the 'new' operator."
                )

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'GamepadEvent': 1 argument required, but only 0 present."
                    )
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val evt = buildGamepadEventObject(this, type, initDict)
                return evt
            }

            override fun name(): String = "GamepadEvent"
        }

        for ((name, ctor) in listOf(
            "Gamepad" to gamepadCtor,
            "GamepadButton" to gamepadButtonCtor,
            "GamepadHapticActuator" to gamepadHapticActuatorCtor,
            "GamepadEvent" to gamepadEventCtor
        )) {
            jsGlobal.setHidden(name, ctor)
            context.windowObj.setHidden(name, ctor)
        }

        val navObj = context.windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        if (navObj != null) {
            navObj.setHidden("getGamepads", fn("getGamepads") { _, _ ->
                pollAndSync(dispatchEventsAsync = true)
                buildNavigatorGamepadArray()
            })
        }

        context.windowObj.setHidden("ongamepadconnected", Null)
        context.windowObj.setHidden("ongamepaddisconnected", Null)

        context.addHostEventListener(GamepadWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (!disposed && eventName == GamepadWebViewFeaturePlugin.EVT_SNAPSHOTS && payload != null) {
                applySnapshots(payload, dispatchEventsAsync = false)
            }
        }
    }

    fun ensurePollingTimerForCurrentDocument() {
        if (disposed) return
        val doc = context.engine.document
        if (doc !== lastObservedDocument) {
            lastObservedDocument = doc
            pollTimerId?.let { context.scheduler.clearTimer(it) }
            pollTimerId = context.scheduler.setInterval(POLL_INTERVAL_MS) {
                if (!disposed) {
                    pollAndSync(dispatchEventsAsync = false)
                }
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean = !disposed && pollTimerId != null

    fun resetForNewDocument() {
        pollTimerId?.let { context.scheduler.clearTimer(it) }
        pollTimerId = null
        lastObservedDocument = null
        for (slot in slots) {
            slot.connected = false
            slot.jsGamepad = null
        }
    }

    fun dispose() {
        disposed = true
        resetForNewDocument()
    }

    private fun pollAndSync(dispatchEventsAsync: Boolean) {
        if (disposed) return
        ensurePollingTimerForCurrentDocument()
        val raw = try {
            context.sendHostPluginRequest(
                pluginId = GamepadWebViewFeaturePlugin.PLUGIN_ID,
                command = GamepadWebViewFeaturePlugin.CMD_POLL,
                payload = null
            )
        } catch (t: Throwable) {
            context.consoleLogger("warn", "Gamepad poll host request failed: ${t.message}")
            null
        } ?: return
        applySnapshots(raw, dispatchEventsAsync)
    }

    private fun applySnapshots(rawArray: BinaryValue, dispatchEventsAsync: Boolean) {
        if (!rawArray.isArray) return
        val timestamp = context.scheduler.nowMs()
        val elements = rawArray.arrayElements
        for (i in 0 until GamepadManager.MAX_PLAYERS) {
            val item = elements.getOrNull(i) ?: continue
            val slot = slots[i]
            val nowConnected = item["connected"]?.asBoolean(false) == true
            val wasConnected = slot.connected

            if (nowConnected) {
                val gpObj = ensureGamepadObject(slot)
                updateGamepadObject(gpObj, item, timestamp)
                slot.connected = true
                if (!wasConnected) {
                    scheduleOrDispatchGamepadEvent("gamepadconnected", gpObj, dispatchEventsAsync)
                }
            } else {
                val prevObj = slot.jsGamepad
                slot.connected = false
                if (wasConnected && prevObj != null) {
                    updateGamepadObject(prevObj, item, timestamp)
                    slot.jsGamepad = null
                    scheduleOrDispatchGamepadEvent("gamepaddisconnected", prevObj, dispatchEventsAsync)
                } else {
                    slot.jsGamepad = null
                }
            }
        }
    }

    private fun scheduleOrDispatchGamepadEvent(
        type: String,
        gamepadObj: GenericObject,
        async: Boolean
    ) {
        val emit: () -> Unit = {
            if (!disposed) {
                val evt = buildGamepadEventObject(gamepadEventCtor, type, null, gamepadObj)
                evt.setHidden("isTrusted", jsGlobal.wrap(true))
                context.events.dispatchEventObject(context.windowObj, evt)
            }
        }
        if (async) {
            context.scheduler.queueMicrotask(emit)
        } else {
            emit()
        }
    }

    private fun buildNavigatorGamepadArray(): GenericArray {
        val items = Array<BaseObject?>(GamepadManager.MAX_PLAYERS) { idx ->
            val slot = slots[idx]
            if (slot.connected) slot.jsGamepad ?: Null else Null
        }
        return GenericArray(jsGlobal, jsGlobal.Array, items)
    }

    private fun ensureGamepadObject(slot: SlotState): GenericObject {
        slot.jsGamepad?.let { return it }
        val buttons = Array<BaseObject?>(GamepadButton.STANDARD_BUTTON_COUNT) {
            GenericObject(gamepadButtonCtor, jsGlobal).apply {
                set("pressed", jsGlobal.wrap(false))
                set("touched", jsGlobal.wrap(false))
                set("value", jsGlobal.wrap(0.0))
            }
        }
        val buttonsArr = GenericArray(jsGlobal, jsGlobal.Array, buttons)
        val axesArr = GenericArray(
            jsGlobal,
            jsGlobal.Array,
            arrayOf(
                jsGlobal.wrap(0.0),
                jsGlobal.wrap(0.0),
                jsGlobal.wrap(0.0),
                jsGlobal.wrap(0.0)
            )
        )
        val actuator = createVibrationActuator(slot)
        val gp = GenericObject(gamepadCtor, jsGlobal).apply {
            set("index", jsGlobal.wrap(slot.index.toDouble()))
            set("id", jsGlobal.wrap(""))
            set("connected", jsGlobal.wrap(false))
            set("mapping", jsGlobal.wrap("standard"))
            set("timestamp", jsGlobal.wrap(0.0))
            set("axes", axesArr)
            set("buttons", buttonsArr)
            set("vibrationActuator", actuator)
        }
        slot.jsGamepad = gp
        return gp
    }

    private fun updateGamepadObject(gp: GenericObject, item: BinaryValue, timestamp: Double) {
        val id = item["id"]?.asString().orEmpty()
        val connected = item["connected"]?.asBoolean(false) == true
        val mapping = item["mapping"]?.asString()?.ifBlank { "standard" } ?: "standard"
        gp.set("id", jsGlobal.wrap(id))
        gp.set("connected", jsGlobal.wrap(connected))
        gp.set("mapping", jsGlobal.wrap(mapping))
        gp.set("timestamp", jsGlobal.wrap(timestamp))

        val axesRaw = item["axes"]?.arrayElements.orEmpty()
        val axesArr = gp.get("axes", Scopable.OR_NULL) as? GenericArray
        if (axesArr != null) {
            for (a in 0 until 4) {
                val v = axesRaw.getOrNull(a)?.asDouble() ?: 0.0
                axesArr.set(a, jsGlobal.wrap(if (v == 0.0) 0.0 else v))
            }
        }

        val btnsRaw = item["buttons"]?.arrayElements.orEmpty()
        val btnsArr = gp.get("buttons", Scopable.OR_NULL) as? GenericArray
        if (btnsArr != null) {
            for (b in 0 until GamepadButton.STANDARD_BUTTON_COUNT) {
                val bData = btnsRaw.getOrNull(b) ?: continue
                val bJs = btnsArr.get(b, Scopable.OR_NULL) as? GenericObject ?: continue
                bJs.set("pressed", jsGlobal.wrap(bData["pressed"]?.asBoolean(false) == true))
                bJs.set("touched", jsGlobal.wrap(bData["touched"]?.asBoolean(false) == true))
                bJs.set("value", jsGlobal.wrap(bData["value"]?.asDouble() ?: 0.0))
            }
        }
    }

    private fun createVibrationActuator(slot: SlotState): GenericObject {
        val actuator = GenericObject(gamepadHapticActuatorCtor, jsGlobal)
        actuator.set("type", jsGlobal.wrap("dual-rumble"))
        actuator.set(
            "effects",
            GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap("dual-rumble")))
        )
        actuator.setHidden("playEffect", fn("playEffect") { _, params ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val effectType = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            if (effectType != "dual-rumble") {
                promise.reject(
                    typeError("Unsupported haptic effect type '$effectType'; expected 'dual-rumble'.")
                )
                return@fn promise
            }
            if (!slot.connected) {
                promise.resolve(jsGlobal.wrap("invalid-state"))
                return@fn promise
            }
            val effectParams = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
            val duration = readDouble(effectParams, "duration", 0.0).coerceIn(0.0, 60_000.0)
            val strong = readDouble(effectParams, "strongMagnitude", 0.0).coerceIn(0.0, 1.0)
            val weak = readDouble(effectParams, "weakMagnitude", 0.0).coerceIn(0.0, 1.0)
            val leftTrigger = readDouble(effectParams, "leftTrigger", 0.0).coerceIn(0.0, 1.0)
            val rightTrigger = readDouble(effectParams, "rightTrigger", 0.0).coerceIn(0.0, 1.0)

            val payload = BinaryValue.ofObject(
                linkedMapOf(
                    "index" to BinaryValue.ofInt(slot.index),
                    "stop" to BinaryValue.ofBoolean(false),
                    "duration" to BinaryValue.ofInt(duration.toInt()),
                    "strongMagnitude" to BinaryValue.ofDouble(strong),
                    "weakMagnitude" to BinaryValue.ofDouble(weak),
                    "leftTrigger" to BinaryValue.ofDouble(leftTrigger),
                    "rightTrigger" to BinaryValue.ofDouble(rightTrigger)
                )
            )
            context.sendHostPluginRequest(
                pluginId = GamepadWebViewFeaturePlugin.PLUGIN_ID,
                command = GamepadWebViewFeaturePlugin.CMD_RUMBLE,
                payload = payload
            )
            promise.resolve(jsGlobal.wrap("complete"))
            promise
        })
        actuator.setHidden("reset", fn("reset") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            context.sendHostPluginRequest(
                pluginId = GamepadWebViewFeaturePlugin.PLUGIN_ID,
                command = GamepadWebViewFeaturePlugin.CMD_RUMBLE,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "index" to BinaryValue.ofInt(slot.index),
                        "stop" to BinaryValue.ofBoolean(true)
                    )
                )
            )
            promise.resolve(jsGlobal.wrap("complete"))
            promise
        })
        return actuator
    }

    private fun buildGamepadEventObject(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?,
        explicitGamepad: GenericObject? = null
    ): GenericObject {
        val bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val gamepad = explicitGamepad
            ?: initDict?.get("gamepad", Scopable.OR_NULL)?.takeIf { it !== Undefined }
            ?: Null

        val evt = GenericObject(ctor, jsGlobal)
        evt.set("type", jsGlobal.wrap(type))
        evt.set("bubbles", jsGlobal.wrap(bubbles))
        evt.set("cancelable", jsGlobal.wrap(cancelable))
        evt.set("composed", jsGlobal.wrap(composed))
        evt.set("defaultPrevented", jsGlobal.wrap(false))
        evt.set("eventPhase", jsGlobal.wrap(0.0))
        evt.set("target", Null)
        evt.set("currentTarget", Null)
        evt.set("timeStamp", jsGlobal.wrap(context.scheduler.nowMs()))
        evt.set("isTrusted", jsGlobal.wrap(false))
        evt.set("gamepad", gamepad)
        evt.setHidden("__stopProp", jsGlobal.wrap(false))
        evt.setHidden("__stopImm", jsGlobal.wrap(false))
        evt.setHidden("__inPassive", jsGlobal.wrap(false))
        evt.setHidden("preventDefault", fn("preventDefault") { _this, _ ->
            if (_this.get("cancelable").toBool() && !_this.get("__inPassive").toBool()) {
                (_this as? GenericObject)?.setHidden("defaultPrevented", jsGlobal.wrap(true))
            }
            Undefined
        })
        evt.setHidden("stopPropagation", fn("stopPropagation") { _this, _ ->
            (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
            Undefined
        })
        evt.setHidden("stopImmediatePropagation", fn("stopImmediatePropagation") { _this, _ ->
            (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
            (_this as? GenericObject)?.setHidden("__stopImm", jsGlobal.wrap(true))
            Undefined
        })
        return evt
    }

    private fun illegalCtor(ctorName: String): AbstractFunction = object : AbstractFunction(jsGlobal) {
        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun construct(vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun name(): String = ctorName
    }

    private fun typeError(message: String): BaseObject = JSError.Instance(
        jsGlobal.String!!,
        jsGlobal.Error,
        jsGlobal.Symbol.iteratorSymbol,
        jsGlobal.Number!!,
        "TypeError",
        message,
        "TypeError: $message"
    )

    private fun readDouble(obj: BaseObject?, key: String, fallback: Double): Double {
        val raw = obj?.get(key, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } ?: return fallback
        val d = raw.toDouble()
        return if (d.isNaN()) fallback else d
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }

    private companion object {
        const val POLL_INTERVAL_MS: Double = 16.0
    }
}

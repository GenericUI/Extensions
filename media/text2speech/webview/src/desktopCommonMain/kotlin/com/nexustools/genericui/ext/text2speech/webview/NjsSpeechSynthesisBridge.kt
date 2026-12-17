package com.nexustools.genericui.ext.text2speech.webview

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

private val catchLogger = NullLogger("genericui:text2speech")

/**
 * Installs W3C Web Speech API (`window.speechSynthesis`, `SpeechSynthesis`,
 * `SpeechSynthesisUtterance`, `SpeechSynthesisVoice`, `SpeechSynthesisEvent`, and
 * `SpeechSynthesisErrorEvent`) onto an NJS WebView worker runtime, backed by host
 * [com.nexustools.genericui.ext.text2speech.Text2Speech] via [WebViewWorkerPluginContext].
 */
internal class NjsSpeechSynthesisBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private class UtteranceState(
        val id: String,
        val jsObj: GenericObject,
        var text: String = "",
        var lang: String = "",
        var voice: BaseObject = Null,
        var volume: Double = 1.0,
        var rate: Double = 1.0,
        var pitch: Double = 1.0,
        var startedAtMs: Double = 0.0
    )

    private var nextUtteranceOrdinal: Long = 1L
    private val utterancesById = LinkedHashMap<String, UtteranceState>()
    private val stateByUtteranceObj = LinkedHashMap<BaseObject, UtteranceState>()
    private val activeQueueOrder = ArrayList<String>()

    private lateinit var voiceCtor: AbstractFunction
    private lateinit var utteranceCtor: AbstractFunction
    private lateinit var speechEventCtor: AbstractFunction
    private lateinit var speechErrorEventCtor: AbstractFunction
    private lateinit var speechSynthesisCtor: AbstractFunction
    private lateinit var speechSynthesisObj: GenericObject

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction

        voiceCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = "SpeechSynthesisVoice"
        }

        speechEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SpeechSynthesisEvent': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.toString().orEmpty()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                return buildSpeechEventObject(this, type, initDict)
            }

            override fun name(): String = "SpeechSynthesisEvent"
        }

        speechErrorEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.setPrototypeOf(speechEventCtor.prototype())
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SpeechSynthesisErrorEvent': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.toString().orEmpty()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                return buildSpeechEventObject(this, type, initDict).apply {
                    val errStr = initDict?.get("error", Scopable.OR_NULL)
                        ?.takeIf { it !== Undefined && it !== Null }
                        ?.toString()
                        ?: "synthesis-failed"
                    set("error", jsGlobal.wrap(errStr))
                }
            }

            override fun name(): String = "SpeechSynthesisErrorEvent"
        }

        utteranceCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SpeechSynthesisUtterance': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val initialText = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                return createUtteranceObject(this, initialText)
            }

            override fun name(): String = "SpeechSynthesisUtterance"
        }

        speechSynthesisCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = "SpeechSynthesis"
        }

        speechSynthesisObj = GenericObject(speechSynthesisCtor, jsGlobal).apply {
            context.events.attachEventTargetMethods(this, this)
            defineProperty("speaking", fn("get_speaking") { _, _ ->
                jsGlobal.wrap(queryHostState("speaking"))
            }, jsGlobal.NOOP)
            defineProperty("pending", fn("get_pending") { _, _ ->
                jsGlobal.wrap(queryHostState("pending"))
            }, jsGlobal.NOOP)
            defineProperty("paused", fn("get_paused") { _, _ ->
                jsGlobal.wrap(queryHostState("paused"))
            }, jsGlobal.NOOP)
            set("onvoiceschanged", Null)
            setHidden("speak", fn("speak") { _, params ->
                val uttObj = params.getOrNull(0)
                val state = uttObj?.let { stateByUtteranceObj[it] }
                    ?: throw JSError.JavaException(
                        "TypeError",
                        "Failed to execute 'speak' on 'SpeechSynthesis': parameter 1 is not of type 'SpeechSynthesisUtterance'."
                    )
                enqueueSpeak(state)
                Undefined
            })
            setHidden("cancel", fn("cancel") { _, _ ->
                context.sendHostPluginRequest(
                    pluginId = Text2SpeechWebViewFeaturePlugin.PLUGIN_ID,
                    command = Text2SpeechWebViewFeaturePlugin.CMD_CANCEL,
                    payload = null
                )
                activeQueueOrder.clear()
                Undefined
            })
            setHidden("pause", fn("pause") { _, _ ->
                context.sendHostPluginRequest(
                    pluginId = Text2SpeechWebViewFeaturePlugin.PLUGIN_ID,
                    command = Text2SpeechWebViewFeaturePlugin.CMD_PAUSE,
                    payload = null
                )
                Undefined
            })
            setHidden("resume", fn("resume") { _, _ ->
                context.sendHostPluginRequest(
                    pluginId = Text2SpeechWebViewFeaturePlugin.PLUGIN_ID,
                    command = Text2SpeechWebViewFeaturePlugin.CMD_RESUME,
                    payload = null
                )
                Undefined
            })
            setHidden("getVoices", fn("getVoices") { _, _ ->
                buildVoicesJsArray()
            })
        }

        for ((name, value) in listOf(
            "SpeechSynthesisVoice" to voiceCtor,
            "SpeechSynthesisEvent" to speechEventCtor,
            "SpeechSynthesisErrorEvent" to speechErrorEventCtor,
            "SpeechSynthesisUtterance" to utteranceCtor,
            "SpeechSynthesis" to speechSynthesisCtor,
            "speechSynthesis" to speechSynthesisObj
        )) {
            jsGlobal.setHidden(name, value)
            context.windowObj.setHidden(name, value)
        }

        context.addHostEventListener(Text2SpeechWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (eventName == Text2SpeechWebViewFeaturePlugin.EVT_UTTERANCE && payload != null) {
                handleHostUtteranceEvent(payload)
            }
        }
    }

    private fun createUtteranceObject(ctor: BaseFunction, initialText: String): GenericObject {
        val id = "tts-utt-${nextUtteranceOrdinal++}"
        val inst = GenericObject(ctor, jsGlobal)
        val state = UtteranceState(id = id, jsObj = inst, text = initialText)
        context.events.attachEventTargetMethods(inst, inst)

        inst.defineProperty("text", fn("get_text") { _, _ -> jsGlobal.wrap(state.text) }, fn("set_text") { _, p ->
            state.text = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            Undefined
        })
        inst.defineProperty("lang", fn("get_lang") { _, _ -> jsGlobal.wrap(state.lang) }, fn("set_lang") { _, p ->
            state.lang = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            Undefined
        })
        inst.defineProperty("voice", fn("get_voice") { _, _ -> state.voice }, fn("set_voice") { _, p ->
            val v = p.getOrNull(0)
            state.voice = if (v == null || v === Undefined || v === Null) Null else v
            Undefined
        })
        inst.defineProperty("volume", fn("get_volume") { _, _ -> jsGlobal.wrap(state.volume) }, fn("set_volume") { _, p ->
            val d = p.getOrNull(0)?.toDouble()
            if (d != null && !d.isNaN()) state.volume = d.coerceIn(0.0, 1.0)
            Undefined
        })
        inst.defineProperty("rate", fn("get_rate") { _, _ -> jsGlobal.wrap(state.rate) }, fn("set_rate") { _, p ->
            val d = p.getOrNull(0)?.toDouble()
            if (d != null && !d.isNaN()) state.rate = d.coerceIn(0.1, 10.0)
            Undefined
        })
        inst.defineProperty("pitch", fn("get_pitch") { _, _ -> jsGlobal.wrap(state.pitch) }, fn("set_pitch") { _, p ->
            val d = p.getOrNull(0)?.toDouble()
            if (d != null && !d.isNaN()) state.pitch = d.coerceIn(0.0, 2.0)
            Undefined
        })
        for (handler in listOf("onstart", "onend", "onerror", "onpause", "onresume", "onmark", "onboundary")) {
            inst.set(handler, Null)
        }

        utterancesById[id] = state
        stateByUtteranceObj[inst] = state
        return inst
    }

    private fun enqueueSpeak(state: UtteranceState) {
        state.startedAtMs = context.scheduler.nowMs()
        if (state.id !in activeQueueOrder) {
            activeQueueOrder.add(state.id)
        }
        val voiceUri = (state.voice as? GenericObject)
            ?.get("voiceURI", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }
            ?.toString()
            .orEmpty()
        val effectivePitch = if (state.pitch <= 0.0) 0.01 else state.pitch
        val payloadFields = linkedMapOf<String, BinaryValue>(
            "utteranceId" to BinaryValue.ofString(state.id),
            "text" to BinaryValue.ofString(state.text),
            "lang" to BinaryValue.ofString(state.lang),
            "voiceURI" to BinaryValue.ofString(voiceUri),
            "rate" to BinaryValue.ofDouble(state.rate),
            "pitch" to BinaryValue.ofDouble(effectivePitch),
            "volume" to BinaryValue.ofDouble(state.volume)
        )
        val reply = try {
            context.sendHostPluginRequest(
                pluginId = Text2SpeechWebViewFeaturePlugin.PLUGIN_ID,
                command = Text2SpeechWebViewFeaturePlugin.CMD_SPEAK,
                payload = BinaryValue.ofObject(payloadFields)
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(false),
                    "error" to BinaryValue.ofString("synthesis-failed"),
                    "message" to BinaryValue.ofString(t.message ?: "Speech request failed")
                )
            )
        }
        if (reply?.get("ok")?.asBoolean(false) != true) {
            activeQueueOrder.remove(state.id)
            val errCode = reply?.get("error")?.asString()?.ifBlank { "synthesis-failed" } ?: "synthesis-failed"
            context.scheduler.queueMicrotask {
                dispatchUtteranceEvent(state, "error", charIndex = 0, charLength = 0, errorCode = errCode)
            }
        }
    }

    private fun handleHostUtteranceEvent(payload: BinaryValue) {
        val id = payload["utteranceId"]?.asString()?.takeIf { it.isNotBlank() } ?: return
        val state = utterancesById[id] ?: return
        val type = payload["type"]?.asString()?.takeIf { it.isNotBlank() } ?: return
        val charIndex = payload["charIndex"]?.asInt() ?: 0
        val charLength = payload["charLength"]?.asInt() ?: 0
        val errCode = payload["error"]?.asString()
        if (type == "end" || type == "error") {
            activeQueueOrder.remove(id)
        }
        context.scheduler.queueMicrotask {
            dispatchUtteranceEvent(state, type, charIndex, charLength, errCode)
        }
    }

    private fun dispatchUtteranceEvent(
        state: UtteranceState,
        type: String,
        charIndex: Int,
        charLength: Int,
        errorCode: String?
    ) {
        val elapsedSeconds = ((context.scheduler.nowMs() - state.startedAtMs).coerceAtLeast(0.0)) / 1000.0
        val ctor = if (type == "error") speechErrorEventCtor else speechEventCtor
        val evt = GenericObject(ctor, jsGlobal).apply {
            set("type", jsGlobal.wrap(type))
            set("bubbles", jsGlobal.wrap(false))
            set("cancelable", jsGlobal.wrap(false))
            set("composed", jsGlobal.wrap(false))
            set("defaultPrevented", jsGlobal.wrap(false))
            set("eventPhase", jsGlobal.wrap(0.0))
            set("target", state.jsObj)
            set("currentTarget", state.jsObj)
            set("timeStamp", jsGlobal.wrap(context.scheduler.nowMs()))
            set("isTrusted", jsGlobal.wrap(true))
            set("utterance", state.jsObj)
            set("charIndex", jsGlobal.wrap(charIndex.toDouble()))
            set("charLength", jsGlobal.wrap(charLength.toDouble()))
            set("elapsedTime", jsGlobal.wrap(elapsedSeconds))
            set("name", jsGlobal.wrap(""))
            if (type == "error") {
                set("error", jsGlobal.wrap(errorCode ?: "synthesis-failed"))
            }
            setHidden("__stopProp", jsGlobal.wrap(false))
            setHidden("__stopImm", jsGlobal.wrap(false))
            setHidden("__inPassive", jsGlobal.wrap(false))
            setHidden("preventDefault", fn("preventDefault") { _, _ -> Undefined })
            setHidden("stopPropagation", fn("stopPropagation") { _this, _ ->
                (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
                Undefined
            })
            setHidden("stopImmediatePropagation", fn("stopImmediatePropagation") { _this, _ ->
                (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
                (_this as? GenericObject)?.setHidden("__stopImm", jsGlobal.wrap(true))
                Undefined
            })
        }
        context.events.dispatchEventObject(state.jsObj, evt)
    }

    private fun queryHostState(key: String): Boolean {
        val raw = try {
            context.sendHostPluginRequest(
                pluginId = Text2SpeechWebViewFeaturePlugin.PLUGIN_ID,
                command = Text2SpeechWebViewFeaturePlugin.CMD_STATE,
                payload = null
            )
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            null
        }
        return raw?.get(key)?.asBoolean(false) == true
    }

    private fun buildVoicesJsArray(): GenericArray {
        val raw = try {
            context.sendHostPluginRequest(
                pluginId = Text2SpeechWebViewFeaturePlugin.PLUGIN_ID,
                command = Text2SpeechWebViewFeaturePlugin.CMD_VOICES,
                payload = null
            )
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            null
        }
        val elements = raw?.arrayElements.orEmpty()
        val items = Array<BaseObject?>(elements.size) { idx ->
            val v = elements[idx]
            GenericObject(voiceCtor, jsGlobal).apply {
                defineProperty("voiceURI", fn("get_voiceURI") { _, _ ->
                    jsGlobal.wrap(v["voiceURI"]?.asString().orEmpty())
                }, jsGlobal.NOOP)
                defineProperty("name", fn("get_name") { _, _ ->
                    jsGlobal.wrap(v["name"]?.asString().orEmpty())
                }, jsGlobal.NOOP)
                defineProperty("lang", fn("get_lang") { _, _ ->
                    jsGlobal.wrap(v["lang"]?.asString().orEmpty())
                }, jsGlobal.NOOP)
                defineProperty("localService", fn("get_localService") { _, _ ->
                    jsGlobal.wrap(v["localService"]?.asBoolean(true) ?: true)
                }, jsGlobal.NOOP)
                defineProperty("default", fn("get_default") { _, _ ->
                    jsGlobal.wrap(v["default"]?.asBoolean(false) ?: false)
                }, jsGlobal.NOOP)
            }
        }
        return GenericArray(jsGlobal, jsGlobal.Array, items)
    }

    private fun buildSpeechEventObject(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?
    ): GenericObject {
        val utt = initDict?.get("utterance", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
        val charIdx = initDict?.get("charIndex", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
        val charLen = initDict?.get("charLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
        val elapsed = initDict?.get("elapsedTime", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
        val nameStr = initDict?.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        return GenericObject(ctor, jsGlobal).apply {
            set("type", jsGlobal.wrap(type))
            set("bubbles", jsGlobal.wrap(false))
            set("cancelable", jsGlobal.wrap(false))
            set("composed", jsGlobal.wrap(false))
            set("defaultPrevented", jsGlobal.wrap(false))
            set("eventPhase", jsGlobal.wrap(0.0))
            set("target", Null)
            set("currentTarget", Null)
            set("timeStamp", jsGlobal.wrap(context.scheduler.nowMs()))
            set("isTrusted", jsGlobal.wrap(false))
            set("utterance", utt)
            set("charIndex", jsGlobal.wrap(charIdx))
            set("charLength", jsGlobal.wrap(charLen))
            set("elapsedTime", jsGlobal.wrap(elapsed))
            set("name", jsGlobal.wrap(nameStr))
            setHidden("__stopProp", jsGlobal.wrap(false))
            setHidden("__stopImm", jsGlobal.wrap(false))
            setHidden("__inPassive", jsGlobal.wrap(false))
            setHidden("preventDefault", fn("preventDefault") { _, _ -> Undefined })
            setHidden("stopPropagation", fn("stopPropagation") { _this, _ ->
                (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
                Undefined
            })
            setHidden("stopImmediatePropagation", fn("stopImmediatePropagation") { _this, _ ->
                (_this as? GenericObject)?.setHidden("__stopProp", jsGlobal.wrap(true))
                (_this as? GenericObject)?.setHidden("__stopImm", jsGlobal.wrap(true))
                Undefined
            })
        }
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}

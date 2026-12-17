package com.nexustools.genericui.ext.speech2text.webview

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

private val catchLogger = NullLogger("genericui:speech2text")

/**
 * Installs W3C Web Speech Recognition API (`SpeechRecognition`, `webkitSpeechRecognition`,
 * `SpeechGrammar`, `webkitSpeechGrammar`, `SpeechGrammarList`, `webkitSpeechGrammarList`,
 * `SpeechRecognitionEvent`, `SpeechRecognitionErrorEvent`, `SpeechRecognitionResultList`,
 * `SpeechRecognitionResult`, `SpeechRecognitionAlternative`) onto an isolated NJS WebView
 * worker runtime.
 */
internal class NjsSpeechRecognitionBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private class RecognitionState(
        val id: String,
        val jsObj: GenericObject,
        var grammars: GenericArray,
        var lang: String = "",
        var continuous: Boolean = false,
        var interimResults: Boolean = false,
        var maxAlternatives: Int = 1,
        var active: Boolean = false,
        var startedAtMs: Double = 0.0
    )

    private var nextRecognitionOrdinal: Long = 1L
    private val sessionsById = LinkedHashMap<String, RecognitionState>()

    private lateinit var grammarCtor: AbstractFunction
    private lateinit var grammarListCtor: AbstractFunction
    private lateinit var alternativeCtor: AbstractFunction
    private lateinit var resultCtor: AbstractFunction
    private lateinit var resultListCtor: AbstractFunction
    private lateinit var recognitionEventCtor: AbstractFunction
    private lateinit var recognitionErrorEventCtor: AbstractFunction
    private lateinit var recognitionCtor: AbstractFunction

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction

        grammarCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SpeechGrammar': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject =
                createGrammarObject(src = "", weight = 1.0)

            override fun name(): String = "SpeechGrammar"
        }

        grammarListCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.setPrototypeOf(jsGlobal.Array.prototype())
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SpeechGrammarList': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject =
                createGrammarListObject()

            override fun name(): String = "SpeechGrammarList"
        }

        alternativeCtor = illegalCtor("SpeechRecognitionAlternative")

        resultCtor = illegalCtor("SpeechRecognitionResult").also { ctor ->
            (ctor.prototype() as? GenericObject)?.setPrototypeOf(jsGlobal.Array.prototype())
        }

        resultListCtor = illegalCtor("SpeechRecognitionResultList").also { ctor ->
            (ctor.prototype() as? GenericObject)?.setPrototypeOf(jsGlobal.Array.prototype())
        }

        recognitionEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SpeechRecognitionEvent': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException("TypeError", "Failed to construct 'SpeechRecognitionEvent': 1 argument required, but only 0 present.")
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                return buildRecognitionEventObject(this, type, initDict)
            }

            override fun name(): String = "SpeechRecognitionEvent"
        }

        recognitionErrorEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SpeechRecognitionErrorEvent': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException("TypeError", "Failed to construct 'SpeechRecognitionErrorEvent': 1 argument required, but only 0 present.")
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                return buildRecognitionErrorEventObject(this, type, initDict)
            }

            override fun name(): String = "SpeechRecognitionErrorEvent"
        }

        recognitionCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'SpeechRecognition': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject =
                createRecognitionObject(this)

            override fun name(): String = "SpeechRecognition"
        }

        for ((name, ctor) in listOf(
            "SpeechGrammar" to grammarCtor,
            "webkitSpeechGrammar" to grammarCtor,
            "SpeechGrammarList" to grammarListCtor,
            "webkitSpeechGrammarList" to grammarListCtor,
            "SpeechRecognitionAlternative" to alternativeCtor,
            "SpeechRecognitionResult" to resultCtor,
            "SpeechRecognitionResultList" to resultListCtor,
            "SpeechRecognitionEvent" to recognitionEventCtor,
            "SpeechRecognitionErrorEvent" to recognitionErrorEventCtor,
            "SpeechRecognition" to recognitionCtor,
            "webkitSpeechRecognition" to recognitionCtor
        )) {
            jsGlobal.setHidden(name, ctor)
            context.windowObj.setHidden(name, ctor)
        }

        context.addHostEventListener(Speech2TextWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (eventName == Speech2TextWebViewFeaturePlugin.EVT_RECOGNITION && payload != null) {
                handleHostRecognitionEvent(payload)
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean = sessionsById.values.any { it.active }

    /**
     * Aborts any active recognition sessions belonging to the outgoing document without disabling
     * the runtime bridge across navigations.
     */
    fun resetForNewDocument() {
        val activeSessions = sessionsById.values.filter { it.active }
        if (activeSessions.isEmpty()) return
        for (s in activeSessions) {
            s.active = false
        }
        try {
            context.sendHostPluginRequest(
                pluginId = Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                command = Speech2TextWebViewFeaturePlugin.CMD_ABORT_ALL,
                payload = null
            )
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
    }

    private fun createGrammarObject(src: String, weight: Double): GenericObject {
        var currentSrc = src
        var currentWeight = weight
        return GenericObject(grammarCtor, jsGlobal).apply {
            defineProperty(
                "src",
                fn("get_src") { _, _ -> jsGlobal.wrap(currentSrc) },
                fn("set_src") { _, p ->
                    currentSrc = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                    Undefined
                }
            )
            defineProperty(
                "weight",
                fn("get_weight") { _, _ -> jsGlobal.wrap(currentWeight) },
                fn("set_weight") { _, p ->
                    val d = p.getOrNull(0)?.toDouble()
                    if (d != null && !d.isNaN() && d >= 0.0) currentWeight = d
                    Undefined
                }
            )
        }
    }

    private fun createGrammarListObject(): GenericArray {
        val list = GenericArray(jsGlobal, grammarListCtor, emptyArray())
        list.setHidden("item", fn("item") { _this, params ->
            val idx = params.getOrNull(0)?.toInt() ?: -1
            val arr = _this as? GenericArray ?: return@fn Null
            if (idx in 0 until arr.length()) arr.get(idx) else Null
        })
        list.setHidden("addFromString", fn("addFromString") { _this, params ->
            val arr = _this as? GenericArray ?: return@fn Undefined
            val text = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val weight = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toDouble()
                ?.takeIf { !it.isNaN() && it >= 0.0 } ?: 1.0
            val grammarObj = createGrammarObject(src = text, weight = weight)
            arr.set(arr.length(), grammarObj)
            Undefined
        })
        list.setHidden("addFromURI", fn("addFromURI") { _this, params ->
            val arr = _this as? GenericArray ?: return@fn Undefined
            val src = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val weight = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toDouble()
                ?.takeIf { !it.isNaN() && it >= 0.0 } ?: 1.0
            val grammarObj = createGrammarObject(src = src, weight = weight)
            arr.set(arr.length(), grammarObj)
            Undefined
        })
        return list
    }

    private fun createRecognitionObject(ctor: BaseFunction): GenericObject {
        val id = "s2t-wv-${nextRecognitionOrdinal++}"
        val inst = GenericObject(ctor, jsGlobal)
        val state = RecognitionState(
            id = id,
            jsObj = inst,
            grammars = createGrammarListObject()
        )
        context.events.attachEventTargetMethods(inst, inst)

        inst.defineProperty(
            "grammars",
            fn("get_grammars") { _, _ -> state.grammars },
            fn("set_grammars") { _, p ->
                val arg = p.getOrNull(0) as? GenericArray
                if (arg != null) {
                    state.grammars = arg
                }
                Undefined
            }
        )
        inst.defineProperty(
            "lang",
            fn("get_lang") { _, _ -> jsGlobal.wrap(state.lang) },
            fn("set_lang") { _, p ->
                state.lang = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                Undefined
            }
        )
        inst.defineProperty(
            "continuous",
            fn("get_continuous") { _, _ -> jsGlobal.wrap(state.continuous) },
            fn("set_continuous") { _, p ->
                state.continuous = p.getOrNull(0)?.toBool() ?: false
                Undefined
            }
        )
        inst.defineProperty(
            "interimResults",
            fn("get_interimResults") { _, _ -> jsGlobal.wrap(state.interimResults) },
            fn("set_interimResults") { _, p ->
                state.interimResults = p.getOrNull(0)?.toBool() ?: false
                Undefined
            }
        )
        inst.defineProperty(
            "maxAlternatives",
            fn("get_maxAlternatives") { _, _ -> jsGlobal.wrap(state.maxAlternatives.toDouble()) },
            fn("set_maxAlternatives") { _, p ->
                val v = p.getOrNull(0)?.toInt() ?: 1
                state.maxAlternatives = v.coerceAtLeast(1)
                Undefined
            }
        )

        for (handler in listOf(
            "onaudiostart",
            "onsoundstart",
            "onspeechstart",
            "onspeechend",
            "onsoundend",
            "onaudioend",
            "onresult",
            "onnomatch",
            "onerror",
            "onstart",
            "onend"
        )) {
            inst.set(handler, Null)
        }

        inst.setHidden("start", fn("start") { _, _ ->
            startSession(state)
            Undefined
        })
        inst.setHidden("stop", fn("stop") { _, _ ->
            stopSession(state)
            Undefined
        })
        inst.setHidden("abort", fn("abort") { _, _ ->
            abortSession(state)
            Undefined
        })

        sessionsById[id] = state
        return inst
    }

    private fun startSession(state: RecognitionState) {
        if (state.active) {
            throw JSError.JavaException(
                "InvalidStateError",
                "Failed to execute 'start' on 'SpeechRecognition': recognition has already started."
            )
        }
        state.active = true
        state.startedAtMs = context.scheduler.nowMs()

        val encodedGrammars = ArrayList<BinaryValue>(state.grammars.length())
        for (i in 0 until state.grammars.length()) {
            val gObj = state.grammars.get(i) as? GenericObject ?: continue
            val gSrc = gObj.get("src", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val gWeight = gObj.get("weight", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 1.0
            encodedGrammars.add(
                BinaryValue.ofObject(
                    linkedMapOf(
                        "src" to BinaryValue.ofString(gSrc),
                        "weight" to BinaryValue.ofDouble(gWeight)
                    )
                )
            )
        }

        val payload = BinaryValue.ofObject(
            linkedMapOf(
                "recognitionId" to BinaryValue.ofString(state.id),
                "lang" to BinaryValue.ofString(state.lang),
                "continuous" to BinaryValue.ofBoolean(state.continuous),
                "interimResults" to BinaryValue.ofBoolean(state.interimResults),
                "maxAlternatives" to BinaryValue.ofInt(state.maxAlternatives),
                "grammars" to BinaryValue.ofArray(encodedGrammars)
            )
        )

        val reply = try {
            context.sendHostPluginRequest(
                pluginId = Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
                command = Speech2TextWebViewFeaturePlugin.CMD_START,
                payload = payload
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(false),
                    "error" to BinaryValue.ofString("service-not-allowed"),
                    "message" to BinaryValue.ofString(t.message ?: "Speech recognition start request failed")
                )
            )
        }

        if (reply?.get("ok")?.asBoolean(false) != true) {
            val errCode = reply?.get("error")?.asString()?.ifBlank { "service-not-allowed" } ?: "service-not-allowed"
            val errMsg = reply?.get("message")?.asString().orEmpty()
            if (errCode == "invalid-state") {
                throw JSError.JavaException("InvalidStateError", errMsg.ifBlank { "SpeechRecognition has already started." })
            }
            state.active = false
            context.scheduler.queueMicrotask {
                dispatchRecognitionError(state, errCode, errMsg)
                dispatchLifecycleEvent(state, "end")
            }
        }
    }

    private fun stopSession(state: RecognitionState) {
        if (!state.active) return
        context.sendHostPluginRequest(
            pluginId = Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
            command = Speech2TextWebViewFeaturePlugin.CMD_STOP,
            payload = BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString(state.id)))
        )
    }

    private fun abortSession(state: RecognitionState) {
        if (!state.active) return
        context.sendHostPluginRequest(
            pluginId = Speech2TextWebViewFeaturePlugin.PLUGIN_ID,
            command = Speech2TextWebViewFeaturePlugin.CMD_ABORT,
            payload = BinaryValue.ofObject(linkedMapOf("recognitionId" to BinaryValue.ofString(state.id)))
        )
    }

    private fun handleHostRecognitionEvent(payload: BinaryValue) {
        val id = payload["recognitionId"]?.asString()?.takeIf { it.isNotBlank() } ?: return
        val state = sessionsById[id] ?: return
        val type = payload["type"]?.asString()?.takeIf { it.isNotBlank() } ?: return
        if (type == "end") {
            state.active = false
        }
        context.scheduler.queueMicrotask {
            when (type) {
                "result" -> {
                    val rIdx = payload["resultIndex"]?.asInt() ?: 0
                    val resultsJs = buildResultListJs(payload["results"]?.arrayElements.orEmpty())
                    val interpVal = payload["interpretation"]?.asString()?.let { jsGlobal.wrap(it) } ?: Null
                    dispatchRecognitionResult(state, "result", rIdx, resultsJs, interpVal)
                }
                "nomatch" -> {
                    val emptyResults = buildResultListJs(emptyList())
                    dispatchRecognitionResult(state, "nomatch", 0, emptyResults, Null)
                }
                "error" -> {
                    val errCode = payload["error"]?.asString()?.ifBlank { "service-not-allowed" } ?: "service-not-allowed"
                    val errMsg = payload["message"]?.asString().orEmpty()
                    dispatchRecognitionError(state, errCode, errMsg)
                }
                else -> dispatchLifecycleEvent(state, type)
            }
        }
    }

    private fun buildResultListJs(rawItems: List<BinaryValue>): GenericArray {
        val resultObjs = Array<BaseObject?>(rawItems.size) { idx ->
            val rawItem = rawItems[idx]
            val isFinal = rawItem["isFinal"]?.asBoolean(false) == true
            val rawAlts = rawItem["alternatives"]?.arrayElements.orEmpty()
            val altObjs = Array<BaseObject?>(rawAlts.size) { aIdx ->
                val rawAlt = rawAlts[aIdx]
                val transcript = rawAlt["transcript"]?.asString().orEmpty()
                val confidence = (rawAlt["confidence"]?.asDouble() ?: 1.0).coerceIn(0.0, 1.0)
                GenericObject(alternativeCtor, jsGlobal).apply {
                    defineProperty("transcript", fn("get_transcript") { _, _ -> jsGlobal.wrap(transcript) }, jsGlobal.NOOP)
                    defineProperty("confidence", fn("get_confidence") { _, _ -> jsGlobal.wrap(confidence) }, jsGlobal.NOOP)
                }
            }
            GenericArray(jsGlobal, resultCtor, altObjs).apply {
                defineProperty("isFinal", fn("get_isFinal") { _, _ -> jsGlobal.wrap(isFinal) }, jsGlobal.NOOP)
                setHidden("item", fn("item") { _this, params ->
                    val i = params.getOrNull(0)?.toInt() ?: -1
                    val arr = _this as? GenericArray ?: return@fn Null
                    if (i in 0 until arr.length()) arr.get(i) else Null
                })
            }
        }
        return GenericArray(jsGlobal, resultListCtor, resultObjs).apply {
            setHidden("item", fn("item") { _this, params ->
                val i = params.getOrNull(0)?.toInt() ?: -1
                val arr = _this as? GenericArray ?: return@fn Null
                if (i in 0 until arr.length()) arr.get(i) else Null
            })
        }
    }

    private fun dispatchLifecycleEvent(state: RecognitionState, type: String) {
        val evt = buildBaseEvent(
            ctor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction,
            type = type,
            bubbles = false,
            cancelable = false,
            composed = false
        ).apply {
            set("target", state.jsObj)
            set("currentTarget", state.jsObj)
            set("isTrusted", jsGlobal.wrap(true))
        }
        context.events.dispatchEventObject(state.jsObj, evt)
    }

    private fun dispatchRecognitionResult(
        state: RecognitionState,
        type: String,
        resultIndex: Int,
        resultsList: GenericArray,
        interpretation: BaseObject
    ) {
        val evt = buildBaseEvent(
            ctor = recognitionEventCtor,
            type = type,
            bubbles = false,
            cancelable = false,
            composed = false
        ).apply {
            set("target", state.jsObj)
            set("currentTarget", state.jsObj)
            set("isTrusted", jsGlobal.wrap(true))
            defineProperty("resultIndex", fn("get_resultIndex") { _, _ -> jsGlobal.wrap(resultIndex.toDouble()) }, jsGlobal.NOOP)
            defineProperty("results", fn("get_results") { _, _ -> resultsList }, jsGlobal.NOOP)
            defineProperty("interpretation", fn("get_interpretation") { _, _ -> interpretation }, jsGlobal.NOOP)
            defineProperty("emma", fn("get_emma") { _, _ -> Null }, jsGlobal.NOOP)
        }
        context.events.dispatchEventObject(state.jsObj, evt)
    }

    private fun dispatchRecognitionError(
        state: RecognitionState,
        errorCode: String,
        errorMessage: String
    ) {
        val evt = buildBaseEvent(
            ctor = recognitionErrorEventCtor,
            type = "error",
            bubbles = false,
            cancelable = false,
            composed = false
        ).apply {
            set("target", state.jsObj)
            set("currentTarget", state.jsObj)
            set("isTrusted", jsGlobal.wrap(true))
            defineProperty("error", fn("get_error") { _, _ -> jsGlobal.wrap(errorCode) }, jsGlobal.NOOP)
            defineProperty("message", fn("get_message") { _, _ -> jsGlobal.wrap(errorMessage) }, jsGlobal.NOOP)
        }
        context.events.dispatchEventObject(state.jsObj, evt)
    }

    private fun buildRecognitionEventObject(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?
    ): GenericObject {
        val bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val resultIndex = initDict?.get("resultIndex", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
        val results = initDict?.get("results", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
        val interpretation = initDict?.get("interpretation", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
        val emma = initDict?.get("emma", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
        return buildBaseEvent(ctor, type, bubbles, cancelable, composed).apply {
            defineProperty("resultIndex", fn("get_resultIndex") { _, _ -> jsGlobal.wrap(resultIndex) }, jsGlobal.NOOP)
            defineProperty("results", fn("get_results") { _, _ -> results }, jsGlobal.NOOP)
            defineProperty("interpretation", fn("get_interpretation") { _, _ -> interpretation }, jsGlobal.NOOP)
            defineProperty("emma", fn("get_emma") { _, _ -> emma }, jsGlobal.NOOP)
        }
    }

    private fun buildRecognitionErrorEventObject(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?
    ): GenericObject {
        val bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val error = initDict?.get("error", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        val message = initDict?.get("message", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        return buildBaseEvent(ctor, type, bubbles, cancelable, composed).apply {
            defineProperty("error", fn("get_error") { _, _ -> jsGlobal.wrap(error) }, jsGlobal.NOOP)
            defineProperty("message", fn("get_message") { _, _ -> jsGlobal.wrap(message) }, jsGlobal.NOOP)
        }
    }

    private fun buildBaseEvent(
        ctor: BaseFunction?,
        type: String,
        bubbles: Boolean,
        cancelable: Boolean,
        composed: Boolean
    ): GenericObject = GenericObject(ctor, jsGlobal).apply {
        set("type", jsGlobal.wrap(type))
        set("bubbles", jsGlobal.wrap(bubbles))
        set("cancelable", jsGlobal.wrap(cancelable))
        set("composed", jsGlobal.wrap(composed))
        set("defaultPrevented", jsGlobal.wrap(false))
        set("eventPhase", jsGlobal.wrap(0.0))
        set("target", Null)
        set("currentTarget", Null)
        set("timeStamp", jsGlobal.wrap(context.scheduler.nowMs()))
        set("isTrusted", jsGlobal.wrap(false))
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

    private fun illegalCtor(ctorName: String): AbstractFunction = object : AbstractFunction(jsGlobal) {
        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun construct(vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun name(): String = ctorName
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}

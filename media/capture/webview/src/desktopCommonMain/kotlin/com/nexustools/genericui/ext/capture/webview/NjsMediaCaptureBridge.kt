package com.nexustools.genericui.ext.capture.webview

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Undefined

private val catchLogger = NullLogger("genericui:capture")

/**
 * Installs W3C Media Capture & Streams APIs (`navigator.mediaDevices`, `MediaDevices`,
 * `MediaDeviceInfo`, `InputDeviceInfo`, `MediaStream`, `MediaStreamTrack`,
 * `MediaStreamTrackEvent`, `enumerateDevices()`, `getSupportedConstraints()`, `getUserMedia()`,
 * `getDisplayMedia()`, `ondevicechange`, and legacy `navigator.getUserMedia` /
 * `navigator.webkitGetUserMedia`) onto an NJS WebView worker runtime.
 */
internal class NjsMediaCaptureBridge(
    private val context: WebViewWorkerPluginContext
) {
    internal class JsTrackState(
        val id: String,
        val kind: String,
        val label: String,
        val deviceId: String,
        var readyState: String = "live",
        var enabled: Boolean = true,
        var muted: Boolean = false,
        val sampleRate: Int = 48000,
        val channelCount: Int = 1,
        val echoCancellation: Boolean = false,
        val noiseSuppression: Boolean = false,
        val autoGainControl: Boolean = false,
        val width: Int = 0,
        val height: Int = 0,
        val frameRate: Double = 30.0,
        val facingMode: String? = null,
        val displaySurface: String? = null,
        var appliedConstraints: LinkedHashMap<String, Any?> = LinkedHashMap()
    ) {
        lateinit var jsObj: GenericObject
    }

    private class JsStreamState(
        val id: String,
        val tracks: MutableList<JsTrackState> = ArrayList(),
        val jsObj: GenericObject
    )

    private val jsGlobal = context.jsGlobal

    private lateinit var mediaDeviceInfoCtor: AbstractFunction
    private lateinit var inputDeviceInfoCtor: AbstractFunction
    private lateinit var mediaDevicesCtor: AbstractFunction
    private lateinit var mediaStreamTrackCtor: AbstractFunction
    private lateinit var mediaStreamCtor: AbstractFunction
    private lateinit var mediaStreamTrackEventCtor: AbstractFunction
    private lateinit var mediaDevicesObj: GenericObject

    private val tracksByObj = LinkedHashMap<BaseObject, JsTrackState>()
    private val tracksById = LinkedHashMap<String, JsTrackState>()
    private val streamsByObj = LinkedHashMap<BaseObject, JsStreamState>()
    private var localStreamOrdinal: Long = 1L

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction

        mediaDeviceInfoCtor = illegalCtor("MediaDeviceInfo")
        inputDeviceInfoCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.setPrototypeOf(mediaDeviceInfoCtor.prototype())
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = "InputDeviceInfo"
        }

        mediaDevicesCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = "MediaDevices"
        }

        mediaStreamTrackCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")

            override fun name(): String = "MediaStreamTrack"
        }

        mediaStreamCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                val initialTracks = ArrayList<JsTrackState>()
                val arg0 = params.getOrNull(0)
                if (arg0 != null && arg0 !== Undefined && arg0 !== Null) {
                    val existingStream = streamsByObj[arg0]
                    if (existingStream != null) {
                        initialTracks.addAll(existingStream.tracks)
                    } else {
                        val len = arg0.get("length", Scopable.OR_NULL)
                            ?.takeIf { it !== Undefined && it !== Null }
                            ?.toInt()
                            ?: throw JSError.JavaException(
                                "TypeError",
                                "Failed to construct 'MediaStream': parameter 1 is not a MediaStream or sequence of MediaStreamTrack."
                            )
                        for (i in 0 until len) {
                            val item = if (arg0 is AbstractArray<*>) {
                                arg0.get(i, Scopable.OR_NULL)
                            } else {
                                arg0.get(i, arg0, Scopable.OR_NULL)
                            }
                            val trackState = item?.let { tracksByObj[it] }
                                ?: throw JSError.JavaException(
                                    "TypeError",
                                    "Failed to construct 'MediaStream': element at index $i is not a MediaStreamTrack."
                                )
                            if (trackState !in initialTracks) {
                                initialTracks.add(trackState)
                            }
                        }
                    }
                }
                return createMediaStreamObject(
                    streamId = "ms-local-${localStreamOrdinal++}",
                    initialTracks = initialTracks
                ).jsObj
            }

            override fun name(): String = "MediaStream"
        }

        mediaStreamTrackEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to construct 'MediaStreamTrackEvent': Please use the 'new' operator."
                )

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'MediaStreamTrackEvent': 2 arguments required."
                    )
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val trackObj = initDict?.get("track", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
                if (trackObj === Null || tracksByObj[trackObj] == null) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'MediaStreamTrackEvent': Failed to read the 'track' property from 'MediaStreamTrackEventInit'."
                    )
                }
                return buildTrackEventObject(this, type, initDict, trackObj)
            }

            override fun name(): String = "MediaStreamTrackEvent"
        }

        mediaDevicesObj = buildMediaDevicesObject()

        for ((name, value) in listOf(
            "MediaDeviceInfo" to mediaDeviceInfoCtor,
            "InputDeviceInfo" to inputDeviceInfoCtor,
            "MediaDevices" to mediaDevicesCtor,
            "MediaStreamTrack" to mediaStreamTrackCtor,
            "MediaStream" to mediaStreamCtor,
            "MediaStreamTrackEvent" to mediaStreamTrackEventCtor
        )) {
            jsGlobal.setHidden(name, value)
            context.windowObj.setHidden(name, value)
        }

        val navObj = (context.windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject)
            ?: (jsGlobal.get("navigator", Scopable.OR_NULL) as? GenericObject)
        if (navObj != null) {
            navObj.defineProperty("mediaDevices", fn("get_mediaDevices") { _, _ -> mediaDevicesObj }, jsGlobal.NOOP)
            val legacyGetUserMedia = fn("getUserMedia") { _, params ->
                val constraintsObj = params.getOrNull(0)
                val successCb = params.getOrNull(1) as? BaseFunction
                val errorCb = params.getOrNull(2) as? BaseFunction
                if (successCb == null || errorCb == null) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to execute 'getUserMedia' on 'Navigator': 3 arguments required."
                    )
                }
                val res = executeUserOrDisplayMedia(constraintsObj, isDisplay = false)
                res.fold(
                    onSuccess = { streamObj -> successCb.call(navObj, streamObj) },
                    onFailure = { errObj -> errorCb.call(navObj, errObj) }
                )
                Undefined
            }
            navObj.setHidden("getUserMedia", legacyGetUserMedia)
            navObj.setHidden("webkitGetUserMedia", legacyGetUserMedia)
        }

        context.addHostEventListener(MediaCaptureWebViewFeaturePlugin.PLUGIN_ID) { eventName, _ ->
            if (eventName == MediaCaptureWebViewFeaturePlugin.EVT_DEVICE_CHANGE) {
                dispatchDeviceChangeEvent()
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean = false

    fun resetForNewDocument() {
        tracksByObj.clear()
        tracksById.clear()
        streamsByObj.clear()
        try {
            context.sendHostPluginRequest(
                pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                command = MediaCaptureWebViewFeaturePlugin.CMD_STOP_DOCUMENT_RESOURCES,
                payload = null
            )
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
    }

    internal fun resolveTrackStatesFromStream(streamObj: BaseObject?): List<JsTrackState>? =
        streamObj?.let { streamsByObj[it]?.tracks?.toList() }

    internal fun isMediaStream(obj: BaseObject?): Boolean =
        obj != null && streamsByObj.containsKey(obj)

    private fun buildMediaDevicesObject(): GenericObject {
        val obj = GenericObject(mediaDevicesCtor, jsGlobal)
        context.events.attachEventTargetMethods(obj, obj)
        obj.set("ondevicechange", Null)

        obj.setHidden("enumerateDevices", fn("enumerateDevices") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val raw = try {
                context.sendHostPluginRequest(
                    pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                    command = MediaCaptureWebViewFeaturePlugin.CMD_ENUMERATE_DEVICES,
                    payload = null
                )
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                promise.reject(domException("NotReadableError", t.message ?: "enumerateDevices failed"))
                return@fn promise
            }
            val list = raw?.arrayElements.orEmpty()
            val jsItems = Array<BaseObject?>(list.size) { idx ->
                buildDeviceInfoObject(list[idx])
            }
            promise.resolve(GenericArray(jsGlobal, jsGlobal.Array, jsItems))
            promise
        })

        obj.setHidden("getSupportedConstraints", fn("getSupportedConstraints") { _, _ ->
            GenericObject(jsGlobal).apply {
                for (key in com.nexustools.genericui.ext.capture.MediaCaptureManager.SUPPORTED_CONSTRAINTS) {
                    set(key, jsGlobal.wrap(true))
                }
            }
        })

        obj.setHidden("getUserMedia", fn("getUserMedia") { _, params ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val constraintsObj = params.getOrNull(0)
            executeUserOrDisplayMedia(constraintsObj, isDisplay = false).fold(
                onSuccess = { streamObj -> promise.resolve(streamObj) },
                onFailure = { errObj -> promise.reject(errObj) }
            )
            promise
        })

        obj.setHidden("getDisplayMedia", fn("getDisplayMedia") { _, params ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val constraintsObj = params.getOrNull(0)
            executeUserOrDisplayMedia(constraintsObj, isDisplay = true).fold(
                onSuccess = { streamObj -> promise.resolve(streamObj) },
                onFailure = { errObj -> promise.reject(errObj) }
            )
            promise
        })

        return obj
    }

    private fun dispatchDeviceChangeEvent() {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val evt = eventCtor?.construct(jsGlobal.wrap("devicechange")) as? GenericObject
            ?: GenericObject(jsGlobal).apply { set("type", jsGlobal.wrap("devicechange")) }
        evt.setHidden("isTrusted", jsGlobal.wrap(true))
        context.events.dispatchEventObject(mediaDevicesObj, evt)
    }

    private sealed class CaptureOutcome {
        class Success(val streamObj: GenericObject) : CaptureOutcome()
        class Failure(val errObj: BaseObject) : CaptureOutcome()

        inline fun fold(
            onSuccess: (GenericObject) -> Unit,
            onFailure: (BaseObject) -> Unit
        ) {
            when (this) {
                is Success -> onSuccess(streamObj)
                is Failure -> onFailure(errObj)
            }
        }
    }

    private fun executeUserOrDisplayMedia(
        constraintsObj: BaseObject?,
        isDisplay: Boolean
    ): CaptureOutcome {
        val parsedPayload = parseConstraintsPayload(constraintsObj, isDisplay)
        if (!isDisplay) {
            val audioEnabled = parsedPayload["audioEnabled"]?.asBoolean(false) ?: false
            val videoEnabled = parsedPayload["videoEnabled"]?.asBoolean(false) ?: false
            if (!audioEnabled && !videoEnabled) {
                return CaptureOutcome.Failure(
                    typeError("Failed to execute 'getUserMedia': At least one of audio and video must be requested.")
                )
            }
        }
        val command = if (isDisplay) {
            MediaCaptureWebViewFeaturePlugin.CMD_GET_DISPLAY_MEDIA
        } else {
            MediaCaptureWebViewFeaturePlugin.CMD_GET_USER_MEDIA
        }
        val reply = try {
            context.sendHostPluginRequest(
                pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                command = command,
                payload = parsedPayload
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            return CaptureOutcome.Failure(
                domException("NotReadableError", t.message ?: "Media capture host request failed.")
            )
        }
        if (reply == null || reply["ok"]?.asBoolean(false) != true) {
            val errName = reply?.get("errorName")?.asString()?.ifBlank { "NotReadableError" } ?: "NotReadableError"
            val errMsg = reply?.get("message")?.asString()?.ifBlank { "Media capture failed." } ?: "Media capture failed."
            val constraintName = reply?.get("constraintName")?.asString()
            return CaptureOutcome.Failure(
                domException(errName, errMsg, constraintName)
            )
        }

        val streamId = reply["streamId"]?.asString()?.takeIf { it.isNotBlank() }
            ?: "ms-local-${localStreamOrdinal++}"
        val rawTracks = reply["tracks"]?.arrayElements.orEmpty()
        val trackStates = rawTracks.map { buildTrackStateFromBinary(it) }
        val streamState = createMediaStreamObject(streamId, trackStates)
        return CaptureOutcome.Success(streamState.jsObj)
    }

    private fun buildDeviceInfoObject(item: BinaryValue): GenericObject {
        val kind = item["kind"]?.asString().orEmpty()
        val deviceId = item["deviceId"]?.asString().orEmpty()
        val label = item["label"]?.asString().orEmpty()
        val groupId = item["groupId"]?.asString().orEmpty()
        val isInput = kind == "audioinput" || kind == "videoinput"
        val ctor = if (isInput) inputDeviceInfoCtor else mediaDeviceInfoCtor

        val obj = GenericObject(ctor, jsGlobal)
        obj.defineProperty("deviceId", fn("get_deviceId") { _, _ -> jsGlobal.wrap(deviceId) }, jsGlobal.NOOP)
        obj.defineProperty("kind", fn("get_kind") { _, _ -> jsGlobal.wrap(kind) }, jsGlobal.NOOP)
        obj.defineProperty("label", fn("get_label") { _, _ -> jsGlobal.wrap(label) }, jsGlobal.NOOP)
        obj.defineProperty("groupId", fn("get_groupId") { _, _ -> jsGlobal.wrap(groupId) }, jsGlobal.NOOP)
        obj.setHidden("toJSON", fn("toJSON") { _, _ ->
            GenericObject(jsGlobal).apply {
                set("deviceId", jsGlobal.wrap(deviceId))
                set("kind", jsGlobal.wrap(kind))
                set("label", jsGlobal.wrap(label))
                set("groupId", jsGlobal.wrap(groupId))
            }
        })

        if (isInput) {
            val maxChannels = item["maxChannelCount"]?.asInt(2) ?: 2
            val maxFps = item["maxFrameRate"]?.asDouble(30.0) ?: 30.0
            val rates = item["supportedSampleRates"]?.arrayElements?.map { it.asInt() }.orEmpty()
            val widths = item["supportedWidths"]?.arrayElements?.map { it.asInt() }.orEmpty()
            val heights = item["supportedHeights"]?.arrayElements?.map { it.asInt() }.orEmpty()
            val facing = item["facingMode"]?.asString()

            obj.setHidden("getCapabilities", fn("getCapabilities") { _, _ ->
                GenericObject(jsGlobal).apply {
                    set("deviceId", jsGlobal.wrap(deviceId))
                    set("groupId", jsGlobal.wrap(groupId))
                    if (kind == "audioinput") {
                        set("channelCount", rangeObj(1.0, maxOf(1, maxChannels).toDouble()))
                        val minSr = (rates.minOrNull() ?: 8000).toDouble()
                        val maxSr = (rates.maxOrNull() ?: 48000).toDouble()
                        set("sampleRate", rangeObj(minSr, maxSr))
                        set("echoCancellation", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(true), jsGlobal.wrap(false))))
                        set("noiseSuppression", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(true), jsGlobal.wrap(false))))
                        set("autoGainControl", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(true), jsGlobal.wrap(false))))
                    } else {
                        val minW = (widths.minOrNull() ?: 1).toDouble()
                        val maxW = (widths.maxOrNull() ?: 1920).toDouble()
                        val minH = (heights.minOrNull() ?: 1).toDouble()
                        val maxH = (heights.maxOrNull() ?: 1080).toDouble()
                        set("width", rangeObj(minW, maxW))
                        set("height", rangeObj(minH, maxH))
                        set("frameRate", rangeObj(1.0, maxOf(30.0, maxFps)))
                        if (facing != null) {
                            set("facingMode", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(facing))))
                        }
                    }
                }
            })
        }
        return obj
    }

    private fun buildTrackStateFromBinary(item: BinaryValue): JsTrackState {
        val state = JsTrackState(
            id = item["id"]?.asString().orEmpty(),
            kind = item["kind"]?.asString().orEmpty(),
            label = item["label"]?.asString().orEmpty(),
            deviceId = item["deviceId"]?.asString().orEmpty(),
            readyState = item["state"]?.asString()?.ifBlank { "live" } ?: "live",
            enabled = item["enabled"]?.asBoolean(true) ?: true,
            muted = item["muted"]?.asBoolean(false) ?: false,
            sampleRate = item["sampleRate"]?.asInt(48000) ?: 48000,
            channelCount = item["channelCount"]?.asInt(1) ?: 1,
            echoCancellation = item["echoCancellation"]?.asBoolean(false) ?: false,
            noiseSuppression = item["noiseSuppression"]?.asBoolean(false) ?: false,
            autoGainControl = item["autoGainControl"]?.asBoolean(false) ?: false,
            width = item["width"]?.asInt(0) ?: 0,
            height = item["height"]?.asInt(0) ?: 0,
            frameRate = item["frameRate"]?.asDouble(30.0) ?: 30.0,
            facingMode = item["facingMode"]?.asString(),
            displaySurface = item["displaySurface"]?.asString()
        )
        attachTrackJsObject(state)
        return state
    }

    private fun attachTrackJsObject(state: JsTrackState): GenericObject {
        val obj = GenericObject(mediaStreamTrackCtor, jsGlobal)
        state.jsObj = obj
        tracksByObj[obj] = state
        tracksById[state.id] = state
        context.events.attachEventTargetMethods(obj, obj)

        obj.defineProperty("id", fn("get_id") { _, _ -> jsGlobal.wrap(state.id) }, jsGlobal.NOOP)
        obj.defineProperty("kind", fn("get_kind") { _, _ -> jsGlobal.wrap(state.kind) }, jsGlobal.NOOP)
        obj.defineProperty("label", fn("get_label") { _, _ -> jsGlobal.wrap(state.label) }, jsGlobal.NOOP)
        obj.defineProperty("readyState", fn("get_readyState") { _, _ -> jsGlobal.wrap(state.readyState) }, jsGlobal.NOOP)
        obj.defineProperty("muted", fn("get_muted") { _, _ -> jsGlobal.wrap(state.muted) }, jsGlobal.NOOP)
        obj.defineProperty(
            "enabled",
            fn("get_enabled") { _, _ -> jsGlobal.wrap(state.enabled) },
            fn("set_enabled") { _, p ->
                val next = p.getOrNull(0)?.toBool() ?: true
                state.enabled = next
                try {
                    context.sendHostPluginRequest(
                        pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                        command = MediaCaptureWebViewFeaturePlugin.CMD_SET_TRACK_ENABLED,
                        payload = BinaryValue.ofObject(
                            linkedMapOf(
                                "trackId" to BinaryValue.ofString(state.id),
                                "enabled" to BinaryValue.ofBoolean(next)
                            )
                        )
                    )
                } catch (caughtEx2: Throwable) {
                    if (caughtEx2 is CancellationException) throw caughtEx2
                    if (caughtEx2 is Error) throw caughtEx2
                    catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
                }
                Undefined
            }
        )
        obj.set("onmute", Null)
        obj.set("onunmute", Null)
        obj.set("onended", Null)

        obj.setHidden("stop", fn("stop") { _, _ ->
            if (state.readyState != "ended") {
                state.readyState = "ended"
                try {
                    context.sendHostPluginRequest(
                        pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                        command = MediaCaptureWebViewFeaturePlugin.CMD_STOP_TRACK,
                        payload = BinaryValue.ofObject(linkedMapOf("trackId" to BinaryValue.ofString(state.id)))
                    )
                } catch (caughtEx3: Throwable) {
                    if (caughtEx3 is CancellationException) throw caughtEx3
                    if (caughtEx3 is Error) throw caughtEx3
                    catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
                }
                dispatchSimpleEvent(obj, "ended")
            }
            Undefined
        })

        obj.setHidden("clone", fn("clone") { _, _ ->
            val reply = try {
                context.sendHostPluginRequest(
                    pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                    command = MediaCaptureWebViewFeaturePlugin.CMD_CLONE_TRACK,
                    payload = BinaryValue.ofObject(linkedMapOf("trackId" to BinaryValue.ofString(state.id)))
                )
            } catch (caughtEx4: Throwable) {
                if (caughtEx4 is CancellationException) throw caughtEx4
                if (caughtEx4 is Error) throw caughtEx4
                catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
                null
            }
            val trackBin = reply?.get("track")
            if (reply?.get("ok")?.asBoolean(false) == true && trackBin != null) {
                buildTrackStateFromBinary(trackBin).jsObj
            } else {
                val localClone = JsTrackState(
                    id = "${state.id}-clone",
                    kind = state.kind,
                    label = state.label,
                    deviceId = state.deviceId,
                    readyState = state.readyState,
                    enabled = state.enabled,
                    muted = state.muted,
                    sampleRate = state.sampleRate,
                    channelCount = state.channelCount,
                    echoCancellation = state.echoCancellation,
                    noiseSuppression = state.noiseSuppression,
                    autoGainControl = state.autoGainControl,
                    width = state.width,
                    height = state.height,
                    frameRate = state.frameRate,
                    facingMode = state.facingMode,
                    displaySurface = state.displaySurface
                )
                attachTrackJsObject(localClone)
            }
        })

        obj.setHidden("getSettings", fn("getSettings") { _, _ ->
            GenericObject(jsGlobal).apply {
                set("deviceId", jsGlobal.wrap(state.deviceId))
                if (state.kind == "audio") {
                    set("sampleRate", jsGlobal.wrap(state.sampleRate.toDouble()))
                    set("channelCount", jsGlobal.wrap(state.channelCount.toDouble()))
                    set("echoCancellation", jsGlobal.wrap(state.echoCancellation))
                    set("noiseSuppression", jsGlobal.wrap(state.noiseSuppression))
                    set("autoGainControl", jsGlobal.wrap(state.autoGainControl))
                } else {
                    if (state.width > 0) set("width", jsGlobal.wrap(state.width.toDouble()))
                    if (state.height > 0) set("height", jsGlobal.wrap(state.height.toDouble()))
                    if (state.frameRate > 0.0) set("frameRate", jsGlobal.wrap(state.frameRate))
                    if (state.facingMode != null) set("facingMode", jsGlobal.wrap(state.facingMode))
                    if (state.displaySurface != null) set("displaySurface", jsGlobal.wrap(state.displaySurface))
                }
            }
        })

        obj.setHidden("getCapabilities", fn("getCapabilities") { _, _ ->
            GenericObject(jsGlobal).apply {
                set("deviceId", jsGlobal.wrap(state.deviceId))
                if (state.kind == "audio") {
                    set("sampleRate", rangeObj(8000.0, maxOf(48000, state.sampleRate).toDouble()))
                    set("channelCount", rangeObj(1.0, maxOf(2, state.channelCount).toDouble()))
                    set("echoCancellation", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(true), jsGlobal.wrap(false))))
                    set("noiseSuppression", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(true), jsGlobal.wrap(false))))
                    set("autoGainControl", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(true), jsGlobal.wrap(false))))
                } else {
                    set("width", rangeObj(1.0, maxOf(1920, state.width).toDouble()))
                    set("height", rangeObj(1.0, maxOf(1080, state.height).toDouble()))
                    set("frameRate", rangeObj(1.0, maxOf(60.0, state.frameRate)))
                    if (state.facingMode != null) {
                        set("facingMode", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(state.facingMode))))
                    }
                }
            }
        })

        obj.setHidden("getConstraints", fn("getConstraints") { _, _ ->
            GenericObject(jsGlobal).apply {
                for ((k, v) in state.appliedConstraints) {
                    when (v) {
                        is Boolean -> set(k, jsGlobal.wrap(v))
                        is Number -> set(k, jsGlobal.wrap(v.toDouble()))
                        is String -> set(k, jsGlobal.wrap(v))
                    }
                }
            }
        })

        obj.setHidden("applyConstraints", fn("applyConstraints") { _, params ->
            val arg = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null } as? GenericObject
            if (arg != null) {
                for (k in arg.keys()) {
                    val v = arg.get(k, Scopable.OR_NULL)
                    when {
                        v == null || v === Undefined || v === Null -> Unit
                        v is com.nexustools.njs.runtime.JSBoolean.Instance -> state.appliedConstraints[k] = v.toBool()
                        v is com.nexustools.njs.runtime.JSNumber.Instance -> state.appliedConstraints[k] = v.toDouble()
                        else -> state.appliedConstraints[k] = v.toString()
                    }
                }
            }
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            promise.resolve(Undefined)
            promise
        })

        return obj
    }

    private fun createMediaStreamObject(
        streamId: String,
        initialTracks: List<JsTrackState>
    ): JsStreamState {
        val obj = GenericObject(mediaStreamCtor, jsGlobal)
        val state = JsStreamState(id = streamId, tracks = initialTracks.toMutableList(), jsObj = obj)
        streamsByObj[obj] = state
        context.events.attachEventTargetMethods(obj, obj)

        obj.defineProperty("id", fn("get_id") { _, _ -> jsGlobal.wrap(state.id) }, jsGlobal.NOOP)
        obj.defineProperty("active", fn("get_active") { _, _ ->
            jsGlobal.wrap(state.tracks.any { it.readyState == "live" })
        }, jsGlobal.NOOP)
        obj.set("onaddtrack", Null)
        obj.set("onremovetrack", Null)

        obj.setHidden("getTracks", fn("getTracks") { _, _ ->
            val items = Array<BaseObject?>(state.tracks.size) { i -> state.tracks[i].jsObj }
            GenericArray(jsGlobal, jsGlobal.Array, items)
        })
        obj.setHidden("getAudioTracks", fn("getAudioTracks") { _, _ ->
            val audio = state.tracks.filter { it.kind == "audio" }
            val items = Array<BaseObject?>(audio.size) { i -> audio[i].jsObj }
            GenericArray(jsGlobal, jsGlobal.Array, items)
        })
        obj.setHidden("getVideoTracks", fn("getVideoTracks") { _, _ ->
            val video = state.tracks.filter { it.kind == "video" }
            val items = Array<BaseObject?>(video.size) { i -> video[i].jsObj }
            GenericArray(jsGlobal, jsGlobal.Array, items)
        })
        obj.setHidden("getTrackById", fn("getTrackById") { _, params ->
            val id = params.getOrNull(0)?.toString().orEmpty()
            state.tracks.firstOrNull { it.id == id }?.jsObj ?: Null
        })
        obj.setHidden("addTrack", fn("addTrack") { _, params ->
            val trackArg = params.getOrNull(0)
            val trackState = trackArg?.let { tracksByObj[it] }
                ?: throw JSError.JavaException(
                    "TypeError",
                    "Failed to execute 'addTrack' on 'MediaStream': parameter 1 is not of type 'MediaStreamTrack'."
                )
            if (trackState !in state.tracks) {
                state.tracks.add(trackState)
                val evt = buildTrackEventObject(mediaStreamTrackEventCtor, "addtrack", null, trackState.jsObj)
                evt.setHidden("isTrusted", jsGlobal.wrap(true))
                context.events.dispatchEventObject(obj, evt)
            }
            Undefined
        })
        obj.setHidden("removeTrack", fn("removeTrack") { _, params ->
            val trackArg = params.getOrNull(0)
            val trackState = trackArg?.let { tracksByObj[it] }
                ?: throw JSError.JavaException(
                    "TypeError",
                    "Failed to execute 'removeTrack' on 'MediaStream': parameter 1 is not of type 'MediaStreamTrack'."
                )
            if (state.tracks.remove(trackState)) {
                val evt = buildTrackEventObject(mediaStreamTrackEventCtor, "removetrack", null, trackState.jsObj)
                evt.setHidden("isTrusted", jsGlobal.wrap(true))
                context.events.dispatchEventObject(obj, evt)
            }
            Undefined
        })
        obj.setHidden("clone", fn("clone") { _, _ ->
            val clonedTracks = state.tracks.map { t ->
                val cloneFn = t.jsObj.get("clone", Scopable.OR_NULL) as? BaseFunction
                val clonedObj = cloneFn?.call(t.jsObj)
                clonedObj?.let { tracksByObj[it] } ?: t
            }
            createMediaStreamObject(
                streamId = "ms-local-${localStreamOrdinal++}",
                initialTracks = clonedTracks
            ).jsObj
        })

        return state
    }

    private fun parseConstraintsPayload(
        constraintsObj: BaseObject?,
        isDisplay: Boolean
    ): BinaryValue {
        if (constraintsObj == null || constraintsObj === Undefined || constraintsObj === Null) {
            return BinaryValue.ofObject(
                linkedMapOf(
                    "audioEnabled" to BinaryValue.ofBoolean(false),
                    "videoEnabled" to BinaryValue.ofBoolean(isDisplay)
                )
            )
        }
        val fields = linkedMapOf<String, BinaryValue>()
        val rawAudio = constraintsObj.get("audio", Scopable.OR_NULL)
        val rawVideo = constraintsObj.get("video", Scopable.OR_NULL)

        val audioIsDict = isConstraintDictionary(rawAudio)
        val videoIsDict = isConstraintDictionary(rawVideo)

        val audioEnabled = when {
            rawAudio == null || rawAudio === Undefined || rawAudio === Null -> false
            audioIsDict -> true
            else -> rawAudio.toBool()
        }
        val videoEnabled = when {
            rawVideo == null || rawVideo === Undefined || rawVideo === Null -> isDisplay
            videoIsDict -> true
            else -> rawVideo.toBool()
        }
        fields["audioEnabled"] = BinaryValue.ofBoolean(audioEnabled)
        fields["videoEnabled"] = BinaryValue.ofBoolean(videoEnabled)

        if (audioIsDict && rawAudio != null) {
            val (devId, devExact) = readConstraintString(rawAudio.get("deviceId", Scopable.OR_NULL))
            if (devId != null) fields["audioDeviceId"] = BinaryValue.ofString(devId)
            fields["audioDeviceIdExact"] = BinaryValue.ofBoolean(devExact)
            readConstraintNumber(rawAudio.get("sampleRate", Scopable.OR_NULL))?.let {
                fields["sampleRate"] = BinaryValue.ofInt(it.toInt())
            }
            readConstraintNumber(rawAudio.get("channelCount", Scopable.OR_NULL))?.let {
                fields["channelCount"] = BinaryValue.ofInt(it.toInt())
            }
            readConstraintBool(rawAudio.get("echoCancellation", Scopable.OR_NULL))?.let {
                fields["echoCancellation"] = BinaryValue.ofBoolean(it)
            }
            readConstraintBool(rawAudio.get("noiseSuppression", Scopable.OR_NULL))?.let {
                fields["noiseSuppression"] = BinaryValue.ofBoolean(it)
            }
            readConstraintBool(rawAudio.get("autoGainControl", Scopable.OR_NULL))?.let {
                fields["autoGainControl"] = BinaryValue.ofBoolean(it)
            }
            if (isDisplay) fields["systemAudio"] = BinaryValue.ofBoolean(true)
        } else if (isDisplay && audioEnabled) {
            fields["systemAudio"] = BinaryValue.ofBoolean(true)
        }

        if (videoIsDict && rawVideo != null) {
            val (devId, devExact) = readConstraintString(rawVideo.get("deviceId", Scopable.OR_NULL))
            if (devId != null) fields["videoDeviceId"] = BinaryValue.ofString(devId)
            fields["videoDeviceIdExact"] = BinaryValue.ofBoolean(devExact)
            readConstraintNumber(rawVideo.get("width", Scopable.OR_NULL))?.let {
                fields["width"] = BinaryValue.ofInt(it.toInt())
            }
            readConstraintNumber(rawVideo.get("height", Scopable.OR_NULL))?.let {
                fields["height"] = BinaryValue.ofInt(it.toInt())
            }
            readConstraintNumber(rawVideo.get("frameRate", Scopable.OR_NULL))?.let {
                fields["frameRate"] = BinaryValue.ofDouble(it)
            }
            val (facing, facingExact) = readConstraintString(rawVideo.get("facingMode", Scopable.OR_NULL))
            if (facing != null) fields["facingMode"] = BinaryValue.ofString(facing)
            fields["facingModeExact"] = BinaryValue.ofBoolean(facingExact)
            val (surface, _) = readConstraintString(rawVideo.get("displaySurface", Scopable.OR_NULL))
            if (surface != null) fields["displaySurface"] = BinaryValue.ofString(surface)
        }

        return BinaryValue.ofObject(fields)
    }

    private fun isConstraintDictionary(raw: BaseObject?): Boolean =
        raw is GenericObject &&
            raw !is JSBoolean.Instance &&
            raw !is JSNumber.Instance &&
            raw !is JSString.Instance &&
            raw !is Symbol.Instance &&
            raw !is BaseFunction

    private fun readConstraintString(raw: BaseObject?): Pair<String?, Boolean> {
        if (raw == null || raw === Undefined || raw === Null) return null to false
        if (isConstraintDictionary(raw)) {
            val exact = raw.get("exact", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            if (exact != null) return exact.toString() to true
            val ideal = raw.get("ideal", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            if (ideal != null) return ideal.toString() to false
            return null to false
        }
        return raw.toString() to false
    }

    private fun readConstraintNumber(raw: BaseObject?): Double? {
        if (raw == null || raw === Undefined || raw === Null) return null
        val d = if (isConstraintDictionary(raw)) {
            val picked = raw.get("exact", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                ?: raw.get("ideal", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                ?: raw.get("max", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                ?: raw.get("min", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            picked?.toDouble() ?: Double.NaN
        } else {
            raw.toDouble()
        }
        return if (d.isNaN() || d <= 0.0) null else d
    }

    private fun readConstraintBool(raw: BaseObject?): Boolean? {
        if (raw == null || raw === Undefined || raw === Null) return null
        if (isConstraintDictionary(raw)) {
            val picked = raw.get("exact", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                ?: raw.get("ideal", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            return picked?.toBool()
        }
        return raw.toBool()
    }

    private fun rangeObj(minVal: Double, maxVal: Double): GenericObject =
        GenericObject(jsGlobal).apply {
            set("min", jsGlobal.wrap(minVal))
            set("max", jsGlobal.wrap(maxVal))
        }

    private fun buildTrackEventObject(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?,
        trackObj: BaseObject
    ): GenericObject {
        val bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false

        return GenericObject(ctor, jsGlobal).apply {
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
            set("track", trackObj)
            setHidden("__stopProp", jsGlobal.wrap(false))
            setHidden("__stopImm", jsGlobal.wrap(false))
            setHidden("__inPassive", jsGlobal.wrap(false))
            setHidden("preventDefault", fn("preventDefault") { _this, _ ->
                if (_this.get("cancelable").toBool() && !_this.get("__inPassive").toBool()) {
                    (_this as? GenericObject)?.setHidden("defaultPrevented", jsGlobal.wrap(true))
                }
                Undefined
            })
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

    private fun dispatchSimpleEvent(target: GenericObject, type: String) {
        context.events.dispatchSimpleEvent(target, type, bubbles = false, cancelable = false)
    }

    private fun domException(
        name: String,
        message: String,
        constraintName: String? = null
    ): BaseObject {
        val ctorName = if (name == "OverconstrainedError") "OverconstrainedError" else "DOMException"
        val ctor = jsGlobal.get(ctorName, Scopable.OR_NULL) as? BaseFunction
            ?: (jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction)
        val obj = ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )
        if (constraintName != null && obj is GenericObject) {
            obj.set("constraint", jsGlobal.wrap(constraintName))
        }
        return obj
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

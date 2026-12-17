package com.nexustools.genericui.ext.capture.webview

import kotlin.coroutines.cancellation.CancellationException

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.capture.MediaStreamRecorderEncoder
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
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined

/**
 * Installs W3C MediaStream Recording APIs (`MediaRecorder`, `BlobEvent`,
 * `MediaRecorder.isTypeSupported(mimeType)`, `start(timeslice?)`, `stop()`, `pause()`, `resume()`,
 * `requestData()`, and `ondataavailable`/`onstart`/`onstop`/`onpause`/`onresume`/`onerror`
 * delivering real `Blob` instances with encoded audio/WebM or WAV bytes) onto an NJS WebView
 * worker runtime.
 */
internal class NjsMediaRecorderBridge(
    private val context: WebViewWorkerPluginContext,
    private val captureBridge: NjsMediaCaptureBridge
) {
    private class RecorderState(
        val streamObj: BaseObject,
        val jsObj: GenericObject,
        var mimeType: String,
        var audioBitsPerSecond: Int,
        var videoBitsPerSecond: Int,
        var state: String = "inactive",
        var hostRecorderId: String? = null,
        var timesliceTimerId: Int? = null
    )

    private val jsGlobal = context.jsGlobal
    private val recordersByObj = LinkedHashMap<BaseObject, RecorderState>()

    private lateinit var blobEventCtor: AbstractFunction
    private lateinit var mediaRecorderCtor: AbstractFunction

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction

        blobEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to construct 'BlobEvent': Please use the 'new' operator."
                )

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'BlobEvent': 2 arguments required."
                    )
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val dataBlob = initDict?.get("data", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    ?: throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'BlobEvent': Failed to read the 'data' property from 'BlobEventInit'."
                    )
                val timecode = initDict.get("timecode", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toDouble()
                    ?.takeIf { !it.isNaN() }
                    ?: context.scheduler.nowMs()
                return buildBlobEventObject(this, type, initDict, dataBlob, timecode)
            }

            override fun name(): String = "BlobEvent"
        }

        mediaRecorderCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException(
                    "TypeError",
                    "Failed to construct 'MediaRecorder': Please use the 'new' operator."
                )

            override fun construct(vararg params: BaseObject): BaseObject {
                val streamArg = params.getOrNull(0)
                if (streamArg == null || !captureBridge.isMediaStream(streamArg)) {
                    throw JSError.JavaException(
                        "TypeError",
                        "Failed to construct 'MediaRecorder': parameter 1 is not of type 'MediaStream'."
                    )
                }
                val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val requestedMime = opts?.get("mimeType", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toString()
                    .orEmpty()
                if (requestedMime.isNotEmpty() && !MediaStreamRecorderEncoder.isMimeTypeSupported(requestedMime)) {
                    throw JSError.Thrown(
                        domException("NotSupportedError", "Failed to construct 'MediaRecorder': Unsupported mimeType '$requestedMime'.")
                    )
                }
                val bps = opts?.get("bitsPerSecond", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toInt()
                    ?.takeIf { it > 0 }
                val audioBps = opts?.get("audioBitsPerSecond", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toInt()
                    ?.takeIf { it > 0 }
                    ?: bps
                    ?: 128_000
                val videoBps = opts?.get("videoBitsPerSecond", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toInt()
                    ?.takeIf { it > 0 }
                    ?: bps
                    ?: 2_500_000

                return createMediaRecorderObject(
                    ctor = this,
                    streamObj = streamArg,
                    requestedMime = requestedMime,
                    audioBitsPerSecond = audioBps,
                    videoBitsPerSecond = videoBps
                )
            }

            override fun name(): String = "MediaRecorder"
        }

        mediaRecorderCtor.setHidden("isTypeSupported", fn("isTypeSupported") { _, params ->
            val mime = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            jsGlobal.wrap(MediaStreamRecorderEncoder.isMimeTypeSupported(mime))
        })

        for ((name, value) in listOf(
            "BlobEvent" to blobEventCtor,
            "MediaRecorder" to mediaRecorderCtor
        )) {
            jsGlobal.setHidden(name, value)
            context.windowObj.setHidden(name, value)
        }
    }

    fun hasPendingAsyncWork(): Boolean =
        recordersByObj.values.any { it.state != "inactive" && it.timesliceTimerId != null }

    fun resetForNewDocument() {
        for (state in recordersByObj.values) {
            state.timesliceTimerId?.let { context.scheduler.clearTimer(it) }
            state.timesliceTimerId = null
            state.state = "inactive"
            state.hostRecorderId = null
        }
        recordersByObj.clear()
    }

    private fun createMediaRecorderObject(
        ctor: BaseFunction,
        streamObj: BaseObject,
        requestedMime: String,
        audioBitsPerSecond: Int,
        videoBitsPerSecond: Int
    ): GenericObject {
        val inst = GenericObject(ctor, jsGlobal)
        val tracks = captureBridge.resolveTrackStatesFromStream(streamObj).orEmpty()
        val resolvedMime = try {
            MediaStreamRecorderEncoder.resolveMimeType(
                hasAudio = tracks.any { it.kind == "audio" },
                hasVideo = tracks.any { it.kind == "video" },
                requestedMimeType = requestedMime
            )
        } catch (e: UnsupportedBackendCapabilityException) {
            throw JSError.Thrown(
                domException("NotSupportedError", e.message ?: "Unsupported MediaRecorder mimeType '$requestedMime'.")
            )
        }
        val state = RecorderState(
            streamObj = streamObj,
            jsObj = inst,
            mimeType = resolvedMime,
            audioBitsPerSecond = audioBitsPerSecond,
            videoBitsPerSecond = videoBitsPerSecond
        )
        recordersByObj[inst] = state
        context.events.attachEventTargetMethods(inst, inst)

        inst.defineProperty("stream", fn("get_stream") { _, _ -> state.streamObj }, jsGlobal.NOOP)
        inst.defineProperty("mimeType", fn("get_mimeType") { _, _ -> jsGlobal.wrap(state.mimeType) }, jsGlobal.NOOP)
        inst.defineProperty("state", fn("get_state") { _, _ -> jsGlobal.wrap(state.state) }, jsGlobal.NOOP)
        inst.defineProperty(
            "audioBitsPerSecond",
            fn("get_audioBitsPerSecond") { _, _ -> jsGlobal.wrap(state.audioBitsPerSecond.toDouble()) },
            jsGlobal.NOOP
        )
        inst.defineProperty(
            "videoBitsPerSecond",
            fn("get_videoBitsPerSecond") { _, _ -> jsGlobal.wrap(state.videoBitsPerSecond.toDouble()) },
            jsGlobal.NOOP
        )

        for (handler in listOf("ondataavailable", "onstart", "onstop", "onpause", "onresume", "onerror")) {
            inst.set(handler, Null)
        }

        inst.setHidden("start", fn("start") { _, params ->
            if (state.state != "inactive") {
                throw JSError.Thrown(
                    domException("InvalidStateError", "Failed to execute 'start' on 'MediaRecorder': The MediaRecorder's state is '${state.state}'.")
                )
            }
            val currentTracks = captureBridge.resolveTrackStatesFromStream(state.streamObj).orEmpty()
            val liveTrackIds = currentTracks.filter { it.readyState == "live" }.map { it.id }
            if (liveTrackIds.isEmpty()) {
                throw JSError.Thrown(
                    domException("InvalidStateError", "Failed to execute 'start' on 'MediaRecorder': MediaStream has no live tracks.")
                )
            }
            val timesliceMs = params.getOrNull(0)
                ?.takeIf { it !== Undefined && it !== Null }
                ?.toDouble()
                ?.takeIf { !it.isNaN() && it > 0.0 }
                ?.toLong()

            val payload = linkedMapOf<String, BinaryValue>(
                "trackIds" to BinaryValue.ofArray(liveTrackIds.map { BinaryValue.ofString(it) }),
                "mimeType" to BinaryValue.ofString(state.mimeType),
                "audioBitsPerSecond" to BinaryValue.ofInt(state.audioBitsPerSecond),
                "videoBitsPerSecond" to BinaryValue.ofInt(state.videoBitsPerSecond)
            )
            if (timesliceMs != null) {
                payload["timeslice"] = BinaryValue.ofLong(timesliceMs)
            }

            val reply = context.sendHostPluginRequest(
                pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                command = MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_START,
                payload = BinaryValue.ofObject(payload)
            )
            if (reply?.get("ok")?.asBoolean(false) != true) {
                val errName = reply?.get("errorName")?.asString() ?: "NotSupportedError"
                val errMsg = reply?.get("message")?.asString() ?: "Failed to start MediaRecorder."
                throw JSError.Thrown(domException(errName, errMsg))
            }

            state.hostRecorderId = reply["recorderId"]?.asString()
            reply["mimeType"]?.asString()?.takeIf { it.isNotBlank() }?.let { state.mimeType = it }
            state.state = "recording"

            context.scheduler.queueMicrotask {
                if (state.state == "recording") {
                    context.events.dispatchSimpleEvent(inst, "start", bubbles = false, cancelable = false)
                }
            }

            state.timesliceTimerId?.let { context.scheduler.clearTimer(it) }
            state.timesliceTimerId = if (timesliceMs != null && timesliceMs > 0L) {
                context.scheduler.setInterval(timesliceMs.toDouble()) {
                    if (state.state == "recording") {
                        performRequestData(state)
                    }
                }
            } else {
                null
            }
            Undefined
        })

        inst.setHidden("pause", fn("pause") { _, _ ->
            if (state.state == "inactive") {
                throw JSError.Thrown(
                    domException("InvalidStateError", "Failed to execute 'pause' on 'MediaRecorder': The MediaRecorder's state is 'inactive'.")
                )
            }
            if (state.state == "recording") {
                state.state = "paused"
                val rid = state.hostRecorderId
                if (rid != null) {
                    context.sendHostPluginRequest(
                        pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                        command = MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_PAUSE,
                        payload = BinaryValue.ofObject(linkedMapOf("recorderId" to BinaryValue.ofString(rid)))
                    )
                }
                context.scheduler.queueMicrotask {
                    context.events.dispatchSimpleEvent(inst, "pause", bubbles = false, cancelable = false)
                }
            }
            Undefined
        })

        inst.setHidden("resume", fn("resume") { _, _ ->
            if (state.state == "inactive") {
                throw JSError.Thrown(
                    domException("InvalidStateError", "Failed to execute 'resume' on 'MediaRecorder': The MediaRecorder's state is 'inactive'.")
                )
            }
            if (state.state == "paused") {
                state.state = "recording"
                val rid = state.hostRecorderId
                if (rid != null) {
                    context.sendHostPluginRequest(
                        pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                        command = MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_RESUME,
                        payload = BinaryValue.ofObject(linkedMapOf("recorderId" to BinaryValue.ofString(rid)))
                    )
                }
                context.scheduler.queueMicrotask {
                    context.events.dispatchSimpleEvent(inst, "resume", bubbles = false, cancelable = false)
                }
            }
            Undefined
        })

        inst.setHidden("requestData", fn("requestData") { _, _ ->
            if (state.state == "inactive") {
                throw JSError.Thrown(
                    domException("InvalidStateError", "Failed to execute 'requestData' on 'MediaRecorder': The MediaRecorder's state is 'inactive'.")
                )
            }
            performRequestData(state)
            Undefined
        })

        inst.setHidden("stop", fn("stop") { _, _ ->
            if (state.state == "inactive") {
                return@fn Undefined
            }
            state.timesliceTimerId?.let { context.scheduler.clearTimer(it) }
            state.timesliceTimerId = null
            val rid = state.hostRecorderId
            state.hostRecorderId = null
            state.state = "inactive"

            val reply = if (rid != null) {
                context.sendHostPluginRequest(
                    pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                    command = MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_STOP,
                    payload = BinaryValue.ofObject(linkedMapOf("recorderId" to BinaryValue.ofString(rid)))
                )
            } else {
                null
            }
            context.scheduler.queueMicrotask {
                if (reply != null && reply["hasChunk"]?.asBoolean(false) == true) {
                    emitDataAvailableFromReply(state, reply)
                }
                context.events.dispatchSimpleEvent(inst, "stop", bubbles = false, cancelable = false)
            }
            Undefined
        })

        return inst
    }

    private fun performRequestData(state: RecorderState) {
        val rid = state.hostRecorderId ?: return
        val reply = try {
            context.sendHostPluginRequest(
                pluginId = MediaCaptureWebViewFeaturePlugin.PLUGIN_ID,
                command = MediaCaptureWebViewFeaturePlugin.CMD_RECORDER_REQUEST_DATA,
                payload = BinaryValue.ofObject(linkedMapOf("recorderId" to BinaryValue.ofString(rid)))
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (t is Error) throw t
            dispatchRecorderError(state.jsObj, t.message ?: "MediaRecorder requestData failed")
            return
        }
        if (reply?.get("ok")?.asBoolean(false) == true && reply["hasChunk"]?.asBoolean(false) == true) {
            emitDataAvailableFromReply(state, reply)
        }
    }

    private fun emitDataAvailableFromReply(state: RecorderState, reply: BinaryValue) {
        val bytes = reply["bytes"]?.bytesOrNull() ?: ByteArray(0)
        val mime = reply["mimeType"]?.asString()?.ifBlank { state.mimeType } ?: state.mimeType
        val timecode = reply["timestampMs"]?.asDouble(context.scheduler.nowMs()) ?: context.scheduler.nowMs()
        val blob = createBlobFromBytes(bytes, mime)
        val evt = buildBlobEventObject(blobEventCtor, "dataavailable", null, blob, timecode)
        evt.setHidden("isTrusted", jsGlobal.wrap(true))
        context.events.dispatchEventObject(state.jsObj, evt)
    }

    private fun dispatchRecorderError(target: GenericObject, message: String) {
        val errObj = domException("UnknownError", message)
        context.events.dispatchSimpleEvent(
            targetKey = target,
            type = "error",
            bubbles = false,
            cancelable = false,
            extraProps = { ev -> ev.set("error", errObj) }
        )
    }

    private fun createBlobFromBytes(bytes: ByteArray, mimeType: String): BaseObject {
        val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        val u8 = Uint8Array.Instance(jsGlobal, rawUint8Ctor, bytes)
        val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
        if (blobCtor != null) {
            val parts = GenericArray(jsGlobal, jsGlobal.Array, arrayOf(u8))
            val opts = GenericObject(jsGlobal).apply {
                set("type", jsGlobal.wrap(mimeType))
            }
            return blobCtor.construct(parts, opts)
        }
        return GenericObject(jsGlobal).apply {
            setHidden("__bytes", u8)
            defineProperty("size", fn("get_size") { _, _ -> jsGlobal.wrap(bytes.size.toDouble()) }, jsGlobal.NOOP)
            defineProperty("type", fn("get_type") { _, _ -> jsGlobal.wrap(mimeType) }, jsGlobal.NOOP)
        }
    }

    private fun buildBlobEventObject(
        ctor: BaseFunction,
        type: String,
        initDict: BaseObject?,
        dataBlob: BaseObject,
        timecode: Double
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
            set("data", dataBlob)
            set("timecode", jsGlobal.wrap(timecode))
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

    private fun domException(name: String, message: String): BaseObject =
        (jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction)
            ?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}

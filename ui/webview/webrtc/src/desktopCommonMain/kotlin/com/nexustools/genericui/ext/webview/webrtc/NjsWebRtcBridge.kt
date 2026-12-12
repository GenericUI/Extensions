package com.nexustools.genericui.ext.webview.webrtc

import com.nexustools.knode.webrtc.SdpParser
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Polyfills
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Float32Array
import com.nexustools.njs.runtime.Float64Array
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Int16Array
import com.nexustools.njs.runtime.Int32Array
import com.nexustools.njs.runtime.Int8Array
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Uint16Array
import com.nexustools.njs.runtime.Uint32Array
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined

/**
 * Installs full W3C WebRTC 1.0 globals (`RTCPeerConnection`, `webkitRTCPeerConnection`,
 * `RTCDataChannel`, `RTCSessionDescription`, `RTCIceCandidate`, `RTCPeerConnectionIceEvent`,
 * `RTCDataChannelEvent`, `RTCSctpTransport`, `RTCIceTransport`, `RTCRtpSender`, `RTCRtpReceiver`,
 * `RTCRtpTransceiver`, `RTCCertificate`, `RTCStatsReport`) onto an isolated desktop WebView worker.
 */
internal class NjsWebRtcBridge(
    private val context: WebViewWorkerPluginContext
) {
    private data class QueuedHostEvent(
        val epoch: Int,
        val eventName: String,
        val payload: BinaryValue
    )

    private class DataChannelJsState(
        val peerId: String,
        val channelKey: String,
        val jsObj: GenericObject,
        var label: String,
        var ordered: Boolean,
        var maxPacketLifeTime: Int?,
        var maxRetransmits: Int?,
        var protocol: String,
        var negotiated: Boolean,
        var id: Int?,
        var readyState: String,
        var bufferedAmount: Long,
        var bufferedAmountLowThreshold: Long = 0L,
        var binaryType: String = "blob"
    )

    private class PeerJsState(
        val peerId: String,
        val jsObj: GenericObject,
        val iceTransportObj: GenericObject,
        val sctpTransportObj: GenericObject,
        var configSnapshot: BinaryValue
    ) {
        var snapshot: BinaryValue? = null
        var closed: Boolean = false
    }

    private val jsGlobal = context.jsGlobal
    private val lock = KNodePlatformLock()

    private lateinit var peerConnectionCtor: AbstractFunction
    private lateinit var dataChannelCtor: AbstractFunction
    private lateinit var sessionDescriptionCtor: AbstractFunction
    private lateinit var iceCandidateCtor: AbstractFunction
    private lateinit var peerIceEventCtor: AbstractFunction
    private lateinit var dataChannelEventCtor: AbstractFunction
    private lateinit var sctpTransportCtor: AbstractFunction
    private lateinit var iceTransportCtor: AbstractFunction
    private lateinit var rtpSenderCtor: AbstractFunction
    private lateinit var rtpReceiverCtor: AbstractFunction
    private lateinit var rtpTransceiverCtor: AbstractFunction
    private lateinit var certificateCtor: AbstractFunction
    private lateinit var statsReportCtor: AbstractFunction

    private val peersByJsObj = LinkedHashMap<BaseObject, PeerJsState>()
    private val peersById = LinkedHashMap<String, PeerJsState>()
    private val channelsByJsObj = LinkedHashMap<BaseObject, DataChannelJsState>()
    private val channelsByKey = LinkedHashMap<String, DataChannelJsState>()
    private val sendersByJsObj = LinkedHashMap<BaseObject, Pair<String, String>>() // jsObj -> (peerId, senderId)
    private val pendingHostEvents = ArrayDeque<QueuedHostEvent>()

    private var documentEpoch: Int = 1
    private var pumpTimerId: Int? = null
    private var lastObservedDocument: Any? = null

    fun install() {
        val eventProto = (jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()

        installValueConstructors(eventProto)
        installTransportAndRtpConstructors(eventTargetProto)
        installDataChannelConstructor(eventTargetProto)
        installPeerConnectionConstructor(eventTargetProto)

        val globalsMap = listOf(
            "RTCPeerConnection" to peerConnectionCtor,
            "webkitRTCPeerConnection" to peerConnectionCtor,
            "RTCDataChannel" to dataChannelCtor,
            "RTCSessionDescription" to sessionDescriptionCtor,
            "RTCIceCandidate" to iceCandidateCtor,
            "RTCPeerConnectionIceEvent" to peerIceEventCtor,
            "RTCDataChannelEvent" to dataChannelEventCtor,
            "RTCSctpTransport" to sctpTransportCtor,
            "RTCIceTransport" to iceTransportCtor,
            "RTCRtpSender" to rtpSenderCtor,
            "RTCRtpReceiver" to rtpReceiverCtor,
            "RTCRtpTransceiver" to rtpTransceiverCtor,
            "RTCCertificate" to certificateCtor,
            "RTCStatsReport" to statsReportCtor
        )
        for ((name, ctor) in globalsMap) {
            jsGlobal.setHidden(name, ctor)
            context.windowObj.setHidden(name, ctor)
        }

        context.addHostEventListener(WebRtcWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (payload == null) return@addHostEventListener
            lock.withLock {
                pendingHostEvents.addLast(QueuedHostEvent(documentEpoch, eventName, payload))
            }
        }
    }

    fun ensurePumpTimerForCurrentDocument() {
        val hasWork = lock.withLock {
            peersById.values.any { !it.closed } || pendingHostEvents.isNotEmpty()
        }
        if (!hasWork) return
        val doc = context.engine.document
        if (doc !== lastObservedDocument || pumpTimerId == null) {
            lastObservedDocument = doc
            pumpTimerId?.let { context.scheduler.clearTimer(it) }
            pumpTimerId = context.scheduler.setInterval(PUMP_INTERVAL_MS) {
                pumpHostEvents()
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean = lock.withLock {
        peersById.values.any { !it.closed } || pendingHostEvents.isNotEmpty()
    }

    fun resetForNewDocument() {
        pumpTimerId?.let { context.scheduler.clearTimer(it) }
        pumpTimerId = null
        lastObservedDocument = null
        val peerIdsToClose = lock.withLock {
            documentEpoch++
            pendingHostEvents.clear()
            peersById.keys.toList()
        }
        peersByJsObj.clear()
        peersById.clear()
        channelsByJsObj.clear()
        channelsByKey.clear()
        sendersByJsObj.clear()

        for (peerId in peerIdsToClose) {
            try {
                context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_CLOSE_PEER,
                    BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(peerId)))
                )
            } catch (_: Throwable) {
            }
        }
    }

    private fun pumpHostEvents() {
        val (epoch, batch) = lock.withLock {
            val e = documentEpoch
            if (pendingHostEvents.isEmpty()) {
                e to emptyList<QueuedHostEvent>()
            } else {
                val list = ArrayList<QueuedHostEvent>(pendingHostEvents.size)
                while (pendingHostEvents.isNotEmpty()) {
                    list.add(pendingHostEvents.removeFirst())
                }
                e to list
            }
        }
        if (batch.isEmpty()) return
        for (item in batch) {
            if (item.epoch != epoch) continue
            dispatchHostEvent(item.eventName, item.payload)
        }
        context.scheduler.drainMicrotasks()
    }

    private fun dispatchHostEvent(eventName: String, payload: BinaryValue) {
        val peerId = payload["peerId"]?.asString() ?: return
        val peerState = peersById[peerId] ?: return
        payload["snapshot"]?.let { peerState.snapshot = it }

        when (eventName) {
            WebRtcWebViewFeaturePlugin.EVT_PEER_EVENT -> {
                val evtName = payload["event"]?.asString() ?: return
                if (evtName == "icecandidateerror") {
                    val evt = context.events.createSimpleEvent("icecandidateerror", bubbles = false, cancelable = false).apply {
                        set("errorCode", jsGlobal.wrap((payload["errorCode"]?.asInt() ?: 701).toDouble()))
                        set("errorText", jsGlobal.wrap(payload["errorText"]?.asString().orEmpty()))
                        set("address", jsGlobal.wrap(payload["address"]?.asString().orEmpty()))
                        set("port", jsGlobal.wrap((payload["port"]?.asInt() ?: 0).toDouble()))
                        setHidden("isTrusted", jsGlobal.wrap(true))
                    }
                    context.events.dispatchEventObject(peerState.jsObj, evt)
                } else {
                    val evt = context.events.createSimpleEvent(evtName, bubbles = false, cancelable = false).apply {
                        setHidden("isTrusted", jsGlobal.wrap(true))
                    }
                    context.events.dispatchEventObject(peerState.jsObj, evt)
                    if (evtName == "iceconnectionstatechange" || evtName == "icegatheringstatechange") {
                        val targetEvt = if (evtName == "iceconnectionstatechange") "statechange" else "gatheringstatechange"
                        val iceEvt = context.events.createSimpleEvent(targetEvt, bubbles = false, cancelable = false).apply {
                            setHidden("isTrusted", jsGlobal.wrap(true))
                        }
                        context.events.dispatchEventObject(peerState.iceTransportObj, iceEvt)
                    }
                }
            }
            WebRtcWebViewFeaturePlugin.EVT_ICE_CANDIDATE -> {
                val candVal = payload["candidate"]
                val jsCandidate: BaseObject = if (candVal == null || candVal.isNull) Null else buildIceCandidateObj(candVal)
                val evt = GenericObject(peerIceEventCtor, jsGlobal)
                populateSimpleEventFields(evt, "icecandidate")
                evt.set("candidate", jsCandidate)
                evt.set("url", Null)
                evt.setHidden("isTrusted", jsGlobal.wrap(true))
                context.events.dispatchEventObject(peerState.jsObj, evt)
            }
            WebRtcWebViewFeaturePlugin.EVT_DATA_CHANNEL -> {
                val chVal = payload["channel"] ?: return
                val chKey = payload["channelKey"]?.asString() ?: return
                val dcState = channelsByKey[chKey] ?: createChannelStateFromSnapshot(peerId, chKey, chVal)
                val evt = GenericObject(dataChannelEventCtor, jsGlobal)
                populateSimpleEventFields(evt, "datachannel")
                evt.set("channel", dcState.jsObj)
                evt.setHidden("isTrusted", jsGlobal.wrap(true))
                context.events.dispatchEventObject(peerState.jsObj, evt)
            }
            WebRtcWebViewFeaturePlugin.EVT_TRACK -> {
                val trVal = payload["transceiver"] ?: return
                val trObj = buildTransceiverObj(peerId, trVal)
                val trackObj = trObj.get("receiver", Scopable.OR_NULL)?.get("track", Scopable.OR_NULL) ?: Null
                val evt = context.events.createSimpleEvent("track", bubbles = false, cancelable = false).apply {
                    set("track", trackObj)
                    set("receiver", trObj.get("receiver", Scopable.OR_NULL) ?: Null)
                    set("transceiver", trObj)
                    set("streams", GenericArray(jsGlobal))
                    setHidden("isTrusted", jsGlobal.wrap(true))
                }
                context.events.dispatchEventObject(peerState.jsObj, evt)
            }
            WebRtcWebViewFeaturePlugin.EVT_DC_STATE -> {
                val chKey = payload["channelKey"]?.asString() ?: return
                val dcState = channelsByKey[chKey] ?: return
                payload["channel"]?.let { updateChannelStateFromSnapshot(dcState, it) }
                val evtName = payload["event"]?.asString() ?: return
                val evt = if (evtName == "error") {
                    val msg = payload["message"]?.asString() ?: "RTCDataChannel error"
                    context.events.createSimpleEvent("error", bubbles = false, cancelable = false).apply {
                        set("error", createDomException("OperationError", msg))
                        setHidden("isTrusted", jsGlobal.wrap(true))
                    }
                } else {
                    context.events.createSimpleEvent(evtName, bubbles = false, cancelable = false).apply {
                        setHidden("isTrusted", jsGlobal.wrap(true))
                    }
                }
                context.events.dispatchEventObject(dcState.jsObj, evt)
            }
            WebRtcWebViewFeaturePlugin.EVT_DC_MESSAGE -> {
                val chKey = payload["channelKey"]?.asString() ?: return
                val dcState = channelsByKey[chKey] ?: return
                payload["channel"]?.let { updateChannelStateFromSnapshot(dcState, it) }
                val isBinary = payload["isBinary"]?.asBoolean(false) == true
                val dataJs: BaseObject = if (isBinary) {
                    val bytes = payload["bytes"]?.asBytes() ?: ByteArray(0)
                    if (dcState.binaryType == "arraybuffer") {
                        createArrayBufferFromBytes(bytes)
                    } else {
                        createBlobFromBytes(bytes, "")
                    }
                } else {
                    jsGlobal.wrap(payload["text"]?.asString().orEmpty())
                }
                val msgCtor = jsGlobal.get("MessageEvent", Scopable.OR_NULL) as? BaseFunction
                val evt = if (msgCtor != null) {
                    val initDict = GenericObject(jsGlobal).apply {
                        set("data", dataJs)
                        set("origin", jsGlobal.wrap(context.engine.document.url))
                    }
                    (msgCtor.construct(jsGlobal.wrap("message"), initDict) as? GenericObject)
                        ?: context.events.createSimpleEvent("message")
                } else {
                    context.events.createSimpleEvent("message")
                }
                evt.set("data", dataJs)
                evt.set("origin", jsGlobal.wrap(context.engine.document.url))
                evt.setHidden("isTrusted", jsGlobal.wrap(true))
                context.events.dispatchEventObject(dcState.jsObj, evt)
            }
        }
    }

    private fun installValueConstructors(eventProto: BaseObject?) {
        sessionDescriptionCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'RTCSessionDescription': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val initDict = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val typeStr = initDict?.get("type", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: throw JSError.JavaException("TypeError", "RTCSessionDescriptionInit.type is required.")
                val sdpStr = initDict.get("sdp", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                return buildSessionDescriptionObj(typeStr, sdpStr)
            }

            override fun name(): String = "RTCSessionDescription"
        }

        iceCandidateCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'RTCIceCandidate': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val initDict = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val candStr = initDict?.get("candidate", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val sdpMid = initDict?.get("sdpMid", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString()
                val sdpMLineIndex = initDict?.get("sdpMLineIndex", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toInt()
                val ufrag = initDict?.get("usernameFragment", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (initDict != null && sdpMid == null && sdpMLineIndex == null && candStr.isNotEmpty()) {
                    throw JSError.JavaException("TypeError", "RTCIceCandidateInit requires at least sdpMid or sdpMLineIndex.")
                }
                val parsed = if (candStr.isNotEmpty()) {
                    SdpParser.parseCandidateLine(candStr, sdpMid, sdpMLineIndex, ufrag)
                } else {
                    null
                }
                return buildIceCandidateObjFromFields(
                    candidate = candStr,
                    sdpMid = sdpMid,
                    sdpMLineIndex = sdpMLineIndex,
                    usernameFragment = ufrag ?: parsed?.usernameFragment,
                    foundation = parsed?.foundation,
                    component = parsed?.component ?: 1,
                    protocol = parsed?.protocol ?: "udp",
                    priority = parsed?.priority ?: 0L,
                    address = parsed?.address,
                    port = parsed?.port,
                    type = parsed?.type,
                    relatedAddress = parsed?.relatedAddress,
                    relatedPort = parsed?.relatedPort
                )
            }

            override fun name(): String = "RTCIceCandidate"
        }

        peerIceEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'RTCPeerConnectionIceEvent': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.JavaException("TypeError", "Failed to construct 'RTCPeerConnectionIceEvent': 1 argument required.")
                }
                val type = params[0].toString()
                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val evt = GenericObject(this, jsGlobal)
                populateSimpleEventFields(evt, type, initDict)
                evt.set("candidate", initDict?.get("candidate", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null)
                evt.set("url", initDict?.get("url", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null)
                return evt
            }

            override fun name(): String = "RTCPeerConnectionIceEvent"
        }

        dataChannelEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'RTCDataChannelEvent': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                if (params.size < 2 || params[0] === Undefined || params[1] === Undefined || params[1] === Null) {
                    throw JSError.JavaException("TypeError", "Failed to construct 'RTCDataChannelEvent': 2 arguments required.")
                }
                val type = params[0].toString()
                val initDict = params[1]
                val channel = initDict.get("channel", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    ?: throw JSError.JavaException("TypeError", "RTCDataChannelEventInit.channel is required.")
                val evt = GenericObject(this, jsGlobal)
                populateSimpleEventFields(evt, type, initDict)
                evt.set("channel", channel)
                return evt
            }

            override fun name(): String = "RTCDataChannelEvent"
        }
    }

    private fun installTransportAndRtpConstructors(eventTargetProto: BaseObject?) {
        iceTransportCtor = illegalCtor("RTCIceTransport", eventTargetProto)
        sctpTransportCtor = illegalCtor("RTCSctpTransport", eventTargetProto)
        rtpSenderCtor = illegalCtor("RTCRtpSender").apply {
            setHidden("getCapabilities", fn("getCapabilities") { _, params ->
                buildCapabilitiesObj(params.getOrNull(0)?.toString().orEmpty())
            })
        }
        rtpReceiverCtor = illegalCtor("RTCRtpReceiver").apply {
            setHidden("getCapabilities", fn("getCapabilities") { _, params ->
                buildCapabilitiesObj(params.getOrNull(0)?.toString().orEmpty())
            })
        }
        rtpTransceiverCtor = illegalCtor("RTCRtpTransceiver")
        certificateCtor = illegalCtor("RTCCertificate")
        statsReportCtor = illegalCtor("RTCStatsReport")
    }

    private fun installDataChannelConstructor(eventTargetProto: BaseObject?) {
        dataChannelCtor = illegalCtor("RTCDataChannel", eventTargetProto)
        val proto = dataChannelCtor.prototype() as? GenericObject ?: return

        defineConfigurableAccessor(proto, "label", fn("get_label") { _this, _ ->
            channelsByJsObj[_this]?.let { jsGlobal.wrap(it.label) } ?: Undefined
        })
        defineConfigurableAccessor(proto, "ordered", fn("get_ordered") { _this, _ ->
            channelsByJsObj[_this]?.let { jsGlobal.wrap(it.ordered) } ?: Undefined
        })
        defineConfigurableAccessor(proto, "maxPacketLifeTime", fn("get_maxPacketLifeTime") { _this, _ ->
            val st = channelsByJsObj[_this] ?: return@fn Undefined
            st.maxPacketLifeTime?.let { jsGlobal.wrap(it.toDouble()) } ?: Null
        })
        defineConfigurableAccessor(proto, "maxRetransmits", fn("get_maxRetransmits") { _this, _ ->
            val st = channelsByJsObj[_this] ?: return@fn Undefined
            st.maxRetransmits?.let { jsGlobal.wrap(it.toDouble()) } ?: Null
        })
        defineConfigurableAccessor(proto, "protocol", fn("get_protocol") { _this, _ ->
            channelsByJsObj[_this]?.let { jsGlobal.wrap(it.protocol) } ?: Undefined
        })
        defineConfigurableAccessor(proto, "negotiated", fn("get_negotiated") { _this, _ ->
            channelsByJsObj[_this]?.let { jsGlobal.wrap(it.negotiated) } ?: Undefined
        })
        defineConfigurableAccessor(proto, "id", fn("get_id") { _this, _ ->
            val st = channelsByJsObj[_this] ?: return@fn Undefined
            st.id?.let { jsGlobal.wrap(it.toDouble()) } ?: Null
        })
        defineConfigurableAccessor(proto, "readyState", fn("get_readyState") { _this, _ ->
            channelsByJsObj[_this]?.let { jsGlobal.wrap(it.readyState) } ?: Undefined
        })
        defineConfigurableAccessor(proto, "bufferedAmount", fn("get_bufferedAmount") { _this, _ ->
            channelsByJsObj[_this]?.let { jsGlobal.wrap(it.bufferedAmount.toDouble()) } ?: jsGlobal.wrap(0.0)
        })
        defineConfigurableAccessor(
            proto,
            "bufferedAmountLowThreshold",
            fn("get_bufferedAmountLowThreshold") { _this, _ ->
                channelsByJsObj[_this]?.let { jsGlobal.wrap(it.bufferedAmountLowThreshold.toDouble()) } ?: jsGlobal.wrap(0.0)
            },
            fn("set_bufferedAmountLowThreshold") { _this, params ->
                val st = channelsByJsObj[_this] ?: return@fn Undefined
                val v = params.getOrNull(0)?.toDouble()?.toLong()?.coerceAtLeast(0L) ?: 0L
                st.bufferedAmountLowThreshold = v
                Undefined
            }
        )
        defineConfigurableAccessor(
            proto,
            "binaryType",
            fn("get_binaryType") { _this, _ ->
                channelsByJsObj[_this]?.let { jsGlobal.wrap(it.binaryType) } ?: jsGlobal.wrap("blob")
            },
            fn("set_binaryType") { _this, params ->
                val st = channelsByJsObj[_this] ?: return@fn Undefined
                val next = params.getOrNull(0)?.toString()?.trim()?.lowercase()
                if (next == "blob" || next == "arraybuffer") {
                    st.binaryType = next
                }
                Undefined
            }
        )

        proto.setHidden("send", fn("send") { _this, params ->
            val st = channelsByJsObj[_this]
                ?: throw JSError.JavaException("TypeError", "Illegal invocation in RTCDataChannel.send()")
            if (st.readyState != "open") {
                throw JSError.Thrown(
                    createDomException("InvalidStateError", "Failed to execute 'send' on 'RTCDataChannel': RTCDataChannel.readyState is not 'open'.")
                )
            }
            val data = params.getOrNull(0)
                ?: throw JSError.JavaException("TypeError", "Failed to execute 'send' on 'RTCDataChannel': 1 argument required.")
            val isBinary = isBinaryPayload(data)
            val payloadMap = linkedMapOf<String, BinaryValue>(
                "peerId" to BinaryValue.ofString(st.peerId),
                "channelKey" to BinaryValue.ofString(st.channelKey),
                "isBinary" to BinaryValue.ofBoolean(isBinary)
            )
            if (isBinary) {
                payloadMap["bytes"] = BinaryValue.ofBytes(extractByteArrayFromJs(data))
            } else {
                payloadMap["text"] = BinaryValue.ofString(data.toString())
            }
            val res = context.sendHostPluginRequest(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_SEND,
                BinaryValue.ofObject(payloadMap)
            )
            if (res?.get("ok")?.asBoolean(false) != true) {
                val errName = res?.get("errorName")?.asString() ?: "OperationError"
                val errMsg = res?.get("message")?.asString() ?: "RTCDataChannel.send failed"
                throw JSError.Thrown(createDomException(errName, errMsg))
            }
            st.bufferedAmount = res["bufferedAmount"]?.asLong() ?: st.bufferedAmount
            ensurePumpTimerForCurrentDocument()
            Undefined
        })

        proto.setHidden("close", fn("close") { _this, _ ->
            val st = channelsByJsObj[_this] ?: return@fn Undefined
            if (st.readyState == "closed" || st.readyState == "closing") return@fn Undefined
            st.readyState = "closing"
            context.sendHostPluginRequest(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.CMD_DATA_CHANNEL_CLOSE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(st.peerId),
                        "channelKey" to BinaryValue.ofString(st.channelKey)
                    )
                )
            )
            pumpHostEvents()
            Undefined
        })
    }

    private fun installPeerConnectionConstructor(eventTargetProto: BaseObject?) {
        peerConnectionCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Failed to construct 'RTCPeerConnection': Please use the 'new' operator.")

            override fun construct(vararg params: BaseObject): BaseObject {
                val configVal = encodeConfigurationArg(params.getOrNull(0))
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_CREATE_PEER,
                    BinaryValue.ofObject(linkedMapOf("configuration" to configVal))
                ) ?: throw JSError.Thrown(createDomException("OperationError", "Failed to create RTCPeerConnection on host."))

                val peerId = res["peerId"]?.asString()
                    ?: throw JSError.Thrown(createDomException("OperationError", "Host returned invalid RTCPeerConnection id."))

                val inst = GenericObject(this, jsGlobal)
                context.events.attachEventTargetMethods(inst, inst)
                for (handler in listOf(
                    "onnegotiationneeded",
                    "onicecandidate",
                    "onicecandidateerror",
                    "onsignalingstatechange",
                    "oniceconnectionstatechange",
                    "onicegatheringstatechange",
                    "onconnectionstatechange",
                    "ondatachannel",
                    "ontrack"
                )) {
                    inst.setHidden(handler, Null)
                }

                lateinit var peerState: PeerJsState
                val iceObj = buildIceTransportObj { peerState.snapshot }
                val sctpObj = buildSctpTransportObj(iceObj) { peerState.snapshot }
                peerState = PeerJsState(
                    peerId = peerId,
                    jsObj = inst,
                    iceTransportObj = iceObj,
                    sctpTransportObj = sctpObj,
                    configSnapshot = configVal
                ).apply {
                    snapshot = res["snapshot"]
                }
                lock.withLock {
                    peersByJsObj[inst] = peerState
                    peersById[peerId] = peerState
                }
                ensurePumpTimerForCurrentDocument()
                return inst
            }

            override fun name(): String = "RTCPeerConnection"
        }

        peerConnectionCtor.setHidden("generateCertificate", fn("generateCertificate") { _, params ->
            val algArg = params.getOrNull(0)
            var algName = "ECDSA"
            var curveName = "P-256"
            if (algArg != null && algArg !== Undefined && algArg !== Null) {
                if (algArg is JSString.Instance) {
                    algName = algArg.string
                } else {
                    algArg.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                        ?.let { algName = it.toString() }
                    algArg.get("namedCurve", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                        ?.let { curveName = it.toString() }
                }
            }
            asyncPromise {
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_GENERATE_CERTIFICATE,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "algorithm" to BinaryValue.ofString(algName),
                            "namedCurve" to BinaryValue.ofString(curveName)
                        )
                    )
                )
                if (res == null || res["ok"]?.asBoolean(false) != true) {
                    throw JSError.Thrown(
                        createDomException(
                            res?.get("errorName")?.asString() ?: "NotSupportedError",
                            res?.get("message")?.asString() ?: "Certificate generation failed"
                        )
                    )
                }
                val expires = (res["expires"]?.asLong() ?: 0L).toDouble()
                val fpAlg = res["fingerprintAlgorithm"]?.asString() ?: "sha-256"
                val fpVal = res["fingerprint"]?.asString().orEmpty()
                GenericObject(certificateCtor, jsGlobal).apply {
                    defineReadOnly("expires", jsGlobal.wrap(expires))
                    setHidden("getFingerprints", fn("getFingerprints") { _, _ ->
                        val fpObj = GenericObject(jsGlobal).apply {
                            set("algorithm", jsGlobal.wrap(fpAlg))
                            set("value", jsGlobal.wrap(fpVal))
                        }
                        GenericArray(jsGlobal, jsGlobal.Array, arrayOf<BaseObject?>(fpObj))
                    })
                }
            }
        })

        val proto = peerConnectionCtor.prototype() as? GenericObject ?: return

        defineConfigurableAccessor(proto, "localDescription", fn("get_localDescription") { _this, _ ->
            snapshotDescription(_this, "localDescription")
        })
        defineConfigurableAccessor(proto, "currentLocalDescription", fn("get_currentLocalDescription") { _this, _ ->
            snapshotDescription(_this, "currentLocalDescription")
        })
        defineConfigurableAccessor(proto, "pendingLocalDescription", fn("get_pendingLocalDescription") { _this, _ ->
            snapshotDescription(_this, "pendingLocalDescription")
        })
        defineConfigurableAccessor(proto, "remoteDescription", fn("get_remoteDescription") { _this, _ ->
            snapshotDescription(_this, "remoteDescription")
        })
        defineConfigurableAccessor(proto, "currentRemoteDescription", fn("get_currentRemoteDescription") { _this, _ ->
            snapshotDescription(_this, "currentRemoteDescription")
        })
        defineConfigurableAccessor(proto, "pendingRemoteDescription", fn("get_pendingRemoteDescription") { _this, _ ->
            snapshotDescription(_this, "pendingRemoteDescription")
        })
        defineConfigurableAccessor(proto, "signalingState", fn("get_signalingState") { _this, _ ->
            jsGlobal.wrap(peersByJsObj[_this]?.snapshot?.get("signalingState")?.asString() ?: "stable")
        })
        defineConfigurableAccessor(proto, "iceGatheringState", fn("get_iceGatheringState") { _this, _ ->
            jsGlobal.wrap(peersByJsObj[_this]?.snapshot?.get("iceGatheringState")?.asString() ?: "new")
        })
        defineConfigurableAccessor(proto, "iceConnectionState", fn("get_iceConnectionState") { _this, _ ->
            jsGlobal.wrap(peersByJsObj[_this]?.snapshot?.get("iceConnectionState")?.asString() ?: "new")
        })
        defineConfigurableAccessor(proto, "connectionState", fn("get_connectionState") { _this, _ ->
            jsGlobal.wrap(peersByJsObj[_this]?.snapshot?.get("connectionState")?.asString() ?: "new")
        })
        defineConfigurableAccessor(proto, "sctp", fn("get_sctp") { _this, _ ->
            val st = peersByJsObj[_this] ?: return@fn Null
            if (st.closed) Null else st.sctpTransportObj
        })
        defineConfigurableAccessor(proto, "canTrickleIceCandidates", fn("get_canTrickleIceCandidates") { _this, _ ->
            val v = peersByJsObj[_this]?.snapshot?.get("canTrickleIceCandidates")
            if (v == null || v.isNull) Null else jsGlobal.wrap(v.asBoolean(true))
        })

        proto.setHidden("createOffer", fn("createOffer") { _this, params ->
            val st = requirePeerState(_this, "createOffer")
            val legacySuccess = params.getOrNull(0) as? BaseFunction
            val legacyError = params.getOrNull(1) as? BaseFunction
            val optsArg = if (legacySuccess != null) params.getOrNull(2) else params.getOrNull(0)
            val iceRestart = optsArg?.get("iceRestart", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() == true
            val promise = asyncPromise {
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_CREATE_OFFER,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "peerId" to BinaryValue.ofString(st.peerId),
                            "iceRestart" to BinaryValue.ofBoolean(iceRestart)
                        )
                    )
                )
                handleDescriptionCommandResult(st, res)
            }
            wireLegacyCallbacks(promise, legacySuccess, legacyError)
        })

        proto.setHidden("createAnswer", fn("createAnswer") { _this, params ->
            val st = requirePeerState(_this, "createAnswer")
            val legacySuccess = params.getOrNull(0) as? BaseFunction
            val legacyError = params.getOrNull(1) as? BaseFunction
            val promise = asyncPromise {
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_CREATE_ANSWER,
                    BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(st.peerId)))
                )
                handleDescriptionCommandResult(st, res)
            }
            wireLegacyCallbacks(promise, legacySuccess, legacyError)
        })

        proto.setHidden("setLocalDescription", fn("setLocalDescription") { _this, params ->
            val st = requirePeerState(_this, "setLocalDescription")
            val rawDesc = params.getOrNull(0)
            val legacySuccess = params.getOrNull(1) as? BaseFunction
            val legacyError = params.getOrNull(2) as? BaseFunction
            val descVal = encodeDescriptionInput(rawDesc)
            val promise = asyncPromise {
                val reqMap = linkedMapOf<String, BinaryValue>(
                    "peerId" to BinaryValue.ofString(st.peerId)
                )
                if (descVal != null) reqMap["description"] = descVal
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_SET_LOCAL_DESCRIPTION,
                    BinaryValue.ofObject(reqMap)
                )
                handleVoidCommandResult(st, res)
            }
            wireLegacyCallbacks(promise, legacySuccess, legacyError)
        })

        proto.setHidden("setRemoteDescription", fn("setRemoteDescription") { _this, params ->
            val st = requirePeerState(_this, "setRemoteDescription")
            val rawDesc = params.getOrNull(0)
            val legacySuccess = params.getOrNull(1) as? BaseFunction
            val legacyError = params.getOrNull(2) as? BaseFunction
            val descVal = encodeDescriptionInput(rawDesc)
                ?: throw JSError.JavaException("TypeError", "RTCPeerConnection.setRemoteDescription requires a description.")
            val promise = asyncPromise {
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_SET_REMOTE_DESCRIPTION,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "peerId" to BinaryValue.ofString(st.peerId),
                            "description" to descVal
                        )
                    )
                )
                handleVoidCommandResult(st, res)
            }
            wireLegacyCallbacks(promise, legacySuccess, legacyError)
        })

        proto.setHidden("addIceCandidate", fn("addIceCandidate") { _this, params ->
            val st = requirePeerState(_this, "addIceCandidate")
            val rawCand = params.getOrNull(0)
            val candVal = encodeCandidateInput(rawCand)
            asyncPromise {
                val reqMap = linkedMapOf<String, BinaryValue>(
                    "peerId" to BinaryValue.ofString(st.peerId),
                    "candidate" to (candVal ?: BinaryValue.Null)
                )
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_ADD_ICE_CANDIDATE,
                    BinaryValue.ofObject(reqMap)
                )
                handleVoidCommandResult(st, res)
            }
        })

        proto.setHidden("createDataChannel", fn("createDataChannel") { _this, params ->
            val st = requirePeerState(_this, "createDataChannel")
            if (st.closed) {
                throw JSError.Thrown(createDomException("InvalidStateError", "RTCPeerConnection is closed"))
            }
            if (params.isEmpty() || params[0] === Undefined || params[0] === Null) {
                throw JSError.JavaException("TypeError", "Failed to execute 'createDataChannel': 1 argument required.")
            }
            val label = params[0].toString()
            val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
            val ordered = opts?.get("ordered", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toBool() ?: true
            val maxPacketLifeTime = opts?.get("maxPacketLifeTime", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            val maxRetransmits = opts?.get("maxRetransmits", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            val protocol = opts?.get("protocol", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val negotiated = opts?.get("negotiated", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toBool() ?: false
            val id = opts?.get("id", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()

            val reqMap = linkedMapOf<String, BinaryValue>(
                "peerId" to BinaryValue.ofString(st.peerId),
                "label" to BinaryValue.ofString(label),
                "ordered" to BinaryValue.ofBoolean(ordered),
                "protocol" to BinaryValue.ofString(protocol),
                "negotiated" to BinaryValue.ofBoolean(negotiated)
            )
            maxPacketLifeTime?.let { reqMap["maxPacketLifeTime"] = BinaryValue.ofInt(it) }
            maxRetransmits?.let { reqMap["maxRetransmits"] = BinaryValue.ofInt(it) }
            id?.let { reqMap["id"] = BinaryValue.ofInt(it) }

            val res = context.sendHostPluginRequest(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.CMD_CREATE_DATA_CHANNEL,
                BinaryValue.ofObject(reqMap)
            )
            if (res == null || res["ok"]?.asBoolean(false) != true) {
                val errName = res?.get("errorName")?.asString() ?: "OperationError"
                val errMsg = res?.get("message")?.asString() ?: "createDataChannel failed"
                throw JSError.Thrown(createDomException(errName, errMsg))
            }
            val chKey = res["channelKey"]?.asString()!!
            val chVal = res["channel"]!!
            val dcState = createChannelStateFromSnapshot(st.peerId, chKey, chVal)
            ensurePumpTimerForCurrentDocument()
            dcState.jsObj
        })

        proto.setHidden("addTrack", fn("addTrack") { _this, params ->
            val st = requirePeerState(_this, "addTrack")
            val track = params.getOrNull(0)
                ?: throw JSError.JavaException("TypeError", "RTCPeerConnection.addTrack requires a MediaStreamTrack.")
            val trackId = track.get("id", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                ?: "track-${st.peerId}"
            val kind = track.get("kind", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "audio"
            val label = track.get("label", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val streamIds = params.drop(1).mapNotNull { stream ->
                stream.get("id", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            }
            val res = context.sendHostPluginRequest(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.CMD_ADD_TRACK,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(st.peerId),
                        "trackId" to BinaryValue.ofString(trackId),
                        "kind" to BinaryValue.ofString(kind),
                        "label" to BinaryValue.ofString(label),
                        "streamIds" to BinaryValue.ofArray(streamIds.map { BinaryValue.ofString(it) })
                    )
                )
            )
            res?.get("snapshot")?.let { st.snapshot = it }
            val senderId = res?.get("senderId")?.asString() ?: "sender-0"
            buildRtpSenderObj(st.peerId, senderId, track)
        })

        proto.setHidden("removeTrack", fn("removeTrack") { _this, params ->
            val st = requirePeerState(_this, "removeTrack")
            val senderObj = params.getOrNull(0)
            val senderInfo = senderObj?.let { sendersByJsObj[it] }
            if (senderInfo != null && senderInfo.first == st.peerId) {
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_REMOVE_TRACK,
                    BinaryValue.ofObject(
                        linkedMapOf(
                            "peerId" to BinaryValue.ofString(st.peerId),
                            "senderId" to BinaryValue.ofString(senderInfo.second)
                        )
                    )
                )
                res?.get("snapshot")?.let { st.snapshot = it }
            }
            Undefined
        })

        proto.setHidden("addTransceiver", fn("addTransceiver") { _this, params ->
            val st = requirePeerState(_this, "addTransceiver")
            val first = params.getOrNull(0)
                ?: throw JSError.JavaException("TypeError", "RTCPeerConnection.addTransceiver requires a kind or track.")
            val kind: String
            val trackId: String?
            val label: String
            if (first is JSString.Instance) {
                kind = first.string
                trackId = null
                label = ""
            } else {
                kind = first.get("kind", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "audio"
                trackId = first.get("id", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                label = first.get("label", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            }
            val initObj = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
            val direction = initObj?.get("direction", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "sendrecv"
            val req = linkedMapOf<String, BinaryValue>(
                "peerId" to BinaryValue.ofString(st.peerId),
                "kind" to BinaryValue.ofString(kind),
                "direction" to BinaryValue.ofString(direction),
                "label" to BinaryValue.ofString(label)
            )
            trackId?.let { req["trackId"] = BinaryValue.ofString(it) }
            val res = context.sendHostPluginRequest(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.CMD_ADD_TRANSCEIVER,
                BinaryValue.ofObject(req)
            )
            res?.get("snapshot")?.let { st.snapshot = it }
            val trVal = res?.get("snapshot")?.get("transceivers")?.arrayElements?.lastOrNull()
            if (trVal != null) buildTransceiverObj(st.peerId, trVal) else Null
        })

        proto.setHidden("getSenders", fn("getSenders") { _this, _ ->
            val st = requirePeerState(_this, "getSenders")
            val trs = st.snapshot?.get("transceivers")?.arrayElements.orEmpty()
            GenericArray(jsGlobal, jsGlobal.Array, trs.map { tr ->
                buildRtpSenderObjFromSnapshot(st.peerId, tr)
            }.toTypedArray())
        })

        proto.setHidden("getReceivers", fn("getReceivers") { _this, _ ->
            val st = requirePeerState(_this, "getReceivers")
            val trs = st.snapshot?.get("transceivers")?.arrayElements.orEmpty()
            GenericArray(jsGlobal, jsGlobal.Array, trs.map { tr ->
                buildRtpReceiverObjFromSnapshot(tr)
            }.toTypedArray())
        })

        proto.setHidden("getTransceivers", fn("getTransceivers") { _this, _ ->
            val st = requirePeerState(_this, "getTransceivers")
            val trs = st.snapshot?.get("transceivers")?.arrayElements.orEmpty()
            GenericArray(jsGlobal, jsGlobal.Array, trs.map { tr ->
                buildTransceiverObj(st.peerId, tr)
            }.toTypedArray())
        })

        proto.setHidden("getStats", fn("getStats") { _this, _ ->
            val st = requirePeerState(_this, "getStats")
            asyncPromise {
                val res = context.sendHostPluginRequest(
                    WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                    WebRtcWebViewFeaturePlugin.CMD_GET_STATS,
                    BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(st.peerId)))
                )
                buildStatsReportObj(res?.get("entries")?.arrayElements.orEmpty())
            }
        })

        proto.setHidden("getConfiguration", fn("getConfiguration") { _this, _ ->
            val st = requirePeerState(_this, "getConfiguration")
            binaryValueToJs(st.configSnapshot)
        })

        proto.setHidden("setConfiguration", fn("setConfiguration") { _this, params ->
            val st = requirePeerState(_this, "setConfiguration")
            st.configSnapshot = encodeConfigurationArg(params.getOrNull(0))
            Undefined
        })

        proto.setHidden("restartIce", fn("restartIce") { _this, _ ->
            val st = requirePeerState(_this, "restartIce")
            context.sendHostPluginRequest(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.CMD_RESTART_ICE,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(st.peerId)))
            )
            pumpHostEvents()
            Undefined
        })

        proto.setHidden("close", fn("close") { _this, _ ->
            val st = peersByJsObj[_this] ?: return@fn Undefined
            if (st.closed) return@fn Undefined
            st.closed = true
            context.sendHostPluginRequest(
                WebRtcWebViewFeaturePlugin.PLUGIN_ID,
                WebRtcWebViewFeaturePlugin.CMD_CLOSE_PEER,
                BinaryValue.ofObject(linkedMapOf("peerId" to BinaryValue.ofString(st.peerId)))
            )
            pumpHostEvents()
            Undefined
        })
    }

    private fun requirePeerState(_this: BaseObject, method: String): PeerJsState =
        peersByJsObj[_this] ?: throw JSError.JavaException("TypeError", "Illegal invocation in RTCPeerConnection.$method()")

    private fun handleDescriptionCommandResult(st: PeerJsState, res: BinaryValue?): BaseObject {
        if (res == null || res["ok"]?.asBoolean(false) != true) {
            throw JSError.Thrown(
                createDomException(
                    res?.get("errorName")?.asString() ?: "OperationError",
                    res?.get("message")?.asString() ?: "WebRTC SDP operation failed"
                )
            )
        }
        res["snapshot"]?.let { st.snapshot = it }
        pumpHostEvents()
        val descVal = res["description"]!!
        return buildSessionDescriptionObj(
            type = descVal["type"]?.asString() ?: "offer",
            sdp = descVal["sdp"]?.asString().orEmpty()
        )
    }

    private fun handleVoidCommandResult(st: PeerJsState, res: BinaryValue?): BaseObject {
        if (res == null || res["ok"]?.asBoolean(false) != true) {
            throw JSError.Thrown(
                createDomException(
                    res?.get("errorName")?.asString() ?: "OperationError",
                    res?.get("message")?.asString() ?: "WebRTC operation failed"
                )
            )
        }
        res["snapshot"]?.let { st.snapshot = it }
        ensurePumpTimerForCurrentDocument()
        pumpHostEvents()
        return Undefined
    }

    private fun wireLegacyCallbacks(
        promise: JSPromise.Instance,
        successCb: BaseFunction?,
        errorCb: BaseFunction?
    ): BaseObject {
        if (successCb == null && errorCb == null) return promise
        val thenFn = promise.get("then", Scopable.OR_NULL) as? BaseFunction
        thenFn?.call(
            promise,
            fn("onResolve") { _, args ->
                successCb?.call(Undefined, args.getOrNull(0) ?: Undefined)
                Undefined
            },
            fn("onReject") { _, args ->
                errorCb?.call(Undefined, args.getOrNull(0) ?: Undefined)
                Undefined
            }
        )
        return promise
    }

    private fun snapshotDescription(_this: BaseObject, key: String): BaseObject {
        val desc = peersByJsObj[_this]?.snapshot?.get(key) ?: return Null
        if (desc.isNull) return Null
        return buildSessionDescriptionObj(
            type = desc["type"]?.asString() ?: "offer",
            sdp = desc["sdp"]?.asString().orEmpty()
        )
    }

    private fun buildSessionDescriptionObj(type: String, sdp: String): GenericObject {
        val inst = GenericObject(sessionDescriptionCtor, jsGlobal)
        inst.defineReadOnly("type", jsGlobal.wrap(type))
        inst.defineReadOnly("sdp", jsGlobal.wrap(sdp))
        inst.setHidden("toJSON", fn("toJSON") { _, _ ->
            GenericObject(jsGlobal).apply {
                set("type", jsGlobal.wrap(type))
                set("sdp", jsGlobal.wrap(sdp))
            }
        })
        return inst
    }

    private fun buildIceCandidateObj(candVal: BinaryValue): GenericObject =
        buildIceCandidateObjFromFields(
            candidate = candVal["candidate"]?.asString().orEmpty(),
            sdpMid = candVal["sdpMid"]?.asString(),
            sdpMLineIndex = candVal["sdpMLineIndex"]?.takeIf { !it.isNull }?.asInt(),
            usernameFragment = candVal["usernameFragment"]?.asString(),
            foundation = candVal["foundation"]?.asString(),
            component = candVal["component"]?.asInt(1) ?: 1,
            protocol = candVal["protocol"]?.asString() ?: "udp",
            priority = candVal["priority"]?.asLong(0L) ?: 0L,
            address = candVal["address"]?.asString(),
            port = candVal["port"]?.takeIf { !it.isNull }?.asInt(),
            type = candVal["type"]?.asString(),
            relatedAddress = candVal["relatedAddress"]?.asString(),
            relatedPort = candVal["relatedPort"]?.takeIf { !it.isNull }?.asInt()
        )

    private fun buildIceCandidateObjFromFields(
        candidate: String,
        sdpMid: String?,
        sdpMLineIndex: Int?,
        usernameFragment: String?,
        foundation: String?,
        component: Int,
        protocol: String,
        priority: Long,
        address: String?,
        port: Int?,
        type: String?,
        relatedAddress: String?,
        relatedPort: Int?
    ): GenericObject {
        val inst = GenericObject(iceCandidateCtor, jsGlobal)
        inst.defineReadOnly("candidate", jsGlobal.wrap(candidate))
        inst.defineReadOnly("sdpMid", sdpMid?.let { jsGlobal.wrap(it) } ?: Null)
        inst.defineReadOnly("sdpMLineIndex", sdpMLineIndex?.let { jsGlobal.wrap(it.toDouble()) } ?: Null)
        inst.defineReadOnly("usernameFragment", usernameFragment?.let { jsGlobal.wrap(it) } ?: Null)
        inst.defineReadOnly("foundation", foundation?.let { jsGlobal.wrap(it) } ?: Null)
        inst.defineReadOnly("component", jsGlobal.wrap(if (component == 2) "rtcp" else "rtp"))
        inst.defineReadOnly("protocol", jsGlobal.wrap(protocol))
        inst.defineReadOnly("priority", jsGlobal.wrap(priority.toDouble()))
        inst.defineReadOnly("address", address?.let { jsGlobal.wrap(it) } ?: Null)
        inst.defineReadOnly("port", port?.let { jsGlobal.wrap(it.toDouble()) } ?: Null)
        inst.defineReadOnly("type", type?.let { jsGlobal.wrap(it) } ?: Null)
        inst.defineReadOnly("relatedAddress", relatedAddress?.let { jsGlobal.wrap(it) } ?: Null)
        inst.defineReadOnly("relatedPort", relatedPort?.let { jsGlobal.wrap(it.toDouble()) } ?: Null)
        inst.setHidden("toJSON", fn("toJSON") { _, _ ->
            GenericObject(jsGlobal).apply {
                set("candidate", jsGlobal.wrap(candidate))
                set("sdpMid", sdpMid?.let { jsGlobal.wrap(it) } ?: Null)
                set("sdpMLineIndex", sdpMLineIndex?.let { jsGlobal.wrap(it.toDouble()) } ?: Null)
                set("usernameFragment", usernameFragment?.let { jsGlobal.wrap(it) } ?: Null)
            }
        })
        return inst
    }

    private fun buildIceTransportObj(snapshotProvider: () -> BinaryValue?): GenericObject {
        val inst = GenericObject(iceTransportCtor, jsGlobal)
        context.events.attachEventTargetMethods(inst, inst)
        inst.setHidden("onstatechange", Null)
        inst.setHidden("ongatheringstatechange", Null)
        inst.setHidden("onselectedcandidatepairchange", Null)
        inst.defineReadOnly("component", jsGlobal.wrap("rtp"))
        inst.defineProperty("role", fn("get_role") { _, _ ->
            jsGlobal.wrap(snapshotProvider()?.get("iceRole")?.asString() ?: "unknown")
        }, jsGlobal.NOOP)
        inst.defineProperty("state", fn("get_state") { _, _ ->
            jsGlobal.wrap(snapshotProvider()?.get("iceTransportState")?.asString() ?: "new")
        }, jsGlobal.NOOP)
        inst.defineProperty("gatheringState", fn("get_gatheringState") { _, _ ->
            jsGlobal.wrap(snapshotProvider()?.get("iceGatheringState")?.asString() ?: "new")
        }, jsGlobal.NOOP)
        inst.setHidden("getLocalCandidates", fn("getLocalCandidates") { _, _ ->
            val list = snapshotProvider()?.get("iceLocalCandidates")?.arrayElements.orEmpty()
            GenericArray(jsGlobal, jsGlobal.Array, list.map { buildIceCandidateObj(it) }.toTypedArray())
        })
        inst.setHidden("getRemoteCandidates", fn("getRemoteCandidates") { _, _ ->
            val list = snapshotProvider()?.get("iceRemoteCandidates")?.arrayElements.orEmpty()
            GenericArray(jsGlobal, jsGlobal.Array, list.map { buildIceCandidateObj(it) }.toTypedArray())
        })
        inst.setHidden("getSelectedCandidatePair", fn("getSelectedCandidatePair") { _, _ ->
            val pair = snapshotProvider()?.get("selectedPair")
            if (pair == null || pair.isNull) {
                Null
            } else {
                GenericObject(jsGlobal).apply {
                    set("local", buildIceCandidateObj(pair["local"]!!))
                    set("remote", buildIceCandidateObj(pair["remote"]!!))
                }
            }
        })
        inst.setHidden("getLocalParameters", fn("getLocalParameters") { _, _ ->
            val p = snapshotProvider()?.get("localIceParams")
            if (p == null || p.isNull) Null else binaryValueToJs(p)
        })
        inst.setHidden("getRemoteParameters", fn("getRemoteParameters") { _, _ ->
            val p = snapshotProvider()?.get("remoteIceParams")
            if (p == null || p.isNull) Null else binaryValueToJs(p)
        })
        return inst
    }

    private fun buildSctpTransportObj(
        iceTransportObj: GenericObject,
        snapshotProvider: () -> BinaryValue?
    ): GenericObject {
        val inst = GenericObject(sctpTransportCtor, jsGlobal)
        context.events.attachEventTargetMethods(inst, inst)
        inst.setHidden("onstatechange", Null)
        inst.defineReadOnly("transport", iceTransportObj)
        inst.defineProperty("state", fn("get_state") { _, _ ->
            jsGlobal.wrap(snapshotProvider()?.get("sctpState")?.asString() ?: "connecting")
        }, jsGlobal.NOOP)
        inst.defineProperty("maxMessageSize", fn("get_maxMessageSize") { _, _ ->
            jsGlobal.wrap(snapshotProvider()?.get("sctpMaxMessageSize")?.asDouble() ?: 262_144.0)
        }, jsGlobal.NOOP)
        inst.defineProperty("maxChannels", fn("get_maxChannels") { _, _ ->
            val v = snapshotProvider()?.get("sctpMaxChannels")
            if (v == null || v.isNull) Null else jsGlobal.wrap(v.asInt(65_535).toDouble())
        }, jsGlobal.NOOP)
        return inst
    }

    private fun createChannelStateFromSnapshot(
        peerId: String,
        channelKey: String,
        chVal: BinaryValue
    ): DataChannelJsState {
        val inst = GenericObject(dataChannelCtor, jsGlobal)
        context.events.attachEventTargetMethods(inst, inst)
        for (handler in listOf("onopen", "onclosing", "onclose", "onerror", "onmessage", "onbufferedamountlow")) {
            inst.setHidden(handler, Null)
        }
        val state = DataChannelJsState(
            peerId = peerId,
            channelKey = channelKey,
            jsObj = inst,
            label = chVal["label"]?.asString().orEmpty(),
            ordered = chVal["ordered"]?.asBoolean(true) ?: true,
            maxPacketLifeTime = chVal["maxPacketLifeTime"]?.takeIf { !it.isNull }?.asInt(),
            maxRetransmits = chVal["maxRetransmits"]?.takeIf { !it.isNull }?.asInt(),
            protocol = chVal["protocol"]?.asString().orEmpty(),
            negotiated = chVal["negotiated"]?.asBoolean(false) ?: false,
            id = chVal["id"]?.takeIf { !it.isNull }?.asInt(),
            readyState = chVal["readyState"]?.asString() ?: "connecting",
            bufferedAmount = chVal["bufferedAmount"]?.asLong() ?: 0L
        )
        channelsByJsObj[inst] = state
        channelsByKey[channelKey] = state
        return state
    }

    private fun updateChannelStateFromSnapshot(state: DataChannelJsState, chVal: BinaryValue) {
        chVal["id"]?.takeIf { !it.isNull }?.asInt()?.let { state.id = it }
        chVal["readyState"]?.asString()?.let { state.readyState = it }
        chVal["bufferedAmount"]?.asLong()?.let { state.bufferedAmount = it }
    }

    private fun buildRtpSenderObj(peerId: String, senderId: String, track: BaseObject): GenericObject {
        val inst = GenericObject(rtpSenderCtor, jsGlobal)
        inst.set("track", track)
        inst.setHidden("replaceTrack", fn("replaceTrack") { _, params ->
            inst.set("track", params.getOrNull(0) ?: Null)
            asyncPromise { Undefined }
        })
        inst.setHidden("getParameters", fn("getParameters") { _, _ -> GenericObject(jsGlobal) })
        inst.setHidden("setParameters", fn("setParameters") { _, _ -> asyncPromise { Undefined } })
        inst.setHidden("getStats", fn("getStats") { _, _ -> asyncPromise { buildStatsReportObj(emptyList()) } })
        sendersByJsObj[inst] = peerId to senderId
        return inst
    }

    private fun buildRtpSenderObjFromSnapshot(peerId: String, trVal: BinaryValue): GenericObject {
        val senderId = trVal["senderId"]?.asString() ?: "sender-0"
        val trackVal = trVal["senderTrack"]
        val trackJs = if (trackVal != null && !trackVal.isNull) binaryValueToJs(trackVal) else Null
        return buildRtpSenderObj(peerId, senderId, trackJs)
    }

    private fun buildRtpReceiverObjFromSnapshot(trVal: BinaryValue): GenericObject {
        val inst = GenericObject(rtpReceiverCtor, jsGlobal)
        val trackVal = trVal["receiverTrack"]
        val trackJs = if (trackVal != null && !trackVal.isNull) binaryValueToJs(trackVal) else Null
        inst.set("track", trackJs)
        inst.setHidden("getStats", fn("getStats") { _, _ -> asyncPromise { buildStatsReportObj(emptyList()) } })
        return inst
    }

    private fun buildTransceiverObj(peerId: String, trVal: BinaryValue): GenericObject {
        val inst = GenericObject(rtpTransceiverCtor, jsGlobal)
        val mid = trVal["mid"]?.asString()
        val direction = trVal["direction"]?.asString() ?: "sendrecv"
        val currentDirection = trVal["currentDirection"]?.asString()
        val stopped = trVal["stopped"]?.asBoolean(false) == true
        inst.defineReadOnly("mid", mid?.let { jsGlobal.wrap(it) } ?: Null)
        inst.defineReadOnly("sender", buildRtpSenderObjFromSnapshot(peerId, trVal))
        inst.defineReadOnly("receiver", buildRtpReceiverObjFromSnapshot(trVal))
        inst.set("direction", jsGlobal.wrap(direction))
        inst.defineReadOnly("currentDirection", currentDirection?.let { jsGlobal.wrap(it) } ?: Null)
        inst.defineReadOnly("stopped", jsGlobal.wrap(stopped))
        inst.setHidden("stop", fn("stop") { _, _ -> Undefined })
        return inst
    }

    private fun buildCapabilitiesObj(kind: String): BaseObject {
        val norm = kind.trim().lowercase()
        if (norm != "audio" && norm != "video") return Null
        val codecs: Array<BaseObject?> = if (norm == "audio") {
            arrayOf<BaseObject?>(
                GenericObject(jsGlobal).apply {
                    set("mimeType", jsGlobal.wrap("audio/opus"))
                    set("clockRate", jsGlobal.wrap(48000.0))
                    set("channels", jsGlobal.wrap(2.0))
                }
            )
        } else {
            arrayOf<BaseObject?>(
                GenericObject(jsGlobal).apply {
                    set("mimeType", jsGlobal.wrap("video/VP8"))
                    set("clockRate", jsGlobal.wrap(90000.0))
                }
            )
        }
        return GenericObject(jsGlobal).apply {
            set("codecs", GenericArray(jsGlobal, jsGlobal.Array, codecs))
            set("headerExtensions", GenericArray(jsGlobal))
        }
    }

    private fun buildStatsReportObj(entriesList: List<BinaryValue>): GenericObject {
        val report = GenericObject(statsReportCtor, jsGlobal)
        val pairs = ArrayList<Pair<String, GenericObject>>(entriesList.size)
        for (entry in entriesList) {
            val id = entry["id"]?.asString() ?: continue
            val ts = entry["timestamp"]?.asDouble() ?: 0.0
            val type = entry["type"]?.asString() ?: "transport"
            val statObj = GenericObject(jsGlobal).apply {
                set("id", jsGlobal.wrap(id))
                set("timestamp", jsGlobal.wrap(ts))
                set("type", jsGlobal.wrap(type))
                entry["values"]?.mapEntries?.forEach { (k, v) ->
                    set(k, binaryValueToJs(v))
                }
            }
            pairs.add(id to statObj)
        }
        report.defineReadOnly("size", jsGlobal.wrap(pairs.size.toDouble()))
        report.setHidden("get", fn("get") { _, p ->
            val key = p.getOrNull(0)?.toString() ?: return@fn Undefined
            pairs.firstOrNull { it.first == key }?.second ?: Undefined
        })
        report.setHidden("has", fn("has") { _, p ->
            val key = p.getOrNull(0)?.toString() ?: return@fn jsGlobal.wrap(false)
            jsGlobal.wrap(pairs.any { it.first == key })
        })
        report.setHidden("forEach", fn("forEach") { _, p ->
            val cb = p.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            val thisArg = p.getOrNull(1) ?: Undefined
            for ((k, v) in pairs) {
                cb.call(thisArg, v, jsGlobal.wrap(k), report)
            }
            Undefined
        })
        report.setHidden("keys", fn("keys") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, pairs.map { jsGlobal.wrap(it.first) })
        })
        report.setHidden("values", fn("values") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, pairs.map { it.second })
        })
        val entriesFn = fn("entries") { _, _ ->
            NjsEs6Polyfills.createJsIterator(
                jsGlobal,
                pairs.map { (k, v) -> GenericArray(jsGlobal, jsGlobal.Array, arrayOf<BaseObject?>(jsGlobal.wrap(k), v)) }
            )
        }
        report.setHidden("entries", entriesFn)
        report.set(jsGlobal.Symbol.iteratorSymbol, entriesFn)
        return report
    }

    private fun encodeConfigurationArg(arg: BaseObject?): BinaryValue {
        if (arg == null || arg === Undefined || arg === Null) {
            return BinaryValue.ofObject(emptyMap())
        }
        val map = linkedMapOf<String, BinaryValue>()
        val rawServers = arg.get("iceServers", Scopable.OR_NULL)
        if (rawServers != null && rawServers !== Undefined && rawServers !== Null) {
            val len = rawServers.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
            val srvList = ArrayList<BinaryValue>(len)
            for (i in 0 until len) {
                val item = rawServers.get(i)
                val urlsRaw = item.get("urls", Scopable.OR_NULL) ?: item.get("url", Scopable.OR_NULL)
                val urlsList = if (urlsRaw is GenericArray || urlsRaw is AbstractArray<*>) {
                    val uLen = urlsRaw.get("length").toInt()
                    List(uLen) { idx -> BinaryValue.ofString(urlsRaw.get(idx).toString()) }
                } else if (urlsRaw != null && urlsRaw !== Undefined && urlsRaw !== Null) {
                    listOf(BinaryValue.ofString(urlsRaw.toString()))
                } else {
                    emptyList()
                }
                val srvMap = linkedMapOf<String, BinaryValue>(
                    "urls" to BinaryValue.ofArray(urlsList)
                )
                item.get("username", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    ?.let { srvMap["username"] = BinaryValue.ofString(it.toString()) }
                item.get("credential", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    ?.let { srvMap["credential"] = BinaryValue.ofString(it.toString()) }
                srvList.add(BinaryValue.ofObject(srvMap))
            }
            map["iceServers"] = BinaryValue.ofArray(srvList)
        }
        arg.get("iceTransportPolicy", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?.let { map["iceTransportPolicy"] = BinaryValue.ofString(it.toString()) }
        arg.get("bundlePolicy", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?.let { map["bundlePolicy"] = BinaryValue.ofString(it.toString()) }
        arg.get("rtcpMuxPolicy", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?.let { map["rtcpMuxPolicy"] = BinaryValue.ofString(it.toString()) }
        arg.get("iceCandidatePoolSize", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?.let { map["iceCandidatePoolSize"] = BinaryValue.ofInt(it.toInt()) }
        return BinaryValue.ofObject(map)
    }

    private fun encodeDescriptionInput(raw: BaseObject?): BinaryValue? {
        if (raw == null || raw === Undefined || raw === Null) return null
        val type = raw.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            ?: return null
        val sdp = raw.get("sdp", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
        return BinaryValue.ofObject(
            linkedMapOf(
                "type" to BinaryValue.ofString(type),
                "sdp" to BinaryValue.ofString(sdp)
            )
        )
    }

    private fun encodeCandidateInput(raw: BaseObject?): BinaryValue? {
        if (raw == null || raw === Undefined || raw === Null) return null
        val cand = raw.get("candidate", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            ?: return null
        val map = linkedMapOf<String, BinaryValue>(
            "candidate" to BinaryValue.ofString(cand)
        )
        raw.get("sdpMid", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?.let { map["sdpMid"] = BinaryValue.ofString(it.toString()) }
        raw.get("sdpMLineIndex", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?.let { map["sdpMLineIndex"] = BinaryValue.ofInt(it.toInt()) }
        raw.get("usernameFragment", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?.let { map["usernameFragment"] = BinaryValue.ofString(it.toString()) }
        return BinaryValue.ofObject(map)
    }

    private fun binaryValueToJs(value: BinaryValue): BaseObject = when {
        value.isNull -> Null
        value.isBoolean -> jsGlobal.wrap(value.asBoolean())
        value.isNumber -> jsGlobal.wrap(value.asDouble())
        value.isString -> jsGlobal.wrap(value.asString().orEmpty())
        value.isArray -> GenericArray(
            jsGlobal,
            jsGlobal.Array,
            value.arrayElements.map { binaryValueToJs(it) }.toTypedArray()
        )
        value.isObject || value.isMap -> GenericObject(jsGlobal).apply {
            for ((k, v) in value.mapEntries) {
                set(k, binaryValueToJs(v))
            }
        }
        else -> jsGlobal.wrap(value.asString().orEmpty())
    }

    private fun isBinaryPayload(data: BaseObject): Boolean {
        val hasBufferBacking = data.get("buffer", Scopable.OR_NULL)
            ?.let { it !== Undefined && it !== Null && (it is ArrayBuffer.Instance || it.get("__bytes", Scopable.OR_NULL) != null) } == true
        return data is ArrayBuffer.Instance ||
            data is Uint8Array.Instance ||
            data is Uint8ClampedArray.Instance ||
            data is Int8Array.Instance ||
            data is Uint16Array.Instance ||
            data is Int16Array.Instance ||
            data is Uint32Array.Instance ||
            data is Int32Array.Instance ||
            data is Float32Array.Instance ||
            data is Float64Array.Instance ||
            data.get("__bytes", Scopable.OR_NULL) != null ||
            hasBufferBacking
    }

    private fun extractByteArrayFromJs(input: BaseObject): ByteArray {
        if (input is ArrayBuffer.Instance) {
            return input.bytes.copyOf()
        }
        val rawBytes = input.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (rawBytes?.arrayStorage != null) return rawBytes.arrayStorage!!.copyOf()
        if (input is Uint8Array.Instance) {
            val len = input.length()
            val backing = input.bufferBacking
            if (backing != null) {
                return backing.bytes.copyOfRange(input.bufferByteOffset, input.bufferByteOffset + len)
            }
            return input.arrayStorage?.copyOf(len) ?: ByteArray(len) { i ->
                (input.get(i, Scopable.OR_NULL)?.toInt() ?: 0).toByte()
            }
        }
        val backedBuffer = input.get("buffer", Scopable.OR_NULL)
        if (backedBuffer != null && backedBuffer !== Undefined && backedBuffer !== Null) {
            val full = extractByteArrayFromJs(backedBuffer)
            val offset = (input.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                .coerceIn(0, full.size)
            val byteLen = (input.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                ?: (full.size - offset)).coerceIn(0, full.size - offset)
            return full.copyOfRange(offset, offset + byteLen)
        }
        val len = input.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0)
            ?: input.get("size", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0)
            ?: return input.toString().encodeToByteArray()
        return ByteArray(len) { i -> input.get(i).toInt().toByte() }
    }

    private fun createArrayBufferFromBytes(bytes: ByteArray): BaseObject {
        val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
        val ab = abCtor?.construct(jsGlobal.wrap(bytes.size.toDouble()))
        if (ab != null) {
            if (ab is ArrayBuffer.Instance) {
                bytes.copyInto(ab.bytes)
                return ab
            }
            val u8 = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
            if (u8?.arrayStorage != null) {
                bytes.copyInto(u8.arrayStorage!!)
                return ab
            }
        }
        return ArrayBuffer.Instance(jsGlobal, jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? ArrayBuffer, bytes.copyOf())
    }

    private fun createBlobFromBytes(bytes: ByteArray, mimeType: String): BaseObject {
        val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        val u8 = Uint8Array.Instance(jsGlobal, rawUint8Ctor, bytes.copyOf())
        val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
        if (blobCtor != null) {
            val parts = GenericArray(jsGlobal, jsGlobal.Array, arrayOf<BaseObject?>(u8))
            val opts = GenericObject(jsGlobal).apply {
                set("type", jsGlobal.wrap(mimeType))
            }
            return blobCtor.construct(parts, opts)
        }
        return GenericObject(jsGlobal).apply {
            setHidden("__bytes", u8)
            setHidden("size", jsGlobal.wrap(bytes.size.toDouble()))
            setHidden("type", jsGlobal.wrap(mimeType))
        }
    }

    private fun asyncPromise(work: () -> BaseObject): JSPromise.Instance {
        val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        context.scheduler.queueMicrotask {
            try {
                promise.resolve(work())
            } catch (t: Throwable) {
                val errObj = when (t) {
                    is JSError.Thrown -> t.what
                    else -> createDomException("OperationError", t.message ?: (t::class.simpleName ?: "WebRTC error"))
                }
                promise.reject(errObj)
            }
        }
        return promise
    }

    private fun populateSimpleEventFields(
        evt: GenericObject,
        type: String,
        initDict: BaseObject? = null
    ) {
        val bubbles = initDict?.get("bubbles", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val cancelable = initDict?.get("cancelable", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
        val composed = initDict?.get("composed", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool() ?: false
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
    }

    private fun createDomException(name: String, message: String): BaseObject {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name)) ?: jsGlobal.wrap("$name: $message")
    }

    private fun GenericObject.defineReadOnly(name: String, value: BaseObject) {
        defineProperty(name, fn("get_$name") { _, _ -> value }, jsGlobal.NOOP)
    }

    private fun defineConfigurableAccessor(
        target: GenericObject,
        name: String,
        getter: BaseFunction,
        setter: BaseFunction? = null
    ) {
        val prop = BaseObject.ExtendedProperty(getter, setter, enumerable = true).apply {
            configurable = true
        }
        target.setProperty(name, prop)
    }

    private fun illegalCtor(ctorName: String, parentProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parentProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(parentProto)
                }
            }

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

    private companion object {
        const val PUMP_INTERVAL_MS: Double = 4.0
    }
}

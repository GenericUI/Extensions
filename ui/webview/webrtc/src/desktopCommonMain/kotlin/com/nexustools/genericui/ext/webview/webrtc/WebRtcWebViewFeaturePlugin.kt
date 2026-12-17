package com.nexustools.genericui.ext.webview.webrtc

import com.nexustools.knode.webrtc.RtcBundlePolicy
import com.nexustools.knode.webrtc.RtcConfiguration
import com.nexustools.knode.webrtc.RtcDataChannel
import com.nexustools.knode.webrtc.RtcDataChannelInit
import com.nexustools.knode.webrtc.RtcIceCandidate
import com.nexustools.knode.webrtc.RtcIceServer
import com.nexustools.knode.webrtc.RtcIceTransportPolicy
import com.nexustools.knode.webrtc.RtcMediaTrack
import com.nexustools.knode.webrtc.RtcPeerConnection
import com.nexustools.knode.webrtc.RtcRtcpMuxPolicy
import com.nexustools.knode.webrtc.RtcRtpTransceiver
import com.nexustools.knode.webrtc.RtcRtpTransceiverDirection
import com.nexustools.knode.webrtc.RtcSdpType
import com.nexustools.knode.webrtc.RtcSessionDescription
import com.nexustools.knode.webrtc.WebRtcPeerManager
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * [WebViewFeaturePlugin] (`genericui.webrtc`) bridging W3C WebRTC 1.0 JS globals in the isolated
 * desktop WebView worker to host-side [RtcPeerConnection] instances managed by [WebRtcPeerManager].
 */
class WebRtcWebViewFeaturePlugin(
    private val manager: WebRtcPeerManager = WebRtcPeerManager.shared
) : WebViewFeaturePlugin {

    private class HostPeerRecord(
        val webViewId: String,
        val peer: RtcPeerConnection,
        val context: WebViewHostPluginContext,
        val channelsByKey: LinkedHashMap<String, RtcDataChannel> = LinkedHashMap()
    )

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_WEBRTC
    override val defaultEnabled: Boolean = false

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsWebRtcBridge>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsWebRtcBridge>()
    private val hostPeersById = LinkedHashMap<String, HostPeerRecord>()
    private var nextChannelSeq: Int = 1

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsWebRtcBridge(context)
        lock.withLock {
            bridgesByRuntime[context.runtime] = bridge
            bridgesByEngine[context.engine] = bridge
        }
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = lock.withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return bridge.hasPendingAsyncWork()
    }

    override fun pumpAsyncWork(runtime: WebViewWorkerRuntime) {
        val bridge = lock.withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return
        bridge.pumpHostEvents()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        // CRITICAL: Never permanently dispose or remove bridges from maps here because
        // WebAlienDocumentEngine.replaceDocument calls onDocumentDisposed on every loadHtml().
        val bridge = lock.withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onWorkerDisposed(runtime: WebViewWorkerRuntime) {
        val bridge = lock.withLock {
            val fromRt = bridgesByRuntime.remove(runtime)
            val fromEng = bridgesByEngine.remove(runtime.engine)
            fromRt ?: fromEng
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        lock.withLock {
            activeContextsByWebView[context.webViewId] = context
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val peersToClose = lock.withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            val peerIds = hostPeersById.entries
                .filter { it.value.webViewId == context.webViewId }
                .map { it.key }
            peerIds.mapNotNull { hostPeersById.remove(it) }
        }
        for (rec in peersToClose) {
            if (!manager.closePeerConnection(rec.peer.id)) {
                rec.peer.close()
            }
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_CREATE_PEER -> handleCreatePeer(payload, context)
        CMD_CLOSE_PEER -> handleClosePeer(payload)
        CMD_CREATE_OFFER -> handleCreateOffer(payload)
        CMD_CREATE_ANSWER -> handleCreateAnswer(payload)
        CMD_SET_LOCAL_DESCRIPTION -> handleSetLocalDescription(payload)
        CMD_SET_REMOTE_DESCRIPTION -> handleSetRemoteDescription(payload)
        CMD_ADD_ICE_CANDIDATE -> handleAddIceCandidate(payload)
        CMD_RESTART_ICE -> handleRestartIce(payload)
        CMD_CREATE_DATA_CHANNEL -> handleCreateDataChannel(payload)
        CMD_DATA_CHANNEL_SEND -> handleDataChannelSend(payload)
        CMD_DATA_CHANNEL_CLOSE -> handleDataChannelClose(payload)
        CMD_ADD_TRACK -> handleAddTrack(payload)
        CMD_REMOVE_TRACK -> handleRemoveTrack(payload)
        CMD_ADD_TRANSCEIVER -> handleAddTransceiver(payload)
        CMD_GET_STATS -> handleGetStats(payload)
        CMD_GENERATE_CERTIFICATE -> handleGenerateCertificate(payload)
        else -> null
    }

    private fun handleCreatePeer(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val config = parseConfiguration(payload)
        val pc = manager.createPeerConnection(config)
        val record = HostPeerRecord(
            webViewId = context.webViewId,
            peer = pc,
            context = context
        )
        lock.withLock {
            hostPeersById[pc.id] = record
        }
        wirePeerCallbacks(record)
        return BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(true),
                "peerId" to BinaryValue.ofString(pc.id),
                "snapshot" to encodePeerSnapshot(pc)
            )
        )
    }

    private fun handleClosePeer(payload: BinaryValue?): BinaryValue {
        val peerId = payload?.get("peerId")?.asString() ?: return BinaryValue.ofBoolean(false)
        val rec = lock.withLock { hostPeersById.remove(peerId) } ?: return BinaryValue.ofBoolean(false)
        if (!manager.closePeerConnection(rec.peer.id)) {
            rec.peer.close()
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handleCreateOffer(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val iceRestart = payload?.get("iceRestart")?.asBoolean(false) == true
        return try {
            val desc = rec.peer.createOffer(iceRestart = iceRestart)
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "description" to encodeDescription(desc),
                    "snapshot" to encodePeerSnapshot(rec.peer)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            errResult("InvalidStateError", t.message ?: "createOffer failed")
        }
    }

    private fun handleCreateAnswer(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        return try {
            val desc = rec.peer.createAnswer()
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "description" to encodeDescription(desc),
                    "snapshot" to encodePeerSnapshot(rec.peer)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            errResult("InvalidStateError", t.message ?: "createAnswer failed")
        }
    }

    private fun handleSetLocalDescription(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val descVal = payload?.get("description")
        val desc = if (descVal != null && !descVal.isNull) {
            val typeStr = descVal["type"]?.asString() ?: return errResult("TypeError", "SessionDescription.type is required")
            val sdpStr = descVal["sdp"]?.asString() ?: ""
            RtcSessionDescription(RtcSdpType.fromWireValue(typeStr), sdpStr)
        } else {
            null
        }
        return try {
            rec.peer.setLocalDescription(desc)
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "snapshot" to encodePeerSnapshot(rec.peer)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            errResult("InvalidModificationError", t.message ?: "setLocalDescription failed")
        }
    }

    private fun handleSetRemoteDescription(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val descVal = payload?.get("description")
            ?: return errResult("TypeError", "SessionDescription is required")
        val typeStr = descVal["type"]?.asString()
            ?: return errResult("TypeError", "SessionDescription.type is required")
        val sdpStr = descVal["sdp"]?.asString() ?: ""
        return try {
            rec.peer.setRemoteDescription(RtcSessionDescription(RtcSdpType.fromWireValue(typeStr), sdpStr))
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "snapshot" to encodePeerSnapshot(rec.peer)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            errResult("InvalidModificationError", t.message ?: "setRemoteDescription failed")
        }
    }

    private fun handleAddIceCandidate(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val candVal = payload?.get("candidate")
        val cand = if (candVal == null || candVal.isNull) {
            null
        } else {
            RtcIceCandidate(
                candidate = candVal["candidate"]?.asString().orEmpty(),
                sdpMid = candVal["sdpMid"]?.asString(),
                sdpMLineIndex = candVal["sdpMLineIndex"]?.takeIf { !it.isNull }?.asInt(),
                usernameFragment = candVal["usernameFragment"]?.asString()
            )
        }
        return try {
            rec.peer.addIceCandidate(cand)
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "snapshot" to encodePeerSnapshot(rec.peer)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            errResult("OperationError", t.message ?: "addIceCandidate failed")
        }
    }

    private fun handleRestartIce(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return BinaryValue.ofBoolean(false)
        rec.peer.restartIce()
        return BinaryValue.ofBoolean(true)
    }

    private fun handleCreateDataChannel(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val label = payload?.get("label")?.asString().orEmpty()
        val ordered = payload?.get("ordered")?.asBoolean(true) ?: true
        val maxPacketLifeTime = payload?.get("maxPacketLifeTime")?.takeIf { !it.isNull }?.asInt()
        val maxRetransmits = payload?.get("maxRetransmits")?.takeIf { !it.isNull }?.asInt()
        val protocol = payload?.get("protocol")?.asString().orEmpty()
        val negotiated = payload?.get("negotiated")?.asBoolean(false) ?: false
        val id = payload?.get("id")?.takeIf { !it.isNull }?.asInt()

        return try {
            val ch = rec.peer.createDataChannel(
                label = label,
                options = RtcDataChannelInit(
                    ordered = ordered,
                    maxPacketLifeTime = maxPacketLifeTime,
                    maxRetransmits = maxRetransmits,
                    protocol = protocol,
                    negotiated = negotiated,
                    id = id
                )
            )
            val channelKey = registerChannel(rec, ch)
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "channelKey" to BinaryValue.ofString(channelKey),
                    "channel" to encodeChannelSnapshot(channelKey, ch)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            errResult("OperationError", t.message ?: "createDataChannel failed")
        }
    }

    private fun handleDataChannelSend(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val channelKey = payload?.get("channelKey")?.asString()
            ?: return errResult("InvalidStateError", "channelKey missing")
        val ch = lock.withLock { rec.channelsByKey[channelKey] }
            ?: return errResult("InvalidStateError", "Unknown RTCDataChannel '$channelKey'")
        val isBinary = payload["isBinary"]?.asBoolean(false) == true
        return try {
            if (isBinary) {
                val bytes = payload["bytes"]?.asBytes() ?: ByteArray(0)
                ch.send(bytes)
            } else {
                val text = payload["text"]?.asString().orEmpty()
                ch.send(text)
            }
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "bufferedAmount" to BinaryValue.ofLong(ch.bufferedAmount)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            errResult("InvalidStateError", t.message ?: "DataChannel.send failed")
        }
    }

    private fun handleDataChannelClose(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return BinaryValue.ofBoolean(false)
        val channelKey = payload?.get("channelKey")?.asString() ?: return BinaryValue.ofBoolean(false)
        val ch = lock.withLock { rec.channelsByKey[channelKey] } ?: return BinaryValue.ofBoolean(false)
        ch.close()
        return BinaryValue.ofBoolean(true)
    }

    private fun handleAddTrack(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val trackId = payload?.get("trackId")?.asString().orEmpty().ifEmpty { "track-1" }
        val kind = payload?.get("kind")?.asString().orEmpty().ifEmpty { "audio" }
        val label = payload?.get("label")?.asString().orEmpty()
        val streamIds = payload?.get("streamIds")?.arrayElements?.mapNotNull { it.asString() }.orEmpty()
        val sender = rec.peer.addTrack(RtcMediaTrack(trackId, kind, label), streamIds)
        return BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(true),
                "senderId" to BinaryValue.ofString(sender.id),
                "snapshot" to encodePeerSnapshot(rec.peer)
            )
        )
    }

    private fun handleRemoveTrack(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val senderId = payload?.get("senderId")?.asString() ?: return errResult("InvalidAccessError", "senderId missing")
        val sender = rec.peer.getSenders().firstOrNull { it.id == senderId }
        if (sender != null) {
            rec.peer.removeTrack(sender)
        }
        return BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(true),
                "snapshot" to encodePeerSnapshot(rec.peer)
            )
        )
    }

    private fun handleAddTransceiver(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val kind = payload?.get("kind")?.asString().orEmpty().ifEmpty { "audio" }
        val dir = RtcRtpTransceiverDirection.fromWireValue(payload?.get("direction")?.asString() ?: "sendrecv")
        val trackId = payload?.get("trackId")?.asString()
        val track = trackId?.let { RtcMediaTrack(it, kind, payload["label"]?.asString().orEmpty()) }
        val tr = rec.peer.addTransceiver(kind, track, dir)
        return BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(true),
                "mid" to (tr.mid?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "senderId" to BinaryValue.ofString(tr.sender.id),
                "snapshot" to encodePeerSnapshot(rec.peer)
            )
        )
    }

    private fun handleGetStats(payload: BinaryValue?): BinaryValue {
        val rec = findPeerRecord(payload) ?: return errResult("InvalidStateError", "Unknown RTCPeerConnection")
        val report = rec.peer.getStats()
        val entriesList = report.entries.values.map { entry ->
            val valuesObj = LinkedHashMap<String, BinaryValue>()
            for ((k, v) in entry.values) {
                valuesObj[k] = when (v) {
                    is Boolean -> BinaryValue.ofBoolean(v)
                    is Int -> BinaryValue.ofInt(v)
                    is Long -> BinaryValue.ofLong(v)
                    is Double -> BinaryValue.ofDouble(v)
                    else -> BinaryValue.ofString(v.toString())
                }
            }
            BinaryValue.ofObject(
                linkedMapOf(
                    "id" to BinaryValue.ofString(entry.id),
                    "timestamp" to BinaryValue.ofDouble(entry.timestampMs),
                    "type" to BinaryValue.ofString(entry.type),
                    "values" to BinaryValue.ofObject(valuesObj)
                )
            )
        }
        return BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(true),
                "entries" to BinaryValue.ofArray(entriesList)
            )
        )
    }

    private fun handleGenerateCertificate(payload: BinaryValue?): BinaryValue {
        val alg = payload?.get("algorithm")?.asString() ?: "ECDSA"
        val curve = payload?.get("namedCurve")?.asString() ?: "P-256"
        return try {
            val cert = manager.generateCertificateSync(alg, curve)
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "expires" to BinaryValue.ofLong(cert.expiresEpochMs),
                    "fingerprintAlgorithm" to BinaryValue.ofString(cert.fingerprintAlgorithm),
                    "fingerprint" to BinaryValue.ofString(cert.fingerprint)
                )
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            errResult("NotSupportedError", t.message ?: "generateCertificate failed")
        }
    }

    private fun registerChannel(rec: HostPeerRecord, ch: RtcDataChannel): String {
        val key = lock.withLock {
            val k = "dc-${nextChannelSeq++}"
            rec.channelsByKey[k] = ch
            k
        }
        wireChannelCallbacks(rec, key, ch)
        return key
    }

    private fun wirePeerCallbacks(rec: HostPeerRecord) {
        val pc = rec.peer
        val ctx = rec.context
        pc.onNegotiationNeeded = {
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_PEER_EVENT,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(pc.id),
                        "event" to BinaryValue.ofString("negotiationneeded"),
                        "snapshot" to encodePeerSnapshot(pc)
                    )
                )
            )
        }
        pc.onIceCandidate = { cand ->
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_ICE_CANDIDATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(pc.id),
                        "candidate" to (cand?.let { encodeCandidate(it) } ?: BinaryValue.Null),
                        "snapshot" to encodePeerSnapshot(pc)
                    )
                )
            )
        }
        pc.onIceCandidateError = { errorCode, errorText, address, port ->
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_PEER_EVENT,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(pc.id),
                        "event" to BinaryValue.ofString("icecandidateerror"),
                        "errorCode" to BinaryValue.ofInt(errorCode),
                        "errorText" to BinaryValue.ofString(errorText),
                        "address" to BinaryValue.ofString(address),
                        "port" to BinaryValue.ofInt(port),
                        "snapshot" to encodePeerSnapshot(pc)
                    )
                )
            )
        }
        pc.onSignalingStateChange = {
            emitPeerStateEvent(rec, "signalingstatechange")
        }
        pc.onIceConnectionStateChange = {
            emitPeerStateEvent(rec, "iceconnectionstatechange")
        }
        pc.onIceGatheringStateChange = {
            emitPeerStateEvent(rec, "icegatheringstatechange")
        }
        pc.onConnectionStateChange = {
            emitPeerStateEvent(rec, "connectionstatechange")
        }
        pc.onDataChannel = { ch ->
            val key = registerChannel(rec, ch)
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_DATA_CHANNEL,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(pc.id),
                        "channelKey" to BinaryValue.ofString(key),
                        "channel" to encodeChannelSnapshot(key, ch),
                        "snapshot" to encodePeerSnapshot(pc)
                    )
                )
            )
        }
        pc.onTrack = { tr ->
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_TRACK,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(pc.id),
                        "transceiver" to encodeTransceiver(tr),
                        "snapshot" to encodePeerSnapshot(pc)
                    )
                )
            )
        }
    }

    private fun emitPeerStateEvent(rec: HostPeerRecord, eventName: String) {
        val pc = rec.peer
        rec.context.emitWorkerPluginEvent(
            PLUGIN_ID,
            EVT_PEER_EVENT,
            BinaryValue.ofObject(
                linkedMapOf(
                    "peerId" to BinaryValue.ofString(pc.id),
                    "event" to BinaryValue.ofString(eventName),
                    "snapshot" to encodePeerSnapshot(pc)
                )
            )
        )
    }

    private fun wireChannelCallbacks(rec: HostPeerRecord, channelKey: String, ch: RtcDataChannel) {
        val ctx = rec.context
        val peerId = rec.peer.id
        ch.onOpen = {
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_DC_STATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString(channelKey),
                        "event" to BinaryValue.ofString("open"),
                        "channel" to encodeChannelSnapshot(channelKey, ch)
                    )
                )
            )
        }
        ch.onClosing = {
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_DC_STATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString(channelKey),
                        "event" to BinaryValue.ofString("closing"),
                        "channel" to encodeChannelSnapshot(channelKey, ch)
                    )
                )
            )
        }
        ch.onClose = {
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_DC_STATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString(channelKey),
                        "event" to BinaryValue.ofString("close"),
                        "channel" to encodeChannelSnapshot(channelKey, ch)
                    )
                )
            )
        }
        ch.onBufferedAmountLow = {
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_DC_STATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString(channelKey),
                        "event" to BinaryValue.ofString("bufferedamountlow"),
                        "channel" to encodeChannelSnapshot(channelKey, ch)
                    )
                )
            )
        }
        ch.onError = { msg ->
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_DC_STATE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString(channelKey),
                        "event" to BinaryValue.ofString("error"),
                        "message" to BinaryValue.ofString(msg),
                        "channel" to encodeChannelSnapshot(channelKey, ch)
                    )
                )
            )
        }
        ch.onTextMessage = { text ->
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_DC_MESSAGE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString(channelKey),
                        "isBinary" to BinaryValue.ofBoolean(false),
                        "text" to BinaryValue.ofString(text),
                        "channel" to encodeChannelSnapshot(channelKey, ch)
                    )
                )
            )
        }
        ch.onBinaryMessage = { bytes ->
            ctx.emitWorkerPluginEvent(
                PLUGIN_ID,
                EVT_DC_MESSAGE,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "peerId" to BinaryValue.ofString(peerId),
                        "channelKey" to BinaryValue.ofString(channelKey),
                        "isBinary" to BinaryValue.ofBoolean(true),
                        "bytes" to BinaryValue.ofBytes(bytes),
                        "channel" to encodeChannelSnapshot(channelKey, ch)
                    )
                )
            )
        }
    }

    private fun findPeerRecord(payload: BinaryValue?): HostPeerRecord? {
        val peerId = payload?.get("peerId")?.asString() ?: return null
        return lock.withLock { hostPeersById[peerId] }
    }

    private fun parseConfiguration(payload: BinaryValue?): RtcConfiguration {
        val cfg = payload?.get("configuration") ?: return RtcConfiguration()
        val iceServers = cfg["iceServers"]?.arrayElements?.map { srv ->
            val urls = srv["urls"]?.arrayElements?.mapNotNull { it.asString() }
                ?: listOfNotNull(srv["urls"]?.asString())
            RtcIceServer(
                urls = urls,
                username = srv["username"]?.asString(),
                credential = srv["credential"]?.asString(),
                credentialType = srv["credentialType"]?.asString() ?: "password"
            )
        }.orEmpty()
        val policy = RtcIceTransportPolicy.fromWireValue(cfg["iceTransportPolicy"]?.asString() ?: "all")
        val bundle = RtcBundlePolicy.fromWireValue(cfg["bundlePolicy"]?.asString() ?: "balanced")
        val rtcpMux = RtcRtcpMuxPolicy.fromWireValue(cfg["rtcpMuxPolicy"]?.asString() ?: "require")
        val poolSize = cfg["iceCandidatePoolSize"]?.asInt(0) ?: 0
        return RtcConfiguration(
            iceServers = iceServers,
            iceTransportPolicy = policy,
            bundlePolicy = bundle,
            rtcpMuxPolicy = rtcpMux,
            iceCandidatePoolSize = poolSize
        )
    }

    private fun encodePeerSnapshot(pc: RtcPeerConnection): BinaryValue {
        val iceParamsLocal = pc.iceTransport.getLocalParameters()
        val iceParamsRemote = pc.iceTransport.getRemoteParameters()
        val selectedPair = pc.iceTransport.getSelectedCandidatePair()
        val map = linkedMapOf<String, BinaryValue>(
            "signalingState" to BinaryValue.ofString(pc.signalingState.wireValue),
            "iceGatheringState" to BinaryValue.ofString(pc.iceGatheringState.wireValue),
            "iceConnectionState" to BinaryValue.ofString(pc.iceConnectionState.wireValue),
            "connectionState" to BinaryValue.ofString(pc.connectionState.wireValue),
            "localDescription" to (pc.localDescription?.let { encodeDescription(it) } ?: BinaryValue.Null),
            "currentLocalDescription" to (pc.currentLocalDescription?.let { encodeDescription(it) } ?: BinaryValue.Null),
            "pendingLocalDescription" to (pc.pendingLocalDescription?.let { encodeDescription(it) } ?: BinaryValue.Null),
            "remoteDescription" to (pc.remoteDescription?.let { encodeDescription(it) } ?: BinaryValue.Null),
            "currentRemoteDescription" to (pc.currentRemoteDescription?.let { encodeDescription(it) } ?: BinaryValue.Null),
            "pendingRemoteDescription" to (pc.pendingRemoteDescription?.let { encodeDescription(it) } ?: BinaryValue.Null),
            "canTrickleIceCandidates" to (pc.canTrickleIceCandidates?.let { BinaryValue.ofBoolean(it) } ?: BinaryValue.Null),
            "sctpState" to BinaryValue.ofString(pc.sctp.state),
            "sctpMaxMessageSize" to BinaryValue.ofDouble(pc.sctp.maxMessageSize),
            "sctpMaxChannels" to (pc.sctp.maxChannels?.let { BinaryValue.ofInt(it) } ?: BinaryValue.Null),
            "iceRole" to BinaryValue.ofString(pc.iceTransport.role),
            "iceTransportState" to BinaryValue.ofString(pc.iceTransport.state.wireValue),
            "iceLocalCandidates" to BinaryValue.ofArray(pc.iceTransport.getLocalCandidates().map { encodeCandidate(it) }),
            "iceRemoteCandidates" to BinaryValue.ofArray(pc.iceTransport.getRemoteCandidates().map { encodeCandidate(it) }),
            "selectedPair" to (selectedPair?.let {
                BinaryValue.ofObject(
                    linkedMapOf(
                        "local" to encodeCandidate(it.local),
                        "remote" to encodeCandidate(it.remote)
                    )
                )
            } ?: BinaryValue.Null),
            "localIceParams" to (iceParamsLocal?.let {
                BinaryValue.ofObject(
                    linkedMapOf(
                        "usernameFragment" to BinaryValue.ofString(it.first),
                        "password" to BinaryValue.ofString(it.second)
                    )
                )
            } ?: BinaryValue.Null),
            "remoteIceParams" to (iceParamsRemote?.let {
                BinaryValue.ofObject(
                    linkedMapOf(
                        "usernameFragment" to BinaryValue.ofString(it.first),
                        "password" to BinaryValue.ofString(it.second)
                    )
                )
            } ?: BinaryValue.Null),
            "transceivers" to BinaryValue.ofArray(pc.getTransceivers().map { encodeTransceiver(it) })
        )
        return BinaryValue.ofObject(map)
    }

    private fun encodeDescription(desc: RtcSessionDescription): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "type" to BinaryValue.ofString(desc.type.wireValue),
                "sdp" to BinaryValue.ofString(desc.sdp)
            )
        )

    private fun encodeCandidate(cand: RtcIceCandidate): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "candidate" to BinaryValue.ofString(cand.candidate),
                "sdpMid" to (cand.sdpMid?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "sdpMLineIndex" to (cand.sdpMLineIndex?.let { BinaryValue.ofInt(it) } ?: BinaryValue.Null),
                "usernameFragment" to (cand.usernameFragment?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "foundation" to (cand.foundation?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "component" to BinaryValue.ofInt(cand.component),
                "protocol" to BinaryValue.ofString(cand.protocol),
                "priority" to BinaryValue.ofLong(cand.priority),
                "address" to (cand.address?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "port" to (cand.port?.let { BinaryValue.ofInt(it) } ?: BinaryValue.Null),
                "type" to (cand.type?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "relatedAddress" to (cand.relatedAddress?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "relatedPort" to (cand.relatedPort?.let { BinaryValue.ofInt(it) } ?: BinaryValue.Null)
            )
        )

    private fun encodeChannelSnapshot(channelKey: String, ch: RtcDataChannel): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "channelKey" to BinaryValue.ofString(channelKey),
                "label" to BinaryValue.ofString(ch.label),
                "ordered" to BinaryValue.ofBoolean(ch.ordered),
                "maxPacketLifeTime" to (ch.maxPacketLifeTime?.let { BinaryValue.ofInt(it) } ?: BinaryValue.Null),
                "maxRetransmits" to (ch.maxRetransmits?.let { BinaryValue.ofInt(it) } ?: BinaryValue.Null),
                "protocol" to BinaryValue.ofString(ch.protocol),
                "negotiated" to BinaryValue.ofBoolean(ch.negotiated),
                "id" to (ch.id?.let { BinaryValue.ofInt(it) } ?: BinaryValue.Null),
                "readyState" to BinaryValue.ofString(ch.readyState.wireValue),
                "bufferedAmount" to BinaryValue.ofLong(ch.bufferedAmount)
            )
        )

    private fun encodeTransceiver(tr: RtcRtpTransceiver): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "mid" to (tr.mid?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null),
                "kind" to BinaryValue.ofString(tr.kind),
                "direction" to BinaryValue.ofString(tr.direction.wireValue),
                "currentDirection" to (tr.currentDirection?.let { BinaryValue.ofString(it.wireValue) } ?: BinaryValue.Null),
                "stopped" to BinaryValue.ofBoolean(tr.stopped),
                "senderId" to BinaryValue.ofString(tr.sender.id),
                "senderTrack" to (tr.sender.track?.let { encodeTrack(it) } ?: BinaryValue.Null),
                "receiverId" to BinaryValue.ofString(tr.receiver.id),
                "receiverTrack" to encodeTrack(tr.receiver.track)
            )
        )

    private fun encodeTrack(t: RtcMediaTrack): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "id" to BinaryValue.ofString(t.id),
                "kind" to BinaryValue.ofString(t.kind),
                "label" to BinaryValue.ofString(t.label),
                "enabled" to BinaryValue.ofBoolean(t.enabled),
                "muted" to BinaryValue.ofBoolean(t.muted),
                "readyState" to BinaryValue.ofString(t.readyState)
            )
        )

    private fun errResult(errorName: String, message: String): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(false),
                "errorName" to BinaryValue.ofString(errorName),
                "message" to BinaryValue.ofString(message)
            )
        )

    companion object {
        const val PLUGIN_ID: String = "genericui.webrtc"
        const val CMD_CREATE_PEER: String = "webrtc.createPeer"
        const val CMD_CLOSE_PEER: String = "webrtc.closePeer"
        const val CMD_CREATE_OFFER: String = "webrtc.createOffer"
        const val CMD_CREATE_ANSWER: String = "webrtc.createAnswer"
        const val CMD_SET_LOCAL_DESCRIPTION: String = "webrtc.setLocalDescription"
        const val CMD_SET_REMOTE_DESCRIPTION: String = "webrtc.setRemoteDescription"
        const val CMD_ADD_ICE_CANDIDATE: String = "webrtc.addIceCandidate"
        const val CMD_RESTART_ICE: String = "webrtc.restartIce"
        const val CMD_CREATE_DATA_CHANNEL: String = "webrtc.createDataChannel"
        const val CMD_DATA_CHANNEL_SEND: String = "webrtc.dataChannelSend"
        const val CMD_DATA_CHANNEL_CLOSE: String = "webrtc.dataChannelClose"
        const val CMD_ADD_TRACK: String = "webrtc.addTrack"
        const val CMD_REMOVE_TRACK: String = "webrtc.removeTrack"
        const val CMD_ADD_TRANSCEIVER: String = "webrtc.addTransceiver"
        const val CMD_GET_STATS: String = "webrtc.getStats"
        const val CMD_GENERATE_CERTIFICATE: String = "webrtc.generateCertificate"

        const val EVT_PEER_EVENT: String = "webrtc.peerEvent"
        const val EVT_ICE_CANDIDATE: String = "webrtc.iceCandidate"
        const val EVT_DATA_CHANNEL: String = "webrtc.dataChannel"
        const val EVT_TRACK: String = "webrtc.track"
        const val EVT_DC_STATE: String = "webrtc.dcState"
        const val EVT_DC_MESSAGE: String = "webrtc.dcMessage"
    }
}

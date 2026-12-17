package com.nexustools.genericui.ext.capture.webview

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.ext.capture.CapturedMediaTrack
import com.nexustools.genericui.ext.capture.CapturedTrackKind
import com.nexustools.genericui.ext.capture.MediaCaptureConstraints
import com.nexustools.genericui.ext.capture.MediaCaptureException
import com.nexustools.genericui.ext.capture.MediaCaptureManager
import com.nexustools.genericui.ext.capture.MediaDeviceDescriptor
import com.nexustools.genericui.ext.capture.MediaRecordingChunk
import com.nexustools.genericui.ext.capture.MediaRecordingOptions
import com.nexustools.genericui.ext.capture.MediaRecordingSession
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * [WebViewFeaturePlugin] (`genericui.mediacapture`) bridging W3C Media Capture & Streams
 * (`navigator.mediaDevices`, `MediaStream`, `MediaStreamTrack`, `MediaDeviceInfo`,
 * `InputDeviceInfo`) and `MediaRecorder` / `BlobEvent` to [MediaCaptureManager].
 */
class MediaCaptureWebViewFeaturePlugin(
    private val captureManager: MediaCaptureManager = MediaCaptureManager.shared
) : WebViewFeaturePlugin {

    private class BridgePair(
        val captureBridge: NjsMediaCaptureBridge,
        val recorderBridge: NjsMediaRecorderBridge
    )

    private class HostTrackEntry(
        val webViewId: String,
        val track: CapturedMediaTrack
    )

    private class HostRecorderEntry(
        val webViewId: String,
        val session: MediaRecordingSession
    )

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_MEDIA_CAPTURE
    override val defaultEnabled: Boolean = false

    private val logger = NullLogger("genericui:capture:webview")
    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, BridgePair>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, BridgePair>()
    private val hostTracksById = LinkedHashMap<String, HostTrackEntry>()
    private val hostRecordersById = LinkedHashMap<String, HostRecorderEntry>()
    private var deviceChangeDisposable: Disposable? = null
    private var nextStreamOrdinal: Long = 1L
    private var nextRecorderOrdinal: Long = 1L

    private inline fun <T> withLock(block: () -> T): T = lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val captureBridge = NjsMediaCaptureBridge(context)
        val recorderBridge = NjsMediaRecorderBridge(context, captureBridge)
        val pair = BridgePair(captureBridge, recorderBridge)
        withLock {
            bridgesByRuntime[context.runtime] = pair
            bridgesByEngine[context.engine] = pair
        }
        captureBridge.install()
        recorderBridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val pair = withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return pair.captureBridge.hasPendingAsyncWork() || pair.recorderBridge.hasPendingAsyncWork()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        val pair = withLock {
            bridgesByEngine[engine]
        } ?: return
        // CRITICAL: Only reset document-scoped state; never dispose permanently or remove from maps.
        pair.recorderBridge.resetForNewDocument()
        pair.captureBridge.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        val needListener = withLock {
            activeContextsByWebView[context.webViewId] = context
            deviceChangeDisposable == null || deviceChangeDisposable?.isDisposed == true
        }
        if (needListener) {
            val disp = captureManager.addDeviceChangeListener {
                broadcastDeviceChangeToAttachedSessions()
            }
            val stale = withLock {
                if (deviceChangeDisposable == null || deviceChangeDisposable?.isDisposed == true) {
                    deviceChangeDisposable = disp
                    null
                } else {
                    disp
                }
            }
            stale?.dispose()
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val (tracksToStop, recordersToStop) = withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            val rList = hostRecordersById.entries
                .filter { it.value.webViewId == context.webViewId }
                .map { it.key to it.value.session }
            for ((rid, _) in rList) hostRecordersById.remove(rid)

            val tList = hostTracksById.entries
                .filter { it.value.webViewId == context.webViewId }
                .map { it.key to it.value.track }
            for ((tid, _) in tList) hostTracksById.remove(tid)

            tList.map { it.second } to rList.map { it.second }
        }
        for (rec in recordersToStop) {
            try {
                rec.stop()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed stopping recorder on WebView detach:", t.message ?: t)
            }
        }
        for (t in tracksToStop) {
            try {
                t.stop()
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
                logger.warn("Failed stopping track on WebView detach:", err.message ?: err)
            }
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_ENUMERATE_DEVICES -> handleEnumerateDevices()
        CMD_GET_USER_MEDIA -> handleGetUserMedia(payload, context)
        CMD_GET_DISPLAY_MEDIA -> handleGetDisplayMedia(payload, context)
        CMD_STOP_TRACK -> handleStopTrack(payload)
        CMD_CLONE_TRACK -> handleCloneTrack(payload, context)
        CMD_SET_TRACK_ENABLED -> handleSetTrackEnabled(payload)
        CMD_RECORDER_START -> handleRecorderStart(payload, context)
        CMD_RECORDER_PAUSE -> handleRecorderPause(payload)
        CMD_RECORDER_RESUME -> handleRecorderResume(payload)
        CMD_RECORDER_REQUEST_DATA -> handleRecorderRequestData(payload)
        CMD_RECORDER_STOP -> handleRecorderStop(payload)
        CMD_STOP_DOCUMENT_RESOURCES -> handleStopDocumentResources(context)
        else -> null
    }

    private fun broadcastDeviceChangeToAttachedSessions() {
        val contexts = withLock { activeContextsByWebView.values.toList() }
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_DEVICE_CHANGE, null)
        }
    }

    private fun handleEnumerateDevices(): BinaryValue {
        val devices = try {
            captureManager.enumerateDevices()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed enumerating capture devices:", t.message ?: t)
            emptyList()
        }
        return BinaryValue.ofArray(devices.map { encodeDeviceDescriptor(it) })
    }

    private fun handleGetUserMedia(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue = executeCaptureRequest(context) {
        val constraints = parseConstraints(payload, isDisplay = false)
        runBlocking { captureManager.getUserMedia(constraints) }
    }

    private fun handleGetDisplayMedia(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue = executeCaptureRequest(context) {
        val constraints = parseConstraints(payload, isDisplay = true)
        runBlocking { captureManager.getDisplayMedia(constraints) }
    }

    private inline fun executeCaptureRequest(
        context: WebViewHostPluginContext,
        captureBlock: () -> List<CapturedMediaTrack>
    ): BinaryValue {
        return try {
            val tracks = captureBlock()
            val streamId = withLock {
                for (t in tracks) {
                    hostTracksById[t.id] = HostTrackEntry(context.webViewId, t)
                }
                "ms-host-${nextStreamOrdinal++}"
            }
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "streamId" to BinaryValue.ofString(streamId),
                    "tracks" to BinaryValue.ofArray(tracks.map { encodeTrack(it) })
                )
            )
        } catch (mce: MediaCaptureException) {
            captureError(mce.errorName, mce.message ?: "Media capture error", mce.constraintName)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Media capture request failed:", t.message ?: t)
            captureError(
                MediaCaptureException.NOT_READABLE_ERROR,
                t.message ?: "Media capture failed"
            )
        }
    }

    private fun handleStopTrack(payload: BinaryValue?): BinaryValue {
        val trackId = payload?.get("trackId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.ofBoolean(false)
        val entry = withLock { hostTracksById.remove(trackId) } ?: return BinaryValue.ofBoolean(false)
        try {
            entry.track.stop()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed stopping track '$trackId':", t.message ?: t)
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun handleCloneTrack(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val trackId = payload?.get("trackId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return captureError(MediaCaptureException.NOT_FOUND_ERROR, "trackId is required")
        val entry = withLock { hostTracksById[trackId] }
            ?: return captureError(MediaCaptureException.NOT_FOUND_ERROR, "Track '$trackId' not found")
        val cloned = entry.track.clone()
        withLock {
            hostTracksById[cloned.id] = HostTrackEntry(context.webViewId, cloned)
        }
        return BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(true),
                "track" to encodeTrack(cloned)
            )
        )
    }

    private fun handleSetTrackEnabled(payload: BinaryValue?): BinaryValue {
        val trackId = payload?.get("trackId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return BinaryValue.ofBoolean(false)
        val enabled = payload["enabled"]?.asBoolean(true) ?: true
        val entry = withLock { hostTracksById[trackId] } ?: return BinaryValue.ofBoolean(false)
        entry.track.enabled = enabled
        return BinaryValue.ofBoolean(true)
    }

    private fun handleRecorderStart(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val trackIds = payload?.get("trackIds")?.arrayElements?.mapNotNull { it.asString() }.orEmpty()
        val tracks = withLock {
            trackIds.mapNotNull { hostTracksById[it]?.track }
        }
        if (tracks.isEmpty()) {
            return captureError(
                MediaCaptureException.INVALID_STATE_ERROR,
                "Cannot start MediaRecorder without active host tracks."
            )
        }
        val mimeType = payload?.get("mimeType")?.asString().orEmpty()
        val audioBps = payload?.get("audioBitsPerSecond")?.asInt(128_000)?.takeIf { it > 0 } ?: 128_000
        val videoBps = payload?.get("videoBitsPerSecond")?.asInt(2_500_000)?.takeIf { it > 0 } ?: 2_500_000
        val bps = payload?.get("bitsPerSecond")?.asInt(0)?.takeIf { it > 0 }
        val timeslice = payload?.get("timeslice")?.asLong(0L)?.takeIf { it > 0L }

        return try {
            val session = captureManager.createRecorder(
                tracks = tracks,
                options = MediaRecordingOptions(
                    mimeType = mimeType,
                    audioBitsPerSecond = audioBps,
                    videoBitsPerSecond = videoBps,
                    bitsPerSecond = bps,
                    timesliceMs = timeslice
                )
            )
            session.start(timeslice)
            val recorderId = withLock {
                val rid = "mr-host-${nextRecorderOrdinal++}"
                hostRecordersById[rid] = HostRecorderEntry(context.webViewId, session)
                rid
            }
            BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "recorderId" to BinaryValue.ofString(recorderId),
                    "mimeType" to BinaryValue.ofString(session.mimeType),
                    "audioBitsPerSecond" to BinaryValue.ofInt(session.audioBitsPerSecond),
                    "videoBitsPerSecond" to BinaryValue.ofInt(session.videoBitsPerSecond)
                )
            )
        } catch (mce: MediaCaptureException) {
            captureError(mce.errorName, mce.message ?: "Failed to start MediaRecorder")
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed starting MediaRecorder:", t.message ?: t)
            captureError(MediaCaptureException.NOT_SUPPORTED_ERROR, t.message ?: "Failed to start MediaRecorder")
        }
    }

    private fun handleRecorderPause(payload: BinaryValue?): BinaryValue {
        val rid = payload?.get("recorderId")?.asString().orEmpty()
        val entry = withLock { hostRecordersById[rid] }
            ?: return captureError(MediaCaptureException.INVALID_STATE_ERROR, "Unknown recorder '$rid'")
        return try {
            entry.session.pause()
            BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
        } catch (mce: MediaCaptureException) {
            captureError(mce.errorName, mce.message ?: "Pause failed")
        }
    }

    private fun handleRecorderResume(payload: BinaryValue?): BinaryValue {
        val rid = payload?.get("recorderId")?.asString().orEmpty()
        val entry = withLock { hostRecordersById[rid] }
            ?: return captureError(MediaCaptureException.INVALID_STATE_ERROR, "Unknown recorder '$rid'")
        return try {
            entry.session.resume()
            BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true)))
        } catch (mce: MediaCaptureException) {
            captureError(mce.errorName, mce.message ?: "Resume failed")
        }
    }

    private fun handleRecorderRequestData(payload: BinaryValue?): BinaryValue {
        val rid = payload?.get("recorderId")?.asString().orEmpty()
        val entry = withLock { hostRecordersById[rid] }
            ?: return captureError(MediaCaptureException.INVALID_STATE_ERROR, "Unknown recorder '$rid'")
        return try {
            val chunk = entry.session.requestData()
            encodeChunkResponse(chunk, entry.session.mimeType)
        } catch (mce: MediaCaptureException) {
            captureError(mce.errorName, mce.message ?: "requestData failed")
        }
    }

    private fun handleRecorderStop(payload: BinaryValue?): BinaryValue {
        val rid = payload?.get("recorderId")?.asString().orEmpty()
        val entry = withLock { hostRecordersById.remove(rid) }
            ?: return BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(true), "hasChunk" to BinaryValue.ofBoolean(false)))
        return try {
            val chunk = entry.session.stop()
            encodeChunkResponse(chunk, entry.session.mimeType)
        } catch (mce: MediaCaptureException) {
            captureError(mce.errorName, mce.message ?: "stop failed")
        }
    }

    private fun handleStopDocumentResources(context: WebViewHostPluginContext): BinaryValue {
        val (tracks, recorders) = withLock {
            val rList = hostRecordersById.entries
                .filter { it.value.webViewId == context.webViewId }
                .map { it.key to it.value.session }
            for ((rid, _) in rList) hostRecordersById.remove(rid)

            val tList = hostTracksById.entries
                .filter { it.value.webViewId == context.webViewId }
                .map { it.key to it.value.track }
            for ((tid, _) in tList) hostTracksById.remove(tid)

            tList.map { it.second } to rList.map { it.second }
        }
        for (rec in recorders) {
            try {
                rec.stop()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed stopping recorder during document resource cleanup:", t.message ?: t)
            }
        }
        for (t in tracks) {
            try {
                t.stop()
            } catch (err: Throwable) {
                if (err is CancellationException || err is Error) throw err
                logger.warn("Failed stopping track during document resource cleanup:", err.message ?: err)
            }
        }
        return BinaryValue.ofBoolean(true)
    }

    private fun encodeChunkResponse(chunk: MediaRecordingChunk?, fallbackMime: String): BinaryValue {
        if (chunk == null) {
            return BinaryValue.ofObject(
                linkedMapOf(
                    "ok" to BinaryValue.ofBoolean(true),
                    "hasChunk" to BinaryValue.ofBoolean(false),
                    "mimeType" to BinaryValue.ofString(fallbackMime)
                )
            )
        }
        return BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(true),
                "hasChunk" to BinaryValue.ofBoolean(true),
                "bytes" to BinaryValue.ofBytes(chunk.data),
                "mimeType" to BinaryValue.ofString(chunk.mimeType),
                "timestampMs" to BinaryValue.ofLong(chunk.timestampMs),
                "sequenceIndex" to BinaryValue.ofInt(chunk.sequenceIndex),
                "isFinal" to BinaryValue.ofBoolean(chunk.isFinal)
            )
        )
    }

    private fun encodeDeviceDescriptor(d: MediaDeviceDescriptor): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf<String, BinaryValue>(
                "deviceId" to BinaryValue.ofString(d.deviceId),
                "kind" to BinaryValue.ofString(d.kind.w3cName),
                "label" to BinaryValue.ofString(d.label),
                "groupId" to BinaryValue.ofString(d.groupId),
                "maxChannelCount" to BinaryValue.ofInt(d.maxChannelCount),
                "maxFrameRate" to BinaryValue.ofDouble(d.maxFrameRate),
                "supportedSampleRates" to BinaryValue.ofArray(d.supportedSampleRates.map { BinaryValue.ofInt(it) }),
                "supportedWidths" to BinaryValue.ofArray(d.supportedWidths.map { BinaryValue.ofInt(it) }),
                "supportedHeights" to BinaryValue.ofArray(d.supportedHeights.map { BinaryValue.ofInt(it) })
            ).apply {
                if (d.facingMode != null) {
                    put("facingMode", BinaryValue.ofString(d.facingMode))
                }
            }
        )

    private fun encodeTrack(t: CapturedMediaTrack): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf<String, BinaryValue>(
                "id" to BinaryValue.ofString(t.id),
                "kind" to BinaryValue.ofString(t.kind.w3cName),
                "label" to BinaryValue.ofString(t.label),
                "deviceId" to BinaryValue.ofString(t.deviceId),
                "state" to BinaryValue.ofString(t.state.w3cName),
                "enabled" to BinaryValue.ofBoolean(t.enabled),
                "muted" to BinaryValue.ofBoolean(t.muted),
                "sampleRate" to BinaryValue.ofInt(t.sampleRate),
                "channelCount" to BinaryValue.ofInt(t.channelCount),
                "echoCancellation" to BinaryValue.ofBoolean(t.echoCancellation),
                "noiseSuppression" to BinaryValue.ofBoolean(t.noiseSuppression),
                "autoGainControl" to BinaryValue.ofBoolean(t.autoGainControl),
                "width" to BinaryValue.ofInt(t.width),
                "height" to BinaryValue.ofInt(t.height),
                "frameRate" to BinaryValue.ofDouble(t.frameRate)
            ).apply {
                if (t.facingMode != null) {
                    put("facingMode", BinaryValue.ofString(t.facingMode))
                }
                if (t.displaySurface != null) {
                    put("displaySurface", BinaryValue.ofString(t.displaySurface))
                }
            }
        )

    private fun parseConstraints(payload: BinaryValue?, isDisplay: Boolean): MediaCaptureConstraints {
        if (payload == null || payload.isNull) {
            return if (isDisplay) {
                MediaCaptureConstraints(videoEnabled = true, displayMedia = true)
            } else {
                MediaCaptureConstraints(audioEnabled = false, videoEnabled = false)
            }
        }
        return MediaCaptureConstraints(
            audioEnabled = payload["audioEnabled"]?.asBoolean(false) ?: false,
            videoEnabled = payload["videoEnabled"]?.asBoolean(isDisplay) ?: isDisplay,
            displayMedia = isDisplay,
            audioDeviceId = payload["audioDeviceId"]?.asString()?.takeIf { it.isNotBlank() },
            audioDeviceIdExact = payload["audioDeviceIdExact"]?.asBoolean(false) ?: false,
            videoDeviceId = payload["videoDeviceId"]?.asString()?.takeIf { it.isNotBlank() },
            videoDeviceIdExact = payload["videoDeviceIdExact"]?.asBoolean(false) ?: false,
            sampleRate = payload["sampleRate"]?.asInt(0)?.takeIf { it > 0 },
            channelCount = payload["channelCount"]?.asInt(0)?.takeIf { it > 0 },
            echoCancellation = payload["echoCancellation"]?.takeIf { !it.isNull }?.asBoolean(),
            noiseSuppression = payload["noiseSuppression"]?.takeIf { !it.isNull }?.asBoolean(),
            autoGainControl = payload["autoGainControl"]?.takeIf { !it.isNull }?.asBoolean(),
            width = payload["width"]?.asInt(0)?.takeIf { it > 0 },
            height = payload["height"]?.asInt(0)?.takeIf { it > 0 },
            frameRate = payload["frameRate"]?.asDouble(0.0)?.takeIf { it > 0.0 },
            facingMode = payload["facingMode"]?.asString()?.takeIf { it.isNotBlank() },
            facingModeExact = payload["facingModeExact"]?.asBoolean(false) ?: false,
            displaySurface = payload["displaySurface"]?.asString()?.takeIf { it.isNotBlank() },
            systemAudio = payload["systemAudio"]?.asBoolean(false) ?: false
        )
    }

    private fun captureError(
        errorName: String,
        message: String,
        constraintName: String? = null
    ): BinaryValue = BinaryValue.ofObject(
        linkedMapOf<String, BinaryValue>(
            "ok" to BinaryValue.ofBoolean(false),
            "errorName" to BinaryValue.ofString(errorName),
            "message" to BinaryValue.ofString(message)
        ).apply {
            if (constraintName != null) {
                put("constraintName", BinaryValue.ofString(constraintName))
            }
        }
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.mediacapture"

        const val CMD_ENUMERATE_DEVICES: String = "enumerateDevices"
        const val CMD_GET_USER_MEDIA: String = "getUserMedia"
        const val CMD_GET_DISPLAY_MEDIA: String = "getDisplayMedia"
        const val CMD_STOP_TRACK: String = "stopTrack"
        const val CMD_CLONE_TRACK: String = "cloneTrack"
        const val CMD_SET_TRACK_ENABLED: String = "setTrackEnabled"
        const val CMD_RECORDER_START: String = "recorderStart"
        const val CMD_RECORDER_PAUSE: String = "recorderPause"
        const val CMD_RECORDER_RESUME: String = "recorderResume"
        const val CMD_RECORDER_REQUEST_DATA: String = "recorderRequestData"
        const val CMD_RECORDER_STOP: String = "recorderStop"
        const val CMD_STOP_DOCUMENT_RESOURCES: String = "stopDocumentResources"

        const val EVT_DEVICE_CHANGE: String = "devicechange"
    }
}

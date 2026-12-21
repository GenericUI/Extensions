package com.nexustools.genericui.ext.media.webview

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.ext.media.alien.VideoPlayerAlienImpl
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.engine.WorkerPlatformServices
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Or
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource

private val catchLogger = NullLogger("genericui:media")

/**
 * NJS bindings for W3C Media Source Extensions (`MediaSource`, `SourceBuffer`, `SourceBufferList`,
 * `TimeRanges`, `URL.createObjectURL(mediaSource)`) with real ISO-BMFF/fMP4 and WebM/EBML
 * box/cluster parsing, and W3C Encrypted Media Extensions (`org.w3.clearkey`:
 * `navigator.requestMediaKeySystemAccess`, `MediaKeySystemAccess`, `MediaKeys`, `MediaKeySession`,
 * `MediaKeyStatusMap`, `MediaEncryptedEvent`, `MediaKeyMessageEvent`).
 */
class NjsMediaSourceBridge(
    private val context: WebViewWorkerPluginContext,
    private val trackListController: WebMediaTrackListController
) {
    private class MseTrackInfo(
        val id: String,
        val isAudio: Boolean,
        val timescale: Long,
        val language: String,
        val label: String,
        var defaultSampleDuration: Long = 0L,
        var runningDecodeTime: Long = 0L
    )

    private class SourceBufferState(
        val mediaSource: MediaSourceState,
        val mimeType: String,
        val jsObj: GenericObject
    ) {
        var mode: String = "segments"
        var updating: Boolean = false
        var timestampOffset: Double = 0.0
        var appendWindowStart: Double = 0.0
        var appendWindowEnd: Double = Double.POSITIVE_INFINITY
        var appendToken: Long = 0L
        val bufferedRanges: MutableList<Pair<Double, Double>> = ArrayList()
        val rawChunks: MutableList<ByteArray> = ArrayList()
        var unparsedBuffer: ByteArray = ByteArray(0)
        var movieTimescale: Long = 1000L
        var movieDurationSec: Double = 0.0
        var hasMoov: Boolean = false
        var hasMoof: Boolean = false
        var hasMdat: Boolean = false
        var ebmlClusters: Int = 0
        var pendingMoofForSegment: Boolean = false
        var pendingMdatForSegment: Boolean = false
        var mediaSegmentsSinceLastFeed: Int = 0
        var lastFedByteCount: Int = 0
        var emebTimecodeScaleNs: Long = 1_000_000L
        var emebDurationSec: Double = 0.0
        val tracksById: LinkedHashMap<Int, MseTrackInfo> = LinkedHashMap()
        val ebmlTracks: MutableList<MseTrackInfo> = ArrayList()
        val psshPayloads: MutableList<ByteArray> = ArrayList()
        var encryptedNotified: Boolean = false
        var hasEmittedAppendDiag: Boolean = false
        var hasEmittedMediaAppendDiag: Boolean = false
    }

    private class MediaSourceState(
        val jsObj: GenericObject
    ) {
        var readyState: String = "closed"
        var duration: Double = Double.NaN
        val sourceBuffers: MutableList<SourceBufferState> = ArrayList()
        val activeSourceBuffers: MutableList<SourceBufferState> = ArrayList()
        lateinit var sourceBuffersJs: GenericObject
        lateinit var activeSourceBuffersJs: GenericObject
        var attachedElement: WebDomElement? = null
        var playerImpl: VideoPlayerAlienImpl? = null
        var onElementMediaLoaded: ((String, Double) -> Unit)? = null
        var tempFilePath: String? = null
        var objectUrl: String? = null
        var hasFedMediaToPlayer: Boolean = false
        var lastFedDuration: Double = Double.NaN
        var lastFedBufferedEndSec: Double = 0.0
        var lastFeedMark: TimeSource.Monotonic.ValueTimeMark? = null
        var fedTimelineOffsetSec: Double = 0.0
        var playerReportsAbsoluteSliceTimecodes: Boolean = false
        var lastFedSliceLastClusterStartSec: Double = Double.NEGATIVE_INFINITY
        var pendingNextSliceStartSec: Double? = null
        @Volatile
        var pendingPlaybackFinishedRefeed: Boolean = false
    }

    private companion object {
        const val INCREMENTAL_FEED_MIN_BYTES: Int = 64 * 1024
        const val INCREMENTAL_FEED_MIN_SEGMENTS: Int = 1
        const val INCREMENTAL_REFEED_RUNWAY_SEC: Double = 2.5
        const val INCREMENTAL_REFEED_STALLED_BYTES: Int = 256 * 1024
        const val INCREMENTAL_REFEED_STALLED_MS: Long = 1_500L
    }

    private class ClearKeyEntry(
        val kidCanonical: String,
        val kidBytes: ByteArray,
        val keyBytes: ByteArray,
        var status: String
    )

    private class MediaKeySessionState(
        val sessionId: String,
        val sessionType: String,
        val jsObj: GenericObject,
        val closedPromise: JSPromise.Instance
    ) {
        val keysByKid: LinkedHashMap<String, ClearKeyEntry> = LinkedHashMap()
        var closed: Boolean = false
    }

    private class MediaKeysState(
        val jsObj: GenericObject
    ) {
        val sessions: MutableList<MediaKeySessionState> = ArrayList()
    }

    private val jsGlobal = context.jsGlobal
    private val mediaSourceByJs = LinkedHashMap<BaseObject, MediaSourceState>()
    private val mediaSourceByUrl = LinkedHashMap<String, MediaSourceState>()
    private val activeMediaSources = ArrayList<MediaSourceState>()
    private val mediaKeysByJs = LinkedHashMap<BaseObject, MediaKeysState>()
    private val mediaKeysByElement = LinkedHashMap<WebDomElement, BaseObject>()
    private var nextUrlId: Long = 1L
    private var nextSessionId: Long = 1L
    private var nextTempFileId: Long = 1L

    private lateinit var timeRangesCtor: AbstractFunction
    private lateinit var mediaSourceCtor: AbstractFunction
    private lateinit var sourceBufferCtor: AbstractFunction
    private lateinit var sourceBufferListCtor: AbstractFunction
    private lateinit var mediaKeySystemAccessCtor: AbstractFunction
    private lateinit var mediaKeysCtor: AbstractFunction
    private lateinit var mediaKeySessionCtor: AbstractFunction
    private lateinit var mediaKeyStatusMapCtor: AbstractFunction
    private lateinit var mediaEncryptedEventCtor: AbstractFunction
    private lateinit var mediaKeyMessageEventCtor: AbstractFunction

    fun install() {
        installTimeRanges()
        installMediaSourceApis()
        installUrlObjectWrapper()
        installEmeClearKeyApis()
    }

    fun isMediaSourceUrl(url: String): Boolean = mediaSourceByUrl.containsKey(url)

    fun attachMediaElement(
        url: String,
        el: WebDomElement,
        playerImpl: VideoPlayerAlienImpl?,
        onElementMediaLoaded: (resolvedSource: String, durationSeconds: Double) -> Unit
    ): Boolean {
        val ms = mediaSourceByUrl[url] ?: return false
        for (other in activeMediaSources) {
            if (other !== ms && other.attachedElement === el) {
                other.attachedElement = null
                other.playerImpl = null
                other.onElementMediaLoaded = null
                if (other.readyState != "closed") other.readyState = "closed"
                other.hasFedMediaToPlayer = false
            }
        }
        if (!ms.hasFedMediaToPlayer) {
            playerImpl?.stop()
        }
        ms.hasFedMediaToPlayer = false
        ms.fedTimelineOffsetSec = 0.0
        ms.playerReportsAbsoluteSliceTimecodes = false
        ms.attachedElement = el
        ms.playerImpl = playerImpl
        ms.onElementMediaLoaded = onElementMediaLoaded
        ms.readyState = "open"
        syncElementTracksFromMediaSource(ms)
        context.engine.emitDiagnostic(
            "warn",
            "[MediaDiag] attachMediaElement url=$url delegate=${playerImpl?.delegate?.let { it::class.simpleName }}"
        )
        context.scheduler.queueMicrotask {
            if (ms.readyState == "open") {
                context.events.dispatchSimpleEvent(ms.jsObj, "sourceopen", bubbles = false, cancelable = false)
            }
        }
        return true
    }

    fun detachMediaElement(el: WebDomElement) {
        for (ms in activeMediaSources) {
            if (ms.attachedElement === el) {
                ms.attachedElement = null
                ms.playerImpl = null
                ms.onElementMediaLoaded = null
                if (ms.readyState != "closed") {
                    ms.readyState = "closed"
                    context.scheduler.queueMicrotask {
                        context.events.dispatchSimpleEvent(ms.jsObj, "sourceclose", bubbles = false, cancelable = false)
                    }
                }
            }
        }
        trackListController.clearMseTracks(el)
    }

    fun getMediaSourceBufferedRanges(el: WebDomElement): List<Pair<Double, Double>> {
        val ms = activeMediaSources.firstOrNull { it.attachedElement === el } ?: return emptyList()
        return computeCombinedBufferedRanges(ms)
    }

    fun getMediaSourceDuration(el: WebDomElement): Double? {
        val ms = activeMediaSources.firstOrNull { it.attachedElement === el } ?: return null
        if (!ms.duration.isNaN() && ms.duration.isFinite() && ms.duration >= 0.0) {
            return ms.duration
        }
        val combined = computeCombinedBufferedRanges(ms)
        return combined.maxOfOrNull { it.second }?.takeIf { it > 0.0 }
    }

    fun createTimeRangesObject(rangesProvider: () -> List<Pair<Double, Double>>): GenericObject {
        val obj = GenericObject(timeRangesCtor, jsGlobal)
        obj.defineProperty("length", fn("get_length") { _, _ ->
            jsGlobal.wrap(rangesProvider().size.toDouble())
        }, jsGlobal.NOOP)
        obj.setHidden("start", fn("start") { _, p ->
            val idx = p.getOrNull(0)?.toInt() ?: -1
            val ranges = rangesProvider()
            if (idx !in ranges.indices) {
                throwDomException("IndexSizeError", "TimeRanges.start index $idx out of bounds (length=${ranges.size})")
            }
            jsGlobal.wrap(ranges[idx].first)
        })
        obj.setHidden("end", fn("end") { _, p ->
            val idx = p.getOrNull(0)?.toInt() ?: -1
            val ranges = rangesProvider()
            if (idx !in ranges.indices) {
                throwDomException("IndexSizeError", "TimeRanges.end index $idx out of bounds (length=${ranges.size})")
            }
            jsGlobal.wrap(ranges[idx].second)
        })
        return obj
    }

    fun getAttachedMediaKeys(el: WebDomElement): BaseObject = mediaKeysByElement[el] ?: Null

    fun setElementMediaKeys(el: WebDomElement, mediaKeysArg: BaseObject?): JSPromise.Instance {
        val prom = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        if (mediaKeysArg == null || mediaKeysArg === Null || mediaKeysArg === Undefined) {
            mediaKeysByElement.remove(el)
            prom.resolve(Undefined)
            return prom
        }
        if (!mediaKeysByJs.containsKey(mediaKeysArg)) {
            prom.reject(createTypeError("Failed to execute 'setMediaKeys': Argument is not a valid MediaKeys instance"))
            return prom
        }
        mediaKeysByElement[el] = mediaKeysArg
        prom.resolve(Undefined)
        return prom
    }

    private fun resolveEffectiveTimelineSeconds(ms: MediaSourceState, rawPlayerSec: Double): Double {
        val clampedRaw = rawPlayerSec.coerceAtLeast(0.0)
        val offset = ms.fedTimelineOffsetSec
        if (offset <= 0.0) return clampedRaw
        if (!ms.playerReportsAbsoluteSliceTimecodes && clampedRaw >= offset - 0.5) {
            ms.playerReportsAbsoluteSliceTimecodes = true
        }
        return if (ms.playerReportsAbsoluteSliceTimecodes) {
            clampedRaw
        } else {
            offset + clampedRaw
        }
    }

    fun hasAttachedMediaSource(el: WebDomElement): Boolean =
        activeMediaSources.any { it.attachedElement === el }

    fun getMediaSourceCurrentTimeSeconds(el: WebDomElement, fallbackPlayerSec: Double): Double {
        val ms = activeMediaSources.firstOrNull { it.attachedElement === el } ?: return fallbackPlayerSec
        if (!ms.hasFedMediaToPlayer) return 0.0
        return resolveEffectiveTimelineSeconds(ms, fallbackPlayerSec)
    }

    fun handlePlayerSeek(el: WebDomElement, targetSec: Double): Double {
        val clampedTarget = targetSec.coerceAtLeast(0.0)
        val ms = activeMediaSources.firstOrNull { it.attachedElement === el } ?: return clampedTarget
        if (ms.fedTimelineOffsetSec > 0.0 || (ms.pendingNextSliceStartSec != null && clampedTarget >= ms.pendingNextSliceStartSec!!)) {
            val nextBoundary = ms.pendingNextSliceStartSec
            if (clampedTarget >= ms.fedTimelineOffsetSec && (nextBoundary == null || clampedTarget < nextBoundary)) {
                return if (ms.playerReportsAbsoluteSliceTimecodes) {
                    clampedTarget
                } else {
                    (clampedTarget - ms.fedTimelineOffsetSec).coerceAtLeast(0.0)
                }
            }
            ms.fedTimelineOffsetSec = 0.0
            ms.playerReportsAbsoluteSliceTimecodes = false
            if (ms.hasFedMediaToPlayer) {
                feedAssembledMediaToPlayer(ms, seekOverrideSeconds = clampedTarget)
                return if (ms.playerReportsAbsoluteSliceTimecodes) {
                    clampedTarget
                } else {
                    (clampedTarget - ms.fedTimelineOffsetSec).coerceAtLeast(0.0)
                }
            }
        }
        return clampedTarget
    }

    fun handlePlayerPlaybackFinished(el: WebDomElement): Boolean {
        val ms = activeMediaSources.firstOrNull { it.attachedElement === el } ?: return false
        if (ms.readyState == "open") {
            ms.pendingPlaybackFinishedRefeed = true
            return true
        }
        return false
    }

    fun pumpPendingRefeeds() {
        for (ms in activeMediaSources.toList()) {
            if (!ms.hasFedMediaToPlayer || ms.readyState == "closed") continue
            val primarySb = selectFeedSourceBuffer(ms) ?: continue
            val totalLen = primarySb.rawChunks.sumOf { it.size }
            if (totalLen > primarySb.lastFedByteCount || (ms.pendingPlaybackFinishedRefeed && totalLen > 0)) {
                tryFeedPlayerFromBufferedMedia(ms, primarySb)
            }
        }
    }

    fun disposeAll() {
        for (ms in activeMediaSources.toList()) {
            ms.readyState = "closed"
            ms.attachedElement = null
            ms.playerImpl = null
            ms.onElementMediaLoaded = null
            ms.tempFilePath?.let { deleteTempFileQuietly(it) }
            ms.tempFilePath = null
        }
        activeMediaSources.clear()
        mediaSourceByJs.clear()
        mediaSourceByUrl.clear()
        mediaKeysByJs.clear()
        mediaKeysByElement.clear()
        trackListController.clearAll()
    }

    private fun installTimeRanges() {
        timeRangesCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun name(): String = "TimeRanges"
        }
        bindGlobalAndWindow("TimeRanges", timeRangesCtor)
    }

    private fun installMediaSourceApis() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        sourceBufferCtor = markerCtor("SourceBuffer", eventTargetProto)
        sourceBufferListCtor = markerCtor("SourceBufferList", eventTargetProto)

        mediaSourceCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                if (!context.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false)) {
                    throwDomException("NotSupportedError", "MediaSource is disabled by runtime capabilities")
                }
                return createMediaSourceObject(this)
            }
            override fun name(): String = "MediaSource"
        }

        mediaSourceCtor.setHidden("isTypeSupported", fn("isTypeSupported") { _, p ->
            val mime = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            jsGlobal.wrap(
                context.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false) &&
                    WebMediaCodecCapabilities.isMseTypeSupported(mime)
            )
        })

        bindGlobalAndWindow("SourceBuffer", sourceBufferCtor)
        bindGlobalAndWindow("SourceBufferList", sourceBufferListCtor)
        bindGlobalAndWindow("MediaSource", mediaSourceCtor)
    }

    private fun createMediaSourceObject(ctor: AbstractFunction): GenericObject {
        val inst = GenericObject(ctor, jsGlobal)
        val ms = MediaSourceState(inst)
        mediaSourceByJs[inst] = ms
        activeMediaSources.add(ms)

        ms.sourceBuffersJs = createSourceBufferListObject(ms.sourceBuffers)
        ms.activeSourceBuffersJs = createSourceBufferListObject(ms.activeSourceBuffers)

        context.events.attachEventTargetMethods(inst, inst)
        inst.setHidden("onsourceopen", Null)
        inst.setHidden("onsourceended", Null)
        inst.setHidden("onsourceclose", Null)

        inst.defineProperty("sourceBuffers", fn("get_sb") { _, _ -> ms.sourceBuffersJs }, jsGlobal.NOOP)
        inst.defineProperty("activeSourceBuffers", fn("get_asb") { _, _ -> ms.activeSourceBuffersJs }, jsGlobal.NOOP)
        inst.defineProperty("readyState", fn("get_rs") { _, _ -> jsGlobal.wrap(ms.readyState) }, jsGlobal.NOOP)
        inst.defineProperty(
            "duration",
            fn("get_dur") { _, _ -> jsGlobal.wrap(ms.duration) },
            fn("set_dur") { _, p ->
                if (ms.readyState != "open") {
                    throwDomException("InvalidStateError", "Cannot set MediaSource.duration when readyState is '${ms.readyState}'")
                }
                if (ms.sourceBuffers.any { it.updating }) {
                    throwDomException("InvalidStateError", "Cannot set MediaSource.duration while SourceBuffer is updating")
                }
                val d = p.getOrNull(0)?.toDouble() ?: Double.NaN
                if (d < 0.0) {
                    throw JSError.Thrown(createTypeError("MediaSource.duration cannot be negative"))
                }
                ms.duration = d
                Undefined
            }
        )

        inst.setHidden("addSourceBuffer", fn("addSourceBuffer") { _, p ->
            val mime = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            if (mime.isBlank()) {
                throw JSError.Thrown(createTypeError("MediaSource.addSourceBuffer requires a non-empty MIME type"))
            }
            if (!context.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false) ||
                !WebMediaCodecCapabilities.isMseTypeSupported(mime)
            ) {
                throwDomException("NotSupportedError", "The type provided ('$mime') is unsupported by MediaSource")
            }
            if (ms.readyState != "open") {
                throwDomException("InvalidStateError", "The MediaSource's readyState is not 'open' (was '${ms.readyState}')")
            }
            context.engine.emitDiagnostic("warn", "[MediaDiag] addSourceBuffer mime=$mime")
            val sb = createSourceBufferObject(ms, mime)
            ms.sourceBuffers.add(sb)
            ms.activeSourceBuffers.add(sb)
            context.events.dispatchSimpleEvent(ms.sourceBuffersJs, "addsourcebuffer", bubbles = false, cancelable = false)
            context.events.dispatchSimpleEvent(ms.activeSourceBuffersJs, "addsourcebuffer", bubbles = false, cancelable = false)
            syncElementTracksFromMediaSource(ms)
            sb.jsObj
        })

        inst.setHidden("removeSourceBuffer", fn("removeSourceBuffer") { _, p ->
            val sbJs = p.getOrNull(0)
            val sb = ms.sourceBuffers.firstOrNull { it.jsObj === sbJs }
                ?: throwDomException("NotFoundError", "SourceBuffer is not part of this MediaSource")
            sb.appendToken++
            sb.updating = false
            ms.sourceBuffers.remove(sb)
            ms.activeSourceBuffers.remove(sb)
            context.events.dispatchSimpleEvent(ms.sourceBuffersJs, "removesourcebuffer", bubbles = false, cancelable = false)
            context.events.dispatchSimpleEvent(ms.activeSourceBuffersJs, "removesourcebuffer", bubbles = false, cancelable = false)
            syncElementTracksFromMediaSource(ms)
            Undefined
        })

        inst.setHidden("endOfStream", fn("endOfStream") { _, p ->
            val errorArg = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
            if (ms.readyState != "open") {
                throwDomException("InvalidStateError", "MediaSource.readyState is '${ms.readyState}', expected 'open'")
            }
            if (ms.sourceBuffers.any { it.updating }) {
                throwDomException("InvalidStateError", "Cannot endOfStream while a SourceBuffer is updating")
            }
            if (errorArg != null && errorArg != "network" && errorArg != "decode") {
                throw JSError.Thrown(createTypeError("Invalid endOfStream error parameter: '$errorArg'"))
            }
            ms.readyState = "ended"
            if (errorArg != null) {
                ms.attachedElement?.let { el ->
                    context.events.dispatchSimpleEvent(el, "error", bubbles = false, cancelable = false)
                }
            } else {
                val combined = computeCombinedBufferedRanges(ms)
                val maxEnd = combined.maxOfOrNull { it.second } ?: 0.0
                if ((ms.duration.isNaN() || maxEnd > ms.duration) && maxEnd > 0.0) {
                    ms.duration = maxEnd
                }
                val primarySb = selectFeedSourceBuffer(ms)
                val totalLen = primarySb?.rawChunks?.sumOf { it.size } ?: 0
                val effectiveDuration = resolveEffectiveDuration(ms, primarySb)
                if (primarySb != null && totalLen > 0 &&
                    (!ms.hasFedMediaToPlayer ||
                        (primarySb.lastFedByteCount != totalLen &&
                            (!ms.hasFedMediaToPlayer || ms.lastFedDuration != effectiveDuration)))
                ) {
                    feedAssembledMediaToPlayer(ms, primarySb)
                }
            }
            context.events.dispatchSimpleEvent(ms.jsObj, "sourceended", bubbles = false, cancelable = false)
            Undefined
        })

        inst.setHidden("setLiveSeekableRange", fn("setLiveSeekableRange") { _, p ->
            if (ms.readyState != "open") {
                throwDomException("InvalidStateError", "MediaSource is not open")
            }
            val start = p.getOrNull(0)?.toDouble() ?: 0.0
            val end = p.getOrNull(1)?.toDouble() ?: 0.0
            if (start < 0.0 || start > end) {
                throw JSError.Thrown(createTypeError("Invalid live seekable range"))
            }
            Undefined
        })
        inst.setHidden("clearLiveSeekableRange", fn("clearLiveSeekableRange") { _, _ ->
            if (ms.readyState != "open") {
                throwDomException("InvalidStateError", "MediaSource is not open")
            }
            Undefined
        })

        return inst
    }

    private fun createSourceBufferListObject(items: List<SourceBufferState>): GenericObject {
        val listJs = object : GenericObject(sourceBufferListCtor, jsGlobal) {
            override fun get(key: String, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? {
                val idx = key.toIntOrNull()
                if (idx != null && idx >= 0 && idx < items.size) {
                    return items[idx].jsObj
                }
                return super.get(key, _this, or)
            }

            override fun get(index: Int, _this: BaseObject, or: Or<out BaseObject?>): BaseObject? =
                if (index in items.indices) items[index].jsObj else Undefined
        }
        context.events.attachEventTargetMethods(listJs, listJs)
        listJs.setHidden("onaddsourcebuffer", Null)
        listJs.setHidden("onremovesourcebuffer", Null)
        listJs.defineProperty("length", fn("get_length") { _, _ ->
            jsGlobal.wrap(items.size.toDouble())
        }, jsGlobal.NOOP)
        listJs.set(jsGlobal.Symbol.iteratorSymbol, fn("iterator") { _, _ ->
            createJsIterator(items.map { it.jsObj })
        })
        return listJs
    }

    private fun createSourceBufferObject(ms: MediaSourceState, mimeType: String): SourceBufferState {
        val sbJs = GenericObject(sourceBufferCtor, jsGlobal)
        val sb = SourceBufferState(ms, mimeType, sbJs)
        context.events.attachEventTargetMethods(sbJs, sbJs)

        sbJs.setHidden("onupdatestart", Null)
        sbJs.setHidden("onupdate", Null)
        sbJs.setHidden("onupdateend", Null)
        sbJs.setHidden("onerror", Null)
        sbJs.setHidden("onabort", Null)

        val bufferedObj = createTimeRangesObject { sb.bufferedRanges.toList() }
        sbJs.defineProperty("buffered", fn("get_buffered") { _, _ -> bufferedObj }, jsGlobal.NOOP)
        sbJs.defineProperty("updating", fn("get_updating") { _, _ -> jsGlobal.wrap(sb.updating) }, jsGlobal.NOOP)
        sbJs.defineProperty(
            "mode",
            fn("get_mode") { _, _ -> jsGlobal.wrap(sb.mode) },
            fn("set_mode") { _, p ->
                if (sb.updating) {
                    throwDomException("InvalidStateError", "Cannot set mode while SourceBuffer is updating")
                }
                val next = p.getOrNull(0)?.toString().orEmpty()
                if (next != "segments" && next != "sequence") {
                    throw JSError.Thrown(createTypeError("Invalid SourceBuffer mode '$next'"))
                }
                sb.mode = next
                Undefined
            }
        )
        sbJs.defineProperty(
            "timestampOffset",
            fn("get_tsOff") { _, _ -> jsGlobal.wrap(sb.timestampOffset) },
            fn("set_tsOff") { _, p ->
                if (sb.updating) {
                    throwDomException("InvalidStateError", "Cannot set timestampOffset while SourceBuffer is updating")
                }
                val next = p.getOrNull(0)?.toDouble() ?: 0.0
                if (next.isNaN() || !next.isFinite()) {
                    throw JSError.Thrown(createTypeError("timestampOffset must be finite"))
                }
                sb.timestampOffset = next
                Undefined
            }
        )
        sbJs.defineProperty(
            "appendWindowStart",
            fn("get_aws") { _, _ -> jsGlobal.wrap(sb.appendWindowStart) },
            fn("set_aws") { _, p ->
                if (sb.updating) throwDomException("InvalidStateError", "SourceBuffer is updating")
                val next = p.getOrNull(0)?.toDouble() ?: 0.0
                if (next < 0.0 || next >= sb.appendWindowEnd) throw JSError.Thrown(createTypeError("Invalid appendWindowStart"))
                sb.appendWindowStart = next
                Undefined
            }
        )
        sbJs.defineProperty(
            "appendWindowEnd",
            fn("get_awe") { _, _ -> jsGlobal.wrap(sb.appendWindowEnd) },
            fn("set_awe") { _, p ->
                if (sb.updating) throwDomException("InvalidStateError", "SourceBuffer is updating")
                val next = p.getOrNull(0)?.toDouble() ?: Double.POSITIVE_INFINITY
                if (next.isNaN() || next <= sb.appendWindowStart) throw JSError.Thrown(createTypeError("Invalid appendWindowEnd"))
                sb.appendWindowEnd = next
                Undefined
            }
        )

        sbJs.setHidden("appendBuffer", fn("appendBuffer") { _, p ->
            if (sb !in ms.sourceBuffers) {
                throwDomException("InvalidStateError", "SourceBuffer has been removed from MediaSource")
            }
            if (ms.readyState == "closed") {
                throwDomException("InvalidStateError", "MediaSource is closed")
            }
            if (sb.updating) {
                throwDomException("InvalidStateError", "SourceBuffer is already updating")
            }
            val bytes = extractByteArray(p.getOrNull(0))
                ?: throw JSError.Thrown(createTypeError("SourceBuffer.appendBuffer requires an ArrayBuffer or TypedArray"))

            if (ms.readyState == "ended") {
                ms.readyState = "open"
                context.scheduler.setTimeout(0.0) {
                    if (ms.readyState == "open") {
                        context.events.dispatchSimpleEvent(ms.jsObj, "sourceopen", bubbles = false, cancelable = false)
                    }
                }
            }

            sb.updating = true
            val token = ++sb.appendToken
            context.events.dispatchSimpleEvent(sbJs, "updatestart", bubbles = false, cancelable = false)

            context.scheduler.queueMicrotask {
                if (sb.appendToken != token || sb !in ms.sourceBuffers) return@queueMicrotask
                try {
                    if (bytes.isNotEmpty()) {
                        sb.rawChunks.add(bytes)
                        parseAndUpdateSourceBuffer(sb, bytes)
                    }
                    val shouldEmitInitialDiag = !sb.hasEmittedAppendDiag
                    val shouldEmitMediaDiag = !sb.hasEmittedMediaAppendDiag && hasPlayableMediaPayload(sb)
                    if (shouldEmitInitialDiag || shouldEmitMediaDiag) {
                        sb.hasEmittedAppendDiag = true
                        if (shouldEmitMediaDiag) sb.hasEmittedMediaAppendDiag = true
                        val rangesStr = sb.bufferedRanges.joinToString(",") { "${it.first}..${it.second}" }
                        val tracksCount = sb.ebmlTracks.size + sb.tracksById.size
                        context.engine.emitDiagnostic(
                            "warn",
                            "[MediaDiag] appendBuffer mime=${sb.mimeType} bytes=${bytes.size} tracks=$tracksCount ranges=[$rangesStr] hasMoov=${sb.hasMoov} hasMoof=${sb.hasMoof} hasMdat=${sb.hasMdat} ebmlClusters=${sb.ebmlClusters}"
                        )
                    }
                    syncElementTracksFromMediaSource(ms)
                    sb.updating = false
                    tryFeedPlayerFromBufferedMedia(ms, sb)
                    context.events.dispatchSimpleEvent(sbJs, "update", bubbles = false, cancelable = false)
                    context.events.dispatchSimpleEvent(sbJs, "updateend", bubbles = false, cancelable = false)
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    if (t is Error) throw t
                    sb.updating = false
                    context.events.dispatchSimpleEvent(sbJs, "error", bubbles = false, cancelable = false)
                    context.events.dispatchSimpleEvent(sbJs, "updateend", bubbles = false, cancelable = false)
                    context.engine.emitDiagnostic("warn", "SourceBuffer append error: ${t.message}")
                }
            }
            Undefined
        })

        sbJs.setHidden("remove", fn("remove") { _, p ->
            if (sb !in ms.sourceBuffers || ms.readyState == "closed") {
                throwDomException("InvalidStateError", "SourceBuffer is not attached to an open MediaSource")
            }
            if (sb.updating) {
                throwDomException("InvalidStateError", "SourceBuffer is already updating")
            }
            val start = p.getOrNull(0)?.toDouble() ?: Double.NaN
            val end = p.getOrNull(1)?.toDouble() ?: Double.NaN
            if (start.isNaN() || start < 0.0 || end.isNaN() || end <= start) {
                throw JSError.Thrown(createTypeError("Invalid remove range ($start, $end)"))
            }
            if (ms.readyState == "ended") {
                ms.readyState = "open"
                context.scheduler.setTimeout(0.0) {
                    if (ms.readyState == "open") {
                        context.events.dispatchSimpleEvent(ms.jsObj, "sourceopen", bubbles = false, cancelable = false)
                    }
                }
            }
            sb.updating = true
            val token = ++sb.appendToken
            context.events.dispatchSimpleEvent(sbJs, "updatestart", bubbles = false, cancelable = false)
            context.scheduler.queueMicrotask {
                if (sb.appendToken != token || sb !in ms.sourceBuffers) return@queueMicrotask
                subtractRange(sb.bufferedRanges, start, end)
                sb.updating = false
                context.events.dispatchSimpleEvent(sbJs, "update", bubbles = false, cancelable = false)
                context.events.dispatchSimpleEvent(sbJs, "updateend", bubbles = false, cancelable = false)
            }
            Undefined
        })

        sbJs.setHidden("abort", fn("abort") { _, _ ->
            if (sb !in ms.sourceBuffers || ms.readyState != "open") {
                throwDomException("InvalidStateError", "MediaSource is not open")
            }
            sb.unparsedBuffer = ByteArray(0)
            sb.pendingMoofForSegment = false
            sb.pendingMdatForSegment = false
            if (sb.updating) {
                sb.appendToken++
                sb.updating = false
                context.events.dispatchSimpleEvent(sbJs, "abort", bubbles = false, cancelable = false)
                context.events.dispatchSimpleEvent(sbJs, "updateend", bubbles = false, cancelable = false)
            }
            Undefined
        })

        return sb
    }

    private fun parseAndUpdateSourceBuffer(sb: SourceBufferState, incoming: ByteArray) {
        val combined = if (sb.unparsedBuffer.isEmpty()) {
            incoming
        } else {
            ByteArray(sb.unparsedBuffer.size + incoming.size).also { dst ->
                sb.unparsedBuffer.copyInto(dst, 0)
                incoming.copyInto(dst, sb.unparsedBuffer.size)
            }
        }

        val lowerMime = sb.mimeType.lowercase()
        val isWebM = lowerMime.contains("webm") || lowerMime.contains("matroska") || isEbmlHeaderOrCluster(combined)
        val newRanges = ArrayList<Pair<Double, Double>>()

        if (isWebM) {
            val consumed = parseWebmChunks(sb, combined, newRanges)
            sb.unparsedBuffer = if (consumed < combined.size) {
                combined.copyOfRange(consumed, combined.size)
            } else {
                ByteArray(0)
            }
        } else {
            val consumed = parseIsoBmffBoxes(sb, combined, newRanges)
            sb.unparsedBuffer = if (consumed < combined.size) {
                combined.copyOfRange(consumed, combined.size)
            } else {
                ByteArray(0)
            }
        }

        for ((rawStart, rawEnd) in newRanges) {
            val s = maxOf(rawStart + sb.timestampOffset, sb.appendWindowStart)
            val e = minOf(rawEnd + sb.timestampOffset, sb.appendWindowEnd)
            if (e > s) {
                mergeRange(sb.bufferedRanges, s, e)
            }
        }

        val ms = sb.mediaSource
        val maxEnd = computeCombinedBufferedRanges(ms).maxOfOrNull { it.second } ?: 0.0
        if ((ms.duration.isNaN() || maxEnd > ms.duration) && maxEnd > 0.0) {
            ms.duration = maxEnd
        }

        if (sb.psshPayloads.isNotEmpty() && !sb.encryptedNotified) {
            sb.encryptedNotified = true
            ms.attachedElement?.let { el ->
                val psshBytes = sb.psshPayloads.first()
                context.scheduler.queueMicrotask {
                    val evt = mediaEncryptedEventCtor.construct(
                        jsGlobal.wrap("encrypted"),
                        GenericObject(jsGlobal).apply {
                            set("initDataType", jsGlobal.wrap("cenc"))
                            set("initData", createArrayBufferFromBytes(psshBytes))
                        }
                    ) as GenericObject
                    context.events.dispatchEventObject(el, evt)
                }
            }
        }
    }

    private fun parseIsoBmffBoxes(
        sb: SourceBufferState,
        bytes: ByteArray,
        outRanges: MutableList<Pair<Double, Double>>
    ): Int {
        var offset = 0
        while (offset + 8 <= bytes.size) {
            val size32 = readUInt32Be(bytes, offset)
            val type = readFourCc(bytes, offset + 4)
            val headerSize: Int
            val totalSize: Long
            if (size32 == 1L) {
                if (offset + 16 > bytes.size) break
                headerSize = 16
                totalSize = readInt64Be(bytes, offset + 8)
            } else if (size32 == 0L) {
                headerSize = 8
                totalSize = (bytes.size - offset).toLong()
            } else {
                headerSize = 8
                totalSize = size32
            }
            if (totalSize < headerSize.toLong()) {
                offset = bytes.size
                break
            }
            val boxEndLong = offset.toLong() + totalSize
            if (boxEndLong > bytes.size.toLong()) {
                break
            }
            val boxEnd = boxEndLong.toInt()
            val payloadStart = offset + headerSize
            when (type) {
                "moov" -> parseMoovBox(sb, bytes, payloadStart, boxEnd)
                "sidx" -> parseSidxBox(bytes, payloadStart, boxEnd)?.let { outRanges.add(it) }
                "moof" -> {
                    sb.hasMoof = true
                    if (sb.pendingMdatForSegment) {
                        sb.pendingMdatForSegment = false
                        sb.mediaSegmentsSinceLastFeed++
                    } else {
                        sb.pendingMoofForSegment = true
                    }
                    parseMoofBox(sb, bytes, payloadStart, boxEnd, outRanges)
                }
                "mdat" -> {
                    sb.hasMdat = true
                    if (sb.pendingMoofForSegment) {
                        sb.pendingMoofForSegment = false
                        sb.mediaSegmentsSinceLastFeed++
                    } else if (sb.hasMoof) {
                        sb.pendingMdatForSegment = true
                    } else if (sb.hasMoov && sb.movieDurationSec > 0.0) {
                        outRanges.add(0.0 to sb.movieDurationSec)
                    }
                }
                "pssh" -> {
                    sb.psshPayloads.add(bytes.copyOfRange(offset, boxEnd))
                }
            }
            offset = boxEnd
        }
        return offset
    }

    private fun parseMoovBox(sb: SourceBufferState, bytes: ByteArray, start: Int, end: Int) {
        sb.hasMoov = true
        var offset = start
        while (offset + 8 <= end) {
            val span = readNestedBox(bytes, offset, end) ?: break
            when (span.type) {
                "mvhd" -> parseMvhdBox(bytes, span.payloadStart, span.boxEnd)?.let { (ts, dur) ->
                    sb.movieTimescale = ts
                    if (dur > 0.0) sb.movieDurationSec = dur
                }
                "mvex" -> parseMvexBox(sb, bytes, span.payloadStart, span.boxEnd)
                "trak" -> parseTrakBox(sb, bytes, span.payloadStart, span.boxEnd)
                "pssh" -> sb.psshPayloads.add(bytes.copyOfRange(offset, span.boxEnd))
            }
            if (span.boxEnd <= offset) break
            offset = span.boxEnd
        }
    }

    private fun parseMvhdBox(bytes: ByteArray, start: Int, end: Int): Pair<Long, Double>? {
        if (start + 4 > end) return null
        val version = bytes[start].toInt() and 0xFF
        val ts: Long
        val dur: Long
        if (version == 0) {
            if (start + 20 > end) return null
            ts = readUInt32Be(bytes, start + 12).coerceAtLeast(1L)
            dur = readUInt32Be(bytes, start + 16)
        } else {
            if (start + 32 > end) return null
            ts = readUInt32Be(bytes, start + 20).coerceAtLeast(1L)
            dur = readInt64Be(bytes, start + 24)
        }
        val durSec = if (dur > 0L) dur.toDouble() / ts.toDouble() else 0.0
        return ts to durSec
    }

    private fun parseMvexBox(sb: SourceBufferState, bytes: ByteArray, start: Int, end: Int) {
        var offset = start
        while (offset + 8 <= end) {
            val span = readNestedBox(bytes, offset, end) ?: break
            when (span.type) {
                "mehd" -> if (span.payloadStart + 4 <= span.boxEnd) {
                    val v = bytes[span.payloadStart].toInt() and 0xFF
                    val fragDur = if (v == 1 && span.payloadStart + 12 <= span.boxEnd) {
                        readInt64Be(bytes, span.payloadStart + 4)
                    } else if (v == 0 && span.payloadStart + 8 <= span.boxEnd) {
                        readUInt32Be(bytes, span.payloadStart + 4)
                    } else 0L
                    if (fragDur > 0L && sb.movieTimescale > 0L) {
                        sb.movieDurationSec = fragDur.toDouble() / sb.movieTimescale.toDouble()
                    }
                }
                "trex" -> if (span.payloadStart + 24 <= span.boxEnd) {
                    val trackId = readUInt32Be(bytes, span.payloadStart + 4).toInt()
                    val defSampleDur = readUInt32Be(bytes, span.payloadStart + 12)
                    val existing = sb.tracksById[trackId]
                    if (existing != null) {
                        existing.defaultSampleDuration = defSampleDur
                    } else {
                        sb.tracksById[trackId] = MseTrackInfo(
                            id = "track-$trackId",
                            isAudio = false,
                            timescale = sb.movieTimescale,
                            language = "und",
                            label = "Track $trackId",
                            defaultSampleDuration = defSampleDur
                        )
                    }
                }
            }
            if (span.boxEnd <= offset) break
            offset = span.boxEnd
        }
    }

    private fun parseTrakBox(sb: SourceBufferState, bytes: ByteArray, start: Int, end: Int) {
        var trackId = sb.tracksById.size + 1
        var timescale = sb.movieTimescale.coerceAtLeast(1L)
        var language = "und"
        var handlerType = ""
        var handlerName = ""
        var offset = start
        while (offset + 8 <= end) {
            val span = readNestedBox(bytes, offset, end) ?: break
            when (span.type) {
                "tkhd" -> if (span.payloadStart + 4 <= span.boxEnd) {
                    val v = bytes[span.payloadStart].toInt() and 0xFF
                    val idOff = if (v == 0) span.payloadStart + 12 else span.payloadStart + 20
                    if (idOff + 4 <= span.boxEnd) {
                        trackId = readUInt32Be(bytes, idOff).toInt()
                    }
                }
                "mdia" -> {
                    var mOff = span.payloadStart
                    while (mOff + 8 <= span.boxEnd) {
                        val mSpan = readNestedBox(bytes, mOff, span.boxEnd) ?: break
                        when (mSpan.type) {
                            "mdhd" -> if (mSpan.payloadStart + 4 <= mSpan.boxEnd) {
                                val v = bytes[mSpan.payloadStart].toInt() and 0xFF
                                val tsOff = if (v == 0) mSpan.payloadStart + 12 else mSpan.payloadStart + 20
                                val langOff = if (v == 0) mSpan.payloadStart + 20 else mSpan.payloadStart + 32
                                if (tsOff + 4 <= mSpan.boxEnd) {
                                    timescale = readUInt32Be(bytes, tsOff).coerceAtLeast(1L)
                                }
                                if (langOff + 2 <= mSpan.boxEnd) {
                                    val rawLang = readUInt16Be(bytes, langOff)
                                    val c1 = ((rawLang ushr 10) and 0x1F) + 0x60
                                    val c2 = ((rawLang ushr 5) and 0x1F) + 0x60
                                    val c3 = (rawLang and 0x1F) + 0x60
                                    if (c1 in 97..122 && c2 in 97..122 && c3 in 97..122) {
                                        language = charArrayOf(c1.toChar(), c2.toChar(), c3.toChar()).concatToString()
                                    }
                                }
                            }
                            "hdlr" -> if (mSpan.payloadStart + 12 <= mSpan.boxEnd) {
                                handlerType = readFourCc(bytes, mSpan.payloadStart + 8)
                                val nameStart = mSpan.payloadStart + 24
                                if (nameStart < mSpan.boxEnd) {
                                    var nameEnd = nameStart
                                    while (nameEnd < mSpan.boxEnd && bytes[nameEnd] != 0.toByte()) nameEnd++
                                    handlerName = bytes.decodeToString(nameStart, nameEnd).trim()
                                }
                            }
                        }
                        if (mSpan.boxEnd <= mOff) break
                        mOff = mSpan.boxEnd
                    }
                }
            }
            if (span.boxEnd <= offset) break
            offset = span.boxEnd
        }

        if (handlerType == "vide" || handlerType == "soun") {
            val isAudio = handlerType == "soun"
            val prev = sb.tracksById[trackId]
            val idStr = if (isAudio) "audio-$trackId" else "video-$trackId"
            val defaultLabel = if (isAudio) "Audio $trackId" else "Video $trackId"
            sb.tracksById[trackId] = MseTrackInfo(
                id = idStr,
                isAudio = isAudio,
                timescale = timescale,
                language = language,
                label = handlerName.ifBlank { defaultLabel },
                defaultSampleDuration = prev?.defaultSampleDuration ?: 0L,
                runningDecodeTime = prev?.runningDecodeTime ?: 0L
            )
        }
    }

    private fun parseSidxBox(bytes: ByteArray, start: Int, end: Int): Pair<Double, Double>? {
        if (start + 12 > end) return null
        val version = bytes[start].toInt() and 0xFF
        val timescale = readUInt32Be(bytes, start + 8).coerceAtLeast(1L)
        var pos = start + 12
        val ept: Long
        if (version == 0) {
            if (pos + 8 > end) return null
            ept = readUInt32Be(bytes, pos)
            pos += 8
        } else {
            if (pos + 16 > end) return null
            ept = readInt64Be(bytes, pos)
            pos += 16
        }
        if (pos + 4 > end) return null
        val refCount = readUInt16Be(bytes, pos + 2)
        pos += 4
        var totalDur = 0L
        for (i in 0 until refCount) {
            if (pos + 12 > end) break
            totalDur += readUInt32Be(bytes, pos + 4)
            pos += 12
        }
        if (totalDur <= 0L) return null
        val startSec = ept.toDouble() / timescale.toDouble()
        val endSec = (ept + totalDur).toDouble() / timescale.toDouble()
        return startSec to endSec
    }

    private fun parseMoofBox(
        sb: SourceBufferState,
        bytes: ByteArray,
        start: Int,
        end: Int,
        outRanges: MutableList<Pair<Double, Double>>
    ) {
        var offset = start
        while (offset + 8 <= end) {
            val span = readNestedBox(bytes, offset, end) ?: break
            if (span.type == "traf") {
                parseTrafBox(sb, bytes, span.payloadStart, span.boxEnd)?.let { outRanges.add(it) }
            }
            if (span.boxEnd <= offset) break
            offset = span.boxEnd
        }
    }

    private fun parseTrafBox(
        sb: SourceBufferState,
        bytes: ByteArray,
        start: Int,
        end: Int
    ): Pair<Double, Double>? {
        var trackId = sb.tracksById.keys.firstOrNull() ?: 1
        var tfhdDefDuration: Long? = null
        var tfdtBaseTime: Long? = null
        val trunSpans = ArrayList<Pair<Int, Int>>()

        var offset = start
        while (offset + 8 <= end) {
            val span = readNestedBox(bytes, offset, end) ?: break
            when (span.type) {
                "tfhd" -> if (span.payloadStart + 8 <= span.boxEnd) {
                    val flags = readUInt24Be(bytes, span.payloadStart + 1)
                    trackId = readUInt32Be(bytes, span.payloadStart + 4).toInt()
                    var p = span.payloadStart + 8
                    if ((flags and 0x01) != 0) p += 8
                    if ((flags and 0x02) != 0) p += 4
                    if ((flags and 0x08) != 0 && p + 4 <= span.boxEnd) {
                        tfhdDefDuration = readUInt32Be(bytes, p)
                    }
                }
                "tfdt" -> if (span.payloadStart + 8 <= span.boxEnd) {
                    val version = bytes[span.payloadStart].toInt() and 0xFF
                    tfdtBaseTime = if (version == 1 && span.payloadStart + 12 <= span.boxEnd) {
                        readInt64Be(bytes, span.payloadStart + 4)
                    } else {
                        readUInt32Be(bytes, span.payloadStart + 4)
                    }
                }
                "trun" -> trunSpans.add(span.payloadStart to span.boxEnd)
            }
            if (span.boxEnd <= offset) break
            offset = span.boxEnd
        }

        val track = sb.tracksById[trackId]
        val timescale = track?.timescale ?: sb.movieTimescale.coerceAtLeast(1L)
        val fallbackSampleDur = tfhdDefDuration ?: track?.defaultSampleDuration ?: 0L

        var totalTicks = 0L
        for ((tStart, tEnd) in trunSpans) {
            if (tStart + 8 > tEnd) continue
            val flags = readUInt24Be(bytes, tStart + 1)
            val sampleCount = readUInt32Be(bytes, tStart + 4).toInt().coerceAtLeast(0)
            var p = tStart + 8
            if ((flags and 0x01) != 0) p += 4
            if ((flags and 0x04) != 0) p += 4
            val hasDur = (flags and 0x100) != 0
            val hasSize = (flags and 0x200) != 0
            val hasFlags = (flags and 0x400) != 0
            val hasCto = (flags and 0x800) != 0

            if (!hasDur) {
                totalTicks += sampleCount.toLong() * fallbackSampleDur
            } else {
                for (i in 0 until sampleCount) {
                    if (p + 4 > tEnd) break
                    totalTicks += readUInt32Be(bytes, p)
                    p += 4
                    if (hasSize) p += 4
                    if (hasFlags) p += 4
                    if (hasCto) p += 4
                }
            }
        }

        val startTicks = tfdtBaseTime ?: track?.runningDecodeTime ?: 0L
        if (track != null) {
            track.runningDecodeTime = startTicks + totalTicks
        }
        if (totalTicks <= 0L) return null
        val startSec = startTicks.toDouble() / timescale.toDouble()
        val endSec = (startTicks + totalTicks).toDouble() / timescale.toDouble()
        return startSec to endSec
    }

    private fun isEbmlHeaderOrCluster(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        return (b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3) ||
            (b0 == 0x1F && b1 == 0x43 && b2 == 0xB6 && b3 == 0x75)
    }

    private fun findNextWebmTopLevelElement(bytes: ByteArray, start: Int, limit: Int): Int {
        var i = start
        while (i + 4 < limit) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = bytes[i + 1].toInt() and 0xFF
            val b2 = bytes[i + 2].toInt() and 0xFF
            val b3 = bytes[i + 3].toInt() and 0xFF
            val isCluster = b0 == 0x1F && b1 == 0x43 && b2 == 0xB6 && b3 == 0x75
            val isCues = b0 == 0x1C && b1 == 0x53 && b2 == 0xBB && b3 == 0x6B
            val isSegment = b0 == 0x18 && b1 == 0x53 && b2 == 0x80 && b3 == 0x67
            val isEbml = b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3
            val isTags = b0 == 0x12 && b1 == 0x54 && b2 == 0xC3 && b3 == 0x67
            val isChapters = b0 == 0x10 && b1 == 0x43 && b2 == 0xA7 && b3 == 0x70
            if ((isCluster || isCues || isSegment || isEbml || isTags || isChapters) &&
                (bytes[i + 4].toInt() and 0xFF) != 0
            ) {
                return i
            }
            i++
        }
        return limit
    }

    private fun parseWebmChunks(
        sb: SourceBufferState,
        bytes: ByteArray,
        outRanges: MutableList<Pair<Double, Double>>
    ): Int {
        var pos = 0
        while (pos < bytes.size) {
            val elem = readEbmlElement(bytes, pos, bytes.size) ?: break
            if (elem.id == 0x18538067L) { // Segment (stream children even when Segment size spans future chunks)
                val segEndLong = if (elem.isUnknownSize) {
                    bytes.size.toLong()
                } else {
                    elem.payloadStart.toLong() + elem.size
                }
                val segLimit = minOf(bytes.size.toLong(), segEndLong).toInt()
                val consumedInside = parseWebmSegmentChildren(sb, bytes, elem.payloadStart, segLimit, outRanges)
                if (!elem.isUnknownSize && segEndLong <= bytes.size.toLong() && consumedInside >= segLimit) {
                    pos = segLimit
                    continue
                }
                return consumedInside
            }
            val elemEnd: Int = if (elem.isUnknownSize) {
                if (elem.id == 0x1F43B675L) {
                    findNextWebmTopLevelElement(bytes, elem.payloadStart, bytes.size)
                } else {
                    break
                }
            } else {
                val endLong = elem.payloadStart.toLong() + elem.size
                if (endLong > bytes.size.toLong()) break
                endLong.toInt()
            }
            when (elem.id) {
                0x1A45DFA3L -> Unit // EBML header
                0x1549A966L -> parseWebmInfo(sb, bytes, elem.payloadStart, elemEnd)
                0x1654AE6BL -> parseWebmTracks(sb, bytes, elem.payloadStart, elemEnd)
                0x1F43B675L -> {
                    sb.ebmlClusters++
                    sb.mediaSegmentsSinceLastFeed++
                    parseWebmCluster(sb, bytes, elem.payloadStart, elemEnd)?.let { outRanges.add(it) }
                }
            }
            if (elemEnd <= pos) break
            pos = elemEnd
        }
        return pos
    }

    private fun parseWebmSegmentChildren(
        sb: SourceBufferState,
        bytes: ByteArray,
        start: Int,
        end: Int,
        outRanges: MutableList<Pair<Double, Double>>
    ): Int {
        var pos = start
        while (pos < end) {
            val elem = readEbmlElement(bytes, pos, end) ?: break
            val elemEnd: Int = if (elem.isUnknownSize) {
                if (elem.id == 0x1F43B675L) {
                    findNextWebmTopLevelElement(bytes, elem.payloadStart, end)
                } else {
                    break
                }
            } else {
                val elemEndLong = elem.payloadStart.toLong() + elem.size
                if (elemEndLong > end.toLong()) break
                elemEndLong.toInt()
            }
            when (elem.id) {
                0x1549A966L -> parseWebmInfo(sb, bytes, elem.payloadStart, elemEnd)
                0x1654AE6BL -> parseWebmTracks(sb, bytes, elem.payloadStart, elemEnd)
                0x1F43B675L -> {
                    sb.ebmlClusters++
                    sb.mediaSegmentsSinceLastFeed++
                    parseWebmCluster(sb, bytes, elem.payloadStart, elemEnd)?.let { outRanges.add(it) }
                }
            }
            if (elemEnd <= pos) break
            pos = elemEnd
        }
        return pos
    }

    private fun parseWebmInfo(sb: SourceBufferState, bytes: ByteArray, start: Int, end: Int) {
        var pos = start
        while (pos < end) {
            val elem = readEbmlElement(bytes, pos, end) ?: break
            if (elem.isUnknownSize) break
            val elemEnd = (elem.payloadStart.toLong() + elem.size).coerceAtMost(end.toLong()).toInt()
            when (elem.id) {
                0x2AD7B1L -> {
                    val v = readEbmlUInt(bytes, elem.payloadStart, elemEnd)
                    if (v > 0L) sb.emebTimecodeScaleNs = v
                }
                0x4489L -> {
                    val len = elemEnd - elem.payloadStart
                    val durUnits = when (len) {
                        4 -> Float.fromBits(readUInt32Be(bytes, elem.payloadStart).toInt()).toDouble()
                        8 -> Double.fromBits(readInt64Be(bytes, elem.payloadStart))
                        else -> 0.0
                    }
                    if (durUnits > 0.0) {
                        sb.emebDurationSec = durUnits * sb.emebTimecodeScaleNs.toDouble() / 1_000_000_000.0
                    }
                }
            }
            if (elemEnd <= pos) break
            pos = elemEnd
        }
    }

    private fun parseWebmTracks(sb: SourceBufferState, bytes: ByteArray, start: Int, end: Int) {
        var pos = start
        while (pos < end) {
            val elem = readEbmlElement(bytes, pos, end) ?: break
            if (elem.isUnknownSize) break
            val elemEnd = (elem.payloadStart.toLong() + elem.size).coerceAtMost(end.toLong()).toInt()
            if (elem.id == 0xAEL) { // TrackEntry
                var trackNum = sb.ebmlTracks.size + 1
                var trackType = 0L
                var lang = "und"
                var codecId = ""
                var tPos = elem.payloadStart
                while (tPos < elemEnd) {
                    val child = readEbmlElement(bytes, tPos, elemEnd) ?: break
                    if (child.isUnknownSize) break
                    val cEnd = (child.payloadStart.toLong() + child.size).coerceAtMost(elemEnd.toLong()).toInt()
                    when (child.id) {
                        0xD7L -> trackNum = readEbmlUInt(bytes, child.payloadStart, cEnd).toInt()
                        0x83L -> trackType = readEbmlUInt(bytes, child.payloadStart, cEnd)
                        0x86L -> codecId = bytes.decodeToString(child.payloadStart, cEnd).trim()
                        0x22B59CL -> lang = bytes.decodeToString(child.payloadStart, cEnd).trim().ifEmpty { "und" }
                    }
                    if (cEnd <= tPos) break
                    tPos = cEnd
                }
                if (trackType == 1L || trackType == 2L) {
                    val isAudio = trackType == 2L
                    val idStr = if (isAudio) "audio-$trackNum" else "video-$trackNum"
                    if (sb.ebmlTracks.none { it.id == idStr }) {
                        sb.ebmlTracks.add(
                            MseTrackInfo(
                                id = idStr,
                                isAudio = isAudio,
                                timescale = 1000L,
                                language = lang,
                                label = codecId.ifBlank { if (isAudio) "Audio $trackNum" else "Video $trackNum" }
                            )
                        )
                    }
                }
            }
            if (elemEnd <= pos) break
            pos = elemEnd
        }
    }

    private fun parseWebmCluster(sb: SourceBufferState, bytes: ByteArray, start: Int, end: Int): Pair<Double, Double>? {
        var clusterTimeUnits = 0L
        var hasTimestamp = false
        var minBlockRel = Long.MAX_VALUE
        var maxBlockRel = Long.MIN_VALUE
        var blockCount = 0

        var pos = start
        while (pos < end) {
            val elem = readEbmlElement(bytes, pos, end) ?: break
            if (elem.isUnknownSize) break
            val elemEnd = (elem.payloadStart.toLong() + elem.size).coerceAtMost(end.toLong()).toInt()
            when (elem.id) {
                0xE7L -> {
                    clusterTimeUnits = readEbmlUInt(bytes, elem.payloadStart, elemEnd)
                    hasTimestamp = true
                }
                0xA3L, 0xA0L -> {
                    val blockPayloadStart = if (elem.id == 0xA0L) {
                        var bStart = -1
                        var gPos = elem.payloadStart
                        while (gPos < elemEnd) {
                            val child = readEbmlElement(bytes, gPos, elemEnd) ?: break
                            val cEnd = (child.payloadStart.toLong() + child.size).coerceAtMost(elemEnd.toLong()).toInt()
                            if (child.id == 0xA1L) {
                                bStart = child.payloadStart
                                break
                            }
                            if (cEnd <= gPos) break
                            gPos = cEnd
                        }
                        bStart
                    } else {
                        elem.payloadStart
                    }
                    if (blockPayloadStart >= 0 && blockPayloadStart < elemEnd) {
                        val trackVintLen = ebmlVintLength(bytes[blockPayloadStart].toInt() and 0xFF)
                        val relOff = blockPayloadStart + trackVintLen
                        if (relOff + 2 <= elemEnd) {
                            val rel = ((bytes[relOff].toInt() shl 8) or (bytes[relOff + 1].toInt() and 0xFF)).toLong()
                            if (rel < minBlockRel) minBlockRel = rel
                            if (rel > maxBlockRel) maxBlockRel = rel
                            blockCount++
                        }
                    }
                }
            }
            if (elemEnd <= pos) break
            pos = elemEnd
        }

        if (!hasTimestamp && blockCount == 0) return null
        val scaleSec = sb.emebTimecodeScaleNs.toDouble() / 1_000_000_000.0
        val baseRel = if (blockCount > 0) minBlockRel else 0L
        val startSec = (clusterTimeUnits + baseRel).toDouble() * scaleSec
        val spanUnits = if (blockCount > 1 && maxBlockRel > minBlockRel) {
            val step = (maxBlockRel - minBlockRel) / (blockCount - 1).coerceAtLeast(1)
            (maxBlockRel - minBlockRel) + step.coerceAtLeast(1L)
        } else {
            0L
        }
        val endSec = if (spanUnits > 0L) {
            startSec + spanUnits.toDouble() * scaleSec
        } else if (sb.emebDurationSec > startSec) {
            sb.emebDurationSec
        } else {
            startSec + 0.04
        }
        return startSec to endSec
    }

    private fun syncElementTracksFromMediaSource(ms: MediaSourceState) {
        val el = ms.attachedElement ?: return
        val audioDescs = ArrayList<WebMediaTrackListController.TrackDescriptor>()
        val videoDescs = ArrayList<WebMediaTrackListController.TrackDescriptor>()

        for ((sbIdx, sb) in ms.activeSourceBuffers.withIndex()) {
            val parsedAudio = sb.tracksById.values.filter { it.isAudio } + sb.ebmlTracks.filter { it.isAudio }
            val parsedVideo = sb.tracksById.values.filter { !it.isAudio } + sb.ebmlTracks.filter { !it.isAudio }

            if (parsedAudio.isNotEmpty() || parsedVideo.isNotEmpty()) {
                for (t in parsedAudio) {
                    audioDescs.add(
                        WebMediaTrackListController.TrackDescriptor(
                            id = "${sbIdx}-${t.id}",
                            kind = if (audioDescs.isEmpty()) "main" else "alternative",
                            label = t.label,
                            language = t.language,
                            isAudio = true,
                            defaultActive = audioDescs.isEmpty(),
                            sourceBufferJs = sb.jsObj
                        )
                    )
                }
                for (t in parsedVideo) {
                    videoDescs.add(
                        WebMediaTrackListController.TrackDescriptor(
                            id = "${sbIdx}-${t.id}",
                            kind = if (videoDescs.isEmpty()) "main" else "alternative",
                            label = t.label,
                            language = t.language,
                            isAudio = false,
                            defaultActive = videoDescs.isEmpty(),
                            sourceBufferJs = sb.jsObj
                        )
                    )
                }
            } else {
                if (WebMediaCodecCapabilities.hasVideoCodec(sb.mimeType)) {
                    videoDescs.add(
                        WebMediaTrackListController.TrackDescriptor(
                            id = "mse-video-$sbIdx",
                            kind = if (videoDescs.isEmpty()) "main" else "alternative",
                            label = "MSE Video ${sbIdx + 1}",
                            language = "und",
                            isAudio = false,
                            defaultActive = videoDescs.isEmpty(),
                            sourceBufferJs = sb.jsObj
                        )
                    )
                }
                if (WebMediaCodecCapabilities.hasAudioCodec(sb.mimeType)) {
                    audioDescs.add(
                        WebMediaTrackListController.TrackDescriptor(
                            id = "mse-audio-$sbIdx",
                            kind = if (audioDescs.isEmpty()) "main" else "alternative",
                            label = "MSE Audio ${sbIdx + 1}",
                            language = "und",
                            isAudio = true,
                            defaultActive = audioDescs.isEmpty(),
                            sourceBufferJs = sb.jsObj
                        )
                    )
                }
            }
        }

        trackListController.setMseTracks(el, audioDescs, videoDescs)
    }

    private fun isVideoSourceBuffer(sb: SourceBufferState): Boolean =
        WebMediaCodecCapabilities.hasVideoCodec(sb.mimeType) ||
            sb.tracksById.values.any { !it.isAudio } ||
            sb.ebmlTracks.any { !it.isAudio }

    private fun hasInitSegment(sb: SourceBufferState): Boolean =
        sb.hasMoov || sb.ebmlTracks.isNotEmpty()

    private fun hasPlayableMediaPayload(sb: SourceBufferState): Boolean =
        (sb.hasMoof && sb.hasMdat) || sb.ebmlClusters > 0

    private fun selectFeedSourceBuffer(ms: MediaSourceState): SourceBufferState? {
        val buffers = ms.activeSourceBuffers.ifEmpty { ms.sourceBuffers }
        return buffers.firstOrNull { isVideoSourceBuffer(it) && hasInitSegment(it) && hasPlayableMediaPayload(it) }
            ?: buffers.firstOrNull { isVideoSourceBuffer(it) && it.rawChunks.isNotEmpty() }
            ?: buffers.firstOrNull { hasInitSegment(it) && hasPlayableMediaPayload(it) }
            ?: buffers.firstOrNull { it.rawChunks.isNotEmpty() }
    }

    private fun resolveEffectiveDuration(ms: MediaSourceState, primarySb: SourceBufferState?): Double {
        val combined = computeCombinedBufferedRanges(ms)
        return ms.duration.takeIf { !it.isNaN() && it.isFinite() && it > 0.0 }
            ?: combined.maxOfOrNull { it.second }?.takeIf { it > 0.0 }
            ?: primarySb?.bufferedRanges?.maxOfOrNull { it.second }?.takeIf { it > 0.0 }
            ?: primarySb?.movieDurationSec?.takeIf { it > 0.0 }
            ?: primarySb?.emebDurationSec?.takeIf { it > 0.0 }
            ?: 1.0
    }

    private fun tryFeedPlayerFromBufferedMedia(ms: MediaSourceState, triggerSb: SourceBufferState) {
        if (ms.readyState == "closed") return
        if (ms.playerImpl == null && ms.onElementMediaLoaded == null) return
        val buffers = ms.activeSourceBuffers.ifEmpty { ms.sourceBuffers }
        val hasVideoBuffer = buffers.any { isVideoSourceBuffer(it) }
        if (hasVideoBuffer && !isVideoSourceBuffer(triggerSb)) {
            return
        }
        if (!hasInitSegment(triggerSb) || !hasPlayableMediaPayload(triggerSb)) {
            return
        }
        val totalLen = triggerSb.rawChunks.sumOf { it.size }
        if (totalLen <= 0) return

        val newBytes = totalLen - triggerSb.lastFedByteCount
        val boundaryNextStartSec = if (ms.pendingPlaybackFinishedRefeed && newBytes <= 0) {
            findNextWebmClusterStartAfter(
                triggerSb,
                ms.lastFedSliceLastClusterStartSec,
                ms.pendingNextSliceStartSec
            )
        } else {
            null
        }
        val refeedAtBoundary = boundaryNextStartSec != null
        if (newBytes <= 0 && !refeedAtBoundary) {
            ms.pendingPlaybackFinishedRefeed = false
            return
        }

        val shouldFeed = if (!ms.hasFedMediaToPlayer || refeedAtBoundary) {
            hasInitSegment(triggerSb) && hasPlayableMediaPayload(triggerSb)
        } else {
            val playerImpl = ms.playerImpl
            val rawPlayerSec = playerImpl?.getCurrentTimeSeconds()?.coerceAtLeast(0.0) ?: 0.0
            val currentSec = resolveEffectiveTimelineSeconds(ms, rawPlayerSec)
            val runwaySec = ms.lastFedBufferedEndSec - currentSec
            val hasDecodedFrame = (playerImpl?.videoFrameVersion ?: 0L) > 0L
            val elapsedSinceLastFeedMs = ms.lastFeedMark?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE
            val hasMinimumDelta = newBytes >= INCREMENTAL_FEED_MIN_BYTES ||
                triggerSb.mediaSegmentsSinceLastFeed >= INCREMENTAL_FEED_MIN_SEGMENTS
            val needMoreRunway = ms.pendingPlaybackFinishedRefeed ||
                ms.lastFedBufferedEndSec <= 0.0 ||
                runwaySec <= INCREMENTAL_REFEED_RUNWAY_SEC ||
                currentSec > ms.lastFedBufferedEndSec
            val stalledBeforeFirstFrame = !hasDecodedFrame &&
                newBytes >= INCREMENTAL_REFEED_STALLED_BYTES &&
                elapsedSinceLastFeedMs >= INCREMENTAL_REFEED_STALLED_MS
            hasMinimumDelta && (needMoreRunway || stalledBeforeFirstFrame)
        }
        if (!shouldFeed) {
            if (ms.hasFedMediaToPlayer) {
                val effectiveDuration = resolveEffectiveDuration(ms, triggerSb)
                if (effectiveDuration.isFinite() && effectiveDuration > 0.0 && effectiveDuration != ms.lastFedDuration) {
                    ms.lastFedDuration = effectiveDuration
                    ms.playerImpl?.updateDurationOverride(effectiveDuration)
                }
            }
            return
        }

        feedAssembledMediaToPlayer(ms, triggerSb, minResumeSeconds = boundaryNextStartSec)
    }

    private data class WebmInitSegment(
        val ebmlStart: Int,
        val ebmlEnd: Int,
        val headerChildren: List<IntRange>
    )

    private data class WebmClusterSpan(
        val start: Int,
        val end: Int,
        val startSec: Double,
        val initIdx: Int
    )

    private data class WebmParsedStructure(
        val initSegments: List<WebmInitSegment>,
        val clusters: List<WebmClusterSpan>
    )

    private data class WebmSlicedResult(
        val bytes: ByteArray,
        val sliceStartSec: Double,
        val lastClusterStartSec: Double,
        val nextSliceStartSec: Double?
    )

    private fun findNextWebmClusterStartAfter(
        sb: SourceBufferState,
        lastFedClusterStartSec: Double,
        knownNextSliceStartSec: Double?
    ): Double? {
        if (!sb.mimeType.lowercase().contains("webm")) return null
        if (knownNextSliceStartSec != null) return knownNextSliceStartSec
        if (!lastFedClusterStartSec.isFinite()) return null
        val totalLen = sb.rawChunks.sumOf { it.size }
        if (totalLen <= 0) return null
        val assembled = ByteArray(totalLen)
        var off = 0
        for (chunk in sb.rawChunks) {
            chunk.copyInto(assembled, off)
            off += chunk.size
        }
        val parsed = parseWebmStructure(assembled, sb.emebTimecodeScaleNs) ?: return null
        return parsed.clusters.firstOrNull { it.startSec > lastFedClusterStartSec + 0.0005 }?.startSec
    }

    private fun extractClusterStartSec(
        bytes: ByteArray,
        payloadStart: Int,
        clusterEnd: Int,
        scaleSec: Double
    ): Double {
        var pos = payloadStart
        while (pos < clusterEnd) {
            val child = readEbmlElement(bytes, pos, clusterEnd) ?: break
            if (child.isUnknownSize) break
            val childEnd = (child.payloadStart.toLong() + child.size).coerceAtMost(clusterEnd.toLong()).toInt()
            if (child.id == 0xE7L) {
                return readEbmlUInt(bytes, child.payloadStart, childEnd).toDouble() * scaleSec
            }
            if (childEnd <= pos) break
            pos = childEnd
        }
        return 0.0
    }

    private fun parseWebmStructure(
        assembled: ByteArray,
        timecodeScaleNs: Long
    ): WebmParsedStructure? {
        val scaleSec = timecodeScaleNs.coerceAtLeast(1L).toDouble() / 1_000_000_000.0
        val initSegments = ArrayList<WebmInitSegment>()
        var lastEbmlStart = -1
        var lastEbmlEnd = -1
        var currentInitIdx = -1
        val clusters = ArrayList<WebmClusterSpan>()

        var pos = 0
        while (pos < assembled.size) {
            val elem = readEbmlElement(assembled, pos, assembled.size) ?: break
            when (elem.id) {
                0x1A45DFA3L -> {
                    if (elem.isUnknownSize) break
                    val endLong = elem.payloadStart.toLong() + elem.size
                    if (endLong > assembled.size.toLong()) break
                    val elemEnd = endLong.toInt()
                    lastEbmlStart = pos
                    lastEbmlEnd = elemEnd
                    if (elemEnd <= pos) break
                    pos = elemEnd
                }
                0x18538067L -> {
                    val segEndLong = if (elem.isUnknownSize) {
                        assembled.size.toLong()
                    } else {
                        elem.payloadStart.toLong() + elem.size
                    }
                    val segLimit = minOf(assembled.size.toLong(), segEndLong).toInt()
                    val segHeaderChildren = ArrayList<IntRange>()
                    var segHasInitMetadata = false
                    var segInitRegistered = false
                    fun ensureSegInitRegistered() {
                        if (!segInitRegistered &&
                            segHasInitMetadata &&
                            segHeaderChildren.isNotEmpty() &&
                            lastEbmlStart >= 0 &&
                            lastEbmlEnd > lastEbmlStart
                        ) {
                            initSegments.add(WebmInitSegment(lastEbmlStart, lastEbmlEnd, segHeaderChildren))
                            currentInitIdx = initSegments.lastIndex
                            segInitRegistered = true
                        }
                    }
                    var subPos = elem.payloadStart
                    while (subPos < segLimit) {
                        val sub = readEbmlElement(assembled, subPos, segLimit) ?: break
                        if (sub.id == 0x1A45DFA3L || sub.id == 0x18538067L) {
                            break
                        }
                        val subEnd: Int = if (sub.isUnknownSize) {
                            if (sub.id == 0x1F43B675L) {
                                findNextWebmTopLevelElement(assembled, sub.payloadStart, segLimit)
                            } else {
                                break
                            }
                        } else {
                            val subEndLong = sub.payloadStart.toLong() + sub.size
                            if (subEndLong > segLimit.toLong()) break
                            subEndLong.toInt()
                        }
                        if (sub.id == 0x1F43B675L) {
                            ensureSegInitRegistered()
                            if (currentInitIdx >= 0) {
                                val startSec = extractClusterStartSec(assembled, sub.payloadStart, subEnd, scaleSec)
                                clusters.add(WebmClusterSpan(subPos, subEnd, startSec, currentInitIdx))
                            }
                        } else if (sub.id != 0x114D9B74L && sub.id != 0x1C53BB6BL && !segInitRegistered) {
                            if (sub.id == 0x1549A966L || sub.id == 0x1654AE6BL) {
                                segHasInitMetadata = true
                            }
                            segHeaderChildren.add(subPos until subEnd)
                        }
                        if (subEnd <= subPos) break
                        subPos = subEnd
                    }
                    ensureSegInitRegistered()
                    pos = if (!elem.isUnknownSize && segEndLong <= assembled.size.toLong() && subPos >= segLimit) {
                        segLimit
                    } else if (subPos > pos) {
                        subPos
                    } else {
                        break
                    }
                }
                0x1F43B675L -> {
                    val elemEnd: Int = if (elem.isUnknownSize) {
                        findNextWebmTopLevelElement(assembled, elem.payloadStart, assembled.size)
                    } else {
                        val endLong = elem.payloadStart.toLong() + elem.size
                        if (endLong > assembled.size.toLong()) break
                        endLong.toInt()
                    }
                    if (currentInitIdx >= 0) {
                        val startSec = extractClusterStartSec(assembled, elem.payloadStart, elemEnd, scaleSec)
                        clusters.add(WebmClusterSpan(pos, elemEnd, startSec, currentInitIdx))
                    }
                    if (elemEnd <= pos) break
                    pos = elemEnd
                }
                else -> {
                    if (elem.isUnknownSize) break
                    val endLong = elem.payloadStart.toLong() + elem.size
                    if (endLong > assembled.size.toLong()) break
                    val elemEnd = endLong.toInt()
                    if (elemEnd <= pos) break
                    pos = elemEnd
                }
            }
        }

        if (initSegments.isEmpty() || clusters.isEmpty()) {
            return null
        }
        return WebmParsedStructure(initSegments, clusters)
    }

    internal fun assembleWebmFromKeyframeCluster(
        assembled: ByteArray,
        targetSec: Double,
        timecodeScaleNs: Long
    ): Pair<ByteArray, Double>? {
        val sliced = assembleWebmSliceFromKeyframeCluster(assembled, targetSec, timecodeScaleNs) ?: return null
        return sliced.bytes to sliced.sliceStartSec
    }

    private fun assembleWebmSliceFromKeyframeCluster(
        assembled: ByteArray,
        targetSec: Double,
        timecodeScaleNs: Long
    ): WebmSlicedResult? {
        val parsed = parseWebmStructure(assembled, timecodeScaleNs) ?: return null
        val initSegments = parsed.initSegments
        val clusters = parsed.clusters

        var chosenIdx = -1
        var bestStartSec = Double.NEGATIVE_INFINITY
        for (i in clusters.indices) {
            val s = clusters[i].startSec
            if (s <= targetSec && s >= bestStartSec) {
                bestStartSec = s
                chosenIdx = i
            }
        }
        if (chosenIdx < 0) {
            chosenIdx = 0
        }
        if (chosenIdx + 1 < clusters.size &&
            (clusters[chosenIdx + 1].startSec - targetSec) <= 0.75
        ) {
            chosenIdx++
        }

        val chosenInitIdx = clusters[chosenIdx].initIdx
        val initSeg = initSegments[chosenInitIdx]
        val startThresholdSec = clusters[chosenIdx].startSec
        val outClusters = ArrayList<WebmClusterSpan>()
        for (i in chosenIdx until clusters.size) {
            val c = clusters[i]
            if (c.initIdx != chosenInitIdx || c.startSec < startThresholdSec) break
            outClusters.add(c)
        }
        if (outClusters.isEmpty()) return null

        val lastOutCluster = outClusters.last()
        val nextSliceStartSec = clusters.getOrNull(chosenIdx + outClusters.size)?.startSec

        val unknownSegmentHeader = byteArrayOf(
            0x18, 0x53, 0x80.toByte(), 0x67,
            0x01, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
        )
        val ebmlSize = initSeg.ebmlEnd - initSeg.ebmlStart
        val headerChildrenSize = initSeg.headerChildren.sumOf { (it.last - it.first + 1).coerceAtLeast(0) }
        val clustersSize = outClusters.sumOf { it.end - it.start }
        val totalOut = ebmlSize + unknownSegmentHeader.size + headerChildrenSize + clustersSize
        if (totalOut <= 0) return null

        val out = ByteArray(totalOut)
        var cursor = 0
        assembled.copyInto(out, cursor, initSeg.ebmlStart, initSeg.ebmlEnd)
        cursor += ebmlSize
        unknownSegmentHeader.copyInto(out, cursor)
        cursor += unknownSegmentHeader.size
        for (range in initSeg.headerChildren) {
            if (range.first <= range.last) {
                assembled.copyInto(out, cursor, range.first, range.last + 1)
                cursor += range.last - range.first + 1
            }
        }
        for (c in outClusters) {
            assembled.copyInto(out, cursor, c.start, c.end)
            cursor += c.end - c.start
        }
        return WebmSlicedResult(
            bytes = out,
            sliceStartSec = startThresholdSec,
            lastClusterStartSec = lastOutCluster.startSec,
            nextSliceStartSec = nextSliceStartSec
        )
    }

    private fun feedAssembledMediaToPlayer(
        ms: MediaSourceState,
        preferredSb: SourceBufferState? = null,
        seekOverrideSeconds: Double? = null,
        minResumeSeconds: Double? = null
    ) {
        val playerImpl = ms.playerImpl
        val primarySb = preferredSb ?: selectFeedSourceBuffer(ms) ?: return
        val totalLen = primarySb.rawChunks.sumOf { it.size }
        if (totalLen <= 0) return

        val assembled = ByteArray(totalLen)
        var off = 0
        for (chunk in primarySb.rawChunks) {
            chunk.copyInto(assembled, off)
            off += chunk.size
        }

        val effectiveDuration = resolveEffectiveDuration(ms, primarySb)
        val fedEndSec = primarySb.bufferedRanges.maxOfOrNull { it.second } ?: 0.0
        val ext = if (primarySb.mimeType.lowercase().contains("webm")) "webm" else "mp4"
        val prevTempPath = ms.tempFilePath

        val el = ms.attachedElement
        val wasPlaying = playerImpl?.isPlaying() == true
        val baseResumeSec = seekOverrideSeconds?.coerceAtLeast(0.0)
            ?: if (ms.hasFedMediaToPlayer && playerImpl != null) {
                resolveEffectiveTimelineSeconds(ms, playerImpl.getCurrentTimeSeconds())
            } else {
                0.0
            }
        val resumeSeekSeconds = if (minResumeSeconds != null) {
            maxOf(baseResumeSec, minResumeSeconds)
        } else {
            baseResumeSec
        }

        val bytesToWrite: ByteArray
        val effectiveSeekSec: Double
        val nextTimelineOffsetSec: Double
        val nextLastClusterStartSec: Double
        val nextPendingSliceStartSec: Double?
        if (ext == "webm") {
            val sliced = assembleWebmSliceFromKeyframeCluster(assembled, resumeSeekSeconds, primarySb.emebTimecodeScaleNs)
            if (sliced != null) {
                bytesToWrite = sliced.bytes
                effectiveSeekSec = if (resumeSeekSeconds > sliced.sliceStartSec + 0.05 && (sliced.sliceStartSec <= 0.0 || seekOverrideSeconds != null)) {
                    (resumeSeekSeconds - sliced.sliceStartSec).coerceAtLeast(0.0)
                } else {
                    0.0
                }
                nextTimelineOffsetSec = sliced.sliceStartSec
                nextLastClusterStartSec = sliced.lastClusterStartSec
                nextPendingSliceStartSec = sliced.nextSliceStartSec
            } else {
                bytesToWrite = assembled
                effectiveSeekSec = resumeSeekSeconds
                nextTimelineOffsetSec = 0.0
                nextLastClusterStartSec = Double.NEGATIVE_INFINITY
                nextPendingSliceStartSec = null
            }
        } else {
            bytesToWrite = assembled
            effectiveSeekSec = resumeSeekSeconds
            nextTimelineOffsetSec = 0.0
            nextLastClusterStartSec = Double.NEGATIVE_INFINITY
            nextPendingSliceStartSec = null
        }

        val sourceRef = writeTempMediaFile(ms, bytesToWrite, ext)
            ?: DataUrlCodec.encodeBytes(bytesToWrite, primarySb.mimeType.substringBefore(';').trim())

        val playRequested = (el?.getPluginAttachment(WebMediaElementController.KEY_PLAY_REQUESTED) as? Boolean) == true
        val shouldAutoplay = !ms.hasFedMediaToPlayer && (el?.hasAttribute("autoplay") == true)
        val shouldBePlaying = wasPlaying || playRequested || shouldAutoplay

        ms.fedTimelineOffsetSec = nextTimelineOffsetSec
        ms.playerReportsAbsoluteSliceTimecodes = false
        ms.lastFedSliceLastClusterStartSec = nextLastClusterStartSec
        ms.pendingNextSliceStartSec = nextPendingSliceStartSec
        ms.pendingPlaybackFinishedRefeed = false
        playerImpl?.setSource(
            sourceRef,
            MediaSourceOptions(
                seekOffsetSeconds = effectiveSeekSec,
                durationOverrideSeconds = effectiveDuration
            )
        )
        if (prevTempPath != null && prevTempPath != sourceRef) {
            deleteTempFileQuietly(prevTempPath)
        }
        ms.hasFedMediaToPlayer = true
        ms.lastFedDuration = effectiveDuration
        ms.lastFedBufferedEndSec = fedEndSec
        ms.lastFeedMark = TimeSource.Monotonic.markNow()
        primarySb.lastFedByteCount = totalLen
        primarySb.mediaSegmentsSinceLastFeed = 0

        if (shouldBePlaying && playerImpl != null) {
            playerImpl.play()
        }
        context.engine.emitDiagnostic(
            "warn",
            "[MediaDiag] feedAssembledMediaToPlayer bytes=${bytesToWrite.size} totalBytes=$totalLen ext=$ext sourceRef=$sourceRef delegate=${playerImpl?.delegate?.let { it::class.simpleName }} natural=${playerImpl?.getNaturalVideoWidth()}x${playerImpl?.getNaturalVideoHeight()} frameVer=${playerImpl?.videoFrameVersion ?: 0L} curTime=${playerImpl?.getCurrentTimeSeconds() ?: 0.0} fedEnd=$fedEndSec offset=$nextTimelineOffsetSec seek=$effectiveSeekSec"
        )
        ms.onElementMediaLoaded?.invoke(ms.objectUrl ?: sourceRef, effectiveDuration)
    }

    private fun writeTempMediaFile(ms: MediaSourceState, bytes: ByteArray, ext: String): String? {
        return try {
            SystemKNodeBootstrap.ensureDefaultModulesRegistered()
            val cacheDir = WorkerPlatformServices.createCacheDirectory("GenericUI", "media-mse")
            cacheDir.ensureDirectoryExists()
            val baseDir = cacheDir.directoryPath.trimEnd('/', '\\')
            val path = "$baseDir/mse_stream_${nextTempFileId++}.$ext"
            KNode.fs.writeFileSync(path, KNodeBuffer.wrap(bytes))
            ms.tempFilePath = path
            path
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            null
        }
    }

    private fun deleteTempFileQuietly(path: String) {
        try {
            if (KNode.fs.existsSync(path)) {
                KNode.fs.unlinkSync(path)
            }
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        }
    }

    private fun computeCombinedBufferedRanges(ms: MediaSourceState): List<Pair<Double, Double>> {
        val buffers = ms.activeSourceBuffers.ifEmpty { ms.sourceBuffers }
        if (buffers.isEmpty()) return emptyList()
        var acc = buffers[0].bufferedRanges.toList()
        for (i in 1 until buffers.size) {
            acc = intersectRanges(acc, buffers[i].bufferedRanges)
        }
        return acc
    }

    private fun mergeRange(ranges: MutableList<Pair<Double, Double>>, start: Double, end: Double) {
        ranges.add(start to end)
        ranges.sortBy { it.first }
        var idx = 0
        while (idx + 1 < ranges.size) {
            val cur = ranges[idx]
            val next = ranges[idx + 1]
            if (next.first <= cur.second + 1e-4) {
                ranges[idx] = cur.first to maxOf(cur.second, next.second)
                ranges.removeAt(idx + 1)
            } else {
                idx++
            }
        }
    }

    private fun subtractRange(ranges: MutableList<Pair<Double, Double>>, removeStart: Double, removeEnd: Double) {
        val next = ArrayList<Pair<Double, Double>>()
        for ((s, e) in ranges) {
            if (e <= removeStart || s >= removeEnd) {
                next.add(s to e)
            } else {
                if (s < removeStart) next.add(s to removeStart)
                if (e > removeEnd) next.add(removeEnd to e)
            }
        }
        ranges.clear()
        ranges.addAll(next)
    }

    private fun intersectRanges(
        a: List<Pair<Double, Double>>,
        b: List<Pair<Double, Double>>
    ): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        for ((sa, ea) in a) {
            for ((sb, eb) in b) {
                val s = maxOf(sa, sb)
                val e = minOf(ea, eb)
                if (e > s + 1e-6) {
                    mergeRange(out, s, e)
                }
            }
        }
        return out
    }

    private fun installUrlObjectWrapper() {
        val urlCtor = jsGlobal.get("URL", Scopable.OR_NULL) as? GenericObject ?: return
        val prevCreate = urlCtor.get("createObjectURL", Scopable.OR_NULL) as? BaseFunction
        val prevRevoke = urlCtor.get("revokeObjectURL", Scopable.OR_NULL) as? BaseFunction

        urlCtor.setHidden("createObjectURL", fn("createObjectURL") { _this, params ->
            val arg0 = params.getOrNull(0)
            val ms = arg0?.let { mediaSourceByJs[it] }
            if (ms != null) {
                val url = "blob:mediasource/${nextUrlId++}"
                ms.objectUrl = url
                mediaSourceByUrl[url] = ms
                jsGlobal.wrap(url)
            } else {
                prevCreate?.call(_this, *params) ?: jsGlobal.wrap("")
            }
        })

        urlCtor.setHidden("revokeObjectURL", fn("revokeObjectURL") { _this, params ->
            val u = params.getOrNull(0)?.toString().orEmpty()
            if (u.isNotEmpty()) {
                mediaSourceByUrl.remove(u)
            }
            prevRevoke?.call(_this, *params) ?: Undefined
        })
    }

    private fun installEmeClearKeyApis() {
        val eventCtor = jsGlobal.get("Event", Scopable.OR_NULL) as? BaseFunction
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()

        mediaKeySystemAccessCtor = markerCtor("MediaKeySystemAccess")
        mediaKeysCtor = markerCtor("MediaKeys")
        mediaKeySessionCtor = markerCtor("MediaKeySession", eventTargetProto)
        mediaKeyStatusMapCtor = markerCtor("MediaKeyStatusMap")

        mediaEncryptedEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.takeIf { it !== Undefined }?.toString() ?: "encrypted"
                val initDict = params.getOrNull(1)
                val evt = if (eventCtor != null) {
                    (eventCtor.construct(jsGlobal.wrap(type), initDict ?: Undefined) as? GenericObject)
                        ?: GenericObject(this, jsGlobal)
                } else {
                    GenericObject(this, jsGlobal)
                }
                evt.setPrototypeOf(prototype())
                val initDataType = initDict?.get("initDataType", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val initData = initDict?.get("initData", Scopable.OR_NULL)?.takeIf { it !== Undefined } ?: Null
                evt.setHidden("initDataType", jsGlobal.wrap(initDataType))
                evt.setHidden("initData", initData)
                return evt
            }
            override fun name(): String = "MediaEncryptedEvent"
        }

        mediaKeyMessageEventCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventCtor != null) (prototype() as? GenericObject)?.setPrototypeOf(eventCtor.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val type = params.getOrNull(0)?.takeIf { it !== Undefined }?.toString() ?: "message"
                val initDict = params.getOrNull(1)
                val evt = if (eventCtor != null) {
                    (eventCtor.construct(jsGlobal.wrap(type), initDict ?: Undefined) as? GenericObject)
                        ?: GenericObject(this, jsGlobal)
                } else {
                    GenericObject(this, jsGlobal)
                }
                evt.setPrototypeOf(prototype())
                val msgType = initDict?.get("messageType", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "license-request"
                val message = initDict?.get("message", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    ?: createArrayBufferFromBytes(ByteArray(0))
                evt.setHidden("messageType", jsGlobal.wrap(msgType))
                evt.setHidden("message", message)
                return evt
            }
            override fun name(): String = "MediaKeyMessageEvent"
        }

        bindGlobalAndWindow("MediaKeySystemAccess", mediaKeySystemAccessCtor)
        bindGlobalAndWindow("MediaKeys", mediaKeysCtor)
        bindGlobalAndWindow("MediaKeySession", mediaKeySessionCtor)
        bindGlobalAndWindow("MediaKeyStatusMap", mediaKeyStatusMapCtor)
        bindGlobalAndWindow("MediaEncryptedEvent", mediaEncryptedEventCtor)
        bindGlobalAndWindow("MediaKeyMessageEvent", mediaKeyMessageEventCtor)

        val navObj = jsGlobal.get("navigator", Scopable.OR_NULL) as? GenericObject ?: return
        navObj.setHidden("requestMediaKeySystemAccess", fn("requestMediaKeySystemAccess") { _, p ->
            val prom = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            if (!context.capabilities.isEnabled(WebViewCapabilities.FEATURE_MEDIA, false)) {
                prom.reject(createDomException("NotSupportedError", "EME is disabled by runtime capabilities"))
                return@fn prom
            }
            val keySystem = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val configsArg = p.getOrNull(1)
            if (keySystem.isEmpty() || configsArg == null || configsArg === Undefined || configsArg === Null) {
                prom.reject(createTypeError("requestMediaKeySystemAccess requires keySystem and supportedConfigurations"))
                return@fn prom
            }
            if (keySystem.lowercase() != "org.w3.clearkey") {
                prom.reject(createDomException("NotSupportedError", "Unsupported keySystem '$keySystem'"))
                return@fn prom
            }
            val matchedConfig = negotiateClearKeyConfiguration(configsArg)
            if (matchedConfig == null) {
                prom.reject(createDomException("NotSupportedError", "No supported MediaKeySystemConfiguration for '$keySystem'"))
                return@fn prom
            }
            prom.resolve(createMediaKeySystemAccessObject(keySystem, matchedConfig))
            prom
        })
    }

    private fun negotiateClearKeyConfiguration(configsArg: BaseObject): GenericObject? {
        val len = (configsArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()) ?: 0
        if (len <= 0) return null
        val supportedInitDataTypes = setOf("cenc", "keyids", "webm")
        val supportedSessionTypes = setOf("temporary", "persistent-license")

        for (i in 0 until len) {
            val cfg = if (configsArg is AbstractArray<*>) {
                configsArg.get(i, Scopable.OR_NULL)
            } else {
                configsArg.get(i.toString(), Scopable.OR_NULL)
            } ?: continue
            if (cfg === Undefined || cfg === Null) continue

            val initTypes = readStringArrayProp(cfg, "initDataTypes")
            val validInitTypes = if (initTypes.isEmpty()) {
                listOf("cenc", "keyids", "webm")
            } else {
                initTypes.filter { it.lowercase() in supportedInitDataTypes }
            }
            if (initTypes.isNotEmpty() && validInitTypes.isEmpty()) continue

            val sessionTypes = readStringArrayProp(cfg, "sessionTypes")
            val validSessions = if (sessionTypes.isEmpty()) {
                listOf("temporary")
            } else {
                sessionTypes.filter { it.lowercase() in supportedSessionTypes }
            }
            if (sessionTypes.isNotEmpty() && validSessions.isEmpty()) continue

            val audioCaps = filterSupportedCapabilities(cfg.get("audioCapabilities", Scopable.OR_NULL))
            val videoCaps = filterSupportedCapabilities(cfg.get("videoCapabilities", Scopable.OR_NULL))
            if (audioCaps == null || videoCaps == null) continue

            val label = cfg.get("label", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            return GenericObject(jsGlobal).apply {
                set("label", jsGlobal.wrap(label))
                set("initDataTypes", toJsStringArray(validInitTypes))
                set("sessionTypes", toJsStringArray(validSessions))
                set("distinctiveIdentifier", jsGlobal.wrap("not-allowed"))
                set("persistentState", jsGlobal.wrap("optional"))
                set("audioCapabilities", audioCaps)
                set("videoCapabilities", videoCaps)
            }
        }
        return null
    }

    private fun filterSupportedCapabilities(capsArg: BaseObject?): GenericArray? {
        if (capsArg == null || capsArg === Undefined || capsArg === Null) {
            return GenericArray(jsGlobal)
        }
        val len = capsArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
        if (len == 0) return GenericArray(jsGlobal)
        val accepted = ArrayList<BaseObject>()
        for (i in 0 until len) {
            val item = if (capsArg is AbstractArray<*>) {
                capsArg.get(i, Scopable.OR_NULL)
            } else {
                capsArg.get(i.toString(), Scopable.OR_NULL)
            } ?: continue
            val contentType = item.get("contentType", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            if (contentType.isNotEmpty() && WebMediaCodecCapabilities.canPlayType(contentType).isNotEmpty()) {
                accepted.add(item)
            }
        }
        return if (accepted.isEmpty()) null else GenericArray(jsGlobal, jsGlobal.Array, accepted.toTypedArray<BaseObject?>())
    }

    private fun createMediaKeySystemAccessObject(keySystem: String, matchedConfig: GenericObject): GenericObject {
        val access = GenericObject(mediaKeySystemAccessCtor, jsGlobal)
        access.defineProperty("keySystem", fn("get_ks") { _, _ -> jsGlobal.wrap(keySystem) }, jsGlobal.NOOP)
        access.setHidden("getConfiguration", fn("getConfiguration") { _, _ -> matchedConfig })
        access.setHidden("createMediaKeys", fn("createMediaKeys") { _, _ ->
            val prom = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            prom.resolve(createMediaKeysObject())
            prom
        })
        return access
    }

    private fun createMediaKeysObject(): GenericObject {
        val mkJs = GenericObject(mediaKeysCtor, jsGlobal)
        val mkState = MediaKeysState(mkJs)
        mediaKeysByJs[mkJs] = mkState

        mkJs.setHidden("createSession", fn("createSession") { _, p ->
            val sessionType = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "temporary"
            if (sessionType != "temporary" && sessionType != "persistent-license") {
                throw JSError.Thrown(createTypeError("Unsupported sessionType '$sessionType'"))
            }
            val session = createMediaKeySessionObject(sessionType)
            mkState.sessions.add(session)
            session.jsObj
        })

        mkJs.setHidden("setServerCertificate", fn("setServerCertificate") { _, p ->
            val bytes = extractByteArray(p.getOrNull(0))
            val prom = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            if (bytes == null) {
                prom.reject(createTypeError("setServerCertificate requires a BufferSource"))
            } else {
                prom.resolve(jsGlobal.wrap(bytes.isNotEmpty()))
            }
            prom
        })

        return mkJs
    }

    private fun createMediaKeySessionObject(sessionType: String): MediaKeySessionState {
        val sJs = GenericObject(mediaKeySessionCtor, jsGlobal)
        val closedProm = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        val state = MediaKeySessionState(
            sessionId = "clearkey-${nextSessionId++}",
            sessionType = sessionType,
            jsObj = sJs,
            closedPromise = closedProm
        )
        context.events.attachEventTargetMethods(sJs, sJs)
        sJs.setHidden("onkeystatuseschange", Null)
        sJs.setHidden("onmessage", Null)

        val statusMapJs = createKeyStatusMapObject(state)
        sJs.defineProperty("sessionId", fn("get_sid") { _, _ -> jsGlobal.wrap(state.sessionId) }, jsGlobal.NOOP)
        sJs.defineProperty("expiration", fn("get_exp") { _, _ -> jsGlobal.wrap(Double.NaN) }, jsGlobal.NOOP)
        sJs.defineProperty("closed", fn("get_closed") { _, _ -> state.closedPromise }, jsGlobal.NOOP)
        sJs.defineProperty("keyStatuses", fn("get_ks") { _, _ -> statusMapJs }, jsGlobal.NOOP)

        sJs.setHidden("generateRequest", fn("generateRequest") { _, p ->
            val prom = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val initDataType = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase().orEmpty()
            val initBytes = extractByteArray(p.getOrNull(1))
            if (initDataType !in setOf("cenc", "keyids", "webm")) {
                prom.reject(createDomException("NotSupportedError", "Unsupported initDataType '$initDataType'"))
                return@fn prom
            }
            if (initBytes == null || initBytes.isEmpty()) {
                prom.reject(createTypeError("generateRequest requires non-empty initData"))
                return@fn prom
            }

            val kidList = extractKidsFromInitData(initDataType, initBytes)
            val kidsJson = kidList.joinToString(",") { "\"$it\"" }
            val licenseReqBytes = "{\"kids\":[$kidsJson],\"type\":\"${state.sessionType}\"}".encodeToByteArray()
            val msgBuf = createArrayBufferFromBytes(licenseReqBytes)

            context.scheduler.queueMicrotask {
                val msgEvt = mediaKeyMessageEventCtor.construct(
                    jsGlobal.wrap("message"),
                    GenericObject(jsGlobal).apply {
                        set("messageType", jsGlobal.wrap("license-request"))
                        set("message", msgBuf)
                    }
                ) as GenericObject
                context.events.dispatchEventObject(sJs, msgEvt)
            }
            prom.resolve(Undefined)
            prom
        })

        sJs.setHidden("load", fn("load") { _, _ ->
            JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(jsGlobal.wrap(false)) }
        })

        sJs.setHidden("update", fn("update") { _, p ->
            val prom = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val respBytes = extractByteArray(p.getOrNull(0))
            if (respBytes == null || respBytes.isEmpty()) {
                prom.reject(createTypeError("MediaKeySession.update requires a non-empty BufferSource"))
                return@fn prom
            }
            try {
                val parsed = parseJwkSetResponse(respBytes.decodeToString())
                for (entry in parsed) {
                    state.keysByKid[entry.kidCanonical] = entry
                }
                context.scheduler.queueMicrotask {
                    context.events.dispatchSimpleEvent(sJs, "keystatuseschange", bubbles = false, cancelable = false)
                }
                prom.resolve(Undefined)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (t is Error) throw t
                prom.reject(createTypeError(t.message ?: "Invalid ClearKey JWK Set response"))
            }
            prom
        })

        sJs.setHidden("close", fn("close") { _, _ ->
            if (!state.closed) {
                state.closed = true
                state.keysByKid.clear()
                state.closedPromise.resolve(Undefined)
            }
            JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
        })

        sJs.setHidden("remove", fn("remove") { _, _ ->
            for (entry in state.keysByKid.values) {
                entry.status = "released"
            }
            context.scheduler.queueMicrotask {
                context.events.dispatchSimpleEvent(sJs, "keystatuseschange", bubbles = false, cancelable = false)
            }
            JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
        })

        return state
    }

    private fun createKeyStatusMapObject(session: MediaKeySessionState): GenericObject {
        val mapJs = GenericObject(mediaKeyStatusMapCtor, jsGlobal)
        mapJs.defineProperty("size", fn("get_size") { _, _ ->
            jsGlobal.wrap(session.keysByKid.size.toDouble())
        }, jsGlobal.NOOP)

        mapJs.setHidden("has", fn("has") { _, p ->
            val bytes = extractByteArray(p.getOrNull(0)) ?: return@fn jsGlobal.wrap(false)
            jsGlobal.wrap(session.keysByKid.containsKey(base64UrlEncode(bytes)))
        })
        mapJs.setHidden("get", fn("get") { _, p ->
            val bytes = extractByteArray(p.getOrNull(0)) ?: return@fn Undefined
            val entry = session.keysByKid[base64UrlEncode(bytes)] ?: return@fn Undefined
            jsGlobal.wrap(entry.status)
        })
        mapJs.setHidden("keys", fn("keys") { _, _ ->
            createJsIterator(session.keysByKid.values.map { createArrayBufferFromBytes(it.kidBytes) })
        })
        mapJs.setHidden("values", fn("values") { _, _ ->
            createJsIterator(session.keysByKid.values.map { jsGlobal.wrap(it.status) })
        })
        val entriesFn = fn("entries") { _, _ ->
            createJsIterator(session.keysByKid.values.map {
                GenericArray(jsGlobal, jsGlobal.Array, arrayOf(createArrayBufferFromBytes(it.kidBytes), jsGlobal.wrap(it.status)))
            })
        }
        mapJs.setHidden("entries", entriesFn)
        mapJs.set(jsGlobal.Symbol.iteratorSymbol, entriesFn)
        mapJs.setHidden("forEach", fn("forEach") { _, p ->
            val cb = p.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            val thisArg = p.getOrNull(1) ?: Undefined
            for (entry in session.keysByKid.values.toList()) {
                cb.call(thisArg, jsGlobal.wrap(entry.status), createArrayBufferFromBytes(entry.kidBytes), mapJs)
            }
            Undefined
        })
        return mapJs
    }

    private fun parseJwkSetResponse(jsonStr: String): List<ClearKeyEntry> {
        val jsonObj = jsGlobal.get("JSON", Scopable.OR_NULL)
        val parseFn = jsonObj?.get("parse", Scopable.OR_NULL) as? BaseFunction
            ?: throw IllegalStateException("JSON.parse unavailable")
        val parsed = parseFn.call(jsonObj, jsGlobal.wrap(jsonStr))
        val keysRaw = parsed.get("keys", Scopable.OR_NULL)
        if (keysRaw == null || keysRaw === Undefined || keysRaw === Null) {
            throw IllegalArgumentException("JWK response missing 'keys' array")
        }
        val keysArr = keysRaw as? AbstractArray<*>
            ?: throw IllegalArgumentException("JWK 'keys' property must be an Array")
        val len = keysArr.length()
        if (len <= 0) {
            throw IllegalArgumentException("JWK 'keys' array must not be empty")
        }

        val out = ArrayList<ClearKeyEntry>(len)
        for (i in 0 until len) {
            val item = keysArr.get(i, Scopable.OR_NULL)
                ?: throw IllegalArgumentException("Missing JWK entry at index $i")
            val kty = item.get("kty", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val kB64 = item.get("k", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val kidB64 = item.get("kid", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            if (kty != "oct") {
                throw IllegalArgumentException("ClearKey JWK entry must have kty='oct' (got '$kty')")
            }
            val keyBytes = base64UrlDecode(kB64)
                ?: throw IllegalArgumentException("Invalid base64url 'k' in ClearKey JWK")
            val kidBytes = base64UrlDecode(kidB64)
                ?: throw IllegalArgumentException("Invalid base64url 'kid' in ClearKey JWK")
            if (keyBytes.isEmpty() || kidBytes.isEmpty()) {
                throw IllegalArgumentException("Empty key or kid in ClearKey JWK")
            }
            out.add(
                ClearKeyEntry(
                    kidCanonical = base64UrlEncode(kidBytes),
                    kidBytes = kidBytes,
                    keyBytes = keyBytes,
                    status = "usable"
                )
            )
        }
        return out
    }

    private fun extractKidsFromInitData(initDataType: String, initBytes: ByteArray): List<String> {
        when (initDataType) {
            "keyids" -> {
                try {
                    val jsonObj = jsGlobal.get("JSON", Scopable.OR_NULL)
                    val parseFn = jsonObj?.get("parse", Scopable.OR_NULL) as? BaseFunction
                    val parsed = parseFn?.call(jsonObj, jsGlobal.wrap(initBytes.decodeToString()))
                    val kidsArr = parsed?.get("kids", Scopable.OR_NULL) as? AbstractArray<*>
                    if (kidsArr != null && kidsArr.length() > 0) {
                        val kids = ArrayList<String>(kidsArr.length())
                        for (i in 0 until kidsArr.length()) {
                            val item = kidsArr.get(i, Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                            if (!item.isNullOrBlank()) kids.add(item)
                        }
                        if (kids.isNotEmpty()) return kids
                    }
                } catch (caughtEx3: Throwable) {
                    if (caughtEx3 is CancellationException) throw caughtEx3
                    if (caughtEx3 is Error) throw caughtEx3
                    catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
                }
            }
            "cenc" -> {
                val kids = ArrayList<String>()
                var offset = 0
                while (offset + 8 <= initBytes.size) {
                    val size = readUInt32Be(initBytes, offset).toInt()
                    val type = readFourCc(initBytes, offset + 4)
                    if (size < 8 || offset + size > initBytes.size) break
                    if (type == "pssh" && size >= 32) {
                        val version = initBytes[offset + 8].toInt() and 0xFF
                        if (version == 1 && offset + 32 <= offset + size) {
                            val kidCount = readUInt32Be(initBytes, offset + 28).toInt().coerceAtLeast(0)
                            var kOff = offset + 32
                            for (k in 0 until kidCount) {
                                if (kOff + 16 > offset + size) break
                                kids.add(base64UrlEncode(initBytes.copyOfRange(kOff, kOff + 16)))
                                kOff += 16
                            }
                        }
                    }
                    offset += size
                }
                if (kids.isNotEmpty()) return kids
            }
        }
        val slice = if (initBytes.size >= 16) initBytes.copyOfRange(0, 16) else initBytes
        return listOf(base64UrlEncode(slice))
    }

    private fun extractByteArray(arg: BaseObject?): ByteArray? {
        if (arg == null || arg === Undefined || arg === Null) return null
        if (arg is Uint8Array.Instance && arg.arrayStorage != null) return arg.arrayStorage!!.copyOf()
        if (arg is Uint8ClampedArray.Instance && arg.arrayStorage != null) return arg.arrayStorage!!.copyOf()
        val directBytes = (arg.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
        if (directBytes != null) return directBytes.copyOf()

        val backedBuf = arg.get("buffer", Scopable.OR_NULL)
        val backedBytes = (backedBuf?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
        if (backedBytes != null) {
            val offset = (arg.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                .coerceIn(0, backedBytes.size)
            val byteLen = (arg.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                ?: (backedBytes.size - offset))
                .coerceIn(0, backedBytes.size - offset)
            return backedBytes.copyOfRange(offset, offset + byteLen)
        }
        if (arg is AbstractArray<*>) {
            val len = arg.length().coerceAtLeast(0)
            return ByteArray(len) { i -> (arg.get(i, Scopable.OR_NULL)?.toInt() ?: 0).toByte() }
        }
        return null
    }

    private fun createArrayBufferFromBytes(bytes: ByteArray): BaseObject {
        val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
        val ab = abCtor?.construct(jsGlobal.wrap(bytes.size.toDouble()))
        if (ab != null) {
            val u8 = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
            val dst = u8?.arrayStorage
            if (dst != null && dst.size >= bytes.size) {
                bytes.copyInto(dst)
            }
            return ab
        }
        val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        return GenericObject(jsGlobal).apply {
            setHidden("byteLength", jsGlobal.wrap(bytes.size.toDouble()))
            setHidden("__bytes", Uint8Array.Instance(jsGlobal, rawUint8Ctor, bytes))
        }
    }

    private fun readStringArrayProp(obj: BaseObject, key: String): List<String> {
        val raw = obj.get(key, Scopable.OR_NULL) ?: return emptyList()
        if (raw === Undefined || raw === Null) return emptyList()
        val len = raw.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: return emptyList()
        val out = ArrayList<String>(len.coerceAtLeast(0))
        for (i in 0 until len) {
            val v = if (raw is AbstractArray<*>) raw.get(i, Scopable.OR_NULL) else raw.get(i.toString(), Scopable.OR_NULL)
            if (v != null && v !== Undefined && v !== Null) out.add(v.toString())
        }
        return out
    }

    private fun toJsStringArray(list: List<String>): GenericArray =
        GenericArray(jsGlobal, jsGlobal.Array, list.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())

    private fun createJsIterator(items: List<BaseObject>): GenericObject {
        val iter = GenericObject(jsGlobal)
        var cursor = 0
        iter.setHidden("next", fn("next") { _, _ ->
            val step = GenericObject(jsGlobal)
            if (cursor < items.size) {
                step.set("value", items[cursor++])
                step.set("done", jsGlobal.wrap(false))
            } else {
                step.set("value", Undefined)
                step.set("done", jsGlobal.wrap(true))
            }
            step
        })
        iter.set(jsGlobal.Symbol.iteratorSymbol, fn("selfIter") { _this, _ -> _this })
        return iter
    }

    private fun base64UrlEncode(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val sb = StringBuilder(((data.size * 4) + 2) / 3)
        var i = 0
        while (i < data.size) {
            val b0 = data[i++].toInt() and 0xFF
            val b1 = if (i < data.size) data[i++].toInt() and 0xFF else -1
            val b2 = if (i < data.size) data[i++].toInt() and 0xFF else -1
            sb.append(alphabet[b0 ushr 2])
            sb.append(alphabet[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 ushr 4 else 0)])
            if (b1 >= 0) sb.append(alphabet[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 ushr 6 else 0)])
            if (b2 >= 0) sb.append(alphabet[b2 and 0x3F])
        }
        return sb.toString()
    }

    private fun base64UrlDecode(input: String): ByteArray? {
        val clean = input.trim().trimEnd('=')
        if (clean.isEmpty()) return null
        val out = ArrayList<Byte>((clean.length * 3) / 4)
        var acc = 0
        var bits = 0
        for (ch in clean) {
            val val6 = when (ch) {
                in 'A'..'Z' -> ch.code - 'A'.code
                in 'a'..'z' -> ch.code - 'a'.code + 26
                in '0'..'9' -> ch.code - '0'.code + 52
                '-', '+' -> 62
                '_', '/' -> 63
                else -> return null
            }
            acc = (acc shl 6) or val6
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((acc ushr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }

    private data class BoxSpan(val type: String, val payloadStart: Int, val boxEnd: Int)

    private fun readNestedBox(bytes: ByteArray, offset: Int, parentEnd: Int): BoxSpan? {
        if (offset + 8 > parentEnd) return null
        val size32 = readUInt32Be(bytes, offset)
        val type = readFourCc(bytes, offset + 4)
        val headerSize: Int
        val totalSize: Long
        if (size32 == 1L) {
            if (offset + 16 > parentEnd) return null
            headerSize = 16
            totalSize = readInt64Be(bytes, offset + 8)
        } else if (size32 == 0L) {
            headerSize = 8
            totalSize = (parentEnd - offset).toLong()
        } else {
            headerSize = 8
            totalSize = size32
        }
        if (totalSize < headerSize.toLong()) return null
        val boxEnd = (offset.toLong() + totalSize).coerceAtMost(parentEnd.toLong()).toInt()
        val payloadStart = (offset + headerSize).coerceAtMost(boxEnd)
        return BoxSpan(type, payloadStart, boxEnd)
    }

    private data class EbmlElement(
        val id: Long,
        val payloadStart: Int,
        val size: Long,
        val isUnknownSize: Boolean
    )

    private fun ebmlVintLength(firstByte: Int): Int {
        if (firstByte == 0) return 8
        var mask = 0x80
        for (len in 1..8) {
            if ((firstByte and mask) != 0) return len
            mask = mask ushr 1
        }
        return 8
    }

    private fun readEbmlElement(bytes: ByteArray, offset: Int, limit: Int): EbmlElement? {
        if (offset >= limit) return null
        val idLen = ebmlVintLength(bytes[offset].toInt() and 0xFF)
        if (offset + idLen > limit) return null
        var id = 0L
        for (i in 0 until idLen) {
            id = (id shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        }
        val szOff = offset + idLen
        if (szOff >= limit) return null
        val szFirst = bytes[szOff].toInt() and 0xFF
        val szLen = ebmlVintLength(szFirst)
        if (szOff + szLen > limit) return null
        val maskFirst = (1 shl (8 - szLen)) - 1
        var size = (szFirst and maskFirst).toLong()
        var allOnes = (szFirst and maskFirst) == maskFirst
        for (i in 1 until szLen) {
            val b = bytes[szOff + i].toInt() and 0xFF
            if (b != 0xFF) allOnes = false
            size = (size shl 8) or b.toLong()
        }
        return EbmlElement(
            id = id,
            payloadStart = szOff + szLen,
            size = size,
            isUnknownSize = allOnes
        )
    }

    private fun readEbmlUInt(bytes: ByteArray, start: Int, end: Int): Long {
        var v = 0L
        for (i in start until end) {
            v = (v shl 8) or (bytes[i].toLong() and 0xFFL)
        }
        return v
    }

    private fun readFourCc(bytes: ByteArray, offset: Int): String =
        charArrayOf(
            (bytes[offset].toInt() and 0xFF).toChar(),
            (bytes[offset + 1].toInt() and 0xFF).toChar(),
            (bytes[offset + 2].toInt() and 0xFF).toChar(),
            (bytes[offset + 3].toInt() and 0xFF).toChar()
        ).concatToString()

    private fun readUInt16Be(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun readUInt24Be(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            (bytes[offset + 2].toInt() and 0xFF)

    private fun readUInt32Be(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 3].toLong() and 0xFFL)

    private fun readInt64Be(bytes: ByteArray, offset: Int): Long =
        (readUInt32Be(bytes, offset) shl 32) or readUInt32Be(bytes, offset + 4)

    private fun createDomException(name: String, message: String): BaseObject {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name)) ?: jsGlobal.wrap("$name: $message")
    }

    private fun createTypeError(message: String): BaseObject {
        val ctor = jsGlobal.get("TypeError", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message)) ?: jsGlobal.wrap("TypeError: $message")
    }

    private fun throwDomException(name: String, message: String): Nothing {
        throw JSError.Thrown(createDomException(name, message))
    }

    private fun bindGlobalAndWindow(name: String, value: BaseObject) {
        jsGlobal.setHidden(name, value)
        if (context.windowObj !== jsGlobal) {
            context.windowObj.setHidden(name, value)
        }
    }

    private fun markerCtor(name: String, parentProto: BaseObject? = null): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            init {
                if (parentProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(parentProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun name(): String = name
        }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}

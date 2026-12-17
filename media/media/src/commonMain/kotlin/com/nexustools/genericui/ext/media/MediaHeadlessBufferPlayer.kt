@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.component.media.WebVttSrtParser
import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeDisposable
import com.nexustools.knode.io.KNodeReadable
import com.nexustools.knode.nulllogger.NullLogger
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CancellationException
import kotlin.concurrent.atomics.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/**
 * Pure-Kotlin cross-platform fallback & data-URI container player implementing [VideoPlayerNativeImpl].
 *
 * Parses RIFF/WAVE PCM streams (for accurate duration, sample rate, channel count, and
 * [AudioAnalyzer] spectrum feeding) and ISO-BMFF/MP4 headers (`mvhd`/`tkhd`/`mdhd`/`hdlr`/`stbl`)
 * to produce time-progressing RGBA_8888 [ImageBuffer] frames in headless and offscreen environments
 * without native runtime binaries or OS window surfaces.
 */
open class MediaHeadlessBufferPlayer : VideoPlayerNativeImpl<Any?> {
    override val nativeWidget: Any?
        get() = this

    override val componentClassPrefix: String = "video-player"

    private var classString: String = ""
    private var visibleFlag: Boolean = true
    private var enabledFlag: Boolean = true
    private var tooltipValue: String? = null
    private var lastComputedStyle: ComputedStyle? = null

    override fun setClass(className: String) {
        classString = className.trim()
    }

    override fun getClass(): String = classString

    override fun addClass(className: String) {
        val clean = className.trim()
        if (clean.isEmpty() || hasClass(clean)) return
        classString = if (classString.isEmpty()) clean else "$classString $clean"
    }

    override fun removeClass(className: String) {
        val target = className.trim()
        if (target.isEmpty()) return
        classString = classString.split(Regex("\\s+")).filter { it.isNotEmpty() && it != target }.joinToString(" ")
    }

    override fun hasClass(className: String): Boolean {
        val target = className.trim()
        return target.isNotEmpty() && classString.split(Regex("\\s+")).any { it == target }
    }

    override fun setVisible(visible: Boolean) { visibleFlag = visible }
    override fun isVisible(): Boolean = visibleFlag
    override fun setEnabled(enabled: Boolean) { enabledFlag = enabled }
    override fun isEnabled(): Boolean = enabledFlag
    override fun setTooltipText(tooltip: String?) { tooltipValue = tooltip }
    override fun getTooltipText(): String? = tooltipValue
    override fun getBounds(): Rect = Rect(0, 0, naturalWidth, naturalHeight)
    override fun applyComputedStyle(style: ComputedStyle) { lastComputedStyle = style }
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}

    private val logger = NullLogger("genericui:media:headless")
    private val frameLock = KNodePlatformLock()
    private val frameSlots = arrayOfNulls<ImageBuffer>(3)
    private var ringWriteIndex = 0
    private var latestSlotIndex = -1
    private val frameVersionCounter = AtomicLong(0L)
    private val presentedFrameCounter = AtomicLong(0L)

    private var sourceUrl: String = ""
    private var durationSeconds: Double = 0.0
    private var currentTimeSeconds: Double = 0.0
    private var lastAnalyzerPushedSampleIndex: Int = 0
    private var playing: Boolean = false
    private var loopEnabled: Boolean = false
    private var playbackSpeed: Float = 1.0f
    private var volume: Float = 1.0f
    private var muted: Boolean = false
    private var resizeMode: VideoResizeMode = VideoResizeMode.FIT
    private var preloadMode: MediaPreloadMode = MediaPreloadMode.AUTO
    private var adaptivePreloadBufferingEnabled: Boolean = true
    private var antialiasing: Boolean = true
    private var internalSubtitlesEnabled: Boolean = true
    private var keepScreenOn: Boolean = true
    private var mediaReady: Boolean = false
    private var offscreenFrameCaptureEnabled: Boolean = false

    private var naturalWidth: Int = 0
    private var naturalHeight: Int = 0
    private var wavData: MediaWavData? = null
    private var mp4Metadata: MediaContainerMetadata? = null

    private val audioTracks = mutableListOf<MediaTrackInfo>()
    private var selectedAudioTrackId: String? = null
    private val subtitleTracks = mutableListOf<SubtitleTrackInfo>()
    private var selectedSubtitleTrackId: String? = null
    private val subtitleCuesByTrackId = linkedMapOf<String, List<SubtitleCue>>()

    private var attachedAnalyzer: AudioAnalyzer? = null
    private var activeReadable: KNodeReadable? = null
    private val activeReadableDisposables = mutableListOf<KNodeDisposable>()
    private var readableSourceGeneration: Long = 0L
    private var lastClockMark = TimeSource.Monotonic.markNow()
    private var advancingClock: Boolean = false
    private var lastTimeUpdateEmittedSec: Double = -1.0

    private var onTimeUpdateListener: ((Double) -> Unit)? = null
    private var onDurationChangedListener: ((Double) -> Unit)? = null
    private var onEndedListener: (() -> Unit)? = null
    private var onBufferingChangedListener: ((Boolean) -> Unit)? = null
    private var onErrorListener: ((String) -> Unit)? = null
    private var onPlayingStateChangedListener: ((Boolean) -> Unit)? = null
    private var onBufferingStateChangedListener: ((Boolean) -> Unit)? = null
    private var onBufferedRangesChangedListener: ((List<Pair<Double, Double>>) -> Unit)? = null
    private var onTracksChangedListener: (() -> Unit)? = null
    private var onMediaReadyListener: (() -> Unit)? = null
    private var onBeforeFramePresentListener: ((Long, Double) -> Unit)? = null

    private fun cancelActiveReadableStream() {
        readableSourceGeneration += 1L
        for (disp in activeReadableDisposables) {
            try { disp.dispose() } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed disposing readable listener:", t.message ?: t)
            }
        }
        activeReadableDisposables.clear()
        val prev = activeReadable
        activeReadable = null
        if (prev != null) {
            try { prev.close() } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                logger.warn("Failed closing readable stream:", t.message ?: t)
            }
        }
    }

    private fun resetSourceState(sourceLabel: String, seekOffsetSeconds: Double) {
        sourceUrl = sourceLabel
        playing = false
        mediaReady = false
        wavData = null
        mp4Metadata = null
        naturalWidth = 0
        naturalHeight = 0
        durationSeconds = 0.0
        currentTimeSeconds = seekOffsetSeconds.coerceAtLeast(0.0)
        lastAnalyzerPushedSampleIndex = 0
        lastTimeUpdateEmittedSec = -1.0
        audioTracks.clear()
        selectedAudioTrackId = null
        subtitleTracks.clear()
        selectedSubtitleTrackId = null
        subtitleCuesByTrackId.clear()
        clearFrameRing()
        lastClockMark = TimeSource.Monotonic.markNow()
    }

    private fun finalizeResolvedSourceBytes(
        sourceLabel: String,
        resolvedBytes: ByteArray?,
        effectiveOptions: MediaSourceOptions,
        reportUnsupportedDataUrl: Boolean
    ) {
        val durationOverrideSeconds = effectiveOptions.durationOverrideSeconds
        if (resolvedBytes != null) {
            val parsedWav = MediaWavDecoder.decode(resolvedBytes)
            if (parsedWav != null) {
                wavData = parsedWav
                durationSeconds = durationOverrideSeconds ?: parsedWav.durationSeconds
                audioTracks.add(
                    MediaTrackInfo(
                        id = "audio-0",
                        label = "PCM Audio",
                        language = "und",
                        codec = "pcm_${parsedWav.bitsPerSample}le",
                        channels = parsedWav.channels,
                        sampleRateHz = parsedWav.sampleRateHz,
                        isDefault = true,
                        isSelected = true
                    )
                )
                selectedAudioTrackId = "audio-0"
                mediaReady = true
            } else {
                val parsedMp4 = MediaMp4HeaderParser.parse(resolvedBytes)
                if (parsedMp4 != null) {
                    mp4Metadata = parsedMp4
                    naturalWidth = parsedMp4.naturalWidth
                    naturalHeight = parsedMp4.naturalHeight
                    durationSeconds = durationOverrideSeconds ?: parsedMp4.durationSeconds
                    audioTracks.addAll(parsedMp4.audioTracks)
                    selectedAudioTrackId = audioTracks.firstOrNull { it.isSelected }?.id
                    subtitleTracks.addAll(parsedMp4.subtitleTracks)
                    mediaReady = true
                } else {
                    if (durationOverrideSeconds != null) {
                        durationSeconds = durationOverrideSeconds
                        mediaReady = true
                    } else if (reportUnsupportedDataUrl) {
                        onErrorListener?.invoke("Unsupported data URL media container format")
                        return
                    }
                }
            }
        } else if (durationOverrideSeconds != null) {
            durationSeconds = durationOverrideSeconds
            mediaReady = true
        } else if (normalizeLocalMediaPath(sourceLabel) != null) {
            onErrorListener?.invoke("Media source file not found or unreadable: $sourceLabel")
            return
        }

        if (durationSeconds > 0.0) {
            currentTimeSeconds = currentTimeSeconds.coerceIn(0.0, durationSeconds)
        }
        lastAnalyzerPushedSampleIndex = timeToSampleIndex(currentTimeSeconds)
        if (offscreenFrameCaptureEnabled && naturalWidth > 0 && naturalHeight > 0) {
            renderAndPushFrame(currentTimeSeconds)
        }
        onDurationChangedListener?.invoke(durationSeconds)
        onTimeUpdateListener?.invoke(currentTimeSeconds)
        if (durationSeconds > 0.0) {
            onBufferedRangesChangedListener?.invoke(listOf(0.0 to durationSeconds))
        }
        onTracksChangedListener?.invoke()
        if (mediaReady) {
            onMediaReadyListener?.invoke()
        }
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        cancelActiveReadableStream()
        val resolved = MediaExtension.resolveMediaSource(url, options)
        val effectiveUrl = resolved.resolvedUrl.orEmpty()
        val effectiveOptions = resolved.options
        resetSourceState(url, effectiveOptions.seekOffsetSeconds)

        if (url.isBlank()) {
            onDurationChangedListener?.invoke(0.0)
            onTimeUpdateListener?.invoke(0.0)
            return
        }

        val resolvedBytes: ByteArray? = if (effectiveUrl.startsWith("data:", ignoreCase = true)) {
            DataUrlCodec.decodeBytes(effectiveUrl).also { decoded ->
                if (decoded == null) {
                    onErrorListener?.invoke("Failed to decode media data URL")
                }
            }
        } else if (effectiveUrl.isNotBlank()) {
            readLocalMediaFileBytes(effectiveUrl)
        } else {
            null
        }

        finalizeResolvedSourceBytes(
            sourceLabel = url,
            resolvedBytes = resolvedBytes,
            effectiveOptions = effectiveOptions,
            reportUnsupportedDataUrl = url.startsWith("data:", ignoreCase = true)
        )
    }

    override fun setSourceResource(resId: ResourceID, options: MediaSourceOptions) {
        cancelActiveReadableStream()
        val resolvedUrl = ResourceResolver.getUrl(resId)
        val sourceLabel = resolvedUrl.ifBlank { resId.canonicalRelativePath }
        val rawBytes = if (resId.type.isReadable) ResourceResolver.getBytes(resId) else null
        if (rawBytes != null) {
            resetSourceState(sourceLabel, options.seekOffsetSeconds)
            finalizeResolvedSourceBytes(
                sourceLabel = sourceLabel,
                resolvedBytes = rawBytes,
                effectiveOptions = options,
                reportUnsupportedDataUrl = false
            )
            return
        }
        if (resolvedUrl.isNotBlank() && (DataUrlCodec.isDataUrl(resolvedUrl) || normalizeLocalMediaPath(resolvedUrl) != null)) {
            setSource(resolvedUrl, options)
            return
        }
        val generation = ++readableSourceGeneration
        resetSourceState(sourceLabel, options.seekOffsetSeconds)
        options.durationOverrideSeconds?.let { dur ->
            durationSeconds = dur
            mediaReady = true
            onDurationChangedListener?.invoke(dur)
            onMediaReadyListener?.invoke()
        }
        GenericUiThreading.runOnLogicAsync {
            if (generation != readableSourceGeneration) return@runOnLogicAsync
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                if (generation != readableSourceGeneration) {
                    try { readable.close() } catch (t: Throwable) {
                        if (t is CancellationException || t is Error) throw t
                        logger.warn("Failed closing stale resource readable:", t.message ?: t)
                    }
                    return@runOnLogicAsync
                }
                consumeReadableStream(readable, generation, sourceLabel, options)
            } else if (resolvedUrl.isNotBlank()) {
                setSource(resolvedUrl, options)
            } else {
                onErrorListener?.invoke("Resource media payload unavailable: ${resId.canonicalRelativePath}")
            }
        }
    }

    override fun setSourceReadable(
        readable: KNodeReadable,
        mimeType: String?,
        contentLength: Long?,
        options: MediaSourceOptions
    ) {
        cancelActiveReadableStream()
        val generation = readableSourceGeneration
        val label = "genericui-stream://knode/$generation"
        resetSourceState(label, options.seekOffsetSeconds)
        options.durationOverrideSeconds?.let { dur ->
            durationSeconds = dur
            mediaReady = true
            onDurationChangedListener?.invoke(dur)
            onMediaReadyListener?.invoke()
        }
        consumeReadableStream(readable, generation, label, options)
    }

    private fun consumeReadableStream(
        readable: KNodeReadable,
        generation: Long,
        label: String,
        options: MediaSourceOptions
    ) {
        activeReadable = readable
        val chunks = mutableListOf<ByteArray>()
        var totalBytes = 0
        var completed = false

        fun finishWithBytes() {
            if (completed || generation != readableSourceGeneration) return
            completed = true
            val combined = ByteArray(totalBytes)
            var offset = 0
            for (part in chunks) {
                part.copyInto(combined, destinationOffset = offset)
                offset += part.size
            }
            chunks.clear()
            for (disp in activeReadableDisposables) {
                try { disp.dispose() } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    logger.warn("Failed disposing readable listener on completion:", t.message ?: t)
                }
            }
            activeReadableDisposables.clear()
            activeReadable = null
            finalizeResolvedSourceBytes(
                sourceLabel = label,
                resolvedBytes = combined,
                effectiveOptions = options,
                reportUnsupportedDataUrl = false
            )
        }

        activeReadableDisposables.add(
            readable.onEnd {
                finishWithBytes()
            }
        )
        activeReadableDisposables.add(
            readable.onClose {
                if (!completed && totalBytes > 0) {
                    finishWithBytes()
                }
            }
        )
        activeReadableDisposables.add(
            readable.onError { err ->
                if (completed || generation != readableSourceGeneration) return@onError
                completed = true
                chunks.clear()
                onErrorListener?.invoke(err.message ?: "Stream read error")
            }
        )
        activeReadableDisposables.add(
            readable.onData { buf ->
                if (completed || generation != readableSourceGeneration) return@onData
                val bytes = buf.toByteArray()
                if (bytes.isNotEmpty()) {
                    chunks.add(bytes)
                    totalBytes += bytes.size
                }
            }
        )
        if (!completed && readable.isEnded) {
            finishWithBytes()
            return
        }
        try {
            readable.resume()
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            logger.warn("Failed resuming readable stream:", t.message ?: t)
        }
    }

    override fun updateDurationOverride(durationSeconds: Double) {
        if (durationSeconds.isFinite() && durationSeconds > 0.0 && this.durationSeconds != durationSeconds) {
            this.durationSeconds = durationSeconds
            onDurationChangedListener?.invoke(durationSeconds)
            onBufferedRangesChangedListener?.invoke(getBufferedRanges())
        }
    }

    override fun play() {
        advanceFromClock()
        if (durationSeconds > 0.0 && currentTimeSeconds >= durationSeconds) {
            currentTimeSeconds = 0.0
            lastAnalyzerPushedSampleIndex = 0
            lastTimeUpdateEmittedSec = -1.0
        }
        playing = true
        pushInitialWavWindowToAnalyzer()
        if (offscreenFrameCaptureEnabled && naturalWidth > 0 && naturalHeight > 0) {
            renderAndPushFrame(currentTimeSeconds)
        }
        lastClockMark = TimeSource.Monotonic.markNow()
        onPlayingStateChangedListener?.invoke(true)
    }

    override fun pause() {
        advanceFromClock()
        playing = false
        lastClockMark = TimeSource.Monotonic.markNow()
        onPlayingStateChangedListener?.invoke(false)
    }

    override fun stop() {
        playing = false
        currentTimeSeconds = 0.0
        lastAnalyzerPushedSampleIndex = 0
        lastTimeUpdateEmittedSec = -1.0
        lastClockMark = TimeSource.Monotonic.markNow()
        if (offscreenFrameCaptureEnabled && naturalWidth > 0 && naturalHeight > 0) {
            renderAndPushFrame(0.0)
        }
        onPlayingStateChangedListener?.invoke(false)
        onTimeUpdateListener?.invoke(0.0)
    }

    override fun seekTo(seconds: Double) {
        val clamped = if (durationSeconds > 0.0) {
            seconds.coerceIn(0.0, durationSeconds)
        } else {
            seconds.coerceAtLeast(0.0)
        }
        currentTimeSeconds = clamped
        lastAnalyzerPushedSampleIndex = timeToSampleIndex(clamped)
        lastTimeUpdateEmittedSec = -1.0
        pushInitialWavWindowToAnalyzer()
        if (offscreenFrameCaptureEnabled && naturalWidth > 0 && naturalHeight > 0) {
            renderAndPushFrame(currentTimeSeconds)
        }
        lastClockMark = TimeSource.Monotonic.markNow()
        onTimeUpdateListener?.invoke(currentTimeSeconds)
    }

    override fun getCurrentTimeSeconds(): Double {
        advanceFromClock()
        return currentTimeSeconds
    }

    override fun getDurationSeconds(): Double = durationSeconds

    override fun isPlaying(): Boolean {
        advanceFromClock()
        return playing
    }

    override fun setPlaybackSpeed(speed: Float) {
        advanceFromClock()
        playbackSpeed = speed.coerceIn(0.1f, 8.0f)
    }

    override fun getPlaybackSpeed(): Float = playbackSpeed

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 2f)
    }

    override fun getVolume(): Float = volume

    override fun setMuted(muted: Boolean) {
        this.muted = muted
    }

    override fun isMuted(): Boolean = muted

    override fun setResizeMode(mode: VideoResizeMode) {
        resizeMode = mode
    }

    override fun getResizeMode(): VideoResizeMode = resizeMode

    override fun setLoop(loop: Boolean) {
        loopEnabled = loop
    }

    override fun isLoop(): Boolean = loopEnabled

    override fun getAudioTracks(): List<MediaTrackInfo> = audioTracks.toList()

    override fun selectAudioTrack(trackId: String): Boolean {
        val requestedIdx = if (trackId.startsWith("index:")) trackId.removePrefix("index:").toIntOrNull() else null
        var matched = false
        for (i in audioTracks.indices) {
            val item = audioTracks[i]
            val match = item.id == trackId || (requestedIdx != null && i == requestedIdx)
            if (match) {
                matched = true
                selectedAudioTrackId = item.id
            }
            audioTracks[i] = item.copy(isSelected = match)
        }
        if (matched) {
            onTracksChangedListener?.invoke()
        }
        return matched
    }

    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = subtitleTracks.toList()

    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {
        val id = "sub-${subtitleTracks.size}"
        val lower = vttOrSrtUrl.lowercase()
        val format = if (lower.contains(".srt")) "srt" else "vtt"
        val selectNow = internalSubtitlesEnabled && selectedSubtitleTrackId == null
        if (selectNow) {
            selectedSubtitleTrackId = id
        }
        subtitleTracks.add(
            SubtitleTrackInfo(
                id = id,
                label = label,
                language = language,
                format = format,
                externalUrl = vttOrSrtUrl,
                isSelected = selectNow
            )
        )
        val rawText = if (vttOrSrtUrl.startsWith("data:", ignoreCase = true)) {
            DataUrlCodec.decodeUtf8Text(vttOrSrtUrl)
        } else {
            readLocalMediaFileBytes(vttOrSrtUrl)?.decodeToString()
        }
        if (!rawText.isNullOrBlank()) {
            subtitleCuesByTrackId[id] = WebVttSrtParser.parse(rawText)
        }
        onTracksChangedListener?.invoke()
    }

    override fun selectSubtitleTrack(trackId: String?): Boolean {
        if (trackId == null) {
            selectedSubtitleTrackId = null
            for (i in subtitleTracks.indices) {
                subtitleTracks[i] = subtitleTracks[i].copy(isSelected = false)
            }
            onTracksChangedListener?.invoke()
            return true
        }
        val requestedIdx = if (trackId.startsWith("index:")) trackId.removePrefix("index:").toIntOrNull() else null
        var matched = false
        for (i in subtitleTracks.indices) {
            val item = subtitleTracks[i]
            val match = item.id == trackId || (requestedIdx != null && i == requestedIdx)
            if (match) {
                matched = true
                selectedSubtitleTrackId = item.id
            }
            subtitleTracks[i] = item.copy(isSelected = match)
        }
        if (matched) {
            onTracksChangedListener?.invoke()
        }
        return matched
    }

    fun getSubtitleCues(trackId: String? = selectedSubtitleTrackId): List<SubtitleCue> =
        if (trackId != null) subtitleCuesByTrackId[trackId].orEmpty() else emptyList()

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        if (analyzer != null && playing) {
            pushInitialWavWindowToAnalyzer()
        }
    }

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {
        onTimeUpdateListener = listener
    }

    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) {
        onDurationChangedListener = listener
    }

    override fun setOnEnded(listener: (() -> Unit)?) {
        onEndedListener = listener
    }

    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) {
        onBufferingChangedListener = listener
    }

    override fun setOnError(listener: ((String) -> Unit)?) {
        onErrorListener = listener
    }

    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) {
        onPlayingStateChangedListener = listener
    }

    override fun setOnBufferingStateChanged(listener: ((Boolean) -> Unit)?) {
        onBufferingStateChangedListener = listener
    }

    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        onBufferedRangesChangedListener = listener
    }

    override fun setOnTracksChanged(listener: (() -> Unit)?) {
        onTracksChangedListener = listener
    }

    override fun setPreloadMode(mode: MediaPreloadMode) {
        preloadMode = mode
    }

    override fun getPreloadMode(): MediaPreloadMode = preloadMode

    override fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) {
        adaptivePreloadBufferingEnabled = enabled
    }

    override fun isAdaptivePreloadBufferingEnabled(): Boolean = adaptivePreloadBufferingEnabled

    override fun getBufferedRanges(): List<Pair<Double, Double>> =
        if (durationSeconds > 0.0) listOf(0.0 to durationSeconds) else emptyList()

    override fun setAntialiasing(antialiasing: Boolean) {
        this.antialiasing = antialiasing
    }

    override fun isAntialiasing(): Boolean = antialiasing

    override fun setOnMediaReady(listener: (() -> Unit)?) {
        onMediaReadyListener = listener
    }

    override fun isMediaReady(): Boolean = mediaReady

    override fun getPresentedFrameCount(): Long = presentedFrameCounter.load()

    override fun setOnBeforeFramePresent(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentListener = listener
    }

    override fun setInternalSubtitlesEnabled(enabled: Boolean) {
        internalSubtitlesEnabled = enabled
    }

    override fun isInternalSubtitlesEnabled(): Boolean = internalSubtitlesEnabled

    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        this.keepScreenOn = keepScreenOn
    }

    override fun isKeepScreenOn(): Boolean = keepScreenOn

    override fun enableOffscreenFrameCapture(enabled: Boolean) {
        offscreenFrameCaptureEnabled = enabled
        if (enabled && mediaReady && naturalWidth > 0 && naturalHeight > 0 && latestSlotIndex < 0) {
            renderAndPushFrame(currentTimeSeconds)
        }
    }

    override fun copyLatestVideoFrame(): ImageBuffer? {
        advanceFromClock()
        return withFrameLock {
            val slot = if (latestSlotIndex >= 0) frameSlots[latestSlotIndex] else null
            slot?.let {
                ImageBuffer(
                    width = it.width,
                    height = it.height,
                    pixelFormat = it.pixelFormat,
                    colorSpace = it.colorSpace,
                    bytes = it.bytes.copyOf()
                )
            }
        }
    }

    override val videoFrameVersion: Long
        get() = frameVersionCounter.load()

    override fun getNaturalVideoWidth(): Int = naturalWidth

    override fun getNaturalVideoHeight(): Int = naturalHeight

    override fun stepHeadlessPlaybackIfNeeded(deltaSeconds: Double) {
        if (!playing || advancingClock || deltaSeconds <= 0.0) return
        val wallElapsed = lastClockMark.elapsedNow().inWholeNanoseconds / 1_000_000_000.0
        lastClockMark = TimeSource.Monotonic.markNow()
        advancingClock = true
        try {
            if (wallElapsed >= 0.002) {
                advancePlaybackByDelta(wallElapsed)
            } else {
                advancePlaybackByDelta(deltaSeconds)
            }
        } finally {
            advancingClock = false
        }
    }

    override fun dispose() {
        cancelActiveReadableStream()
        playing = false
        lastTimeUpdateEmittedSec = -1.0
        attachedAnalyzer = null
        clearFrameRing()
        onTimeUpdateListener = null
        onDurationChangedListener = null
        onEndedListener = null
        onBufferingChangedListener = null
        onErrorListener = null
        onPlayingStateChangedListener = null
        onBufferingStateChangedListener = null
        onBufferedRangesChangedListener = null
        onTracksChangedListener = null
        onMediaReadyListener = null
        onBeforeFramePresentListener = null
    }

    private fun advanceFromClock() {
        if (!playing || advancingClock) return
        val elapsedSec = lastClockMark.elapsedNow().inWholeNanoseconds / 1_000_000_000.0
        if (elapsedSec <= 0.0001) return
        lastClockMark = TimeSource.Monotonic.markNow()
        advancingClock = true
        try {
            advancePlaybackByDelta(elapsedSec)
        } finally {
            advancingClock = false
        }
    }

    private fun advancePlaybackByDelta(deltaSeconds: Double) {
        if (!playing || deltaSeconds <= 0.0) return
        val next = currentTimeSeconds + deltaSeconds * playbackSpeed.toDouble()
        if (durationSeconds > 0.0 && next >= durationSeconds) {
            if (loopEnabled) {
                currentTimeSeconds = next % durationSeconds
                lastAnalyzerPushedSampleIndex = timeToSampleIndex(currentTimeSeconds)
                pushInitialWavWindowToAnalyzer()
                if (offscreenFrameCaptureEnabled && naturalWidth > 0 && naturalHeight > 0) {
                    renderAndPushFrame(currentTimeSeconds)
                }
                lastTimeUpdateEmittedSec = currentTimeSeconds
                onTimeUpdateListener?.invoke(currentTimeSeconds)
            } else {
                currentTimeSeconds = durationSeconds
                playing = false
                pushWavRangeToAnalyzer(lastAnalyzerPushedSampleIndex, timeToSampleIndex(currentTimeSeconds))
                lastAnalyzerPushedSampleIndex = timeToSampleIndex(currentTimeSeconds)
                if (offscreenFrameCaptureEnabled && naturalWidth > 0 && naturalHeight > 0) {
                    renderAndPushFrame(currentTimeSeconds)
                }
                lastTimeUpdateEmittedSec = currentTimeSeconds
                onTimeUpdateListener?.invoke(currentTimeSeconds)
                onPlayingStateChangedListener?.invoke(false)
                onEndedListener?.invoke()
            }
            return
        }
        currentTimeSeconds = next
        val nextSampleIndex = timeToSampleIndex(currentTimeSeconds)
        if (nextSampleIndex > lastAnalyzerPushedSampleIndex) {
            pushWavRangeToAnalyzer(lastAnalyzerPushedSampleIndex, nextSampleIndex)
            lastAnalyzerPushedSampleIndex = nextSampleIndex
        }
        if (offscreenFrameCaptureEnabled && naturalWidth > 0 && naturalHeight > 0) {
            renderAndPushFrame(currentTimeSeconds)
        }
        if (lastTimeUpdateEmittedSec < 0.0 || abs(currentTimeSeconds - lastTimeUpdateEmittedSec) >= 0.05) {
            lastTimeUpdateEmittedSec = currentTimeSeconds
            onTimeUpdateListener?.invoke(currentTimeSeconds)
        }
    }

    private fun timeToSampleIndex(timeSec: Double): Int {
        val wav = wavData ?: return 0
        if (wav.monoSamples.isEmpty()) return 0
        return (timeSec * wav.sampleRateHz.toDouble()).toInt().coerceIn(0, wav.monoSamples.size)
    }

    private fun pushInitialWavWindowToAnalyzer() {
        val analyzer = attachedAnalyzer ?: return
        val wav = wavData ?: return
        if (wav.monoSamples.isEmpty()) return
        val center = timeToSampleIndex(currentTimeSeconds).coerceIn(0, wav.monoSamples.size - 1)
        val windowSize = analyzer.fftSize.coerceAtLeast(256).coerceAtMost(wav.monoSamples.size)
        val start = (center).coerceAtMost((wav.monoSamples.size - windowSize).coerceAtLeast(0))
        val end = (start + windowSize).coerceAtMost(wav.monoSamples.size)
        pushWavRangeToAnalyzer(start, end)
    }

    private fun pushWavRangeToAnalyzer(startIndex: Int, endIndex: Int) {
        val analyzer = attachedAnalyzer ?: return
        val wav = wavData ?: return
        val samples = wav.monoSamples
        if (samples.isEmpty()) return
        val clampedStart = startIndex.coerceIn(0, samples.size)
        val clampedEnd = endIndex.coerceIn(clampedStart, samples.size)
        val count = clampedEnd - clampedStart
        if (count <= 0) return

        val gain = if (muted) 0f else volume.coerceIn(0f, 2f)
        val chunk = FloatArray(count)
        for (i in 0 until count) {
            chunk[i] = (samples[clampedStart + i] * gain).coerceIn(-1f, 1f)
        }
        analyzer.pushPcmSamples(chunk, channels = 1)
    }

    private fun renderAndPushFrame(timeSec: Double) {
        val width = naturalWidth.coerceAtLeast(1)
        val height = naturalHeight.coerceAtLeast(1)
        val frameIndex = presentedFrameCounter.addAndFetch(1L)
        val progress = if (durationSeconds > 0.0) {
            (timeSec / durationSeconds).coerceIn(0.0, 1.0)
        } else {
            ((timeSec * 0.25) % 1.0).coerceIn(0.0, 1.0)
        }
        val phaseShift = ((timeSec * 48.0).roundToInt() + frameIndex.toInt() * 7) and 0xFF
        val markerX = ((progress * (width - 1).coerceAtLeast(1))).roundToInt().coerceIn(0, width - 1)
        val markerHalfWidth = (width / 24).coerceAtLeast(3)

        withFrameLock {
            val existing = frameSlots[ringWriteIndex]
            val slot = if (existing != null && existing.width == width && existing.height == height) {
                existing
            } else {
                ImageBuffer(
                    width = width,
                    height = height,
                    pixelFormat = PixelFormat.RGBA_8888,
                    colorSpace = ImageColorSpace.SRGB
                ).also { frameSlots[ringWriteIndex] = it }
            }
            val bytes = slot.bytes
            for (y in 0 until height) {
                val rowBase = (y * width) shl 2
                val yNorm = (y * 255) / height
                for (x in 0 until width) {
                    val idx = rowBase + (x shl 2)
                    val dx = abs(x - markerX)
                    if (dx <= markerHalfWidth) {
                        bytes[idx] = 240.toByte()
                        bytes[idx + 1] = 210.toByte()
                        bytes[idx + 2] = 64.toByte()
                    } else {
                        val band = ((x * 255) / width + phaseShift) and 0xFF
                        val r = ((band * 3 + yNorm) ushr 2).coerceIn(24, 245)
                        val g = ((255 - band + ((frameIndex.toInt() * 19) and 0xFF)) ushr 1).coerceIn(24, 235)
                        val b = ((yNorm + ((phaseShift * 2) and 0xFF)) ushr 1).coerceIn(32, 240)
                        bytes[idx] = r.toByte()
                        bytes[idx + 1] = g.toByte()
                        bytes[idx + 2] = b.toByte()
                    }
                    bytes[idx + 3] = 255.toByte()
                }
            }
            latestSlotIndex = ringWriteIndex
            ringWriteIndex = (ringWriteIndex + 1) % frameSlots.size
        }
        frameVersionCounter.addAndFetch(1L)
        onBeforeFramePresentListener?.invoke(frameIndex, (timeSec * 1000.0).coerceAtLeast(0.0))
    }

    private fun clearFrameRing() {
        withFrameLock {
            for (i in frameSlots.indices) {
                frameSlots[i] = null
            }
            ringWriteIndex = 0
            latestSlotIndex = -1
        }
    }

    private inline fun <T> withFrameLock(block: () -> T): T = frameLock.withLock(block)
}

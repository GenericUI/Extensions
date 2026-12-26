package com.nexustools.genericui.component.media

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.event.KeyShortcut
import com.nexustools.genericui.event.KeyShortcutBinding
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.readLocalMediaFileBytes
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.system.ScreenWakeLockManager
import com.nexustools.genericui.system.WakeLockHandle
import com.nexustools.genericui.system.WakeLockKind
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume

/**
 * Hardware-accelerated cross-platform video player component.
 *
 * On desktop backends (`:windows`, `:macos`, `:gtk`, `:kde`), powered by `:desktop`'s VLC video playback,
 * HDR10/HLG/Dolby Vision tone-mapping (using Vulkan shaders as primary and OpenGL ES shaders as fallback),
 * and hardware/software decoding engine (`DesktopVlcVideoPlayerImpl`).
 */
open class VideoPlayer(
    sourceUrl: String? = null
) : AbstractComponent(), Player, FramePresentTarget, IntrinsicSizeProvider {
    private data class PendingReadableSource(
        val readable: KNodeReadable,
        val mimeType: String?,
        val contentLength: Long?
    )

    constructor(sourceResId: ResourceID) : this(sourceUrl = null) {
        setSource(sourceResId)
    }

    final override var sourceUrl: String? = sourceUrl
        private set

    final override var sourceResourceId: ResourceID? = null
        private set

    private var pendingReadableSource: PendingReadableSource? = null
    private var sourceOptionsState: MediaSourceOptions = MediaSourceOptions()

    private var fallbackPresentedFrameCount: Long = 0L
    private val beforeFramePresentListeners = mutableListOf<(Long, Double) -> Unit>()
    private var lastNotifiedBeforePresentFrame: Long = -1L

    override val presentedFrameCount: Long
        get() = maxOf(
            fallbackPresentedFrameCount,
            typedNative<VideoPlayerNativeImpl<*>>()?.getPresentedFrameCount() ?: 0L
        )

    override fun addBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        if (listener !in beforeFramePresentListeners) {
            beforeFramePresentListeners.add(listener)
        }
    }

    override fun removeBeforeFramePresentListener(listener: (frameIndex: Long, timestampMs: Double) -> Unit) {
        beforeFramePresentListeners.remove(listener)
    }

    internal fun notifyBeforeFramePresent(
        frameIndex: Long,
        timestampMs: Double = (currentTimeSeconds * 1000.0).coerceAtLeast(0.0)
    ) {
        if (frameIndex > fallbackPresentedFrameCount) {
            fallbackPresentedFrameCount = frameIndex
        }
        if (frameIndex == lastNotifiedBeforePresentFrame) return
        lastNotifiedBeforePresentFrame = frameIndex
        if (beforeFramePresentListeners.isNotEmpty()) {
            for (listener in beforeFramePresentListeners.toList()) {
                listener(frameIndex, timestampMs)
            }
        }
    }

    final override var seekOffsetSeconds: Double = 0.0
        private set

    final override var durationOverrideSeconds: Double? = null
        private set

    private var nativeReportedDurationSeconds: Double = 0.0
    private var playingFallbackState: Boolean = false
    private val fallbackAudioTracks = mutableListOf<MediaTrackInfo>()
    private val fallbackSubtitleTracks = mutableListOf<SubtitleTrackInfo>()
    private var selectedAudioTrackIdState: String? = null
    private var selectedSubtitleTrackIdState: String? = null
    private var subtitlesExplicitlyDisabled: Boolean = false
    private var directSubtitleCues: List<SubtitleCue> = emptyList()
    private val subtitleCuesByTrackId = linkedMapOf<String, List<SubtitleCue>>()

    internal val stateChangeObservers = mutableListOf<() -> Unit>()

    override var volume: Float = 1.0f
        set(value) {
            field = value.coerceIn(0f, 2f)
            val v = field
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setVolume(v) }
            notifyStateChangeObservers()
        }

    override var isMuted: Boolean = false
        set(value) {
            field = value
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setMuted(value) }
            notifyStateChangeObservers()
        }

    override var playbackSpeed: Float = 1.0f
        set(value) {
            field = value.coerceIn(0.1f, 8.0f)
            val v = field
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setPlaybackSpeed(v) }
            notifyStateChangeObservers()
        }

    var resizeMode: VideoResizeMode = VideoResizeMode.FIT
        set(value) {
            field = value
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setResizeMode(value) }
            notifyStateChangeObservers()
        }

    override var preloadMode: MediaPreloadMode = MediaPreloadMode.AUTO
        set(value) {
            field = value
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setPreloadMode(value) }
            notifyStateChangeObservers()
        }

    override var adaptivePreloadBufferingEnabled: Boolean = true
        set(value) {
            field = value
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setAdaptivePreloadBufferingEnabled(value) }
            notifyStateChangeObservers()
        }

    private var wakeLockHandle: WakeLockHandle? = null
    private var playerDisposed: Boolean = false

    override val isDisposed: Boolean
        get() = playerDisposed || super<AbstractComponent>.isDisposed

    /**
     * Prevents the display from dimming/turning off, inhibits the system screensaver,
     * and prevents OS idle sleep while this player is actively playing media.
     * Enabled (`true`) by default across all supported backends.
     */
    override var keepScreenOn: Boolean = true
        set(value) {
            field = value
            setAttribute("data-keep-screen-on", value.toString())
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setKeepScreenOn(value) }
            syncScreenWakeLockState()
            notifyStateChangeObservers()
        }

    /**
     * Enables smooth bilinear/bicubic antialiasing and high-quality video frame scaling.
     * Enabled (`true`) by default across all backends.
     */
    var antialiasing: Boolean = true
        set(value) {
            field = value
            setAttribute("data-antialiasing", value.toString())
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setAntialiasing(value) }
            notifyStateChangeObservers()
        }

    private var internalSubtitlesEnabledState: Boolean = true
    private var explicitOffscreenFrameCaptureState: Boolean? = null
    private var mediaReadyFallbackState: Boolean = false
    private val mediaReadyWaiters = mutableListOf<() -> Unit>()

    var loop: Boolean = false
        set(value) {
            field = value
            setAttribute("data-loop", value.toString())
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setLoop(value) }
            notifyStateChangeObservers()
        }

    val naturalWidth: Int
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.getNaturalVideoWidth() ?: 0

    val naturalHeight: Int
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.getNaturalVideoHeight() ?: 0

    override val intrinsicWidth: Int
        get() = naturalWidth

    override val intrinsicHeight: Int
        get() = naturalHeight

    val videoFrameVersion: Long
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.videoFrameVersion ?: 0L

    fun enableOffscreenFrameCapture(enabled: Boolean) {
        explicitOffscreenFrameCaptureState = enabled
        writeToNativeUi<VideoPlayerNativeImpl<*>> { it.enableOffscreenFrameCapture(enabled) }
        notifyStateChangeObservers()
    }

    fun copyLatestVideoFrame(): ImageBuffer? =
        typedNative<VideoPlayerNativeImpl<*>>()?.copyLatestVideoFrame()

    override val isMediaReady: Boolean
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.isMediaReady() == true || mediaReadyFallbackState

    override var onMediaReady: (() -> Unit)? = null

    var keyboardShortcutsEnabled: Boolean = true
    var keyboardSeekStepSeconds: Double = DEFAULT_KEYBOARD_SEEK_STEP_SECONDS
    var keyboardVolumeStep: Float = DEFAULT_KEYBOARD_VOLUME_STEP
    var shortcutHandler: VideoPlayerShortcutHandler? = null
    var builtInShortcutsSuppressionProvider: (() -> Boolean)? = null

    init {
        setAttribute("data-antialiasing", antialiasing.toString())
        setAttribute("data-keep-screen-on", keepScreenOn.toString())
        setAttribute("data-internal-subtitles-enabled", internalSubtitlesEnabledState.toString())
        setAttribute("data-loop", loop.toString())
        addFullscreenListener {
            notifyStateChangeObservers()
        }
        registerDefaultKeyboardShortcuts()
    }

    private fun syncScreenWakeLockState() {
        val active = !playerDisposed && keepScreenOn && isPlaying
        if (active) {
            if (wakeLockHandle == null) {
                wakeLockHandle = ScreenWakeLockManager.acquire(
                    reason = "GenericUI Video Playback",
                    kind = WakeLockKind.SCREEN_BRIGHT
                )
            }
        } else {
            wakeLockHandle?.dispose()
            wakeLockHandle = null
        }
    }

    internal fun notifyMediaReady() {
        val wasReady = mediaReadyFallbackState
        mediaReadyFallbackState = true
        val waiters = mediaReadyWaiters.toList()
        mediaReadyWaiters.clear()
        for (waiter in waiters) {
            waiter.invoke()
        }
        if (!wasReady) {
            onMediaReady?.invoke()
            notifyStateChangeObservers()
        }
    }

    /**
     * Suspends until the first frame / media metadata for the current [sourceUrl] is ready to play,
     * or until [timeoutMs] elapses. Returns `true` if media is ready.
     */
    override suspend fun awaitMediaReady(timeoutMs: Long): Boolean {
        if (isMediaReady) return true
        val result = withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) {
            if (isMediaReady) return@withTimeoutOrNull true
            suspendCancellableCoroutine { cont ->
                if (isMediaReady) {
                    if (cont.isActive) cont.resume(true)
                    return@suspendCancellableCoroutine
                }
                lateinit var waiter: () -> Unit
                waiter = {
                    mediaReadyWaiters.remove(waiter)
                    if (cont.isActive) {
                        cont.resume(true)
                    }
                }
                mediaReadyWaiters.add(waiter)
                cont.invokeOnCancellation {
                    mediaReadyWaiters.remove(waiter)
                }
            }
        }
        return result ?: isMediaReady
    }

    private var bufferingFallbackState: Boolean = false
    private var lastNativeBufferingState: Boolean? = null
    @Volatile
    private var sourceEpoch: Long = 0L

    override val isBuffering: Boolean
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.isBuffering() ?: bufferingFallbackState

    final override var bufferedRanges: List<Pair<Double, Double>> = emptyList()
        get() {
            if (field.isNotEmpty()) return field
            return typedNative<VideoPlayerNativeImpl<*>>()?.getBufferedRanges().orEmpty()
        }
        private set

    override val bufferedEndSeconds: Double
        get() = bufferedRanges.maxOfOrNull { it.second } ?: 0.0

    override val estimatedNetworkSpeedRatio: Double
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.getEstimatedNetworkSpeedRatio() ?: 1.0

    override fun getRequiredSafeBufferSeconds(): Double =
        typedNative<VideoPlayerNativeImpl<*>>()?.getRequiredSafeBufferSeconds() ?: 0.0

    override val currentTimeSeconds: Double
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.getCurrentTimeSeconds() ?: seekOffsetSeconds

    override val durationSeconds: Double
        get() = durationOverrideSeconds
            ?: typedNative<VideoPlayerNativeImpl<*>>()?.getDurationSeconds()?.takeIf { it > 0.0 }
            ?: nativeReportedDurationSeconds

    override val isPlaying: Boolean
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.isPlaying() ?: playingFallbackState

    override var onTimeUpdate: ((Double) -> Unit)? = null
    override var onDurationChanged: ((Double) -> Unit)? = null
    override var onEnded: (() -> Unit)? = null
    override var onBufferingChanged: ((Boolean) -> Unit)? = null
    override var onError: ((String) -> Unit)? = null

    override var onPlayingStateChanged: ((Boolean) -> Unit)? = null
    var onBufferingStateChanged: ((Boolean) -> Unit)? = null
    override var onBufferedRangesChanged: ((List<Pair<Double, Double>>) -> Unit)? = null
    var onTracksChanged: (() -> Unit)? = null

    private var attachedAnalyzer: AudioAnalyzer? = null

    fun addStateChangeObserver(observer: () -> Unit): Disposable {
        if (observer !in stateChangeObservers) {
            stateChangeObservers.add(observer)
        }
        return object : Disposable {
            override var isDisposed: Boolean = false
                private set

            override fun dispose() {
                if (isDisposed) return
                isDisposed = true
                removeStateChangeObserver(observer)
            }
        }
    }

    fun removeStateChangeObserver(observer: () -> Unit) {
        stateChangeObservers.remove(observer)
    }

    fun notifyStateChangeObservers() {
        for (observer in stateChangeObservers.toList()) {
            observer.invoke()
        }
    }

    private fun resetBufferingState(notifyIfWasBuffering: Boolean) {
        val wasBuffering = bufferingFallbackState || lastNativeBufferingState == true || isBuffering
        bufferingFallbackState = false
        lastNativeBufferingState = null
        if (notifyIfWasBuffering && wasBuffering && !isDisposed) {
            onBufferingChanged?.invoke(false)
            onBufferingStateChanged?.invoke(false)
        }
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        val coercedSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        val normalizedOptions = options.copy(seekOffsetSeconds = coercedSeek)
        sourceEpoch++
        this.sourceUrl = url
        this.sourceResourceId = null
        this.pendingReadableSource = null
        this.sourceOptionsState = normalizedOptions
        this.seekOffsetSeconds = coercedSeek
        this.durationOverrideSeconds = options.durationOverrideSeconds
        this.mediaReadyFallbackState = false
        resetBufferingState(notifyIfWasBuffering = true)
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        if (impl != null) {
            impl.setSource(url, normalizedOptions)
            if (impl.isMediaReady()) {
                notifyMediaReady()
            }
        } else {
            val durOverride = options.durationOverrideSeconds
            if (durOverride != null) {
                nativeReportedDurationSeconds = durOverride
                onDurationChanged?.invoke(durOverride)
            }
            if (url.isNotBlank()) {
                notifyMediaReady()
            }
        }
        syncScreenWakeLockState()
        notifyStateChangeObservers()
    }

    override fun setSource(resId: ResourceID, options: MediaSourceOptions) {
        val coercedSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        val normalizedOptions = options.copy(seekOffsetSeconds = coercedSeek)
        sourceEpoch++
        this.sourceResourceId = resId
        this.pendingReadableSource = null
        this.sourceUrl = ResourceResolver.getUrl(resId).ifBlank { resId.canonicalRelativePath }
        this.sourceOptionsState = normalizedOptions
        this.seekOffsetSeconds = coercedSeek
        this.durationOverrideSeconds = options.durationOverrideSeconds
        this.mediaReadyFallbackState = false
        resetBufferingState(notifyIfWasBuffering = true)
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        if (impl != null) {
            impl.setSourceResource(resId, normalizedOptions)
            if (impl.isMediaReady()) {
                notifyMediaReady()
            }
        } else {
            val durOverride = options.durationOverrideSeconds
            if (durOverride != null) {
                nativeReportedDurationSeconds = durOverride
                onDurationChanged?.invoke(durOverride)
            }
            notifyMediaReady()
        }
        syncScreenWakeLockState()
        notifyStateChangeObservers()
    }

    override fun setSource(
        readable: KNodeReadable,
        mimeType: String?,
        contentLength: Long?,
        options: MediaSourceOptions
    ) {
        val coercedSeek = options.seekOffsetSeconds.coerceAtLeast(0.0)
        val normalizedOptions = options.copy(seekOffsetSeconds = coercedSeek)
        sourceEpoch++
        this.sourceResourceId = null
        this.sourceUrl = null
        this.pendingReadableSource = PendingReadableSource(readable, mimeType, contentLength)
        this.sourceOptionsState = normalizedOptions
        this.seekOffsetSeconds = coercedSeek
        this.durationOverrideSeconds = options.durationOverrideSeconds
        this.mediaReadyFallbackState = false
        resetBufferingState(notifyIfWasBuffering = true)
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        if (impl != null) {
            this.pendingReadableSource = null
            impl.setSourceReadable(readable, mimeType, contentLength, normalizedOptions)
            if (impl.isMediaReady()) {
                notifyMediaReady()
            }
        } else {
            val durOverride = options.durationOverrideSeconds
            if (durOverride != null) {
                nativeReportedDurationSeconds = durOverride
                onDurationChanged?.invoke(durOverride)
            }
            notifyMediaReady()
        }
        syncScreenWakeLockState()
        notifyStateChangeObservers()
    }

    override fun play() {
        playingFallbackState = true
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        if (impl != null) {
            impl.play()
        } else {
            onPlayingStateChanged?.invoke(true)
        }
        syncScreenWakeLockState()
        notifyStateChangeObservers()
    }

    override fun pause() {
        playingFallbackState = false
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        if (impl != null) {
            impl.pause()
        } else {
            onPlayingStateChanged?.invoke(false)
        }
        resetBufferingState(notifyIfWasBuffering = true)
        syncScreenWakeLockState()
        notifyStateChangeObservers()
    }

    override fun togglePlayPause() {
        if (isPlaying) {
            pause()
        } else {
            play()
        }
    }

    override fun stop() {
        playingFallbackState = false
        seekOffsetSeconds = 0.0
        sourceEpoch++
        resetBufferingState(notifyIfWasBuffering = true)
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        if (impl != null) {
            impl.stop()
        } else {
            onPlayingStateChanged?.invoke(false)
            onTimeUpdate?.invoke(0.0)
        }
        syncScreenWakeLockState()
        notifyStateChangeObservers()
    }

    override fun seekTo(seconds: Double) {
        val dur = durationSeconds
        val clamped = if (dur > 0.0) seconds.coerceIn(0.0, dur) else seconds.coerceAtLeast(0.0)
        seekOffsetSeconds = clamped
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        if (impl != null) {
            impl.seekTo(clamped)
        } else {
            onTimeUpdate?.invoke(clamped)
        }
        notifyStateChangeObservers()
    }

    override fun skipDelta(deltaSeconds: Double) {
        seekTo(currentTimeSeconds + deltaSeconds)
    }

    override fun setBufferingState(buffering: Boolean) {
        bufferingFallbackState = buffering
        onBufferingChanged?.invoke(buffering)
        onBufferingStateChanged?.invoke(buffering)
        notifyStateChangeObservers()
    }

    override fun updateBufferedRanges(ranges: List<Pair<Double, Double>>) {
        bufferedRanges = ranges.toList()
        onBufferedRangesChanged?.invoke(bufferedRanges)
        notifyStateChangeObservers()
    }

    fun setAudioTracks(tracks: List<MediaTrackInfo>) {
        fallbackAudioTracks.clear()
        fallbackAudioTracks.addAll(tracks)
        selectedAudioTrackIdState = tracks.firstOrNull { it.isSelected }?.id
        onTracksChanged?.invoke()
        notifyStateChangeObservers()
    }

    fun getAudioTracks(): List<MediaTrackInfo> {
        val nativeTracks = typedNative<VideoPlayerNativeImpl<*>>()?.getAudioTracks().orEmpty()
        return if (nativeTracks.isNotEmpty()) nativeTracks else fallbackAudioTracks.toList()
    }

    fun getSelectedAudioTrackId(): String? =
        typedNative<VideoPlayerNativeImpl<*>>()?.getSelectedAudioTrackId()
            ?: selectedAudioTrackIdState
            ?: getAudioTracks().firstOrNull { it.isSelected }?.id

    fun selectAudioTrack(trackId: String): Boolean {
        selectedAudioTrackIdState = trackId
        val requestedIndex = if (trackId.startsWith("index:")) {
            trackId.removePrefix("index:").toIntOrNull()
        } else {
            null
        }
        var matchedFallback = false
        for (i in fallbackAudioTracks.indices) {
            val item = fallbackAudioTracks[i]
            val match = item.id == trackId || (requestedIndex != null && i == requestedIndex)
            if (match) matchedFallback = true
            fallbackAudioTracks[i] = item.copy(isSelected = match)
        }
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        val result = if (impl != null) {
            impl.selectAudioTrack(trackId)
        } else {
            onTracksChanged?.invoke()
            matchedFallback || fallbackAudioTracks.isEmpty() || requestedIndex != null
        }
        notifyStateChangeObservers()
        return result
    }

    /**
     * Selects an audio track by its 0-based index among [getAudioTracks] by passing `"index:$index"`
     * directly to the underlying native player so selection succeeds both before and after demuxing.
     */
    fun selectAudioTrackByIndex(index: Int): Boolean {
        if (index < 0) return false
        val tracks = getAudioTracks()
        val targetId = tracks.getOrNull(index)?.id ?: "index:$index"
        return selectAudioTrack(targetId)
    }

    var internalSubtitlesEnabled: Boolean
        get() = typedNative<VideoPlayerNativeImpl<*>>()?.isInternalSubtitlesEnabled() ?: internalSubtitlesEnabledState
        set(value) {
            internalSubtitlesEnabledState = value
            setAttribute("data-internal-subtitles-enabled", value.toString())
            if (!value) {
                subtitlesExplicitlyDisabled = true
            }
            writeToNativeUi<VideoPlayerNativeImpl<*>> { it.setInternalSubtitlesEnabled(value) }
            notifyStateChangeObservers()
        }

    fun getSubtitleTracks(): List<SubtitleTrackInfo> {
        val nativeTracks = typedNative<VideoPlayerNativeImpl<*>>()?.getSubtitleTracks().orEmpty()
        return if (nativeTracks.isNotEmpty()) nativeTracks else fallbackSubtitleTracks.toList()
    }

    fun getSelectedSubtitleTrackId(): String? =
        if (subtitlesExplicitlyDisabled) null
        else typedNative<VideoPlayerNativeImpl<*>>()?.getSelectedSubtitleTrackId()
            ?: selectedSubtitleTrackIdState
            ?: getSubtitleTracks().firstOrNull { it.isSelected }?.id

    fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {
        val trackId = "sub-${fallbackSubtitleTracks.size}"
        fallbackSubtitleTracks.add(
            SubtitleTrackInfo(
                id = trackId,
                label = label,
                language = language,
                externalUrl = vttOrSrtUrl,
                isSelected = selectedSubtitleTrackIdState == trackId
            )
        )
        val rawText = if (vttOrSrtUrl.startsWith("data:", ignoreCase = true)) {
            DataUrlCodec.decodeUtf8Text(vttOrSrtUrl)
        } else {
            readLocalMediaFileBytes(vttOrSrtUrl)?.decodeToString()
        }
        if (!rawText.isNullOrBlank()) {
            subtitleCuesByTrackId[trackId] = WebVttSrtParser.parse(rawText)
        }
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        if (impl != null) {
            impl.addExternalSubtitleTrack(label, language, vttOrSrtUrl)
        } else {
            onTracksChanged?.invoke()
        }
        notifyStateChangeObservers()
    }

    fun selectSubtitleTrack(trackId: String?): Boolean {
        selectedSubtitleTrackIdState = trackId
        subtitlesExplicitlyDisabled = (trackId == null)
        var matchedFallback = (trackId == null)
        for (i in fallbackSubtitleTracks.indices) {
            val item = fallbackSubtitleTracks[i]
            val match = trackId != null && item.id == trackId
            if (match) matchedFallback = true
            fallbackSubtitleTracks[i] = item.copy(isSelected = match)
        }
        val impl = typedNative<VideoPlayerNativeImpl<*>>()
        val result = if (impl != null) {
            impl.selectSubtitleTrack(trackId)
        } else {
            onTracksChanged?.invoke()
            matchedFallback || fallbackSubtitleTracks.isEmpty()
        }
        notifyStateChangeObservers()
        return result
    }

    fun selectSubtitleTrackByIndex(index: Int?): Boolean {
        if (index == null || index < 0) return selectSubtitleTrack(null)
        val tracks = getSubtitleTracks()
        val targetId = tracks.getOrNull(index)?.id ?: "index:$index"
        return selectSubtitleTrack(targetId)
    }

    val subtitleCues: List<SubtitleCue>
        get() = resolveActiveSubtitleCues()

    /**
     * Parses WebVTT (`.vtt`) or SubRip (`.srt`) content using [WebVttSrtParser] and attaches
     * the parsed [SubtitleCue]s to this player (optionally associated with [trackId]).
     */
    fun loadSubtitleContent(vttOrSrtContent: String, trackId: String? = null): List<SubtitleCue> {
        val parsed = WebVttSrtParser.parse(vttOrSrtContent)
        attachSubtitleCues(parsed, trackId)
        return parsed
    }

    /**
     * Attaches pre-parsed [SubtitleCue]s to this player (optionally associated with [trackId]).
     */
    fun attachSubtitleCues(cues: List<SubtitleCue>, trackId: String? = null) {
        if (trackId != null) {
            subtitleCuesByTrackId[trackId] = cues.toList()
        } else {
            directSubtitleCues = cues.toList()
            subtitlesExplicitlyDisabled = false
        }
        notifyStateChangeObservers()
    }

    /**
     * Returns the active [SubtitleCue] at [atTimeSeconds], or `null` if none is active.
     */
    fun getActiveSubtitleCue(atTimeSeconds: Double = currentTimeSeconds): SubtitleCue? =
        resolveActiveSubtitleCues().firstOrNull { it.isActiveAt(atTimeSeconds) }

    /**
     * Returns the active subtitle cue text at [atTimeSeconds], or `""` if none is active.
     */
    fun getActiveSubtitleCueText(atTimeSeconds: Double = currentTimeSeconds): String =
        getActiveSubtitleCue(atTimeSeconds)?.text ?: ""

    private fun resolveActiveSubtitleCues(): List<SubtitleCue> {
        if (subtitlesExplicitlyDisabled) return emptyList()
        val activeTrackId = selectedSubtitleTrackIdState
            ?: getSubtitleTracks().firstOrNull { it.isSelected }?.id
        if (activeTrackId != null) {
            subtitleCuesByTrackId[activeTrackId]?.let { return it }
        }
        return directSubtitleCues
    }

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
        writeToNativeUi<VideoPlayerNativeImpl<*>> { it.attachAudioAnalyzer(analyzer) }
    }

    protected override fun createNativeImpl(factory: NativeFactory): VideoPlayerNativeImpl<*> =
        (factory.createExtensionNativeImpl(this) as? VideoPlayerNativeImpl<*>)
            ?: MediaExtension.createVideoPlayerNativeOrFallback()

    private inline fun runOnLogicIfActive(expectedEpoch: Long = sourceEpoch, crossinline block: () -> Unit) {
        if (GenericUI.activeFactory != null &&
            GenericUiThreading.isSplitThreadingEnabled &&
            !GenericUiThreading.isOnLogicThread()
        ) {
            GenericUiThreading.runOnLogic {
                if (!isDisposed && expectedEpoch == sourceEpoch) {
                    block()
                }
            }
        } else if (!isDisposed && expectedEpoch == sourceEpoch) {
            block()
        }
    }

    override fun syncStateToNative() {
        super.syncStateToNative()
        val impl = typedNative<VideoPlayerNativeImpl<*>>() ?: return
        val shouldPlayAfterMount = playingFallbackState
        impl.setPreloadMode(preloadMode)
        impl.setAdaptivePreloadBufferingEnabled(adaptivePreloadBufferingEnabled)
        impl.setKeepScreenOn(keepScreenOn)
        impl.setAntialiasing(antialiasing)
        impl.setInternalSubtitlesEnabled(internalSubtitlesEnabledState)
        impl.setVolume(volume)
        impl.setMuted(isMuted)
        impl.setPlaybackSpeed(playbackSpeed)
        impl.setResizeMode(resizeMode)
        impl.setLoop(loop)
        explicitOffscreenFrameCaptureState?.let { impl.enableOffscreenFrameCapture(it) }
        impl.setOnMediaReady {
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                notifyMediaReady()
            }
        }
        impl.setOnBeforeFramePresent { frameIdx, tsMs ->
            notifyBeforeFramePresent(frameIdx, tsMs)
        }
        impl.setOnTimeUpdate { timeSec ->
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                seekOffsetSeconds = timeSec
                onTimeUpdate?.invoke(timeSec)
                notifyStateChangeObservers()
            }
        }
        impl.setOnDurationChanged { durSec ->
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                nativeReportedDurationSeconds = durSec
                if (durSec > 0.0 && !mediaReadyFallbackState) {
                    notifyMediaReady()
                }
                onDurationChanged?.invoke(durSec)
                notifyStateChangeObservers()
            }
        }
        impl.setOnEnded {
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                playingFallbackState = false
                resetBufferingState(notifyIfWasBuffering = false)
                syncScreenWakeLockState()
                onEnded?.invoke()
                onPlayingStateChanged?.invoke(false)
                notifyStateChangeObservers()
            }
        }
        lastNativeBufferingState = null
        fun dispatchNativeBuffering(buffering: Boolean) {
            if (buffering && impl.isBuffering() == false) return
            if (lastNativeBufferingState == buffering) return
            lastNativeBufferingState = buffering
            bufferingFallbackState = buffering
            onBufferingChanged?.invoke(buffering)
            onBufferingStateChanged?.invoke(buffering)
            notifyStateChangeObservers()
        }
        impl.setOnBufferingChanged { buffering ->
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                dispatchNativeBuffering(buffering)
            }
        }
        impl.setOnBufferingStateChanged { buffering ->
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                dispatchNativeBuffering(buffering)
            }
        }
        impl.setOnPlayingStateChanged { playing ->
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                playingFallbackState = playing
                syncScreenWakeLockState()
                onPlayingStateChanged?.invoke(playing)
                notifyStateChangeObservers()
            }
        }
        impl.setOnBufferedRangesChanged { ranges ->
            val epoch = sourceEpoch
            val rangesSnapshot = ranges.toList()
            runOnLogicIfActive(epoch) {
                bufferedRanges = rangesSnapshot
                onBufferedRangesChanged?.invoke(bufferedRanges)
                notifyStateChangeObservers()
            }
        }
        impl.setOnTracksChanged {
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                onTracksChanged?.invoke()
                notifyStateChangeObservers()
            }
        }
        impl.setOnError { err ->
            val epoch = sourceEpoch
            runOnLogicIfActive(epoch) {
                playingFallbackState = false
                resetBufferingState(notifyIfWasBuffering = true)
                syncScreenWakeLockState()
                onError?.invoke(err)
                notifyStateChangeObservers()
            }
        }
        attachedAnalyzer?.let { impl.attachAudioAnalyzer(it) }
        val mountedOptions = sourceOptionsState.copy(seekOffsetSeconds = seekOffsetSeconds)
        val pendingResId = sourceResourceId
        val pendingReadable = pendingReadableSource
        if (pendingResId != null) {
            impl.setSourceResource(pendingResId, mountedOptions)
        } else if (pendingReadable != null) {
            pendingReadableSource = null
            impl.setSourceReadable(
                pendingReadable.readable,
                pendingReadable.mimeType,
                pendingReadable.contentLength,
                mountedOptions
            )
        } else {
            sourceUrl?.let { impl.setSource(it, mountedOptions) }
        }
        selectedAudioTrackIdState?.let { impl.selectAudioTrack(it) }
        if (subtitlesExplicitlyDisabled) {
            impl.selectSubtitleTrack(null)
        } else {
            selectedSubtitleTrackIdState?.let { impl.selectSubtitleTrack(it) }
        }
        if (shouldPlayAfterMount && !impl.isPlaying()) {
            impl.play()
        }
        syncScreenWakeLockState()
    }

    fun defaultTogglePlayPause(): Boolean {
        togglePlayPause()
        return true
    }

    fun defaultSeekRelative(deltaSeconds: Double): Boolean {
        skipDelta(deltaSeconds)
        return true
    }

    fun defaultAdjustVolume(deltaFraction: Float): Boolean {
        val next = (volume + deltaFraction).coerceIn(0f, 1f)
        volume = next
        if (deltaFraction > 0f && isMuted && next > 0f) {
            isMuted = false
        } else if (next <= 0f && !isMuted) {
            isMuted = true
        }
        return true
    }

    fun defaultToggleMute(): Boolean {
        isMuted = !isMuted
        return true
    }

    fun defaultToggleFullscreen(): Boolean {
        toggleFullscreen()
        return true
    }

    private fun isBuiltInShortcutsActive(): Boolean =
        !isDisposed &&
            keyboardShortcutsEnabled &&
            isVisible &&
            isEnabled &&
            !(builtInShortcutsSuppressionProvider?.invoke() == true)

    private fun registerDefaultKeyboardShortcuts() {
        val enabledCheck: () -> Boolean = { isBuiltInShortcutsActive() }
        shortcuts.register(
            KeyShortcutBinding(
                id = SHORTCUT_ID_PLAY_PAUSE,
                shortcuts = listOf(
                    KeyShortcut.bare(" ", allowRepeat = false),
                    KeyShortcut.bare("k", allowRepeat = false)
                ),
                allowInTextInput = false,
                enabled = enabledCheck
            ) {
                val handler = shortcutHandler
                val handled = handler?.onTogglePlayPause() ?: defaultTogglePlayPause()
                if (handled) handler?.onWakeOverlay()
                handled
            }
        )
        shortcuts.register(
            KeyShortcutBinding(
                id = SHORTCUT_ID_SEEK_BACKWARD,
                shortcuts = listOf(
                    KeyShortcut.bare("ArrowLeft", allowRepeat = true),
                    KeyShortcut.bare("j", allowRepeat = true)
                ),
                allowInTextInput = false,
                enabled = enabledCheck
            ) {
                val step = -keyboardSeekStepSeconds.coerceAtLeast(0.0)
                val handler = shortcutHandler
                val handled = handler?.onSeekRelative(step) ?: defaultSeekRelative(step)
                if (handled) handler?.onWakeOverlay()
                handled
            }
        )
        shortcuts.register(
            KeyShortcutBinding(
                id = SHORTCUT_ID_SEEK_FORWARD,
                shortcuts = listOf(
                    KeyShortcut.bare("ArrowRight", allowRepeat = true),
                    KeyShortcut.bare("l", allowRepeat = true)
                ),
                allowInTextInput = false,
                enabled = enabledCheck
            ) {
                val step = keyboardSeekStepSeconds.coerceAtLeast(0.0)
                val handler = shortcutHandler
                val handled = handler?.onSeekRelative(step) ?: defaultSeekRelative(step)
                if (handled) handler?.onWakeOverlay()
                handled
            }
        )
        shortcuts.register(
            KeyShortcutBinding(
                id = SHORTCUT_ID_VOLUME_UP,
                shortcut = KeyShortcut.bare("ArrowUp", allowRepeat = true),
                allowInTextInput = false,
                enabled = enabledCheck
            ) {
                val step = keyboardVolumeStep.coerceAtLeast(0f)
                val handler = shortcutHandler
                val handled = handler?.onAdjustVolume(step) ?: defaultAdjustVolume(step)
                if (handled) handler?.onWakeOverlay()
                handled
            }
        )
        shortcuts.register(
            KeyShortcutBinding(
                id = SHORTCUT_ID_VOLUME_DOWN,
                shortcut = KeyShortcut.bare("ArrowDown", allowRepeat = true),
                allowInTextInput = false,
                enabled = enabledCheck
            ) {
                val step = -keyboardVolumeStep.coerceAtLeast(0f)
                val handler = shortcutHandler
                val handled = handler?.onAdjustVolume(step) ?: defaultAdjustVolume(step)
                if (handled) handler?.onWakeOverlay()
                handled
            }
        )
        shortcuts.register(
            KeyShortcutBinding(
                id = SHORTCUT_ID_MUTE,
                shortcut = KeyShortcut.bare("m", allowRepeat = false),
                allowInTextInput = false,
                enabled = enabledCheck
            ) {
                val handler = shortcutHandler
                val handled = handler?.onToggleMute() ?: defaultToggleMute()
                if (handled) handler?.onWakeOverlay()
                handled
            }
        )
        shortcuts.register(
            KeyShortcutBinding(
                id = SHORTCUT_ID_FULLSCREEN,
                shortcut = KeyShortcut.bare("f", allowRepeat = false),
                allowInTextInput = false,
                enabled = enabledCheck
            ) {
                val handler = shortcutHandler
                val handled = handler?.onToggleFullscreen() ?: defaultToggleFullscreen()
                if (handled) handler?.onWakeOverlay()
                handled
            }
        )
    }

    override fun dispose() {
        sourceEpoch++
        resetBufferingState(notifyIfWasBuffering = false)
        playerDisposed = true
        shortcutHandler = null
        builtInShortcutsSuppressionProvider = null
        playingFallbackState = false
        pendingReadableSource = null
        wakeLockHandle?.dispose()
        wakeLockHandle = null
        super.dispose()
    }

    companion object {
        const val DEFAULT_KEYBOARD_SEEK_STEP_SECONDS: Double = 5.0
        const val DEFAULT_KEYBOARD_VOLUME_STEP: Float = 0.05f
        private const val SHORTCUT_ID_PLAY_PAUSE: String = "video_player_play_pause"
        private const val SHORTCUT_ID_SEEK_BACKWARD: String = "video_player_seek_backward"
        private const val SHORTCUT_ID_SEEK_FORWARD: String = "video_player_seek_forward"
        private const val SHORTCUT_ID_VOLUME_UP: String = "video_player_volume_up"
        private const val SHORTCUT_ID_VOLUME_DOWN: String = "video_player_volume_down"
        private const val SHORTCUT_ID_MUTE: String = "video_player_mute"
        private const val SHORTCUT_ID_FULLSCREEN: String = "video_player_fullscreen"
    }
}

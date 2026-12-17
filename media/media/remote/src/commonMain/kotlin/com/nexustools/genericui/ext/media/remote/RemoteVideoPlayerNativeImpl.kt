@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.media.remote

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.remote.peer.RemoteBaseNativeImpl
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.ext.remote.protocol.RemoteComponentKind
import com.nexustools.genericui.ext.remote.protocol.RemotePropEntry
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import kotlin.concurrent.atomics.AtomicLong

/**
 * Server-side [VideoPlayerNativeImpl] streaming media source/control commands to a real client
 * [com.nexustools.genericui.component.media.VideoPlayer] without transmitting video frames.
 */
internal class RemoteVideoPlayerNativeImpl(
    componentId: String,
    initialSourceUrl: String?,
    session: RemoteServerSessionBridge
) : RemoteBaseNativeImpl(
    componentId = componentId,
    kind = RemoteComponentKind.EXTENSION,
    componentClassPrefix = "",
    htmlTag = "video",
    session = session,
    initialProps = listOfNotNull(
        initialSourceUrl?.let { RemotePropEntry.ofString("sourceUrl", it) }
    ),
    extensionKey = MediaRemoteExtension.EXTENSION_KEY
), VideoPlayerNativeImpl<String> {

    private var currentTimeState: Double = 0.0
    private var durationState: Double = 0.0
    private var playingState: Boolean = false
    private var bufferingState: Boolean = false
    private var playbackSpeedState: Float = 1.0f
    private var volumeState: Float = 1.0f
    private var mutedState: Boolean = false
    private var resizeModeState: VideoResizeMode = VideoResizeMode.FIT
    private var preloadModeState: MediaPreloadMode = MediaPreloadMode.AUTO
    private var adaptivePreloadState: Boolean = true
    private var antialiasingState: Boolean = true
    private var mediaReadyState: Boolean = false
    private var internalSubtitlesState: Boolean = true
    private var keepScreenOnState: Boolean = true
    private var loopState: Boolean = false

    private val videoFrameVersionCounter = AtomicLong(0L)
    private val presentedFrameCounter = AtomicLong(0L)

    private val audioTracks = mutableListOf<MediaTrackInfo>()
    private val subtitleTracks = mutableListOf<SubtitleTrackInfo>()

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

    private fun emit(payload: ByteArray) {
        session.emitExtensionCommand(MediaRemoteExtension.EXTENSION_KEY, componentId, payload)
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        bufferingState = false
        currentTimeState = options.seekOffsetSeconds
        options.durationOverrideSeconds?.let { durationState = it }
        emit(MediaRemoteCommandCodec.encodeSetSource(url, options))
    }

    override fun play() {
        playingState = true
        onPlayingStateChangedListener?.invoke(true)
        emit(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.PLAY))
    }

    override fun pause() {
        playingState = false
        onPlayingStateChangedListener?.invoke(false)
        emit(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.PAUSE))
    }

    override fun stop() {
        playingState = false
        bufferingState = false
        currentTimeState = 0.0
        onPlayingStateChangedListener?.invoke(false)
        emit(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.STOP))
    }

    override fun seekTo(seconds: Double) {
        currentTimeState = seconds
        emit(MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.SEEK_TO, seconds))
    }

    override fun getCurrentTimeSeconds(): Double = currentTimeState
    override fun getDurationSeconds(): Double = durationState
    override fun isPlaying(): Boolean = playingState
    override fun isBuffering(): Boolean = bufferingState

    override fun setPlaybackSpeed(speed: Float) {
        playbackSpeedState = speed
        emit(MediaRemoteCommandCodec.encodeFloat(MediaRemoteCommandOp.SET_PLAYBACK_SPEED, speed))
    }

    override fun getPlaybackSpeed(): Float = playbackSpeedState

    override fun setVolume(volume: Float) {
        volumeState = volume
        emit(MediaRemoteCommandCodec.encodeFloat(MediaRemoteCommandOp.SET_VOLUME, volume))
    }

    override fun getVolume(): Float = volumeState

    override fun setMuted(muted: Boolean) {
        mutedState = muted
        emit(MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.SET_MUTED, muted))
    }

    override fun isMuted(): Boolean = mutedState

    override fun setResizeMode(mode: VideoResizeMode) {
        resizeModeState = mode
        emit(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SET_RESIZE_MODE, mode.name))
    }

    override fun getResizeMode(): VideoResizeMode = resizeModeState

    override fun getAudioTracks(): List<MediaTrackInfo> = audioTracks.toList()

    override fun selectAudioTrack(trackId: String): Boolean {
        emit(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SELECT_AUDIO_TRACK, trackId))
        return true
    }

    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = subtitleTracks.toList()

    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {
        emit(MediaRemoteCommandCodec.encodeAddExternalSubtitle(label, language, vttOrSrtUrl))
    }

    override fun selectSubtitleTrack(trackId: String?): Boolean {
        emit(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SELECT_SUBTITLE_TRACK, trackId))
        return true
    }

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        if (analyzer != null) {
            throw UnsupportedBackendCapabilityException(
                capability = "media.attachAudioAnalyzer",
                backendName = "Remote"
            )
        }
    }

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdateListener = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChangedListener = listener }
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedListener = listener }
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) { onBufferingChangedListener = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorListener = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChangedListener = listener }
    override fun setOnBufferingStateChanged(listener: ((Boolean) -> Unit)?) { onBufferingStateChangedListener = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        onBufferedRangesChangedListener = listener
    }
    override fun setOnTracksChanged(listener: (() -> Unit)?) { onTracksChangedListener = listener }
    override fun setOnMediaReady(listener: (() -> Unit)?) { onMediaReadyListener = listener }
    override fun setOnBeforeFramePresent(listener: ((Long, Double) -> Unit)?) { onBeforeFramePresentListener = listener }

    override fun setPreloadMode(mode: MediaPreloadMode) {
        preloadModeState = mode
        emit(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SET_PRELOAD_MODE, mode.name))
    }

    override fun getPreloadMode(): MediaPreloadMode = preloadModeState
    override fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) { adaptivePreloadState = enabled }
    override fun isAdaptivePreloadBufferingEnabled(): Boolean = adaptivePreloadState
    override fun setAntialiasing(antialiasing: Boolean) { antialiasingState = antialiasing }
    override fun isAntialiasing(): Boolean = antialiasingState
    override fun isMediaReady(): Boolean = mediaReadyState

    override fun setInternalSubtitlesEnabled(enabled: Boolean) {
        internalSubtitlesState = enabled
        emit(MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.SET_INTERNAL_SUBTITLES_ENABLED, enabled))
    }

    override fun isInternalSubtitlesEnabled(): Boolean = internalSubtitlesState
    override fun setKeepScreenOn(keepScreenOn: Boolean) { keepScreenOnState = keepScreenOn }
    override fun isKeepScreenOn(): Boolean = keepScreenOnState

    override fun setLoop(loop: Boolean) {
        loopState = loop
        emit(MediaRemoteCommandCodec.encodeBoolean(MediaRemoteCommandOp.SET_LOOP, loop))
    }

    override fun isLoop(): Boolean = loopState

    override fun getPresentedFrameCount(): Long = presentedFrameCounter.load()

    override val videoFrameVersion: Long
        get() = videoFrameVersionCounter.load()

    fun handleTelemetry(payload: ByteArray) {
        MediaRemoteCommandCodec.decode(payload) { op, reader ->
            when (op) {
                MediaRemoteCommandOp.TELEMETRY_TIME_UPDATE -> {
                    val t = reader.nextDouble()
                    currentTimeState = t
                    videoFrameVersionCounter.addAndFetch(1L)
                    onTimeUpdateListener?.invoke(t)
                }
                MediaRemoteCommandOp.TELEMETRY_DURATION_CHANGED -> {
                    val d = reader.nextDouble()
                    durationState = d
                    onDurationChangedListener?.invoke(d)
                }
                MediaRemoteCommandOp.TELEMETRY_PLAYING_STATE -> {
                    val playing = reader.nextBoolean()
                    playingState = playing
                    onPlayingStateChangedListener?.invoke(playing)
                }
                MediaRemoteCommandOp.TELEMETRY_BUFFERING_STATE -> {
                    val buffering = reader.nextBoolean()
                    bufferingState = buffering
                    onBufferingChangedListener?.invoke(buffering)
                    onBufferingStateChangedListener?.invoke(buffering)
                }
                MediaRemoteCommandOp.TELEMETRY_MEDIA_READY -> {
                    mediaReadyState = true
                    videoFrameVersionCounter.addAndFetch(1L)
                    onMediaReadyListener?.invoke()
                }
                MediaRemoteCommandOp.TELEMETRY_ENDED -> {
                    playingState = false
                    onEndedListener?.invoke()
                }
                MediaRemoteCommandOp.TELEMETRY_ERROR -> {
                    val err = RemoteBinaryCodecHelpers.readNullableUtf8(reader) ?: "Unknown media error"
                    onErrorListener?.invoke(err)
                }
                MediaRemoteCommandOp.TELEMETRY_FRAME_PRESENTED -> {
                    val frameIndex = reader.nextLong()
                    val timestampMs = reader.nextDouble()
                    presentedFrameCounter.store(frameIndex)
                    videoFrameVersionCounter.addAndFetch(1L)
                    onBeforeFramePresentListener?.invoke(frameIndex, timestampMs)
                }
                else -> Unit
            }
        }
    }

    override fun dispose() {
        bufferingState = false
        MediaRemoteProxyHandler.unregisterServerPeer(componentId)
        super.dispose()
    }
}

package com.nexustools.genericui.ext.media.remote

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.remote.protocol.RemoteBinaryCodecHelpers
import com.nexustools.genericui.ext.remote.spi.RemoteServerSessionBridge
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl

/**
 * Server-side [AudioPlayerNativeImpl] streaming non-visual audio playback commands over binary
 * extension frames to the remote client without streaming decoded PCM samples.
 */
internal class RemoteAudioPlayerNativeImpl(
    val componentId: String,
    private val session: RemoteServerSessionBridge
) : AudioPlayerNativeImpl {

    private var sourceUrl: String = ""
    private var currentTimeSeconds: Double = 0.0
    private var durationSeconds: Double = 0.0
    private var playingState: Boolean = false
    private var volumeState: Float = 1.0f
    private var preloadModeState: MediaPreloadMode = MediaPreloadMode.AUTO
    private var adaptivePreloadState: Boolean = true
    private var keepScreenOnState: Boolean = true
    private var mediaReadyState: Boolean = false

    private var onTimeUpdateListener: ((Double) -> Unit)? = null
    private var onDurationChangedListener: ((Double) -> Unit)? = null
    private var onEndedListener: (() -> Unit)? = null
    private var onErrorListener: ((String) -> Unit)? = null
    private var onPlayingStateChangedListener: ((Boolean) -> Unit)? = null
    private var onMediaReadyListener: (() -> Unit)? = null

    private fun emit(payload: ByteArray) {
        session.emitExtensionCommand(MediaRemoteExtension.EXTENSION_KEY, componentId, payload)
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        sourceUrl = url
        currentTimeSeconds = options.seekOffsetSeconds
        options.durationOverrideSeconds?.let { durationSeconds = it }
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
        currentTimeSeconds = 0.0
        onPlayingStateChangedListener?.invoke(false)
        emit(MediaRemoteCommandCodec.encodeSimple(MediaRemoteCommandOp.STOP))
    }

    override fun seekTo(seconds: Double) {
        currentTimeSeconds = seconds
        emit(MediaRemoteCommandCodec.encodeDouble(MediaRemoteCommandOp.SEEK_TO, seconds))
    }

    override fun getCurrentTimeSeconds(): Double = currentTimeSeconds
    override fun getDurationSeconds(): Double = durationSeconds
    override fun isPlaying(): Boolean = playingState

    override fun setVolume(volume: Float) {
        volumeState = volume
        emit(MediaRemoteCommandCodec.encodeFloat(MediaRemoteCommandOp.SET_VOLUME, volume))
    }

    override fun getVolume(): Float = volumeState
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
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorListener = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChangedListener = listener }
    override fun setOnMediaReady(listener: (() -> Unit)?) { onMediaReadyListener = listener }
    override fun isMediaReady(): Boolean = mediaReadyState

    override fun setPreloadMode(mode: MediaPreloadMode) {
        preloadModeState = mode
        emit(MediaRemoteCommandCodec.encodeString(MediaRemoteCommandOp.SET_PRELOAD_MODE, mode.name))
    }

    override fun getPreloadMode(): MediaPreloadMode = preloadModeState
    override fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) { adaptivePreloadState = enabled }
    override fun isAdaptivePreloadBufferingEnabled(): Boolean = adaptivePreloadState
    override fun setKeepScreenOn(keepScreenOn: Boolean) { keepScreenOnState = keepScreenOn }
    override fun isKeepScreenOn(): Boolean = keepScreenOnState

    fun handleTelemetry(payload: ByteArray) {
        MediaRemoteCommandCodec.decode(payload) { op, reader ->
            when (op) {
                MediaRemoteCommandOp.TELEMETRY_TIME_UPDATE -> {
                    val t = reader.nextDouble()
                    currentTimeSeconds = t
                    onTimeUpdateListener?.invoke(t)
                }
                MediaRemoteCommandOp.TELEMETRY_DURATION_CHANGED -> {
                    val d = reader.nextDouble()
                    durationSeconds = d
                    onDurationChangedListener?.invoke(d)
                }
                MediaRemoteCommandOp.TELEMETRY_PLAYING_STATE -> {
                    val playing = reader.nextBoolean()
                    playingState = playing
                    onPlayingStateChangedListener?.invoke(playing)
                }
                MediaRemoteCommandOp.TELEMETRY_MEDIA_READY -> {
                    mediaReadyState = true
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
                else -> Unit
            }
        }
    }

    override fun dispose() {}
}

package com.nexustools.genericui.nativeimpl.media

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable

private val catchLogger = NullLogger("genericui:media")

/**
 * Native implementation contract for [com.nexustools.genericui.component.media.VideoPlayer].
 */
interface VideoPlayerNativeImpl<out W> : NativeImpl<W> {
    fun setSource(url: String, options: MediaSourceOptions = MediaSourceOptions())
    fun setSourceResource(resId: ResourceID, options: MediaSourceOptions = MediaSourceOptions()) {
        val resolvedUrl = ResourceResolver.getUrl(resId)
        if (resolvedUrl.isNotBlank()) {
            setSource(resolvedUrl, options)
            return
        }
        GenericUiThreading.runOnLogicAsync {
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                setSourceReadable(readable, mimeType = null, contentLength = null, options = options)
            } else {
                setSource(ResourceResolver.getUrl(resId), options)
            }
        }
    }

    fun setSourceReadable(
        readable: KNodeReadable,
        mimeType: String? = null,
        contentLength: Long? = null,
        options: MediaSourceOptions = MediaSourceOptions()
    ) {
        GenericUiThreading.runOnLogicAsync {
            try {
                val bytes = readable.readAll().await().toByteArray()
                val resolvedMime = mimeType?.trim()?.takeIf { it.isNotEmpty() } ?: "application/octet-stream"
                val dataUrl = DataUrlCodec.encodeBytes(bytes, resolvedMime)
                setSource(dataUrl, options)
            } catch (caughtEx1: Throwable) {
                if (caughtEx1 is CancellationException) throw caughtEx1
                if (caughtEx1 is Error) throw caughtEx1
                catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
                try { readable.close() } catch (caughtEx2: Throwable) { if (caughtEx2 is CancellationException) throw caughtEx2; if (caughtEx2 is Error) throw caughtEx2; catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}") }
            }
        }
    }

    fun updateDurationOverride(durationSeconds: Double) {}
    fun play()
    fun pause()
    fun stop()
    fun seekTo(seconds: Double)

    fun getCurrentTimeSeconds(): Double
    fun getDurationSeconds(): Double
    fun isPlaying(): Boolean
    fun isBuffering(): Boolean? = null

    fun setPlaybackSpeed(speed: Float)
    fun getPlaybackSpeed(): Float

    fun setVolume(volume: Float)
    fun getVolume(): Float

    fun setMuted(muted: Boolean)
    fun isMuted(): Boolean

    fun setResizeMode(mode: VideoResizeMode)
    fun getResizeMode(): VideoResizeMode

    fun getAudioTracks(): List<MediaTrackInfo>
    fun getSelectedAudioTrackId(): String? = getAudioTracks().firstOrNull { it.isSelected }?.id
    fun selectAudioTrack(trackId: String): Boolean

    fun getSubtitleTracks(): List<SubtitleTrackInfo>
    fun getSelectedSubtitleTrackId(): String? = getSubtitleTracks().firstOrNull { it.isSelected }?.id
    fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String)
    fun selectSubtitleTrack(trackId: String?): Boolean

    fun attachAudioAnalyzer(analyzer: AudioAnalyzer?)

    fun setOnTimeUpdate(listener: ((Double) -> Unit)?)
    fun setOnDurationChanged(listener: ((Double) -> Unit)?)
    fun setOnEnded(listener: (() -> Unit)?)
    fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?)
    fun setOnError(listener: ((String) -> Unit)?)

    fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) {}
    fun setOnBufferingStateChanged(listener: ((Boolean) -> Unit)?) {}
    fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {}
    fun setOnTracksChanged(listener: (() -> Unit)?) {}

    fun setPreloadMode(mode: MediaPreloadMode) {}
    fun getPreloadMode(): MediaPreloadMode = MediaPreloadMode.AUTO
    fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) {}
    fun isAdaptivePreloadBufferingEnabled(): Boolean = true
    fun getBufferedRanges(): List<Pair<Double, Double>> = emptyList()
    fun getEstimatedNetworkSpeedRatio(): Double = 1.0
    fun getRequiredSafeBufferSeconds(): Double = 0.0

    fun setAntialiasing(antialiasing: Boolean) {}
    fun isAntialiasing(): Boolean = true

    fun setOnMediaReady(listener: (() -> Unit)?) {}
    fun isMediaReady(): Boolean = false

    fun getPresentedFrameCount(): Long = 0L
    fun setOnBeforeFramePresent(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {}

    fun setInternalSubtitlesEnabled(enabled: Boolean) {}
    fun isInternalSubtitlesEnabled(): Boolean = true

    fun setKeepScreenOn(keepScreenOn: Boolean) {}
    fun isKeepScreenOn(): Boolean = true

    fun setLoop(loop: Boolean) {}
    fun isLoop(): Boolean = false

    fun enableOffscreenFrameCapture(enabled: Boolean) {}
    fun copyLatestVideoFrame(): ImageBuffer? = null
    val videoFrameVersion: Long
        get() = 0L

    fun getNaturalVideoWidth(): Int = 0
    fun getNaturalVideoHeight(): Int = 0
    fun stepHeadlessPlaybackIfNeeded(deltaSeconds: Double) {}
}

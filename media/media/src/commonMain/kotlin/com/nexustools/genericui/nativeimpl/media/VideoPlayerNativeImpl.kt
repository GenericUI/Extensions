package com.nexustools.genericui.nativeimpl.media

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
            } catch (_: Throwable) {
                try { readable.close() } catch (_: Throwable) {}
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

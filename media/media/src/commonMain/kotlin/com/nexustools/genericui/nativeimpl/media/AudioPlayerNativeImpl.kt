package com.nexustools.genericui.nativeimpl.media

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable

private val catchLogger = NullLogger("genericui:media")

interface AudioPlayerNativeImpl : Disposable {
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
    fun play()
    fun pause()
    fun stop()
    fun seekTo(seconds: Double)
    fun getCurrentTimeSeconds(): Double
    fun getDurationSeconds(): Double
    fun isPlaying(): Boolean
    fun setVolume(volume: Float)
    fun getVolume(): Float
    fun attachAudioAnalyzer(analyzer: AudioAnalyzer?)
    fun setOnTimeUpdate(listener: ((Double) -> Unit)?)
    fun setOnDurationChanged(listener: ((Double) -> Unit)?) {}
    fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {}
    fun setOnEnded(listener: (() -> Unit)?)
    fun setOnError(listener: ((String) -> Unit)?)
    fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) {}

    fun setPreloadMode(mode: MediaPreloadMode) {}
    fun getPreloadMode(): MediaPreloadMode = MediaPreloadMode.AUTO
    fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) {}
    fun isAdaptivePreloadBufferingEnabled(): Boolean = true
    fun setKeepScreenOn(keepScreenOn: Boolean) {}
    fun isKeepScreenOn(): Boolean = true
    fun getBufferedRanges(): List<Pair<Double, Double>> = emptyList()
    fun getEstimatedNetworkSpeedRatio(): Double = 1.0
    fun getRequiredSafeBufferSeconds(): Double = 0.0

    fun setOnMediaReady(listener: (() -> Unit)?) {}
    fun isMediaReady(): Boolean = false
}

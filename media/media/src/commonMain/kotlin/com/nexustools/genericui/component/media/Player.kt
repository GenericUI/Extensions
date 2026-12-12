package com.nexustools.genericui.component.media

import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.knode.io.KNodeReadable

/**
 * Shared media playback contract implemented by both [VideoPlayer] (visual component)
 * and [AudioPlayer] (non-visual media player).
 */
interface Player : Disposable {
    val sourceUrl: String?
    val sourceResourceId: ResourceID?
        get() = null
    val seekOffsetSeconds: Double
    val durationOverrideSeconds: Double?
    var volume: Float
    var isMuted: Boolean
    var playbackSpeed: Float
    var preloadMode: MediaPreloadMode
    var adaptivePreloadBufferingEnabled: Boolean
    var keepScreenOn: Boolean
    val isMediaReady: Boolean
    val isBuffering: Boolean
    val bufferedRanges: List<Pair<Double, Double>>
    val bufferedEndSeconds: Double
    val estimatedNetworkSpeedRatio: Double
    val currentTimeSeconds: Double
    val durationSeconds: Double
    val isPlaying: Boolean

    var onMediaReady: (() -> Unit)?
    var onTimeUpdate: ((Double) -> Unit)?
    var onDurationChanged: ((Double) -> Unit)?
    var onPlayingStateChanged: ((Boolean) -> Unit)?
    var onBufferingChanged: ((Boolean) -> Unit)?
    var onBufferedRangesChanged: ((List<Pair<Double, Double>>) -> Unit)?
    var onEnded: (() -> Unit)?
    var onError: ((String) -> Unit)?

    suspend fun awaitMediaReady(timeoutMs: Long = 8_000L): Boolean
    fun getRequiredSafeBufferSeconds(): Double
    fun setSource(url: String, options: MediaSourceOptions = MediaSourceOptions())
    fun setSource(resId: ResourceID, options: MediaSourceOptions = MediaSourceOptions()) {}
    fun setSource(
        readable: KNodeReadable,
        mimeType: String? = null,
        contentLength: Long? = null,
        options: MediaSourceOptions = MediaSourceOptions()
    ) {}
    fun play()
    fun pause()
    fun togglePlayPause()
    fun stop()
    fun seekTo(seconds: Double)
    fun skipDelta(deltaSeconds: Double)
    fun setBufferingState(buffering: Boolean)
    fun updateBufferedRanges(ranges: List<Pair<Double, Double>>)
    fun attachAudioAnalyzer(analyzer: AudioAnalyzer?)
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ios

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolver
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.knode.io.KNodeReadable
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.addPeriodicTimeObserverForInterval
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.removeTimeObserver
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.volume
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL

private val catchLogger = NullLogger("genericui:media")

/**
 * Apple iOS & iPadOS (`BackendTarget.IOS` and `BackendTarget.IPadOS`) implementation of
 * [AudioPlayerNativeImpl] backed by `AVPlayer` and `AVAudioSession`.
 */
internal class IosAudioPlayerImpl : AudioPlayerNativeImpl {
    val avPlayer: AVPlayer = AVPlayer()

    private var timeObserverToken: Any? = null
    private var endedNotificationObserver: Any? = null
    private var activeResourceLoaderDelegate: IosKNodeReadableResourceLoaderDelegate? = null
    private var sourceGeneration: Long = 0L
    private var currentTimeSec: Double = 0.0
    private var durationSec: Double = 0.0
    private var playing: Boolean = false
    private var volumeLevel: Float = 1.0f
    private var keepScreenOnState: Boolean = true

    @kotlin.concurrent.Volatile
    private var nativePlayerDisposed: Boolean = false
    private var attachedAnalyzer: AudioAnalyzer? = null
    private var onTimeUpdateListener: ((Double) -> Unit)? = null
    private var onDurationChangedListener: ((Double) -> Unit)? = null
    private var onBufferedRangesChangedListener: ((List<Pair<Double, Double>>) -> Unit)? = null
    private var onEndedListener: (() -> Unit)? = null
    private var onErrorListener: ((String) -> Unit)? = null
    private var onPlayingStateChangedListener: ((Boolean) -> Unit)? = null
    private var onMediaReadyListener: (() -> Unit)? = null
    private var mediaReady: Boolean = false

    init {
        try {
            val interval = CMTimeMakeWithSeconds(0.25, 600)
            timeObserverToken = avPlayer.addPeriodicTimeObserverForInterval(interval, queue = null) { cmTime ->
                if (nativePlayerDisposed) return@addPeriodicTimeObserverForInterval
                val sec = CMTimeGetSeconds(cmTime)
                if (!sec.isNaN() && !sec.isInfinite() && sec >= 0.0) {
                    currentTimeSec = sec
                    onTimeUpdateListener?.invoke(sec)
                }
                avPlayer.currentItem?.let { item ->
                    val dur = CMTimeGetSeconds(item.duration)
                    if (!dur.isNaN() && !dur.isInfinite() && dur > 0.0 && dur != durationSec) {
                        durationSec = dur
                        onDurationChangedListener?.invoke(dur)
                    }
                }
            }
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
    }

    private fun configurePlaybackAudioSession() {
        try {
            val session = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, error = null)
            session.setActive(true, error = null)
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        }
    }

    private fun resolveNsUrl(url: String): NSURL? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.startsWith("/") || trimmed.startsWith("file://")) {
            val localPath = if (trimmed.startsWith("file://")) trimmed.removePrefix("file://") else trimmed
            NSURL.fileURLWithPath(localPath)
        } else {
            NSURL.URLWithString(trimmed) ?: NSURL.fileURLWithPath(trimmed)
        }
    }

    private fun releaseActiveResourceLoaderDelegate() {
        val prev = activeResourceLoaderDelegate
        activeResourceLoaderDelegate = null
        prev?.dispose()
    }

    private fun attachPlayerItem(item: AVPlayerItem?, effectiveOptions: MediaSourceOptions) {
        currentTimeSec = effectiveOptions.seekOffsetSeconds.coerceAtLeast(0.0)
        endedNotificationObserver?.let { obs ->
            try { NSNotificationCenter.defaultCenter.removeObserver(obs) } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
            endedNotificationObserver = null
        }
        effectiveOptions.durationOverrideSeconds?.let { dur ->
            durationSec = dur
            onDurationChangedListener?.invoke(dur)
        }
        if (item != null) {
            try {
                avPlayer.replaceCurrentItemWithPlayerItem(item)
                if (currentTimeSec > 0.0) {
                    avPlayer.seekToTime(CMTimeMakeWithSeconds(currentTimeSec, 600))
                }
                endedNotificationObserver = NSNotificationCenter.defaultCenter.addObserverForName(
                    name = AVPlayerItemDidPlayToEndTimeNotification,
                    `object` = item,
                    queue = NSOperationQueue.mainQueue
                ) { _ ->
                    playing = false
                    onPlayingStateChangedListener?.invoke(false)
                    onEndedListener?.invoke()
                }
            } catch (caughtEx4: Throwable) {
                if (caughtEx4 is CancellationException) throw caughtEx4
                if (caughtEx4 is Error) throw caughtEx4
                catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
            }
            onMediaReadyListener?.invoke()
        } else {
            try { avPlayer.replaceCurrentItemWithPlayerItem(null) } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }
            if (mediaReady) {
                onMediaReadyListener?.invoke()
            }
        }
    }

    override fun setSource(url: String, options: MediaSourceOptions) {
        sourceGeneration += 1L
        val resolved = MediaExtension.resolveMediaSource(url, options)
        val effectiveUrl = resolved.resolvedUrl.orEmpty()
        val effectiveOptions = resolved.options
        try { avPlayer.replaceCurrentItemWithPlayerItem(null) } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
        releaseActiveResourceLoaderDelegate()

        val nsUrl = resolveNsUrl(effectiveUrl)
        mediaReady = nsUrl != null || (url.isNotBlank() && resolved.resolvedUrl == null)
        val item = if (nsUrl != null) {
            try { AVPlayerItem.playerItemWithURL(nsUrl) } catch (caughtEx7: Throwable) { if (caughtEx7 is CancellationException) throw caughtEx7; if (caughtEx7 is Error) throw caughtEx7; catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}"); null }
        } else {
            null
        }
        attachPlayerItem(item, effectiveOptions)
    }

    override fun setSourceResource(resId: ResourceID, options: MediaSourceOptions) {
        val resolvedUrl = ResourceResolver.getUrl(resId)
        val nsUrl = resolveNsUrl(resolvedUrl)
        if (nsUrl != null) {
            sourceGeneration += 1L
            try { avPlayer.replaceCurrentItemWithPlayerItem(null) } catch (caughtEx8: Throwable) { if (caughtEx8 is CancellationException) throw caughtEx8; if (caughtEx8 is Error) throw caughtEx8; catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}") }
            releaseActiveResourceLoaderDelegate()
            mediaReady = true
            val item = try { AVPlayerItem.playerItemWithURL(nsUrl) } catch (caughtEx9: Throwable) { if (caughtEx9 is CancellationException) throw caughtEx9; if (caughtEx9 is Error) throw caughtEx9; catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}"); null }
            attachPlayerItem(item, options)
            return
        }
        val gen = ++sourceGeneration
        GenericUiThreading.runOnLogicAsync {
            if (nativePlayerDisposed || gen != sourceGeneration) return@runOnLogicAsync
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                if (nativePlayerDisposed || gen != sourceGeneration) {
                    try { readable.close() } catch (caughtEx10: Throwable) { if (caughtEx10 is CancellationException) throw caughtEx10; if (caughtEx10 is Error) throw caughtEx10; catchLogger.debug("Recovered exception: ${caughtEx10.message ?: caughtEx10}") }
                    return@runOnLogicAsync
                }
                setSourceReadable(readable, mimeType = null, contentLength = null, options = options)
            } else {
                onErrorListener?.invoke("iOS resource audio unavailable: ${resId.canonicalRelativePath}")
            }
        }
    }

    override fun setSourceReadable(
        readable: KNodeReadable,
        mimeType: String?,
        contentLength: Long?,
        options: MediaSourceOptions
    ) {
        sourceGeneration += 1L
        try { avPlayer.replaceCurrentItemWithPlayerItem(null) } catch (caughtEx11: Throwable) { if (caughtEx11 is CancellationException) throw caughtEx11; if (caughtEx11 is Error) throw caughtEx11; catchLogger.debug("Recovered exception: ${caughtEx11.message ?: caughtEx11}") }
        releaseActiveResourceLoaderDelegate()

        val delegate = IosKNodeReadableResourceLoaderDelegate(
            readable = readable,
            mimeType = mimeType,
            contentLength = contentLength
        )
        activeResourceLoaderDelegate = delegate
        mediaReady = true
        val item = try { delegate.createPlayerItem() } catch (caughtEx12: Throwable) { if (caughtEx12 is CancellationException) throw caughtEx12; if (caughtEx12 is Error) throw caughtEx12; catchLogger.debug("Recovered exception: ${caughtEx12.message ?: caughtEx12}"); null }
        attachPlayerItem(item, options)
    }

    override fun play() {
        configurePlaybackAudioSession()
        playing = true
        try { avPlayer.play() } catch (caughtEx13: Throwable) { if (caughtEx13 is CancellationException) throw caughtEx13; if (caughtEx13 is Error) throw caughtEx13; catchLogger.debug("Recovered exception: ${caughtEx13.message ?: caughtEx13}") }
        onPlayingStateChangedListener?.invoke(true)
    }

    override fun pause() {
        playing = false
        try { avPlayer.pause() } catch (caughtEx14: Throwable) { if (caughtEx14 is CancellationException) throw caughtEx14; if (caughtEx14 is Error) throw caughtEx14; catchLogger.debug("Recovered exception: ${caughtEx14.message ?: caughtEx14}") }
        onPlayingStateChangedListener?.invoke(false)
    }

    override fun stop() {
        playing = false
        currentTimeSec = 0.0
        try {
            avPlayer.pause()
            avPlayer.seekToTime(CMTimeMakeWithSeconds(0.0, 600))
        } catch (caughtEx15: Throwable) {
            if (caughtEx15 is CancellationException) throw caughtEx15
            if (caughtEx15 is Error) throw caughtEx15
            catchLogger.debug("Recovered exception: ${caughtEx15.message ?: caughtEx15}")
        }
        onPlayingStateChangedListener?.invoke(false)
    }

    override fun seekTo(seconds: Double) {
        currentTimeSec = seconds.coerceAtLeast(0.0)
        try { avPlayer.seekToTime(CMTimeMakeWithSeconds(currentTimeSec, 600)) } catch (caughtEx16: Throwable) { if (caughtEx16 is CancellationException) throw caughtEx16; if (caughtEx16 is Error) throw caughtEx16; catchLogger.debug("Recovered exception: ${caughtEx16.message ?: caughtEx16}") }
        onTimeUpdateListener?.invoke(currentTimeSec)
    }

    override fun getCurrentTimeSeconds(): Double {
        val nativeSec = try { CMTimeGetSeconds(avPlayer.currentTime()) } catch (caughtEx17: Throwable) { if (caughtEx17 is CancellationException) throw caughtEx17; if (caughtEx17 is Error) throw caughtEx17; catchLogger.debug("Recovered exception: ${caughtEx17.message ?: caughtEx17}"); null }
        if (nativeSec != null && !nativeSec.isNaN() && !nativeSec.isInfinite() && nativeSec > 0.0) {
            currentTimeSec = nativeSec
        }
        return currentTimeSec
    }

    override fun getDurationSeconds(): Double = durationSec
    override fun isPlaying(): Boolean = playing

    override fun setVolume(volume: Float) {
        volumeLevel = volume.coerceIn(0f, 1f)
        try { avPlayer.volume = volumeLevel } catch (caughtEx18: Throwable) { if (caughtEx18 is CancellationException) throw caughtEx18; if (caughtEx18 is Error) throw caughtEx18; catchLogger.debug("Recovered exception: ${caughtEx18.message ?: caughtEx18}") }
    }

    override fun getVolume(): Float = volumeLevel

    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {
        attachedAnalyzer = analyzer
    }

    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdateListener = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChangedListener = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) {
        onBufferedRangesChangedListener = listener
    }
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedListener = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorListener = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChangedListener = listener }

    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnState = keepScreenOn
    }

    override fun isKeepScreenOn(): Boolean = keepScreenOnState

    override fun setOnMediaReady(listener: (() -> Unit)?) {
        onMediaReadyListener = listener
        if (mediaReady) listener?.invoke()
    }

    override fun isMediaReady(): Boolean = mediaReady

    override fun dispose() {
        if (nativePlayerDisposed) return
        nativePlayerDisposed = true
        playing = false
        timeObserverToken?.let { tok ->
            try { avPlayer.removeTimeObserver(tok) } catch (caughtEx19: Throwable) { if (caughtEx19 is CancellationException) throw caughtEx19; if (caughtEx19 is Error) throw caughtEx19; catchLogger.debug("Recovered exception: ${caughtEx19.message ?: caughtEx19}") }
            timeObserverToken = null
        }
        endedNotificationObserver?.let { obs ->
            try { NSNotificationCenter.defaultCenter.removeObserver(obs) } catch (caughtEx20: Throwable) { if (caughtEx20 is CancellationException) throw caughtEx20; if (caughtEx20 is Error) throw caughtEx20; catchLogger.debug("Recovered exception: ${caughtEx20.message ?: caughtEx20}") }
            endedNotificationObserver = null
        }
        try {
            avPlayer.pause()
            avPlayer.replaceCurrentItemWithPlayerItem(null)
        } catch (caughtEx21: Throwable) {
            if (caughtEx21 is CancellationException) throw caughtEx21
            if (caughtEx21 is Error) throw caughtEx21
            catchLogger.debug("Recovered exception: ${caughtEx21.message ?: caughtEx21}")
        }
        releaseActiveResourceLoaderDelegate()
        attachedAnalyzer = null
    }
}

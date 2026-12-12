@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ios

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

/**
 * Apple iOS & iPadOS (`BackendTarget.IOS` and `BackendTarget.IPadOS`) implementation of
 * [AudioPlayerNativeImpl] backed by `AVPlayer` and `AVAudioSession`.
 */
class IosAudioPlayerImpl : AudioPlayerNativeImpl {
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
        } catch (_: Throwable) {
        }
    }

    private fun configurePlaybackAudioSession() {
        try {
            val session = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, error = null)
            session.setActive(true, error = null)
        } catch (_: Throwable) {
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
            try { NSNotificationCenter.defaultCenter.removeObserver(obs) } catch (_: Throwable) {}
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
            } catch (_: Throwable) {
            }
            onMediaReadyListener?.invoke()
        } else {
            try { avPlayer.replaceCurrentItemWithPlayerItem(null) } catch (_: Throwable) {}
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
        try { avPlayer.replaceCurrentItemWithPlayerItem(null) } catch (_: Throwable) {}
        releaseActiveResourceLoaderDelegate()

        val nsUrl = resolveNsUrl(effectiveUrl)
        mediaReady = nsUrl != null || (url.isNotBlank() && resolved.resolvedUrl == null)
        val item = if (nsUrl != null) {
            try { AVPlayerItem.playerItemWithURL(nsUrl) } catch (_: Throwable) { null }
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
            try { avPlayer.replaceCurrentItemWithPlayerItem(null) } catch (_: Throwable) {}
            releaseActiveResourceLoaderDelegate()
            mediaReady = true
            val item = try { AVPlayerItem.playerItemWithURL(nsUrl) } catch (_: Throwable) { null }
            attachPlayerItem(item, options)
            return
        }
        val gen = ++sourceGeneration
        GenericUiThreading.runOnLogicAsync {
            if (nativePlayerDisposed || gen != sourceGeneration) return@runOnLogicAsync
            val readable = if (resId.type.isReadable) ResourceResolver.openReadable(resId) else null
            if (readable != null) {
                if (nativePlayerDisposed || gen != sourceGeneration) {
                    try { readable.close() } catch (_: Throwable) {}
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
        try { avPlayer.replaceCurrentItemWithPlayerItem(null) } catch (_: Throwable) {}
        releaseActiveResourceLoaderDelegate()

        val delegate = IosKNodeReadableResourceLoaderDelegate(
            readable = readable,
            mimeType = mimeType,
            contentLength = contentLength
        )
        activeResourceLoaderDelegate = delegate
        mediaReady = true
        val item = try { delegate.createPlayerItem() } catch (_: Throwable) { null }
        attachPlayerItem(item, options)
    }

    override fun play() {
        configurePlaybackAudioSession()
        playing = true
        try { avPlayer.play() } catch (_: Throwable) {}
        onPlayingStateChangedListener?.invoke(true)
    }

    override fun pause() {
        playing = false
        try { avPlayer.pause() } catch (_: Throwable) {}
        onPlayingStateChangedListener?.invoke(false)
    }

    override fun stop() {
        playing = false
        currentTimeSec = 0.0
        try {
            avPlayer.pause()
            avPlayer.seekToTime(CMTimeMakeWithSeconds(0.0, 600))
        } catch (_: Throwable) {
        }
        onPlayingStateChangedListener?.invoke(false)
    }

    override fun seekTo(seconds: Double) {
        currentTimeSec = seconds.coerceAtLeast(0.0)
        try { avPlayer.seekToTime(CMTimeMakeWithSeconds(currentTimeSec, 600)) } catch (_: Throwable) {}
        onTimeUpdateListener?.invoke(currentTimeSec)
    }

    override fun getCurrentTimeSeconds(): Double {
        val nativeSec = try { CMTimeGetSeconds(avPlayer.currentTime()) } catch (_: Throwable) { null }
        if (nativeSec != null && !nativeSec.isNaN() && !nativeSec.isInfinite() && nativeSec > 0.0) {
            currentTimeSec = nativeSec
        }
        return currentTimeSec
    }

    override fun getDurationSeconds(): Double = durationSec
    override fun isPlaying(): Boolean = playing

    override fun setVolume(volume: Float) {
        volumeLevel = volume.coerceIn(0f, 1f)
        try { avPlayer.volume = volumeLevel } catch (_: Throwable) {}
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
            try { avPlayer.removeTimeObserver(tok) } catch (_: Throwable) {}
            timeObserverToken = null
        }
        endedNotificationObserver?.let { obs ->
            try { NSNotificationCenter.defaultCenter.removeObserver(obs) } catch (_: Throwable) {}
            endedNotificationObserver = null
        }
        try {
            avPlayer.pause()
            avPlayer.replaceCurrentItemWithPlayerItem(null)
        } catch (_: Throwable) {
        }
        releaseActiveResourceLoaderDelegate()
        attachedAnalyzer = null
    }
}

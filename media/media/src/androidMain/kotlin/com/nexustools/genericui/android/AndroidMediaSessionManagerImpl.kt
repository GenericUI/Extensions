package com.nexustools.genericui.android

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.nativeimpl.system.MediaSessionManagerNativeImpl

private val catchLogger = NullLogger("genericui:media")

/**
 * Android `android.media.session.MediaSession` implementation of [MediaSessionManagerNativeImpl].
 */
internal class AndroidMediaSessionManagerImpl(
    contextProvider: () -> Context? = { AndroidViewHandle.activeContext },
    private val sessionTag: String = "GenericUIMediaSession"
) : MediaSessionManagerNativeImpl {

    private val resolveContext: () -> Context? = contextProvider
    private var platformSession: MediaSession? = null
    private var currentMetadata: MediaSessionMetadata? = null
    private var isPlaying: Boolean = false
    private var positionSec: Double = 0.0
    private var durationSec: Double = 0.0

    private var onPlay: (() -> Unit)? = null
    private var onPause: (() -> Unit)? = null
    private var onNext: (() -> Unit)? = null
    private var onPrevious: (() -> Unit)? = null
    private var onSeekTo: ((Double) -> Unit)? = null

    override var isDisposed: Boolean = false
        private set

    private val sessionCallback = object : MediaSession.Callback() {
        override fun onPlay() {
            onPlay?.invoke()
        }

        override fun onPause() {
            onPause?.invoke()
        }

        override fun onSkipToNext() {
            onNext?.invoke()
        }

        override fun onSkipToPrevious() {
            onPrevious?.invoke()
        }

        override fun onSeekTo(pos: Long) {
            onSeekTo?.invoke(pos.coerceAtLeast(0L) / 1000.0)
        }
    }

    override fun updateMetadata(metadata: MediaSessionMetadata) {
        if (isDisposed) return
        currentMetadata = metadata
        ensurePlatformSession()
        syncMetadata()
    }

    override fun updatePlaybackState(isPlaying: Boolean, positionSeconds: Double, durationSeconds: Double) {
        if (isDisposed) return
        this.isPlaying = isPlaying
        this.positionSec = positionSeconds.coerceAtLeast(0.0)
        this.durationSec = durationSeconds.coerceAtLeast(0.0)
        ensurePlatformSession()
        try { platformSession?.isActive = true } catch (caughtEx1: Throwable) { if (caughtEx1 is CancellationException) throw caughtEx1; if (caughtEx1 is Error) throw caughtEx1; catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}") }
        syncMetadata()
        syncPlaybackState()
    }

    override fun setTransportCallbacks(
        onPlay: (() -> Unit)?,
        onPause: (() -> Unit)?,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
        onSeekTo: ((Double) -> Unit)?
    ) {
        if (isDisposed) return
        this.onPlay = onPlay
        this.onPause = onPause
        this.onNext = onNext
        this.onPrevious = onPrevious
        this.onSeekTo = onSeekTo
        ensurePlatformSession()
        syncPlaybackState()
    }

    fun dispatchRemotePlay(): Boolean {
        val cb = onPlay ?: return false
        cb()
        return true
    }

    fun dispatchRemotePause(): Boolean {
        val cb = onPause ?: return false
        cb()
        return true
    }

    fun dispatchRemoteNext(): Boolean {
        val cb = onNext ?: return false
        cb()
        return true
    }

    fun dispatchRemotePrevious(): Boolean {
        val cb = onPrevious ?: return false
        cb()
        return true
    }

    fun dispatchRemoteSeekTo(seconds: Double): Boolean {
        val cb = onSeekTo ?: return false
        cb(seconds.coerceAtLeast(0.0))
        return true
    }

    private fun ensurePlatformSession() {
        if (platformSession != null) return
        val ctx = resolveContext() ?: return
        AndroidViewHandle.runOnMainThread {
            if (platformSession != null) return@runOnMainThread
            try {
                val created = MediaSession(ctx, sessionTag)
                created.setCallback(sessionCallback)
                platformSession = created
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            }
        }
    }

    private fun syncMetadata() {
        val session = platformSession ?: return
        val meta = currentMetadata ?: return
        val durMs = (durationSec * 1000.0).toLong().coerceAtLeast(0L)
        AndroidViewHandle.runOnMainThread {
            try {
                val builder = MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, meta.title)
                if (meta.artist.isNotEmpty()) {
                    builder.putString(MediaMetadata.METADATA_KEY_ARTIST, meta.artist)
                }
                if (meta.album.isNotEmpty()) {
                    builder.putString(MediaMetadata.METADATA_KEY_ALBUM, meta.album)
                }
                if (durMs > 0L) {
                    builder.putLong(MediaMetadata.METADATA_KEY_DURATION, durMs)
                }
                session.setMetadata(builder.build())
            } catch (caughtEx3: Throwable) {
                if (caughtEx3 is CancellationException) throw caughtEx3
                if (caughtEx3 is Error) throw caughtEx3
                catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
            }
        }
    }

    private fun syncPlaybackState() {
        val session = platformSession ?: return
        val posMs = (positionSec * 1000.0).toLong().coerceAtLeast(0L)
        var actions = 0L
        if (onPlay != null) actions = actions or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE
        if (onPause != null) actions = actions or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
        if (onNext != null) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (onPrevious != null) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (onSeekTo != null) actions = actions or PlaybackState.ACTION_SEEK_TO
        val stateCode = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val rate = if (isPlaying) 1.0f else 0.0f
        AndroidViewHandle.runOnMainThread {
            try {
                val pbState = PlaybackState.Builder()
                    .setActions(actions)
                    .setState(stateCode, posMs, rate)
                    .build()
                session.setPlaybackState(pbState)
            } catch (caughtEx4: Throwable) {
                if (caughtEx4 is CancellationException) throw caughtEx4
                if (caughtEx4 is Error) throw caughtEx4
                catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
            }
        }
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        val session = platformSession
        platformSession = null
        if (session != null) {
            AndroidViewHandle.runOnMainThread {
                try {
                    session.isActive = false
                    session.setCallback(null)
                    session.release()
                } catch (caughtEx5: Throwable) {
                    if (caughtEx5 is CancellationException) throw caughtEx5
                    if (caughtEx5 is Error) throw caughtEx5
                    catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
                }
            }
        }
        onPlay = null
        onPause = null
        onNext = null
        onPrevious = null
        onSeekTo = null
        currentMetadata = null
    }
}

package com.nexustools.genericui.ext.mediacontrols.web

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

private val catchLogger = NullLogger("genericui:mediacontrols")

private var activeKeyListener: dynamic = null

private fun hasNavigatorMediaSession(): Boolean =
    js("typeof navigator !== 'undefined' && navigator !== null && typeof navigator.mediaSession !== 'undefined' && navigator.mediaSession !== null") as Boolean

private fun hasWindowDocument(): Boolean =
    js("typeof window !== 'undefined' && window !== null") as Boolean

internal actual fun webInstallMediaSessionAndKeyListeners(impl: WebMediaControlsImpl) {
    if (hasNavigatorMediaSession()) {
        val ms: dynamic = js("navigator.mediaSession")
        val actions = arrayOf(
            "play",
            "pause",
            "stop",
            "previoustrack",
            "nexttrack",
            "seekto",
            "seekbackward",
            "seekforward"
        )
        for (act in actions) {
            try {
                ms.setActionHandler(act) { details: dynamic ->
                    val seekSec = (details?.seekTime as? Number)?.toDouble()
                    impl.handleMediaSessionAction(act, seekSec)
                }
            } catch (caughtEx1: Throwable) {
                if (caughtEx1 is CancellationException) throw caughtEx1
                if (caughtEx1 is Error) throw caughtEx1
                catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
            }
        }
    }
    if (hasWindowDocument() && activeKeyListener == null) {
        val win: dynamic = js("window")
        val listener: dynamic = { ev: dynamic ->
            val key = (ev?.key as? String) ?: (ev?.code as? String) ?: ""
            if (impl.handleDomMediaKey(key)) {
                if (js("typeof ev.preventDefault === 'function'") as Boolean) {
                    ev.preventDefault()
                }
            }
        }
        activeKeyListener = listener
        win.addEventListener("keydown", listener)
    }
}

internal actual fun webUninstallMediaSessionAndKeyListeners(impl: WebMediaControlsImpl) {
    if (hasNavigatorMediaSession()) {
        val ms: dynamic = js("navigator.mediaSession")
        val actions = arrayOf(
            "play",
            "pause",
            "stop",
            "previoustrack",
            "nexttrack",
            "seekto",
            "seekbackward",
            "seekforward"
        )
        for (act in actions) {
            try {
                ms.setActionHandler(act, null)
            } catch (caughtEx2: Throwable) {
                if (caughtEx2 is CancellationException) throw caughtEx2
                if (caughtEx2 is Error) throw caughtEx2
                catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
            }
        }
        try {
            ms.playbackState = "none"
        } catch (caughtEx3: Throwable) {
            if (caughtEx3 is CancellationException) throw caughtEx3
            if (caughtEx3 is Error) throw caughtEx3
            catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}")
        }
    }
    if (hasWindowDocument() && activeKeyListener != null) {
        val win: dynamic = js("window")
        win.removeEventListener("keydown", activeKeyListener)
        activeKeyListener = null
    }
}

internal actual fun webSyncMediaSessionMetadata(
    title: String,
    artist: String,
    album: String,
    artworkUrl: String
) {
    if (!hasNavigatorMediaSession()) return
    try {
        if (js("typeof MediaMetadata !== 'undefined'") as Boolean) {
            val initObj: dynamic = js("({})")
            initObj.title = title
            initObj.artist = artist
            initObj.album = album
            if (artworkUrl.isNotBlank()) {
                val artEntry: dynamic = js("({})")
                artEntry.src = artworkUrl
                initObj.artwork = arrayOf(artEntry)
            }
            val meta = js("new MediaMetadata(initObj)")
            val ms: dynamic = js("navigator.mediaSession")
            ms.metadata = meta
        }
    } catch (caughtEx4: Throwable) {
        if (caughtEx4 is CancellationException) throw caughtEx4
        if (caughtEx4 is Error) throw caughtEx4
        catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}")
    }
}

internal actual fun webSyncMediaSessionPlaybackState(
    playbackState: String,
    positionSeconds: Double,
    durationSeconds: Double,
    playbackRate: Double
) {
    if (!hasNavigatorMediaSession()) return
    try {
        val ms: dynamic = js("navigator.mediaSession")
        ms.playbackState = playbackState
        if (durationSeconds > 0.0 && (js("typeof ms.setPositionState === 'function'") as Boolean)) {
            val posState: dynamic = js("({})")
            posState.duration = durationSeconds
            posState.playbackRate = playbackRate
            posState.position = positionSeconds.coerceIn(0.0, durationSeconds)
            ms.setPositionState(posState)
        }
    } catch (caughtEx5: Throwable) {
        if (caughtEx5 is CancellationException) throw caughtEx5
        if (caughtEx5 is Error) throw caughtEx5
        catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}")
    }
}

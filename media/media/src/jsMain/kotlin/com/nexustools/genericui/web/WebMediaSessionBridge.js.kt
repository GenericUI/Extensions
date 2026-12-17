package com.nexustools.genericui.web

import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.knode.nulllogger.NullLogger

private val catchLogger = NullLogger("genericui:media")

internal actual object WebMediaSessionBridge {
    private fun hasMediaSession(): Boolean =
        WebBrowserDomBridge.isBrowserEnvironment &&
            (js("typeof navigator !== 'undefined' && navigator !== null && typeof navigator.mediaSession !== 'undefined' && navigator.mediaSession !== null") as Boolean)

    actual fun syncMetadata(title: String, artist: String, album: String, artworkUrl: String) {
        if (!hasMediaSession()) return
        try {
            if (js("typeof MediaMetadata !== 'undefined'") as Boolean) {
                val initObj: dynamic = js("({})")
                initObj.title = title
                initObj.artist = artist
                initObj.album = album
                if (artworkUrl.isNotBlank()) {
                    val art: dynamic = js("({})")
                    art.src = artworkUrl
                    initObj.artwork = arrayOf(art)
                }
                val ms: dynamic = js("navigator.mediaSession")
                ms.metadata = js("new MediaMetadata(initObj)")
            }
        } catch (caughtEx1: Throwable) {
            if (caughtEx1 is CancellationException) throw caughtEx1
            if (caughtEx1 is Error) throw caughtEx1
            catchLogger.debug("Recovered exception: ${caughtEx1.message ?: caughtEx1}")
        }
    }

    actual fun syncPlaybackState(playbackState: String, positionSeconds: Double, durationSeconds: Double) {
        if (!hasMediaSession()) return
        try {
            val ms: dynamic = js("navigator.mediaSession")
            ms.playbackState = playbackState
            if (durationSeconds > 0.0 && (js("typeof navigator.mediaSession.setPositionState === 'function'") as Boolean)) {
                val posState: dynamic = js("({})")
                posState.duration = durationSeconds
                posState.position = positionSeconds.coerceIn(0.0, durationSeconds)
                posState.playbackRate = 1.0
                ms.setPositionState(posState)
            }
        } catch (caughtEx2: Throwable) {
            if (caughtEx2 is CancellationException) throw caughtEx2
            if (caughtEx2 is Error) throw caughtEx2
            catchLogger.debug("Recovered exception: ${caughtEx2.message ?: caughtEx2}")
        }
    }

    actual fun installHandlers(
        onPlay: (() -> Unit)?,
        onPause: (() -> Unit)?,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
        onSeekTo: ((Double) -> Unit)?
    ) {
        if (!hasMediaSession()) return
        val ms: dynamic = js("navigator.mediaSession")
        try { ms.setActionHandler("play", onPlay?.let { cb -> { _: dynamic -> cb() } }) } catch (caughtEx3: Throwable) { if (caughtEx3 is CancellationException) throw caughtEx3; if (caughtEx3 is Error) throw caughtEx3; catchLogger.debug("Recovered exception: ${caughtEx3.message ?: caughtEx3}") }
        try { ms.setActionHandler("pause", onPause?.let { cb -> { _: dynamic -> cb() } }) } catch (caughtEx4: Throwable) { if (caughtEx4 is CancellationException) throw caughtEx4; if (caughtEx4 is Error) throw caughtEx4; catchLogger.debug("Recovered exception: ${caughtEx4.message ?: caughtEx4}") }
        try { ms.setActionHandler("nexttrack", onNext?.let { cb -> { _: dynamic -> cb() } }) } catch (caughtEx5: Throwable) { if (caughtEx5 is CancellationException) throw caughtEx5; if (caughtEx5 is Error) throw caughtEx5; catchLogger.debug("Recovered exception: ${caughtEx5.message ?: caughtEx5}") }
        try { ms.setActionHandler("previoustrack", onPrevious?.let { cb -> { _: dynamic -> cb() } }) } catch (caughtEx6: Throwable) { if (caughtEx6 is CancellationException) throw caughtEx6; if (caughtEx6 is Error) throw caughtEx6; catchLogger.debug("Recovered exception: ${caughtEx6.message ?: caughtEx6}") }
        try {
            ms.setActionHandler(
                "seekto",
                onSeekTo?.let { cb ->
                    { details: dynamic ->
                        val sec = (details?.seekTime as? Number)?.toDouble()
                        if (sec != null) cb(sec.coerceAtLeast(0.0))
                    }
                }
            )
        } catch (caughtEx7: Throwable) {
            if (caughtEx7 is CancellationException) throw caughtEx7
            if (caughtEx7 is Error) throw caughtEx7
            catchLogger.debug("Recovered exception: ${caughtEx7.message ?: caughtEx7}")
        }
    }

    actual fun clearSession() {
        if (!hasMediaSession()) return
        val ms: dynamic = js("navigator.mediaSession")
        for (act in arrayOf("play", "pause", "nexttrack", "previoustrack", "seekto")) {
            try { ms.setActionHandler(act, null) } catch (caughtEx8: Throwable) { if (caughtEx8 is CancellationException) throw caughtEx8; if (caughtEx8 is Error) throw caughtEx8; catchLogger.debug("Recovered exception: ${caughtEx8.message ?: caughtEx8}") }
        }
        try { ms.playbackState = "none" } catch (caughtEx9: Throwable) { if (caughtEx9 is CancellationException) throw caughtEx9; if (caughtEx9 is Error) throw caughtEx9; catchLogger.debug("Recovered exception: ${caughtEx9.message ?: caughtEx9}") }
    }
}

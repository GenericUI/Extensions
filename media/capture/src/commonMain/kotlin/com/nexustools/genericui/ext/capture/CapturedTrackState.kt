package com.nexustools.genericui.ext.capture

/**
 * Lifecycle state of a [CapturedMediaTrack] matching W3C `MediaStreamTrackState`.
 */
enum class CapturedTrackState(val w3cName: String) {
    LIVE("live"),
    ENDED("ended")
}

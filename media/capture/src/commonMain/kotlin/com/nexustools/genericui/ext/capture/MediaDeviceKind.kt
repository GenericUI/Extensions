package com.nexustools.genericui.ext.capture

/**
 * Enumerates media capture and output device kinds matching W3C `MediaDeviceKind`.
 */
enum class MediaDeviceKind(val w3cName: String) {
    AUDIO_INPUT("audioinput"),
    VIDEO_INPUT("videoinput"),
    AUDIO_OUTPUT("audiooutput");

    companion object {
        fun fromW3cName(name: String): MediaDeviceKind? =
            entries.firstOrNull { it.w3cName.equals(name, ignoreCase = true) }
    }
}

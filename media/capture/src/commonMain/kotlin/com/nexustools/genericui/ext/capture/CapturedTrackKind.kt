package com.nexustools.genericui.ext.capture

/**
 * Kind of media carried by a [CapturedMediaTrack] (`"audio"` or `"video"`).
 */
enum class CapturedTrackKind(val w3cName: String) {
    AUDIO("audio"),
    VIDEO("video");

    companion object {
        fun fromW3cName(name: String): CapturedTrackKind? =
            entries.firstOrNull { it.w3cName.equals(name, ignoreCase = true) }
    }
}

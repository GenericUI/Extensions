package com.nexustools.genericui.ext.xr

/**
 * Target ray origin/tracking mode of an [XrInputSource].
 */
enum class XrTargetRayMode(val webName: String) {
    GAZE("gaze"),
    TRACKED_POINTER("tracked-pointer"),
    SCREEN("screen"),
    TRANSIENT_POINTER("transient-pointer");

    companion object {
        fun fromWebName(name: String): XrTargetRayMode? =
            entries.firstOrNull { it.webName == name }
    }
}

package com.nexustools.genericui.ext.xr

/**
 * WebXR session presentation mode.
 */
enum class XrSessionMode(val webName: String) {
    INLINE("inline"),
    IMMERSIVE_VR("immersive-vr"),
    IMMERSIVE_AR("immersive-ar");

    companion object {
        fun fromWebName(name: String): XrSessionMode? =
            entries.firstOrNull { it.webName == name }
    }
}

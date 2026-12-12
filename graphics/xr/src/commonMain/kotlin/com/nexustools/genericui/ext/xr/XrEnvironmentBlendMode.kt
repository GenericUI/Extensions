package com.nexustools.genericui.ext.xr

/**
 * Environment compositing blend mode for an [XrSession].
 */
enum class XrEnvironmentBlendMode(val webName: String) {
    OPAQUE("opaque"),
    ALPHA_BLEND("alpha-blend"),
    ADDITIVE("additive");

    companion object {
        fun fromWebName(name: String): XrEnvironmentBlendMode? =
            entries.firstOrNull { it.webName == name }
    }
}

package com.nexustools.genericui.ext.xr

/**
 * Dominant handedness of an [XrInputSource].
 */
enum class XrHandedness(val webName: String) {
    NONE("none"),
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromWebName(name: String): XrHandedness? =
            entries.firstOrNull { it.webName == name }
    }
}

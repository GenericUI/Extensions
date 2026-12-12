package com.nexustools.genericui.ext.xr

/**
 * Eye designation for an [XrView].
 */
enum class XrEye(val webName: String) {
    NONE("none"),
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromWebName(name: String): XrEye? =
            entries.firstOrNull { it.webName == name }
    }
}

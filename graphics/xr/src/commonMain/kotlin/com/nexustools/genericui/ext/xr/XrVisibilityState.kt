package com.nexustools.genericui.ext.xr

/**
 * Visibility state of an active [XrSession].
 */
enum class XrVisibilityState(val webName: String) {
    VISIBLE("visible"),
    VISIBLE_BLURRED("visible-blurred"),
    HIDDEN("hidden");

    companion object {
        fun fromWebName(name: String): XrVisibilityState? =
            entries.firstOrNull { it.webName == name }
    }
}

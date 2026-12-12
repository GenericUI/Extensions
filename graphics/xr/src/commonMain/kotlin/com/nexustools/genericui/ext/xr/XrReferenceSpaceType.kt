package com.nexustools.genericui.ext.xr

/**
 * WebXR coordinate reference space classification.
 */
enum class XrReferenceSpaceType(val webName: String) {
    VIEWER("viewer"),
    LOCAL("local"),
    LOCAL_FLOOR("local-floor"),
    BOUNDED_FLOOR("bounded-floor"),
    UNBOUNDED("unbounded");

    companion object {
        fun fromWebName(name: String): XrReferenceSpaceType? =
            entries.firstOrNull { it.webName == name }
    }
}

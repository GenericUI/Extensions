package com.nexustools.genericui.ext.fontawesome

/**
 * Cache key uniquely identifying a lazily rasterized FontAwesome icon drawable.
 */
data class FontAwesomeCacheKey(
    val iconName: String,
    val style: FontAwesomeIconStyle,
    val sizePx: Int,
    val colorHex: String,
    val secondaryOpacity: Float = 0.4f
)

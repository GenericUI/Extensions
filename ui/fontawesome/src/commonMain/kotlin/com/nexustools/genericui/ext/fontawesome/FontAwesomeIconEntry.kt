package com.nexustools.genericui.ext.fontawesome

/**
 * Immutable metadata record for a single FontAwesome icon glyph.
 *
 * For duotone icons, [svgPath] holds the primary layer path and [secondarySvgPath] holds the
 * secondary layer path (typically rendered at reduced opacity).
 */
data class FontAwesomeIconEntry(
    val name: String,
    val codepoint: Int,
    val styles: Set<FontAwesomeIconStyle>,
    val viewBoxWidth: Int = 512,
    val viewBoxHeight: Int = 512,
    val svgPath: String,
    val secondarySvgPath: String? = null,
    val aliases: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val isPro: Boolean = false
) {
    /**
     * Returns the single Unicode glyph string corresponding to [codepoint].
     */
    fun glyphText(): String {
        if (codepoint <= 0xFFFF) {
            return codepoint.toChar().toString()
        }
        val adjusted = codepoint - 0x10000
        val high = (0xD800 + (adjusted ushr 10)).toChar()
        val low = (0xDC00 + (adjusted and 0x3FF)).toChar()
        return "$high$low"
    }

    /**
     * Returns the lowercase hex codepoint string without prefix (e.g. `"f015"`).
     */
    fun codepointHex(): String = codepoint.toString(16).lowercase()

    /**
     * Returns `true` if this entry matches [query] against its [name], [aliases], or [tags].
     */
    fun matches(query: String): Boolean {
        val normalized = query.trim().lowercase().removePrefix("fa-")
        if (normalized.isEmpty()) return true
        return name.contains(normalized) ||
            aliases.any { it.contains(normalized) } ||
            tags.any { it.contains(normalized) }
    }
}

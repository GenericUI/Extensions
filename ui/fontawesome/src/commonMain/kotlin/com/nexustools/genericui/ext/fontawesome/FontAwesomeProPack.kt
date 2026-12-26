package com.nexustools.genericui.ext.fontawesome

/**
 * Consumer-supplied **FontAwesome Pro** override pack.
 *
 * GenericUI ships only FontAwesome Free metadata and glyph definitions. Applications holding a
 * valid FontAwesome Pro license can register a [FontAwesomeProPack] with [FontAwesomeCatalog] to
 * supply licensed font binaries, Pro icon metadata, and SVG path overrides without bundling
 * proprietary assets in GenericUI itself.
 */
data class FontAwesomeProPack(
    val packId: String,
    val version: String,
    val iconEntries: Map<String, FontAwesomeIconEntry> = emptyMap(),
    val svgPathOverrides: Map<Pair<String, FontAwesomeIconStyle>, String> = emptyMap(),
    val fontBytesByStyle: Map<FontAwesomeIconStyle, ByteArray> = emptyMap(),
    val fontFamilyOverrides: Map<FontAwesomeIconStyle, String> = emptyMap()
) {
    /**
     * Resolves an entry override by normalized icon [name], or `null` if not provided by this pack.
     */
    fun findEntry(name: String): FontAwesomeIconEntry? {
        val normalized = name.trim().lowercase().removePrefix("fa-")
        return iconEntries[normalized]
    }

    /**
     * Resolves an SVG path override for [name] and [style], or `null` if absent.
     */
    fun findSvgPathOverride(name: String, style: FontAwesomeIconStyle): String? {
        val normalized = name.trim().lowercase().removePrefix("fa-")
        return svgPathOverrides[normalized to style]
    }

    /**
     * Returns the registered font family name for [style], falling back to [FontAwesomeIconStyle.fontFamily].
     */
    fun fontFamilyFor(style: FontAwesomeIconStyle): String =
        fontFamilyOverrides[style] ?: style.fontFamily

    /**
     * Returns `true` when font binary bytes are supplied for [style].
     */
    fun hasFontFor(style: FontAwesomeIconStyle): Boolean =
        fontBytesByStyle.containsKey(style)
}

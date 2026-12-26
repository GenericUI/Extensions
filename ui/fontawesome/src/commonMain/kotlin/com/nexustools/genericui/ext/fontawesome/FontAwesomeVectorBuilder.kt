package com.nexustools.genericui.ext.fontawesome

/**
 * Generates Tier 1 vector markup (SVG and Android Vector Drawable XML) for FontAwesome icons.
 */
object FontAwesomeVectorBuilder {
    /**
     * Generates a standards-compliant inline `<svg>` document for [entry].
     */
    fun toSvg(
        entry: FontAwesomeIconEntry,
        style: FontAwesomeIconStyle,
        sizePx: Int,
        colorHex: String,
        secondaryOpacity: Float = 0.4f
    ): String {
        val safeSize = sizePx.coerceAtLeast(1)
        val escapedColor = escapeXmlAttr(colorHex)
        val secondary = entry.secondarySvgPath
        val clampedOpacity = secondaryOpacity.coerceIn(0f, 1f)
        return buildString {
            append("<svg xmlns=\"http://www.w3.org/2000/svg\" ")
            append("viewBox=\"0 0 ${entry.viewBoxWidth} ${entry.viewBoxHeight}\" ")
            append("width=\"$safeSize\" height=\"$safeSize\" ")
            append("class=\"${escapeXmlAttr(style.cssClassesFor(entry.name))}\" ")
            append("role=\"img\" aria-hidden=\"true\">")
            if (style == FontAwesomeIconStyle.DUOTONE && !secondary.isNullOrBlank()) {
                append("<path fill=\"$escapedColor\" fill-opacity=\"$clampedOpacity\" d=\"${escapeXmlAttr(secondary)}\"/>")
            }
            append("<path fill=\"$escapedColor\" d=\"${escapeXmlAttr(entry.svgPath)}\"/>")
            append("</svg>")
        }
    }

    /**
     * Generates an Android `<vector>` XML drawable resource string for [entry].
     */
    fun toAndroidVectorXml(
        entry: FontAwesomeIconEntry,
        style: FontAwesomeIconStyle,
        sizePx: Int,
        colorHex: String,
        secondaryOpacity: Float = 0.4f
    ): String {
        val safeSize = sizePx.coerceAtLeast(1)
        val escapedColor = escapeXmlAttr(colorHex)
        val secondary = entry.secondarySvgPath
        val clampedOpacity = secondaryOpacity.coerceIn(0f, 1f)
        return buildString {
            append("<vector xmlns:android=\"http://schemas.android.com/apk/res/android\" ")
            append("android:width=\"${safeSize}dp\" ")
            append("android:height=\"${safeSize}dp\" ")
            append("android:viewportWidth=\"${entry.viewBoxWidth}\" ")
            append("android:viewportHeight=\"${entry.viewBoxHeight}\">")
            if (style == FontAwesomeIconStyle.DUOTONE && !secondary.isNullOrBlank()) {
                append("<path android:fillColor=\"$escapedColor\" android:fillAlpha=\"$clampedOpacity\" ")
                append("android:pathData=\"${escapeXmlAttr(secondary)}\"/>")
            }
            append("<path android:fillColor=\"$escapedColor\" ")
            append("android:pathData=\"${escapeXmlAttr(entry.svgPath)}\"/>")
            append("</vector>")
        }
    }

    private fun escapeXmlAttr(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}

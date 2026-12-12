package com.nexustools.genericui.ext.svg

/**
 * SVG `<foreignObject>` element embedding HTML/XHTML markup within an SVG viewport rectangle
 * (`x`, `y`, `width`, `height`, [contentHtml]).
 */
class SvgForeignObject(
    x: Float = 0f,
    y: Float = 0f,
    width: Float = 0f,
    height: Float = 0f,
    contentHtml: String = ""
) : SvgElement("foreignObject") {

    var x: Float = x
        set(value) {
            if (field == value) return
            field = value
            notifyMutated()
        }

    var y: Float = y
        set(value) {
            if (field == value) return
            field = value
            notifyMutated()
        }

    var width: Float = width.coerceAtLeast(0f)
        set(value) {
            val coerced = value.coerceAtLeast(0f)
            if (field == coerced) return
            field = coerced
            notifyMutated()
        }

    var height: Float = height.coerceAtLeast(0f)
        set(value) {
            val coerced = value.coerceAtLeast(0f)
            if (field == coerced) return
            field = coerced
            notifyMutated()
        }

    var contentHtml: String = contentHtml
        set(value) {
            if (field == value) return
            field = value
            notifyMutated()
        }

    override fun cloneElement(): SvgForeignObject =
        SvgForeignObject(x, y, width, height, contentHtml).also { copy ->
            copyCommonPropertiesTo(copy)
        }
}

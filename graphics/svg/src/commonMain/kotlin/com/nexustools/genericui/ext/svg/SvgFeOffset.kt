package com.nexustools.genericui.ext.svg

/**
 * SVG `<feOffset>` filter primitive (`dx`, `dy`).
 */
class SvgFeOffset(
    dx: Float = 0f,
    dy: Float = 0f
) : SvgFilterPrimitive("feOffset") {

    var dx: Float = dx
        set(value) {
            if (field == value) return
            field = value
            notifyMutated()
        }

    var dy: Float = dy
        set(value) {
            if (field == value) return
            field = value
            notifyMutated()
        }

    override fun cloneElement(): SvgFeOffset =
        SvgFeOffset(dx, dy).also { copy ->
            copyFilterPrimitivePropertiesTo(copy)
        }
}

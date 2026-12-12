package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.style.color.RgbaColor

/**
 * SVG `<feFlood>` filter primitive (`floodColor`, `floodOpacity`).
 */
class SvgFeFlood(
    floodColor: RgbaColor = RgbaColor.BLACK,
    floodOpacity: Float = 1f
) : SvgFilterPrimitive("feFlood") {

    var floodColor: RgbaColor = floodColor
        set(value) {
            if (field == value) return
            field = value
            notifyMutated()
        }

    var floodOpacity: Float = floodOpacity.coerceIn(0f, 1f)
        set(value) {
            val clamped = value.coerceIn(0f, 1f)
            if (field == clamped) return
            field = clamped
            notifyMutated()
        }

    override fun cloneElement(): SvgFeFlood =
        SvgFeFlood(floodColor, floodOpacity).also { copy ->
            copyFilterPrimitivePropertiesTo(copy)
        }
}

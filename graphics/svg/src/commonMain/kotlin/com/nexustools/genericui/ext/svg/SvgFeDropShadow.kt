package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.style.color.RgbaColor

/**
 * SVG `<feDropShadow>` filter primitive (`dx`, `dy`, `stdDeviationX`, `stdDeviationY`,
 * `floodColor`, `floodOpacity`).
 */
class SvgFeDropShadow(
    dx: Float = 2f,
    dy: Float = 2f,
    stdDeviationX: Float = 2f,
    stdDeviationY: Float = stdDeviationX,
    floodColor: RgbaColor = RgbaColor.BLACK,
    floodOpacity: Float = 1f
) : SvgFilterPrimitive("feDropShadow") {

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

    var stdDeviationX: Float = stdDeviationX.coerceAtLeast(0f)
        set(value) {
            val clamped = value.coerceAtLeast(0f)
            if (field == clamped) return
            field = clamped
            notifyMutated()
        }

    var stdDeviationY: Float = stdDeviationY.coerceAtLeast(0f)
        set(value) {
            val clamped = value.coerceAtLeast(0f)
            if (field == clamped) return
            field = clamped
            notifyMutated()
        }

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

    override fun cloneElement(): SvgFeDropShadow =
        SvgFeDropShadow(dx, dy, stdDeviationX, stdDeviationY, floodColor, floodOpacity).also { copy ->
            copyFilterPrimitivePropertiesTo(copy)
        }
}

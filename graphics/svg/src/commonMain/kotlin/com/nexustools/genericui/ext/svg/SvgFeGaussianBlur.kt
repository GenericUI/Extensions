package com.nexustools.genericui.ext.svg

/**
 * SVG `<feGaussianBlur>` filter primitive (`stdDeviation`, `edgeMode`).
 */
class SvgFeGaussianBlur(
    stdDeviationX: Float = 0f,
    stdDeviationY: Float = stdDeviationX,
    edgeMode: String = "duplicate"
) : SvgFilterPrimitive("feGaussianBlur") {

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

    var edgeMode: String = edgeMode.trim().lowercase().ifEmpty { "duplicate" }
        set(value) {
            val norm = value.trim().lowercase().ifEmpty { "duplicate" }
            if (field == norm) return
            field = norm
            notifyMutated()
        }

    fun setStdDeviation(sx: Float, sy: Float = sx) {
        stdDeviationX = sx
        stdDeviationY = sy
    }

    override fun cloneElement(): SvgFeGaussianBlur =
        SvgFeGaussianBlur(stdDeviationX, stdDeviationY, edgeMode).also { copy ->
            copyFilterPrimitivePropertiesTo(copy)
        }
}

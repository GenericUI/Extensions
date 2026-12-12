package com.nexustools.genericui.ext.svg

/**
 * SVG `<feColorMatrix>` filter primitive (`type` = `matrix` | `saturate` | `hueRotate` |
 * `luminanceToAlpha`, plus `values`).
 */
class SvgFeColorMatrix(
    type: String = "matrix",
    values: String = ""
) : SvgFilterPrimitive("feColorMatrix") {

    var type: String = normalizeType(type)
        set(value) {
            val norm = normalizeType(value)
            if (field == norm) return
            field = norm
            notifyMutated()
        }

    var values: String = values.trim()
        set(value) {
            val norm = value.trim()
            if (field == norm) return
            field = norm
            notifyMutated()
        }

    fun parsedValues(): List<Float> =
        if (values.isEmpty()) emptyList() else SvgPoint.parseNumberList(values)

    override fun cloneElement(): SvgFeColorMatrix =
        SvgFeColorMatrix(type, values).also { copy ->
            copyFilterPrimitivePropertiesTo(copy)
        }

    private companion object {
        fun normalizeType(raw: String): String = when (raw.trim().lowercase()) {
            "saturate" -> "saturate"
            "huerotate" -> "hueRotate"
            "luminancetoalpha" -> "luminanceToAlpha"
            else -> "matrix"
        }
    }
}

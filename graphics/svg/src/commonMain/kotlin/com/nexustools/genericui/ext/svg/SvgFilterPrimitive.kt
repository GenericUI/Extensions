package com.nexustools.genericui.ext.svg

/**
 * Base class for SVG `<filter>` primitive nodes (`<feGaussianBlur>`, `<feColorMatrix>`,
 * `<feOffset>`, `<feDropShadow>`, `<feFlood>`).
 */
sealed class SvgFilterPrimitive(tagName: String) : SvgElement(tagName) {

    var inSource: String = "SourceGraphic"
        set(value) {
            val norm = value.trim().ifEmpty { "SourceGraphic" }
            if (field == norm) return
            field = norm
            notifyMutated()
        }

    var result: String? = null
        set(value) {
            val norm = value?.trim()?.ifEmpty { null }
            if (field == norm) return
            field = norm
            notifyMutated()
        }

    var x: Float? = null
        set(value) {
            if (field == value) return
            field = value
            notifyMutated()
        }

    var y: Float? = null
        set(value) {
            if (field == value) return
            field = value
            notifyMutated()
        }

    var width: Float? = null
        set(value) {
            val norm = value?.coerceAtLeast(0f)
            if (field == norm) return
            field = norm
            notifyMutated()
        }

    var height: Float? = null
        set(value) {
            val norm = value?.coerceAtLeast(0f)
            if (field == norm) return
            field = norm
            notifyMutated()
        }

    protected fun copyFilterPrimitivePropertiesTo(target: SvgFilterPrimitive) {
        copyCommonPropertiesTo(target)
        target.inSource = inSource
        target.result = result
        target.x = x
        target.y = y
        target.width = width
        target.height = height
    }
}

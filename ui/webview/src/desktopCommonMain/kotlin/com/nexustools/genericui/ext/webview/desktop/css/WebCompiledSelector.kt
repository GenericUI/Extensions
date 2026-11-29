package com.nexustools.genericui.ext.webview.desktop.css

/**
 * Pre-parsed complex CSS selector chain with specificity, rightmost bucket key, optional pseudo-element,
 * and optional leading relative combinator (for `:has(> ...)`, `:has(+ ...)`, `:has(~ ...)`).
 */
data class WebCompiledSelector(
    val compounds: List<WebCompiledCompound>,
    val combinators: List<Char>,
    val specificityIds: Int,
    val specificityAttrs: Int,
    val specificityTypes: Int,
    val bucketKind: Byte,
    val bucketKey: String? = null,
    val pseudoElement: String? = null,
    val leadingCombinator: Char? = null,
    val rawSelectorText: String = ""
) : Comparable<WebCompiledSelector> {

    val specificityPacked: Int
        get() = specificityIds * 10000 + specificityAttrs * 100 + specificityTypes

    override fun compareTo(other: WebCompiledSelector): Int {
        if (specificityIds != other.specificityIds) return specificityIds.compareTo(other.specificityIds)
        if (specificityAttrs != other.specificityAttrs) return specificityAttrs.compareTo(other.specificityAttrs)
        return specificityTypes.compareTo(other.specificityTypes)
    }

    companion object {
        const val BUCKET_UNIVERSAL: Byte = 0
        const val BUCKET_TAG: Byte = 1
        const val BUCKET_CLASS: Byte = 2
        const val BUCKET_ID: Byte = 3
    }
}

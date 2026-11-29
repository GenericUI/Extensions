package com.nexustools.genericui.ext.webview.desktop.css

/**
 * Compiled `An+B [of S]` matcher for `:nth-child`, `:nth-last-child`, `:nth-of-type`, and `:nth-last-of-type`.
 */
data class WebCompiledNthMatcher(
    val a: Int,
    val b: Int,
    val fromEnd: Boolean,
    val sameType: Boolean,
    val filterSelectors: List<WebCompiledSelector> = emptyList()
) {
    /**
     * Evaluates whether a 1-based child index [oneBasedIndex] matches `a*n + b` for `n >= 0`.
     */
    fun matchesIndex(oneBasedIndex: Int): Boolean {
        if (oneBasedIndex < 1) return false
        if (a == 0) return oneBasedIndex == b
        val diff = oneBasedIndex - b
        return if (a > 0) {
            diff >= 0 && diff % a == 0
        } else {
            diff <= 0 && diff % (-a) == 0
        }
    }
}

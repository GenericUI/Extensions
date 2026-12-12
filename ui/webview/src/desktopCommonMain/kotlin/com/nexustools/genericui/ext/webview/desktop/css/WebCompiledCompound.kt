package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.style.css.CssAttributeMatcher

/**
 * Pre-parsed compound selector segment inside a [WebCompiledSelector], eliminating per-element string lexing.
 */
data class WebCompiledCompound(
    val tagName: String? = null,
    val ids: List<String> = emptyList(),
    val classes: List<String> = emptyList(),
    val attributes: List<CssAttributeMatcher> = emptyList(),
    val pseudoMask: Long = 0L,
    val nthMatchers: List<WebCompiledNthMatcher> = emptyList(),
    val notSelectors: List<WebCompiledSelector> = emptyList(),
    val isSelectorGroups: List<List<WebCompiledSelector>> = emptyList(),
    val whereSelectorGroups: List<List<WebCompiledSelector>> = emptyList(),
    val hasSelectorGroups: List<List<WebCompiledSelector>> = emptyList(),
    val hostSelectors: List<WebCompiledSelector> = emptyList(),
    val slottedSelectors: List<WebCompiledSelector> = emptyList(),
    val pseudoElement: String? = null
) {
    companion object {
        const val PSEUDO_ROOT: Long = 1L shl 0
        const val PSEUDO_SCOPE: Long = 1L shl 1
        const val PSEUDO_EMPTY: Long = 1L shl 2
        const val PSEUDO_HOVER: Long = 1L shl 3
        const val PSEUDO_FOCUS: Long = 1L shl 4
        const val PSEUDO_FOCUS_VISIBLE: Long = 1L shl 5
        const val PSEUDO_FOCUS_WITHIN: Long = 1L shl 6
        const val PSEUDO_ACTIVE: Long = 1L shl 7
        const val PSEUDO_CHECKED: Long = 1L shl 8
        const val PSEUDO_INDETERMINATE: Long = 1L shl 9
        const val PSEUDO_DISABLED: Long = 1L shl 10
        const val PSEUDO_ENABLED: Long = 1L shl 11
        const val PSEUDO_REQUIRED: Long = 1L shl 12
        const val PSEUDO_OPTIONAL: Long = 1L shl 13
        const val PSEUDO_VALID: Long = 1L shl 14
        const val PSEUDO_INVALID: Long = 1L shl 15
        const val PSEUDO_LINK: Long = 1L shl 16
        const val PSEUDO_FIRST_CHILD: Long = 1L shl 17
        const val PSEUDO_LAST_CHILD: Long = 1L shl 18
        const val PSEUDO_ONLY_CHILD: Long = 1L shl 19
        const val PSEUDO_FIRST_OF_TYPE: Long = 1L shl 20
        const val PSEUDO_LAST_OF_TYPE: Long = 1L shl 21
        const val PSEUDO_ONLY_OF_TYPE: Long = 1L shl 22
        const val PSEUDO_HOST: Long = 1L shl 23
        const val PSEUDO_SLOTTED: Long = 1L shl 24
        const val PSEUDO_IN_RANGE: Long = 1L shl 25
        const val PSEUDO_OUT_OF_RANGE: Long = 1L shl 26
        const val PSEUDO_READ_WRITE: Long = 1L shl 27
        const val PSEUDO_READ_ONLY: Long = 1L shl 28
        const val PSEUDO_UNKNOWN_NEVER: Long = 1L shl 62
    }
}

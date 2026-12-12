package com.nexustools.genericui.ext.alien

/**
 * Structured layout role classification for an [AlienWidgetNode] container or widget,
 * eliminating brittle string comparisons on `componentClassPrefix` inside [AlienLayoutEngine],
 * [AlienCssStyleResolver], and [com.nexustools.genericui.ext.alien.impl.ImageAlienImpl].
 */
enum class AlienLayoutKind {
    DEFAULT,
    ROOT,
    PAGE,
    HORIZONTAL_STACK,
    VERTICAL_STACK,
    GRID_ROW,
    LAZY_GRID,
    SPLIT_PANE,
    NAVBAR,
    MENUBAR,
    BUTTON_GROUP,
    INPUT_GROUP,
    HORIZONTAL_RULE;

    val isRootOrPage: Boolean
        get() = this == ROOT || this == PAGE

    val isDefaultBootstrapHorizontalRow: Boolean
        get() = this == HORIZONTAL_STACK ||
            this == GRID_ROW ||
            this == NAVBAR ||
            this == MENUBAR ||
            this == BUTTON_GROUP ||
            this == INPUT_GROUP

    val disablesW3cFlexAutoDispatch: Boolean
        get() = this == GRID_ROW ||
            this == SPLIT_PANE ||
            this == NAVBAR ||
            this == MENUBAR ||
            this == BUTTON_GROUP ||
            this == INPUT_GROUP

    val defaultStackGapPx: Int
        get() = if (this == HORIZONTAL_STACK || this == VERTICAL_STACK) 8 else 0

    companion object {
        /**
         * Resolves the canonical [AlienLayoutKind] from an optional legacy [prefix] and HTML [tagName].
         */
        fun fromComponentClassPrefix(
            prefix: String,
            tagName: String = ""
        ): AlienLayoutKind {
            val normalized = prefix.trim().lowercase()
            if (tagName.equals("hr", ignoreCase = true) || normalized == "hr") {
                return HORIZONTAL_RULE
            }
            return when (normalized) {
                "alien-root" -> ROOT
                "page" -> PAGE
                "hstack" -> HORIZONTAL_STACK
                "vstack" -> VERTICAL_STACK
                "row" -> GRID_ROW
                "lazy-grid" -> LAZY_GRID
                "split-pane" -> SPLIT_PANE
                "navbar" -> NAVBAR
                "menubar" -> MENUBAR
                "btn-group" -> BUTTON_GROUP
                "input-group" -> INPUT_GROUP
                else -> DEFAULT
            }
        }
    }
}

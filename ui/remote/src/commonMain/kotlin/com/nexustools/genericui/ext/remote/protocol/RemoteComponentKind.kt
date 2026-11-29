package com.nexustools.genericui.ext.remote.protocol

/**
 * Discriminator for all GenericUI component types synchronized across the remote protocol.
 */
enum class RemoteComponentKind(val code: Int) {
    WINDOW(1),
    MENU_BAR(2),
    MENU(3),
    MENU_ITEM(4),
    CONTEXT_MENU(5),
    DOCK_WORKSPACE(6),
    DOCK_AREA(7),
    DOCK_GROUP(8),
    DOCK_PANEL(9),
    DOCK_WINDOW(10),
    TOOL_PALETTE(11),
    CONTAINER(12),
    STYLED_CONTAINER(13),
    STYLED_COMPONENT(14),
    BOOK_CONTAINER(15),
    SCROLL_VIEW(16),
    DIVIDER(17),
    TEXT(18),
    MARKDOWN_VIEW(19),
    IMAGE(20),
    TABLE(21),
    BUTTON(22),
    STYLED_BUTTON(23),
    DROPDOWN(24),
    TEXT_INPUT(25),
    STYLED_TEXT_INPUT(26),
    SELECT(27),
    CHECKBOX(28),
    RANGE_SLIDER(29),
    TAB(30),
    TAB_CONTAINER(31),
    NAVBAR(32),
    BOTTOM_NAVIGATION_BAR(33),
    PROGRESS_BAR(34),
    SPINNER(35),
    POPOVER(36),
    DIALOG_WINDOW(37),
    LAZY_LIST(38),
    LAZY_GRID(39),
    TREE_VIEW(40),
    EXTENSION(100);

    companion object {
        fun fromCode(code: Int): RemoteComponentKind =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown RemoteComponentKind code: $code")
    }
}

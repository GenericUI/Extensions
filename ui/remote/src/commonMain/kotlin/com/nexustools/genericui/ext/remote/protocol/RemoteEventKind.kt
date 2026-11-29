package com.nexustools.genericui.ext.remote.protocol

/**
 * Event types forwarded from real client GenericUI components back to server-side peers.
 */
enum class RemoteEventKind(val code: Byte) {
    CLICK(1),
    DOUBLE_CLICK(2),
    CONTEXT_MENU(3),
    POINTER_DOWN(4),
    POINTER_MOVE(5),
    POINTER_UP(6),
    POINTER_ENTER(7),
    POINTER_LEAVE(8),
    WHEEL(9),
    KEY_DOWN(10),
    KEY_UP(11),
    VALUE_CHANGED(12),
    SUBMIT(13),
    CHECKED_CHANGED(14),
    SELECTION_CHANGED(15),
    SLIDER_VALUE_CHANGED(16),
    TAB_SELECTED(17),
    TAB_CLOSE_REQUESTED(18),
    TAB_CLOSE_CLICKED(19),
    TAB_TITLE_EDITED(20),
    DROPDOWN_ITEM_SELECTED(21),
    BOTTOM_NAV_ITEM_SELECTED(22),
    TOOL_SELECTED(23),
    COLORS_SWAPPED(24),
    PANEL_COLLAPSED_CHANGED(25),
    DOCK_WINDOW_CLOSE_REQUESTED(26),
    DIALOG_CLOSED(27),
    TREE_NODE_SELECTED(28),
    TREE_NODE_DOUBLE_CLICKED(29),
    WINDOW_RESIZE(30),
    WINDOW_STATE_CHANGED(31),
    WINDOW_FOCUS_CHANGED(32),
    WINDOW_CLOSE_REQUESTED(33),
    SCROLL(34),
    EXTENSION_EVENT(35);

    companion object {
        fun fromCode(code: Byte): RemoteEventKind =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("Unknown RemoteEventKind code: $code")
    }
}

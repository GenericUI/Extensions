package com.nexustools.genericui.ext.overlay

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.KeyShortcut

/**
 * Represents a keyboard shortcut binding handled by [OverlayInputRouter].
 */
data class OverlayShortcutBinding(
    val id: String,
    val key: String,
    val ctrlKey: Boolean = false,
    val shiftKey: Boolean = false,
    val altKey: Boolean = false,
    val metaKey: Boolean = false,
    val allowRepeat: Boolean = true,
    val allowInTextInput: Boolean = false,
    val enabled: () -> Boolean = { true },
    val action: (OverlayState, OverlayActions) -> Unit
) {
    fun matches(event: KeyEvent): Boolean {
        if (!allowRepeat && event.isRepeat) return false
        if (event.ctrlKey != ctrlKey ||
            event.shiftKey != shiftKey ||
            event.altKey != altKey ||
            event.metaKey != metaKey
        ) {
            return false
        }
        val normalizedTarget = KeyEvent.normalizeKeyName(key)
        if (normalizedTarget.isEmpty()) return false
        val eventKey = KeyEvent.normalizeKeyName(event.key)
        val eventCode = KeyEvent.normalizeKeyName(event.code)
        return eventKey.equals(normalizedTarget, ignoreCase = true) ||
            eventCode.equals(normalizedTarget, ignoreCase = true)
    }

    internal fun toKeyShortcut(): KeyShortcut = KeyShortcut(
        key = KeyEvent.normalizeKeyName(key),
        ctrlOrCmd = false,
        shift = shiftKey,
        alt = altKey,
        ctrl = ctrlKey,
        meta = metaKey,
        fn = false,
        allowRepeat = allowRepeat
    )
}

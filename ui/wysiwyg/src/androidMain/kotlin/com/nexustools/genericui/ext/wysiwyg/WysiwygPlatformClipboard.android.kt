package com.nexustools.genericui.ext.wysiwyg

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

internal actual object WysiwygPlatformClipboard {
    @Volatile
    private var inMemoryText: String? = null

    actual fun getText(): String? {
        val osText = try {
            val manager = resolveClipboardManager()
            val clip = manager?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0)?.coerceToText(resolveApplicationContext())?.toString()
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
        return osText ?: inMemoryText
    }

    actual fun setText(text: String) {
        inMemoryText = text
        try {
            val manager = resolveClipboardManager()
            manager?.setPrimaryClip(ClipData.newPlainText("wysiwyg", text))
        } catch (_: Throwable) {
            // Headless unit test environments fall back to inMemoryText.
        }
    }

    private fun resolveClipboardManager(): ClipboardManager? {
        val ctx = resolveApplicationContext() ?: return null
        return ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }

    private fun resolveApplicationContext(): Context? {
        return try {
            val activityThread = Class.forName("android.app.ActivityThread")
            val currentApp = activityThread.getMethod("currentApplication").invoke(null)
            currentApp as? Context
        } catch (_: Throwable) {
            null
        }
    }
}

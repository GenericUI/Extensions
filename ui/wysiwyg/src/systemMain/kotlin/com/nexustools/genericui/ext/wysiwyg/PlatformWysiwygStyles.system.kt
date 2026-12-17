package com.nexustools.genericui.ext.wysiwyg

internal actual fun ensureWysiwygSystemStylesInstalled() {
    com.nexustools.genericui.system.style.BlinkStyleEngine.ensureInstalled()
}

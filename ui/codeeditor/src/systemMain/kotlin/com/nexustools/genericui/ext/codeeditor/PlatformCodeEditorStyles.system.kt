package com.nexustools.genericui.ext.codeeditor

internal actual fun ensureCodeEditorSystemStylesInstalled() {
    com.nexustools.genericui.system.style.BlinkStyleEngine.ensureInstalled()
}

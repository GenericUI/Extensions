package com.nexustools.genericui.ext.overlay

internal actual fun ensureOverlaySystemStylesInstalled() {
    com.nexustools.genericui.system.style.BlinkStyleEngine.ensureInstalled()
}

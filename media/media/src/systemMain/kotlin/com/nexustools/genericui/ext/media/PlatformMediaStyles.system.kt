package com.nexustools.genericui.ext.media

internal actual fun ensureMediaSystemStylesInstalled() {
    com.nexustools.genericui.system.style.BlinkStyleEngine.ensureInstalled()
}

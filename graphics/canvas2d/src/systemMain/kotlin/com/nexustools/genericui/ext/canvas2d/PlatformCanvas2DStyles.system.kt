package com.nexustools.genericui.ext.canvas2d

internal actual fun ensureCanvas2DSystemStylesInstalled() {
    com.nexustools.genericui.system.style.BlinkStyleEngine.ensureInstalled()
}

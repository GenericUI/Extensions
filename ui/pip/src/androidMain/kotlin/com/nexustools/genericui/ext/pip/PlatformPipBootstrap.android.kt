package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.ext.pip.android.AndroidPipProvider

internal actual object PlatformPipBootstrap {
    actual fun ensureDefaultRegistered() {
        AndroidPipProvider.register()
    }

    actual fun ensureSystemStylesInstalled() {
        com.nexustools.genericui.system.style.BlinkStyleEngine.ensureInstalled()
    }
}

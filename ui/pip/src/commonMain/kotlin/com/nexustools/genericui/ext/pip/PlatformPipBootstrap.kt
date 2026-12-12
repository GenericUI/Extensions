package com.nexustools.genericui.ext.pip

internal expect object PlatformPipBootstrap {
    fun ensureDefaultRegistered()
    fun ensureSystemStylesInstalled()
}

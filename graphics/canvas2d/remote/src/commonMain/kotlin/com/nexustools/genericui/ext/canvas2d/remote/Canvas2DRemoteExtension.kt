package com.nexustools.genericui.ext.canvas2d.remote

import com.nexustools.genericui.ext.remote.RemoteExtension
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import kotlin.concurrent.Volatile

/**
 * Companion installer registering [Canvas2DRemoteProxyHandler] with `:extensions:ui:remote`.
 */
object Canvas2DRemoteExtension {
    const val EXTENSION_KEY: String = "canvas2d"

    @Volatile
    private var installed: Boolean = false

    fun install() {
        RemoteExtension.install()
        RemoteComponentRegistry.registerHandler(Canvas2DRemoteProxyHandler())
        installed = true
    }

    fun isInstalled(): Boolean = installed
}

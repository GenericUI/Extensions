package com.nexustools.genericui.ext.canvas3d.remote

import com.nexustools.genericui.ext.remote.RemoteExtension
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import kotlin.concurrent.Volatile

/**
 * Companion installer registering [Canvas3DRemoteProxyHandler] with `:extensions:ui:remote`.
 */
object Canvas3DRemoteExtension {
    const val EXTENSION_KEY: String = "canvas3d"

    @Volatile
    private var installed: Boolean = false

    fun install() {
        RemoteExtension.install()
        RemoteComponentRegistry.registerHandler(Canvas3DRemoteProxyHandler())
        installed = true
    }

    fun isInstalled(): Boolean = installed
}

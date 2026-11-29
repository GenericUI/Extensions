package com.nexustools.genericui.ext.media.remote

import com.nexustools.genericui.ext.remote.RemoteExtension
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import kotlin.concurrent.Volatile

/**
 * Companion installer registering [MediaRemoteProxyHandler] with `:extensions:ui:remote`.
 */
object MediaRemoteExtension {
    const val EXTENSION_KEY: String = "media"

    @Volatile
    private var installed: Boolean = false

    fun install() {
        RemoteExtension.install()
        RemoteComponentRegistry.registerHandler(MediaRemoteProxyHandler())
        installed = true
    }

    fun isInstalled(): Boolean = installed
}

package com.nexustools.genericui.ext.svg.remote

import com.nexustools.genericui.ext.remote.RemoteExtension
import com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry
import kotlin.concurrent.Volatile

/**
 * Companion installer registering [SvgRemoteProxyHandler] with `:extensions:ui:remote`.
 */
object SvgRemoteExtension {
    const val EXTENSION_KEY: String = "svg"

    @Volatile
    private var installed: Boolean = false

    fun install() {
        RemoteExtension.install()
        RemoteComponentRegistry.registerHandler(SvgRemoteProxyHandler())
        installed = true
    }

    fun isInstalled(): Boolean = installed
}

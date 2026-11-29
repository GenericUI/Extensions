package com.nexustools.genericui.ext.remote

import kotlin.concurrent.Volatile

/**
 * Installer and runtime marker for GenericUI Remote UI (`:extensions:ui:remote`).
 *
 * Companion `:remote` extensions (`canvas2d:remote`, `canvas3d:remote`, `svg:remote`,
 * `media:remote`) register themselves into [com.nexustools.genericui.ext.remote.spi.RemoteComponentRegistry]
 * during application startup alongside this module.
 */
object RemoteExtension {
    @Volatile
    private var installed: Boolean = false

    fun install() {
        installed = true
    }

    fun isInstalled(): Boolean = installed
}

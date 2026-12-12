package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.ext.daemongui.DaemonGuiOptions

/**
 * Resolves the co-bundled daemon [DaemonLaunchTarget] from `daemongui-bundle.properties`
 * without bare-name or `PATH` fallbacks.
 */
expect object DaemonExecutableLocator {
    fun resolve(options: DaemonGuiOptions): DaemonLaunchTarget
}

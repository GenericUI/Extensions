package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.daemongui.DaemonGuiOptions

/**
 * `webMain` [DaemonExecutableLocator] failing fast in browser targets.
 */
actual object DaemonExecutableLocator {
    actual fun resolve(options: DaemonGuiOptions): DaemonLaunchTarget {
        throw UnsupportedBackendCapabilityException(
            capability = "daemon-executable-locator",
            backendName = "web",
            message = "Local daemon executable resolution is unsupported in browser environments."
        )
    }
}

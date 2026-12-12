package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.daemongui.DaemonGuiOptions
import com.nexustools.knode.modules.os.KNodeOs

/**
 * `mobileMain` [DaemonExecutableLocator] failing fast on sandboxed mobile targets.
 */
actual object DaemonExecutableLocator {
    actual fun resolve(options: DaemonGuiOptions): DaemonLaunchTarget {
        throw UnsupportedBackendCapabilityException(
            capability = "daemon-executable-locator",
            backendName = KNodeOs.platform(),
            message = "Local daemon executable resolution is unsupported on mobile target '${KNodeOs.platform()}'."
        )
    }
}

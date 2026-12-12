package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException

/**
 * `webMain` [DaemonProcessSpawner] failing fast in browser targets (JS / WasmJS).
 */
actual object PlatformDaemonProcessSpawner : DaemonProcessSpawner {

    actual override val isSupported: Boolean = false

    actual override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        throw UnsupportedBackendCapabilityException(
            capability = "daemon-process-spawning",
            backendName = "web",
            message = "Local daemon process spawning is unsupported in browser environments."
        )
    }
}

package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.modules.os.KNodeOs

/**
 * `mobileMain` [DaemonProcessSpawner] failing fast on sandboxed mobile targets (Android/iOS).
 */
actual object PlatformDaemonProcessSpawner : DaemonProcessSpawner {

    actual override val isSupported: Boolean = false

    actual override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        throw UnsupportedBackendCapabilityException(
            capability = "daemon-process-spawning",
            backendName = KNodeOs.platform(),
            message = "Local daemon process spawning is unsupported on mobile target '${KNodeOs.platform()}'."
        )
    }
}

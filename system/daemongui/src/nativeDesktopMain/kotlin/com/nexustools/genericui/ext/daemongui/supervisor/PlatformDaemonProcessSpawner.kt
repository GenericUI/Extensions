package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.knode.model.KNodeSpawnOptions
import com.nexustools.knode.modules.childprocess.KNodeChildProcessModuleImpl
import com.nexustools.knode.modules.os.KNodeOs

/**
 * `nativeDesktopMain` [DaemonProcessSpawner] backed by `knode:modules:child-process`.
 */
actual object PlatformDaemonProcessSpawner : DaemonProcessSpawner {

    actual override val isSupported: Boolean = true

    actual override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        val exe = when (val target = spec.launchTarget) {
            is DaemonLaunchTarget.NativeExecutable -> target.path.trim()
            is DaemonLaunchTarget.JvmMainClass -> throw UnsupportedBackendCapabilityException(
                capability = "daemon-jvm-launch",
                backendName = KNodeOs.platform(),
                message = "Cannot launch JVM daemon main class '${target.mainClass}' on native desktop target '${KNodeOs.platform()}'."
            )
            null -> spec.executablePath.trim()
        }
        if (exe.isEmpty()) {
            throw DaemonExecutableNotFoundException("DaemonSpec.executablePath must not be blank.")
        }
        val options = KNodeSpawnOptions(
            cwd = spec.workingDir,
            env = spec.env.takeIf { it.isNotEmpty() },
            windowsHide = true
        )
        val child = KNodeChildProcessModuleImpl.spawn(exe, spec.args, options)
        return KNodeDaemonProcessHandle(child)
    }
}

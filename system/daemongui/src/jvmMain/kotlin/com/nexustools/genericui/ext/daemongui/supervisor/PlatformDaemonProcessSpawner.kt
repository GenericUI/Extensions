package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.knode.model.KNodeSpawnOptions
import com.nexustools.knode.modules.childprocess.KNodeChildProcessModuleImpl
import com.nexustools.knode.runtime.KNodeProcess

/**
 * `jvmMain` [DaemonProcessSpawner] backed by `knode:modules:child-process`, launching
 * co-bundled JVM daemons with `-Djava.awt.headless=true` and `-cp <classpath>`.
 */
actual object PlatformDaemonProcessSpawner : DaemonProcessSpawner {

    actual override val isSupported: Boolean = true

    actual override fun spawn(spec: DaemonSpec): DaemonProcessHandle {
        val (command, launchArgs) = when (val target = spec.launchTarget) {
            is DaemonLaunchTarget.JvmMainClass -> {
                val javaExe = target.javaExecutable.trim()
                if (javaExe.isEmpty()) {
                    throw DaemonExecutableNotFoundException("DaemonLaunchTarget.JvmMainClass.javaExecutable must not be blank.")
                }
                val cp = target.classpath.trim()
                if (cp.isEmpty()) {
                    throw DaemonExecutableNotFoundException("DaemonLaunchTarget.JvmMainClass.classpath must not be blank.")
                }
                val mainCls = target.mainClass.trim()
                if (mainCls.isEmpty()) {
                    throw DaemonExecutableNotFoundException("DaemonLaunchTarget.JvmMainClass.mainClass must not be blank.")
                }
                javaExe to (listOf("-Djava.awt.headless=true", "-cp", cp, mainCls) + spec.args)
            }
            is DaemonLaunchTarget.NativeExecutable -> target.path.trim() to spec.args
            null -> spec.executablePath.trim() to spec.args
        }
        if (command.isEmpty()) {
            throw DaemonExecutableNotFoundException("DaemonSpec.executablePath must not be blank.")
        }
        val mergedEnv = if (spec.env.isNotEmpty()) {
            linkedMapOf<String, String>().apply {
                putAll(KNodeProcess.env)
                putAll(spec.env)
            }
        } else {
            null
        }
        val options = KNodeSpawnOptions(
            cwd = spec.workingDir,
            env = mergedEnv,
            windowsHide = true
        )
        val child = KNodeChildProcessModuleImpl.spawn(command, launchArgs, options)
        return KNodeDaemonProcessHandle(child)
    }
}

package com.nexustools.genericui.ext.gpuprocess

import com.nexustools.genericui.exception.GenericUiException
import java.io.File

/**
 * JVM Swing target launcher resolution using the active JDK `java` executable and classpath.
 */
internal actual object DesktopGpuProcessTarget {
    actual fun shouldLaunchSubprocess(config: GpuProcessConfig, transport: GpuProcessTransport): Boolean =
        transport is KNodeGpuProcessTransport && config.swingSubprocessMode

    actual fun resolveCommandAndArgs(config: GpuProcessConfig, commonArgs: List<String>): Pair<String, List<String>> {
        val javaHome = System.getProperty("java.home")?.takeIf { it.isNotBlank() }
            ?: throw GenericUiException("System property 'java.home' is unavailable for spawning GPU JVM subprocess.")
        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val javaBin = File(javaHome, if (isWindows) "bin/java.exe" else "bin/java")
        if (!javaBin.isFile) {
            throw GenericUiException("Unable to locate JVM executable '${javaBin.absolutePath}' for GPU subprocess.")
        }
        val classpath = System.getProperty("java.class.path")?.takeIf { it.isNotBlank() }
            ?: throw GenericUiException("System property 'java.class.path' is empty for spawning GPU JVM subprocess.")

        val jvmArgs = ArrayList<String>(8 + commonArgs.size).apply {
            add("-Djava.awt.headless=true")
            add("-Dapple.awt.UIElement=true")
            add("-cp")
            add(classpath)
            add(config.resolveSwingMainClass())
            addAll(commonArgs)
        }
        return javaBin.absolutePath to jvmArgs
    }
}

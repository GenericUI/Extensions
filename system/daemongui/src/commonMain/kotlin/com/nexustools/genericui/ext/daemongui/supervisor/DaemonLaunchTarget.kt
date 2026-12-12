package com.nexustools.genericui.ext.daemongui.supervisor

/**
 * Resolved launch target for a co-bundled daemon process.
 */
sealed class DaemonLaunchTarget {
    /**
     * Native desktop executable binary located next to the GUI executable (or in `Contents/MacOS`).
     */
    data class NativeExecutable(val path: String) : DaemonLaunchTarget()

    /**
     * Co-bundled JVM main class located inside the GUI's single executable JAR.
     */
    data class JvmMainClass(
        val javaExecutable: String,
        val classpath: String,
        val mainClass: String
    ) : DaemonLaunchTarget()
}

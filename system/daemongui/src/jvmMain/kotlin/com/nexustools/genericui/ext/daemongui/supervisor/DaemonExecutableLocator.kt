package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.ext.daemongui.DaemonGuiOptions
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * `jvmMain` [DaemonExecutableLocator] reading `META-INF/genericui/daemongui/daemongui-bundle.properties`
 * from the runtime classpath and resolving the current `java` executable, classpath, and daemon main class.
 */
actual object DaemonExecutableLocator {

    internal const val BUNDLE_RESOURCE_PATH: String = "META-INF/genericui/daemongui/daemongui-bundle.properties"

    actual fun resolve(options: DaemonGuiOptions): DaemonLaunchTarget =
        resolveFromEnvironment(options)

    internal fun resolveFromEnvironment(
        options: DaemonGuiOptions,
        resourceStreamProvider: (String) -> InputStream? = ::openClasspathResource,
        javaExecutableProvider: () -> String = ::resolveCurrentJavaExecutable,
        classpathProvider: () -> String? = { System.getProperty("java.class.path") }
    ): DaemonLaunchTarget {
        val stream = resourceStreamProvider(BUNDLE_RESOURCE_PATH)
            ?: throw DaemonExecutableNotFoundException(
                "Missing classpath resource '$BUNDLE_RESOURCE_PATH' for daemon '${options.daemonId}'."
            )
        val content = stream.use { it.bufferedReader(StandardCharsets.UTF_8).readText() }
        val props = DaemonBundlePropertiesParser.parse(content)

        val launchKind = props["daemon.launchKind"]?.trim()?.lowercase()
        if (launchKind != "jvm") {
            throw DaemonExecutableNotFoundException(
                "Expected JVM daemon bundle (daemon.launchKind=jvm) in '$BUNDLE_RESOURCE_PATH', found '${launchKind ?: "<missing>"}'."
            )
        }

        val mainClass = props["daemon.jvmMainClass"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw DaemonExecutableNotFoundException(
                "Classpath resource '$BUNDLE_RESOURCE_PATH' is missing 'daemon.jvmMainClass'."
            )

        val javaExe = javaExecutableProvider().trim()
        if (javaExe.isEmpty() || !File(javaExe).isFile) {
            throw DaemonExecutableNotFoundException(
                "Unable to locate JVM executable for daemon '$mainClass' (resolved: '$javaExe')."
            )
        }

        val classpath = classpathProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw DaemonExecutableNotFoundException(
                "System property 'java.class.path' is empty; cannot launch co-bundled JVM daemon '$mainClass'."
            )

        return DaemonLaunchTarget.JvmMainClass(
            javaExecutable = javaExe,
            classpath = classpath,
            mainClass = mainClass
        )
    }

    private fun openClasspathResource(resourcePath: String): InputStream? =
        Thread.currentThread().contextClassLoader?.getResourceAsStream(resourcePath)
            ?: DaemonExecutableLocator::class.java.classLoader?.getResourceAsStream(resourcePath)
            ?: ClassLoader.getSystemResourceAsStream(resourcePath)

    private fun resolveCurrentJavaExecutable(): String {
        val fromProcess = ProcessHandle.current().info().command().orElse(null)?.trim()
        if (!fromProcess.isNullOrEmpty() && File(fromProcess).isFile) {
            return fromProcess
        }
        val javaHome = System.getProperty("java.home")?.trim().orEmpty()
        if (javaHome.isEmpty()) return ""
        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val exeName = if (isWindows) "java.exe" else "java"
        return File(javaHome, "bin/$exeName").absolutePath
    }
}

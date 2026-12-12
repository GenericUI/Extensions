package com.nexustools.genericui.ext.daemongui.supervisor

import com.nexustools.genericui.ext.daemongui.DaemonGuiOptions
import com.nexustools.knode.daemon.DaemonIpcBridge
import com.nexustools.knode.daemon.DaemonLifecycleState
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URLClassLoader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

@JestSuite
val daemonJvmLocatorAndSpawnSuite: JestSuiteNode = jestSuite("DaemonJvmLocatorAndSpawnTest") {

    it("resolves JVM main class from classpath resource and fails fast when missing or malformed", timeoutMs = 10_000L) {
        val opts = DaemonGuiOptions(daemonId = "jvm-d", daemonExecutableName = "jvm-d")

        var missingThrew = false
        try {
            DaemonExecutableLocator.resolveFromEnvironment(
                options = opts,
                resourceStreamProvider = { null }
            )
        } catch (_: DaemonExecutableNotFoundException) {
            missingThrew = true
        }
        expect(missingThrew).toBe(true)

        var wrongKindThrew = false
        try {
            DaemonExecutableLocator.resolveFromEnvironment(
                options = opts,
                resourceStreamProvider = {
                    ByteArrayInputStream("daemon.launchKind=native\n".toByteArray(StandardCharsets.UTF_8))
                }
            )
        } catch (_: DaemonExecutableNotFoundException) {
            wrongKindThrew = true
        }
        expect(wrongKindThrew).toBe(true)

        var missingMainThrew = false
        try {
            DaemonExecutableLocator.resolveFromEnvironment(
                options = opts,
                resourceStreamProvider = {
                    ByteArrayInputStream("daemon.launchKind=jvm\n".toByteArray(StandardCharsets.UTF_8))
                }
            )
        } catch (_: DaemonExecutableNotFoundException) {
            missingMainThrew = true
        }
        expect(missingMainThrew).toBe(true)

        val resolved = DaemonExecutableLocator.resolveFromEnvironment(
            options = opts,
            resourceStreamProvider = {
                ByteArrayInputStream(
                    """
                    daemon.launchKind=jvm
                    daemon.jvmMainClass=com.example.daemon.MainKt
                    """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                )
            }
        )
        expect(resolved is DaemonLaunchTarget.JvmMainClass).toBe(true)
        val jvmTarget = resolved as DaemonLaunchTarget.JvmMainClass
        expect(jvmTarget.mainClass).toBe("com.example.daemon.MainKt")
        expect(File(jvmTarget.javaExecutable).isFile).toBe(true)
        expect(jvmTarget.classpath.isNotEmpty()).toBe(true)
    }

    it("spawns a real child JVM from a test jar using DaemonHost, pings via DaemonIpcBridge, and shuts down", timeoutMs = 20_000L) {
        val tmpDir = Files.createTempDirectory("daemongui-jvm-spawn-").toFile()
        try {
            val mainClassFqn = "com.nexustools.genericui.ext.daemongui.supervisor.SyntheticJvmDaemonMainKt"
            val testJar = File(tmpDir, "synthetic-daemon-bundle.jar")
            JarOutputStream(FileOutputStream(testJar)).use { jos ->
                jos.putNextEntry(JarEntry(DaemonExecutableLocator.BUNDLE_RESOURCE_PATH))
                jos.write(
                    """
                    daemon.launchKind=jvm
                    daemon.jvmMainClass=$mainClassFqn
                    daemon.id=synthetic-jvm-daemon
                    """.trimIndent().toByteArray(StandardCharsets.UTF_8)
                )
                jos.closeEntry()
            }

            val runtimeDir = File(tmpDir, "runtime").apply { mkdirs() }
            val endpoint = "daemongui-jvm-test-${ProcessHandle.current().pid()}"
            val bridge = DaemonIpcBridge()

            val target = URLClassLoader(arrayOf(testJar.toURI().toURL()), null).use { jarLoader ->
                DaemonExecutableLocator.resolveFromEnvironment(
                    options = DaemonGuiOptions(
                        daemonId = "synthetic-jvm-daemon",
                        daemonExecutableName = "synthetic-jvm-daemon",
                        ipcEndpointName = endpoint,
                        runtimeDir = runtimeDir.absolutePath
                    ),
                    resourceStreamProvider = { path -> jarLoader.getResourceAsStream(path) },
                    classpathProvider = {
                        testJar.absolutePath + File.pathSeparator + System.getProperty("java.class.path")
                    }
                )
            } as DaemonLaunchTarget.JvmMainClass

            val exitDeferred = CompletableDeferred<Int?>()
            val supervisor = DaemonSupervisor(
                initialSpec = DaemonSpec(
                    daemonId = "synthetic-jvm-daemon",
                    displayName = "Synthetic JVM Daemon",
                    executablePath = target.javaExecutable,
                    runtimeDir = runtimeDir.absolutePath,
                    ipcEndpoint = endpoint,
                    restartOnCrash = false,
                    healthCheckIntervalMs = 0L,
                    launchTarget = target
                )
            )
            supervisor.addListener(object : DaemonSupervisorListener {
                override fun onStateChanged(previous: DaemonLifecycleState, current: DaemonLifecycleState, reason: String?) {
                    if (current == DaemonLifecycleState.STOPPED || current == DaemonLifecycleState.CRASHED) {
                        if (!exitDeferred.isCompleted) {
                            exitDeferred.complete(0)
                        }
                    }
                }
            })

            try {
                supervisor.start()
                expect(supervisor.state).toEqual(DaemonLifecycleState.RUNNING)

                var connected = false
                withTimeout(10_000L) {
                    while (!connected) {
                        connected = bridge.connectClientAsync(endpoint, runtimeDir.absolutePath, timeoutMs = 500)
                        if (!connected) delay(100L)
                    }
                }
                expect(connected).toBe(true)

                val health = bridge.ping(timeoutMs = 5_000L)
                expect(health.healthy).toBe(true)
                expect(health.message).toBe("synthetic-jvm-daemon-ok")

                val status = bridge.getStatus(timeoutMs = 5_000L)
                expect(status.daemonId).toBe("synthetic-jvm-daemon")

                expect(bridge.shutdown(gracefulTimeoutMs = 5_000L)).toBe(true)
                withTimeout(10_000L) { exitDeferred.await() }
            } finally {
                bridge.close()
                supervisor.stop("Test cleanup")
                supervisor.dispose()
            }
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}

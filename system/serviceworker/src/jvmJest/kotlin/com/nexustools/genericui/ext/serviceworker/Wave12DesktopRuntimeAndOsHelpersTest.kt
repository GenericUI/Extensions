package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.File
import java.nio.file.Files

private class W12DesktopWorker : ServiceWorker()

@JestSuite
val wave12DesktopRuntimeAndOsHelpersSuite: JestSuiteNode = jestSuite("Wave12DesktopRuntimeAndOsHelpersTest") {

    afterEach {
        DesktopOsHelpers.releaseSingleInstanceLock()
        ServiceWorkerExtension.resetForTests()
    }

    it("covers DesktopOsHelpers XDG/macOS/Windows paths, file/sleep helpers, and DesktopServiceWorkerRuntime live connect/probe/autostart branches", timeoutMs = 15_000L) {
        val tempDir = Files.createTempDirectory("w12-desk-rt-").toFile()
        val appId = "com.w12.desk.${System.nanoTime()}"
        val appId2 = "com.w12.desk2.${System.nanoTime()}"
        try {
            val homeDir = File(tempDir, "home").apply { mkdirs() }

            // 1. Linux XDG_RUNTIME_DIR -> XDG_DATA_HOME -> .local/share
            val xdgRuntime = File(tempDir, "xdg-run").apply { mkdirs() }
            val xdgData = File(tempDir, "xdg-data").apply { mkdirs() }
            val xdgCfg = File(tempDir, "xdg-cfg").apply { mkdirs() }
            expect(
                DesktopOsHelpers.runtimeDataDirectoryFor("com.w12.lin", "Linux", homeDir.absolutePath) { key ->
                    when (key) {
                        "XDG_RUNTIME_DIR" -> xdgRuntime.absolutePath
                        "XDG_DATA_HOME" -> xdgData.absolutePath
                        "XDG_CONFIG_HOME" -> xdgCfg.absolutePath
                        else -> null
                    }
                }.startsWith(xdgRuntime.absolutePath)
            ).toBe(true)
            expect(
                DesktopOsHelpers.runtimeDataDirectoryFor("com.w12.lin", "Linux", homeDir.absolutePath) { key ->
                    if (key == "XDG_DATA_HOME") xdgData.absolutePath else null
                }.startsWith(xdgData.absolutePath)
            ).toBe(true)
            expect(
                DesktopOsHelpers.runtimeDataDirectoryFor("com.w12.lin", "Linux", homeDir.absolutePath) { null }
                    .contains(".local")
            ).toBe(true)

            // macOS runtimeDataDirectoryFor
            expect(
                DesktopOsHelpers.runtimeDataDirectoryFor("com.w12.mac", "Mac OS X", homeDir.absolutePath) { null }
                    .contains("Application Support")
            ).toBe(true)

            // ensureDirectoryExists, atomicWriteTextFile, readTextFileOrNull, deleteFileIfExists, sleepMillis
            val nestedDir = File(tempDir, "a/b/c")
            expect(DesktopOsHelpers.ensureDirectoryExists(nestedDir.absolutePath)).toBe(true)
            expect(DesktopOsHelpers.ensureDirectoryExists(nestedDir.absolutePath)).toBe(true)
            val dataFile = File(nestedDir, "sample.txt")
            expect(DesktopOsHelpers.atomicWriteTextFile(dataFile.absolutePath, "hello-w12", ownerOnlyPermissions = true)).toBe(true)
            expect(DesktopOsHelpers.readTextFileOrNull(dataFile.absolutePath)).toEqual("hello-w12")
            expect(DesktopOsHelpers.readTextFileOrNull(nestedDir.absolutePath)).toBeNull()
            expect(DesktopOsHelpers.deleteFileIfExists(dataFile.absolutePath)).toBe(true)
            expect(DesktopOsHelpers.deleteFileIfExists(dataFile.absolutePath)).toBe(false)
            DesktopOsHelpers.sleepMillis(1L)

            val rt = DesktopServiceWorkerRuntime(BackendTarget.Swing)
            try {
                expect(rt.isSupported).toBe(true)
                expect(rt.supportsMultipleWindows).toBe(true)
                expect(rt.supportsFragmentLaunch).toBe(true)
                expect(rt.supportsDialogFragments).toBe(true)
                expect(rt.supportsSystemTray).toBe(true)
                expect(rt.supportsOngoingNotification).toBe(false)
                expect(rt.supportsAutostart).toBe(true)
                expect(rt.currentBackendTarget()).toEqual(BackendTarget.Swing)

                val optsNoWorkerClass = ServiceWorkerOptions(
                    appId = appId,
                    appName = "W12Desk",
                    hasWorker = true,
                    openWindowOnLaunch = false,
                    swingWorkerMainClass = ""
                )
                // No endpoint yet, no worker binary -> prepareDesktopMainLaunch returns false
                expect(rt.prepareDesktopMainLaunch(emptyArray(), optsNoWorkerClass, "w12-sw")).toBe(false)
                // setAutostartEnabled fallback to currentExecutablePath() when swingWorkerMainClass is blank
                expect(rt.setAutostartEnabled(optsNoWorkerClass, true)).toBe(true)
                expect(rt.setAutostartEnabled(optsNoWorkerClass, false)).toBe(true)

                // Start a live host, then connectClient + sendClientEnvelope + ensureBackgroundStarted (probeEndpointAlive!)
                val epDir = File(DesktopOsHelpers.runtimeDataDirectory(appId)).apply { mkdirs() }
                val epFile = File(epDir, "serviceworker-endpoint.json")
                val worker = W12DesktopWorker()
                val host = DesktopServiceWorkerHost(
                    options = optsNoWorkerClass,
                    worker = worker,
                    endpointFilePath = epFile.absolutePath,
                    mainBinaryBaseName = "w12-main",
                    swingMainClassFqn = "GeneratedSwingMain",
                    stopEventLoop = {},
                    lockRelease = {},
                    spawnLauncher = { _, _, _ -> false }
                )
                expect(host.start()).toBe(true)
                worker.attachAndStart(host, optsNoWorkerClass)
                try {
                    expect(rt.ensureBackgroundStarted(optsNoWorkerClass, null)).toBe(true)
                    expect(rt.connectClient(optsNoWorkerClass, {}, {})).toBe(true)
                    expect(
                        rt.sendClientEnvelope(
                            ServiceWorkerEnvelope(
                                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                                typeId = "kotlin.String",
                                payload = BinaryValue.ofString("hello-ipc")
                            )
                        )
                    ).toBe(true)
                    rt.disconnectClient()
                } finally {
                    worker.performStop()
                    host.shutdown()
                }

                // runDesktopWorkerMain with single-segment worker class ("WorkerOnly" -> "GeneratedSwingMain")
                val opts2 = optsNoWorkerClass.copy(appId = appId2, swingWorkerMainClass = "WorkerOnly")
                expect(
                    rt.runDesktopWorkerMain(
                        args = emptyArray(),
                        options = opts2,
                        workerFactory = { W12DesktopWorker() },
                        backendInit = {},
                        eventLoopRunner = {},
                        eventLoopStopper = {},
                        mainBinaryBaseName = "w12-main"
                    )
                ).toEqual(0)
            } finally {
                rt.resetRuntimeState()
            }
        } finally {
            DesktopOsHelpers.releaseSingleInstanceLock()
            File(DesktopOsHelpers.runtimeDataDirectory(appId)).deleteRecursively()
            File(DesktopOsHelpers.runtimeDataDirectory(appId2)).deleteRecursively()
            tempDir.deleteRecursively()
        }
    }
}

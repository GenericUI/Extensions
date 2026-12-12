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
        DesktopOsHelpers.resetOverridesForTests()
        DesktopOsHelpers.releaseSingleInstanceLock()
        ServiceWorkerExtension.resetForTests()
    }

    it("covers DesktopOsHelpers XDG/macOS/Windows paths, file/sleep helpers, and DesktopServiceWorkerRuntime live connect/probe/autostart branches", timeoutMs = 15_000L) {
        val tempDir = Files.createTempDirectory("w12-desk-rt-").toFile()
        try {
            val homeDir = File(tempDir, "home").apply { mkdirs() }
            DesktopOsHelpers.userHomeOverrideForTests = homeDir.absolutePath

            // 1. Linux XDG_RUNTIME_DIR -> XDG_DATA_HOME -> .local/share + XDG_CONFIG_HOME
            DesktopOsHelpers.osNameOverrideForTests = "Linux"
            val xdgRuntime = File(tempDir, "xdg-run").apply { mkdirs() }
            val xdgData = File(tempDir, "xdg-data").apply { mkdirs() }
            val xdgCfg = File(tempDir, "xdg-cfg").apply { mkdirs() }
            DesktopOsHelpers.envOverrideForTests = { key ->
                when (key) {
                    "XDG_RUNTIME_DIR" -> xdgRuntime.absolutePath
                    "XDG_DATA_HOME" -> xdgData.absolutePath
                    "XDG_CONFIG_HOME" -> xdgCfg.absolutePath
                    else -> null
                }
            }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.w12.lin").startsWith(xdgRuntime.absolutePath)).toBe(true)

            DesktopOsHelpers.envOverrideForTests = { key -> if (key == "XDG_DATA_HOME") xdgData.absolutePath else null }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.w12.lin").startsWith(xdgData.absolutePath)).toBe(true)

            DesktopOsHelpers.envOverrideForTests = { null }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.w12.lin").contains(".local")).toBe(true)

            // macOS runtimeDataDirectory
            DesktopOsHelpers.osNameOverrideForTests = "Mac OS X"
            expect(DesktopOsHelpers.runtimeDataDirectory("com.w12.mac").contains("Application Support")).toBe(true)

            // ensureDirectoryExists, atomicWriteTextFile, readTextFileOrNull, deleteFileIfExists, sleepMillis, resolvePosixUid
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
            DesktopOsHelpers.resolvePosixUid()

            // Linux systemctlCandidatesForTests fallback when systemd unit exists but systemctl missing
            DesktopOsHelpers.osNameOverrideForTests = "Linux"
            DesktopOsHelpers.envOverrideForTests = { key -> if (key == "XDG_CONFIG_HOME") xdgCfg.absolutePath else null }
            val unitDir = File(xdgCfg, "systemd/user").apply { mkdirs() }
            File(unitDir, "com.w12.svc.service").writeText("[Unit]\nDescription=W12\n", Charsets.UTF_8)
            DesktopOsHelpers.systemctlCandidatesForTests = listOf(File(tempDir, "missing-systemctl").absolutePath)
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w12.svc")).toBe(false)

            // 2. DesktopServiceWorkerRuntime capability properties + connectClient + sendClientEnvelope + probeEndpointAlive + autostart fallback
            DesktopOsHelpers.osNameOverrideForTests = "Windows 11"
            val localAppData = File(tempDir, "win-local").apply { mkdirs() }
            val appData = File(tempDir, "win-roam").apply { mkdirs() }
            DesktopOsHelpers.envOverrideForTests = { key ->
                when (key) {
                    "LOCALAPPDATA" -> localAppData.absolutePath
                    "APPDATA" -> appData.absolutePath
                    else -> null
                }
            }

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

                val appId = "com.w12.desk.${System.nanoTime()}"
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
                val appId2 = "com.w12.desk2.${System.nanoTime()}"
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
                rt.resetForTests()
            }
        } finally {
            DesktopOsHelpers.resetOverridesForTests()
            DesktopOsHelpers.releaseSingleInstanceLock()
            tempDir.deleteRecursively()
        }
    }
}

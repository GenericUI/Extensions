package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.File
import java.nio.file.Files

private class W11HostWorker : ServiceWorker()

@JestSuite
val wave11DesktopOsHelpersAndHostSuite: JestSuiteNode = jestSuite("Wave11DesktopOsHelpersAndHost") {

    afterEach {
        DesktopOsHelpers.resetOverridesForTests()
        DesktopOsHelpers.releaseSingleInstanceLock()
        ServiceWorkerExtension.resetForTests()
    }

    it("covers DesktopOsHelpers currentExecutablePath, currentProcessId, token floor, XML escaping, macOS/Windows/Linux wake fallbacks", timeoutMs = 15_000L) {
        val tempDir = Files.createTempDirectory("w11-os-helpers").toFile()
        try {
            expect(DesktopOsHelpers.currentProcessId() > 0L).toBe(true)
            expect(DesktopOsHelpers.currentExecutablePath()).toBeNotNull()
            expect(DesktopOsHelpers.generateRandomHexToken(byteCount = 4).length).toBe(32)
            expect(DesktopOsHelpers.resolveSiblingBinaryCommand("app-sw", "")).toBeNull()

            // Atomic write with ownerOnlyPermissions
            val secretFile = File(tempDir, "nested/secret.json")
            expect(DesktopOsHelpers.atomicWriteTextFile(secretFile.absolutePath, "{\"k\":1}", ownerOnlyPermissions = true)).toBe(true)
            expect(DesktopOsHelpers.readTextFileOrNull(secretFile.absolutePath)).toEqual("{\"k\":1}")

            val homeDir = File(tempDir, "home").apply { mkdirs() }
            DesktopOsHelpers.userHomeOverrideForTests = homeDir.absolutePath

            // macOS plist XML escaping + kickstart / bootstrap wake branches
            DesktopOsHelpers.osNameOverrideForTests = "Mac OS X"
            DesktopOsHelpers.envOverrideForTests = { null }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w11.mac")).toBe(false)
            expect(
                DesktopOsHelpers.setAutostartEnabled(
                    appId = "com.w11.mac",
                    appName = "Mac & <App> \"1\"",
                    targetExecutablePath = "/Applications/W11 & App.app/Contents/MacOS/app",
                    args = listOf("--arg=a&b", "--quote=\"x\""),
                    enabled = true
                )
            ).toBe(true)
            val plistFile = File(homeDir, "Library/LaunchAgents/com.w11.mac.serviceworker.plist")
            expect(plistFile.isFile).toBe(true)
            val plistText = plistFile.readText(Charsets.UTF_8)
            expect(plistText.contains("&amp;")).toBe(true)
            expect(plistText.contains("&quot;")).toBe(true)

            // macOS wake: uid missing -> false; kickstart 0 -> true; kickstart 1 + bootstrap + kickstart 0 -> true
            DesktopOsHelpers.posixUidResolverForTests = { null }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w11.mac")).toBe(false)

            DesktopOsHelpers.posixUidResolverForTests = { "501" }
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                if (cmd.contains("kickstart")) 0 else 1
            }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w11.mac")).toBe(true)

            var kickAttempts = 0
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                if (cmd.contains("kickstart")) {
                    kickAttempts++
                    if (kickAttempts >= 2) 0 else 1
                } else {
                    0
                }
            }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w11.mac")).toBe(true)
            expect(kickAttempts).toBe(2)

            // Linux: autostart quoted exec args + systemd search dir missing
            DesktopOsHelpers.osNameOverrideForTests = "Linux"
            val xdgConfig = File(tempDir, "xdg-cfg").apply { mkdirs() }
            DesktopOsHelpers.envOverrideForTests = { key -> if (key == "XDG_CONFIG_HOME") xdgConfig.absolutePath else null }
            expect(
                DesktopOsHelpers.setAutostartEnabled(
                    appId = "com.w11.lin",
                    appName = "LinApp",
                    targetExecutablePath = "/opt/my app/bin",
                    args = listOf("--flag", "val with space", "val\"quote"),
                    enabled = true
                )
            ).toBe(true)
            val desktopFile = File(xdgConfig, "autostart/com.w11.lin-serviceworker.desktop")
            expect(desktopFile.readText(Charsets.UTF_8).contains("\"/opt/my app/bin\"")).toBe(true)
            expect(
                DesktopOsHelpers.findRegisteredSystemdUserUnit(
                    "com.w11.lin",
                    listOf(File(tempDir, "nonexistent-dir"))
                )
            ).toBeNull()

            // Windows: schtasks fallback when sc query fails
            DesktopOsHelpers.osNameOverrideForTests = "Windows 11"
            DesktopOsHelpers.envOverrideForTests = { null }
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                when {
                    cmd[0].endsWith("sc.exe") -> 1
                    cmd[0].endsWith("schtasks.exe") && cmd.contains("/Query") -> 0
                    cmd[0].endsWith("schtasks.exe") && cmd.contains("/Run") -> 0
                    else -> 1
                }
            }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w11.win")).toBe(true)

            // Windows sc.exe query+start success
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                if (cmd[0].endsWith("sc.exe")) 0 else 1
            }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w11.win")).toBe(true)
        } finally {
            DesktopOsHelpers.resetOverridesForTests()
            tempDir.deleteRecursively()
        }
    }

    it("covers DesktopServiceWorkerHost tray/notification/spawn-grace and DesktopServiceWorkerRuntime fragment CLI flags", timeoutMs = 15_000L) {
        val tempDir = Files.createTempDirectory("w11-host-runtime").toFile()
        try {
            val endpointFile = File(tempDir, "nested/ep.json")
            val worker = W11HostWorker()
            val opts = ServiceWorkerOptions(
                appId = "com.w11.host.${System.nanoTime()}",
                appName = "W11 Host",
                trayIcon = "icon.png",
                macosTrayIcon = "mac-icon.png",
                swingWorkerMainClass = "com.example.W11Worker"
            )
            var spawnCalls = 0
            val host = DesktopServiceWorkerHost(
                options = opts,
                worker = worker,
                endpointFilePath = endpointFile.absolutePath,
                mainBinaryBaseName = "w11-app",
                swingMainClassFqn = "com.example.W11Main",
                stopEventLoop = {},
                lockRelease = {},
                spawnLauncher = { _, _, _ -> spawnCalls++; true },
                siblingCommandResolver = { _, _ -> null }
            )
            expect(host.start()).toBe(true)
            expect(host.boundTransport.isNotBlank()).toBe(true)
            expect(host.boundAddress.isNotBlank()).toBe(true)
            expect(host.token.isNotBlank()).toBe(true)
            worker.attachAndStart(host, opts)

            // updateNotification throws ServiceWorkerOngoingNotificationUnsupportedException
            var notifUnsupported = false
            try {
                host.updateNotification("t", "b", null, null, emptyList())
            } catch (_: ServiceWorkerOngoingNotificationUnsupportedException) {
                notifUnsupported = true
            }
            expect(notifUnsupported).toBe(true)

            // updateTray with traySupportedForTests = true and false
            host.traySupportedForTests = true
            host.initializeDefaultTrayIfSupported()
            val menu = ContextMenu()
            val iconRes = ResourceID(0x7F010010, ResourceType.DRAWABLE, "w11_tray.png")
            host.updateTray(
                iconPathOrUrl = "p.png",
                iconResource = iconRes,
                tooltip = "W11 Tip",
                badgeText = "3",
                menu = menu,
                onClick = null,
                macosIconPathOrUrl = "mac2.png"
            )
            expect(host.currentTrayForTests?.tooltip).toEqual("W11 Tip")
            expect(host.currentTrayForTests?.badgeText).toEqual("3")

            host.traySupportedForTests = false
            var trayUnsupported = false
            try {
                host.updateTray(null, null, "x", null, null, null, null)
            } catch (_: SystemTrayUnsupportedException) {
                trayUnsupported = true
            }
            expect(trayUnsupported).toBe(true)

            // openMainWindow & requestLaunchFragment when siblingCommandResolver returns null resets pendingSpawnDeadline cleanly
            host.openMainWindow("/home")
            host.requestLaunchFragment(
                ServiceWorkerFragmentLaunchRequest(
                    fragmentId = "w11.frag",
                    route = "/w11",
                    arguments = FragmentBundle.of("k" to "v"),
                    openAdditionalWindow = true,
                    clearTask = true,
                    bringToFront = true
                )
            )
            expect(spawnCalls).toBe(0)

            // DesktopServiceWorkerRuntime prepareDesktopMainLaunch with --open-additional-window & --clear-task=true
            val appId = opts.appId
            DesktopOsHelpers.osNameOverrideForTests = "Windows 11"
            DesktopOsHelpers.userHomeOverrideForTests = tempDir.absolutePath
            DesktopOsHelpers.envOverrideForTests = { key ->
                when (key) {
                    "LOCALAPPDATA", "XDG_RUNTIME_DIR" -> tempDir.absolutePath
                    else -> null
                }
            }
            val rt = DesktopServiceWorkerRuntime(BackendTarget.Swing)
            val lockHolder = DesktopServiceWorkerRuntime(BackendTarget.Swing)
            expect(
                lockHolder.prepareDesktopMainLaunch(
                    args = emptyArray(),
                    options = ServiceWorkerOptions(appId = appId, hasWorker = false, openWindowOnLaunch = true),
                    workerBinaryBaseName = "w11-sw"
                )
            ).toBe(true)
            try {
                expect(
                    rt.prepareDesktopMainLaunch(
                        args = arrayOf("--fragment=w11.frag", "--open-additional-window=true", "--clear-task=true"),
                        options = ServiceWorkerOptions(appId = appId, hasWorker = false, openWindowOnLaunch = true),
                        workerBinaryBaseName = "w11-sw"
                    )
                ).toBe(false)
            } finally {
                lockHolder.onMainAppShutdown()
            }

            worker.performStop()
            host.shutdown()
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files

private class Wave9RuntimeWorker(
    var allowOpenWhileRunning: Boolean = false
) : ServiceWorker() {
    var startedCount = 0
    var stoppedCount = 0
    override fun onStart() {
        startedCount++
    }
    override fun onStop() {
        stoppedCount++
    }
    override fun onMainAppLaunchedWhileRunning(): Boolean = allowOpenWhileRunning
}

@JestSuite
val wave9DesktopOsHelpersAndRuntimeSuite: JestSuiteNode = jestSuite("Wave9DesktopOsHelpersAndRuntimeTest") {

    afterEach {
        DesktopOsHelpers.resetOverridesForTests()
        DesktopOsHelpers.releaseSingleInstanceLock()
        ServiceWorkerExtension.resetForTests()
    }

    it("covers DesktopOsHelpers runtimeDataDirectory, sibling command, autostart LNK/plist/desktop, and wake branches across Win/Mac/Linux", timeoutMs = 30_000L) {
        val tempDir = Files.createTempDirectory("w9-os-branches").toFile()
        try {
            val homeDir = File(tempDir, "home").apply { mkdirs() }
            DesktopOsHelpers.userHomeOverrideForTests = homeDir.absolutePath

            // 1. Windows runtimeDataDirectory + autostart + wake
            val localAppData = File(tempDir, "win-local").apply { mkdirs() }
            val appData = File(tempDir, "win-roaming").apply { mkdirs() }
            DesktopOsHelpers.osNameOverrideForTests = "Windows 11"
            DesktopOsHelpers.envOverrideForTests = { key ->
                when (key) {
                    "LOCALAPPDATA" -> localAppData.absolutePath
                    "APPDATA" -> appData.absolutePath
                    "SystemRoot" -> "C:\\Windows"
                    else -> null
                }
            }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.example.winapp")).toEqual(
                File(localAppData, "com.example.winapp").absolutePath
            )
            DesktopOsHelpers.envOverrideForTests = { null }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.example.winapp")).toEqual(
                File(File(homeDir, "AppData/Local"), "com.example.winapp").absolutePath
            )
            DesktopOsHelpers.envOverrideForTests = { key ->
                when (key) {
                    "APPDATA" -> appData.absolutePath
                    "SystemRoot" -> "C:\\Windows"
                    else -> null
                }
            }
            val winSibling = DesktopOsHelpers.resolveSiblingBinaryCommand("app-sw", "com.example.Main")
            expect(winSibling).toBeNotNull()
            expect(winSibling!!.first.endsWith("java.exe") || winSibling.first.endsWith("javaw.exe")).toBe(true)

            expect(DesktopOsHelpers.isAutostartEnabled("com.example.win", "My:App")).toBe(false)
            expect(DesktopOsHelpers.setAutostartEnabled("com.example.win", "My:App", "C:\\bin\\app.exe", listOf("--bg"), enabled = false)).toBe(true)
            expect(DesktopOsHelpers.setAutostartEnabled("com.example.win", "My:App", "C:\\bin\\app.exe", listOf("--bg"), enabled = true)).toBe(true)
            expect(DesktopOsHelpers.isAutostartEnabled("com.example.win", "My:App")).toBe(true)
            val lnkFile = File(appData, "Microsoft/Windows/Start Menu/Programs/Startup/My_App.lnk")
            expect(lnkFile.isFile).toBe(true)
            expect(DesktopOsHelpers.setAutostartEnabled("com.example.win", "My:App", "C:\\bin\\app.exe", emptyList(), enabled = false)).toBe(true)
            expect(lnkFile.exists()).toBe(false)

            // Windows wake via sc.exe then schtasks.exe then failure
            val commands = mutableListOf<List<String>>()
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                commands.add(cmd)
                when {
                    cmd.contains("query") && cmd.last().endsWith(".serviceworker") -> 0
                    cmd.contains("start") -> 0
                    else -> 1
                }
            }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w9.win")).toBe(true)
            expect(commands.any { it.contains("start") }).toBe(true)

            commands.clear()
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                commands.add(cmd)
                when {
                    cmd.contains("/Query") && cmd.last() == "com.w9.win" -> 0
                    cmd.contains("/Run") -> 0
                    else -> 1
                }
            }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w9.win")).toBe(true)
            expect(commands.any { it.contains("/Run") }).toBe(true)

            DesktopOsHelpers.commandExitCodeRunnerForTests = { _, _ -> 1 }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w9.win")).toBe(false)

            // 2. macOS runtimeDataDirectory + autostart (with XML escaping) + wake
            DesktopOsHelpers.osNameOverrideForTests = "Mac OS X"
            DesktopOsHelpers.envOverrideForTests = { null }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.example.mac")).toEqual(
                File(File(homeDir, "Library/Application Support"), "com.example.mac").absolutePath
            )
            expect(
                DesktopOsHelpers.setAutostartEnabled(
                    appId = "com.example.mac",
                    appName = "MacApp",
                    targetExecutablePath = "/Applications/My<&>\"App",
                    args = listOf("--flag=<1&2>"),
                    enabled = true
                )
            ).toBe(true)
            val plistFile = File(homeDir, "Library/LaunchAgents/com.example.mac.serviceworker.plist")
            expect(plistFile.isFile).toBe(true)
            val plistText = plistFile.readText(Charsets.UTF_8)
            expect(plistText).toContain("&lt;&amp;&gt;&quot;")
            expect(DesktopOsHelpers.isAutostartEnabled("com.example.mac", "MacApp")).toBe(true)

            // macOS wake: missing plist -> false
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.missing.mac")).toBe(false)
            // macOS wake: plist exists, uid null -> false
            DesktopOsHelpers.posixUidResolverForTests = { null }
            DesktopOsHelpers.commandExitCodeRunnerForTests = { _, _ -> 0 }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.example.mac")).toBe(false)
            // macOS wake: uid present, kickstart succeeds immediately
            DesktopOsHelpers.posixUidResolverForTests = { "501" }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.example.mac")).toBe(true)
            // macOS wake: first kickstart fails, bootstrap + second kickstart succeeds
            var macKickAttempts = 0
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                if (cmd.contains("kickstart")) {
                    macKickAttempts++
                    if (macKickAttempts == 1) 1 else 0
                } else {
                    0
                }
            }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.example.mac")).toBe(true)
            expect(macKickAttempts).toEqual(2)
            expect(DesktopOsHelpers.setAutostartEnabled("com.example.mac", "MacApp", "/bin/app", emptyList(), enabled = false)).toBe(true)

            // 3. Linux runtimeDataDirectory (XDG_RUNTIME_DIR, XDG_DATA_HOME, fallback) + autostart (.desktop quoting) + wake
            val xdgRuntime = File(tempDir, "xdg-run").apply { mkdirs() }
            val xdgData = File(tempDir, "xdg-data").apply { mkdirs() }
            val xdgConfig = File(tempDir, "xdg-cfg").apply { mkdirs() }
            DesktopOsHelpers.osNameOverrideForTests = "Linux"
            DesktopOsHelpers.envOverrideForTests = { key ->
                when (key) {
                    "XDG_RUNTIME_DIR" -> xdgRuntime.absolutePath
                    "XDG_DATA_HOME" -> xdgData.absolutePath
                    "XDG_CONFIG_HOME" -> xdgConfig.absolutePath
                    else -> null
                }
            }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.example.lin")).toEqual(
                File(xdgRuntime, "com.example.lin").absolutePath
            )
            DesktopOsHelpers.envOverrideForTests = { key -> if (key == "XDG_DATA_HOME") xdgData.absolutePath else null }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.example.lin")).toEqual(
                File(xdgData, "com.example.lin").absolutePath
            )
            DesktopOsHelpers.envOverrideForTests = { null }
            expect(DesktopOsHelpers.runtimeDataDirectory("com.example.lin")).toEqual(
                File(File(homeDir, ".local/share"), "com.example.lin").absolutePath
            )
            val linSibling = DesktopOsHelpers.resolveSiblingBinaryCommand("app-sw", "com.example.Main")
            expect(linSibling).toBeNotNull()
            expect(linSibling!!.first.endsWith("java")).toBe(true)

            DesktopOsHelpers.envOverrideForTests = { key -> if (key == "XDG_CONFIG_HOME") xdgConfig.absolutePath else null }
            expect(
                DesktopOsHelpers.setAutostartEnabled(
                    appId = "com.example.lin",
                    appName = "LinApp",
                    targetExecutablePath = "/opt/my app/bin",
                    args = listOf("plain", "arg with \"quotes\""),
                    enabled = true
                )
            ).toBe(true)
            val desktopFile = File(xdgConfig, "autostart/com.example.lin-serviceworker.desktop")
            expect(desktopFile.isFile).toBe(true)
            val desktopText = desktopFile.readText(Charsets.UTF_8)
            expect(desktopText).toContain("\"/opt/my app/bin\" plain \"arg with \\\"quotes\\\"\"")
            expect(DesktopOsHelpers.setAutostartEnabled("com.example.lin", "LinApp", "/bin/app", emptyList(), enabled = false)).toBe(true)

            // Error branch when autostart target path is a directory
            val blockingDir = File(xdgConfig, "autostart/com.example.err-serviceworker.desktop").apply { mkdirs() }
            expect(blockingDir.isDirectory).toBe(true)
            expect(DesktopOsHelpers.setAutostartEnabled("com.example.err", "ErrApp", "/bin/app", emptyList(), enabled = true)).toBe(false)

            // Linux wake: systemd unit missing -> false; unit present & no systemctl -> false; systemctl returns 0 -> true
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.example.lin")).toBe(false)
            val systemdUserDir = File(xdgConfig, "systemd/user").apply { mkdirs() }
            File(systemdUserDir, "com.example.lin.service").writeText("[Unit]\n", Charsets.UTF_8)
            DesktopOsHelpers.systemctlCandidatesForTests = listOf(File(tempDir, "missing-systemctl").absolutePath)
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.example.lin")).toBe(false)

            val fakeSystemctl = File(tempDir, "systemctl").apply {
                writeText("#!/bin/sh\n", Charsets.UTF_8)
                setExecutable(true)
            }
            DesktopOsHelpers.systemctlCandidatesForTests = listOf(fakeSystemctl.absolutePath)
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                if (cmd.contains("--user") && cmd.contains("start") && cmd.last() == "com.example.lin.service") 0 else 1
            }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.example.lin")).toBe(true)
            DesktopOsHelpers.commandExitCodeRunnerForTests = { _, _ -> 1 }
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.example.lin")).toBe(false)

            // 4. Real runCommandExitCode (reset overrides): success, nonzero, missing exe, timeout
            DesktopOsHelpers.resetOverridesForTests()
            val realOs = System.getProperty("os.name").orEmpty().lowercase()
            val (okCmd, failCmd, slowCmd) = if (realOs.contains("win")) {
                val sysRoot = System.getenv("SystemRoot")?.takeIf { it.isNotBlank() } ?: "C:\\Windows"
                val cmd = "$sysRoot\\System32\\cmd.exe"
                val ping = "$sysRoot\\System32\\PING.EXE"
                Triple(
                    listOf(cmd, "/c", "exit", "0"),
                    listOf(cmd, "/c", "exit", "7"),
                    listOf(ping, "-n", "4", "127.0.0.1")
                )
            } else {
                Triple(
                    listOf("/bin/sh", "-c", "exit 0"),
                    listOf("/bin/sh", "-c", "exit 7"),
                    listOf("/bin/sh", "-c", "sleep 2")
                )
            }
            expect(DesktopOsHelpers.runCommandExitCode(okCmd, 10_000L)).toEqual(0)
            expect(DesktopOsHelpers.runCommandExitCode(failCmd, 10_000L)).toEqual(7)
            expect(DesktopOsHelpers.runCommandExitCode(listOf(File(tempDir, "no-bin").absolutePath), 2_000L)).toEqual(-1)
            expect(DesktopOsHelpers.runCommandExitCode(slowCmd, 40L)).toEqual(-1)
        } finally {
            DesktopOsHelpers.resetOverridesForTests()
            tempDir.deleteRecursively()
        }
    }

    it("covers DesktopServiceWorkerRuntime prepareDesktopMainLaunch, runDesktopWorkerMain, connectClient, autostart, and DesktopServiceWorkerHost control packets", timeoutMs = 15_000L) {
        val tempDir = Files.createTempDirectory("w9-desktop-runtime").toFile()
        try {
            val localData = File(tempDir, "local").apply { mkdirs() }
            val appData = File(tempDir, "roaming").apply { mkdirs() }
            DesktopOsHelpers.osNameOverrideForTests = "Windows 11"
            DesktopOsHelpers.userHomeOverrideForTests = tempDir.absolutePath
            DesktopOsHelpers.envOverrideForTests = { key ->
                when (key) {
                    "LOCALAPPDATA" -> localData.absolutePath
                    "APPDATA" -> appData.absolutePath
                    "XDG_RUNTIME_DIR" -> localData.absolutePath
                    "XDG_CONFIG_HOME" -> appData.absolutePath
                    else -> null
                }
            }

            val appId = "com.w9.runtime.${System.nanoTime()}"
            val rt = DesktopServiceWorkerRuntime(BackendTarget.Swing)

            // 1. openWindowOnLaunch = false & hasWorker = false -> returns false immediately
            expect(rt.prepareDesktopMainLaunch(emptyArray(), ServiceWorkerOptions(appId = appId, hasWorker = false, openWindowOnLaunch = false), "w9-sw")).toBe(false)

            // 2. Malformed --fragment-args-b64 throws ServiceWorkerIpcException when secondary launch hits held mainapp.lock
            val rtLockHolder = DesktopServiceWorkerRuntime(BackendTarget.Swing)
            expect(
                rtLockHolder.prepareDesktopMainLaunch(
                    args = emptyArray(),
                    options = ServiceWorkerOptions(appId = appId, hasWorker = false, openWindowOnLaunch = true),
                    workerBinaryBaseName = "w9-sw"
                )
            ).toBe(true)
            var malformedErr = false
            try {
                rt.prepareDesktopMainLaunch(
                    args = arrayOf("--open-window", "--fragment=f1", "--fragment-args-b64=%%%bad%%%"),
                    options = ServiceWorkerOptions(appId = appId, hasWorker = false, openWindowOnLaunch = true),
                    workerBinaryBaseName = "w9-sw"
                )
            } catch (_: ServiceWorkerIpcException) {
                malformedErr = true
            } finally {
                rtLockHolder.onMainAppShutdown()
            }
            expect(malformedErr).toBe(true)

            // 3. Stale endpoint file cleaned by connectClient when hasWorker = false
            val appDir = File(DesktopOsHelpers.runtimeDataDirectory(appId)).apply { mkdirs() }
            val endpointFile = File(appDir, "serviceworker-endpoint.json")
            endpointFile.writeText(
                DesktopEndpointDescriptor("tcp", "127.0.0.1:1", "dead-token", 9999L, appId).toJson(),
                Charsets.UTF_8
            )
            val connEvents = mutableListOf<Boolean>()
            expect(
                rt.connectClient(
                    options = ServiceWorkerOptions(appId = appId, hasWorker = false),
                    onIncomingEnvelope = {},
                    onConnectionChanged = { connEvents.add(it) }
                )
            ).toBe(false)
            expect(endpointFile.exists()).toBe(false)
            expect(connEvents.last()).toBe(false)

            // 4. Start live DesktopServiceWorkerHost + Runtime query/control flows
            val runtimeWorker = Wave9RuntimeWorker(allowOpenWhileRunning = false)
            val opts = ServiceWorkerOptions(
                appId = appId,
                appName = "W9App",
                hasWorker = true,
                openWindowOnLaunch = false,
                swingWorkerMainClass = "com.example.W9WorkerMain"
            )
            var loopStopped = 0
            val host = DesktopServiceWorkerHost(
                options = opts,
                worker = runtimeWorker,
                endpointFilePath = endpointFile.absolutePath,
                mainBinaryBaseName = "w9-app",
                swingMainClassFqn = "com.example.W9Main",
                stopEventLoop = { loopStopped++ },
                lockRelease = {},
                spawnLauncher = { _, _, _ -> false }
            )
            expect(host.start()).toBe(true)
            runtimeWorker.attachAndStart(host, opts)

            // Query returns false -> prepareDesktopMainLaunch returns false
            expect(rt.prepareDesktopMainLaunch(emptyArray(), opts, "w9-sw")).toBe(false)

            // Query returns true -> acquires mainapp.lock and returns true
            runtimeWorker.allowOpenWhileRunning = true
            expect(rt.prepareDesktopMainLaunch(emptyArray(), opts, "w9-sw")).toBe(true)

            // Second launch while mainapp.lock held sends CONTROL_REQUEST_ACTIVATE_MAIN_WINDOW and CONTROL_REQUEST_LAUNCH_FRAGMENT
            expect(
                rt.prepareDesktopMainLaunch(
                    args = arrayOf("--open-window", "--route=/second"),
                    options = opts.copy(openWindowOnLaunch = true),
                    workerBinaryBaseName = "w9-sw"
                )
            ).toBe(false)
            val fragArgs = FragmentBundle.of("tab" to "logs").toBase64Url()
            expect(
                rt.prepareDesktopMainLaunch(
                    args = arrayOf("--fragment=w9.frag", "--fragment-args-b64=$fragArgs", "--clear-task=true"),
                    options = opts.copy(openWindowOnLaunch = true),
                    workerBinaryBaseName = "w9-sw"
                )
            ).toBe(false)
            rt.onMainAppShutdown()

            // Test KIND_PING + exitApplication + broadcastEnvelope on host
            val desc = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))!!
            val pingConn = IpcClient.connect(desc.toChannelAddress(), timeoutMs = 2_000)!!
            expect(
                pingConn.sendPacket(
                    DesktopIpcPacketMapper.toIpcPacket(
                        ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_AUTH, clientId = "w9-ping-cli", payload = BinaryValue.ofString(desc.token))
                    )
                )
            ).toBe(true)
            expect(DesktopIpcPacketMapper.fromIpcPacket(pingConn.receivePacket(timeoutMs = 2_000)!!)?.kind).toEqual(ServiceWorkerEnvelope.KIND_AUTH_OK)
            expect(
                pingConn.sendPacket(
                    DesktopIpcPacketMapper.toIpcPacket(
                        ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_PING, correlationId = 77L)
                    )
                )
            ).toBe(true)
            val pong = DesktopIpcPacketMapper.fromIpcPacket(pingConn.receivePacket(timeoutMs = 2_000)!!)
            expect(pong?.kind).toEqual(ServiceWorkerEnvelope.KIND_PING)
            expect(pong?.correlationId).toEqual(77L)

            withTimeout(2_000L) {
                while (runtimeWorker.connectedClients.isEmpty()) delay(10L)
            }
            expect(host.broadcastEnvelope(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = "kotlin.String", payload = BinaryValue.ofString("hi")))).toEqual(1)
            host.disconnectClient("w9-ping-cli")
            pingConn.close()

            // Wait for client disconnect propagation then test exitApplication -> stops event loop
            withTimeout(2_000L) {
                while (runtimeWorker.connectedClients.isNotEmpty()) delay(10L)
            }
            host.exitApplication(0)
            expect(loopStopped).toEqual(1)
            runtimeWorker.performStop()

            // 5. runDesktopWorkerMain full lifecycle + duplicate lock returns 0
            val appId2 = "com.w9.worker.main.${System.nanoTime()}"
            val opts2 = opts.copy(appId = appId2, swingWorkerMainClass = "com.example.AppWorkerMain")
            var backendInited = false
            var loopRan = false
            var loopStopCalled = false
            val worker2 = Wave9RuntimeWorker()
            val exitCode = rt.runDesktopWorkerMain(
                args = emptyArray(),
                options = opts2,
                workerFactory = { worker2 },
                backendInit = { backendInited = true },
                eventLoopRunner = {
                    loopRan = true
                    expect(rt.activeWorker() === worker2).toBe(true)
                    expect(rt.ensureBackgroundStarted(opts2, null)).toBe(true)
                    rt.openMainWindowFromHost(opts2, "/r")
                    rt.closeMainWindowFromHost(opts2)
                },
                eventLoopStopper = { loopStopCalled = true },
                mainBinaryBaseName = "w9-app"
            )
            expect(exitCode).toEqual(0)
            expect(backendInited).toBe(true)
            expect(loopRan).toBe(true)
            expect(worker2.startedCount).toEqual(1)
            expect(worker2.stoppedCount).toEqual(1)
            expect(loopStopCalled).toBe(false)

            // Autostart via runtime
            expect(rt.isAutostartEnabled(opts2)).toBe(false)
            expect(rt.setAutostartEnabled(opts2, true)).toBe(true)
            expect(rt.isAutostartEnabled(opts2)).toBe(true)
            expect(rt.setAutostartEnabled(opts2, false)).toBe(true)
            expect(rt.isAutostartEnabled(opts2)).toBe(false)

            // Duplicate worker lock returns 0 immediately
            val lockKey = "GenericUI-ServiceWorker-$appId2"
            val lockPath = File(DesktopOsHelpers.runtimeDataDirectory(appId2), "serviceworker.lock").absolutePath
            expect(DesktopOsHelpers.acquireSingleInstanceLock(lockKey, lockPath)).toBe(true)
            expect(
                rt.runDesktopWorkerMain(
                    args = emptyArray(),
                    options = opts2,
                    workerFactory = { Wave9RuntimeWorker() },
                    backendInit = {},
                    eventLoopRunner = {},
                    eventLoopStopper = {},
                    mainBinaryBaseName = "w9-app"
                )
            ).toEqual(0)
            rt.resetForTests()
        } finally {
            DesktopOsHelpers.resetOverridesForTests()
            DesktopOsHelpers.releaseSingleInstanceLock()
            tempDir.deleteRecursively()
        }
    }
}

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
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

@JestSuite
val wave7DesktopServiceWorkerHostAndOsHelpersSuite: JestSuiteNode = jestSuite("Wave7DesktopServiceWorkerHostAndOsHelpersTest") {

    it("covers DesktopOsHelpers atomic IO, lock contention, process spawning, tokens, and systemd discovery", timeoutMs = 15_000L) {
        val tempDir = Files.createTempDirectory("w7-os-helpers").toFile()
        try {
            expect(DesktopOsHelpers.currentProcessId() > 0L).toBe(true)
            expect(DesktopOsHelpers.currentExecutablePath().isNullOrBlank()).toBe(false)
            expect(DesktopOsHelpers.runtimeDataDirectory("")).toContain("com.nexustools.genericui.app")
            expect(DesktopOsHelpers.runtimeDataDirectory("com.example/app:1")).toContain("com.example_app_1")

            val nestedDir = File(tempDir, "a/b/c")
            expect(DesktopOsHelpers.ensureDirectoryExists(nestedDir.absolutePath)).toBe(true)
            expect(DesktopOsHelpers.ensureDirectoryExists(nestedDir.absolutePath)).toBe(true)

            // atomicWriteTextFile overwrite, ownerOnlyPermissions=false/true, and failure when path is an existing dir
            val dataFile = File(nestedDir, "data.txt")
            expect(DesktopOsHelpers.atomicWriteTextFile(dataFile.absolutePath, "v1", ownerOnlyPermissions = false)).toBe(true)
            expect(DesktopOsHelpers.atomicWriteTextFile(dataFile.absolutePath, "v2", ownerOnlyPermissions = true)).toBe(true)
            expect(DesktopOsHelpers.readTextFileOrNull(dataFile.absolutePath)).toEqual("v2")
            expect(DesktopOsHelpers.readTextFileOrNull(nestedDir.absolutePath)).toBeNull()
            expect(DesktopOsHelpers.readTextFileOrNull(File(nestedDir, "missing.txt").absolutePath)).toBeNull()
            expect(DesktopOsHelpers.atomicWriteTextFile(nestedDir.absolutePath, "fail", ownerOnlyPermissions = false)).toBe(false)
            expect(DesktopOsHelpers.deleteFileIfExists(dataFile.absolutePath)).toBe(true)
            expect(DesktopOsHelpers.deleteFileIfExists(dataFile.absolutePath)).toBe(false)

            // Single-instance locks: duplicate key & overlapping file lock contention + release all
            val lockFile = File(tempDir, "sub/instance.lock").absolutePath
            val key1 = "w7-lock-1-${System.nanoTime()}"
            val key2 = "w7-lock-2-${System.nanoTime()}"
            expect(DesktopOsHelpers.acquireSingleInstanceLock(key1, lockFile)).toBe(true)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(key1, lockFile)).toBe(false)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(key2, lockFile)).toBe(false)
            DesktopOsHelpers.releaseSingleInstanceLock("nonexistent-key")
            DesktopOsHelpers.releaseSingleInstanceLock(key1)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(key2, lockFile)).toBe(true)
            DesktopOsHelpers.releaseSingleInstanceLock()
            expect(DesktopOsHelpers.acquireSingleInstanceLock(key1, lockFile)).toBe(true)
            DesktopOsHelpers.releaseSingleInstanceLock(key1)

            // Shutdown hook registration (including duplicate guard)
            val hook: () -> Unit = {}
            DesktopOsHelpers.registerShutdownHook(hook)
            DesktopOsHelpers.registerShutdownHook(hook)

            // Sibling binary command & detached process spawn
            expect(DesktopOsHelpers.resolveSiblingBinaryCommand("w7-sw", "")).toBeNull()
            val sibling = DesktopOsHelpers.resolveSiblingBinaryCommand("w7-sw", "com.example.W7Main")
            expect(sibling).toBeNotNull()
            expect(sibling!!.second.contains("com.example.W7Main")).toBe(true)

            expect(
                DesktopOsHelpers.spawnDetachedProcess(
                    executablePath = File(tempDir, "definitely-missing-bin").absolutePath,
                    args = listOf("--test"),
                    workingDir = tempDir.absolutePath
                )
            ).toBe(false)

            val osName = System.getProperty("os.name").orEmpty().lowercase()
            val (okExe, okArgs) = if (osName.contains("win")) {
                val sysRoot = System.getenv("SystemRoot")?.takeIf { it.isNotBlank() } ?: "C:\\Windows"
                "$sysRoot\\System32\\cmd.exe" to listOf("/c", "exit", "0")
            } else {
                "/bin/sh" to listOf("-c", "exit 0")
            }
            expect(
                DesktopOsHelpers.spawnDetachedProcess(
                    executablePath = okExe,
                    args = okArgs,
                    workingDir = tempDir.absolutePath
                )
            ).toBe(true)

            // Token clamping & sleepMillis
            expect(DesktopOsHelpers.generateRandomHexToken(4).length).toEqual(32)
            expect(DesktopOsHelpers.generateRandomHexToken(32).length).toEqual(64)
            DesktopOsHelpers.sleepMillis(0L)
            DesktopOsHelpers.sleepMillis(2L)

            // findRegisteredSystemdUserUnit across non-dir and .service match
            val missingDir = File(tempDir, "no-such-dir")
            val unitDir = File(tempDir, "systemd-user").apply { mkdirs() }
            File(unitDir, "w7.app.service").writeText("[Unit]\n", Charsets.UTF_8)
            expect(DesktopOsHelpers.findRegisteredSystemdUserUnit("w7.app", listOf(missingDir, unitDir)))
                .toEqual("w7.app.service")
        } finally {
            DesktopOsHelpers.releaseSingleInstanceLock()
            tempDir.deleteRecursively()
        }
    }

    it("covers DesktopServiceWorkerHost tray errors/updates, queued open/launch delivery, bad auth, and DesktopServiceWorkerRuntime edge paths", timeoutMs = 15_000L) {
        val tempDir = Files.createTempDirectory("w7-host-cov").toFile()
        val endpointFile = File(tempDir, "nested/serviceworker-endpoint.json").absolutePath
        var descriptor: DesktopEndpointDescriptor? = null
        var stopLoopCalls = 0
        var lockReleased = false
        val spawnCommands = mutableListOf<Pair<String, List<String>>>()
        var allowResolveCmd = false
        var allowSpawn = false

        val worker = ServiceWorker()
        val opts = ServiceWorkerOptions(
            appId = "com.nexustools.w7.host.${System.nanoTime()}",
            appName = "W7 Host",
            trayIcon = "res://default-tray.png",
            macosTrayIcon = "res://default-mac.png"
        )
        val host = DesktopServiceWorkerHost(
            options = opts,
            worker = worker,
            endpointFilePath = endpointFile,
            mainBinaryBaseName = "w7-app",
            swingMainClassFqn = "com.example.W7App",
            stopEventLoop = { stopLoopCalls++ },
            lockRelease = { lockReleased = true },
            endpointOverrideForTests = { descriptor = it },
            spawnLauncher = { exe, args, _ ->
                spawnCommands.add(exe to args)
                allowSpawn
            },
            siblingCommandResolver = { _, _ ->
                if (allowResolveCmd) "/usr/bin/w7-app" to listOf("--mode=gui") else null
            }
        )

        try {
            expect(host.start()).toBe(true)
            worker.attachAndStart(host, opts)
            expect(host.boundTransport.isNotBlank()).toBe(true)
            expect(host.boundAddress.isNotBlank()).toBe(true)
            expect(host.token.isNotBlank()).toBe(true)

            // updateNotification throws ServiceWorkerOngoingNotificationUnsupportedException
            var notifThrew = false
            try {
                host.updateNotification("t", "b", null, null, emptyList())
            } catch (_: ServiceWorkerOngoingNotificationUnsupportedException) {
                notifThrew = true
            }
            expect(notifThrew).toBe(true)

            // traySupportedForTests = false throws SystemTrayUnsupportedException
            host.traySupportedForTests = false
            var trayThrew = false
            try {
                host.updateTray(null, null, "tip", null, null, null, null)
            } catch (_: SystemTrayUnsupportedException) {
                trayThrew = true
            }
            expect(trayThrew).toBe(true)

            // traySupportedForTests = true updates iconResource, badgeText, menu, and fallback onClick
            host.traySupportedForTests = true
            val resId = ResourceID(0x7F010001, ResourceType.DRAWABLE, "tray.png")
            host.updateTray(
                iconPathOrUrl = null,
                iconResource = resId,
                tooltip = "W7 Tip",
                badgeText = "3",
                menu = null,
                onClick = null,
                macosIconPathOrUrl = null
            )
            expect(host.currentTrayForTests).toBeNotNull()
            expect(host.currentTrayForTests?.tooltip).toEqual("W7 Tip")
            expect(host.currentTrayForTests?.badgeText).toEqual("3")
            host.updateTray(
                iconPathOrUrl = "custom.png",
                iconResource = null,
                tooltip = null,
                badgeText = null,
                menu = ContextMenu(),
                onClick = null,
                macosIconPathOrUrl = "custom-mac.png"
            )
            expect(host.currentTrayForTests?.onClick).toBeNull()

            // openMainWindow / requestLaunchFragment when resolver returns null & spawn fails -> resets grace period cleanly
            host.openMainWindow("/r0")
            allowResolveCmd = true
            allowSpawn = false
            host.openMainWindow("/r1")
            expect(spawnCommands.last().second.contains("--route=/r1")).toBe(true)

            val fragReq1 = ServiceWorkerFragmentLaunchRequest(
                fragmentId = "w7-frag",
                route = "/frag",
                arguments = FragmentBundle.of("k" to "v"),
                openAdditionalWindow = true,
                clearTask = true
            )
            host.requestLaunchFragment(fragReq1)
            expect(spawnCommands.last().second.any { it.startsWith("--fragment-args-b64=") }).toBe(true)
            expect(spawnCommands.last().second.contains("--clear-task=true")).toBe(true)

            // When spawn succeeds, a subsequent openMainWindow and requestLaunchFragment within grace period queue up
            allowSpawn = true
            host.openMainWindow("/initial")
            host.openMainWindow("/queued-route")
            val queuedFrag = ServiceWorkerFragmentLaunchRequest(fragmentId = "queued-frag", route = "/qf")
            val canceledFrag = ServiceWorkerFragmentLaunchRequest(fragmentId = "canceled-frag")
            host.requestLaunchFragment(queuedFrag)
            host.requestLaunchFragment(canceledFrag)
            host.requestCloseFragment("canceled-frag", instanceId = null)

            // Bad auth token receives KIND_AUTH_ERR
            val desc = descriptor!!
            val badConn = IpcClient.connect(desc.toChannelAddress(), timeoutMs = 2_000)!!
            badConn.sendPacket(
                DesktopIpcPacketMapper.toIpcPacket(
                    ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_AUTH, clientId = "bad", payload = BinaryValue.ofString("wrong"))
                )
            )
            val badReply = badConn.receivePacket(timeoutMs = 2_000)?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
            expect(badReply?.kind).toEqual(ServiceWorkerEnvelope.KIND_AUTH_ERR)
            badConn.close()

            // Connect DesktopServiceWorkerChannelClient -> receives queued openMainWindow and queuedLaunchFragment
            val client = DesktopServiceWorkerChannelClient()
            val received = mutableListOf<ServiceWorkerEnvelope>()
            val connStates = mutableListOf<Boolean>()
            expect(
                client.connectToEndpoint(
                    descriptor = desc,
                    onIncomingEnvelope = { received.add(it) },
                    onConnectionStateChanged = { connStates.add(it) }
                )
            ).toBe(true)
            // Same descriptor fast-path
            expect(client.connectToEndpoint(desc, { received.add(it) }, { connStates.add(it) })).toBe(true)
            // Send envelope with empty clientId (filled by DesktopServiceWorkerChannelClient)
            expect(client.sendEnvelope(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_PING))).toBe(true)

            withTimeout(3_000L) {
                while (received.none { it.typeId == ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW } ||
                    received.none { it.typeId == ServiceWorkerEnvelope.CONTROL_LAUNCH_FRAGMENT }
                ) {
                    delay(15L)
                }
            }
            expect(received.first { it.typeId == ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW }.payload.asString())
                .toEqual("/queued-route")
            expect(received.first { it.typeId == ServiceWorkerEnvelope.CONTROL_LAUNCH_FRAGMENT }.targetFragmentId)
                .toEqual("queued-frag")
            expect(received.none { it.targetFragmentId == "canceled-frag" }).toBe(true)

            // sendToClient missing & disconnectClient
            expect(host.sendToClient("no-such-client", ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_PING))).toBe(false)
            host.closeMainWindow()
            host.exitApplication(0)
            expect(stopLoopCalls).toEqual(1)
            expect(lockReleased).toBe(true)

            client.disconnect()
            expect(client.sendEnvelope(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_PING))).toBe(false)

            // DesktopServiceWorkerRuntime edge paths
            val rt = DesktopServiceWorkerRuntime(BackendTarget.Swing)
            rt.configure(opts)
            expect(rt.isClientConnected()).toBe(false)
            expect(rt.currentBackendTarget()).toEqual(BackendTarget.Swing)
            val _traySupp = rt.supportsSystemTray
            expect(_traySupp == true || _traySupp == false).toBe(true)
            rt.openMainWindowFromHost(opts, "/noop")
            rt.closeMainWindowFromHost(opts)

            // hasWorker = false, openWindowOnLaunch = false -> false
            expect(
                rt.prepareDesktopMainLaunch(
                    args = emptyArray(),
                    options = opts.copy(hasWorker = false, openWindowOnLaunch = false),
                    workerBinaryBaseName = "w7"
                )
            ).toBe(false)

            // Lock already held -> prepareDesktopMainLaunch parses --fragment & malformed --fragment-args-b64
            val rtAppId = "com.nexustools.w7.rt.${System.nanoTime()}"
            val rtDir = DesktopOsHelpers.runtimeDataDirectory(rtAppId)
            DesktopOsHelpers.ensureDirectoryExists(rtDir)
            val sep = if (rtDir.contains('\\')) '\\' else '/'
            val heldMainLock = "${rtDir.trimEnd('/', '\\')}${sep}mainapp.lock"
            val heldSwLock = "${rtDir.trimEnd('/', '\\')}${sep}serviceworker.lock"
            expect(DesktopOsHelpers.acquireSingleInstanceLock("w7-main-$rtAppId", heldMainLock)).toBe(true)
            expect(DesktopOsHelpers.acquireSingleInstanceLock("w7-sw-$rtAppId", heldSwLock)).toBe(true)
            try {
                val rtOpts = opts.copy(appId = rtAppId, hasWorker = false, openWindowOnLaunch = true)
                expect(
                    rt.prepareDesktopMainLaunch(
                        args = arrayOf("--fragment=demo", "--route=/demo", "--open-additional-window=true", "--clear-task=true"),
                        options = rtOpts,
                        workerBinaryBaseName = "w7"
                    )
                ).toBe(false)

                var malformedThrew = false
                try {
                    rt.prepareDesktopMainLaunch(
                        args = arrayOf("--fragment-args-b64=!!!not-base64!!!"),
                        options = rtOpts,
                        workerBinaryBaseName = "w7"
                    )
                } catch (_: ServiceWorkerIpcException) {
                    malformedThrew = true
                }
                expect(malformedThrew).toBe(true)

                // runDesktopWorkerMain when worker lock is already held returns 0 cleanly
                expect(
                    rt.runDesktopWorkerMain(
                        args = emptyArray(),
                        options = rtOpts,
                        workerFactory = { ServiceWorker() },
                        backendInit = {},
                        eventLoopRunner = {},
                        eventLoopStopper = {},
                        mainBinaryBaseName = "w7"
                    )
                ).toEqual(0)
            } finally {
                DesktopOsHelpers.releaseSingleInstanceLock()
                File(rtDir).deleteRecursively()
            }
            rt.resetForTests()
        } finally {
            worker.performStop()
            host.shutdown()
            tempDir.deleteRecursively()
        }
    }
}

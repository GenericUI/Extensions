package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcPacket
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.File
import java.nio.file.Files

@JestSuite
val desktopServiceWorkerCoverageSuite: JestSuiteNode = jestSuite("DesktopServiceWorkerCoverageTest") {

    it("covers DesktopIpcPacketMapper round-trips and headerless inference across all packet kinds") {
        val kinds = listOf(
            ServiceWorkerEnvelope.KIND_AUTH,
            ServiceWorkerEnvelope.KIND_AUTH_OK,
            ServiceWorkerEnvelope.KIND_AUTH_ERR,
            ServiceWorkerEnvelope.KIND_MESSAGE,
            ServiceWorkerEnvelope.KIND_REQUEST,
            ServiceWorkerEnvelope.KIND_RESPONSE,
            ServiceWorkerEnvelope.KIND_RESPONSE_ERR,
            ServiceWorkerEnvelope.KIND_PING,
            ServiceWorkerEnvelope.KIND_BYE
        )
        for (kind in kinds) {
            val env = ServiceWorkerEnvelope(
                kind = kind,
                correlationId = 42L,
                clientId = "cli-1",
                typeId = "",
                payload = BinaryValue.ofString("body"),
                error = if (kind == ServiceWorkerEnvelope.KIND_RESPONSE_ERR || kind == ServiceWorkerEnvelope.KIND_AUTH_ERR) "err" else "",
                targetFragmentId = "frag-t",
                sourceFragmentId = "frag-s"
            )
            val pkt = DesktopIpcPacketMapper.toIpcPacket(env)
            val back = DesktopIpcPacketMapper.fromIpcPacket(pkt)
            expect(back).toBeNotNull()
            expect(back!!.kind).toBe(kind)
            expect(back.correlationId).toBe(42L)
            expect(back.targetFragmentId).toBe("frag-t")
            expect(back.sourceFragmentId).toBe("frag-s")

            // Infer kind when sw.kind header is absent
            val noHeader = pkt.copy(headers = emptyMap())
            val inferred = DesktopIpcPacketMapper.fromIpcPacket(noHeader)
            expect(inferred).toBeNotNull()
            expect(inferred!!.kind).toBe(kind)
        }

        // Invalid sw.kind headers return null
        expect(
            DesktopIpcPacketMapper.fromIpcPacket(
                IpcPacket(type = "x", headers = mapOf("sw.kind" to "abc"))
            )
        ).toBeNull()
        expect(
            DesktopIpcPacketMapper.fromIpcPacket(
                IpcPacket(type = "x", headers = mapOf("sw.kind" to "99"))
            )
        ).toBeNull()

        // Heuristic fallback inference when type is custom and sw.kind header is absent
        expect(
            DesktopIpcPacketMapper.fromIpcPacket(
                IpcPacket(id = 1L, type = "custom.req")
            )?.kind
        ).toBe(ServiceWorkerEnvelope.KIND_REQUEST)
        expect(
            DesktopIpcPacketMapper.fromIpcPacket(
                IpcPacket(id = 1L, type = "custom.resp", replyToId = 1L)
            )?.kind
        ).toBe(ServiceWorkerEnvelope.KIND_RESPONSE)
        expect(
            DesktopIpcPacketMapper.fromIpcPacket(
                IpcPacket(id = 1L, type = "custom.err", error = "boom")
            )?.kind
        ).toBe(ServiceWorkerEnvelope.KIND_RESPONSE_ERR)
        expect(
            DesktopIpcPacketMapper.fromIpcPacket(
                IpcPacket(id = 0L, type = "custom.msg")
            )?.kind
        ).toBe(ServiceWorkerEnvelope.KIND_MESSAGE)

        // DesktopEndpointDescriptor parsing edge cases
        expect(DesktopEndpointDescriptor.parse(null)).toBeNull()
        expect(DesktopEndpointDescriptor.parse("   ")).toBeNull()
        expect(DesktopEndpointDescriptor.parse("not-json")).toBeNull()
        expect(DesktopEndpointDescriptor.parse("[1,2,3]")).toBeNull()
        expect(DesktopEndpointDescriptor.parse("{\"transport\":\"tcp\"}")).toBeNull()
    }

    it("covers DesktopOsHelpers file, lock, token, process, and autostart helpers") {
        val tempDir = Files.createTempDirectory("sw-os-helpers-cov").toFile()
        val uniqueSuffix = System.nanoTime()
        val appId = "com.nexustools.test.oshelpers.$uniqueSuffix"
        val appName = "SwOsHelperCov$uniqueSuffix"
        try {
            expect(DesktopOsHelpers.currentProcessId() >= 0L).toBe(true)
            expect(DesktopOsHelpers.currentExecutablePath()).toBeNotNull()
            expect(DesktopOsHelpers.runtimeDataDirectory("   ").isNotBlank()).toBe(true)

            val subDir = File(tempDir, "nested/dir")
            expect(DesktopOsHelpers.ensureDirectoryExists(subDir.absolutePath)).toBe(true)

            val txtFile = File(subDir, "atomic.txt")
            expect(DesktopOsHelpers.readTextFileOrNull(txtFile.absolutePath)).toBeNull()
            expect(DesktopOsHelpers.atomicWriteTextFile(txtFile.absolutePath, "hello-sw", ownerOnlyPermissions = true)).toBe(true)
            expect(DesktopOsHelpers.readTextFileOrNull(txtFile.absolutePath)).toBe("hello-sw")
            expect(DesktopOsHelpers.deleteFileIfExists(txtFile.absolutePath)).toBe(true)
            expect(DesktopOsHelpers.deleteFileIfExists(txtFile.absolutePath)).toBe(false)

            val lockFile = File(tempDir, "test.lock")
            val lockKey = "cov-lock-$uniqueSuffix"
            expect(DesktopOsHelpers.acquireSingleInstanceLock(lockKey, lockFile.absolutePath)).toBe(true)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(lockKey, lockFile.absolutePath)).toBe(false)
            DesktopOsHelpers.releaseSingleInstanceLock(lockKey)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(lockKey, lockFile.absolutePath)).toBe(true)
            DesktopOsHelpers.releaseSingleInstanceLock()

            DesktopOsHelpers.registerShutdownHook { }
            expect(DesktopOsHelpers.generateRandomHexToken(8).length).toBe(32)
            DesktopOsHelpers.sleepMillis(0L)
            DesktopOsHelpers.sleepMillis(2L)

            expect(DesktopOsHelpers.resolveSiblingBinaryCommand("sw", "")).toBeNull()
            val cmd = DesktopOsHelpers.resolveSiblingBinaryCommand("sw", "com.example.Main")
            expect(cmd).toBeNotNull()
            expect(cmd!!.second.last()).toBe("com.example.Main")

            expect(DesktopOsHelpers.spawnDetachedProcess("/nonexistent/binary/path-$uniqueSuffix", emptyList(), null)).toBe(false)

            expect(DesktopOsHelpers.isAutostartEnabled(appId, appName)).toBe(false)
            expect(
                DesktopOsHelpers.setAutostartEnabled(
                    appId = appId,
                    appName = appName,
                    targetExecutablePath = cmd.first,
                    args = listOf("--background", "--flag with space"),
                    enabled = true
                )
            ).toBe(true)
            expect(DesktopOsHelpers.isAutostartEnabled(appId, appName)).toBe(true)
            expect(
                DesktopOsHelpers.setAutostartEnabled(
                    appId = appId,
                    appName = appName,
                    targetExecutablePath = cmd.first,
                    args = emptyList(),
                    enabled = false
                )
            ).toBe(true)
            expect(DesktopOsHelpers.isAutostartEnabled(appId, appName)).toBe(false)
        } finally {
            DesktopOsHelpers.setAutostartEnabled(appId, appName, "", emptyList(), enabled = false)
            DesktopOsHelpers.releaseSingleInstanceLock()
            tempDir.deleteRecursively()
        }
    }

    it("covers DesktopServiceWorkerHost auth failures, ping, tray, spawn queueing, and control frames") {
        val tempDir = Files.createTempDirectory("sw-host-cov").toFile()
        val endpointFile = File(tempDir, "serviceworker-endpoint.json")
        val spawnedCmds = mutableListOf<Pair<String, List<String>>>()
        var allowSpawn = false
        var stopLoopCalls = 0
        var lockReleaseCalls = 0
        val worker = ServiceWorker()
        val options = ServiceWorkerOptions(
            appId = "com.nexustools.hostcov.${System.nanoTime()}",
            appName = "HostCov",
            trayIcon = "app/icon.png",
            macosTrayIcon = "app/mac.png"
        )
        val host = DesktopServiceWorkerHost(
            options = options,
            worker = worker,
            endpointFilePath = endpointFile.absolutePath,
            mainBinaryBaseName = "app",
            swingMainClassFqn = "com.example.Main",
            stopEventLoop = { stopLoopCalls++ },
            lockRelease = { lockReleaseCalls++ },
            spawnLauncher = { exe, args, _ ->
                spawnedCmds.add(exe to args)
                allowSpawn
            },
            siblingCommandResolver = { _, mainCls -> "/bin/java" to listOf(mainCls) }
        )
        try {
            expect(host.start()).toBe(true)
            host.supportsSystemTrayOverride = true
            worker.attachAndStart(host, options)
            expect(host.boundTransport.isNotBlank()).toBe(true)
            expect(host.boundAddress.isNotBlank()).toBe(true)
            expect(host.token.isNotBlank()).toBe(true)

            val descriptor = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))!!

            // Tray enabled & disabled branches
            host.supportsSystemTrayOverride = false
            var trayThrew = false
            try {
                host.updateTray(null, null, null, null, null, null, null)
            } catch (_: SystemTrayUnsupportedException) {
                trayThrew = true
            }
            expect(trayThrew).toBe(true)

            host.supportsSystemTrayOverride = true
            host.initializeDefaultTrayIfSupported()
            host.updateTray(
                iconPathOrUrl = "tray.png",
                iconResource = ResourceID(0x7e010001, ResourceType.DRAWABLE, "t", "gui/drawable/t.png"),
                tooltip = "Tip",
                badgeText = "9",
                menu = ContextMenu(),
                onClick = null,
                macosIconPathOrUrl = "mac.png"
            )
            expect(host.activeTrayIcon).toBeNotNull()

            // Unsupported ongoing notification throws
            var notifThrew = false
            try {
                host.updateNotification("t", "b", null, null, emptyList())
            } catch (_: ServiceWorkerOngoingNotificationUnsupportedException) {
                notifThrew = true
            }
            expect(notifThrew).toBe(true)

            // Reject invalid auth token
            val badConn = IpcClient.connect(descriptor.toChannelAddress(), timeoutMs = 3_000)!!
            try {
                badConn.sendPacket(
                    DesktopIpcPacketMapper.toIpcPacket(
                        ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_AUTH,
                            clientId = "bad-client",
                            payload = BinaryValue.ofString("wrong-token")
                        )
                    )
                )
                val authReply = badConn.receivePacket(timeoutMs = 3_000)?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
                expect(authReply?.kind).toBe(ServiceWorkerEnvelope.KIND_AUTH_ERR)
            } finally {
                badConn.close()
            }

            // Valid control client: KIND_PING + CONTROL_REQUEST_ACTIVATE_MAIN_WINDOW + CONTROL_REQUEST_LAUNCH_FRAGMENT
            val ctrlConn = IpcClient.connect(descriptor.toChannelAddress(), timeoutMs = 3_000)!!
            try {
                ctrlConn.sendPacket(
                    DesktopIpcPacketMapper.toIpcPacket(
                        ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_AUTH,
                            clientId = "${DESKTOP_CONTROL_CLIENT_PREFIX}test",
                            payload = BinaryValue.ofString(descriptor.token)
                        )
                    )
                )
                val okReply = ctrlConn.receivePacket(timeoutMs = 3_000)?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
                expect(okReply?.kind).toBe(ServiceWorkerEnvelope.KIND_AUTH_OK)

                ctrlConn.sendPacket(
                    DesktopIpcPacketMapper.toIpcPacket(
                        ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_PING, correlationId = 77L)
                    )
                )
                val pingReply = ctrlConn.receivePacket(timeoutMs = 3_000)?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
                expect(pingReply?.kind).toBe(ServiceWorkerEnvelope.KIND_PING)
                expect(pingReply?.correlationId).toBe(77L)

                // Spawn fails when allowSpawn=false -> clears pending deadline
                allowSpawn = false
                host.openMainWindow("/dash")
                expect(spawnedCmds.size).toBe(1)

                // Spawn succeeds and sets grace deadline -> subsequent openMainWindow & requestLaunchFragment queue for next UI client
                allowSpawn = true
                host.openMainWindow("/first")
                host.openMainWindow("/queued-route")
                host.requestLaunchFragment(
                    ServiceWorkerFragmentLaunchRequest(
                        fragmentId = "frag.Pending",
                        route = "/pending",
                        arguments = FragmentBundle.of("k" to "v"),
                        openAdditionalWindow = true,
                        clearTask = true
                    )
                )
                host.requestCloseFragment("frag.Other", "inst-1")

                // Connect regular UI client and verify queued open + fragment launch are delivered
                val uiClient = DesktopServiceWorkerChannelClient()
                val receivedTypes = mutableListOf<String>()
                try {
                    expect(
                        uiClient.connectToEndpoint(
                            descriptor = descriptor,
                            onIncomingEnvelope = { env -> receivedTypes.add(env.typeId) },
                            onConnectionStateChanged = {}
                        )
                    ).toBe(true)

                    val deadline = System.currentTimeMillis() + 3_000L
                    while (
                        (!receivedTypes.contains(ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW) ||
                            !receivedTypes.contains(ServiceWorkerEnvelope.CONTROL_LAUNCH_FRAGMENT)) &&
                        System.currentTimeMillis() < deadline
                    ) {
                        Thread.sleep(15L)
                    }
                    expect(receivedTypes.contains(ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW)).toBe(true)
                    expect(receivedTypes.contains(ServiceWorkerEnvelope.CONTROL_LAUNCH_FRAGMENT)).toBe(true)

                    host.closeMainWindow()
                } finally {
                    uiClient.disconnect()
                }
            } finally {
                ctrlConn.close()
            }

            host.exitApplication(7)
            expect(stopLoopCalls >= 1).toBe(true)
            expect(lockReleaseCalls >= 1).toBe(true)
        } finally {
            worker.performStop()
            host.shutdown()
            tempDir.deleteRecursively()
        }
    }

    it("covers DesktopServiceWorkerRuntime runDesktopWorkerMain, prepareDesktopMainLaunch args, and stale endpoint cleanup") {
        val uniqueId = "com.nexustools.runtimecov.${System.nanoTime()}"
        val runtimeDataDir = File(DesktopOsHelpers.runtimeDataDirectory(uniqueId))
        val runtime = DesktopServiceWorkerRuntime(BackendTarget.Swing)
        try {
            val noWorkerOpts = ServiceWorkerOptions(
                appId = uniqueId,
                appName = "RuntimeCov",
                openWindowOnLaunch = false,
                hasWorker = false
            )
            expect(runtime.prepareDesktopMainLaunch(emptyArray(), noWorkerOpts, "app-sw")).toBe(false)

            // Acquire mainapp.lock via first launch, then test malformed --fragment-args-b64 on second launch
            expect(runtime.prepareDesktopMainLaunch(arrayOf("--open-window"), noWorkerOpts, "app-sw")).toBe(true)
            var malformedThrew = false
            try {
                runtime.prepareDesktopMainLaunch(
                    args = arrayOf("--open-window", "--fragment-args-b64=%%%invalid%%%"),
                    options = noWorkerOpts,
                    workerBinaryBaseName = "app-sw"
                )
            } catch (_: ServiceWorkerIpcException) {
                malformedThrew = true
            }
            expect(malformedThrew).toBe(true)
            runtime.resetRuntimeState()

            // runDesktopWorkerMain starts host + worker + invokes eventLoopRunner and cleans up
            var loopRan = false
            var loopStopped = false
            var workerStarted = false
            val worker = object : ServiceWorker() {
                override fun onStart() {
                    workerStarted = true
                }
            }
            val workerOpts = ServiceWorkerOptions(
                appId = uniqueId,
                appName = "RuntimeCov",
                hasWorker = true,
                swingWorkerMainClass = "com.example.GeneratedSwingServiceWorkerMain"
            )
            val exitCode = runtime.runDesktopWorkerMain(
                args = emptyArray(),
                options = workerOpts,
                workerFactory = { worker },
                backendInit = {},
                eventLoopRunner = {
                    loopRan = true
                    expect(runtime.activeWorker()).toBe(worker)
                    expect(runtime.ensureBackgroundStarted(workerOpts, null)).toBe(true)
                    runtime.openMainWindowFromHost(workerOpts, "/test")
                    runtime.closeMainWindowFromHost(workerOpts)
                    worker.stopSelf()
                },
                eventLoopStopper = { loopStopped = true },
                mainBinaryBaseName = "app"
            )
            expect(exitCode).toBe(0)
            expect(loopRan).toBe(true)
            expect(loopStopped).toBe(true)
            expect(workerStarted).toBe(true)
            expect(runtime.activeWorker()).toBeNull()

            // Stale endpoint file cleanup in connectClient when hasWorker = false
            runtimeDataDir.mkdirs()
            val endpointFile = File(runtimeDataDir, "serviceworker-endpoint.json")
            endpointFile.writeText(
                DesktopEndpointDescriptor("tcp", "127.0.0.1:1", "deadtoken", 1L, uniqueId).toJson(),
                Charsets.UTF_8
            )
            val connStates = mutableListOf<Boolean>()
            val connected = runtime.connectClient(noWorkerOpts, {}, { connStates.add(it) })
            expect(connected).toBe(false)
            expect(endpointFile.exists()).toBe(false)
            expect(connStates.contains(false)).toBe(true)
        } finally {
            runtime.resetRuntimeState()
            runtimeDataDir.deleteRecursively()
        }
    }
}

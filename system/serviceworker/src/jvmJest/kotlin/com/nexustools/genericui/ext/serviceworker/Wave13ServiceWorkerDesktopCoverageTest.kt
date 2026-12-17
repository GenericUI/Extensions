package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.component.shell.MenuItem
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
import kotlin.concurrent.thread

private class W13DesktopWorker : ServiceWorker()

@JestSuite
val wave13ServiceWorkerDesktopCoverageSuite: JestSuiteNode = jestSuite("Wave13ServiceWorkerDesktopCoverageTest") {

    afterEach {
        DesktopOsHelpers.releaseSingleInstanceLock()
        ServiceWorkerExtension.resetForTests()
    }

    it("covers DesktopOsHelpers locks, spawnDetachedProcess, path helpers, tokens, and WindowsShortcutWriter") {
        val tmpDir = Files.createTempDirectory("w13-sw-desk-").toFile()
        try {
            val homeDir = File(tmpDir, "home").apply { mkdirs() }

            // 1. Token clamping (< 16 -> 16 bytes = 32 hex chars) and sleepMillis(0)
            expect(DesktopOsHelpers.generateRandomHexToken(4).length).toEqual(32)
            DesktopOsHelpers.sleepMillis(0L)
            DesktopOsHelpers.sleepMillis(1L)

            // 2. Single-instance lock duplicate key + release by key & release all
            val lockFile = File(tmpDir, "locks/w13.lock")
            expect(DesktopOsHelpers.acquireSingleInstanceLock("w13-lock-a", lockFile.absolutePath)).toBe(true)
            expect(DesktopOsHelpers.acquireSingleInstanceLock("w13-lock-a", lockFile.absolutePath)).toBe(false)
            DesktopOsHelpers.releaseSingleInstanceLock("w13-lock-a")
            expect(DesktopOsHelpers.acquireSingleInstanceLock("w13-lock-a", lockFile.absolutePath)).toBe(true)
            DesktopOsHelpers.releaseSingleInstanceLock()

            // 3. spawnDetachedProcess failure on nonexistent executable with workingDir
            expect(
                DesktopOsHelpers.spawnDetachedProcess(
                    File(tmpDir, "missing-exe-w13").absolutePath,
                    listOf("--flag"),
                    tmpDir.absolutePath
                )
            ).toBe(false)

            // 4. resolveSiblingBinaryCommand with non-blank main class
            val siblingCmd = DesktopOsHelpers.resolveSiblingBinaryCommand("w13-sw", "com.example.MainKt")
            expect(siblingCmd).toBeNotNull()
            expect(siblingCmd!!.second.last()).toEqual("com.example.MainKt")

            // 5. runtimeDataDirectoryFor fallbacks when env vars are blank
            expect(DesktopOsHelpers.runtimeDataDirectoryFor("com.w13.app", "Windows 11", homeDir.absolutePath) { null }.contains("AppData")).toBe(true)
            expect(DesktopOsHelpers.runtimeDataDirectoryFor("com.w13.app", "Linux", homeDir.absolutePath) { null }.contains(".local")).toBe(true)

            // 6. tryWakeRegisteredBackgroundService returns false cleanly without CLI shell-outs
            expect(DesktopOsHelpers.tryWakeRegisteredBackgroundService("com.w13.nonexistent")).toBe(false)

            // 7. WindowsShortcutWriter with empty and full options
            val minLnk = WindowsShortcutWriter.buildLnkBytes("C:\\App\\app.exe")
            val fullLnk = WindowsShortcutWriter.buildLnkBytes(
                targetPath = "C:\\App\\app.exe",
                arguments = "--bg",
                workingDirectory = "C:\\App",
                description = "W13 Shortcut"
            )
            expect(minLnk.size < fullLnk.size).toBe(true)
            expect(minLnk[0].toInt()).toEqual(0x4C)
        } finally {
            DesktopOsHelpers.releaseSingleInstanceLock()
            tmpDir.deleteRecursively()
        }
    }

    it("covers DesktopServiceWorkerRuntime runDesktopWorkerMain, stale endpoint cleanup, control frames, and DesktopServiceWorkerHost tray/auth/ipc", timeoutMs = 20_000L) {
        val tmpDir = Files.createTempDirectory("w13-sw-host-").toFile()
        val appId = "com.w13.rt.${System.nanoTime()}"
        val epDir = File(DesktopOsHelpers.runtimeDataDirectory(appId)).apply { mkdirs() }
        try {
            val rt = DesktopServiceWorkerRuntime(BackendTarget.Swing)
            val opts = ServiceWorkerOptions(
                appId = appId,
                appName = "W13HostApp",
                hasWorker = true,
                openWindowOnLaunch = false,
                trayIcon = "tray.png",
                macosTrayIcon = "tray-mac.png"
            )

            // 1. Stale endpoint file cleanup in connectClient
            val epFile = File(epDir, "serviceworker-endpoint.json")
            epFile.writeText(
                DesktopEndpointDescriptor(
                    transport = "tcp",
                    address = "127.0.0.1:1",
                    token = "stale-tok",
                    pid = 99999L,
                    appId = appId
                ).toJson(),
                Charsets.UTF_8
            )
            var connFlag: Boolean? = null
            expect(rt.connectClient(opts, {}, { connFlag = it })).toBe(false)
            expect(connFlag).toEqual(false)

            // 2. Primary instance acquires main app lock, then secondary malformed --fragment-args-b64 throws ServiceWorkerIpcException
            expect(rt.prepareDesktopMainLaunch(arrayOf("--open-window"), opts, "w13-sw")).toBe(true)
            var malformedThrew = false
            try {
                rt.prepareDesktopMainLaunch(arrayOf("--open-window", "--fragment-args-b64=%%%bad%%%"), opts, "w13-sw")
            } catch (_: ServiceWorkerIpcException) {
                malformedThrew = true
            }
            expect(malformedThrew).toBe(true)

            // 3. runDesktopWorkerMain full lifecycle + client auth failure + control frames
            var loopStopped = false
            val workerThread = thread(isDaemon = true, name = "w13-sw-main") {
                rt.runDesktopWorkerMain(
                    args = emptyArray(),
                    options = opts,
                    workerFactory = { W13DesktopWorker() },
                    backendInit = {},
                    eventLoopRunner = {
                        val deadline = System.currentTimeMillis() + 5_000L
                        while (!loopStopped && System.currentTimeMillis() < deadline) {
                            Thread.sleep(20L)
                        }
                    },
                    eventLoopStopper = { loopStopped = true },
                    mainBinaryBaseName = "w13-main"
                )
            }
            try {
                withTimeout(5_000L) {
                    while (!epFile.isFile || DesktopOsHelpers.readTextFileOrNull(epFile.absolutePath).isNullOrBlank()) {
                        delay(20L)
                    }
                }
                val desc = DesktopEndpointDescriptor.parse(DesktopOsHelpers.readTextFileOrNull(epFile.absolutePath))!!
                // Wrong auth token -> KIND_AUTH_ERR
                val badConn = IpcClient.connect(desc.toChannelAddress(), timeoutMs = 2_000)
                expect(badConn).toBeNotNull()
                try {
                    badConn!!.sendPacket(
                        DesktopIpcPacketMapper.toIpcPacket(
                            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_AUTH, clientId = "bad-cli", payload = BinaryValue.ofString("wrong-token"))
                        )
                    )
                    val errReply = badConn.receivePacket(timeoutMs = 2_000)?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
                    expect(errReply?.kind).toEqual(ServiceWorkerEnvelope.KIND_AUTH_ERR)
                } finally {
                    badConn?.close()
                }

                // prepareDesktopMainLaunch with --fragment and --clear-task while primary lock held -> forwards control frame & returns false
                val argsBundle = FragmentBundle.of("k" to "v")
                val b64 = argsBundle.toBase64Url()
                val handled = rt.prepareDesktopMainLaunch(
                    args = arrayOf("--fragment=w13.sec", "--fragment-args-b64=$b64", "--clear-task=true"),
                    options = opts,
                    workerBinaryBaseName = "w13-sw"
                )
                expect(handled).toBe(false)
            } finally {
                loopStopped = true
                workerThread.join(3_000L)
                rt.resetRuntimeState()
            }

            // 4. Direct DesktopServiceWorkerHost tray & notification unsupported & closed client cleanup
            val directWorker = W13DesktopWorker()
            val directHost = DesktopServiceWorkerHost(
                options = opts,
                worker = directWorker,
                endpointFilePath = File(tmpDir, "direct-ep.json").absolutePath,
                mainBinaryBaseName = "w13-main",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            )
            try {
                directHost.supportsSystemTrayOverride = false
                var trayUnsupported = false
                try {
                    directHost.updateTray(null, null, null, null, null, null, null)
                } catch (_: SystemTrayUnsupportedException) {
                    trayUnsupported = true
                }
                expect(trayUnsupported).toBe(true)

                var notifUnsupported = false
                try {
                    directHost.updateNotification("T", "B", null, null, emptyList())
                } catch (_: ServiceWorkerOngoingNotificationUnsupportedException) {
                    notifUnsupported = true
                }
                expect(notifUnsupported).toBe(true)

                directHost.supportsSystemTrayOverride = true
                directHost.updateTray(
                    iconPathOrUrl = "custom.png",
                    iconResource = ResourceID(0x7e010001, ResourceType.DRAWABLE, "w13_ic", "gui/drawable/w13_ic.png"),
                    tooltip = "W13 Tooltip",
                    badgeText = "3",
                    menu = ContextMenu().apply { addChild(MenuItem("Show")) },
                    onClick = null,
                    macosIconPathOrUrl = "mac-custom.png"
                )
                expect(directHost.sendToClient("unknown-cid", ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE))).toBe(false)
                directHost.disconnectClient("unknown-cid")
            } finally {
                directHost.shutdown()
            }
        } finally {
            DesktopOsHelpers.releaseSingleInstanceLock()
            epDir.deleteRecursively()
            tmpDir.deleteRecursively()
        }
    }
}

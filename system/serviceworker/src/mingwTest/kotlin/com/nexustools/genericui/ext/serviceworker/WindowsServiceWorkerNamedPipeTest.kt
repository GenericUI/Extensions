@file:OptIn(
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcConnection
import com.nexustools.knode.ipc.IpcServer
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import platform.posix.getenv
import platform.windows.GetCurrentProcessId
import platform.windows.GetTempPathW
import platform.windows.MAX_PATH
import platform.windows.RemoveDirectoryW
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.random.Random
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.jest.dsl.expect

private class WinSettingsFragment : Fragment()
private data class WinCommand(val name: String)
private data class WinPing(val seq: Int)
private data class WinPong(val seq: Int, val origin: String)
private class WinPipeWorker : ServiceWorker() {
    private val lock = AtomicBoolean(false)
    val receivedFromFragment = mutableListOf<WinCommand>()
    val disconnectedIds = mutableListOf<String>()

    override fun onStart() {
        onFragmentMessage<WinSettingsFragment, WinCommand> { _, msg ->
            withLock { receivedFromFragment.add(msg) }
        }
        onFragmentRequest<WinSettingsFragment, WinPing, WinPong> { handle, req ->
            WinPong(req.seq, "worker:${handle.fragmentId}")
        }
    }

    override fun onFragmentDisconnected(handle: ServiceWorkerFragmentHandle) {
        withLock { disconnectedIds.add(handle.fragmentId) }
    }

    fun snapshotReceived(): List<WinCommand> = withLock { receivedFromFragment.toList() }
    fun snapshotDisconnected(): List<String> = withLock { disconnectedIds.toList() }

    private inline fun <T> withLock(block: () -> T): T {
        while (!lock.compareAndSet(expectedValue = false, newValue = true)) {}
        return try {
            block()
        } finally {
            lock.store(false)
        }
    }
}
private class WinPipeRuntime(
    private val descriptor: DesktopEndpointDescriptor,
    private val worker: ServiceWorker,
    private val channelClient: DesktopServiceWorkerChannelClient = DesktopServiceWorkerChannelClient()
) : ServiceWorkerPlatformRuntime {
    override val isSupported: Boolean = true
    override val supportsMultipleWindows: Boolean = true
    override val supportsFragmentLaunch: Boolean = true
    override val supportsDialogFragments: Boolean = true
    override val supportsSystemTray: Boolean = true
    override val supportsOngoingNotification: Boolean = false
    override val supportsAutostart: Boolean = true
    override fun configure(options: ServiceWorkerOptions) {}
    override fun isClientConnected(): Boolean = channelClient.isConnected

    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean = channelClient.connectToEndpoint(
        descriptor = descriptor,
        onIncomingEnvelope = onIncomingEnvelope,
        onConnectionStateChanged = onConnectionChanged
    )

    override suspend fun disconnectClient() = channelClient.disconnect()
    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean =
        channelClient.sendEnvelope(envelope)

    override fun activeWorker(): ServiceWorker = worker
    override fun currentBackendTarget(): BackendTarget = BackendTarget.Windows
}
private fun createTempDir(prefix: String): String {
    val base = memScoped {
        val buf = allocArray<UShortVar>(MAX_PATH * 2)
        val len = GetTempPathW((MAX_PATH * 2).toUInt(), buf).toInt()
        if (len > 0) buf.toKString().trimEnd('\\', '/') else "C:\\Temp"
    }
    val path = "$base\\$prefix-${GetCurrentProcessId()}-${Random.nextInt(100_000, 999_999)}"
    expect(DesktopOsHelpers.ensureDirectoryExists(path)).toBe(true)
    return path
}
private fun deleteTempDir(dir: String, vararg knownFiles: String) {
    for (file in knownFiles) {
        DesktopOsHelpers.deleteFileIfExists("$dir\\$file")
    }
    RemoveDirectoryW(dir)
}
private fun registerCodecsAndFragments() {
    FragmentRegistry.clear()
    FragmentRegistry.register(WinSettingsFragment::class) { WinSettingsFragment() }
    FragmentRegistry.registerMetadata(
        fragmentClass = WinSettingsFragment::class,
        fragmentId = "com.test.win.SettingsFragment",
        route = "/win-settings"
    )

    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<WinCommand> {
        override val typeId = "win.WinCommand"
        override val messageClass = WinCommand::class
        override fun encode(value: WinCommand) = BinaryValue.ofObject(
            mapOf("name" to BinaryValue.ofString(value.name))
        )
        override fun decode(element: BinaryValue) = WinCommand(
            element.mapEntries["name"]?.asString().orEmpty()
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<WinPing> {
        override val typeId = "win.WinPing"
        override val messageClass = WinPing::class
        override fun encode(value: WinPing) = BinaryValue.ofObject(
            mapOf("seq" to BinaryValue.ofInt(value.seq))
        )
        override fun decode(element: BinaryValue) = WinPing(
            element.mapEntries["seq"]?.asInt() ?: 0
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<WinPong> {
        override val typeId = "win.WinPong"
        override val messageClass = WinPong::class
        override fun encode(value: WinPong) = BinaryValue.ofObject(
            mapOf(
                "seq" to BinaryValue.ofInt(value.seq),
                "origin" to BinaryValue.ofString(value.origin)
            )
        )
        override fun decode(element: BinaryValue) = WinPong(
            seq = element.mapEntries["seq"]?.asInt() ?: 0,
            origin = element.mapEntries["origin"]?.asString().orEmpty()
        )
    })
}
private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
    withTimeout(timeoutMs) {
        while (!predicate()) {
            delay(15L)
        }
    }
}

@JestSuite
val windowsServiceWorkerNamedPipeSuite: JestSuiteNode = jestSuite("WindowsServiceWorkerNamedPipeTest") {
    val codecIds = listOf(
            "win.WinCommand",
            "win.WinPing",
            "win.WinPong"
        )

    beforeEach {

        ServiceWorkerExtension.resetForTests()
        registerCodecsAndFragments()

    }

    afterEach {

        ServiceWorkerExtension.resetForTests()
        codecIds.forEach { ServiceWorkerCodecRegistry.unregister(it) }
        FragmentRegistry.clear()
        DesktopOsHelpers.releaseSingleInstanceLock()

    }


    it("buildPipeNameIsDeterministicAndIsolatedAcrossRuntimeDirs") {

        val dirA1 = "C:\\Users\\Alice\\AppData\\Local\\GenericUI\\AppA"
        val dirA2 = "c:/users/alice/appdata/local/genericui/appa/"
        val dirB = "C:\\Users\\Alice\\AppData\\Local\\GenericUI\\AppB"

        val addrA1 = IpcChannelAddress.resolveDesktopEndpoint("com.example.App", dirA1, osHint = "windows")
        val addrA2 = IpcChannelAddress.resolveDesktopEndpoint("  COM.EXAMPLE.APP ", dirA2, osHint = "windows")
        val addrB = IpcChannelAddress.resolveDesktopEndpoint("com.example.App", dirB, osHint = "windows")
        val addrDifferentApp = IpcChannelAddress.resolveDesktopEndpoint("com.example.Other", dirA1, osHint = "windows")

        expect(addrA1.transportKind).toEqual(IpcChannelAddress.TRANSPORT_WINDOWS_NAMED_PIPE)
        val nameA1 = addrA1.endpointAddress
        expect(nameA1.startsWith("\\\\.\\pipe\\genericui.")).toBe(true)
        expect(nameA1.endsWith(".ipc")).toBe(true)
        expect(addrA2.endpointAddress).toEqual(nameA1)
        expect(addrB.endpointAddress).not.toEqual(nameA1)
        expect(addrDifferentApp.endpointAddress).not.toEqual(nameA1)

        val parts = nameA1.removePrefix("\\\\.\\pipe\\genericui.").removeSuffix(".ipc").split('.')
        expect(parts.size).toEqual(2)
        expect(parts[0].length).toEqual(8)
        expect(parts[1].length).toEqual(16)
        expect(parts[0].all { it in '0'..'9' || it in 'a'..'f' }).toBe(true)
        expect(parts[1].all { it in '0'..'9' || it in 'a'..'f' }).toBe(true)

    }


    it("namedPipeServerAndClientSupportConcurrentConnectionsAndCleanShutdown") {
        runDesktopBlockingTest {
                val tempDir = createTempDir("genericui-win-pipe-conc")
                val server = IpcServer()
                try {
                    val serverConns = mutableListOf<IpcConnection>()
                    val connLock = AtomicBoolean(false)
                    expect(server.start("com.test.win.concurrent", tempDir) { conn ->
                            while (!connLock.compareAndSet(expectedValue = false, newValue = true)) {}
                            try {
                                serverConns.add(conn)
                            } finally {
                                connLock.store(false)
                            }
                            val req = conn.readBody(timeoutMs = 3_000)
                            if (req != null) {
                                val reply = ("ack:" + req.decodeToString()).encodeToByteArray()
                                conn.sendBody(reply)
                            }
                        }).toBe(true)
                    val boundAddr = (server.address).also { expect(it).toBeNotNull() }!!
                    expect(boundAddr.transportKind).toEqual(IpcChannelAddress.TRANSPORT_WINDOWS_NAMED_PIPE)
                    expect(boundAddr.endpointAddress.startsWith("\\\\.\\pipe\\genericui.")).toBe(true)

                    val results = withTimeout(8_000L) {
                        (1..4).map { idx ->
                            async(Dispatchers.IO) {
                                val client = IpcClient.connect(
                                    address = boundAddr,
                                    timeoutMs = 4_000
                                )
                                expect(client).toBeNotNull(); if (client == null) throw AssertionError("Expected client to be non-null")
                                try {
                                    expect(client.sendBody("hello-$idx".encodeToByteArray())).toBe(true)
                                    val reply = client.readBody(timeoutMs = 3_000)
                                    expect(reply).toBeNotNull(); if (reply == null) throw AssertionError("Expected reply to be non-null")
                                    reply.decodeToString()
                                } finally {
                                    client.close()
                                }
                            }
                        }.awaitAll()
                    }
                    expect(results).toEqual(listOf("ack:hello-1", "ack:hello-2", "ack:hello-3", "ack:hello-4"))

                    while (!connLock.compareAndSet(expectedValue = false, newValue = true)) {}
                    try {
                        serverConns.forEach { it.close() }
                        serverConns.clear()
                    } finally {
                        connLock.store(false)
                    }

                    server.close()
                    expect(IpcClient.connect(
                            address = boundAddr,
                            timeoutMs = 200
                        )).toBeNull()
                } finally {
                    server.close()
                    deleteTempDir(tempDir)
                }
            }
    }


    it("namedPipeHostRejectsBadTokenAndRoundTripsFragmentIpcAndCleanShutdown") {
        runDesktopBlockingTest {
                val tempDir = createTempDir("genericui-win-pipe-e2e")
                val endpointFile = "$tempDir\\serviceworker-endpoint.json"
                val worker = WinPipeWorker()
                val options = ServiceWorkerOptions(
                    appId = "com.test.win.pipe.e2e",
                    appName = "WinPipeTest",
                    hasWorker = true
                )
                val host = DesktopServiceWorkerHost(
                    options = options,
                    worker = worker,
                    endpointFilePath = endpointFile,
                    mainBinaryBaseName = "WinApp",
                    swingMainClassFqn = "",
                    stopEventLoop = {},
                    lockRelease = {}
                )
                try {
                    expect(host.start()).toBe(true)
                    worker.attachAndStart(host, options)

                    val rawEndpoint = DesktopOsHelpers.readTextFileOrNull(endpointFile)
                    expect(rawEndpoint).toBeNotNull(); if (rawEndpoint == null) throw AssertionError("Expected rawEndpoint to be non-null")
                    expect(rawEndpoint.contains(IpcChannelAddress.TRANSPORT_WINDOWS_NAMED_PIPE)).toBe(true)
                    val descriptor = DesktopEndpointDescriptor.parse(rawEndpoint)
                    expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")
                    expect(descriptor.transport).toEqual(IpcChannelAddress.TRANSPORT_WINDOWS_NAMED_PIPE)

                    val resolvedAddr = IpcChannelAddress.resolveDesktopEndpoint(options.appId, tempDir)
                    expect(descriptor.address).toEqual(resolvedAddr.endpointAddress)

                    // Verify bad auth token rejection over raw named pipe
                    val badClient = IpcClient.connect(
                        address = descriptor.toChannelAddress(),
                        timeoutMs = 4_000
                    )
                    expect(badClient).toBeNotNull(); if (badClient == null) throw AssertionError("Expected badClient to be non-null")
                    try {
                        val badAuth = ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_AUTH,
                            clientId = "bad-client",
                            payload = BinaryValue.ofString("wrong-token")
                        )
                        expect(badClient.sendPacket(DesktopIpcPacketMapper.toIpcPacket(badAuth))).toBe(true)
                        val authErrPacket = withTimeout(5_000L) {
                            badClient.receivePacket(timeoutMs = 3_000)
                        }
                        val authErrEnv = authErrPacket?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
                        expect(authErrEnv).toBeNotNull(); if (authErrEnv == null) throw AssertionError("Expected authErrEnv to be non-null")
                        expect(authErrEnv.kind).toEqual(ServiceWorkerEnvelope.KIND_AUTH_ERR)
                    } finally {
                        badClient.close()
                    }

                    // Full bidirectional DesktopServiceWorkerHost <-> DesktopServiceWorkerChannelClient round-trip
                    ServiceWorkerExtension.install(options)
                    ServiceWorkerExtension.installRuntimeOverrideForTests(WinPipeRuntime(descriptor, worker))
                    val channel = ServiceWorkerExtension.channel
                    expect(withTimeout(5_000L) { channel.connect() }).toBe(true)

                    val fragment = WinSettingsFragment()
                    val fragReceived = mutableListOf<WinCommand>()
                    val binding = ServiceWorkerFragmentBinding(
                        fragment = fragment,
                        channel = channel
                    ).apply {
                        onMessage<WinCommand> { msg -> fragReceived.add(msg) }
                        onRequest<WinPing, WinPong> { req ->
                            WinPong(req.seq, "fragment:windows")
                        }
                        start()
                    }

                    val handleDeferred = async {
                        worker.startFragmentAndAwait<WinSettingsFragment>(
                            args = FragmentBundle.of("pane" to "display"),
                            timeoutMs = 5_000L
                        )
                    }
                    val handle = withTimeout(5_000L) { handleDeferred.await() }
                    expect(handle.fragmentId).toEqual("com.test.win.SettingsFragment")
                    expect(worker.isFragmentActive<WinSettingsFragment>()).toBe(true)

                    worker.sendToFragment<WinSettingsFragment>(WinCommand("apply-hdr"))
                    waitUntil { fragReceived.size == 1 }
                    expect(fragReceived).toEqual(listOf(WinCommand("apply-hdr")))

                    val fragReply = withTimeout(5_000L) {
                        worker.requestFromFragment<WinSettingsFragment, WinPong>(
                            WinPing(17),
                            timeoutMs = 5_000L
                        )
                    }
                    expect(fragReply).toEqual(WinPong(17, "fragment:windows"))

                    binding.send(WinCommand("hdr-ready"))
                    waitUntil { worker.snapshotReceived().size == 1 }
                    expect(worker.snapshotReceived()).toEqual(listOf(WinCommand("hdr-ready")))

                    val workerReply = withTimeout(5_000L) {
                        binding.request<WinPong>(WinPing(29), timeoutMs = 5_000L)
                    }
                    expect(workerReply).toEqual(WinPong(29, "worker:com.test.win.SettingsFragment"))

                    channel.disconnect()
                    waitUntil {
                        !worker.isFragmentActive<WinSettingsFragment>() &&
                            worker.snapshotDisconnected().contains("com.test.win.SettingsFragment")
                    }
                    expect(worker.isFragmentActive<WinSettingsFragment>()).toBe(false)
                    binding.dispose()

                    worker.performStop()
                    host.shutdown()

                    expect(DesktopOsHelpers.readTextFileOrNull(endpointFile)).toBeNull()
                    expect(IpcClient.connect(
                            address = descriptor.toChannelAddress(),
                            timeoutMs = 200
                        )).toBeNull()
                } finally {
                    worker.performStop()
                    host.shutdown()
                    deleteTempDir(tempDir, "serviceworker-endpoint.json")
                }
            }
    }


    it("resolvedWorkerBinaryBaseNameResolvesSiblingExeWithSwSuffix") {

        val options = ServiceWorkerOptions(
            appId = "com.example.episodecaster",
            appName = "Episode Caster Receiver",
            baseName = "episode-caster-receiver"
        )
        expect(options.resolvedWorkerBinaryBaseName()).toEqual("episode-caster-receiver-sw")
        val cmd = DesktopOsHelpers.resolveSiblingBinaryCommand(
            siblingBaseName = options.resolvedWorkerBinaryBaseName(),
            jvmMainClassFqn = ""
        )
        expect(cmd).toBeNotNull(); if (cmd == null) throw AssertionError("Expected cmd to be non-null")
        expect(cmd.first.endsWith("\\episode-caster-receiver-sw.exe")).toBe(true)
        expect(cmd.second).toEqual(emptyList())

    }


    it("spawnDetachedProcessLaunchesDetachedProcessAndReturnsFalseForMissingExecutable") {
        runDesktopBlockingTest {
                val tempDir = createTempDir("genericui-win-spawn")
                val markerFile = "$tempDir\\detached-marker.txt"
                try {
                    expect(DesktopOsHelpers.spawnDetachedProcess(
                            executablePath = "$tempDir\\missing-sw.exe",
                            args = listOf("--probe"),
                            workingDir = tempDir
                        )).toBe(false)

                    val comSpec = getenv("ComSpec")?.toKString()?.takeIf { it.isNotBlank() }
                        ?: "C:\\Windows\\System32\\cmd.exe"
                    expect(DesktopOsHelpers.spawnDetachedProcess(
                            executablePath = comSpec,
                            args = listOf("/c", "copy", "/y", "NUL", markerFile),
                            workingDir = tempDir
                        )).toBe(true)
                    waitUntil(timeoutMs = 5_000L) {
                        DesktopOsHelpers.readTextFileOrNull(markerFile) != null
                    }
                } finally {
                    deleteTempDir(tempDir, "detached-marker.txt")
                }
            }
    }
}

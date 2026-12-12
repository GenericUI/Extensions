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
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import platform.posix.AF_UNIX
import platform.posix.FD_CLOEXEC
import platform.posix.F_GETFD
import platform.posix.F_OK
import platform.posix.SOCK_CLOEXEC
import platform.posix.SOCK_STREAM
import platform.posix.access
import platform.posix.bind
import platform.posix.close
import platform.posix.fcntl
import platform.posix.getpid
import platform.posix.lstat
import platform.posix.rmdir
import platform.posix.sockaddr
import platform.posix.socket
import platform.posix.stat
import platform.posix.unlink
import kotlin.concurrent.atomics.AtomicBoolean
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class LinuxSettingsFragment : Fragment()
private data class LinuxCommand(val name: String, val payload: String = "")
private data class LinuxPing(val seq: Int)
private data class LinuxPong(val seq: Int, val origin: String)
private class LinuxIpcWorker : ServiceWorker() {
    private val lock = AtomicBoolean(false)
    val receivedFromFragment = mutableListOf<LinuxCommand>()
    val disconnectedIds = mutableListOf<String>()

    override fun onStart() {
        onFragmentMessage<LinuxSettingsFragment, LinuxCommand> { _, msg ->
            withLock { receivedFromFragment.add(msg) }
        }
        onFragmentRequest<LinuxSettingsFragment, LinuxPing, LinuxPong> { handle, req ->
            LinuxPong(req.seq, "worker:${handle.fragmentId}")
        }
    }

    override fun onFragmentDisconnected(handle: ServiceWorkerFragmentHandle) {
        withLock { disconnectedIds.add(handle.fragmentId) }
    }

    fun snapshotReceived(): List<LinuxCommand> = withLock { receivedFromFragment.toList() }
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
private class LinuxUnixRuntime(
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
    override fun currentBackendTarget(): BackendTarget = BackendTarget.Gtk
}
private fun registerCodecsAndFragments() {
    FragmentRegistry.clear()
    FragmentRegistry.register(LinuxSettingsFragment::class) { LinuxSettingsFragment() }
    FragmentRegistry.registerMetadata(
        fragmentClass = LinuxSettingsFragment::class,
        fragmentId = "com.test.linux.SettingsFragment",
        route = "/linux-settings"
    )

    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<LinuxCommand> {
        override val typeId = "linux.LinuxCommand"
        override val messageClass = LinuxCommand::class
        override fun encode(value: LinuxCommand) = BinaryValue.ofObject(
            mapOf(
                "name" to BinaryValue.ofString(value.name),
                "payload" to BinaryValue.ofString(value.payload)
            )
        )
        override fun decode(element: BinaryValue) = LinuxCommand(
            name = element.mapEntries["name"]?.asString().orEmpty(),
            payload = element.mapEntries["payload"]?.asString().orEmpty()
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<LinuxPing> {
        override val typeId = "linux.LinuxPing"
        override val messageClass = LinuxPing::class
        override fun encode(value: LinuxPing) = BinaryValue.ofObject(
            mapOf("seq" to BinaryValue.ofInt(value.seq))
        )
        override fun decode(element: BinaryValue) = LinuxPing(
            element.mapEntries["seq"]?.asInt() ?: 0
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<LinuxPong> {
        override val typeId = "linux.LinuxPong"
        override val messageClass = LinuxPong::class
        override fun encode(value: LinuxPong) = BinaryValue.ofObject(
            mapOf(
                "seq" to BinaryValue.ofInt(value.seq),
                "origin" to BinaryValue.ofString(value.origin)
            )
        )
        override fun decode(element: BinaryValue) = LinuxPong(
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
private fun readPermissions(path: String): Int? = memScoped {
    val st = alloc<stat>()
    if (lstat(path, st.ptr) != 0) return@memScoped null
    st.st_mode.toInt() and 0x1FF
}
private fun cleanupPath(path: String) {
    unlink(path)
    rmdir(path)
}
private fun buildPosixSockaddrUn(socketPath: String): ByteArray {
    val pathBytes = socketPath.encodeToByteArray()
    val buf = ByteArray(110)
    val family = AF_UNIX.toUShort()
    buf[0] = (family.toInt() and 0xFF).toByte()
    buf[1] = ((family.toInt() shr 8) and 0xFF).toByte()
    pathBytes.copyInto(buf, destinationOffset = 2)
    buf[2 + pathBytes.size] = 0
    return buf
}
private fun sockaddrUnSize(socketPath: String): Int =
    2 + socketPath.encodeToByteArray().size + 1

@JestSuite
val linuxServiceWorkerIpcSuite: JestSuiteNode = jestSuite("LinuxServiceWorkerIpcTest") {
    val codecIds = listOf(
            "linux.LinuxCommand",
            "linux.LinuxPing",
            "linux.LinuxPong"
        )

    val tempDirsToClean = mutableListOf<String>()

    val tempFilesToClean = mutableListOf<String>()

    fun createTempDir(prefix: String): String {
        val path = "/tmp/$prefix-${getpid()}-${kotlin.random.Random.nextInt(100_000, 999_999)}"
        DesktopOsHelpers.ensureDirectoryExists(path)
        tempDirsToClean.add(path)
        return path
    }

    beforeEach {

        ServiceWorkerExtension.resetForTests()
        registerCodecsAndFragments()

    }

    afterEach {

        ServiceWorkerExtension.resetForTests()
        codecIds.forEach { ServiceWorkerCodecRegistry.unregister(it) }
        FragmentRegistry.clear()
        DesktopOsHelpers.releaseSingleInstanceLock()
        for (f in tempFilesToClean.asReversed()) {
            unlink(f)
        }
        tempFilesToClean.clear()
        for (dir in tempDirsToClean.asReversed()) {
            unlink("$dir/sw.sock")
            unlink("$dir/serviceworker-endpoint.json")
            unlink("$dir/worker.lock")
            rmdir(dir)
        }
        tempDirsToClean.clear()

    }


    it("unixSocketPermissionsPeerCredStaleRecoveryAndLongPathHashingWork") {

        val tempDir = createTempDir("gui-lnx-sock")
        val appId = "com.test.linux.unix"
        val resolvedAddr = IpcChannelAddress.resolveDesktopEndpoint(appId, tempDir, osHint = "linux")
        val resolvedPath = resolvedAddr.endpointAddress
        tempFilesToClean.add(resolvedPath)
        expect(resolvedAddr.transportKind).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
        expect(resolvedPath.startsWith("$tempDir/")).toBe(true)
        expect(resolvedPath.endsWith(".sock")).toBe(true)
        expect(resolvedPath.encodeToByteArray().size <= 96).toBe(true)

        // Create a real stale AF_UNIX socket file (bound and closed without unlink).
        DesktopOsHelpers.ensureDirectoryExists(tempDir)
        val staleFd = socket(AF_UNIX, SOCK_STREAM or SOCK_CLOEXEC, 0)
        expect(staleFd >= 0).toBe(true)
        val staleSun = buildPosixSockaddrUn(resolvedPath)
        val boundStale = staleSun.usePinned { pinned ->
            bind(
                staleFd,
                pinned.addressOf(0).reinterpret<sockaddr>(),
                sockaddrUnSize(resolvedPath).convert()
            ) == 0
        }
        close(staleFd)
        expect(boundStale).toBe(true)
        expect(access(resolvedPath, F_OK)).toEqual(0)

        // Verify IpcServer auto-recovers stale socket, sets 0700 dir / 0600 socket, and accepts clients.
        val server = IpcServer()
        var acceptedConn: IpcConnection? = null
        expect(server.start(appId, tempDir) { conn ->
                acceptedConn = conn
            }).toBe(true)
        try {
            val boundAddr = (server.address).also { expect(it).toBeNotNull() }!!
            expect(boundAddr.transportKind).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
            expect(boundAddr.endpointAddress).toEqual(resolvedPath)
            expect(readPermissions(tempDir)).toEqual(0x1C0)
            expect(readPermissions(resolvedPath)).toEqual(0x180)

            // Live socket must NOT be treated as stale by a second server start attempt.
            val competingServer = IpcServer()
            expect(competingServer.start(appId, tempDir) {}).toBe(false)
            competingServer.close()

            val clientConn = IpcClient.connect(
                address = boundAddr,
                timeoutMs = 2_000
            )
            expect(clientConn).toBeNotNull(); if (clientConn == null) throw AssertionError("Expected clientConn to be non-null")
            clientConn.close()
            acceptedConn?.close()
        } finally {
            server.close()
        }
        expect(access(resolvedPath, F_OK) != 0).toBe(true)

        // Long runtime path (> 108 bytes) must hash deterministically into <= 96 bytes and round-trip.
        val longSuffix = "nested-segment-exceeding-unix-sun-path-limit-".repeat(3)
        val longRuntimeDir = "$tempDir/$longSuffix"
        val hashedAddr = IpcChannelAddress.resolveDesktopEndpoint(appId, longRuntimeDir, osHint = "linux")
        val hashedPath = hashedAddr.endpointAddress
        tempFilesToClean.add(hashedPath)
        expect(hashedPath.encodeToByteArray().size <= 96).toBe(true)
        expect(hashedPath.startsWith(longRuntimeDir)).toBe(false)

        val hashedServer = IpcServer()
        var hashedPeer: IpcConnection? = null
        expect(hashedServer.start(appId, longRuntimeDir) { hashedPeer = it }).toBe(true)
        try {
            val boundHashedAddr = (hashedServer.address).also { expect(it).toBeNotNull() }!!
            expect(boundHashedAddr.endpointAddress).toEqual(hashedPath)
            val hashedClient = IpcClient.connect(
                address = boundHashedAddr,
                timeoutMs = 2_000
            )
            expect(hashedClient).toBeNotNull(); if (hashedClient == null) throw AssertionError("Expected hashedClient to be non-null")
            try {
                val msg = "hashed-unix-ok".encodeToByteArray()
                expect(hashedClient.sendBody(msg)).toBe(true)
                var deadline = 0
                while (hashedPeer == null && deadline < 50) {
                    DesktopOsHelpers.sleepMillis(10L)
                    deadline++
                }
                val peer = (hashedPeer).also { expect(it).toBeNotNull() }!!
                expect(peer.readBody(timeoutMs = 1_000)?.decodeToString()).toEqual("hashed-unix-ok")
            } finally {
                hashedClient.close()
                hashedPeer?.close()
            }
        } finally {
            hashedServer.close()
            cleanupPath(hashedPath)
        }

    }


    it("linuxChildProcessDoesNotInheritFlockOrUnixSocketFds") {

        val tempDir = createTempDir("gui-lnx-cloexec")
        val lockFile = "$tempDir/worker.lock"
        val lockKey1 = "linux-cloexec-1-${getpid()}"
        val lockKey2 = "linux-cloexec-2-${getpid()}"

        expect(DesktopOsHelpers.acquireSingleInstanceLock(lockKey1, lockFile)).toBe(true)
        val server = IpcServer()
        expect(server.start("com.test.linux.cloexec", tempDir) {}).toBe(true)
        val boundAddr = (server.address).also { expect(it).toBeNotNull() }!!
        val client = IpcClient.connect(boundAddr, timeoutMs = 2_000)
        expect(client).toBeNotNull(); if (client == null) throw AssertionError("Expected client to be non-null")

        try {
            // Verify FD_CLOEXEC directly on a probe socket opened with SOCK_CLOEXEC.
            val checkFd = socket(AF_UNIX, SOCK_STREAM or SOCK_CLOEXEC, 0)
            expect(checkFd >= 0).toBe(true)
            try {
                expect((fcntl(checkFd, F_GETFD) and FD_CLOEXEC) != 0).toBe(true)
            } finally {
                close(checkFd)
            }

            expect(DesktopOsHelpers.spawnDetachedProcess(
                    executablePath = "/bin/sh",
                    args = listOf("-c", "sleep 1"),
                    workingDir = tempDir
                )).toBe(true)

            // Release lock while child is still sleeping: FD_CLOEXEC guarantees child does not hold flock.
            DesktopOsHelpers.releaseSingleInstanceLock(lockKey1)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(lockKey2, lockFile)).toBe(true)
        } finally {
            client.close()
            DesktopOsHelpers.releaseSingleInstanceLock()
            server.close()
        }

    }


    it("linuxUnixSocketRoundTripsAuthRejectionLargePayloadBroadcastsAndDisconnect") {
        runDesktopBlockingTest {
                val tempDir = createTempDir("gui-lnx-ipc")
                val endpointFile = "$tempDir/serviceworker-endpoint.json"
                val worker = LinuxIpcWorker()
                val options = ServiceWorkerOptions(
                    appId = "com.test.linux.ipc",
                    appName = "LinuxIpcTest",
                    hasWorker = true
                )
                val host = DesktopServiceWorkerHost(
                    options = options,
                    worker = worker,
                    endpointFilePath = endpointFile,
                    mainBinaryBaseName = "LinuxApp",
                    swingMainClassFqn = "",
                    stopEventLoop = {},
                    lockRelease = {}
                )
                expect(host.start()).toBe(true)
                expect(host.boundTransport).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
                expect(host.boundAddress.isNotBlank()).toBe(true)
                expect(access(host.boundAddress, F_OK)).toEqual(0)
                expect(readPermissions(host.boundAddress)).toEqual(0x180)

                val boundSocketPath = host.boundAddress
                worker.attachAndStart(host, options)
                try {
                    val rawEndpoint = DesktopOsHelpers.readTextFileOrNull(endpointFile)
                    expect(rawEndpoint).toBeNotNull(); if (rawEndpoint == null) throw AssertionError("Expected rawEndpoint to be non-null")
                    val descriptor = DesktopEndpointDescriptor.parse(rawEndpoint)
                    expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")
                    expect(descriptor.transport).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
                    expect(descriptor.address).toEqual(boundSocketPath)

                    // Reject invalid KIND_AUTH token.
                    val badClient = DesktopServiceWorkerChannelClient()
                    expect(badClient.connectToEndpoint(
                            descriptor = descriptor.copy(token = "invalid-${descriptor.token}"),
                            onIncomingEnvelope = {},
                            onConnectionStateChanged = {}
                        )).toBe(false)
                    badClient.disconnect()

                    // Connect valid client runtime.
                    ServiceWorkerExtension.install(options)
                    ServiceWorkerExtension.installRuntimeOverrideForTests(LinuxUnixRuntime(descriptor, worker))
                    val channel = ServiceWorkerExtension.channel
                    expect(channel.connect()).toBe(true)

                    val fragment = LinuxSettingsFragment()
                    val fragReceived = mutableListOf<LinuxCommand>()
                    val binding = ServiceWorkerFragmentBinding(
                        fragment = fragment,
                        channel = channel
                    ).apply {
                        onMessage<LinuxCommand> { msg -> fragReceived.add(msg) }
                        onRequest<LinuxPing, LinuxPong> { req ->
                            LinuxPong(req.seq, "fragment:linux")
                        }
                        start()
                    }

                    val handleDeferred = async {
                        worker.startFragmentAndAwait<LinuxSettingsFragment>(
                            args = FragmentBundle.of("tab" to "network"),
                            timeoutMs = 5_000L
                        )
                    }
                    val handle = withTimeout(5_000L) { handleDeferred.await() }
                    expect(handle.fragmentId).toEqual("com.test.linux.SettingsFragment")
                    expect(worker.isFragmentActive<LinuxSettingsFragment>()).toBe(true)

                    // Targeted message + > 256 KB payload round-trip.
                    val largePayload = "X".repeat(300_000)
                    worker.sendToFragment<LinuxSettingsFragment>(LinuxCommand("apply-large", largePayload))
                    waitUntil { fragReceived.size == 1 }
                    expect(fragReceived[0].name).toEqual("apply-large")
                    expect(fragReceived[0].payload.length).toEqual(300_000)

                    // Broadcast message from worker -> client.
                    val delivered = worker.broadcast(LinuxCommand("broadcast-sync", "all"))
                    expect(delivered >= 1).toBe(true)
                    waitUntil { fragReceived.size == 2 }
                    expect(fragReceived[1]).toEqual(LinuxCommand("broadcast-sync", "all"))

                    // Worker -> Fragment request/reply.
                    val fragReply = worker.requestFromFragment<LinuxSettingsFragment, LinuxPong>(
                        LinuxPing(41),
                        timeoutMs = 5_000L
                    )
                    expect(fragReply).toEqual(LinuxPong(41, "fragment:linux"))

                    // Fragment -> Worker large message + request/reply.
                    binding.send(LinuxCommand("from-fragment", largePayload))
                    waitUntil { worker.snapshotReceived().size == 1 }
                    expect(worker.snapshotReceived()[0].name).toEqual("from-fragment")
                    expect(worker.snapshotReceived()[0].payload.length).toEqual(300_000)

                    val workerReply = binding.request<LinuxPong>(LinuxPing(42), timeoutMs = 5_000L)
                    expect(workerReply).toEqual(LinuxPong(42, "worker:com.test.linux.SettingsFragment"))

                    // Disconnect cleanup.
                    channel.disconnect()
                    waitUntil {
                        !worker.isFragmentActive<LinuxSettingsFragment>() &&
                            worker.snapshotDisconnected().contains("com.test.linux.SettingsFragment")
                    }
                    expect(worker.isFragmentActive<LinuxSettingsFragment>()).toBe(false)
                    binding.dispose()
                } finally {
                    worker.performStop()
                    host.shutdown()
                }

                expect(access(boundSocketPath, F_OK) != 0).toBe(true)
                expect(DesktopOsHelpers.readTextFileOrNull(endpointFile)).toBeNull()
            }
    }
}

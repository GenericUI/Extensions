@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.knode.ipc.IpcServer
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import com.nexustools.knode.runtime.KNodePlatformLock
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.posix.F_OK
import platform.posix.access
import platform.posix.getpid
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class MacosSettingsFragment : Fragment()
private data class MacosCommand(val name: String)
private data class MacosPing(val seq: Int)
private data class MacosPong(val seq: Int, val origin: String)
private class MacosIpcWorker : ServiceWorker() {
    private val lock = KNodePlatformLock()
    val receivedFromClient = mutableListOf<MacosCommand>()
    val receivedFromFragment = mutableListOf<MacosCommand>()
    val recordedClients = mutableListOf<ServiceWorkerClient>()
    val disconnectedClientIds = mutableListOf<String>()
    val disconnectedFragmentIds = mutableListOf<String>()

    override fun onStart() {
        onMessage<MacosCommand> { _, msg ->
            withLock { receivedFromClient.add(msg) }
        }
        onRequest<MacosPing> { _, req, reply ->
            reply.send(MacosPong(req.seq, "worker:xpc"))
        }
        onFragmentMessage<MacosSettingsFragment, MacosCommand> { _, msg ->
            withLock { receivedFromFragment.add(msg) }
        }
        onFragmentRequest<MacosSettingsFragment, MacosPing, MacosPong> { handle, req ->
            MacosPong(req.seq, "worker:${handle.fragmentId}")
        }
    }

    override fun onClientConnected(client: ServiceWorkerClient) {
        withLock { recordedClients.add(client) }
    }

    override fun onClientDisconnected(client: ServiceWorkerClient) {
        withLock { disconnectedClientIds.add(client.clientId) }
    }

    override fun onFragmentDisconnected(handle: ServiceWorkerFragmentHandle) {
        withLock { disconnectedFragmentIds.add(handle.fragmentId) }
    }

    fun snapshotReceivedClient(): List<MacosCommand> = withLock { receivedFromClient.toList() }
    fun snapshotReceivedFragment(): List<MacosCommand> = withLock { receivedFromFragment.toList() }
    fun snapshotConnectedClients(): List<ServiceWorkerClient> = withLock { recordedClients.toList() }
    fun snapshotDisconnectedClients(): List<String> = withLock { disconnectedClientIds.toList() }
    fun snapshotDisconnectedFragments(): List<String> = withLock { disconnectedFragmentIds.toList() }

    private inline fun <T> withLock(block: () -> T): T = lock.withLock(block)
}
private class MacosIpcRuntime(
    private val descriptor: DesktopEndpointDescriptor,
    private val worker: ServiceWorker,
    private val ipcClient: DesktopServiceWorkerChannelClient = DesktopServiceWorkerChannelClient()
) : ServiceWorkerPlatformRuntime {
    override val isSupported: Boolean = true
    override val supportsMultipleWindows: Boolean = true
    override val supportsFragmentLaunch: Boolean = true
    override val supportsDialogFragments: Boolean = true
    override val supportsSystemTray: Boolean = true
    override val supportsOngoingNotification: Boolean = false
    override val supportsAutostart: Boolean = true
    override fun configure(options: ServiceWorkerOptions) {}
    override fun isClientConnected(): Boolean = ipcClient.isConnected

    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean = ipcClient.connectToEndpoint(
        descriptor = descriptor,
        onIncomingEnvelope = onIncomingEnvelope,
        onConnectionStateChanged = onConnectionChanged
    )

    override suspend fun disconnectClient() = ipcClient.disconnect()
    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean =
        ipcClient.sendEnvelope(envelope)

    override fun activeWorker(): ServiceWorker = worker
    override fun currentBackendTarget(): BackendTarget = BackendTarget.MacOS
}
private fun createTempDir(prefix: String): String {
    val base = NSTemporaryDirectory().trimEnd('/')
    val path = "$base/$prefix-${getpid()}-${kotlin.random.Random.nextInt(100_000, 999_999)}"
    DesktopOsHelpers.ensureDirectoryExists(path)
    return path
}
private fun registerCodecsAndFragments() {
    FragmentRegistry.clear()
    FragmentRegistry.register(MacosSettingsFragment::class) { MacosSettingsFragment() }
    FragmentRegistry.registerMetadata(
        fragmentClass = MacosSettingsFragment::class,
        fragmentId = "com.test.macos.SettingsFragment",
        route = "/macos-settings"
    )

    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<MacosCommand> {
        override val typeId = "macos.MacosCommand"
        override val messageClass = MacosCommand::class
        override fun encode(value: MacosCommand) = BinaryValue.ofObject(
            mapOf("name" to BinaryValue.ofString(value.name))
        )
        override fun decode(element: BinaryValue) = MacosCommand(
            element.mapEntries["name"]?.asString().orEmpty()
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<MacosPing> {
        override val typeId = "macos.MacosPing"
        override val messageClass = MacosPing::class
        override fun encode(value: MacosPing) = BinaryValue.ofObject(
            mapOf("seq" to BinaryValue.ofInt(value.seq))
        )
        override fun decode(element: BinaryValue) = MacosPing(
            element.mapEntries["seq"]?.asInt() ?: 0
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<MacosPong> {
        override val typeId = "macos.MacosPong"
        override val messageClass = MacosPong::class
        override fun encode(value: MacosPong) = BinaryValue.ofObject(
            mapOf(
                "seq" to BinaryValue.ofInt(value.seq),
                "origin" to BinaryValue.ofString(value.origin)
            )
        )
        override fun decode(element: BinaryValue) = MacosPong(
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
val macosServiceWorkerFragmentIpcSuite: JestSuiteNode = jestSuite("MacosServiceWorkerFragmentIpcTest") {
    val codecIds = listOf(
            "macos.MacosCommand",
            "macos.MacosPing",
            "macos.MacosPong"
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


    it("macosChildProcessDoesNotInheritFlockOrUnixSocketFds") {

        val tempDir = createTempDir("genericui-macos-cloexec")
        try {
            val lockFile = "$tempDir/worker.lock"
            val lockKey1 = "cloexec-key-1-${getpid()}"
            val lockKey2 = "cloexec-key-2-${getpid()}"

            expect(DesktopOsHelpers.acquireSingleInstanceLock(lockKey1, lockFile)).toBe(true)
            val ipcServer = IpcServer()
            expect(ipcServer.start("com.test.macos.cloexec", tempDir) {}).toBe(true)
            val boundAddr = (ipcServer.address).also { expect(it).toBeNotNull() }!!
            expect(boundAddr.transportKind).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)

            try {
                expect(DesktopOsHelpers.spawnDetachedProcess(
                        executablePath = "/bin/sh",
                        args = listOf("-c", "sleep 1"),
                        workingDir = tempDir
                    )).toBe(true)

                // Release lock in parent while child process is still alive: because FD_CLOEXEC
                // was set on lockFile FD, the child process does not hold an inherited flock reference.
                DesktopOsHelpers.releaseSingleInstanceLock(lockKey1)
                expect(DesktopOsHelpers.acquireSingleInstanceLock(lockKey2, lockFile)).toBe(true)

                // Closing the server while child is still alive must release the socket cleanly so a
                // fresh server can bind the same path immediately without FD inheritance conflicts.
                ipcServer.close()
                val reboundServer = IpcServer()
                try {
                    expect(reboundServer.start("com.test.macos.cloexec", tempDir) {}).toBe(true)
                } finally {
                    reboundServer.close()
                }
            } finally {
                DesktopOsHelpers.releaseSingleInstanceLock()
                ipcServer.close()
            }
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tempDir, error = null)
        }

    }


    it("macosUnixSocketRoundTripsFragmentLaunchAndBidirectionalIpc") {

        // Ensure >96-byte runtimeDir so Darwin AF_UNIX falls back to shortened socket path <= 96 bytes.
        val tempDir = createTempDir(
            "genericui-macos-very-long-runtime-directory-path-for-unix-socket-truncation-verification"
        )
        try {
            expect(tempDir.encodeToByteArray().size > 96).toBe(true)
            val appId = "com.test.macos.frag.unix"
            val resolvedAddr = IpcChannelAddress.resolveDesktopEndpoint(appId, tempDir, osHint = "macos")
            expect(resolvedAddr.transportKind).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
            val resolvedSocketPath = resolvedAddr.endpointAddress
            expect(resolvedSocketPath.encodeToByteArray().size <= 96).toBe(true)
            expect(resolvedSocketPath.startsWith(tempDir)).toBe(false)

            val endpointFile = "$tempDir/serviceworker-endpoint.json"
            val worker = MacosIpcWorker()
            val options = ServiceWorkerOptions(
                appId = appId,
                appName = "MacosFragTest",
                hasWorker = true
            )
            val host = DesktopServiceWorkerHost(
                options = options,
                worker = worker,
                endpointFilePath = endpointFile,
                mainBinaryBaseName = "MacosApp",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            )
            expect(host.start()).toBe(true)
            expect(host.boundTransport).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
            expect(access(resolvedSocketPath, F_OK)).toEqual(0)
            worker.attachAndStart(host, options)
            try {
                val rawEndpoint = DesktopOsHelpers.readTextFileOrNull(endpointFile)
                expect(rawEndpoint).toBeNotNull(); if (rawEndpoint == null) throw AssertionError("Expected rawEndpoint to be non-null")
                val descriptor = DesktopEndpointDescriptor.parse(rawEndpoint)
                expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")

                ServiceWorkerExtension.install(options)
                ServiceWorkerExtension.installRuntime(MacosIpcRuntime(descriptor, worker))
                val channel = ServiceWorkerExtension.channel
                expect(channel.connect()).toBe(true)

                val fragment = MacosSettingsFragment()
                val fragReceived = mutableListOf<MacosCommand>()
                val binding = ServiceWorkerFragmentBinding(
                    fragment = fragment,
                    channel = channel
                ).apply {
                    onMessage<MacosCommand> { msg -> fragReceived.add(msg) }
                    onRequest<MacosPing, MacosPong> { req ->
                        MacosPong(req.seq, "fragment:macos")
                    }
                    start()
                }

                val handle = coroutineScope {
                    val handleDeferred = async {
                        worker.startFragmentAndAwait<MacosSettingsFragment>(
                            args = FragmentBundle.of("pane" to "audio"),
                            timeoutMs = 5_000L
                        )
                    }
                    withTimeout(5_000L) { handleDeferred.await() }
                }
                expect(handle.fragmentId).toEqual("com.test.macos.SettingsFragment")
                expect(worker.isFragmentActive<MacosSettingsFragment>()).toBe(true)

                worker.sendToFragment<MacosSettingsFragment>(MacosCommand("apply-audio"))
                waitUntil { fragReceived.size == 1 }
                expect(fragReceived).toEqual(listOf(MacosCommand("apply-audio")))

                val fragReply = worker.requestFromFragment<MacosSettingsFragment, MacosPong>(
                    MacosPing(11),
                    timeoutMs = 5_000L
                )
                expect(fragReply).toEqual(MacosPong(11, "fragment:macos"))

                binding.send(MacosCommand("audio-ready"))
                waitUntil { worker.snapshotReceivedFragment().size == 1 }
                expect(worker.snapshotReceivedFragment()).toEqual(listOf(MacosCommand("audio-ready")))

                val workerReply = binding.request<MacosPong>(MacosPing(22), timeoutMs = 5_000L)
                expect(workerReply).toEqual(MacosPong(22, "worker:com.test.macos.SettingsFragment"))

                channel.disconnect()
                waitUntil {
                    !worker.isFragmentActive<MacosSettingsFragment>() &&
                        worker.snapshotDisconnectedFragments().contains("com.test.macos.SettingsFragment")
                }
                expect(worker.isFragmentActive<MacosSettingsFragment>()).toBe(false)
                binding.dispose()
            } finally {
                worker.performStop()
                host.shutdown()
            }
            expect(access(resolvedSocketPath, F_OK) != 0).toBe(true)
            expect(DesktopOsHelpers.readTextFileOrNull(endpointFile)).toEqual(null)
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tempDir, error = null)
        }

    }


    it("macosIpcHostRoundTripsAuthRejectionMessagesRequestsLargePayloadAndDisconnect") {

        expect(IpcChannelAddress.TRANSPORT_MACOS_XPC_MACH).toEqual("macos-xpc-mach")
        val tempDir = createTempDir("genericui-macos-large-ipc")
        val endpointFile = "$tempDir/serviceworker-endpoint.json"
        val worker = MacosIpcWorker()
        val options = ServiceWorkerOptions(appId = "com.test.macos.ipc.large", appName = "MacosIpcTest", hasWorker = true)
        val host = DesktopServiceWorkerHost(
            options = options,
            worker = worker,
            endpointFilePath = endpointFile,
            mainBinaryBaseName = "MacosApp",
            swingMainClassFqn = "",
            stopEventLoop = {},
            lockRelease = {}
        )
        expect(host.start()).toBe(true)
        worker.attachAndStart(host, options)

        val channelClient = DesktopServiceWorkerChannelClient()
        try {
            val descriptor = DesktopEndpointDescriptor.parse(DesktopOsHelpers.readTextFileOrNull(endpointFile))
            expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")

            // 1. Bad token rejection over :extensions:system:ipc
            val badConn = IpcClient.connect(descriptor.toChannelAddress(), timeoutMs = 3_000)
            expect(badConn).toBeNotNull(); if (badConn == null) throw AssertionError("Expected badConn to be non-null")
            try {
                expect(badConn.sendPacket(
                        DesktopIpcPacketMapper.toIpcPacket(
                            ServiceWorkerEnvelope(
                                kind = ServiceWorkerEnvelope.KIND_AUTH,
                                clientId = "bad-macos-client",
                                payload = BinaryValue.ofString("wrong-token")
                            )
                        )
                    )).toBe(true)
                val errPacket = badConn.receivePacket(timeoutMs = 3_000)
                val errReply = errPacket?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
                expect(errReply).toBeNotNull(); if (errReply == null) throw AssertionError("Expected errReply to be non-null")
                expect(errReply.kind).toEqual(ServiceWorkerEnvelope.KIND_AUTH_ERR)
            } finally {
                badConn.close()
            }

            // 2. Valid token handshake + bidirectional typed messages, requests, >256KB payload, disconnect
            ServiceWorkerExtension.install(options)
            ServiceWorkerExtension.installRuntime(MacosIpcRuntime(descriptor, worker))
            val channel = ServiceWorkerExtension.channel
            val clientReceived = mutableListOf<MacosCommand>()
            val msgSub = channel.onMessage<MacosCommand> { msg -> clientReceived.add(msg) }
            val reqSub = channel.onRequest<MacosPing> { req, reply ->
                reply.send(MacosPong(req.seq, "client:ipc"))
            }

            expect(channel.connect()).toBe(true)
            waitUntil { worker.snapshotConnectedClients().isNotEmpty() }
            val workerClientHandle = worker.snapshotConnectedClients().first()

            // Bidirectional messages
            channel.send(MacosCommand("ipc-to-worker"))
            waitUntil { worker.snapshotReceivedClient().size == 1 }
            expect(worker.snapshotReceivedClient()).toEqual(listOf(MacosCommand("ipc-to-worker")))

            expect(worker.broadcast(MacosCommand("ipc-to-client"))).toEqual(1)
            waitUntil { clientReceived.size == 1 }
            expect(clientReceived).toEqual(listOf(MacosCommand("ipc-to-client")))

            // Bidirectional requests/replies
            val workerReply = channel.request<MacosPong>(MacosPing(77), timeoutMs = 5_000L)
            expect(workerReply).toEqual(MacosPong(77, "worker:xpc"))

            val clientReply = workerClientHandle.request<MacosPong>(MacosPing(88), timeoutMs = 5_000L)
            expect(clientReply).toEqual(MacosPong(88, "client:ipc"))

            // Large > 256 KB payload in both directions
            val largePayload = "X".repeat(300 * 1024)
            expect(largePayload.encodeToByteArray().size > 256 * 1024).toBe(true)

            channel.send(MacosCommand(largePayload))
            waitUntil { worker.snapshotReceivedClient().size == 2 }
            expect(worker.snapshotReceivedClient().last().name).toEqual(largePayload)

            expect(worker.broadcast(MacosCommand(largePayload))).toEqual(1)
            waitUntil { clientReceived.size == 2 }
            expect(clientReceived.last().name).toEqual(largePayload)

            // Disconnect cleanup
            channel.disconnect()
            waitUntil { !channel.isConnected && worker.snapshotDisconnectedClients().isNotEmpty() }
            expect(channel.isConnected).toBe(false)
            msgSub.dispose()
            reqSub.dispose()
        } finally {
            channelClient.disconnect()
            worker.performStop()
            host.shutdown()
            NSFileManager.defaultManager.removeItemAtPath(tempDir, error = null)
        }

    }


    it("launchAgentPlistXmlIncludesMachServicesMatchingServiceWorkerLabel") {

            val xml = DesktopOsHelpers.buildLaunchAgentPlistXml(
                appId = "com.example.My App&Co",
                targetExecutablePath = "/Applications/MyApp.app/Contents/MacOS/serviceworker",
                args = listOf("--background", "--tag=<test>")
            )
            val expectedLabel = "com.example.My_App_Co.serviceworker"
            expect(xml.contains("<key>Label</key>\n    <string>$expectedLabel</string>")).toBe(true)
            expect(xml.contains(
                    """
                        <key>MachServices</key>
                        <dict>
                            <key>$expectedLabel</key>
                            <true/>
                        </dict>
                    """.trimIndent().prependIndent("    ")
                )).toBe(true)
            expect(xml.contains("<string>/Applications/MyApp.app/Contents/MacOS/serviceworker</string>")).toBe(true)
            expect(xml.contains("<string>--tag=&lt;test&gt;</string>")).toBe(true)
            expect(xml.contains("<key>RunAtLoad</key>\n    <true/>")).toBe(true)

    }


    it("macosDefaultRuntimeDirWithoutLaunchdFallsBackCleanlyFromXpcToUnixSocket") {

        val testAppId = "com.test.macos.defaultdir.${getpid()}.${kotlin.random.Random.nextInt(100_000, 999_999)}"
        val runtimeDir = DesktopOsHelpers.runtimeDataDirectory(testAppId)
        val endpointFile = "$runtimeDir/serviceworker-endpoint.json"
        val worker = MacosIpcWorker()
        val options = ServiceWorkerOptions(
            appId = testAppId,
            appName = "MacosDefaultDirTest",
            hasWorker = true
        )
        val host = DesktopServiceWorkerHost(
            options = options,
            worker = worker,
            endpointFilePath = endpointFile,
            mainBinaryBaseName = "MacosApp",
            swingMainClassFqn = "",
            stopEventLoop = {},
            lockRelease = {}
        )
        expect(host.start()).toBe(true)
        worker.attachAndStart(host, options)
        val client = DesktopServiceWorkerChannelClient()
        try {
            expect(host.boundTransport).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
            val descriptor = DesktopEndpointDescriptor.parse(DesktopOsHelpers.readTextFileOrNull(endpointFile))
            expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")
            expect(descriptor.transport).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
            expect(descriptor.address).toEqual(host.boundAddress)

            ServiceWorkerExtension.install(options)
            val runtime = object : ServiceWorkerPlatformRuntime {
                override val isSupported: Boolean = true
                override val supportsMultipleWindows: Boolean = true
                override val supportsFragmentLaunch: Boolean = true
                override val supportsDialogFragments: Boolean = true
                override val supportsSystemTray: Boolean = true
                override val supportsOngoingNotification: Boolean = false
                override val supportsAutostart: Boolean = true
                override fun configure(options: ServiceWorkerOptions) {}
                override fun isClientConnected(): Boolean = client.isConnected
                override suspend fun connectClient(
                    options: ServiceWorkerOptions,
                    onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
                    onConnectionChanged: (Boolean) -> Unit
                ): Boolean = client.connectToEndpoint(descriptor, onIncomingEnvelope, onConnectionChanged)

                override suspend fun disconnectClient() = client.disconnect()
                override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean =
                    client.sendEnvelope(envelope)

                override fun activeWorker(): ServiceWorker = worker
                override fun currentBackendTarget(): BackendTarget = BackendTarget.MacOS
            }
            ServiceWorkerExtension.installRuntime(runtime)
            val channel = ServiceWorkerExtension.channel
            expect(channel.connect()).toBe(true)

            val reply = channel.request<MacosPong>(MacosPing(42), timeoutMs = 5_000L)
            expect(reply).toEqual(MacosPong(42, "worker:xpc"))
            channel.disconnect()
        } finally {
            client.disconnect()
            worker.performStop()
            host.shutdown()
            NSFileManager.defaultManager.removeItemAtPath(runtimeDir, error = null)
        }

    }


    it("macosControlClientQueriesShouldOpenMainWindowOverUnixSocket") {

        val tempDir = createTempDir("genericui-macos-query-open")
        try {
            val endpointFile = "$tempDir/serviceworker-endpoint.json"
            var allowOpen = false
            val worker = object : ServiceWorker() {
                override fun onMainAppLaunchedWhileRunning(): Boolean = allowOpen
            }
            val options = ServiceWorkerOptions(
                appId = "com.test.macos.queryopen.${getpid()}",
                appName = "MacosQueryOpen",
                hasWorker = true
            )
            val host = DesktopServiceWorkerHost(
                options = options,
                worker = worker,
                endpointFilePath = endpointFile,
                mainBinaryBaseName = "MacosApp",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            )
            expect(host.start()).toBe(true)
            worker.attachAndStart(host, options)
            try {
                val descriptor = DesktopEndpointDescriptor.parse(DesktopOsHelpers.readTextFileOrNull(endpointFile))
                expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")

                fun queryOnce(): Boolean? {
                    val conn = IpcClient.connect(descriptor.toChannelAddress(), timeoutMs = 1_500)
                        ?: return null
                    return try {
                        val cid = "${DESKTOP_CONTROL_CLIENT_PREFIX}test-${getpid()}"
                        expect(conn.sendPacket(
                                DesktopIpcPacketMapper.toIpcPacket(
                                    ServiceWorkerEnvelope(
                                        kind = ServiceWorkerEnvelope.KIND_AUTH,
                                        clientId = cid,
                                        payload = BinaryValue.ofString(descriptor.token)
                                    )
                                )
                            )).toBe(true)
                        val authReply = conn.receivePacket(1_500)?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
                        expect(authReply?.kind).toEqual(ServiceWorkerEnvelope.KIND_AUTH_OK)
                        expect(conn.sendPacket(
                                DesktopIpcPacketMapper.toIpcPacket(
                                    ServiceWorkerEnvelope(
                                        kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                                        clientId = cid,
                                        typeId = ServiceWorkerEnvelope.CONTROL_QUERY_SHOULD_OPEN_MAIN_WINDOW,
                                        payload = BinaryValue.Null
                                    )
                                )
                            )).toBe(true)
                        val reply = conn.receivePacket(1_500)?.let { DesktopIpcPacketMapper.fromIpcPacket(it) }
                        conn.sendPacket(
                            DesktopIpcPacketMapper.toIpcPacket(
                                ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_BYE, clientId = cid)
                            )
                        )
                        expect(reply?.kind).toEqual(ServiceWorkerEnvelope.KIND_MESSAGE)
                        expect(reply?.typeId).toEqual(ServiceWorkerEnvelope.CONTROL_QUERY_SHOULD_OPEN_MAIN_WINDOW)
                        reply?.payload?.asBoolean()
                    } finally {
                        conn.close()
                    }
                }

                expect(queryOnce()).toEqual(false)
                allowOpen = true
                expect(queryOnce()).toEqual(true)
            } finally {
                worker.performStop()
                host.shutdown()
            }
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tempDir, error = null)
        }

    }

    it("macosBlockingIpcDeliversMessagesAndShutsDownInUnder300MsWithInfiniteReceiveTimeout") {
        val tempDir = createTempDir("genericui-macos-blocking-shutdown")
        try {
            val endpointFile = "$tempDir/serviceworker-endpoint.json"
            val worker = MacosIpcWorker()
            val options = ServiceWorkerOptions(
                appId = "com.test.macos.blocking.${getpid()}",
                appName = "MacosBlockingShutdownTest",
                hasWorker = true
            )
            val host = DesktopServiceWorkerHost(
                options = options,
                worker = worker,
                endpointFilePath = endpointFile,
                mainBinaryBaseName = "MacosApp",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            )
            expect(host.start()).toBe(true)
            worker.attachAndStart(host, options)
            val client = DesktopServiceWorkerChannelClient()
            val disconnectSignal = kotlinx.coroutines.CompletableDeferred<Unit>()
            var unauthedConn: com.nexustools.knode.ipc.IpcConnection? = null
            try {
                val rawEndpoint = DesktopOsHelpers.readTextFileOrNull(endpointFile)
                expect(rawEndpoint).toBeNotNull(); if (rawEndpoint == null) throw AssertionError("Expected rawEndpoint to be non-null")
                val descriptor = DesktopEndpointDescriptor.parse(rawEndpoint)
                expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")

                expect(
                    client.connectToEndpoint(
                        descriptor = descriptor,
                        onIncomingEnvelope = {},
                        onConnectionStateChanged = { isConn ->
                            if (!isConn && !disconnectSignal.isCompleted) {
                                disconnectSignal.complete(Unit)
                            }
                        }
                    )
                ).toBe(true)
                waitUntil { worker.snapshotConnectedClients().isNotEmpty() }

                val msgEnv = ServiceWorkerEnvelope(
                    kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                    typeId = "macos.MacosCommand",
                    payload = BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString("idle-ping")))
                )
                expect(client.sendEnvelope(msgEnv)).toBe(true)
                waitUntil { worker.snapshotReceivedClient().any { it.name == "idle-ping" } }

                unauthedConn = IpcClient.connect(descriptor.toChannelAddress(), timeoutMs = 1_500)
                expect(unauthedConn).toBeNotNull()

                delay(50L)

                val shutdownMark = kotlin.time.TimeSource.Monotonic.markNow()
                host.shutdown()
                val shutdownElapsedMs = shutdownMark.elapsedNow().inWholeMilliseconds
                expect(shutdownElapsedMs < 300L).toBe(true)

                withTimeout(300L) { disconnectSignal.await() }
                expect(client.isConnected).toBe(false)
            } finally {
                unauthedConn?.close()
                client.disconnect()
                worker.performStop()
                host.shutdown()
            }
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(tempDir, error = null)
        }
    }
}

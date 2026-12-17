package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.knode.ipc.IpcChannelAddress
import com.nexustools.knode.ipc.IpcClient
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.threading.GenericUiThreading
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import kotlin.time.TimeSource
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private data class JobMsg(val name: String)
private data class ComputeReq(val x: Int, val y: Int)
private data class ComputeResp(val result: Int)
private data class StatusPush(val status: String)
private class SampleWorker : ServiceWorker() {
    val started = CompletableDeferred<Unit>()
    val connectedClient = CompletableDeferred<String>()
    val disconnectedClient = CompletableDeferred<String>()
    val receivedJobs = mutableListOf<JobMsg>()
    val jobArrived = CompletableDeferred<JobMsg>()

    override fun onStart() {
        onMessage<JobMsg> { _, msg ->
            receivedJobs.add(msg)
            if (!jobArrived.isCompleted) {
                jobArrived.complete(msg)
            }
        }
        onRequest<ComputeReq> { _, req, reply ->
            reply.send(ComputeResp(req.x * req.y))
        }
        if (!started.isCompleted) {
            started.complete(Unit)
        }
    }

    override fun onClientConnected(client: ServiceWorkerClient) {
        if (!connectedClient.isCompleted) {
            connectedClient.complete(client.clientId)
        }
    }

    override fun onClientDisconnected(client: ServiceWorkerClient) {
        if (!disconnectedClient.isCompleted) {
            disconnectedClient.complete(client.clientId)
        }
    }
}
private fun registerTestCodecs() {
    ServiceWorkerCodecRegistry.register(
        object : ServiceWorkerMessageCodec<JobMsg> {
            override val typeId: String = "jvmtest.JobMsg"
            override val messageClass = JobMsg::class
            override fun encode(value: JobMsg): BinaryValue =
                BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString(value.name)))

            override fun decode(element: BinaryValue): JobMsg =
                JobMsg(element.mapEntries["name"]?.asString().orEmpty())
        }
    )
    ServiceWorkerCodecRegistry.register(
        object : ServiceWorkerMessageCodec<ComputeReq> {
            override val typeId: String = "jvmtest.ComputeReq"
            override val messageClass = ComputeReq::class
            override fun encode(value: ComputeReq): BinaryValue =
                BinaryValue.ofObject(
                    mapOf(
                        "x" to BinaryValue.ofInt(value.x),
                        "y" to BinaryValue.ofInt(value.y)
                    )
                )

            override fun decode(element: BinaryValue): ComputeReq =
                ComputeReq(
                    element.mapEntries["x"]?.asInt() ?: 0,
                    element.mapEntries["y"]?.asInt() ?: 0
                )
        }
    )
    ServiceWorkerCodecRegistry.register(
        object : ServiceWorkerMessageCodec<ComputeResp> {
            override val typeId: String = "jvmtest.ComputeResp"
            override val messageClass = ComputeResp::class
            override fun encode(value: ComputeResp): BinaryValue =
                BinaryValue.ofObject(mapOf("result" to BinaryValue.ofInt(value.result)))

            override fun decode(element: BinaryValue): ComputeResp =
                ComputeResp(element.mapEntries["result"]?.asInt() ?: 0)
        }
    )
    ServiceWorkerCodecRegistry.register(
        object : ServiceWorkerMessageCodec<StatusPush> {
            override val typeId: String = "jvmtest.StatusPush"
            override val messageClass = StatusPush::class
            override fun encode(value: StatusPush): BinaryValue =
                BinaryValue.ofObject(mapOf("status" to BinaryValue.ofString(value.status)))

            override fun decode(element: BinaryValue): StatusPush =
                StatusPush(element.mapEntries["status"]?.asString().orEmpty())
        }
    )
}

@JestSuite
val serviceWorkerRuntimeAndIpcSuite: JestSuiteNode = jestSuite("ServiceWorkerRuntimeAndIpcTest") {
    beforeEach {

        registerTestCodecs()

    }

    afterEach {

        ServiceWorkerCodecRegistry.unregister("jvmtest.JobMsg")
        ServiceWorkerCodecRegistry.unregister("jvmtest.ComputeReq")
        ServiceWorkerCodecRegistry.unregister("jvmtest.ComputeResp")
        ServiceWorkerCodecRegistry.unregister("jvmtest.StatusPush")
        DesktopOsHelpers.releaseSingleInstanceLock()

    }


    it("unixSocketHostAndAuthenticatedClientSupportTypedMessagesRequestsAndBroadcasts") {

        val tempDir = Files.createTempDirectory("genericui-sw-ipc").toFile()
        try {
            val endpointFile = File(tempDir, "serviceworker-endpoint.json")
            val worker = SampleWorker()
            val options = ServiceWorkerOptions(
                appId = "com.nexustools.test.sw",
                appName = "TestWorkerApp",
                hasWorker = true
            )
            var loopStopped = false
            val host = DesktopServiceWorkerHost(
                options = options,
                worker = worker,
                endpointFilePath = endpointFile.absolutePath,
                mainBinaryBaseName = "app",
                swingMainClassFqn = "",
                stopEventLoop = { loopStopped = true },
                lockRelease = {}
            )
            expect(host.start()).toBe(true)
            val expectedTransport = IpcChannelAddress.resolveDesktopEndpoint(options.appId, tempDir.absolutePath).transportKind
            expect(host.boundTransport).toEqual(expectedTransport)
            expect(host.boundAddress.isNotBlank()).toBe(true)
            val socketAddress = host.boundAddress
            if (expectedTransport == IpcChannelAddress.TRANSPORT_UNIX_SOCKET) {
                expect(File(socketAddress).exists()).toBe(true)
            } else {
                expect(expectedTransport).toEqual(IpcChannelAddress.TRANSPORT_WINDOWS_NAMED_PIPE)
                expect(socketAddress.startsWith("\\\\.\\pipe\\${IpcChannelAddress.DEFAULT_NAMESPACE_PREFIX}.")).toBe(true)
            }
            worker.attachAndStart(host, options)
            try {
                withTimeout(5_000) { worker.started.await() }
                expect(endpointFile.isFile).toBe(true)
                val parsedEndpoint = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))
                expect(parsedEndpoint).toBeNotNull(); if (parsedEndpoint == null) throw AssertionError("Expected parsedEndpoint to be non-null")
                expect(parsedEndpoint.transport).toEqual(host.boundTransport)
                expect(parsedEndpoint.address).toEqual(host.boundAddress)
                expect(parsedEndpoint.token).toEqual(host.token)

                val badClient = DesktopServiceWorkerChannelClient()
                expect(badClient.connectToEndpoint(
                        descriptor = parsedEndpoint.copy(token = "0000badtoken"),
                        onIncomingEnvelope = {},
                        onConnectionStateChanged = {}
                    )).toBe(false)
                badClient.disconnect()

                val validIpcClient = DesktopServiceWorkerChannelClient()
                val channelRuntime = object : ServiceWorkerPlatformRuntime {
                    override val isSupported: Boolean = true
                    override val supportsMultipleWindows: Boolean = true
                    override val supportsFragmentLaunch: Boolean = true
                    override val supportsDialogFragments: Boolean = true
                    override val supportsSystemTray: Boolean = true
                    override val supportsOngoingNotification: Boolean = false
                    override val supportsAutostart: Boolean = true
                    override fun configure(options: ServiceWorkerOptions) = Unit
                    override fun isClientConnected(): Boolean = validIpcClient.isConnected
                    override suspend fun connectClient(
                        options: ServiceWorkerOptions,
                        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
                        onConnectionChanged: (Boolean) -> Unit
                    ): Boolean = validIpcClient.connectToEndpoint(
                        descriptor = parsedEndpoint,
                        onIncomingEnvelope = onIncomingEnvelope,
                        onConnectionStateChanged = onConnectionChanged
                    )

                    override suspend fun disconnectClient() = validIpcClient.disconnect()
                    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean =
                        validIpcClient.sendEnvelope(envelope)

                    override fun prepareDesktopMainLaunch(
                        args: Array<String>,
                        options: ServiceWorkerOptions,
                        workerBinaryBaseName: String
                    ): Boolean = true

                    override fun runDesktopWorkerMain(
                        args: Array<String>,
                        options: ServiceWorkerOptions,
                        workerFactory: () -> ServiceWorker,
                        backendInit: () -> Unit,
                        eventLoopRunner: () -> Unit,
                        eventLoopStopper: () -> Unit,
                        mainBinaryBaseName: String
                    ): Int = 0

                    override fun ensureBackgroundStarted(
                        options: ServiceWorkerOptions,
                        workerFactory: (() -> ServiceWorker)?
                    ): Boolean = true

                    override fun activeWorker(): ServiceWorker? = worker
                    override fun currentBackendTarget(): BackendTarget = BackendTarget.Swing
                    override fun isAutostartEnabled(options: ServiceWorkerOptions): Boolean = false
                    override fun setAutostartEnabled(options: ServiceWorkerOptions, enabled: Boolean): Boolean = false
                    override fun openMainWindowFromHost(options: ServiceWorkerOptions, route: String?) = Unit
                    override fun closeMainWindowFromHost(options: ServiceWorkerOptions) = Unit
                }

                val channel = ServiceWorkerChannel(
                    runtimeResolver = { channelRuntime },
                    optionsResolver = { options }
                )
                val pushedDeferred = CompletableDeferred<StatusPush>()
                channel.onMessage<StatusPush> { push ->
                    if (!pushedDeferred.isCompleted) {
                        pushedDeferred.complete(push)
                    }
                }

                expect(channel.connect()).toBe(true)
                val connectedCid = withTimeout(5_000) { worker.connectedClient.await() }
                expect(connectedCid.isNotBlank()).toBe(true)

                channel.send(JobMsg("encode-video"))
                val receivedJob = withTimeout(5_000) { worker.jobArrived.await() }
                expect(receivedJob.name).toEqual("encode-video")

                val resp = channel.request<ComputeResp>(ComputeReq(6, 7), timeoutMs = 5_000)
                expect(resp.result).toEqual(42)

                val deliveredCount = worker.broadcast(StatusPush("ready"))
                expect(deliveredCount).toEqual(1)
                val push = withTimeout(5_000) { pushedDeferred.await() }
                expect(push.status).toEqual("ready")

                channel.disconnect()
                withTimeout(5_000) { worker.disconnectedClient.await() }
                expect(loopStopped).toBe(false)
            } finally {
                worker.performStop()
                host.shutdown()
            }
            if (expectedTransport == IpcChannelAddress.TRANSPORT_UNIX_SOCKET) {
                expect(File(socketAddress).exists()).toBe(false)
            }
            expect(endpointFile.exists()).toBe(false)
        } finally {
            tempDir.deleteRecursively()
        }

    }


    it("longRuntimeDirectoryShortensUnixSocketPathBelowLimitAndConnectsEndToEnd") {

        val baseTempDir = Files.createTempDirectory("genericui-sw-long").toFile()
        try {
            val longRuntimeDir = File(
                baseTempDir,
                "segment-alpha-0123456789/segment-beta-0123456789/segment-gamma-0123456789/segment-delta-0123456789/runtime"
            )
            expect(longRuntimeDir.mkdirs()).toBe(true)
            expect(longRuntimeDir.absolutePath.toByteArray(Charsets.UTF_8).size > 120).toBe(true)
            val appId = "com.nexustools.test.longpath.${System.nanoTime()}"
            val resolvedUnixAddress = IpcChannelAddress.resolveDesktopEndpoint(
                channelName = appId,
                runtimeDir = longRuntimeDir.absolutePath,
                osHint = "linux"
            )
            expect(resolvedUnixAddress.transportKind).toEqual(IpcChannelAddress.TRANSPORT_UNIX_SOCKET)
            expect(resolvedUnixAddress.endpointAddress.toByteArray(Charsets.UTF_8).size <= 96).toBe(true)
            expect(resolvedUnixAddress.endpointAddress.startsWith(longRuntimeDir.absolutePath)).toBe(false)

            val endpointFile = File(longRuntimeDir, "serviceworker-endpoint.json")
            val worker = SampleWorker()
            val options = ServiceWorkerOptions(
                appId = appId,
                appName = "LongPathWorkerApp",
                hasWorker = true
            )
            val host = DesktopServiceWorkerHost(
                options = options,
                worker = worker,
                endpointFilePath = endpointFile.absolutePath,
                mainBinaryBaseName = "app",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            )
            expect(host.start()).toBe(true)
            val expectedTransport = IpcChannelAddress.resolveDesktopEndpoint(appId, longRuntimeDir.absolutePath).transportKind
            expect(host.boundTransport).toEqual(expectedTransport)
            val socketAddress = host.boundAddress
            if (expectedTransport == IpcChannelAddress.TRANSPORT_UNIX_SOCKET) {
                expect(socketAddress.toByteArray(Charsets.UTF_8).size <= 96).toBe(true)
                expect(File(socketAddress).exists()).toBe(true)
            } else {
                expect(expectedTransport).toEqual(IpcChannelAddress.TRANSPORT_WINDOWS_NAMED_PIPE)
                expect(socketAddress.startsWith("\\\\.\\pipe\\${IpcChannelAddress.DEFAULT_NAMESPACE_PREFIX}.")).toBe(true)
            }
            worker.attachAndStart(host, options)
            try {
                withTimeout(5_000) { worker.started.await() }
                val parsedEndpoint = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))
                expect(parsedEndpoint).toBeNotNull(); if (parsedEndpoint == null) throw AssertionError("Expected parsedEndpoint to be non-null")
                expect(parsedEndpoint.address).toEqual(socketAddress)

                val ipcClient = DesktopServiceWorkerChannelClient()
                val channelRuntime = object : ServiceWorkerPlatformRuntime {
                    override val isSupported: Boolean = true
                    override val supportsMultipleWindows: Boolean = true
                    override val supportsFragmentLaunch: Boolean = true
                    override val supportsDialogFragments: Boolean = true
                    override val supportsSystemTray: Boolean = true
                    override val supportsOngoingNotification: Boolean = false
                    override val supportsAutostart: Boolean = true
                    override fun configure(options: ServiceWorkerOptions) = Unit
                    override fun isClientConnected(): Boolean = ipcClient.isConnected
                    override suspend fun connectClient(
                        options: ServiceWorkerOptions,
                        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
                        onConnectionChanged: (Boolean) -> Unit
                    ): Boolean = ipcClient.connectToEndpoint(parsedEndpoint, onIncomingEnvelope, onConnectionChanged)

                    override suspend fun disconnectClient() = ipcClient.disconnect()
                    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean =
                        ipcClient.sendEnvelope(envelope)
                }
                val channel = ServiceWorkerChannel(
                    runtimeResolver = { channelRuntime },
                    optionsResolver = { options }
                )
                expect(channel.connect()).toBe(true)
                withTimeout(5_000) { worker.connectedClient.await() }

                val resp = channel.request<ComputeResp>(ComputeReq(8, 9), timeoutMs = 5_000)
                expect(resp.result).toEqual(72)

                channel.disconnect()
                withTimeout(5_000) { worker.disconnectedClient.await() }
            } finally {
                worker.performStop()
                host.shutdown()
            }
            if (expectedTransport == IpcChannelAddress.TRANSPORT_UNIX_SOCKET) {
                expect(File(socketAddress).exists()).toBe(false)
            }
            expect(endpointFile.exists()).toBe(false)
        } finally {
            baseTempDir.deleteRecursively()
        }

    }


    it("singleInstanceLockRejectsSecondAcquisitionUntilReleased") {

        val tempDir = Files.createTempDirectory("genericui-sw-lock").toFile()
        try {
            val lockFile = File(tempDir, "serviceworker.lock").absolutePath
            val key = "GenericUI-Lock-Test-${System.nanoTime()}"
            expect(DesktopOsHelpers.acquireSingleInstanceLock(key, lockFile)).toBe(true)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(key, lockFile)).toBe(false)
            DesktopOsHelpers.releaseSingleInstanceLock()
            expect(DesktopOsHelpers.acquireSingleInstanceLock(key, lockFile)).toBe(true)
            DesktopOsHelpers.releaseSingleInstanceLock()
        } finally {
            tempDir.deleteRecursively()
        }

    }


    it("windowsShortcutWriterProducesValidMsShllinkHeaderAndAtomicFilesRoundTrip") {

        val bytes = WindowsShortcutWriter.buildLnkBytes(
            targetPath = "C:\\Program Files\\GenericUI\\genericui-sw.exe",
            arguments = "--autostart",
            workingDirectory = "C:\\Program Files\\GenericUI",
            description = "GenericUI Background Worker"
        )
        expect(bytes.size > 76).toBe(true)
        expect(bytes[0]).toEqual(0x4C.toByte())
        expect(bytes[1]).toEqual(0x00.toByte())
        expect(bytes[2]).toEqual(0x00.toByte())
        expect(bytes[3]).toEqual(0x00.toByte())
        expect(bytes[4]).toEqual(0x01.toByte())
        expect(bytes[5]).toEqual(0x14.toByte())
        expect(bytes[6]).toEqual(0x02.toByte())
        expect(bytes[19]).toEqual(0x46.toByte())

        val tempDir = Files.createTempDirectory("genericui-sw-atomic").toFile()
        try {
            val file = File(tempDir, "nested/atomic.json").absolutePath
            expect(DesktopOsHelpers.atomicWriteTextFile(file, "{\"ok\":true}", ownerOnlyPermissions = true)).toBe(true)
            expect(DesktopOsHelpers.readTextFileOrNull(file)).toEqual("{\"ok\":true}")
            expect(DesktopOsHelpers.deleteFileIfExists(file)).toBe(true)
            expect(DesktopOsHelpers.readTextFileOrNull(file)).toBeNull()
        } finally {
            tempDir.deleteRecursively()
        }

    }


    it("notificationActionsExtendPreservesStopAndReplaceOverridesActions") {

        val recordedActions = mutableListOf<List<ServiceWorkerNotificationAction>>()
        val host = object : ServiceWorkerRuntimeHost {
            override val backendName: String = "Android"
            override val supportsMultipleWindows: Boolean = false
            override val supportsFragmentLaunch: Boolean = true
            override val supportsDialogFragments: Boolean = true
            override val supportsSystemTray: Boolean = false
            override val supportsOngoingNotification: Boolean = true
            override val supportsAutostart: Boolean = true

            override fun updateNotification(
                title: String,
                text: String,
                subText: String?,
                icon: ResourceID?,
                actions: List<ServiceWorkerNotificationAction>
            ) {
                recordedActions.add(actions)
            }

            override fun updateTray(
                iconPathOrUrl: String?,
                iconResource: ResourceID?,
                tooltip: String?,
                badgeText: String?,
                menu: ContextMenu?,
                onClick: (() -> Unit)?,
                macosIconPathOrUrl: String?
            ) = Unit

            override fun openMainWindow(route: String?) = Unit
            override fun closeMainWindow() = Unit
            override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) = Unit
            override fun requestCloseFragment(fragmentId: String, instanceId: String?) = Unit
            override fun stopSelf() = Unit
            override fun exitApplication(exitCode: Int) = Unit
            override fun isAutostartEnabled(): Boolean = false
            override fun setAutostartEnabled(enabled: Boolean): Boolean = false
            override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean = false
            override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int = 0
            override fun disconnectClient(clientId: String) = Unit
        }

        val worker = SampleWorker()
        worker.attachAndStart(host, ServiceWorkerOptions())
        try {
            worker.extendNotificationActions(
                ServiceWorkerNotificationAction(id = "pause", label = "Pause")
            )
            val afterExtend = worker.getEffectiveNotificationActions()
            expect(afterExtend.size).toEqual(2)
            expect(afterExtend[0].id).toEqual(ServiceWorkerNotificationAction.DEFAULT_STOP_ACTION_ID)
            expect(afterExtend[1].id).toEqual("pause")

            worker.replaceNotificationActions(
                ServiceWorkerNotificationAction(id = "custom_only", label = "Custom")
            )
            val afterReplace = worker.getEffectiveNotificationActions()
            expect(afterReplace.size).toEqual(1)
            expect(afterReplace[0].id).toEqual("custom_only")
            expect(recordedActions.size >= 2).toBe(true)
        } finally {
            worker.performStop()
        }

    }


    it("multiKeySingleInstanceLockTracksIndependentKeysWithoutClobbering") {

        val tempDir = Files.createTempDirectory("genericui-sw-multilock").toFile()
        try {
            val workerLockFile = File(tempDir, "serviceworker.lock").absolutePath
            val mainAppLockFile = File(tempDir, "mainapp.lock").absolutePath
            val workerKey = "GenericUI-Worker-Test-${System.nanoTime()}"
            val mainKey = "GenericUI-Main-Test-${System.nanoTime()}"

            expect(DesktopOsHelpers.acquireSingleInstanceLock(workerKey, workerLockFile)).toBe(true)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(mainKey, mainAppLockFile)).toBe(true)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(workerKey, workerLockFile)).toBe(false)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(mainKey, mainAppLockFile)).toBe(false)

            DesktopOsHelpers.releaseSingleInstanceLock(mainKey)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(workerKey, workerLockFile)).toBe(false)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(mainKey, mainAppLockFile)).toBe(true)

            DesktopOsHelpers.releaseSingleInstanceLock(workerKey)
            DesktopOsHelpers.releaseSingleInstanceLock(mainKey)
            expect(DesktopOsHelpers.acquireSingleInstanceLock(workerKey, workerLockFile)).toBe(true)
            DesktopOsHelpers.releaseSingleInstanceLock()
        } finally {
            tempDir.deleteRecursively()
        }

    }


    it("prepareDesktopMainLaunchDeduplicatesDuplicateMainWindowAndForwardsActivateRequest") {

        val testAppId = "com.nexustools.test.dedup.${System.nanoTime()}"
        val runtimeDataDir = File(DesktopOsHelpers.runtimeDataDirectory(testAppId))
        val endpointFile = File(runtimeDataDir, "serviceworker-endpoint.json")
        val worker = SampleWorker()
        val options = ServiceWorkerOptions(
            appId = testAppId,
            appName = "DedupTestApp",
            openWindowOnLaunch = false,
            hasWorker = false
        )
        val host = DesktopServiceWorkerHost(
            options = options,
            worker = worker,
            endpointFilePath = endpointFile.absolutePath,
            mainBinaryBaseName = "app",
            swingMainClassFqn = "",
            stopEventLoop = {},
            lockRelease = {}
        )
        val runtime = DesktopServiceWorkerRuntime(BackendTarget.Swing)
        val activeUiClient = DesktopServiceWorkerChannelClient()
        try {
            expect(host.start()).toBe(true)
            worker.attachAndStart(host, options)
            withTimeout(5_000) { worker.started.await() }

            val descriptor = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))
            expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")

            val receivedOpenRoute = CompletableDeferred<String>()
            expect(activeUiClient.connectToEndpoint(
                    descriptor = descriptor,
                    onIncomingEnvelope = { env ->
                        if (env.kind == ServiceWorkerEnvelope.KIND_MESSAGE &&
                            env.typeId == "__genericui.sw.control.openMainWindow" &&
                            !receivedOpenRoute.isCompleted
                        ) {
                            receivedOpenRoute.complete(env.payload.asString("") ?: "")
                        }
                    },
                    onConnectionStateChanged = {}
                )).toBe(true)
            withTimeout(5_000) { worker.connectedClient.await() }

            expect(runtime.prepareDesktopMainLaunch(emptyArray(), options, options.resolvedWorkerBinaryBaseName())).toBe(false)
            expect(runtime.prepareDesktopMainLaunch(arrayOf("--open-window"), options, options.resolvedWorkerBinaryBaseName())).toBe(true)
            expect(runtime.prepareDesktopMainLaunch(
                    arrayOf("--open-window", "--route=settings"),
                    options,
                    options.resolvedWorkerBinaryBaseName()
                )).toBe(false)

            expect(withTimeout(5_000) { receivedOpenRoute.await() }).toEqual("settings")
        } finally {
            activeUiClient.disconnect()
            runtime.resetRuntimeState()
            worker.performStop()
            host.shutdown()
            runtimeDataDir.deleteRecursively()
        }

    }


    it("openMainWindowDeduplicatesPendingSpawnsAndDeliversQueuedRouteOnConnect") {

        val tempDir = Files.createTempDirectory("genericui-sw-spawn-dedup").toFile()
        try {
            val endpointFile = File(tempDir, "serviceworker-endpoint.json")
            val worker = SampleWorker()
            val options = ServiceWorkerOptions(
                appId = "com.nexustools.test.spawndedup",
                appName = "SpawnDedupApp",
                hasWorker = true
            )
            val spawnedCalls = mutableListOf<Pair<String, List<String>>>()
            val host = DesktopServiceWorkerHost(
                options = options,
                worker = worker,
                endpointFilePath = endpointFile.absolutePath,
                mainBinaryBaseName = "app",
                swingMainClassFqn = "com.example.MainKt",
                stopEventLoop = {},
                lockRelease = {},
                spawnLauncher = { exe, args, _ ->
                    spawnedCalls.add(exe to args)
                    true
                },
                siblingCommandResolver = { base, _ -> "/fake/bin/$base" to emptyList() }
            )
            expect(host.start()).toBe(true)
            worker.attachAndStart(host, options)
            val client = DesktopServiceWorkerChannelClient()
            try {
                withTimeout(5_000) { worker.started.await() }

                host.openMainWindow(null)
                expect(spawnedCalls.size).toEqual(1)
                expect(spawnedCalls[0].second).toEqual(listOf("--open-window"))

                host.openMainWindow("settings")
                expect(spawnedCalls.size).toEqual(1)

                val descriptor = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))
                expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")
                val queuedOpenRoute = CompletableDeferred<String>()
                val liveOpenRoute = CompletableDeferred<String>()
                expect(client.connectToEndpoint(
                        descriptor = descriptor,
                        onIncomingEnvelope = { env ->
                            if (env.kind == ServiceWorkerEnvelope.KIND_MESSAGE &&
                                env.typeId == "__genericui.sw.control.openMainWindow"
                            ) {
                                if (!queuedOpenRoute.isCompleted) {
                                    queuedOpenRoute.complete(env.payload.asString("") ?: "")
                                } else if (!liveOpenRoute.isCompleted) {
                                    liveOpenRoute.complete(env.payload.asString("") ?: "")
                                }
                            }
                        },
                        onConnectionStateChanged = {}
                    )).toBe(true)

                expect(withTimeout(5_000) { queuedOpenRoute.await() }).toEqual("settings")

                host.openMainWindow("about")
                expect(spawnedCalls.size).toEqual(1)
                expect(withTimeout(5_000) { liveOpenRoute.await() }).toEqual("about")
            } finally {
                client.disconnect()
                worker.performStop()
                host.shutdown()
            }
        } finally {
            tempDir.deleteRecursively()
        }

    }


    it("trayMenuWithoutClickListenerKeepsOnClickNullAndWiresMacosTrayIcon") {

        val tempDir = Files.createTempDirectory("genericui-sw-tray").toFile()
        try {
            val endpointFile = File(tempDir, "serviceworker-endpoint.json")
            val recordedMacosIcons = mutableListOf<String?>()
            val spyHost = object : ServiceWorkerRuntimeHost {
                override val backendName: String = "MacOS"
                override val supportsMultipleWindows: Boolean = true
                override val supportsFragmentLaunch: Boolean = true
                override val supportsDialogFragments: Boolean = true
                override val supportsSystemTray: Boolean = true
                override val supportsOngoingNotification: Boolean = false
                override val supportsAutostart: Boolean = true

                override fun updateNotification(
                    title: String,
                    text: String,
                    subText: String?,
                    icon: ResourceID?,
                    actions: List<ServiceWorkerNotificationAction>
                ) = Unit

                override fun updateTray(
                    iconPathOrUrl: String?,
                    iconResource: ResourceID?,
                    tooltip: String?,
                    badgeText: String?,
                    menu: ContextMenu?,
                    onClick: (() -> Unit)?,
                    macosIconPathOrUrl: String?
                ) {
                    recordedMacosIcons.add(macosIconPathOrUrl)
                }

                override fun openMainWindow(route: String?) = Unit
                override fun closeMainWindow() = Unit
                override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) = Unit
                override fun requestCloseFragment(fragmentId: String, instanceId: String?) = Unit
                override fun stopSelf() = Unit
                override fun exitApplication(exitCode: Int) = Unit
                override fun isAutostartEnabled(): Boolean = false
                override fun setAutostartEnabled(enabled: Boolean): Boolean = false
                override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean = false
                override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int = 0
                override fun disconnectClient(clientId: String) = Unit
            }

            val optionsWithMacIcon = ServiceWorkerOptions(
                appId = "com.nexustools.test.tray",
                appName = "TrayApp",
                trayIcon = "icons/tray.svg",
                macosTrayIcon = "icons/macos-tray.svg"
            )
            val spyWorker = SampleWorker()
            spyWorker.attachAndStart(spyHost, optionsWithMacIcon)
            expect(recordedMacosIcons.last()).toEqual("icons/macos-tray.svg")
            spyWorker.setMacosTrayIcon("icons/override-macos.png")
            expect(recordedMacosIcons.last()).toEqual("icons/override-macos.png")
            spyWorker.performStop()

            val menuWorker = object : ServiceWorker() {
                override fun onStart() {
                    setTrayMenu(ContextMenu())
                }
            }
            val host = DesktopServiceWorkerHost(
                options = optionsWithMacIcon,
                worker = menuWorker,
                endpointFilePath = endpointFile.absolutePath,
                mainBinaryBaseName = "app",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            ).apply {
                supportsSystemTrayOverride = true
            }
            host.initializeDefaultTrayIfSupported()
            menuWorker.attachAndStart(host, optionsWithMacIcon)
            try {
                val tray = host.activeTrayIcon
                expect(tray).toBeNotNull(); if (tray == null) throw AssertionError("Expected tray to be non-null")
                expect(tray.macosIconPathOrUrl).toEqual("icons/macos-tray.svg")
                expect(tray.iconPathOrUrl).toEqual("icons/tray.svg")
                expect(tray.contextMenu).toBeNotNull()
                expect(tray.onClick).toBeNull()
                menuWorker.setTrayClickListener {}
                expect(tray.onClick).toBeNotNull()
            } finally {
                menuWorker.performStop()
                host.shutdown()
            }
        } finally {
            tempDir.deleteRecursively()
        }

    }


    it("serviceWorkerChannelDispatchesOpenMainWindowControlToExtensionListener") {

        val tempDir = Files.createTempDirectory("genericui-sw-open-listener").toFile()
        val openedRoutes = mutableListOf<String?>()
        val handle = ServiceWorkerExtension.onOpenMainWindowRequested { route ->
            openedRoutes.add(route)
        }
        try {
            val endpointFile = File(tempDir, "serviceworker-endpoint.json")
            val worker = SampleWorker()
            val options = ServiceWorkerOptions(appId = "com.nexustools.test.openlistener", appName = "OpenListenerApp")
            val host = DesktopServiceWorkerHost(
                options = options,
                worker = worker,
                endpointFilePath = endpointFile.absolutePath,
                mainBinaryBaseName = "app",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            )
            expect(host.start()).toBe(true)
            worker.attachAndStart(host, options)
            val tcpClient = DesktopServiceWorkerChannelClient()
            try {
                val descriptor = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))
                expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")
                val channelRuntime = object : ServiceWorkerPlatformRuntime {
                    override val isSupported: Boolean = true
                    override val supportsMultipleWindows: Boolean = true
                    override val supportsFragmentLaunch: Boolean = true
                    override val supportsDialogFragments: Boolean = true
                    override val supportsSystemTray: Boolean = true
                    override val supportsOngoingNotification: Boolean = false
                    override val supportsAutostart: Boolean = true
                    override fun configure(options: ServiceWorkerOptions) = Unit
                    override fun isClientConnected(): Boolean = tcpClient.isConnected
                    override suspend fun connectClient(
                        options: ServiceWorkerOptions,
                        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
                        onConnectionChanged: (Boolean) -> Unit
                    ): Boolean = tcpClient.connectToEndpoint(descriptor, onIncomingEnvelope, onConnectionChanged)

                    override suspend fun disconnectClient() = tcpClient.disconnect()
                    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean =
                        tcpClient.sendEnvelope(envelope)
                }
                val channel = ServiceWorkerChannel(
                    runtimeResolver = { channelRuntime },
                    optionsResolver = { options }
                )
                expect(channel.connect()).toBe(true)
                withTimeout(5_000) { worker.connectedClient.await() }

                host.openMainWindow("settings")
                val deadline = System.currentTimeMillis() + 5_000L
                while (openedRoutes.isEmpty() && System.currentTimeMillis() < deadline) {
                    GenericUiThreading.flushAllQueues()
                    Thread.sleep(20)
                }
                expect(openedRoutes).toEqual(listOf<String?>("settings"))
                channel.disconnect()
            } finally {
                worker.performStop()
                host.shutdown()
            }
        } finally {
            handle.dispose()
            tempDir.deleteRecursively()
        }

    }


    it("prepareDesktopMainLaunchQueriesRunningWorkerAndRespectsShouldOpenMainWindow") {

        val testAppId = "com.nexustools.test.launchquery.${System.nanoTime()}"
        val runtimeDataDir = File(DesktopOsHelpers.runtimeDataDirectory(testAppId))
        val endpointFile = File(runtimeDataDir, "serviceworker-endpoint.json")
        var allowOpen = false
        val worker = object : ServiceWorker() {
            val started = CompletableDeferred<Unit>()
            override fun onStart() {
                if (!started.isCompleted) {
                    started.complete(Unit)
                }
            }

            override fun onMainAppLaunchedWhileRunning(): Boolean = allowOpen
        }
        val options = ServiceWorkerOptions(
            appId = testAppId,
            appName = "LaunchQueryTestApp",
            openWindowOnLaunch = false,
            hasWorker = true
        )
        val host = DesktopServiceWorkerHost(
            options = options,
            worker = worker,
            endpointFilePath = endpointFile.absolutePath,
            mainBinaryBaseName = "app",
            swingMainClassFqn = "",
            stopEventLoop = {},
            lockRelease = {}
        )
        val runtime = DesktopServiceWorkerRuntime(BackendTarget.Swing)
        val activeUiClient = DesktopServiceWorkerChannelClient()
        try {
            expect(host.start()).toBe(true)
            worker.attachAndStart(host, options)
            withTimeout(5_000) { worker.started.await() }

            // 1. Running worker returns false -> prepareDesktopMainLaunch returns false without acquiring mainapp.lock
            allowOpen = false
            expect(runtime.prepareDesktopMainLaunch(emptyArray(), options, options.resolvedWorkerBinaryBaseName())).toBe(false)

            // 2. Running worker returns true -> first launch acquires mainapp.lock and returns true
            allowOpen = true
            expect(runtime.prepareDesktopMainLaunch(emptyArray(), options, options.resolvedWorkerBinaryBaseName())).toBe(true)

            val descriptor = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))
            expect(descriptor).toBeNotNull(); if (descriptor == null) throw AssertionError("Expected descriptor to be non-null")
            val activated = CompletableDeferred<Unit>()
            expect(activeUiClient.connectToEndpoint(
                    descriptor = descriptor,
                    onIncomingEnvelope = { env ->
                        if (env.kind == ServiceWorkerEnvelope.KIND_MESSAGE &&
                            env.typeId == ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW &&
                            !activated.isCompleted
                        ) {
                            activated.complete(Unit)
                        }
                    },
                    onConnectionStateChanged = {}
                )).toBe(true)

            // 3. Second launch while running worker returns true & mainapp.lock held activates existing window and returns false
            expect(runtime.prepareDesktopMainLaunch(emptyArray(), options, options.resolvedWorkerBinaryBaseName())).toBe(false)
            withTimeout(5_000) { activated.await() }
        } finally {
            activeUiClient.disconnect()
            runtime.resetRuntimeState()
            worker.performStop()
            host.shutdown()
            runtimeDataDir.deleteRecursively()
        }

    }


    it("serviceWorkerOptionsResolvesDefaultAndExplicitWorkerBinaryBaseNames") {

        expect(ServiceWorkerOptions.defaultWorkerBinaryBaseName("")).toEqual("app-sw")
        expect(ServiceWorkerOptions(baseName = "   ").resolvedWorkerBinaryBaseName()).toEqual("app-sw")
        expect(ServiceWorkerOptions(baseName = "episode-caster-receiver").resolvedWorkerBinaryBaseName()).toEqual("episode-caster-receiver-sw")
        expect(ServiceWorkerOptions(
                baseName = "episode-caster-receiver",
                workerBinaryBaseName = " custom-sw "
            ).resolvedWorkerBinaryBaseName()).toEqual("custom-sw")

    }


    it("prepareDesktopMainLaunchDefaultsWorkerBinaryBaseNameFromOptions") {

        var recordedWorkerBinaryBaseName: String? = null
        val recordingRuntime = object : ServiceWorkerPlatformRuntime {
            override val isSupported: Boolean = true
            override val supportsMultipleWindows: Boolean = true
            override val supportsFragmentLaunch: Boolean = true
            override val supportsDialogFragments: Boolean = true
            override val supportsSystemTray: Boolean = true
            override val supportsOngoingNotification: Boolean = false
            override val supportsAutostart: Boolean = true
            override fun configure(options: ServiceWorkerOptions) = Unit
            override fun isClientConnected(): Boolean = false
            override suspend fun connectClient(
                options: ServiceWorkerOptions,
                onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
                onConnectionChanged: (Boolean) -> Unit
            ): Boolean = false

            override suspend fun disconnectClient() = Unit
            override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean = false
            override fun prepareDesktopMainLaunch(
                args: Array<String>,
                options: ServiceWorkerOptions,
                workerBinaryBaseName: String
            ): Boolean {
                recordedWorkerBinaryBaseName = workerBinaryBaseName
                return true
            }
        }
        try {
            withTimeout(5_000) {
                ServiceWorkerExtension.installRuntime(recordingRuntime)
                ServiceWorkerExtension.configure(
                    ServiceWorkerOptions(
                        appId = "com.example.episodecaster",
                        appName = "Episode Caster Receiver",
                        baseName = "episode-caster-receiver"
                    )
                )
                expect(ServiceWorkerExtension.prepareDesktopMainLaunch(arrayOf("--open-window"))).toBe(true)
                expect(recordedWorkerBinaryBaseName).toEqual("episode-caster-receiver-sw")
            }
        } finally {
            ServiceWorkerExtension.resetForTests()
        }

    }

    it("blockingIpcDeliversMessagesAndShutsDownInUnder300MsWithInfiniteReceiveTimeout") {
        val tempDir = Files.createTempDirectory("genericui-sw-blocking-shutdown").toFile()
        try {
            val endpointFile = File(tempDir, "serviceworker-endpoint.json")
            val worker = SampleWorker()
            val options = ServiceWorkerOptions(
                appId = "com.nexustools.test.sw.blocking.${System.nanoTime()}",
                appName = "BlockingShutdownTestApp",
                hasWorker = true
            )
            val host = DesktopServiceWorkerHost(
                options = options,
                worker = worker,
                endpointFilePath = endpointFile.absolutePath,
                mainBinaryBaseName = "app",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            )
            expect(host.start()).toBe(true)
            worker.attachAndStart(host, options)
            val client = DesktopServiceWorkerChannelClient()
            val disconnectSignal = CompletableDeferred<Unit>()
            var unauthedConn: com.nexustools.knode.ipc.IpcConnection? = null
            try {
                withTimeout(5_000) { worker.started.await() }
                val descriptor = DesktopEndpointDescriptor.parse(endpointFile.readText(Charsets.UTF_8))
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
                withTimeout(5_000) { worker.connectedClient.await() }

                val msgEnv = ServiceWorkerEnvelope(
                    kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                    typeId = "jvmtest.JobMsg",
                    payload = BinaryValue.ofObject(mapOf("name" to BinaryValue.ofString("blocking-idle-job")))
                )
                expect(client.sendEnvelope(msgEnv)).toBe(true)
                val received = withTimeout(5_000) { worker.jobArrived.await() }
                expect(received.name).toEqual("blocking-idle-job")

                // Open an idle unauthenticated connection to ensure shutdown wakes allConnections too.
                unauthedConn = IpcClient.connect(descriptor.toChannelAddress(), timeoutMs = 1_500)
                expect(unauthedConn).toBeNotNull()

                // Allow both host and client receive loops to block on receivePacket(timeoutMs = -1).
                delay(50L)

                val shutdownMark = TimeSource.Monotonic.markNow()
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
            tempDir.deleteRecursively()
        }
    }
}

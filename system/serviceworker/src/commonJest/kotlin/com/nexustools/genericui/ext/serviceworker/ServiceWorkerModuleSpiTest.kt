package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.reflect.KClass

private data class SpiPingRequest(val text: String)
private data class SpiPingReply(val moduleId: String, val echoed: String)
private data class SpiClientCommand(val command: String)
private data class SpiBroadcastNotice(val notice: String)

private object SpiPingRequestCodec : ServiceWorkerMessageCodec<SpiPingRequest> {
    override val typeId: String = "spi.test.PingRequest"
    override val messageClass: KClass<SpiPingRequest> = SpiPingRequest::class
    override fun encode(value: SpiPingRequest): BinaryValue =
        BinaryValue.ofObject(mapOf("text" to BinaryValue.ofString(value.text)))
    override fun decode(value: BinaryValue): SpiPingRequest =
        SpiPingRequest(value["text"]?.asString("") ?: "")
}

private object SpiPingReplyCodec : ServiceWorkerMessageCodec<SpiPingReply> {
    override val typeId: String = "spi.test.PingReply"
    override val messageClass: KClass<SpiPingReply> = SpiPingReply::class
    override fun encode(value: SpiPingReply): BinaryValue = BinaryValue.ofObject(
        mapOf(
            "moduleId" to BinaryValue.ofString(value.moduleId),
            "echoed" to BinaryValue.ofString(value.echoed)
        )
    )
    override fun decode(value: BinaryValue): SpiPingReply = SpiPingReply(
        moduleId = value["moduleId"]?.asString("") ?: "",
        echoed = value["echoed"]?.asString("") ?: ""
    )
}

private object SpiClientCommandCodec : ServiceWorkerMessageCodec<SpiClientCommand> {
    override val typeId: String = "spi.test.ClientCommand"
    override val messageClass: KClass<SpiClientCommand> = SpiClientCommand::class
    override fun encode(value: SpiClientCommand): BinaryValue =
        BinaryValue.ofObject(mapOf("command" to BinaryValue.ofString(value.command)))
    override fun decode(value: BinaryValue): SpiClientCommand =
        SpiClientCommand(value["command"]?.asString("") ?: "")
}

private object SpiBroadcastNoticeCodec : ServiceWorkerMessageCodec<SpiBroadcastNotice> {
    override val typeId: String = "spi.test.BroadcastNotice"
    override val messageClass: KClass<SpiBroadcastNotice> = SpiBroadcastNotice::class
    override fun encode(value: SpiBroadcastNotice): BinaryValue =
        BinaryValue.ofObject(mapOf("notice" to BinaryValue.ofString(value.notice)))
    override fun decode(value: BinaryValue): SpiBroadcastNotice =
        SpiBroadcastNotice(value["notice"]?.asString("") ?: "")
}

private class RecordingModule(
    override val moduleId: String,
    private val log: MutableList<String>,
    private val lock: KNodePlatformLock,
    private val handlePingRequest: Boolean = false
) : ServiceWorkerModule {
    var attachedContext: ServiceWorkerModuleContext? = null
    val receivedCommands = mutableListOf<String>()
    val wakeDeferred = CompletableDeferred<Unit>()
    val stopDeferred = CompletableDeferred<Unit>()
    val clientConnectedDeferred = CompletableDeferred<String>()
    val clientDisconnectedDeferred = CompletableDeferred<String>()

    private fun record(entry: String) {
        lock.withLock {
            log.add("$moduleId:$entry")
        }
    }

    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        attachedContext = context
        record("attach")
    }

    override suspend fun onStart(context: ServiceWorkerModuleContext) {
        record("start")
        context.onMessage<SpiClientCommand> { _, message ->
            lock.withLock {
                receivedCommands.add(message.command)
            }
            record("msg:${message.command}")
            context.broadcast(SpiBroadcastNotice("ack:${message.command}"))
        }
        if (handlePingRequest) {
            context.onRequest<SpiPingRequest, SpiPingReply> { _, req ->
                SpiPingReply(moduleId = moduleId, echoed = req.text)
            }
        }
    }

    override suspend fun onClientConnected(context: ServiceWorkerModuleContext, client: ServiceWorkerClient) {
        record("clientConnected:${client.clientId}")
        if (!clientConnectedDeferred.isCompleted) {
            clientConnectedDeferred.complete(client.clientId)
        }
    }

    override suspend fun onClientDisconnected(context: ServiceWorkerModuleContext, client: ServiceWorkerClient) {
        record("clientDisconnected:${client.clientId}")
        if (!clientDisconnectedDeferred.isCompleted) {
            clientDisconnectedDeferred.complete(client.clientId)
        }
    }

    override suspend fun onPeriodicWake(context: ServiceWorkerModuleContext) {
        record("periodicWake")
        if (!wakeDeferred.isCompleted) {
            wakeDeferred.complete(Unit)
        }
    }

    override suspend fun onStop(context: ServiceWorkerModuleContext) {
        record("stop")
        if (!stopDeferred.isCompleted) {
            stopDeferred.complete(Unit)
        }
    }
}

private class FakeSpiPlatformRuntime(
    override val isSupported: Boolean = true,
    private val backend: BackendTarget = BackendTarget.Swing
) : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {

    override val backendName: String = backend.displayName
    override val supportsMultipleWindows: Boolean = isSupported
    override val supportsFragmentLaunch: Boolean = isSupported
    override val supportsDialogFragments: Boolean = isSupported
    override val supportsSystemTray: Boolean = false
    override val supportsOngoingNotification: Boolean = false
    override val supportsAutostart: Boolean = false

    private var worker: ServiceWorker? = null
    private var connected: Boolean = false
    private var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    private var connectionChanged: ((Boolean) -> Unit)? = null

    var ensureStartedCalls: Int = 0
    var factoryInvokedCount: Int = 0

    override fun configure(options: ServiceWorkerOptions) {}
    override fun isClientConnected(): Boolean = connected
    override fun currentBackendTarget(): BackendTarget = backend
    override fun activeWorker(): ServiceWorker? = worker

    override fun ensureBackgroundStarted(
        options: ServiceWorkerOptions,
        workerFactory: (() -> ServiceWorker)?
    ): Boolean {
        ensureStartedCalls++
        if (!isSupported) return false
        if (worker == null && workerFactory != null) {
            factoryInvokedCount++
            worker = workerFactory().also { it.attachAndStart(this, options) }
        }
        return worker != null
    }

    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean {
        if (!isSupported) {
            onConnectionChanged(false)
            return false
        }
        incomingToClient = onIncomingEnvelope
        connectionChanged = onConnectionChanged
        val active = worker ?: ensureBackgroundStarted(options, ServiceWorkerExtension.resolvedWorkerFactory()).let { worker }
        if (active == null) {
            onConnectionChanged(false)
            return false
        }
        connected = true
        active.dispatchClientConnected("spi-client-1")
        onConnectionChanged(true)
        return true
    }

    override suspend fun disconnectClient() {
        if (connected) {
            connected = false
            connectionChanged?.invoke(false)
            worker?.dispatchClientDisconnected("spi-client-1")
        }
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!isSupported || !connected) return false
        worker?.dispatchIncomingEnvelope("spi-client-1", envelope.copy(clientId = "spi-client-1"))
        return true
    }

    override fun updateNotification(
        title: String,
        text: String,
        subText: String?,
        icon: ResourceID?,
        actions: List<ServiceWorkerNotificationAction>
    ) {}

    override fun updateTray(
        iconPathOrUrl: String?,
        iconResource: ResourceID?,
        tooltip: String?,
        badgeText: String?,
        menu: ContextMenu?,
        onClick: (() -> Unit)?,
        macosIconPathOrUrl: String?
    ) {}

    override fun openMainWindow(route: String?) {}
    override fun closeMainWindow() {}
    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) {}
    override fun requestCloseFragment(fragmentId: String, instanceId: String?) {}
    override fun stopSelf() {}
    override fun exitApplication(exitCode: Int) {}
    override fun isAutostartEnabled(): Boolean = false
    override fun setAutostartEnabled(enabled: Boolean): Boolean = false

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected) return false
        incomingToClient?.invoke(envelope)
        return true
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int {
        if (!connected) return 0
        incomingToClient?.invoke(envelope)
        return 1
    }

    override fun disconnectClient(clientId: String) {}

    override fun resetForTests() {
        worker?.performStop()
        worker = null
        connected = false
        incomingToClient = null
        connectionChanged = null
        ensureStartedCalls = 0
        factoryInvokedCount = 0
    }
}

private class CustomConsumerWorker(
    private val events: MutableList<String>,
    private val lock: KNodePlatformLock
) : ServiceWorker() {
    override fun onStart() {
        lock.withLock { events.add("worker:onStart") }
    }

    override fun onStop() {
        lock.withLock { events.add("worker:onStop") }
    }

    override fun onClientConnected(client: ServiceWorkerClient) {
        lock.withLock { events.add("worker:clientConnected:${client.clientId}") }
    }

    override fun onClientDisconnected(client: ServiceWorkerClient) {
        lock.withLock { events.add("worker:clientDisconnected:${client.clientId}") }
    }

    override fun onPeriodicWake() {
        lock.withLock { events.add("worker:onPeriodicWake") }
    }
}

@JestSuite
val serviceWorkerModuleSpiSuite: JestSuiteNode = jestSuite("ServiceWorkerModuleSpiTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        ServiceWorkerCodecRegistry.register(SpiPingRequestCodec)
        ServiceWorkerCodecRegistry.register(SpiPingReplyCodec)
        ServiceWorkerCodecRegistry.register(SpiClientCommandCodec)
        ServiceWorkerCodecRegistry.register(SpiBroadcastNoticeCodec)
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        ServiceWorkerCodecRegistry.unregister(SpiPingRequestCodec.typeId)
        ServiceWorkerCodecRegistry.unregister(SpiPingReplyCodec.typeId)
        ServiceWorkerCodecRegistry.unregister(SpiClientCommandCodec.typeId)
        ServiceWorkerCodecRegistry.unregister(SpiBroadcastNoticeCodec.typeId)
    }

    it("attaches multiple independent modules alongside consumer overrides and dispatches all lifecycle and IPC hooks") {
        val lock = KNodePlatformLock()
        val events = mutableListOf<String>()
        val modA = RecordingModule("mod.alpha", events, lock, handlePingRequest = true)
        val modB = RecordingModule("mod.beta", events, lock, handlePingRequest = false)

        ServiceWorkerModuleRegistry.register(modA)
        ServiceWorkerModuleRegistry.registerFactory("mod.beta") { modB }
        expect(ServiceWorkerModuleRegistry.registeredModuleIds()).toEqual(listOf("mod.alpha", "mod.beta"))

        val runtime = FakeSpiPlatformRuntime(isSupported = true, backend = BackendTarget.Gtk)
        ServiceWorkerExtension.installRuntimeOverrideForTests(runtime)
        val customWorker = CustomConsumerWorker(events, lock)
        ServiceWorkerExtension.registerWorkerFactory { customWorker }

        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(customWorker.attachedModules().size).toEqual(2)
        expect(customWorker.findModule("mod.alpha")).toBe(modA)
        expect(customWorker.findModule("mod.beta")).toBe(modB)

        val ctxA = modA.attachedContext
            ?: throw AssertionError("Expected modA context to be attached")
        expect(ctxA.worker).toBe(customWorker)
        expect(ctxA.isSupported).toBe(true)
        expect(ctxA.backendTarget).toEqual(BackendTarget.Gtk)
        expect(ctxA.isRunning).toBe(true)

        val broadcastDeferred = CompletableDeferred<SpiBroadcastNotice>()
        val sub = ServiceWorkerExtension.channel.onMessage<SpiBroadcastNotice> { notice ->
            if (!broadcastDeferred.isCompleted) {
                broadcastDeferred.complete(notice)
            }
        }
        try {
            expect(ServiceWorkerExtension.channel.connect()).toBe(true)
            withTimeout(5_000) {
                modA.clientConnectedDeferred.await()
                modB.clientConnectedDeferred.await()
            }

            val pingReply = ServiceWorkerExtension.channel.request<SpiPingReply>(
                SpiPingRequest("hello-spi"),
                timeoutMs = 5_000
            )
            expect(pingReply).toEqual(SpiPingReply(moduleId = "mod.alpha", echoed = "hello-spi"))

            ServiceWorkerExtension.channel.send(SpiClientCommand("refresh-cache"))
            val broadcastNotice = withTimeout(5_000) { broadcastDeferred.await() }
            expect(broadcastNotice).toEqual(SpiBroadcastNotice("ack:refresh-cache"))

            withTimeout(5_000) {
                while (lock.withLock { modB.receivedCommands.isEmpty() }) {
                    delay(10L)
                }
            }
            expect(lock.withLock { modA.receivedCommands }).toEqual(listOf("refresh-cache"))
            expect(lock.withLock { modB.receivedCommands }).toEqual(listOf("refresh-cache"))

            customWorker.notifyPeriodicWake()
            withTimeout(5_000) {
                modA.wakeDeferred.await()
                modB.wakeDeferred.await()
            }

            ServiceWorkerExtension.channel.disconnect()
            withTimeout(5_000) {
                modA.clientDisconnectedDeferred.await()
                modB.clientDisconnectedDeferred.await()
            }

            customWorker.performStop()
            withTimeout(5_000) {
                modA.stopDeferred.await()
                modB.stopDeferred.await()
            }

            val snapshot = lock.withLock { events.toList() }
            expect(snapshot.indexOf("worker:onStart") < snapshot.indexOf("mod.alpha:attach")).toBe(true)
            expect(snapshot.indexOf("mod.alpha:attach") < snapshot.indexOf("mod.beta:attach")).toBe(true)
            expect(snapshot.indexOf("mod.beta:attach") < snapshot.indexOf("mod.alpha:start")).toBe(true)
            expect(snapshot.indexOf("mod.alpha:start") < snapshot.indexOf("mod.beta:start")).toBe(true)
            expect(snapshot.contains("worker:onPeriodicWake")).toBe(true)
            expect(snapshot.contains("mod.alpha:periodicWake")).toBe(true)
            expect(snapshot.contains("mod.beta:periodicWake")).toBe(true)
            expect(snapshot.indexOf("worker:onStop") < snapshot.indexOf("mod.beta:stop")).toBe(true)
            expect(snapshot.indexOf("mod.beta:stop") < snapshot.indexOf("mod.alpha:stop")).toBe(true)
        } finally {
            sub.dispose()
        }
    }

    it("falls back to DefaultCompositeServiceWorker when no MainServiceWorker factory is registered") {
        val lock = KNodePlatformLock()
        val events = mutableListOf<String>()
        val mod = RecordingModule("mod.notifications", events, lock, handlePingRequest = true)

        expect(ServiceWorkerExtension.hasRegisteredWorkerFactory()).toBe(false)
        ServiceWorkerModuleRegistry.register(mod)

        val runtime = FakeSpiPlatformRuntime(isSupported = true, backend = BackendTarget.Windows)
        ServiceWorkerExtension.installRuntimeOverrideForTests(runtime)

        expect(ServiceWorkerExtension.hasRegisteredWorkerFactory()).toBe(true)
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(runtime.factoryInvokedCount).toEqual(1)

        val active = ServiceWorkerExtension.activeWorker()
        expect(active is DefaultCompositeServiceWorker).toBe(true)
        expect(active?.attachedModules()?.map { it.moduleId }).toEqual(listOf("mod.notifications"))

        expect(ServiceWorkerExtension.channel.connect()).toBe(true)
        val reply = ServiceWorkerExtension.channel.request<SpiPingReply>(
            SpiPingRequest("composite-ok"),
            timeoutMs = 5_000
        )
        expect(reply).toEqual(SpiPingReply(moduleId = "mod.notifications", echoed = "composite-ok"))

        expect(ServiceWorkerModuleRegistry.unregister("mod.notifications")).toBe(true)
        expect(ServiceWorkerModuleRegistry.registeredModuleIds()).toEqual(emptyList<String>())
    }

    it("never instantiates DefaultCompositeServiceWorker or modules when ServiceWorker is unsupported") {
        val lock = KNodePlatformLock()
        val events = mutableListOf<String>()
        var factoryCalled = false
        ServiceWorkerModuleRegistry.registerFactory("mod.ios.never") {
            factoryCalled = true
            RecordingModule("mod.ios.never", events, lock)
        }

        val iosRuntime = FakeSpiPlatformRuntime(isSupported = false, backend = BackendTarget.IOS)
        ServiceWorkerExtension.installRuntimeOverrideForTests(iosRuntime)

        expect(ServiceWorkerExtension.isSupported).toBe(false)
        expect(ServiceWorkerExtension.hasRegisteredWorkerFactory()).toBe(false)
        expect(ServiceWorkerExtension.resolvedWorkerFactory()).toBeNull()

        var caught: Throwable? = null
        try {
            ServiceWorkerExtension.ensureStarted()
        } catch (t: Throwable) {
            caught = t
        }
        expect(caught is ServiceWorkerUnsupportedException).toBe(true)
        expect(factoryCalled).toBe(false)
        expect(ServiceWorkerExtension.activeWorker()).toBeNull()
    }
}

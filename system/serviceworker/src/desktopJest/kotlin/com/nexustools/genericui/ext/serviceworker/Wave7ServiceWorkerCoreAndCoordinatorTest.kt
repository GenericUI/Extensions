@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentMetadata
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.reflect.KClass

private class W7CoreFragment : Fragment() {
    init {
        routeKey = "/w7-core"
    }
}

private class W7AltFragment : Fragment()

private data class W7CustomMsg(val value: String)
private data class W7CustomReq(val id: Int)
private data class W7CustomRes(val ok: Boolean)
private class W7UnregisteredType

private object W7CustomMsgCodec : ServiceWorkerMessageCodec<W7CustomMsg> {
    override val typeId: String = "w7.core.Msg"
    override val messageClass: KClass<W7CustomMsg> = W7CustomMsg::class
    override fun encode(value: W7CustomMsg): BinaryValue = BinaryValue.ofObject(mapOf("value" to BinaryValue.ofString(value.value)))
    override fun decode(value: BinaryValue): W7CustomMsg = W7CustomMsg(value["value"]?.asString("") ?: "")
}

private object W7CustomReqCodec : ServiceWorkerMessageCodec<W7CustomReq> {
    override val typeId: String = "w7.core.Req"
    override val messageClass: KClass<W7CustomReq> = W7CustomReq::class
    override fun encode(value: W7CustomReq): BinaryValue = BinaryValue.ofObject(mapOf("id" to BinaryValue.ofInt(value.id)))
    override fun decode(value: BinaryValue): W7CustomReq = W7CustomReq(value["id"]?.asInt(0) ?: 0)
}

private object W7CustomResCodec : ServiceWorkerMessageCodec<W7CustomRes> {
    override val typeId: String = "w7.core.Res"
    override val messageClass: KClass<W7CustomRes> = W7CustomRes::class
    override fun encode(value: W7CustomRes): BinaryValue = BinaryValue.ofObject(mapOf("ok" to BinaryValue.ofBoolean(value.ok)))
    override fun decode(value: BinaryValue): W7CustomRes = W7CustomRes(value["ok"]?.asBoolean(false) ?: false)
}

private class W7InMemoryRuntime(
    override val isSupported: Boolean = true,
    override val supportsAutostart: Boolean = true,
    var autostartReturn: Boolean = false
) : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {
    override val backendName: String = BackendTarget.Swing.displayName
    override val supportsMultipleWindows: Boolean = true
    override val supportsFragmentLaunch: Boolean = true
    override val supportsDialogFragments: Boolean = true
    override val supportsSystemTray: Boolean = false
    override val supportsOngoingNotification: Boolean = false

    @Volatile var connected: Boolean = false
    @Volatile var allowConnect: Boolean = true
    @Volatile var failSendToClient: Boolean = false
    @Volatile var worker: ServiceWorker? = null
    @Volatile var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    @Volatile var connectionChanged: ((Boolean) -> Unit)? = null
    val launchedRequests = mutableListOf<ServiceWorkerFragmentLaunchRequest>()
    val closedFragments = mutableListOf<Pair<String, String?>>()
    val sentEnvelopesToClient = mutableListOf<ServiceWorkerEnvelope>()
    val openedRoutes = mutableListOf<String?>()
    var closeMainCalls = 0
    private val lock = AtomicBoolean(false)

    override fun configure(options: ServiceWorkerOptions) {}
    override fun isClientConnected(): Boolean = connected
    override fun currentBackendTarget(): BackendTarget = BackendTarget.Swing
    override fun activeWorker(): ServiceWorker? = worker

    override fun ensureBackgroundStarted(options: ServiceWorkerOptions, workerFactory: (() -> ServiceWorker)?): Boolean {
        if (worker == null && workerFactory != null) {
            worker = workerFactory().also { it.attachAndStart(this, options) }
        }
        return worker != null
    }

    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean {
        if (!allowConnect || !isSupported) {
            onConnectionChanged(false)
            return false
        }
        incomingToClient = onIncomingEnvelope
        connectionChanged = onConnectionChanged
        connected = true
        worker?.dispatchClientConnected("w7-cli")
        onConnectionChanged(true)
        return true
    }

    override suspend fun disconnectClient() {
        if (connected) {
            connected = false
            connectionChanged?.invoke(false)
            worker?.dispatchClientDisconnected("w7-cli")
        }
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected) return false
        worker?.dispatchIncomingEnvelope("w7-cli", envelope.copy(clientId = "w7-cli"))
        return true
    }

    override fun updateNotification(title: String, text: String, subText: String?, icon: ResourceID?, actions: List<ServiceWorkerNotificationAction>) {}
    override fun updateTray(iconPathOrUrl: String?, iconResource: ResourceID?, tooltip: String?, badgeText: String?, menu: ContextMenu?, onClick: (() -> Unit)?, macosIconPathOrUrl: String?) {}
    override fun openMainWindow(route: String?) { openedRoutes.add(route) }
    override fun openMainWindowFromHost(options: ServiceWorkerOptions, route: String?) { openMainWindow(route) }
    override fun closeMainWindow() { closeMainCalls++ }
    override fun closeMainWindowFromHost(options: ServiceWorkerOptions) { closeMainWindow() }
    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) { launchedRequests.add(request) }
    override fun requestCloseFragment(fragmentId: String, instanceId: String?) { closedFragments.add(fragmentId to instanceId) }
    override fun stopSelf() {}
    override fun exitApplication(exitCode: Int) {}
    override fun isAutostartEnabled(): Boolean = false
    override fun setAutostartEnabled(enabled: Boolean): Boolean = autostartReturn

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected || failSendToClient) return false
        while (!lock.compareAndSet(expectedValue = false, newValue = true)) {}
        try { sentEnvelopesToClient.add(envelope) } finally { lock.store(false) }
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
        launchedRequests.clear()
        closedFragments.clear()
        sentEnvelopesToClient.clear()
        openedRoutes.clear()
        closeMainCalls = 0
    }
}

private class W7ModuleUnderTest : ServiceWorkerModule {
    override val moduleId: String = "w7.core.module"
    var capturedContext: ServiceWorkerModuleContext? = null
    val receivedMessages = mutableListOf<W7CustomMsg>()

    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        capturedContext = context
        context.onMessage<W7CustomMsg> { _, msg ->
            receivedMessages.add(msg)
        }
        context.onRequest<W7CustomReq> { _, req, reply ->
            reply.send(W7CustomRes(req.id > 0))
        }
        context.onRequest<String, String> { _, req ->
            if (req == "boom") throw IllegalStateException("module-boom")
            "echo:$req"
        }
    }
}

@JestSuite
val wave7ServiceWorkerCoreAndCoordinatorSuite: JestSuiteNode = jestSuite("Wave7ServiceWorkerCoreAndCoordinatorTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        ServiceWorkerCodecRegistry.register(W7CustomMsgCodec)
        ServiceWorkerCodecRegistry.register(W7CustomReqCodec)
        ServiceWorkerCodecRegistry.register(W7CustomResCodec)
        FragmentRegistry.registerMetadata(
            W7CoreFragment::class,
            FragmentMetadata(fragmentId = "w7.core", route = "/w7-core", multipleWindows = true)
        )
        FragmentRegistry.registerNoArg(W7CoreFragment::class) { W7CoreFragment() }
        FragmentRegistry.registerMetadata(
            W7AltFragment::class,
            FragmentMetadata(fragmentId = "w7.alt", route = "/w7-alt", multipleWindows = false)
        )
        FragmentRegistry.registerNoArg(W7AltFragment::class) { W7AltFragment() }
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        ServiceWorkerCodecRegistry.unregister(W7CustomMsgCodec.typeId)
        ServiceWorkerCodecRegistry.unregister(W7CustomReqCodec.typeId)
        ServiceWorkerCodecRegistry.unregister(W7CustomResCodec.typeId)
        FragmentRegistry.unregister(W7CoreFragment::class)
        FragmentRegistry.unregister(W7AltFragment::class)
    }

    it("covers ServiceWorkerModuleContext, ServiceWorker reified overloads, ServiceWorkerClient, and ServiceWorkerFragmentBinding", timeoutMs = 15_000L) {
        val rt = W7InMemoryRuntime(isSupported = true)
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
        val mod = W7ModuleUnderTest()
        ServiceWorkerModuleRegistry.registerFactory(mod.moduleId) { mod }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)

        withTimeout(2_000L) {
            while (mod.capturedContext == null) delay(10L)
        }
        val ctx = mod.capturedContext!!
        expect(ctx.backendTarget).toEqual(BackendTarget.Swing)
        expect(ctx.isRunning).toBe(true)
        expect(ctx.connectedClients.size).toEqual(1)
        expect(ctx.supportsDialogFragments).toBe(true)
        expect(ctx.supportsSystemTray).toBe(false)
        expect(ctx.supportsOngoingNotification).toBe(false)
        expect(ctx.supportsAutostart).toBe(true)

        val worker = ServiceWorkerExtension.activeWorker()!!

        // ModuleContext onMessage / onRequest / error reply
        ServiceWorkerExtension.channel.send(W7CustomMsg("hi-mod"))
        withTimeout(2_000L) {
            while (mod.receivedMessages.isEmpty()) delay(10L)
        }
        expect(mod.receivedMessages.single().value).toEqual("hi-mod")
        expect(ServiceWorkerExtension.channel.request<W7CustomRes>(W7CustomReq(7)).ok).toBe(true)
        expect(ServiceWorkerExtension.channel.request<String>("ok")).toEqual("echo:ok")
        var modErr: ServiceWorkerIpcException? = null
        try {
            ServiceWorkerExtension.channel.request<String>("boom")
        } catch (e: ServiceWorkerIpcException) {
            modErr = e
        }
        expect(modErr).toBeNotNull()

        // ModuleContext sendToClient overloads (connected, missing, disconnected)
        val cli = ctx.connectedClients.single()
        ctx.sendToClient(cli, "hello-client")
        expect(ctx.sendToClient(cli.clientId, "hello-by-id")).toBe(true)
        expect(ctx.sendToClient("unknown-client", "nope")).toBe(false)

        // ServiceWorkerFragmentBinding.getOrCreate + route fallback + reified onMessage/onRequest/request + disposed error
        val frag = W7CoreFragment()
        val binding = ServiceWorkerFragmentBinding.getOrCreate(frag)
        expect(ServiceWorkerFragmentBinding.getOrCreate(frag) === binding).toBe(true)
        expect(binding.route).toEqual("/w7-core")

        val fragMsgs = mutableListOf<W7CustomMsg>()
        binding.onMessage<W7CustomMsg> { fragMsgs.add(it) }
        binding.onRequest<W7CustomReq> { req, reply -> reply.send(W7CustomRes(req.id == 10)) }
        binding.onRequest<String, String> { req ->
            if (req == "throw") error("frag-err")
            "frag:$req"
        }
        binding.start()
        withTimeout(2_000L) {
            while (!worker.isFragmentActive<W7CoreFragment>()) delay(10L)
        }
        expect(worker.activeFragments<W7CoreFragment>().size).toEqual(1)

        // ServiceWorker reified sendToFragment / requestFromFragment / startFragment / startFragmentAndAwait
        worker.sendToFragment<W7CoreFragment>(W7CustomMsg("to-frag"))
        withTimeout(2_000L) {
            while (fragMsgs.isEmpty()) delay(10L)
        }
        expect(fragMsgs.single().value).toEqual("to-frag")
        expect(worker.requestFromFragment<W7CoreFragment, W7CustomRes>(W7CustomReq(10)).ok).toBe(true)
        expect(worker.requestFromFragment<W7CoreFragment, String>(W7CoreFragment::class, "ping")).toEqual("frag:ping")

        var fragHandlerErr: ServiceWorkerIpcException? = null
        try {
            worker.requestFromFragment<W7CoreFragment, String>("throw")
        } catch (e: ServiceWorkerIpcException) {
            fragHandlerErr = e
        }
        expect(fragHandlerErr).toBeNotNull()

        // Reified binding.request<W7CustomRes>
        expect(binding.request<W7CustomRes>(W7CustomReq(5)).ok).toBe(true)

        // Reified startFragment overloads & ModuleContext startFragment<F> / startFragmentAndAwait<F>
        worker.startFragment<W7CoreFragment>()
        worker.startFragment<W7CoreFragment>("k" to "v")
        ctx.startFragment<W7CoreFragment>()
        val awaited = worker.startFragmentAndAwait<W7CoreFragment>()
        expect(awaited.fragmentId).toEqual("w7.core")
        val ctxAwaited = ctx.startFragmentAndAwait<W7CoreFragment>()
        expect(ctxAwaited.fragmentId).toEqual("w7.core")

        // ServiceWorkerClient request/completeResponse/failAllPending/disconnected checks
        expect(cli.completeResponse(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_RESPONSE, correlationId = 999999L))).toBe(false)
        val stallGate = CompletableDeferred<String>()
        binding.onRequest<Int, String> { _ -> stallGate.await() }
        coroutineScope {
            val pendingReqJob = async {
                var err: ServiceWorkerIpcException? = null
                try {
                    cli.request<String>(42, timeoutMs = 5_000L)
                } catch (e: ServiceWorkerIpcException) {
                    err = e
                }
                err
            }
            delay(25L)
            cli.failAllPending("forced-disconnect")
            expect(pendingReqJob.await()?.message).toContain("forced-disconnect")
        }
        stallGate.cancel()
        expect(ctx.sendToClient(cli.clientId, "after-disconnect")).toBe(false)
        var sendDiscErr = false
        try {
            cli.send("after-disconnect")
        } catch (_: ServiceWorkerIpcException) {
            sendDiscErr = true
        }
        expect(sendDiscErr).toBe(true)
        var reqDiscErr = false
        try {
            cli.request("after-disconnect", String::class)
        } catch (_: ServiceWorkerIpcException) {
            reqDiscErr = true
        }
        expect(reqDiscErr).toBe(true)

        // Dispose binding -> trackDisposable disposes immediately; send/request throw
        binding.dispose()
        val postDisposeHandle = binding.onMessage<W7CustomMsg> { }
        expect(postDisposeHandle.isDisposed).toBe(true)
        var postDisposeSend = false
        try { binding.send(W7CustomMsg("x")) } catch (_: ServiceWorkerIpcException) { postDisposeSend = true }
        expect(postDisposeSend).toBe(true)
        var postDisposeReq = false
        try { binding.request<W7CustomRes>(W7CustomReq(1)) } catch (_: ServiceWorkerIpcException) { postDisposeReq = true }
        expect(postDisposeReq).toBe(true)

        // closeFragment evicts queued outbound items with onFailed
        coroutineScope {
            val queuedReqJob = async {
                var err: ServiceWorkerIpcException? = null
                try {
                    worker.requestFromFragment<W7AltFragment, String>("queued-until-closed", timeoutMs = 5_000L)
                } catch (e: ServiceWorkerIpcException) {
                    err = e
                }
                err
            }
            delay(25L)
            worker.closeFragment<W7AltFragment>()
            expect(queuedReqJob.await()?.message).toContain("closed")
        }

        // launchIfNeeded = false when unmounted throws ServiceWorkerIpcException
        var noLaunchSend = false
        try {
            worker.sendToFragment<W7AltFragment>(W7CustomMsg("x"), launchIfNeeded = false)
        } catch (_: ServiceWorkerIpcException) {
            noLaunchSend = true
        }
        expect(noLaunchSend).toBe(true)

        // requestFromFragment timeout -> ServiceWorkerIpcException
        var reqTimeout = false
        try {
            worker.requestFromFragment<W7AltFragment, String>("timeout-req", timeoutMs = 40L)
        } catch (_: ServiceWorkerIpcException) {
            reqTimeout = true
        }
        expect(reqTimeout).toBe(true)
    }

    it("covers ServiceWorkerChannel tryRequest/KIND_BYE/control frames, CodecRegistry fallbacks, LaunchRequest, Extension, and Coordinator queueing", timeoutMs = 15_000L) {
        // Unattached ServiceWorker openMainWindow/closeMainWindow & host-not-attached exceptions
        val unattached = ServiceWorker()
        val rt = W7InMemoryRuntime(isSupported = true, supportsAutostart = true, autostartReturn = false)
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
        unattached.openMainWindow("/u1")
        unattached.closeMainWindow()
        expect(rt.openedRoutes).toEqual(listOf("/u1"))
        expect(rt.closeMainCalls).toEqual(1)

        var unattachedStart = false
        try { unattached.startFragment<W7CoreFragment>() } catch (_: ServiceWorkerIpcException) { unattachedStart = true }
        expect(unattachedStart).toBe(true)
        var unattachedClose = false
        try { unattached.closeFragment<W7CoreFragment>() } catch (_: ServiceWorkerIpcException) { unattachedClose = true }
        expect(unattachedClose).toBe(true)

        // ServiceWorkerExtension helpers & unsupported branches
        expect(ServiceWorkerExtension.canOpenAdditionalWindow<W7CoreFragment>()).toBe(true)
        var autostartErr = false
        try {
            ServiceWorkerExtension.setAutostartEnabled(true)
        } catch (_: ServiceWorkerAutostartUnsupportedException) {
            autostartErr = true
        }
        expect(autostartErr).toBe(true)

        // ServiceWorkerChannel tryRequest & KIND_BYE & control frames
        rt.allowConnect = false
        val failedTry = ServiceWorkerExtension.channel.tryRequest<String>("ping")
        expect(failedTry.isFailure).toBe(true)

        rt.allowConnect = true
        val w = ServiceWorker()
        rt.worker = w
        w.attachAndStart(rt, ServiceWorkerOptions())
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)
        val timeoutTry = ServiceWorkerExtension.channel.tryRequest<String>("ping", timeoutMs = 40L)
        expect(timeoutTry.isFailure).toBe(true)

        // Simulate KIND_BYE from worker -> fails pending request and notifies disconnected
        coroutineScope {
            val byePending = async {
                ServiceWorkerExtension.channel.tryRequest<String>("await-bye", timeoutMs = 5_000L)
            }
            delay(25L)
            rt.incomingToClient?.invoke(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_BYE))
            expect(byePending.await().isFailure).toBe(true)
        }

        // Control frames received by channel without throwing
        rt.incomingToClient?.invoke(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW, payload = BinaryValue.ofString("/r")))
        rt.incomingToClient?.invoke(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_CLOSE_MAIN_WINDOW, payload = BinaryValue.Null))
        rt.incomingToClient?.invoke(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_EXIT_APP, payload = BinaryValue.ofInt(0)))
        rt.incomingToClient?.invoke(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_CLOSE_FRAGMENT, payload = BinaryValue.ofString("w7.core")))

        // Unsupported runtime -> tryRequest & runDesktopWorkerMain
        val unsupRt = W7InMemoryRuntime(isSupported = false)
        ServiceWorkerExtension.installRuntimeOverrideForTests(unsupRt)
        expect(ServiceWorkerExtension.channel.tryRequest<String>("x").isFailure).toBe(true)
        var runWorkerUnsup = false
        try {
            ServiceWorkerExtension.runDesktopWorkerMain(emptyArray(), {}, {}, {}, { ServiceWorker() })
        } catch (_: ServiceWorkerUnsupportedException) {
            runWorkerUnsup = true
        }
        expect(runWorkerUnsup).toBe(true)

        // CodecRegistry fallbacks
        expect(ServiceWorkerCodecRegistry.resolveTypeId(W7UnregisteredType::class)).toEqual("W7UnregisteredType")
        expect(ServiceWorkerCodecRegistry.encodePayload(1.5f).first).toEqual("kotlin.Float")
        expect((ServiceWorkerCodecRegistry.decodePayload("unknown.wire.Type", BinaryValue.ofInt(9)) as? Number)?.toInt()).toEqual(9)
        expect(ServiceWorkerCodecRegistry.decodeAs("unknown.wire.Type", BinaryValue.ofObject(mapOf("value" to BinaryValue.ofString("ok"))), W7CustomMsg::class).value)
            .toEqual("ok")
        var incompatibleCodec = false
        try {
            ServiceWorkerCodecRegistry.decodeAs("kotlin.String", BinaryValue.ofString("hello"), W7UnregisteredType::class)
        } catch (_: IllegalStateException) {
            incompatibleCodec = true
        }
        expect(incompatibleCodec).toBe(true)

        // ServiceWorkerFragmentLaunchRequest edge decoders
        expect(ServiceWorkerFragmentLaunchRequest.decodeCloseControlPayload(BinaryValue.Null)).toBeNull()
        expect(ServiceWorkerFragmentLaunchRequest.decodeCloseControlPayload(BinaryValue.ofString("  "))).toBeNull()
        expect(ServiceWorkerFragmentLaunchRequest.decodeCloseControlPayload(BinaryValue.ofString("frag-1"))?.first).toEqual("frag-1")
        expect(ServiceWorkerFragmentLaunchRequest.decodeCloseControlPayload(BinaryValue.ofInt(42))).toBeNull()
        expect(ServiceWorkerFragmentLaunchRequest.decodeMountControlPayload(BinaryValue.Null)).toBeNull()
        var badB64 = false
        try {
            ServiceWorkerFragmentLaunchRequest.fromControlPayloadElement(
                BinaryValue.ofObject(mapOf("fragmentId" to BinaryValue.ofString("f"), "argumentsB64" to BinaryValue.ofString("!!!")))
            )
        } catch (_: ServiceWorkerIpcException) {
            badB64 = true
        }
        expect(badB64).toBe(true)

        // ServiceWorkerUiWindowCoordinator pre-app queueing & cleanup
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w7.core"))
        ServiceWorkerUiWindowCoordinator.handleCloseFragment("w7.core")
        expect(ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests()).toEqual(0)
        expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(0)
        ServiceWorkerUiWindowCoordinator.onAppShutdown(null)
    }
}

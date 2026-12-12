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
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.reflect.KClass

private class Wave3TargetFragment : Fragment()
private class Wave3SecondaryFragment : Fragment()

private data class W3Msg(val text: String)
private data class W3Req(val input: String)
private data class W3Res(val output: String)
private data class W3FailReq(val reason: String)

private object W3MsgCodec : ServiceWorkerMessageCodec<W3Msg> {
    override val typeId: String = "w3.Msg"
    override val messageClass: KClass<W3Msg> = W3Msg::class
    override fun encode(value: W3Msg): BinaryValue = BinaryValue.ofObject(mapOf("text" to BinaryValue.ofString(value.text)))
    override fun decode(value: BinaryValue): W3Msg = W3Msg(value["text"]?.asString("") ?: "")
}

private object W3ReqCodec : ServiceWorkerMessageCodec<W3Req> {
    override val typeId: String = "w3.Req"
    override val messageClass: KClass<W3Req> = W3Req::class
    override fun encode(value: W3Req): BinaryValue = BinaryValue.ofObject(mapOf("input" to BinaryValue.ofString(value.input)))
    override fun decode(value: BinaryValue): W3Req = W3Req(value["input"]?.asString("") ?: "")
}

private object W3ResCodec : ServiceWorkerMessageCodec<W3Res> {
    override val typeId: String = "w3.Res"
    override val messageClass: KClass<W3Res> = W3Res::class
    override fun encode(value: W3Res): BinaryValue = BinaryValue.ofObject(mapOf("output" to BinaryValue.ofString(value.output)))
    override fun decode(value: BinaryValue): W3Res = W3Res(value["output"]?.asString("") ?: "")
}

private object W3FailReqCodec : ServiceWorkerMessageCodec<W3FailReq> {
    override val typeId: String = "w3.FailReq"
    override val messageClass: KClass<W3FailReq> = W3FailReq::class
    override fun encode(value: W3FailReq): BinaryValue = BinaryValue.ofObject(mapOf("reason" to BinaryValue.ofString(value.reason)))
    override fun decode(value: BinaryValue): W3FailReq = W3FailReq(value["reason"]?.asString("") ?: "")
}

private class Wave3HostAndRuntime : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {
    override val isSupported: Boolean = true
    override val backendName: String = BackendTarget.Swing.displayName
    override val supportsMultipleWindows: Boolean = true
    override val supportsFragmentLaunch: Boolean = true
    override val supportsDialogFragments: Boolean = true
    override val supportsSystemTray: Boolean = false
    override val supportsOngoingNotification: Boolean = false
    override val supportsAutostart: Boolean = false

    var worker: ServiceWorker? = null
    var connected: Boolean = false
    var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    var connectionChanged: ((Boolean) -> Unit)? = null
    val openedRoutes = ArrayList<String?>()
    var closeMainCalls: Int = 0
    val launchRequests = ArrayList<ServiceWorkerFragmentLaunchRequest>()
    val closeRequests = ArrayList<Pair<String, String?>>()
    val sentToClientEnvelopes = ArrayList<ServiceWorkerEnvelope>()
    private val envLock = AtomicBoolean(false)
    var autoMountOnLaunch: Boolean = true
    var failSendToClient: Boolean = false
    var forwardRequestsToClient: Boolean = true

    override fun configure(options: ServiceWorkerOptions) {}
    override fun isClientConnected(): Boolean = connected
    override fun currentBackendTarget(): BackendTarget = BackendTarget.Swing
    override fun activeWorker(): ServiceWorker? = worker

    override fun ensureBackgroundStarted(
        options: ServiceWorkerOptions,
        workerFactory: (() -> ServiceWorker)?
    ): Boolean {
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
        incomingToClient = onIncomingEnvelope
        connectionChanged = onConnectionChanged
        val active = worker ?: run {
            ensureBackgroundStarted(options, ServiceWorkerExtension.resolvedWorkerFactory())
            worker
        } ?: return false
        connected = true
        active.dispatchClientConnected("w3-cli-1")
        onConnectionChanged(true)
        return true
    }

    override suspend fun disconnectClient() {
        if (connected) {
            connected = false
            connectionChanged?.invoke(false)
            worker?.dispatchClientDisconnected("w3-cli-1")
        }
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected) return false
        worker?.dispatchIncomingEnvelope("w3-cli-1", envelope.copy(clientId = "w3-cli-1"))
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

    override fun openMainWindow(route: String?) {
        openedRoutes.add(route)
    }

    override fun closeMainWindow() {
        closeMainCalls++
    }

    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) {
        launchRequests.add(request)
        if (autoMountOnLaunch && connected) {
            val mountPayload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload(
                fragmentId = request.fragmentId,
                instanceId = "inst-${launchRequests.size}",
                route = request.route
            )
            worker?.dispatchIncomingEnvelope(
                "w3-cli-1",
                ServiceWorkerEnvelope(
                    kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                    clientId = "w3-cli-1",
                    typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED,
                    payload = mountPayload,
                    sourceFragmentId = request.fragmentId
                )
            )
        }
    }

    override fun requestCloseFragment(fragmentId: String, instanceId: String?) {
        closeRequests.add(fragmentId to instanceId)
    }

    override fun stopSelf() {}
    override fun exitApplication(exitCode: Int) {}
    override fun isAutostartEnabled(): Boolean = false
    override fun setAutostartEnabled(enabled: Boolean): Boolean = false

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected || failSendToClient) return false
        withEnvLock { sentToClientEnvelopes.add(envelope) }
        if (forwardRequestsToClient || envelope.kind != ServiceWorkerEnvelope.KIND_REQUEST) {
            incomingToClient?.invoke(envelope)
        }
        return true
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int {
        if (!connected) return 0
        withEnvLock { sentToClientEnvelopes.add(envelope) }
        incomingToClient?.invoke(envelope)
        return 1
    }

    fun snapshotSentToClient(): List<ServiceWorkerEnvelope> = withEnvLock { sentToClientEnvelopes.toList() }

    private inline fun <T> withEnvLock(block: () -> T): T {
        while (!envLock.compareAndSet(expectedValue = false, newValue = true)) {
            // Brief spin around in-memory test envelope list.
        }
        return try {
            block()
        } finally {
            envLock.store(false)
        }
    }

    override fun disconnectClient(clientId: String) {}

    override fun resetForTests() {
        worker?.performStop()
        worker = null
        connected = false
        incomingToClient = null
        connectionChanged = null
        openedRoutes.clear()
        closeMainCalls = 0
        launchRequests.clear()
        closeRequests.clear()
        withEnvLock { sentToClientEnvelopes.clear() }
        forwardRequestsToClient = true
    }
}

private class Wave3ExerciseModule : ServiceWorkerModule {
    override val moduleId: String = "w3.exercise.module"
    var capturedContext: ServiceWorkerModuleContext? = null
    val receivedMessages = ArrayList<String>()
    var jobRan: Boolean = false
    val startedDeferred: CompletableDeferred<Unit> = CompletableDeferred()

    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        capturedContext = context
    }

    override suspend fun onStart(context: ServiceWorkerModuleContext) {
        val job = context.launch { jobRan = true }
        job.join()

        context.onMessage(W3Msg::class) { _, msg ->
            receivedMessages.add("kclass:${msg.text}")
        }
        context.onRequest(W3Req::class) { _, req, reply ->
            reply.send(W3Res("raw:${req.input}"))
        }
        context.onRequest<W3FailReq, W3Res> { _, req ->
            throw IllegalStateException("fail:${req.reason}")
        }
        startedDeferred.complete(Unit)
    }
}

@JestSuite
val serviceWorkerWave3ModuleAndOverloadsSuite: JestSuiteNode = jestSuite("ServiceWorkerWave3ModuleAndOverloadsTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.unregister("w3.exercise.module")
        ServiceWorkerCodecRegistry.clearCustomCodecs()
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.unregister("w3.exercise.module")
        ServiceWorkerCodecRegistry.clearCustomCodecs()
        FragmentRegistry.unregister(Wave3TargetFragment::class)
        FragmentRegistry.unregister(Wave3SecondaryFragment::class)
    }

    it("exercises ServiceWorkerModuleContext API, ServiceWorkerExtension helpers, and ServiceWorkerChannel tryRequest", timeoutMs = 15_000L) {
        ServiceWorkerCodecRegistry.register(W3MsgCodec)
        ServiceWorkerCodecRegistry.register(W3ReqCodec)
        ServiceWorkerCodecRegistry.register(W3ResCodec)
        ServiceWorkerCodecRegistry.register(W3FailReqCodec)

        FragmentRegistry.registerMetadata(
            Wave3TargetFragment::class,
            FragmentMetadata(fragmentId = "w3.target", route = "/w3/target", multipleWindows = true)
        )
        FragmentRegistry.registerNoArg(Wave3TargetFragment::class) { Wave3TargetFragment() }
        FragmentRegistry.registerMetadata(
            Wave3SecondaryFragment::class,
            FragmentMetadata(fragmentId = "w3.secondary", route = "/w3/secondary", multipleWindows = false)
        )
        FragmentRegistry.registerNoArg(Wave3SecondaryFragment::class) { Wave3SecondaryFragment() }

        // Default install() and installLoopbackRuntimeForTests() with unsupported check
        ServiceWorkerExtension.install()
        ServiceWorkerExtension.installLoopbackRuntimeForTests(isSupported = false, backendTarget = BackendTarget.IOS)
        expect(ServiceWorkerExtension.canOpenAdditionalWindow<Wave3TargetFragment>()).toBe(false)
        val tryFailUnsupported = ServiceWorkerExtension.channel.tryRequest<W3Res>(W3Req("x"))
        expect(tryFailUnsupported.isFailure).toBe(true)
        var autostartThrew = false
        try {
            ServiceWorkerExtension.setAutostartEnabled(true)
        } catch (_: ServiceWorkerAutostartUnsupportedException) {
            autostartThrew = true
        }
        expect(autostartThrew).toBe(true)

        // Default-arg installLoopbackRuntimeForTests()
        ServiceWorkerExtension.installLoopbackRuntimeForTests()
        expect(ServiceWorkerExtension.isSupported).toBe(true)
        ServiceWorkerExtension.openMainWindowFromHost(null)
        ServiceWorkerExtension.closeMainWindowFromHost()
        ServiceWorkerExtension.resetForTests()

        // Full runtime exercise with ServiceWorkerModuleContext
        val runtime = Wave3HostAndRuntime().apply {
            forwardRequestsToClient = false
        }
        ServiceWorkerExtension.installRuntimeOverrideForTests(runtime)
        val module = Wave3ExerciseModule()
        ServiceWorkerModuleRegistry.register(module)
        ServiceWorkerExtension.configure(ServiceWorkerOptions(appId = "com.w3.test", appName = "W3Test", hasWorker = true))
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)

        val worker = ServiceWorkerExtension.activeWorker()!!
        withTimeout(3_000L) { module.startedDeferred.await() }
        val ctx = module.capturedContext!!

        // Inspect all ServiceWorkerModuleContext capability properties
        expect(ctx.isSupported).toBe(true)
        expect(ctx.backendTarget).toBe(BackendTarget.Swing)
        expect(ctx.backendName.isNotBlank()).toBe(true)
        expect(ctx.options.appId).toBe("com.w3.test")
        expect(ctx.isRunning).toBe(true)
        expect(ctx.connectedClients.size).toBe(1)
        expect(ctx.supportsMultipleWindows).toBe(true)
        expect(ctx.supportsFragmentLaunch).toBe(true)
        expect(ctx.supportsDialogFragments).toBe(true)
        expect(ctx.supportsSystemTray).toBe(false)
        expect(ctx.supportsOngoingNotification).toBe(false)
        expect(ctx.supportsAutostart).toBe(false)
        expect(module.jobRan).toBe(true)
        expect(ctx.workerScope).toBeNotNull()

        // sendToClient overloads
        val client = ctx.connectedClients.first()
        ctx.sendToClient(client, W3Msg("direct"))
        expect(ctx.sendToClient(client.clientId, W3Msg("byId"))).toBe(true)
        expect(ctx.sendToClient("missing-id", W3Msg("none"))).toBe(false)

        // openMainWindow / closeMainWindow
        ctx.openMainWindow()
        ctx.openMainWindow("/w3")
        ctx.closeMainWindow()
        expect(runtime.openedRoutes).toEqual(listOf(null, "/w3"))
        expect(runtime.closeMainCalls).toBe(1)

        // startFragment & startFragmentAndAwait overloads on ServiceWorkerModuleContext
        ctx.startFragment<Wave3TargetFragment>()
        ctx.startFragment(Wave3TargetFragment::class, args = FragmentBundle.of("a" to 1))
        val h1 = ctx.startFragmentAndAwait<Wave3TargetFragment>()
        val h2 = ctx.startFragmentAndAwait(Wave3TargetFragment::class)
        expect(h1.fragmentId).toBe("w3.target")
        expect(h2.fragmentId).toBe("w3.target")

        // Channel send, request<R>, tryRequest<R>, and failing request handler (reply.fail)
        ServiceWorkerExtension.channel.send(W3Msg("hello-ctx"))
        delay(30)
        expect(module.receivedMessages.contains("kclass:hello-ctx")).toBe(true)

        val okTry = ServiceWorkerExtension.channel.tryRequest<W3Res>(W3Req("ping"))
        expect(okTry.isSuccess).toBe(true)
        expect(okTry.getOrThrow().output).toBe("raw:ping")

        val okDirect = ServiceWorkerExtension.channel.request<W3Res>(W3Req("direct"))
        expect(okDirect.output).toBe("raw:direct")

        val errTry = ServiceWorkerExtension.channel.tryRequest<W3Res>(W3FailReq("boom"))
        expect(errTry.isFailure).toBe(true)
    }

    it("exercises ServiceWorker fragment overloads, ServiceWorkerClient requests, and error paths", timeoutMs = 15_000L) {
        ServiceWorkerCodecRegistry.register(W3MsgCodec)
        ServiceWorkerCodecRegistry.register(W3ReqCodec)
        ServiceWorkerCodecRegistry.register(W3ResCodec)

        FragmentRegistry.registerMetadata(
            Wave3TargetFragment::class,
            FragmentMetadata(fragmentId = "w3.target", route = "/w3/target", multipleWindows = true)
        )
        FragmentRegistry.registerNoArg(Wave3TargetFragment::class) { Wave3TargetFragment() }

        val runtime = Wave3HostAndRuntime().apply {
            forwardRequestsToClient = false
        }
        ServiceWorkerExtension.installRuntimeOverrideForTests(runtime)
        ServiceWorkerExtension.registerWorkerFactory {
            object : ServiceWorker() {}
        }
        ServiceWorkerExtension.configure(ServiceWorkerOptions(appId = "com.w3.sw", appName = "W3Sw", hasWorker = true))
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)

        val worker = ServiceWorkerExtension.activeWorker()!!
        expect(ServiceWorkerExtension.canOpenAdditionalWindow<Wave3TargetFragment>()).toBe(true)

        // All startFragment overloads (reified, KClass, Pair varargs)
        worker.startFragment<Wave3TargetFragment>()
        worker.startFragment<Wave3TargetFragment>("k1" to "v1", "k2" to 2)
        worker.startFragment(Wave3TargetFragment::class, "k3" to "v3")
        val handle = worker.startFragmentAndAwait<Wave3TargetFragment>()
        expect(handle.fragmentId).toBe("w3.target")
        expect(worker.isFragmentActive<Wave3TargetFragment>()).toBe(true)
        expect(worker.activeFragments<Wave3TargetFragment>().size).toBe(4)

        // onFragmentMessage & onFragmentRequest (both Reply and suspending Res variants, including throwing)
        val msgLock = AtomicBoolean(false)
        val seenFragMsgs = ArrayList<String>()
        val dMsg1 = worker.onFragmentMessage<Wave3TargetFragment, W3Msg> { _, m ->
            while (!msgLock.compareAndSet(expectedValue = false, newValue = true)) {}
            try {
                seenFragMsgs.add("reified:${m.text}")
            } finally {
                msgLock.store(false)
            }
        }
        val dReq1 = worker.onFragmentRequest<Wave3TargetFragment, W3Req> { _, r, reply ->
            reply.send(W3Res("reply:${r.input}"))
        }
        val dReq2 = worker.onFragmentRequest<Wave3SecondaryFragment, W3Req, W3Res> { _, r ->
            if (r.input == "throw") throw IllegalStateException("handler boom")
            W3Res("direct:${r.input}")
        }

        // Dispatch incoming fragment message & request envelopes into worker
        val client = worker.connectedClients.first()
        val (_, msgPayload) = ServiceWorkerCodecRegistry.encodePayload(W3Msg("hi-frag"))
        worker.dispatchIncomingEnvelope(
            client.clientId,
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                clientId = client.clientId,
                typeId = W3MsgCodec.typeId,
                payload = msgPayload,
                sourceFragmentId = "w3.target"
            )
        )
        val (_, reqPayload) = ServiceWorkerCodecRegistry.encodePayload(W3Req("ask-frag"))
        worker.dispatchIncomingEnvelope(
            client.clientId,
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 77L,
                clientId = client.clientId,
                typeId = W3ReqCodec.typeId,
                payload = reqPayload,
                sourceFragmentId = "w3.target"
            )
        )
        withTimeout(3_000L) {
            while (true) {
                while (!msgLock.compareAndSet(expectedValue = false, newValue = true)) {}
                val msgDone = try {
                    seenFragMsgs.contains("reified:hi-frag")
                } finally {
                    msgLock.store(false)
                }
                val respDone = runtime.snapshotSentToClient().any {
                    it.correlationId == 77L && it.kind == ServiceWorkerEnvelope.KIND_RESPONSE
                }
                if (msgDone && respDone) break
                delay(10)
            }
        }
        expect(runtime.snapshotSentToClient().any { it.correlationId == 77L && it.kind == ServiceWorkerEnvelope.KIND_RESPONSE }).toBe(true)

        // sendToFragment<F> and requestFromFragment<F, Res>
        worker.sendToFragment<Wave3TargetFragment>(W3Msg("to-frag"))
        expect(runtime.snapshotSentToClient().any { it.targetFragmentId == "w3.target" && it.typeId == W3MsgCodec.typeId }).toBe(true)

        // Auto-answer client/fragment request
        val requestDeferred = CompletableDeferred<W3Res>()
        worker.workerScopeForTestsLaunch {
            try {
                val res = worker.requestFromFragment<Wave3TargetFragment, W3Res>(W3Req("ping-frag"), timeoutMs = 3_000L)
                requestDeferred.complete(res)
            } catch (t: Throwable) {
                requestDeferred.completeExceptionally(t)
            }
        }
        val outgoingReq = withTimeout(3_000L) {
            while (true) {
                val found = runtime.snapshotSentToClient().lastOrNull {
                    it.kind == ServiceWorkerEnvelope.KIND_REQUEST && it.targetFragmentId == "w3.target"
                }
                if (found != null) return@withTimeout found
                delay(10)
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        }
        val (resType, resPayload) = ServiceWorkerCodecRegistry.encodePayload(W3Res("pong-frag"))
        worker.dispatchIncomingEnvelope(
            client.clientId,
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_RESPONSE,
                correlationId = outgoingReq.correlationId,
                clientId = client.clientId,
                typeId = resType,
                payload = resPayload
            )
        )
        val fragRes = withTimeout(3_000L) { requestDeferred.await() }
        expect(fragRes.output).toBe("pong-frag")

        // ServiceWorkerClient.send & request<R> (success + timeout + disconnected)
        client.send(W3Msg("cli-direct"))
        val cliReqDeferred = CompletableDeferred<W3Res>()
        worker.workerScopeForTestsLaunch {
            try {
                val r = client.request<W3Res>(W3Req("cli-req"), timeoutMs = 3_000L)
                cliReqDeferred.complete(r)
            } catch (t: Throwable) {
                cliReqDeferred.completeExceptionally(t)
            }
        }
        val outCliReq = withTimeout(3_000L) {
            while (true) {
                val found = runtime.snapshotSentToClient().lastOrNull {
                    it.kind == ServiceWorkerEnvelope.KIND_REQUEST && it.targetFragmentId == null
                }
                if (found != null) return@withTimeout found
                delay(10)
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        }
        worker.dispatchIncomingEnvelope(
            client.clientId,
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_RESPONSE,
                correlationId = outCliReq.correlationId,
                clientId = client.clientId,
                typeId = resType,
                payload = resPayload
            )
        )
        expect(withTimeout(3_000L) { cliReqDeferred.await() }.output).toBe("pong-frag")

        // Client timeout branch
        var cliTimedOut = false
        try {
            client.request(W3Req("will-timeout"), W3Res::class, timeoutMs = 30L)
        } catch (_: ServiceWorkerIpcException) {
            cliTimedOut = true
        }
        expect(cliTimedOut).toBe(true)

        // closeFragment<F>()
        worker.closeFragment<Wave3TargetFragment>()
        expect(runtime.closeRequests.any { it.first == "w3.target" }).toBe(true)

        // failAllPending on disconnect
        client.disconnect()
        var cliDisconnectedThrew = false
        try {
            client.send(W3Msg("after-disconnect"))
        } catch (_: ServiceWorkerIpcException) {
            cliDisconnectedThrew = true
        }
        expect(cliDisconnectedThrew).toBe(true)

        dMsg1.dispose()
        dReq1.dispose()
        dReq2.dispose()
    }
}

private fun ServiceWorker.workerScopeForTestsLaunch(block: suspend () -> Unit) {
    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { block() }
}

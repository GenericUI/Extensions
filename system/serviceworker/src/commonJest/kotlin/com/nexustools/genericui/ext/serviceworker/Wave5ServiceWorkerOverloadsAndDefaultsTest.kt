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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.reflect.KClass

private class W5FragPrimary : Fragment()
private class W5FragUnmounted : Fragment()

private data class W5SwMsg(val text: String)
private data class W5SwReq(val q: String)
private data class W5SwRes(val a: String)

private object W5SwMsgCodec : ServiceWorkerMessageCodec<W5SwMsg> {
    override val typeId: String = "w5.sw.Msg"
    override val messageClass: KClass<W5SwMsg> = W5SwMsg::class
    override fun encode(value: W5SwMsg): BinaryValue = BinaryValue.ofObject(mapOf("text" to BinaryValue.ofString(value.text)))
    override fun decode(value: BinaryValue): W5SwMsg = W5SwMsg(value["text"]?.asString("") ?: "")
}

private object W5SwReqCodec : ServiceWorkerMessageCodec<W5SwReq> {
    override val typeId: String = "w5.sw.Req"
    override val messageClass: KClass<W5SwReq> = W5SwReq::class
    override fun encode(value: W5SwReq): BinaryValue = BinaryValue.ofObject(mapOf("q" to BinaryValue.ofString(value.q)))
    override fun decode(value: BinaryValue): W5SwReq = W5SwReq(value["q"]?.asString("") ?: "")
}

private object W5SwResCodec : ServiceWorkerMessageCodec<W5SwRes> {
    override val typeId: String = "w5.sw.Res"
    override val messageClass: KClass<W5SwRes> = W5SwRes::class
    override fun encode(value: W5SwRes): BinaryValue = BinaryValue.ofObject(mapOf("a" to BinaryValue.ofString(value.a)))
    override fun decode(value: BinaryValue): W5SwRes = W5SwRes(value["a"]?.asString("") ?: "")
}

private class W5MinimalPlatformRuntime(
    override val isSupported: Boolean = false,
    override val supportsAutostart: Boolean = false
) : ServiceWorkerPlatformRuntime {
    override val supportsMultipleWindows: Boolean = false
    override val supportsFragmentLaunch: Boolean = false
    override val supportsDialogFragments: Boolean = false
    override val supportsSystemTray: Boolean = false
    override val supportsOngoingNotification: Boolean = false
    override fun configure(options: ServiceWorkerOptions) {}
    override fun isClientConnected(): Boolean = false
    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean = false
    override suspend fun disconnectClient() {}
    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean = false
}

private class W5InMemoryHostRuntime : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {
    override val isSupported: Boolean = true
    override val backendName: String = BackendTarget.Swing.displayName
    override val supportsMultipleWindows: Boolean = true
    override val supportsFragmentLaunch: Boolean = true
    override val supportsDialogFragments: Boolean = true
    override val supportsSystemTray: Boolean = false
    override val supportsOngoingNotification: Boolean = false
    override val supportsAutostart: Boolean = true

    var worker: ServiceWorker? = null
    var connected: Boolean = false
    var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    var forwardRequestsToClient: Boolean = true
    var connectionChanged: ((Boolean) -> Unit)? = null
    val sentToClient = ArrayList<ServiceWorkerEnvelope>()
    val closeRequests = ArrayList<Pair<String, String?>>()
    private val envLock = AtomicBoolean(false)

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
        incomingToClient = onIncomingEnvelope
        connectionChanged = onConnectionChanged
        if (worker == null) ensureBackgroundStarted(options, ServiceWorkerExtension.resolvedWorkerFactory())
        val active = worker ?: return false
        connected = true
        active.dispatchClientConnected("w5-cli-1")
        onConnectionChanged(true)
        return true
    }

    override suspend fun disconnectClient() {
        if (connected) {
            connected = false
            connectionChanged?.invoke(false)
            worker?.dispatchClientDisconnected("w5-cli-1")
        }
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected) return false
        worker?.dispatchIncomingEnvelope("w5-cli-1", envelope.copy(clientId = "w5-cli-1"))
        return true
    }

    override fun updateNotification(title: String, text: String, subText: String?, icon: ResourceID?, actions: List<ServiceWorkerNotificationAction>) {}
    override fun updateTray(iconPathOrUrl: String?, iconResource: ResourceID?, tooltip: String?, badgeText: String?, menu: ContextMenu?, onClick: (() -> Unit)?, macosIconPathOrUrl: String?) {}
    override fun openMainWindow(route: String?) {}
    override fun closeMainWindow() {}

    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) {
        if (connected) {
            val mountPayload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload(
                fragmentId = request.fragmentId,
                instanceId = "w5-inst-1",
                route = request.route
            )
            worker?.dispatchIncomingEnvelope(
                "w5-cli-1",
                ServiceWorkerEnvelope(
                    kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                    clientId = "w5-cli-1",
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
        if (!connected) return false
        while (!envLock.compareAndSet(expectedValue = false, newValue = true)) {}
        try {
            sentToClient.add(envelope)
        } finally {
            envLock.store(false)
        }
        if (forwardRequestsToClient || envelope.kind != ServiceWorkerEnvelope.KIND_REQUEST) {
            incomingToClient?.invoke(envelope)
        }
        return true
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int =
        if (sendToClient("w5-cli-1", envelope)) 1 else 0

    fun snapshotSent(): List<ServiceWorkerEnvelope> {
        while (!envLock.compareAndSet(expectedValue = false, newValue = true)) {}
        return try {
            sentToClient.toList()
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
        forwardRequestsToClient = true
        connectionChanged = null
        closeRequests.clear()
        while (!envLock.compareAndSet(expectedValue = false, newValue = true)) {}
        try {
            sentToClient.clear()
        } finally {
            envLock.store(false)
        }
    }
}

private class W5OverloadModule : ServiceWorkerModule {
    override val moduleId: String = "w5.overload.module"
    val attachedDeferred = CompletableDeferred<ServiceWorkerModuleContext>()
    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        if (!attachedDeferred.isCompleted) {
            attachedDeferred.complete(context)
        }
    }
}

@JestSuite
val wave5ServiceWorkerOverloadsAndDefaultsSuite: JestSuiteNode = jestSuite("Wave5ServiceWorkerOverloadsAndDefaultsTest") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.unregister("w5.overload.module")
        ServiceWorkerCodecRegistry.clearCustomCodecs()
        ServiceWorkerCodecRegistry.register(W5SwMsgCodec)
        ServiceWorkerCodecRegistry.register(W5SwReqCodec)
        ServiceWorkerCodecRegistry.register(W5SwResCodec)
        FragmentRegistry.registerMetadata(
            W5FragPrimary::class,
            FragmentMetadata(fragmentId = "w5.frag.primary", route = "/w5/primary", multipleWindows = true)
        )
        FragmentRegistry.registerNoArg(W5FragPrimary::class) { W5FragPrimary() }
        FragmentRegistry.registerMetadata(
            W5FragUnmounted::class,
            FragmentMetadata(fragmentId = "w5.frag.unmounted", route = "/w5/unmounted")
        )
        FragmentRegistry.registerNoArg(W5FragUnmounted::class) { W5FragUnmounted() }
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.unregister("w5.overload.module")
        ServiceWorkerCodecRegistry.clearCustomCodecs()
        FragmentRegistry.unregister(W5FragPrimary::class)
        FragmentRegistry.unregister(W5FragUnmounted::class)
    }

    it("covers ServiceWorkerPlatformRuntime DefaultImpls and ServiceWorkerExtension unsupported/autostart error guards", timeoutMs = 15_000L) {
        val minRt = W5MinimalPlatformRuntime(isSupported = false, supportsAutostart = false)
        expect(minRt.prepareDesktopMainLaunch(emptyArray(), ServiceWorkerOptions(), "app")).toBe(true)
        expect(minRt.runDesktopWorkerMain(emptyArray(), ServiceWorkerOptions(), { object : ServiceWorker() {} }, {}, {}, {}, "app")).toEqual(0)
        expect(minRt.ensureBackgroundStarted(ServiceWorkerOptions(), null)).toBe(false)
        expect(minRt.isAutostartEnabled(ServiceWorkerOptions())).toBe(false)
        expect(minRt.setAutostartEnabled(ServiceWorkerOptions(), true)).toBe(false)
        minRt.openMainWindowFromHost(ServiceWorkerOptions(), "/")
        minRt.closeMainWindowFromHost(ServiceWorkerOptions())
        minRt.onMainAppShutdown()
        expect(minRt.currentBackendTarget()).toBeNull()
        expect(minRt.activeWorker()).toBeNull()
        minRt.resetForTests()

        ServiceWorkerExtension.installRuntimeOverrideForTests(minRt)
        ServiceWorkerExtension.registerWorkerFactory { object : ServiceWorker() {} }
        expect(ServiceWorkerExtension.hasRegisteredWorkerFactory()).toBe(false)

        var runUnsupportedThrew = false
        try {
            ServiceWorkerExtension.runDesktopWorkerMain(emptyArray(), {}, {}, {}, { object : ServiceWorker() {} })
        } catch (_: ServiceWorkerUnsupportedException) {
            runUnsupportedThrew = true
        }
        expect(runUnsupportedThrew).toBe(true)

        var autostartUnsupportedThrew = false
        try {
            ServiceWorkerExtension.setAutostartEnabled(true)
        } catch (_: ServiceWorkerAutostartUnsupportedException) {
            autostartUnsupportedThrew = true
        }
        expect(autostartUnsupportedThrew).toBe(true)

        val tryFail = ServiceWorkerExtension.channel.tryRequest<W5SwRes>(W5SwReq("x"))
        expect(tryFail.isFailure).toBe(true)

        val hostRt = W5InMemoryHostRuntime()
        ServiceWorkerExtension.installRuntimeOverrideForTests(hostRt)
        var autostartFalseThrew = false
        try {
            ServiceWorkerExtension.setAutostartEnabled(true)
        } catch (_: ServiceWorkerAutostartUnsupportedException) {
            autostartFalseThrew = true
        }
        expect(autostartFalseThrew).toBe(true)
    }

    it("covers ServiceWorker, ServiceWorkerModuleContext, ServiceWorkerFragmentHandle, and ServiceWorkerChannel default-arg overloads", timeoutMs = 15_000L) {
        val rt = W5InMemoryHostRuntime()
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
        val mod = W5OverloadModule()
        ServiceWorkerModuleRegistry.register(mod)

        val worker = object : ServiceWorker() {
            override fun onStart() {
                onRequest<W5SwReq> { _, req, reply ->
                    reply.send(W5SwRes("ok:${req.q}"))
                }
            }
        }
        ServiceWorkerExtension.registerWorkerFactory { worker }
        expect(ServiceWorkerExtension.ensureStarted()).toBe(true)
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)

        // Exercise ServiceWorker startFragment & startFragmentAndAwait default-arg overloads
        worker.startFragment(W5FragPrimary::class)
        worker.startFragment(W5FragPrimary::class, "k" to "v")
        val h1 = worker.startFragmentAndAwait(W5FragPrimary::class)
        val h2 = worker.startFragmentAndAwait<W5FragPrimary>()
        expect(h1.fragmentId).toEqual("w5.frag.primary")
        expect(h2.fragmentId).toEqual("w5.frag.primary")

        // Exercise ServiceWorkerFragmentHandle send, request overloads, and close()
        h1.send(W5SwMsg("handle-msg"))
        rt.forwardRequestsToClient = false
        val reqDef = CompletableDeferred<W5SwRes>()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                reqDef.complete(h1.request(W5SwReq("h-req"), W5SwRes::class))
            } catch (t: Throwable) {
                reqDef.completeExceptionally(t)
            }
        }
        val outReq = withTimeout(3_000L) {
            while (true) {
                val found = rt.snapshotSent().lastOrNull { it.kind == ServiceWorkerEnvelope.KIND_REQUEST && it.targetFragmentId == "w5.frag.primary" }
                if (found != null) return@withTimeout found
                delay(10)
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        }
        val (resType, resPayload) = ServiceWorkerCodecRegistry.encodePayload(W5SwRes("h-pong"))
        worker.dispatchIncomingEnvelope(
            h1.client.clientId,
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_RESPONSE,
                correlationId = outReq.correlationId,
                clientId = h1.client.clientId,
                typeId = resType,
                payload = resPayload
            )
        )
        expect(withTimeout(3_000L) { reqDef.await() }.a).toEqual("h-pong")
        rt.forwardRequestsToClient = true

        // Exercise requestFromFragment with launchIfNeeded=false throwing
        var noLaunchThrew = false
        try {
            worker.requestFromFragment(W5FragUnmounted::class, W5SwReq("none"), W5SwRes::class, launchIfNeeded = false)
        } catch (_: ServiceWorkerIpcException) {
            noLaunchThrew = true
        }
        expect(noLaunchThrew).toBe(true)

        // Exercise ModuleContext startFragment / startFragmentAndAwait / sendToClient
        val mCtx = withTimeout(3_000L) { mod.attachedDeferred.await() }
        mCtx.startFragment(W5FragPrimary::class)
        mCtx.startFragment<W5FragPrimary>(args = FragmentBundle.of("arg" to 1))
        val mh1 = mCtx.startFragmentAndAwait(W5FragPrimary::class)
        val mh2 = mCtx.startFragmentAndAwait<W5FragPrimary>()
        expect(mh1.fragmentId).toEqual("w5.frag.primary")
        expect(mh2.fragmentId).toEqual("w5.frag.primary")
        expect(mCtx.sendToClient("missing-client", W5SwMsg("x"))).toBe(false)

        // Exercise ServiceWorkerChannel tryRequest success & request(default timeout)
        val chRes = ServiceWorkerExtension.channel.tryRequest<W5SwRes>(W5SwReq("ping"))
        expect(chRes.getOrNull()?.a).toEqual("ok:ping")
        val chDirect = ServiceWorkerExtension.channel.request(W5SwReq("ping2"), W5SwRes::class)
        expect(chDirect.a).toEqual("ok:ping2")

        h1.close()
        expect(
            rt.snapshotSent().any {
                it.typeId == ServiceWorkerEnvelope.CONTROL_CLOSE_FRAGMENT && it.targetFragmentId == "w5.frag.primary"
            }
        ).toBe(true)
        worker.closeFragment<W5FragPrimary>()
        expect(rt.closeRequests.any { it.first == "w5.frag.primary" }).toBe(true)
        ServiceWorkerExtension.channel.disconnect()
    }
}

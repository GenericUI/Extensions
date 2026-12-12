@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentMetadata
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.exception.FragmentMultipleWindowsUnsupportedException
import com.nexustools.genericui.exception.FragmentNotRegisteredException
import com.nexustools.genericui.exception.MultipleWindowsUnsupportedException
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean

private class W11SwTargetFrag : Fragment() {
    init {
        routeKey = "/w11-target"
    }
}

private class W11SwDialogFrag : Fragment() {
    init {
        routeKey = "/w11-dlg"
    }
}

private class W11SwSingleFrag : Fragment() {
    init {
        routeKey = "/w11-single"
    }
}

private class W11SwUnregisteredFrag : Fragment()

private class W11SwWorker : ServiceWorker()

private class W11SwModule(
    override val moduleId: String
) : ServiceWorkerModule {
    var attachCtx: ServiceWorkerModuleContext? = null
    var lastDirectOk: Boolean? = null
    var lastDirectMissingOk: Boolean? = null
    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        attachCtx = context
        context.onMessage<String> { _, _ -> }
        context.onRequest<String> { _, req, reply ->
            reply.send("raw:$req")
        }
        context.onRequest<Int, String> { _, num ->
            if (num < 0) throw IllegalStateException("neg:$num")
            "num:$num"
        }
    }
}

private class W11SwRuntime(
    override val isSupported: Boolean = true,
    override val supportsMultipleWindows: Boolean = true,
    override val supportsFragmentLaunch: Boolean = true,
    override val supportsDialogFragments: Boolean = true,
    override val supportsSystemTray: Boolean = true,
    override val supportsOngoingNotification: Boolean = true,
    override val supportsAutostart: Boolean = true
) : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {
    override val backendName: String = BackendTarget.Swing.displayName

    @Volatile var connected = false
    @Volatile var allowConnect = true
    @Volatile var allowSend = true
    @Volatile var allowSendToClient = true
    @Volatile var worker: ServiceWorker? = null
    @Volatile var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    @Volatile var connectionChanged: ((Boolean) -> Unit)? = null

    val launched = mutableListOf<ServiceWorkerFragmentLaunchRequest>()
    val closed = mutableListOf<Pair<String, String?>>()
    val sentEnvelopes = mutableListOf<ServiceWorkerEnvelope>()
    val openedRoutes = mutableListOf<String?>()
    var closeMainCount = 0
    var stopSelfCount = 0
    var exitCount = 0
    var lastExitCode = -1
    var autostartState = false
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
        if (!allowConnect || !isSupported) {
            onConnectionChanged(false)
            return false
        }
        connected = true
        worker?.dispatchClientConnected("w11-cli")
        onConnectionChanged(true)
        return true
    }

    override suspend fun disconnectClient() {
        if (connected) {
            connected = false
            connectionChanged?.invoke(false)
            worker?.dispatchClientDisconnected("w11-cli")
        }
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected || !allowSend) return false
        worker?.dispatchIncomingEnvelope("w11-cli", envelope.copy(clientId = "w11-cli"))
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

    override fun openMainWindow(route: String?) { openedRoutes.add(route) }
    override fun closeMainWindow() { closeMainCount++ }
    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) { launched.add(request) }
    override fun requestCloseFragment(fragmentId: String, instanceId: String?) { closed.add(fragmentId to instanceId) }
    override fun stopSelf() { stopSelfCount++ }
    override fun exitApplication(exitCode: Int) { exitCount++; lastExitCode = exitCode }
    override fun isAutostartEnabled(): Boolean = autostartState
    override fun setAutostartEnabled(enabled: Boolean): Boolean {
        autostartState = enabled
        return true
    }

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected || !allowSendToClient) return false
        while (!envLock.compareAndSet(expectedValue = false, newValue = true)) {}
        try { sentEnvelopes.add(envelope) } finally { envLock.store(false) }
        incomingToClient?.invoke(envelope)
        return true
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int {
        if (!connected || !allowSendToClient) return 0
        incomingToClient?.invoke(envelope)
        return 1
    }

    override fun disconnectClient(clientId: String) {}
    override fun resetForTests() {
        worker?.performStop()
        worker = null
        connected = false
    }
}

@JestSuite
val wave11ServiceWorkerCoreChannelModuleSuite: JestSuiteNode = jestSuite("Wave11ServiceWorkerCoreChannelModule") {

    beforeEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
        FragmentRegistry.registerMetadata(W11SwTargetFrag::class, FragmentMetadata(fragmentId = "w11.target", route = "/w11-target", multipleWindows = true))
        FragmentRegistry.registerNoArg(W11SwTargetFrag::class) { W11SwTargetFrag() }
        FragmentRegistry.registerMetadata(W11SwDialogFrag::class, FragmentMetadata(fragmentId = "w11.dlg", route = "/w11-dlg", dialog = true, multipleWindows = false))
        FragmentRegistry.registerNoArg(W11SwDialogFrag::class) { W11SwDialogFrag() }
        FragmentRegistry.registerMetadata(W11SwSingleFrag::class, FragmentMetadata(fragmentId = "w11.single", route = "/w11-single", multipleWindows = false))
        FragmentRegistry.registerNoArg(W11SwSingleFrag::class) { W11SwSingleFrag() }
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
    }

    it("covers ServiceWorker reified fragment overloads, queued/timeout/error requestFromFragment, closeFragment eviction, and stopSelf/exitApplication", timeoutMs = 15_000L) {
        val rt = W11SwRuntime()
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
        val worker = W11SwWorker()
        rt.worker = worker
        val opts = ServiceWorkerOptions(appId = "com.w11.sw", appName = "W11")
        worker.attachAndStart(rt, opts)

        val channel = ServiceWorkerChannel({ rt }, { opts })
        expect(channel.connect()).toBe(true)

        // 1. Reified startFragment overloads (FragmentBundle + Pair args)
        worker.startFragment<W11SwTargetFrag>(args = FragmentBundle.of("k" to "v"))
        worker.startFragment(W11SwTargetFrag::class, "p1" to 1, "p2" to "two")
        worker.startFragment<W11SwTargetFrag>("p3" to true)
        expect(rt.launched.size).toBe(3)

        // 2. startFragmentAndAwait timeout when nothing mounts
        var timedOutAwait = false
        try {
            worker.startFragmentAndAwait<W11SwTargetFrag>(timeoutMs = 30L)
        } catch (_: ServiceWorkerIpcException) {
            timedOutAwait = true
        }
        expect(timedOutAwait).toBe(true)

        // 3. Enqueue pending requests when not mounted, then closeFragment<F>() evicts queue
        worker.sendToFragment<W11SwTargetFrag>("queued-msg-1")
        // Request without mount when launchIfNeeded = false throws immediately
        var noLaunchErr = false
        try {
            worker.requestFromFragment<W11SwTargetFrag, String>("hello", launchIfNeeded = false)
        } catch (_: ServiceWorkerIpcException) {
            noLaunchErr = true
        }
        expect(noLaunchErr).toBe(true)

        worker.closeFragment<W11SwTargetFrag>()
        expect(rt.closed.last().first).toEqual("w11.target")
        expect(worker.isFragmentActive<W11SwTargetFrag>()).toBe(false)

        // 4. Mount two instances and test startFragmentAndAwait reuse + requestFromFragment KIND_RESPONSE_ERR + timeout + sendToClient failure + unmount
        val mountPayload1 = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("w11.target", "inst-a", "/w11-target")
        val mountPayload2 = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("w11.target", "inst-b", "/w11-target")
        worker.dispatchIncomingEnvelope(
            "w11-cli",
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w11-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = mountPayload1)
        )
        worker.dispatchIncomingEnvelope(
            "w11-cli",
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w11-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = mountPayload2)
        )
        expect(worker.isFragmentActive<W11SwTargetFrag>()).toBe(true)

        val existingHandle = worker.startFragmentAndAwait<W11SwTargetFrag>(openAdditionalWindow = false)
        expect(existingHandle.fragmentId).toEqual("w11.target")

        // Handler on channel returns error for "err" and ignores "hang"
        val dispReq = channel.onRequestForFragment("w11.target", String::class) { payload, reply ->
            when (payload) {
                "err" -> reply.fail("boom-frag")
                "ok" -> reply.send("pong-frag")
                else -> {}
            }
        }
        expect(worker.requestFromFragment<W11SwTargetFrag, String>("ok")).toEqual("pong-frag")

        var fragErr = ""
        try {
            worker.requestFromFragment(W11SwTargetFrag::class, "err", String::class)
        } catch (e: ServiceWorkerIpcException) {
            fragErr = e.message.orEmpty()
        }
        expect(fragErr.contains("boom-frag")).toBe(true)

        var fragTimeout = false
        try {
            worker.requestFromFragment<W11SwTargetFrag, String>("hang", timeoutMs = 40L)
        } catch (_: ServiceWorkerIpcException) {
            fragTimeout = true
        }
        expect(fragTimeout).toBe(true)

        // sendToClient returns false when handle is active
        rt.allowSendToClient = false
        var deliverErr = false
        try {
            worker.requestFromFragment<W11SwTargetFrag, String>("ok")
        } catch (_: ServiceWorkerIpcException) {
            deliverErr = true
        } finally {
            rt.allowSendToClient = true
        }
        expect(deliverErr).toBe(true)
        dispReq.dispose()

        // Unmount single instance then all instances
        val unmountA = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("w11.target", "inst-a", "/w11-target")
        worker.dispatchIncomingEnvelope(
            "w11-cli",
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w11-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_UNMOUNTED, payload = unmountA)
        )
        expect(worker.activeFragments(W11SwTargetFrag::class).size).toBe(1)
        val unmountAll = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("w11.target", "", "/w11-target")
        worker.dispatchIncomingEnvelope(
            "w11-cli",
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w11-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_UNMOUNTED, payload = unmountAll)
        )
        expect(worker.isFragmentActive<W11SwTargetFrag>()).toBe(false)

        // 5. Validation failures for unregistered, multi-window unsupported, dialog unsupported
        var unreg = false
        try { worker.startFragment<W11SwUnregisteredFrag>() } catch (_: FragmentNotRegisteredException) { unreg = true }
        expect(unreg).toBe(true)

        var fragMulti = false
        try { worker.startFragment<W11SwSingleFrag>(openAdditionalWindow = true) } catch (_: FragmentMultipleWindowsUnsupportedException) { fragMulti = true }
        expect(fragMulti).toBe(true)

        val limitedRt = W11SwRuntime(supportsMultipleWindows = false, supportsDialogFragments = false, supportsAutostart = false)
        val limitedWorker = W11SwWorker().also { it.attachAndStart(limitedRt, opts) }
        expect(limitedWorker.isAutostartEnabled()).toBe(false)
        var multiUnsupported = false
        try { limitedWorker.startFragment<W11SwTargetFrag>(openAdditionalWindow = true) } catch (_: MultipleWindowsUnsupportedException) { multiUnsupported = true }
        expect(multiUnsupported).toBe(true)
        var dlgUnsupported = false
        try { limitedWorker.startFragment<W11SwDialogFrag>() } catch (_: UnsupportedBackendCapabilityException) { dlgUnsupported = true }
        expect(dlgUnsupported).toBe(true)
        limitedWorker.performStop()

        // 6. stopSelf & exitApplication
        worker.stopSelf()
        expect(rt.stopSelfCount).toBe(1)
        worker.exitApplication(42)
        expect(rt.exitCount).toBe(1)
        expect(rt.lastExitCode).toBe(42)
    }

    it("covers ServiceWorkerModuleContext overloads and ServiceWorkerChannel request/tryRequest/control error branches", timeoutMs = 15_000L) {
        val mod = W11SwModule("w11.mod")
        ServiceWorkerModuleRegistry.register(mod)

        val rt = W11SwRuntime()
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
        val worker = W11SwWorker()
        rt.worker = worker
        val opts = ServiceWorkerOptions(appId = "com.w11.mod", appName = "W11Mod")
        worker.attachAndStart(rt, opts)

        val channel = ServiceWorkerChannel({ rt }, { opts })
        expect(channel.connect()).toBe(true)

        withTimeout(3_000L) {
            while (mod.attachCtx == null) delay(10L)
        }
        val ctx = mod.attachCtx!!
        expect(ctx.backendName).toEqual(BackendTarget.Swing.displayName)
        expect(ctx.backendTarget).toEqual(BackendTarget.Swing)
        expect(ctx.options.appId).toEqual("com.w11.mod")
        expect(ctx.isRunning).toBe(true)
        expect(ctx.supportsMultipleWindows).toBe(true)
        expect(ctx.supportsFragmentLaunch).toBe(true)
        expect(ctx.supportsDialogFragments).toBe(true)
        expect(ctx.supportsSystemTray).toBe(true)
        expect(ctx.supportsOngoingNotification).toBe(true)
        expect(ctx.supportsAutostart).toBe(true)
        expect(ctx.connectedClients.size).toBe(1)

        // ModuleContext request/reply + exception -> reply.fail
        expect(channel.request<String>("abc")).toEqual("raw:abc")
        expect(channel.request<String>(7)).toEqual("num:7")
        val negRes = channel.tryRequest<String>(-3)
        expect(negRes.isFailure).toBe(true)

        // ModuleContext sendToClient & startFragment<F> & openMainWindow/closeMainWindow
        expect(ctx.sendToClient("w11-cli", "hi")).toBe(true)
        expect(ctx.sendToClient("missing-cli", "hi")).toBe(false)
        ctx.openMainWindow("/w11-mod")
        ctx.closeMainWindow()
        ctx.startFragment<W11SwTargetFrag>()
        expect(rt.openedRoutes.last()).toEqual("/w11-mod")
        expect(rt.closeMainCount).toBe(1)
        expect(rt.launched.any { it.fragmentId == "w11.target" }).toBe(true)

        // Channel sendControlAsync & handleIncomingEnvelope control packets & KIND_BYE
        channel.sendControlAsync(ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW, BinaryValue.ofString("/w11-ctrl"))
        rt.incomingToClient?.invoke(
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW, payload = BinaryValue.ofString("/r"))
        )
        rt.incomingToClient?.invoke(
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_CLOSE_MAIN_WINDOW, payload = BinaryValue.Null)
        )
        rt.incomingToClient?.invoke(
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_EXIT_APP, payload = BinaryValue.Null)
        )
        // Missing handler and throwing handler on channel KIND_REQUEST
        val noHandlerEnv = ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_REQUEST, correlationId = 901L, typeId = "unknown.Type")
        rt.incomingToClient?.invoke(noHandlerEnv)
        val chReqDisp = channel.onRequest<String> { _, _ -> throw IllegalStateException("ch-boom") }
        rt.incomingToClient?.invoke(
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_REQUEST, correlationId = 902L, typeId = "kotlin.String", payload = BinaryValue.ofString("x"))
        )
        delay(30L)
        chReqDisp.dispose()

        // KIND_BYE disconnects and fails pending requests
        var disconnectEvt = false
        val connDisp = channel.onConnectionStateChanged { connected -> if (!connected) disconnectEvt = true }
        rt.incomingToClient?.invoke(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_BYE))
        expect(disconnectEvt).toBe(true)
        connDisp.dispose()

        // Channel unsupported + connect failure + send failure + timeout
        val unsupportedRt = W11SwRuntime(isSupported = false)
        val unsupportedCh = ServiceWorkerChannel({ unsupportedRt }, { opts })
        expect(unsupportedCh.connect()).toBe(false)
        expect(unsupportedCh.tryRequest<String>("x").isFailure).toBe(true)

        val failConnectRt = W11SwRuntime(isSupported = true).apply { allowConnect = false }
        val failConnectCh = ServiceWorkerChannel({ failConnectRt }, { opts })
        var connFailed = false
        try { failConnectCh.request<String>("x") } catch (_: ServiceWorkerIpcException) { connFailed = true }
        expect(connFailed).toBe(true)

        rt.allowSend = false
        var sendFailed = false
        try { channel.request<String>("x") } catch (_: ServiceWorkerIpcException) { sendFailed = true }
        expect(sendFailed).toBe(true)
        rt.allowSend = true

        // Timeout on channel request (clear registered module so it does not reply to "ping")
        ServiceWorkerModuleRegistry.clearForTesting()
        val quietWorker = W11SwWorker()
        val quietRt = W11SwRuntime().apply { this.worker = quietWorker }
        quietWorker.attachAndStart(quietRt, opts)
        val quietCh = ServiceWorkerChannel({ quietRt }, { opts })
        expect(quietCh.connect()).toBe(true)
        quietWorker.onRequest<String> { _, _, _ -> }
        val timeoutRes = quietCh.tryRequest<String>("ping", timeoutMs = 40L)
        expect(timeoutRes.isFailure).toBe(true)
        quietWorker.performStop()
        ServiceWorkerModuleRegistry.clearForTesting()
    }
}

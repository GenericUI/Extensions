@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.resources.ResourceID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.atomics.AtomicBoolean
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class QueueTargetFragment : Fragment()
private class OtherFragment : Fragment()
private data class QueuedCmd(val seq: Int, val name: String)
private data class StatusUpdate(val label: String)
private data class FragCalcReq(val a: Int, val b: Int)
private data class FragCalcResp(val product: Int)
private class QueueWorker : ServiceWorker() {
    private val lock = AtomicBoolean(false)
    val connectedHandles = mutableListOf<ServiceWorkerFragmentHandle>()
    val disconnectedHandles = mutableListOf<ServiceWorkerFragmentHandle>()
    val receivedFromTarget = mutableListOf<Pair<String, StatusUpdate>>()

    override fun onStart() {
        onFragmentMessage<QueueTargetFragment, StatusUpdate> { handle, msg ->
            withLock {
                receivedFromTarget.add(handle.instanceId to msg)
            }
        }
        onFragmentRequest<QueueTargetFragment, FragCalcReq, FragCalcResp> { _, req ->
            FragCalcResp(req.a * req.b)
        }
    }

    override fun onFragmentConnected(handle: ServiceWorkerFragmentHandle) {
        withLock { connectedHandles.add(handle) }
    }

    override fun onFragmentDisconnected(handle: ServiceWorkerFragmentHandle) {
        withLock { disconnectedHandles.add(handle) }
    }

    fun snapshotConnected(): List<ServiceWorkerFragmentHandle> = withLock { connectedHandles.toList() }
    fun snapshotDisconnected(): List<ServiceWorkerFragmentHandle> = withLock { disconnectedHandles.toList() }
    fun snapshotMessages(): List<Pair<String, StatusUpdate>> = withLock { receivedFromTarget.toList() }

    private inline fun <T> withLock(block: () -> T): T {
        while (!lock.compareAndSet(expectedValue = false, newValue = true)) {
            // Spin briefly around in-memory test collections.
        }
        return try {
            block()
        } finally {
            lock.store(false)
        }
    }
}
private class RecordingRuntimeHost : ServiceWorkerRuntimeHost {
    private val lock = AtomicBoolean(false)
    val launchRequests = mutableListOf<ServiceWorkerFragmentLaunchRequest>()
    val closeRequests = mutableListOf<Pair<String, String?>>()
    val sentEnvelopes = mutableListOf<ServiceWorkerEnvelope>()

    override val backendName: String = "Swing"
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

    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) {
        withLock { launchRequests.add(request) }
    }

    override fun requestCloseFragment(fragmentId: String, instanceId: String?) {
        withLock { closeRequests.add(fragmentId to instanceId) }
    }

    override fun stopSelf() {}
    override fun exitApplication(exitCode: Int) {}
    override fun isAutostartEnabled(): Boolean = false
    override fun setAutostartEnabled(enabled: Boolean): Boolean = false

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        withLock { sentEnvelopes.add(envelope) }
        return true
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int {
        withLock { sentEnvelopes.add(envelope) }
        return 1
    }

    override fun disconnectClient(clientId: String) {}

    fun snapshotLaunches(): List<ServiceWorkerFragmentLaunchRequest> = withLock { launchRequests.toList() }
    fun snapshotCloses(): List<Pair<String, String?>> = withLock { closeRequests.toList() }
    fun snapshotSent(): List<ServiceWorkerEnvelope> = withLock { sentEnvelopes.toList() }

    private inline fun <T> withLock(block: () -> T): T {
        while (!lock.compareAndSet(expectedValue = false, newValue = true)) {
            // Spin briefly around in-memory test collections.
        }
        return try {
            block()
        } finally {
            lock.store(false)
        }
    }
}
private fun registerCodecs() {
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<QueuedCmd> {
        override val typeId = "test.q.QueuedCmd"
        override val messageClass = QueuedCmd::class
        override fun encode(value: QueuedCmd) = BinaryValue.ofObject(
            mapOf(
                "seq" to BinaryValue.ofInt(value.seq),
                "name" to BinaryValue.ofString(value.name)
            )
        )
        override fun decode(element: BinaryValue) = QueuedCmd(
            seq = element.mapEntries["seq"]?.asInt() ?: 0,
            name = element.mapEntries["name"]?.asString().orEmpty()
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<StatusUpdate> {
        override val typeId = "test.q.StatusUpdate"
        override val messageClass = StatusUpdate::class
        override fun encode(value: StatusUpdate) = BinaryValue.ofObject(
            mapOf("label" to BinaryValue.ofString(value.label))
        )
        override fun decode(element: BinaryValue) = StatusUpdate(
            label = element.mapEntries["label"]?.asString().orEmpty()
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<FragCalcReq> {
        override val typeId = "test.q.FragCalcReq"
        override val messageClass = FragCalcReq::class
        override fun encode(value: FragCalcReq) = BinaryValue.ofObject(
            mapOf(
                "a" to BinaryValue.ofInt(value.a),
                "b" to BinaryValue.ofInt(value.b)
            )
        )
        override fun decode(element: BinaryValue) = FragCalcReq(
            a = element.mapEntries["a"]?.asInt() ?: 0,
            b = element.mapEntries["b"]?.asInt() ?: 0
        )
    })
    ServiceWorkerCodecRegistry.register(object : ServiceWorkerMessageCodec<FragCalcResp> {
        override val typeId = "test.q.FragCalcResp"
        override val messageClass = FragCalcResp::class
        override fun encode(value: FragCalcResp) = BinaryValue.ofObject(
            mapOf("product" to BinaryValue.ofInt(value.product))
        )
        override fun decode(element: BinaryValue) = FragCalcResp(
            product = element.mapEntries["product"]?.asInt() ?: 0
        )
    })
}
private fun registerFragments() {
    FragmentRegistry.register(QueueTargetFragment::class) { QueueTargetFragment() }
    FragmentRegistry.registerMetadata(
        fragmentClass = QueueTargetFragment::class,
        fragmentId = "com.test.QueueTarget",
        route = "/queue-target"
    )
    FragmentRegistry.register(OtherFragment::class) { OtherFragment() }
    FragmentRegistry.registerMetadata(
        fragmentClass = OtherFragment::class,
        fragmentId = "com.test.Other",
        route = "/other"
    )
}
private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
    withTimeout(timeoutMs) {
        while (!predicate()) {
            delay(10L)
        }
    }
}

@JestSuite
val serviceWorkerColdStartQueueAndIpcSuite: JestSuiteNode = jestSuite("ServiceWorkerColdStartQueueAndIpcTest") {
    val registeredTypeIds = listOf(
            "test.q.QueuedCmd",
            "test.q.StatusUpdate",
            "test.q.FragCalcReq",
            "test.q.FragCalcResp"
        )

    beforeEach {

        FragmentRegistry.clear()
        registerFragments()
        registerCodecs()

    }

    afterEach {

        registeredTypeIds.forEach { ServiceWorkerCodecRegistry.unregister(it) }
        FragmentRegistry.clear()

    }


    it("coldStartQueuesAndCoalescesLaunchThenFlushesStrictFifoAndSupportsRequests") {
        runDesktopBlockingTest {
                val host = RecordingRuntimeHost()
                val worker = QueueWorker()
                worker.attachAndStart(host, ServiceWorkerOptions(appId = "test.queue", appName = "QueueTest"))
                try {
                    var caughtFailure1: Throwable? = null
                    try {
                        worker.sendToFragment<QueueTargetFragment>(
                            message = QueuedCmd(0, "no-launch"),
                            launchIfNeeded = false
                        )
                    } catch (t: Throwable) {
                        caughtFailure1 = t
                    }
                    expect(caughtFailure1 is ServiceWorkerIpcException).toBe(true)
                    expect(host.snapshotLaunches().size).toEqual(0)

                    val launchArgs = FragmentBundle.of("tab" to "jobs")
                    worker.sendToFragment<QueueTargetFragment>(QueuedCmd(1, "first"), launchIfNeeded = true, launchArgs = launchArgs)
                    worker.sendToFragment<QueueTargetFragment>(QueuedCmd(2, "second"), launchIfNeeded = true)
                    worker.sendToFragment<QueueTargetFragment>(QueuedCmd(3, "third"), launchIfNeeded = true)

                    val coldReqDeferred = async {
                        worker.requestFromFragment<QueueTargetFragment, FragCalcResp>(
                            payload = FragCalcReq(6, 7),
                            timeoutMs = 5_000L,
                            launchIfNeeded = true
                        )
                    }

                    waitUntil { host.snapshotLaunches().size == 1 }
                    // Give the queued launch a moment to ensure extra launches do not fire before mount.
                    delay(50L)
                    expect(host.snapshotLaunches().size).toEqual(1)
                    val launch = host.snapshotLaunches().single()
                    expect(launch.fragmentId).toEqual("com.test.QueueTarget")
                    expect(launch.route).toEqual("/queue-target")
                    expect(launch.openAdditionalWindow).toBe(false)
                    expect(launch.clearTask).toBe(false)
                    expect(launch.bringToFront).toBe(true)
                    expect(launch.arguments?.getString("tab")).toEqual("jobs")
                    expect(host.snapshotSent().size).toEqual(0)
                    expect(worker.isFragmentActive<QueueTargetFragment>()).toBe(false)

                    worker.dispatchClientConnected("ui-1")
                    worker.dispatchIncomingEnvelope(
                        clientId = "ui-1",
                        envelope = ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                            correlationId = 0L,
                            clientId = "ui-1",
                            typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED,
                            payload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload(
                                fragmentId = "com.test.QueueTarget",
                                instanceId = "inst-q1",
                                route = "/queue-target"
                            ),
                            sourceFragmentId = "com.test.QueueTarget"
                        )
                    )

                    waitUntil { host.snapshotSent().size >= 4 && worker.snapshotConnected().size == 1 }
                    expect(worker.isFragmentActive<QueueTargetFragment>()).toBe(true)
                    expect(worker.isFragmentActive<OtherFragment>()).toBe(false)
                    expect(worker.activeFragments<QueueTargetFragment>().size).toEqual(1)

                    val delivered = host.snapshotSent()
                    val flushedMsgs = delivered.filter { it.typeId == "test.q.QueuedCmd" }
                    expect(flushedMsgs.size).toEqual(3)
                    val seqs = flushedMsgs.map { env ->
                        expect(env.targetFragmentId).toEqual("com.test.QueueTarget")
                        (ServiceWorkerCodecRegistry.decodePayload(env.typeId, env.payload) as QueuedCmd).seq
                    }
                    expect(seqs).toEqual(listOf(1, 2, 3))

                    val reqEnv = delivered.firstOrNull { it.typeId == "test.q.FragCalcReq" }
                    expect(reqEnv).toBeNotNull(); if (reqEnv == null) throw AssertionError("Expected reqEnv to be non-null")
                    expect(reqEnv.targetFragmentId).toEqual("com.test.QueueTarget")

                    val (_, respPayload) = ServiceWorkerCodecRegistry.encodePayload(FragCalcResp(42))
                    worker.dispatchIncomingEnvelope(
                        clientId = "ui-1",
                        envelope = ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_RESPONSE,
                            correlationId = reqEnv.correlationId,
                            clientId = "ui-1",
                            typeId = "test.q.FragCalcResp",
                            payload = respPayload,
                            sourceFragmentId = "com.test.QueueTarget"
                        )
                    )
                    expect(coldReqDeferred.await()).toEqual(FragCalcResp(42))

                    // Fragment -> Worker targeted message and request/reply
                    val (_, statusPayload) = ServiceWorkerCodecRegistry.encodePayload(StatusUpdate("synced"))
                    worker.dispatchIncomingEnvelope(
                        clientId = "ui-1",
                        envelope = ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                            correlationId = 0L,
                            clientId = "ui-1",
                            typeId = "test.q.StatusUpdate",
                            payload = statusPayload,
                            sourceFragmentId = "com.test.QueueTarget"
                        )
                    )
                    waitUntil { worker.snapshotMessages().size == 1 }
                    expect(worker.snapshotMessages().single()).toEqual("inst-q1" to StatusUpdate("synced"))

                    val (_, fragReqPayload) = ServiceWorkerCodecRegistry.encodePayload(FragCalcReq(8, 9))
                    worker.dispatchIncomingEnvelope(
                        clientId = "ui-1",
                        envelope = ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_REQUEST,
                            correlationId = 777L,
                            clientId = "ui-1",
                            typeId = "test.q.FragCalcReq",
                            payload = fragReqPayload,
                            sourceFragmentId = "com.test.QueueTarget"
                        )
                    )
                    waitUntil {
                        host.snapshotSent().any { it.correlationId == 777L && it.kind == ServiceWorkerEnvelope.KIND_RESPONSE }
                    }
                    val workerResp = host.snapshotSent().first { it.correlationId == 777L }
                    expect(ServiceWorkerCodecRegistry.decodePayload(workerResp.typeId, workerResp.payload)).toEqual(FragCalcResp(72))

                    // Unmount notifies onFragmentDisconnected
                    worker.dispatchIncomingEnvelope(
                        clientId = "ui-1",
                        envelope = ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                            correlationId = 0L,
                            clientId = "ui-1",
                            typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_UNMOUNTED,
                            payload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload(
                                fragmentId = "com.test.QueueTarget",
                                instanceId = "inst-q1",
                                route = "/queue-target"
                            ),
                            sourceFragmentId = "com.test.QueueTarget"
                        )
                    )
                    waitUntil { !worker.isFragmentActive<QueueTargetFragment>() }
                    expect(worker.snapshotDisconnected().size).toEqual(1)
                } finally {
                    worker.performStop()
                }
            }
    }


    it("startFragmentAndAwaitResolvesHandleAndCloseEmitsControlClose") {
        runDesktopBlockingTest {
                val host = RecordingRuntimeHost()
                val worker = QueueWorker()
                worker.attachAndStart(host, ServiceWorkerOptions(appId = "test.await", appName = "AwaitTest"))
                try {
                    val handleDeferred = async {
                        worker.startFragmentAndAwait<OtherFragment>(
                            args = FragmentBundle.of("mode" to "compact"),
                            timeoutMs = 5_000L
                        )
                    }
                    waitUntil { host.snapshotLaunches().size == 1 }
                    expect(host.snapshotLaunches().single().fragmentId).toEqual("com.test.Other")

                    worker.dispatchClientConnected("ui-2")
                    worker.dispatchIncomingEnvelope(
                        clientId = "ui-2",
                        envelope = ServiceWorkerEnvelope(
                            kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                            correlationId = 0L,
                            clientId = "ui-2",
                            typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED,
                            payload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload(
                                fragmentId = "com.test.Other",
                                instanceId = "inst-o1",
                                route = "/other"
                            ),
                            sourceFragmentId = "com.test.Other"
                        )
                    )
                    val handle = withTimeout(5_000L) { handleDeferred.await() }
                    expect(handle.fragmentId).toEqual("com.test.Other")
                    expect(handle.instanceId).toEqual("inst-o1")
                    expect(handle.route).toEqual("/other")

                    handle.send(QueuedCmd(99, "direct-handle"))
                    val sent = host.snapshotSent().last()
                    expect(sent.targetFragmentId).toEqual("com.test.Other")

                    handle.close()
                    val closeEnv = host.snapshotSent().last()
                    expect(closeEnv.typeId).toEqual(ServiceWorkerEnvelope.CONTROL_CLOSE_FRAGMENT)
                    expect(closeEnv.targetFragmentId).toEqual("com.test.Other")
                    expect(ServiceWorkerFragmentLaunchRequest.decodeCloseControlPayload(closeEnv.payload)).toEqual("com.test.Other" to "inst-o1")
                    worker.closeFragment<OtherFragment>()
                    expect(host.snapshotCloses().last()).toEqual("com.test.Other" to null)
                } finally {
                    worker.performStop()
                }
            }
    }
}

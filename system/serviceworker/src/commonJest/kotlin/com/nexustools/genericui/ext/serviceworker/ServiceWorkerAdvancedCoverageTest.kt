package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.enums.fragment.FragmentState
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.exception.FragmentMultipleWindowsUnsupportedException
import com.nexustools.genericui.exception.FragmentNotRegisteredException
import com.nexustools.genericui.exception.MultipleWindowsUnsupportedException
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class AdvTestFragment : Fragment() {
    init {
        pageTitle = "AdvFrag"
    }
}

private class AdvDialogFragment : Fragment() {
    init {
        pageTitle = "AdvDialog"
    }
}

private class AdvSingleWindowFragment : Fragment()

private class AdvUnregisteredFragment : Fragment()

private class RecordingHost(
    override val backendName: String = "TestHost",
    override var supportsMultipleWindows: Boolean = true,
    override var supportsFragmentLaunch: Boolean = true,
    override var supportsDialogFragments: Boolean = true,
    override var supportsSystemTray: Boolean = true,
    override var supportsOngoingNotification: Boolean = true,
    override var supportsAutostart: Boolean = true
) : ServiceWorkerRuntimeHost {
    var notifUpdates = 0
    var lastNotifTitle: String? = null
    var lastNotifText: String? = null
    var lastNotifSubText: String? = null
    var lastNotifIcon: ResourceID? = null
    var lastNotifActions: List<ServiceWorkerNotificationAction> = emptyList()

    var trayUpdates = 0
    var lastTrayIcon: String? = null
    var lastMacosTrayIcon: String? = null
    var lastTrayTooltip: String? = null
    var lastTrayBadge: String? = null
    var lastTrayMenu: ContextMenu? = null
    var lastTrayClick: (() -> Unit)? = null

    val openedRoutes = mutableListOf<String?>()
    var closeMainWindowCalls = 0
    val launchedRequests = mutableListOf<ServiceWorkerFragmentLaunchRequest>()
    val closedFragments = mutableListOf<Pair<String, String?>>()
    var stopSelfCalls = 0
    val exitCodes = mutableListOf<Int>()
    var autostartState = false
    var autostartSetResult = true
    var sendToClientResult = true
    val sentEnvelopes = mutableListOf<Pair<String, ServiceWorkerEnvelope>>()
    val broadcastEnvelopes = mutableListOf<ServiceWorkerEnvelope>()
    val disconnectedClients = mutableListOf<String>()

    override fun updateNotification(
        title: String,
        text: String,
        subText: String?,
        icon: ResourceID?,
        actions: List<ServiceWorkerNotificationAction>
    ) {
        notifUpdates++
        lastNotifTitle = title
        lastNotifText = text
        lastNotifSubText = subText
        lastNotifIcon = icon
        lastNotifActions = actions
    }

    override fun updateTray(
        iconPathOrUrl: String?,
        iconResource: ResourceID?,
        tooltip: String?,
        badgeText: String?,
        menu: ContextMenu?,
        onClick: (() -> Unit)?,
        macosIconPathOrUrl: String?
    ) {
        trayUpdates++
        lastTrayIcon = iconPathOrUrl
        lastMacosTrayIcon = macosIconPathOrUrl
        lastTrayTooltip = tooltip
        lastTrayBadge = badgeText
        lastTrayMenu = menu
        lastTrayClick = onClick
    }

    override fun openMainWindow(route: String?) {
        openedRoutes.add(route)
    }

    override fun closeMainWindow() {
        closeMainWindowCalls++
    }

    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) {
        launchedRequests.add(request)
    }

    override fun requestCloseFragment(fragmentId: String, instanceId: String?) {
        closedFragments.add(fragmentId to instanceId)
    }

    override fun stopSelf() {
        stopSelfCalls++
    }

    override fun exitApplication(exitCode: Int) {
        exitCodes.add(exitCode)
    }

    override fun isAutostartEnabled(): Boolean = autostartState

    override fun setAutostartEnabled(enabled: Boolean): Boolean {
        if (!autostartSetResult) return false
        autostartState = enabled
        return true
    }

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        sentEnvelopes.add(clientId to envelope)
        return sendToClientResult
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int {
        broadcastEnvelopes.add(envelope)
        return if (sendToClientResult) 1 else 0
    }

    override fun disconnectClient(clientId: String) {
        disconnectedClients.add(clientId)
    }
}

private class MinimalDefaultRuntime(
    override val isSupported: Boolean = true,
    override val supportsMultipleWindows: Boolean = true,
    override val supportsFragmentLaunch: Boolean = true,
    override val supportsDialogFragments: Boolean = true,
    override val supportsSystemTray: Boolean = false,
    override val supportsOngoingNotification: Boolean = false,
    override val supportsAutostart: Boolean = false
) : ServiceWorkerPlatformRuntime {
    var connected = false
    var incoming: ((ServiceWorkerEnvelope) -> Unit)? = null
    var connListener: ((Boolean) -> Unit)? = null
    var sendResult = true
    var connectResult = true
    val sent = mutableListOf<ServiceWorkerEnvelope>()

    override fun configure(options: ServiceWorkerOptions) {}
    override fun isClientConnected(): Boolean = connected
    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean {
        incoming = onIncomingEnvelope
        connListener = onConnectionChanged
        connected = connectResult
        if (connectResult) {
            onConnectionChanged(true)
        }
        return connectResult
    }

    override suspend fun disconnectClient() {
        connected = false
        connListener?.invoke(false)
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        sent.add(envelope)
        return sendResult
    }

    fun pushIncoming(envelope: ServiceWorkerEnvelope) {
        incoming?.invoke(envelope)
    }
}

private suspend fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
    withTimeout(timeoutMs) {
        while (!predicate()) {
            delay(10L)
        }
    }
}

@JestSuite
val serviceWorkerAdvancedCoverageSuite: JestSuiteNode = jestSuite("ServiceWorkerAdvancedCoverageTest") {
    beforeEach {
        ServiceWorkerExtension.resetForTests()
        FragmentRegistry.clear()
        FragmentRegistry.register(AdvTestFragment::class) { AdvTestFragment() }
        FragmentRegistry.registerMetadata(
            fragmentClass = AdvTestFragment::class,
            fragmentId = "cov.AdvTestFragment",
            route = "/adv-test",
            multipleWindows = true,
            dialog = false
        )
        FragmentRegistry.register(AdvDialogFragment::class) { AdvDialogFragment() }
        FragmentRegistry.registerMetadata(
            fragmentClass = AdvDialogFragment::class,
            fragmentId = "cov.AdvDialogFragment",
            route = "/adv-dialog",
            multipleWindows = true,
            dialog = true
        )
        FragmentRegistry.register(AdvSingleWindowFragment::class) { AdvSingleWindowFragment() }
        FragmentRegistry.registerMetadata(
            fragmentClass = AdvSingleWindowFragment::class,
            fragmentId = "cov.AdvSingleWindowFragment",
            route = "/adv-single",
            multipleWindows = false,
            dialog = false
        )
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        FragmentRegistry.clear()
    }

    it("covers ServiceWorker notifications, tray, autostart, capabilities, and error branches") {
        val host = RecordingHost()
        val worker = object : ServiceWorker() {
            var periodicWakes = 0
            override fun onPeriodicWake() {
                periodicWakes++
            }
        }
        val iconRes = ResourceID(0x7e010001, ResourceType.DRAWABLE, "sw_icon", "gui/drawable/sw.png")
        val macosIconRes = ResourceID(0x7e010002, ResourceType.DRAWABLE, "sw_mac", "gui/drawable/sw_mac.png")

        worker.attachAndStart(
            host,
            ServiceWorkerOptions(
                appId = "com.cov.sw",
                appName = "CovApp",
                trayIcon = "app/tray.png",
                macosTrayIcon = "app/tray_mac.png"
            )
        )

        expect(worker.isRunning).toBe(true)
        expect(worker.notificationTitle).toBe("CovApp")
        expect(worker.supportsMultipleWindows).toBe(true)
        expect(worker.supportsFragmentLaunch).toBe(true)
        expect(worker.supportsDialogFragments).toBe(true)
        expect(worker.supportsSystemTray).toBe(true)
        expect(worker.supportsOngoingNotification).toBe(true)
        expect(worker.supportsAutostart).toBe(true)
        expect(worker.canOpenAdditionalWindow<AdvTestFragment>()).toBe(true)
        expect(worker.canOpenAdditionalWindow<AdvSingleWindowFragment>()).toBe(false)
        expect(worker.attachedModules().isEmpty()).toBe(true)
        expect(worker.findModule("missing")).toBeNull()

        worker.notifyPeriodicWake()
        expect(worker.periodicWakes).toBe(1)

        // Notification API
        worker.setNotificationTitle("New Title")
        worker.setNotificationText("New Text")
        worker.setNotificationSubText("Sub")
        worker.setNotificationIcon(iconRes)
        var actionClicked = 0
        val act1 = ServiceWorkerNotificationAction("pause", "Pause") { actionClicked++ }
        val act2 = ServiceWorkerNotificationAction("stop_custom", "Stop", triggersDefaultStop = true) { actionClicked++ }
        worker.extendNotificationActions(act1)
        expect(worker.getEffectiveNotificationActions().any { it.id == "pause" }).toBe(true)
        expect(worker.dispatchNotificationActionById("pause")).toBe(true)
        expect(worker.dispatchNotificationActionById("unknown")).toBe(false)
        expect(actionClicked).toBe(1)
        worker.replaceNotificationActions(act2)
        expect(worker.getEffectiveNotificationActions().size).toBe(1)
        expect(host.lastNotifTitle).toBe("New Title")
        expect(host.lastNotifText).toBe("New Text")
        expect(host.lastNotifSubText).toBe("Sub")
        expect(host.lastNotifIcon).toEqual(iconRes)

        // Tray API
        val menu = ContextMenu()
        worker.setTrayIcon("custom/icon.png")
        worker.setTrayIcon(iconRes)
        worker.setMacosTrayIcon("custom/mac.png")
        worker.setMacosTrayIcon(macosIconRes)
        worker.setTrayTooltip("Tooltip")
        worker.setTrayBadgeText("3")
        worker.setTrayMenu(menu)
        expect(worker.getEffectiveTrayMenu()).toBe(menu)
        var trayClicked = 0
        worker.setTrayClickListener { trayClicked++ }
        host.lastTrayClick?.invoke()
        expect(trayClicked).toBe(1)

        // Window and autostart
        worker.openMainWindow("/home")
        worker.closeMainWindow()
        expect(host.openedRoutes).toEqual(listOf<String?>("/home"))
        expect(host.closeMainWindowCalls).toBe(1)
        expect(worker.isAutostartEnabled()).toBe(false)
        expect(worker.setAutostartEnabled(true)).toBe(true)
        expect(worker.isAutostartEnabled()).toBe(true)
        host.autostartSetResult = false
        var autostartFailThrew = false
        try {
            worker.setAutostartEnabled(false)
        } catch (_: ServiceWorkerAutostartUnsupportedException) {
            autostartFailThrew = true
        }
        expect(autostartFailThrew).toBe(true)

        // Fragment validation & capability exceptions
        var unregThrew = false
        try {
            worker.startFragment<AdvUnregisteredFragment>()
        } catch (_: FragmentNotRegisteredException) {
            unregThrew = true
        }
        expect(unregThrew).toBe(true)

        var multiFragThrew = false
        try {
            worker.startFragment<AdvSingleWindowFragment>(openAdditionalWindow = true)
        } catch (_: FragmentMultipleWindowsUnsupportedException) {
            multiFragThrew = true
        }
        expect(multiFragThrew).toBe(true)

        host.supportsMultipleWindows = false
        var multiWinThrew = false
        try {
            worker.startFragment<AdvTestFragment>(openAdditionalWindow = true)
        } catch (_: MultipleWindowsUnsupportedException) {
            multiWinThrew = true
        }
        expect(multiWinThrew).toBe(true)
        host.supportsMultipleWindows = true

        host.supportsDialogFragments = false
        var dialogThrew = false
        try {
            worker.startFragment<AdvDialogFragment>()
        } catch (_: UnsupportedBackendCapabilityException) {
            dialogThrew = true
        }
        expect(dialogThrew).toBe(true)
        host.supportsDialogFragments = true

        // startFragment with vararg Pair args
        worker.startFragment<AdvTestFragment>("k" to "v")
        expect(host.launchedRequests.last().arguments?.getString("k")).toBe("v")

        // Unsupported capabilities checks
        host.supportsOngoingNotification = false
        host.supportsSystemTray = false
        host.supportsAutostart = false
        host.supportsFragmentLaunch = false

        var notifUnsupported = false
        try { worker.setNotificationTitle("x") } catch (_: ServiceWorkerOngoingNotificationUnsupportedException) { notifUnsupported = true }
        expect(notifUnsupported).toBe(true)

        var trayUnsupported = false
        try { worker.setTrayTooltip("x") } catch (_: SystemTrayUnsupportedException) { trayUnsupported = true }
        expect(trayUnsupported).toBe(true)

        var autostartUnsupported = false
        try { worker.setAutostartEnabled(true) } catch (_: ServiceWorkerAutostartUnsupportedException) { autostartUnsupported = true }
        expect(autostartUnsupported).toBe(true)
        expect(worker.isAutostartEnabled()).toBe(false)

        var fragUnsupported = false
        try { worker.closeFragment<AdvTestFragment>() } catch (_: ServiceWorkerFragmentLaunchUnsupportedException) { fragUnsupported = true }
        expect(fragUnsupported).toBe(true)

        // Dispatch notification action with triggersDefaultStop = true calls stopSelf()
        expect(worker.dispatchNotificationActionById("stop_custom")).toBe(true)
        expect(host.stopSelfCalls).toBe(1)
        expect(worker.isRunning).toBe(false)

        // exitApplication
        worker.attachAndStart(host, ServiceWorkerOptions(appId = "com.cov.sw"))
        worker.exitApplication(42)
        expect(host.exitCodes).toEqual(listOf(42))
        expect(worker.isRunning).toBe(false)

        // Unattached worker broadcast throws
        val unattached = ServiceWorker()
        var broadcastThrew = false
        try {
            unattached.broadcast("hi")
        } catch (_: ServiceWorkerIpcException) {
            broadcastThrew = true
        }
        expect(broadcastThrew).toBe(true)
    }

    it("covers ServiceWorker fragment IPC, handles, ServiceWorkerClient, and ServiceWorkerReply error paths") {
        val host = RecordingHost()
        val worker = ServiceWorker()
        val fragMsgs = mutableListOf<String>()
        val fragMsgDisp = worker.onFragmentMessage<AdvTestFragment, String> { _, msg ->
            fragMsgs.add(msg)
        }
        val fragReqDisp1 = worker.onFragmentRequest<AdvTestFragment, Int, Int> { _, x ->
            if (x < 0) throw IllegalArgumentException("negative")
            x + 10
        }
        val workerReqDisp = worker.onRequest<String> { _, req, reply ->
            if (req == "throw") throw IllegalStateException("boom")
            reply.send("echo:$req")
        }

        worker.attachAndStart(host, ServiceWorkerOptions(appId = "com.cov.fragipc"))

        // sendToFragment & requestFromFragment with launchIfNeeded = false when unmounted
        var sendUnmountedThrew = false
        try {
            worker.sendToFragment<AdvTestFragment>("hello", launchIfNeeded = false)
        } catch (_: ServiceWorkerIpcException) {
            sendUnmountedThrew = true
        }
        expect(sendUnmountedThrew).toBe(true)

        var reqUnmountedThrew = false
        try {
            worker.requestFromFragment<AdvTestFragment, String>("ping", launchIfNeeded = false)
        } catch (_: ServiceWorkerIpcException) {
            reqUnmountedThrew = true
        }
        expect(reqUnmountedThrew).toBe(true)

        // Queue a pending message & request, then closeFragment to evict queued items
        worker.sendToFragment<AdvTestFragment>("queued-msg", launchIfNeeded = true)
        worker.closeFragment<AdvTestFragment>()
        expect(host.closedFragments.any { it.first == "cov.AdvTestFragment" }).toBe(true)

        // startFragmentAndAwait timeout when never mounted
        var awaitTimedOut = false
        try {
            worker.startFragmentAndAwait<AdvTestFragment>(timeoutMs = 50L)
        } catch (_: ServiceWorkerIpcException) {
            awaitTimedOut = true
        }
        expect(awaitTimedOut).toBe(true)

        // Connect a client & mount fragment via control envelope
        val client = worker.dispatchClientConnected("c-1")
        expect(worker.findConnectedClient("c-1")).toBe(client)
        expect(worker.connectedClients.size).toBe(1)

        val mountPayload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload(
            fragmentId = "cov.AdvTestFragment",
            instanceId = "inst-1",
            route = "/adv-test"
        )
        worker.dispatchIncomingEnvelope(
            "c-1",
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                clientId = "c-1",
                typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED,
                payload = mountPayload
            )
        )
        expect(worker.isFragmentActive<AdvTestFragment>()).toBe(true)
        val activeHandles = worker.activeFragments<AdvTestFragment>()
        expect(activeHandles.size).toBe(1)
        val handle = activeHandles.first()

        // startFragmentAndAwait returns existing handle immediately
        val existingHandle = worker.startFragmentAndAwait<AdvTestFragment>(openAdditionalWindow = false)
        expect(existingHandle).toBe(handle)

        // Handle send & close
        handle.send("to-frag")
        handle.close()
        expect(host.sentEnvelopes.any { it.second.typeId == ServiceWorkerEnvelope.CONTROL_CLOSE_FRAGMENT }).toBe(true)

        // Fragment-targeted incoming message & request (success + thrown exception)
        worker.dispatchIncomingEnvelope(
            "c-1",
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                clientId = "c-1",
                typeId = "kotlin.String",
                payload = BinaryValue.ofString("from-ui"),
                sourceFragmentId = "cov.AdvTestFragment"
            )
        )
        awaitCondition { fragMsgs == listOf("from-ui") }

        worker.dispatchIncomingEnvelope(
            "c-1",
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 55L,
                clientId = "c-1",
                typeId = "kotlin.Int",
                payload = BinaryValue.ofInt(5),
                sourceFragmentId = "cov.AdvTestFragment"
            )
        )
        awaitCondition {
            host.sentEnvelopes.any { it.second.correlationId == 55L && it.second.kind == ServiceWorkerEnvelope.KIND_RESPONSE }
        }

        worker.dispatchIncomingEnvelope(
            "c-1",
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 56L,
                clientId = "c-1",
                typeId = "kotlin.Int",
                payload = BinaryValue.ofInt(-1),
                sourceFragmentId = "cov.AdvTestFragment"
            )
        )
        awaitCondition {
            host.sentEnvelopes.any { it.second.correlationId == 56L && it.second.kind == ServiceWorkerEnvelope.KIND_RESPONSE_ERR }
        }

        // Unhandled request type + handler throwing exception
        worker.dispatchIncomingEnvelope(
            "c-1",
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 57L,
                clientId = "c-1",
                typeId = "kotlin.String",
                payload = BinaryValue.ofString("throw")
            )
        )
        awaitCondition {
            host.sentEnvelopes.any { it.second.correlationId == 57L && it.second.kind == ServiceWorkerEnvelope.KIND_RESPONSE_ERR }
        }

        worker.dispatchIncomingEnvelope(
            "c-1",
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 58L,
                clientId = "c-1",
                typeId = "unknown.Type",
                payload = BinaryValue.Null
            )
        )
        awaitCondition {
            host.sentEnvelopes.any { it.second.correlationId == 58L && it.second.kind == ServiceWorkerEnvelope.KIND_RESPONSE_ERR }
        }

        // ServiceWorkerClient request timeout & sendToClient failure & disconnect
        var clientTimedOut = false
        try {
            client.request<String>("ping", timeoutMs = 40L)
        } catch (_: ServiceWorkerIpcException) {
            clientTimedOut = true
        }
        expect(clientTimedOut).toBe(true)

        host.sendToClientResult = false
        var sendFailed = false
        try {
            client.send("will-fail")
        } catch (_: ServiceWorkerIpcException) {
            sendFailed = true
        }
        expect(sendFailed).toBe(true)
        host.sendToClientResult = true

        client.disconnect()
        expect(client.isConnected).toBe(false)
        expect(host.disconnectedClients).toEqual(listOf("c-1"))

        var disconnectedSendThrew = false
        try {
            client.send("after-disc")
        } catch (_: ServiceWorkerIpcException) {
            disconnectedSendThrew = true
        }
        expect(disconnectedSendThrew).toBe(true)

        // ServiceWorkerReply double-completion guards
        val reply = ServiceWorkerReply(sendSuccess = {}, sendFailure = {})
        expect(reply.isCompleted).toBe(false)
        reply.send("ok")
        expect(reply.isCompleted).toBe(true)
        var doubleSendThrew = false
        try { reply.send("again") } catch (_: IllegalStateException) { doubleSendThrew = true }
        expect(doubleSendThrew).toBe(true)
        var doubleFailThrew = false
        try { reply.fail("err") } catch (_: IllegalStateException) { doubleFailThrew = true }
        expect(doubleFailThrew).toBe(true)

        fragMsgDisp.dispose()
        fragReqDisp1.dispose()
        workerReqDisp.dispose()
        worker.performStop()
    }

    it("covers ServiceWorkerChannel, ServiceWorkerExtension, ServiceWorkerFragmentBinding, and DefaultImpls") {
        // Exercise ServiceWorkerPlatformRuntime.DefaultImpls on a minimal runtime
        val minimal = MinimalDefaultRuntime(isSupported = false)
        expect(minimal.prepareDesktopMainLaunch(emptyArray(), ServiceWorkerOptions(), "app-sw")).toBe(true)
        expect(minimal.runDesktopWorkerMain(emptyArray(), ServiceWorkerOptions(), { ServiceWorker() }, {}, {}, {}, "app")).toBe(0)
        expect(minimal.ensureBackgroundStarted(ServiceWorkerOptions(), null)).toBe(false)
        expect(minimal.isAutostartEnabled(ServiceWorkerOptions())).toBe(false)
        expect(minimal.setAutostartEnabled(ServiceWorkerOptions(), true)).toBe(false)
        minimal.openMainWindowFromHost(ServiceWorkerOptions(), null)
        minimal.closeMainWindowFromHost(ServiceWorkerOptions())
        minimal.onMainAppShutdown()
        expect(minimal.currentBackendTarget()).toBeNull()
        expect(minimal.activeWorker()).toBeNull()
        minimal.resetForTests()

        // Unsupported runtime paths on ServiceWorkerExtension & ServiceWorkerChannel
        ServiceWorkerExtension.installRuntimeOverrideForTests(minimal)
        expect(ServiceWorkerExtension.isSupported).toBe(false)
        expect(ServiceWorkerExtension.activeWorker()).toBeNull()
        expect(ServiceWorkerExtension.isAutostartEnabled()).toBe(false)
        expect(ServiceWorkerExtension.prepareDesktopMainLaunch(emptyArray())).toBe(true)
        expect(ServiceWorkerExtension.channel.connect()).toBe(false)
        val tryUnsupported = ServiceWorkerExtension.channel.tryRequest<String>("ping")
        expect(tryUnsupported.isFailure).toBe(true)

        var ensureUnsupportedThrew = false
        try { ServiceWorkerExtension.ensureStarted() } catch (_: ServiceWorkerUnsupportedException) { ensureUnsupportedThrew = true }
        expect(ensureUnsupportedThrew).toBe(true)

        var runUnsupportedThrew = false
        try {
            ServiceWorkerExtension.runDesktopWorkerMain(emptyArray(), {}, {}, {}, { ServiceWorker() })
        } catch (_: ServiceWorkerUnsupportedException) {
            runUnsupportedThrew = true
        }
        expect(runUnsupportedThrew).toBe(true)

        var autostartUnsupportedThrew = false
        try { ServiceWorkerExtension.setAutostartEnabled(true) } catch (_: ServiceWorkerAutostartUnsupportedException) { autostartUnsupportedThrew = true }
        expect(autostartUnsupportedThrew).toBe(true)

        // Install supported minimal runtime for channel control frames & request errors
        val liveRuntime = MinimalDefaultRuntime(isSupported = true)
        ServiceWorkerExtension.installRuntimeOverrideForTests(liveRuntime)
        ServiceWorkerExtension.install(ServiceWorkerOptions(appId = "com.cov.ext", appName = "ExtCov"))
        ServiceWorkerExtension.registerWorkerFactory { ServiceWorker() }
        expect(ServiceWorkerExtension.hasRegisteredWorkerFactory()).toBe(true)
        ServiceWorkerExtension.onBeforeAppPrepare(GenericUiAppDescriptor(appId = "com.cov.ext2", appName = "ExtCov2"))
        expect(ServiceWorkerExtension.options.appId).toBe("com.cov.ext2")

        val ch = ServiceWorkerExtension.channel
        val connEvents = mutableListOf<Boolean>()
        val connDisp = ch.onConnectionStateChanged { connEvents.add(it) }
        var reconnectCount = 0
        val reconnDisp = ch.onReconnected { reconnectCount++ }

        expect(ch.connect()).toBe(true)
        expect(ch.isConnected).toBe(true)

        // Incoming open main window control frame dispatches listeners
        val openRoutes = mutableListOf<String?>()
        val openDisp = ServiceWorkerExtension.onOpenMainWindowRequested { openRoutes.add(it) }
        liveRuntime.pushIncoming(
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                typeId = ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW,
                payload = BinaryValue.ofString("/settings")
            )
        )
        awaitCondition { openRoutes == listOf<String?>("/settings") }

        // Incoming request with no handler replies KIND_RESPONSE_ERR
        liveRuntime.pushIncoming(
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 901L,
                typeId = "kotlin.String",
                payload = BinaryValue.ofString("hello")
            )
        )
        awaitCondition {
            liveRuntime.sent.any { it.correlationId == 901L && it.kind == ServiceWorkerEnvelope.KIND_RESPONSE_ERR }
        }

        // Incoming request whose handler throws replies KIND_RESPONSE_ERR
        val reqDisp = ch.onRequest<String> { _, _ -> throw IllegalStateException("client boom") }
        liveRuntime.pushIncoming(
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_REQUEST,
                correlationId = 902L,
                typeId = "kotlin.String",
                payload = BinaryValue.ofString("boom")
            )
        )
        awaitCondition {
            liveRuntime.sent.any { it.correlationId == 902L && it.kind == ServiceWorkerEnvelope.KIND_RESPONSE_ERR }
        }
        reqDisp.dispose()

        // tryRequest timeout returns Result.failure
        val timedOutRes = ch.tryRequest<String>("no-reply", timeoutMs = 40L)
        expect(timedOutRes.isFailure).toBe(true)

        // KIND_BYE transitions channel disconnected, reconnect triggers onReconnected
        liveRuntime.connected = false
        liveRuntime.pushIncoming(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_BYE))
        expect(connEvents.contains(false)).toBe(true)
        expect(ch.connect()).toBe(true)
        awaitCondition { reconnectCount >= 1 }

        // sendControl when disconnected and connect fails returns false
        ch.disconnect()
        liveRuntime.connectResult = false
        expect(ch.sendControl("custom.ctrl", BinaryValue.Null)).toBe(false)
        liveRuntime.connectResult = true

        // ServiceWorkerFragmentBinding onRequest throwing exception + disposed errors
        val frag = AdvTestFragment()
        val binding = ServiceWorkerFragmentBinding(frag, channel = ch)
        val bReqDisp = binding.onRequest<Int, Int> { x ->
            if (x == 0) throw IllegalArgumentException("zero")
            x * 2
        }
        val bMsgDisp = binding.onMessage<String> { }
        expect(ch.connect()).toBe(true)
        expect(binding.connect()).toBe(true)
        bReqDisp.dispose()
        bMsgDisp.dispose()
        binding.dispose()
        binding.dispose() // idempotent

        var disposedSend = false
        try { binding.send("x") } catch (_: ServiceWorkerIpcException) { disposedSend = true }
        expect(disposedSend).toBe(true)

        var disposedReq = false
        try { binding.request<String>("x") } catch (_: ServiceWorkerIpcException) { disposedReq = true }
        expect(disposedReq).toBe(true)

        expect(binding.connect()).toBe(false)

        // Fragment in DESTROYED state immediately disposes binding on start()
        val destroyedFrag = AdvTestFragment().apply { state = FragmentState.DESTROYED }
        val destroyedBinding = ServiceWorkerFragmentBinding(destroyedFrag, channel = ch).start()
        expect(destroyedBinding.isDisposed).toBe(true)

        openDisp.dispose()
        connDisp.dispose()
        reconnDisp.dispose()
    }
}

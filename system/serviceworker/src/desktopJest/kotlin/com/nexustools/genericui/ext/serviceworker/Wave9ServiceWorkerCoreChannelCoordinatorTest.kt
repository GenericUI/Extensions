@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentMetadata
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.core.GenericUiLaunchSequence
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.enums.window.DisplayCutoutMode
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.exception.FragmentMultipleWindowsUnsupportedException
import com.nexustools.genericui.exception.FragmentNotRegisteredException
import com.nexustools.genericui.exception.MultipleWindowsUnsupportedException
import com.nexustools.genericui.exception.SystemTrayUnsupportedException
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.DropdownNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.nativeimpl.content.TableNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.DialogWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockAreaNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockGroupNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockPanelNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWindowNativeImpl
import com.nexustools.genericui.nativeimpl.dock.DockWorkspaceNativeImpl
import com.nexustools.genericui.nativeimpl.dock.ToolPaletteNativeImpl
import com.nexustools.genericui.nativeimpl.document.BookContainerNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.ProgressBarNativeImpl
import com.nexustools.genericui.nativeimpl.feedback.SpinnerNativeImpl
import com.nexustools.genericui.nativeimpl.form.CheckboxNativeImpl
import com.nexustools.genericui.nativeimpl.form.RangeSliderNativeImpl
import com.nexustools.genericui.nativeimpl.form.SelectNativeImpl
import com.nexustools.genericui.nativeimpl.form.StyledTextInputNativeImpl
import com.nexustools.genericui.nativeimpl.form.TextInputNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.DividerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ScrollViewNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyGridNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.LazyListNativeImpl
import com.nexustools.genericui.nativeimpl.lazy.TreeViewNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.BottomNavigationBarNativeImpl
import com.nexustools.genericui.nativeimpl.navigation.NavbarNativeImpl
import com.nexustools.genericui.nativeimpl.overlay.PopoverNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ContextMenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuBarNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuItemNativeImpl
import com.nexustools.genericui.nativeimpl.shell.MenuNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowChromePreference
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean

private class W9MainFrag : Fragment() {
    init {
        pageTitle = "W9 Main"
        routeKey = "/w9-main"
    }
}

private class W9SecFrag : Fragment() {
    override val windowChromePreference: WindowChromePreference = WindowChromePreference.BORDERLESS
    init {
        pageTitle = "W9 Secondary"
        routeKey = "/w9-sec"
    }
}

private class W9DlgFrag : Fragment() {
    override val windowChromePreference: WindowChromePreference = WindowChromePreference.CUSTOM_OVERLAY_CHROME
    init {
        pageTitle = "W9 Dialog"
        routeKey = "/w9-dlg"
    }
}

private class W9SingleWinFrag : Fragment() {
    init {
        routeKey = "/w9-single"
    }
}

private class W9UnregisteredFrag : Fragment()

private class W9TestWorker : ServiceWorker() {
    var wakeCount = 0
    override fun onPeriodicWake() {
        wakeCount++
    }
    fun launchWorkerJob(block: suspend () -> Unit) = launch { block() }
}

private class W9ConfigurableRuntime(
    override val isSupported: Boolean = true,
    override val supportsMultipleWindows: Boolean = true,
    override val supportsFragmentLaunch: Boolean = true,
    override val supportsDialogFragments: Boolean = true,
    override val supportsSystemTray: Boolean = true,
    override val supportsOngoingNotification: Boolean = true,
    override val supportsAutostart: Boolean = true,
    var autostartState: Boolean = false,
    var autostartApplyResult: Boolean = true
) : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {
    override val backendName: String = BackendTarget.Android.displayName

    @Volatile var connected = false
    @Volatile var allowConnect = true
    @Volatile var allowSend = true
    @Volatile var worker: ServiceWorker? = null
    @Volatile var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    @Volatile var connectionChanged: ((Boolean) -> Unit)? = null
    var stopSelfCalls = 0
    var exitCalls = 0
    var lastExitCode = -1
    var notifUpdates = 0
    var lastNotifTitle = ""
    var lastNotifText = ""
    var lastNotifSubText: String? = null
    var lastNotifActions: List<ServiceWorkerNotificationAction> = emptyList()
    var trayUpdates = 0
    var lastTrayTooltip: String? = null
    var lastTrayBadge: String? = null
    var lastTrayIcon: String? = null
    var lastTrayMacosIcon: String? = null
    val openedRoutes = mutableListOf<String?>()
    var closeMainCount = 0
    val launchedRequests = mutableListOf<ServiceWorkerFragmentLaunchRequest>()
    val closedFragments = mutableListOf<Pair<String, String?>>()
    val sentToClient = mutableListOf<ServiceWorkerEnvelope>()
    private val lock = AtomicBoolean(false)

    override fun configure(options: ServiceWorkerOptions) {}
    override fun isClientConnected(): Boolean = connected
    override fun currentBackendTarget(): BackendTarget = BackendTarget.Android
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
        worker?.dispatchClientConnected("w9-cli")
        onConnectionChanged(true)
        return true
    }

    override suspend fun disconnectClient() {
        if (connected) {
            connected = false
            connectionChanged?.invoke(false)
            worker?.dispatchClientDisconnected("w9-cli")
        }
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected || !allowSend) return false
        worker?.dispatchIncomingEnvelope("w9-cli", envelope.copy(clientId = "w9-cli"))
        return true
    }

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
        lastTrayMacosIcon = macosIconPathOrUrl
        lastTrayTooltip = tooltip
        lastTrayBadge = badgeText
    }

    override fun openMainWindow(route: String?) { openedRoutes.add(route) }
    override fun openMainWindowFromHost(options: ServiceWorkerOptions, route: String?) { openMainWindow(route) }
    override fun closeMainWindow() { closeMainCount++ }
    override fun closeMainWindowFromHost(options: ServiceWorkerOptions) { closeMainWindow() }
    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) { launchedRequests.add(request) }
    override fun requestCloseFragment(fragmentId: String, instanceId: String?) { closedFragments.add(fragmentId to instanceId) }
    override fun stopSelf() { stopSelfCalls++ }
    override fun exitApplication(exitCode: Int) { exitCalls++; lastExitCode = exitCode }
    override fun isAutostartEnabled(): Boolean = autostartState
    override fun setAutostartEnabled(enabled: Boolean): Boolean {
        if (!autostartApplyResult) return false
        autostartState = enabled
        return true
    }

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected || !allowSend) return false
        while (!lock.compareAndSet(expectedValue = false, newValue = true)) {}
        try { sentToClient.add(envelope) } finally { lock.store(false) }
        incomingToClient?.invoke(envelope)
        return true
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int {
        if (!connected || !allowSend) return 0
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

private class W9SlowModule(
    override val moduleId: String,
    private val gate: CompletableDeferred<Unit>,
    private val failOnAttach: Boolean = false,
    private val failOnStop: Boolean = false
) : ServiceWorkerModule {
    var wakeCount = 0
    var stopCount = 0
    var capturedCtx: ServiceWorkerModuleContext? = null

    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        capturedCtx = context
        gate.await()
        if (failOnAttach) throw IllegalStateException("attach-boom")
    }

    override suspend fun onStop(context: ServiceWorkerModuleContext) {
        stopCount++
        if (failOnStop) throw IllegalStateException("stop-boom")
    }

    override suspend fun onPeriodicWake(context: ServiceWorkerModuleContext) {
        wakeCount++
    }
}

private open class W9StubNative(val tag: String) : NativeImpl<Any> {
    override val nativeWidget: Any = tag
    override val componentClassPrefix: String = tag
    override var isDisposed: Boolean = false
    private var className = ""
    var visibleFlag = false
    private var enabled = true
    private var tooltip: String? = null
    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { this.className = className }
    override fun getClass(): String = className
    override fun addClass(className: String) { this.className = className }
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = this.className == className
    override fun setVisible(visible: Boolean) { visibleFlag = visible }
    override fun isVisible(): Boolean = visibleFlag
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
    override fun getBounds(): Rect = Rect.ZERO
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
}

private class W9FakeContainerNative(prefix: String) : W9StubNative(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W9FakeWindowNative : W9StubNative("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    var showCalls = 0
    var closeCalls = 0
    var onCloseRequested: (() -> Boolean)? = null
    private var title = ""
    private var size = Size(1280, 800)
    private var state = WindowState.NORMAL
    private var fullscreen = false
    private var undecorated = false
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setWindowSize(size: Size) { this.size = size }
    override fun getWindowSize(): Size = size
    override fun setWindowState(state: WindowState) { this.state = state }
    override fun getWindowState(): WindowState = state
    override fun setFullscreen(fullscreen: Boolean, cutoutMode: DisplayCutoutMode) { this.fullscreen = fullscreen }
    override fun isFullscreen(): Boolean = fullscreen
    override fun applyTitleBarInstructions(titleBar: TitleBar?) {}
    override fun setMenuBarNative(menuBarImpl: MenuBarNativeImpl<*>?) {}
    override fun setNavBarNative(navBarImpl: NativeImpl<*>?) {}
    override fun setBottomNavigationBarNative(bottomNavImpl: NativeImpl<*>?) {}
    override fun isUndecorated(): Boolean = undecorated
    override fun setUndecorated(undecorated: Boolean) { this.undecorated = undecorated }
    override fun showWindow() { showCalls++; visibleFlag = true }
    override fun closeWindow() { closeCalls++; visibleFlag = false }
    override fun bringToFront() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) { onCloseRequested = listener }
}

private class W9FakeDialogNative : W9StubNative("dialog"), DialogWindowNativeImpl<Any> {
    var showCalls = 0
    var closeCalls = 0
    private var title = ""
    private var style = DialogPresentationStyle.MODAL_CENTERED
    private var onClosed: (() -> Unit)? = null
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setPresentationStyle(style: DialogPresentationStyle) { this.style = style }
    override fun getPresentationStyle(): DialogPresentationStyle = style
    override fun setModal(modal: Boolean) {}
    override fun setFullscreen(fullscreen: Boolean) {}
    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) { showCalls++; visibleFlag = true }
    override fun closeDialog() { closeCalls++; visibleFlag = false; onClosed?.invoke() }
    override fun setOnDialogClosed(listener: (() -> Unit)?) { onClosed = listener }
}

private class W9FakeAppNative : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = "w9-app"
    override var isDisposed: Boolean = false
    private var mode = ThemeMode.AUTO
    var exitCalls = 0
    override fun dispose() { isDisposed = true }
    override fun setThemeMode(mode: ThemeMode) { this.mode = mode }
    override fun getThemeMode(): ThemeMode = mode
    override fun runEventLoop(onStarted: () -> Unit) { onStarted() }
    override fun exitApplication(exitCode: Int) { exitCalls++ }
}

private class W9FakeNetMonitor : NetworkMonitorNativeImpl {
    override var isDisposed = false
    override fun dispose() { isDisposed = true }
    override fun isOnline(): Boolean = true
    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
}

private class W9FakeFactory : NativeFactory {
    val windows = mutableListOf<W9FakeWindowNative>()
    val dialogs = mutableListOf<W9FakeDialogNative>()
    val apps = mutableListOf<W9FakeAppNative>()
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = W9FakeAppNative().also { apps.add(it) }
    override fun createWindow(): WindowNativeImpl<*> = W9FakeWindowNative().also { windows.add(it) }
    override fun createMenuBar(): MenuBarNativeImpl<*> = unsupported()
    override fun createMenu(): MenuNativeImpl<*> = unsupported()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = unsupported()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = unsupported()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = unsupported()
    override fun createDockArea(): DockAreaNativeImpl<*> = unsupported()
    override fun createDockGroup(): DockGroupNativeImpl<*> = unsupported()
    override fun createDockPanel(): DockPanelNativeImpl<*> = unsupported()
    override fun createDockWindow(): DockWindowNativeImpl<*> = unsupported()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = unsupported()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W9FakeContainerNative(classPrefix)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = unsupported()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = unsupported()
    override fun createBookContainer(): BookContainerNativeImpl<*> = unsupported()
    override fun createScrollView(): ScrollViewNativeImpl<*> = unsupported()
    override fun createDivider(): DividerNativeImpl<*> = unsupported()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = unsupported()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = unsupported()
    override fun createImage(): ImageNativeImpl<*> = unsupported()
    override fun createTable(): TableNativeImpl<*> = unsupported()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = unsupported()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = unsupported()
    override fun createDropdown(): DropdownNativeImpl<*> = unsupported()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = unsupported()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = unsupported()
    override fun createSelect(): SelectNativeImpl<*> = unsupported()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsupported()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsupported()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsupported()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsupported()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = W9FakeDialogNative().also { dialogs.add(it) }
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = W9FakeNetMonitor()
}

@JestSuite
val wave9ServiceWorkerCoreChannelCoordinatorSuite: JestSuiteNode = jestSuite("Wave9ServiceWorkerCoreChannelCoordinatorTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        Application.current = null
        FragmentRegistry.registerMetadata(W9MainFrag::class, FragmentMetadata(fragmentId = "w9.main", route = "/w9-main", multipleWindows = true))
        FragmentRegistry.registerNoArg(W9MainFrag::class) { W9MainFrag() }
        FragmentRegistry.registerMetadata(W9SecFrag::class, FragmentMetadata(fragmentId = "w9.sec", route = "/w9-sec", multipleWindows = true))
        FragmentRegistry.registerNoArg(W9SecFrag::class) { W9SecFrag() }
        FragmentRegistry.registerMetadata(W9DlgFrag::class, FragmentMetadata(fragmentId = "w9.dlg", route = "/w9-dlg", dialog = true, multipleWindows = false))
        FragmentRegistry.registerNoArg(W9DlgFrag::class) { W9DlgFrag() }
        FragmentRegistry.registerMetadata(W9SingleWinFrag::class, FragmentMetadata(fragmentId = "w9.single", route = "/w9-single", multipleWindows = false))
        FragmentRegistry.registerNoArg(W9SingleWinFrag::class) { W9SingleWinFrag() }
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        GenericUI.activeFactory = savedFactory
        Application.current = null
    }

    it("covers ServiceWorker notifications, tray, autostart, capabilities, modules, and outbound overflow", timeoutMs = 15_000L) {
        val rt = W9ConfigurableRuntime()
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
        val worker = W9TestWorker()
        rt.worker = worker
        val opts = ServiceWorkerOptions(
            appId = "com.w9.core",
            appName = "W9 Core",
            trayIcon = "tray.png",
            macosTrayIcon = "tray-mac.png"
        )
        worker.attachAndStart(rt, opts)
        expect(rt.notifUpdates).toEqual(1)
        expect(rt.lastNotifTitle).toEqual("W9 Core")
        expect(rt.trayUpdates).toEqual(1)
        expect(rt.lastTrayTooltip).toEqual("W9 Core")

        // Notification setters & actions
        val resIcon = ResourceID(0x7F010002, ResourceType.DRAWABLE, "notif.png")
        worker.setNotificationTitle("Title2")
        worker.setNotificationText("Text2")
        worker.setNotificationSubText("Sub2")
        worker.setNotificationIcon(resIcon)
        expect(worker.notificationTitle).toEqual("Title2")
        expect(worker.notificationText).toEqual("Text2")
        expect(worker.notificationSubText).toEqual("Sub2")
        expect(worker.notificationIcon).toEqual(resIcon)

        var customClicks = 0
        val act1 = ServiceWorkerNotificationAction("a1", "Act 1", triggersDefaultStop = false) { customClicks++ }
        val act1Replacement = ServiceWorkerNotificationAction("a1", "Act 1b", triggersDefaultStop = false) { customClicks += 10 }
        worker.extendNotificationActions(act1)
        worker.extendNotificationActions(act1Replacement)
        expect(worker.getEffectiveNotificationActions().any { it.id == "a1" && it.label == "Act 1b" }).toBe(true)
        expect(worker.dispatchNotificationActionById("missing")).toBe(false)
        expect(worker.dispatchNotificationActionById("a1")).toBe(true)
        expect(customClicks).toEqual(10)

        worker.replaceNotificationActions(
            ServiceWorkerNotificationAction("stop-now", "Stop Now", triggersDefaultStop = true) {}
        )
        expect(worker.getEffectiveNotificationActions().size).toEqual(1)

        // Tray setters
        val trayRes = ResourceID(0x7F010003, ResourceType.DRAWABLE, "t.png")
        val menu = ContextMenu()
        worker.setTrayIcon("ic.png")
        worker.setTrayIcon(trayRes)
        worker.setMacosTrayIcon("mac.png")
        worker.setMacosTrayIcon(trayRes)
        worker.setTrayTooltip("Tip")
        worker.setTrayBadgeText("9+")
        worker.setTrayMenu(menu)
        expect(worker.getEffectiveTrayMenu() === menu).toBe(true)
        worker.setTrayClickListener {}

        // Autostart success & failure
        expect(worker.isAutostartEnabled()).toBe(false)
        expect(worker.setAutostartEnabled(true)).toBe(true)
        expect(worker.isAutostartEnabled()).toBe(true)
        rt.autostartApplyResult = false
        var autoErr = false
        try { worker.setAutostartEnabled(false) } catch (_: ServiceWorkerAutostartUnsupportedException) { autoErr = true }
        expect(autoErr).toBe(true)

        // Dispatch default-stop notification action stops worker and calls host.stopSelf()
        expect(worker.dispatchNotificationActionById("stop-now")).toBe(true)
        expect(rt.stopSelfCalls).toEqual(1)
        expect(worker.isRunning).toBe(false)

        // Re-start and test exitApplication + non-reified handlers + periodic wake
        worker.attachAndStart(rt, opts)
        worker.notifyPeriodicWake()
        expect(worker.wakeCount).toEqual(1)

        val d1 = worker.onMessage(String::class) { _, _ -> }
        val d2 = worker.onRequest(String::class) { _, _, reply -> reply.send("ok") }
        val d3 = worker.onFragmentMessage(W9MainFrag::class, String::class) { _, _ -> }
        val d4 = worker.onFragmentRequest(W9MainFrag::class, String::class) { _, _, reply -> reply.send("ok") }
        val d5 = worker.onFragmentRequest(W9MainFrag::class, String::class, String::class) { _, req ->
            if (req == "fail") error("frag-fail") else "r:$req"
        }
        expect(worker.canOpenAdditionalWindow<W9MainFrag>()).toBe(true)
        expect(worker.canOpenAdditionalWindow<W9SingleWinFrag>()).toBe(false)

        // Outbound queue overflow > 256 items evicts oldest with onFailed
        coroutineScope {
            val evictedJob = async {
                var msg: String? = null
                try {
                    worker.requestFromFragment<W9SingleWinFrag, String>("first", timeoutMs = 5_000L)
                } catch (e: ServiceWorkerIpcException) {
                    msg = e.message
                }
                msg
            }
            delay(20L)
            repeat(257) { idx ->
                worker.sendToFragment<W9SingleWinFrag>("m-$idx")
            }
            expect(evictedJob.await()).toContain("exceeded capacity")
        }

        // Unmount control with instanceId
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)
        val mountedPayload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("w9.main", "inst-1", "/w9-main")
        rt.sendClientEnvelope(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = mountedPayload))
        withTimeout(2_000L) { while (!worker.isFragmentActive<W9MainFrag>()) delay(10L) }
        rt.sendClientEnvelope(ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_UNMOUNTED, payload = mountedPayload))
        withTimeout(2_000L) { while (worker.isFragmentActive<W9MainFrag>()) delay(10L) }

        d1.dispose(); d2.dispose(); d3.dispose(); d4.dispose(); d5.dispose()
        worker.exitApplication(3)
        expect(rt.exitCalls).toEqual(1)
        expect(rt.lastExitCode).toEqual(3)

        // Capability exceptions
        val restricted = W9ConfigurableRuntime(
            isSupported = true,
            supportsMultipleWindows = false,
            supportsFragmentLaunch = true,
            supportsDialogFragments = false,
            supportsSystemTray = false,
            supportsOngoingNotification = false,
            supportsAutostart = false
        )
        ServiceWorkerExtension.installRuntimeOverrideForTests(restricted)
        val rw = ServiceWorker()
        restricted.worker = rw
        rw.attachAndStart(restricted, opts)
        expect(rw.isAutostartEnabled()).toBe(false)
        expect(rw.canOpenAdditionalWindow<W9DlgFrag>()).toBe(false)
        var notifEx = false; try { rw.setNotificationTitle("x") } catch (_: ServiceWorkerOngoingNotificationUnsupportedException) { notifEx = true }
        expect(notifEx).toBe(true)
        var trayEx = false; try { rw.setTrayTooltip("x") } catch (_: SystemTrayUnsupportedException) { trayEx = true }
        expect(trayEx).toBe(true)
        var autoEx = false; try { rw.setAutostartEnabled(true) } catch (_: ServiceWorkerAutostartUnsupportedException) { autoEx = true }
        expect(autoEx).toBe(true)
        var unregEx = false; try { rw.startFragment<W9UnregisteredFrag>() } catch (_: FragmentNotRegisteredException) { unregEx = true }
        expect(unregEx).toBe(true)
        var multiEx = false; try { rw.startFragment<W9MainFrag>(openAdditionalWindow = true) } catch (_: MultipleWindowsUnsupportedException) { multiEx = true }
        expect(multiEx).toBe(true)
        var dlgEx = false; try { rw.startFragment<W9DlgFrag>() } catch (_: UnsupportedBackendCapabilityException) { dlgEx = true }
        expect(dlgEx).toBe(true)
        rw.performStop()

        val multiFragCheck = W9ConfigurableRuntime(supportsMultipleWindows = true, supportsFragmentLaunch = true)
        val mfw = ServiceWorker()
        mfw.attachAndStart(multiFragCheck, opts)
        var fragMultiEx = false; try { mfw.startFragment<W9SingleWinFrag>(openAdditionalWindow = true) } catch (_: FragmentMultipleWindowsUnsupportedException) { fragMultiEx = true }
        expect(fragMultiEx).toBe(true)
        mfw.performStop()

        val noFragLaunch = W9ConfigurableRuntime(supportsFragmentLaunch = false)
        val nflw = ServiceWorker()
        nflw.attachAndStart(noFragLaunch, opts)
        var launchEx = false; try { nflw.startFragment<W9MainFrag>() } catch (_: ServiceWorkerFragmentLaunchUnsupportedException) { launchEx = true }
        expect(launchEx).toBe(true)
        var closeEx = false; try { nflw.closeFragment<W9MainFrag>() } catch (_: ServiceWorkerFragmentLaunchUnsupportedException) { closeEx = true }
        expect(closeEx).toBe(true)
        nflw.performStop()
    }

    it("covers slow/failing ServiceWorkerModule, ServiceWorkerModuleContext delegates, and ServiceWorkerChannel edge cases", timeoutMs = 15_000L) {
        val rt = W9ConfigurableRuntime()
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt)

        // 1. Failing module onAttach rejects queued KIND_REQUEST with KIND_RESPONSE_ERR
        val failGate = CompletableDeferred<Unit>()
        val failMod = W9SlowModule("w9.fail.mod", failGate, failOnAttach = true)
        ServiceWorkerModuleRegistry.registerFactory(failMod.moduleId) { failMod }
        val w1 = ServiceWorker()
        rt.worker = w1
        w1.attachAndStart(rt, ServiceWorkerOptions(appId = "com.w9.failmod"))
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)
        coroutineScope {
            val reqJob = async { ServiceWorkerExtension.channel.tryRequest<String>("q") }
            delay(20L)
            failGate.complete(Unit)
            expect(reqJob.await().isFailure).toBe(true)
        }
        w1.performStop()
        ServiceWorkerModuleRegistry.clearForTesting()
        ServiceWorkerExtension.resetForTests()

        // 2. Slow module succeeds, queues requests, handles wake & stop, and exposes ModuleContext API
        val rt2 = W9ConfigurableRuntime()
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt2)
        val okGate = CompletableDeferred<Unit>()
        val okMod = W9SlowModule("w9.ok.mod", okGate, failOnAttach = false, failOnStop = false)
        ServiceWorkerModuleRegistry.registerFactory(okMod.moduleId) { okMod }
        val w2 = W9TestWorker()
        rt2.worker = w2
        w2.attachAndStart(rt2, ServiceWorkerOptions(appId = "com.w9.okmod"))
        expect(w2.attachedModules().size).toEqual(1)
        expect(w2.findModule("w9.ok.mod") === okMod).toBe(true)
        expect(w2.findModule("missing")).toBeNull()

        expect(ServiceWorkerExtension.channel.connect()).toBe(true)
        val modMsgs = mutableListOf<String>()
        coroutineScope {
            val queuedMsg = async { ServiceWorkerExtension.channel.send("early-msg") }
            delay(20L)
            okGate.complete(Unit)
            queuedMsg.await()
        }
        val ctx = okMod.capturedCtx!!
        expect(ctx.backendName).toEqual(BackendTarget.Android.displayName)
        expect(ctx.options.appId).toEqual("com.w9.okmod")
        var jobRan = false
        ctx.launch { jobRan = true }.join()
        expect(jobRan).toBe(true)
        ctx.onMessage(String::class) { _, m -> modMsgs.add(m) }
        ctx.onRequest(String::class) { _, r, reply -> reply.send("ctx:$r") }
        expect(ServiceWorkerExtension.channel.request<String>("ping")).toEqual("ctx:ping")
        ctx.openMainWindow("/ctx-r")
        ctx.closeMainWindow()
        ctx.startFragment(W9MainFrag::class)
        expect(rt2.openedRoutes.contains("/ctx-r")).toBe(true)
        expect(rt2.closeMainCount).toEqual(1)
        expect(rt2.launchedRequests.any { it.fragmentId == "w9.main" }).toBe(true)
        w2.notifyPeriodicWake()
        withTimeout(2_000L) { while (okMod.wakeCount == 0) delay(10L) }
        expect(ctx.broadcast("bcast")).toEqual(1)

        // Channel connection listeners, reconnect, sendControl, and incoming request/message error resilience
        val connLog = mutableListOf<Boolean>()
        var reconnectCalls = 0
        val connHandle = ServiceWorkerExtension.channel.onConnectionStateChanged { connLog.add(it) }
        val reconnHandle = ServiceWorkerExtension.channel.onReconnected { reconnectCalls++ }
        ServiceWorkerExtension.channel.disconnect()
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)
        withTimeout(2_000L) { while (reconnectCalls == 0) delay(10L) }
        expect(connLog).toEqual(listOf(false, true))
        connHandle.dispose()
        reconnHandle.dispose()

        expect(ServiceWorkerExtension.channel.sendControl("w9.ctrl", BinaryValue.ofInt(1))).toBe(true)

        // Incoming client request with missing handler -> KIND_RESPONSE_ERR
        val cli = w2.connectedClients.single()
        var missingHandlerErr = false
        try { cli.request<String>(42) } catch (_: ServiceWorkerIpcException) { missingHandlerErr = true }
        expect(missingHandlerErr).toBe(true)

        // Incoming client request handler throws -> KIND_RESPONSE_ERR; succeeds -> response
        val chReqDisp = ServiceWorkerExtension.channel.onRequest(Int::class) { n, reply ->
            if (n < 0) error("neg") else reply.send("ok:$n")
        }
        expect(cli.request<String>(7)).toEqual("ok:7")
        var throwHandlerErr = false
        try { cli.request<String>(-1) } catch (_: ServiceWorkerIpcException) { throwHandlerErr = true }
        expect(throwHandlerErr).toBe(true)
        chReqDisp.dispose()

        // Channel message handler throws, next handler/message still processed
        val okClientMsgs = mutableListOf<String>()
        val dBad = ServiceWorkerExtension.channel.onMessage<String> { if (it == "crash") error("boom") }
        val dGood = ServiceWorkerExtension.channel.onMessage<String> { okClientMsgs.add(it) }
        ctx.broadcast("crash")
        ctx.broadcast("after-crash")
        withTimeout(2_000L) { while (!okClientMsgs.contains("after-crash")) delay(10L) }
        dBad.dispose(); dGood.dispose()

        // sendControl when disconnected & connect fails -> false; send/request when allowSend = false -> throws
        ServiceWorkerExtension.channel.disconnect()
        rt2.allowConnect = false
        expect(ServiceWorkerExtension.channel.sendControl("w9.ctrl", BinaryValue.Null)).toBe(false)
        rt2.allowConnect = true
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)
        rt2.allowSend = false
        var sendFail = false; try { ServiceWorkerExtension.channel.send("x") } catch (_: ServiceWorkerIpcException) { sendFail = true }
        expect(sendFail).toBe(true)
        var reqFail = false; try { ServiceWorkerExtension.channel.request<String>("x") } catch (_: ServiceWorkerIpcException) { reqFail = true }
        expect(reqFail).toBe(true)
        rt2.allowSend = true

        // performStop completes module cleanup cleanly
        w2.performStop()
        expect(okMod.stopCount).toEqual(1)
    }

    it("covers ServiceWorkerUiWindowCoordinator queueing, main/secondary/dialog updates, minimized restore, close callbacks, and shutdown", timeoutMs = 15_000L) {
        runDesktopBlockingTest {
        val rt = W9ConfigurableRuntime(supportsSystemTray = false, supportsOngoingNotification = false)
        val worker = W9TestWorker()
        val factory = W9FakeFactory()

        // Pre-app queued launch request (openAdditionalWindow = true spawns secondary window once event loop starts)
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(fragmentId = "w9.sec", route = "/w9-sec", openAdditionalWindow = true)
        )

        val descriptor = GenericUiAppDescriptor(
            appId = "com.w9.coord",
            appName = "W9Coord",
            mainFragmentClass = W9MainFrag::class,
            mainFragmentFactory = { W9MainFrag() },
            providerInstallers = listOf {
                ServiceWorkerExtension.install(ServiceWorkerOptions(appId = "com.w9.coord", appName = "W9Coord", hasWorker = true))
                ServiceWorkerExtension.registerWorkerFactory { worker }
                ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
            },
            fragmentRegistrations = listOf(
                W9MainFrag::class to { _ -> W9MainFrag() },
                W9SecFrag::class to { _ -> W9SecFrag() },
                W9DlgFrag::class to { _ -> W9DlgFrag() },
                W9SingleWinFrag::class to { _ -> W9SingleWinFrag() }
            ),
            fragmentIds = mapOf(
                W9MainFrag::class to "w9.main",
                W9SecFrag::class to "w9.sec",
                W9DlgFrag::class to "w9.dlg",
                W9SingleWinFrag::class to "w9.single"
            ),
            fragmentRoutes = mapOf(
                W9MainFrag::class to "/w9-main",
                W9SecFrag::class to "/w9-sec",
                W9DlgFrag::class to "/w9-dlg",
                W9SingleWinFrag::class to "/w9-single"
            ),
            fragmentMetadata = mapOf(
                W9DlgFrag::class to FragmentMetadata(fragmentId = "w9.dlg", route = "/w9-dlg", dialog = true)
            )
        )

        val app = GenericUiLaunchSequence.launch(
            factory = factory,
            args = emptyArray(),
            descriptor = descriptor,
            isSystemTarget = true
        ) as Application

        // Pre-app queued W9SecFrag flushed during onAppEventLoopStarted
        withTimeout(2_000L) {
            while (ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests() != 1) {
                GenericUiThreading.flushAllQueues()
                delay(10L)
            }
        }
        expect(ServiceWorkerUiWindowCoordinator.hasOpenCoordinatorFragments(app)).toBe(true)

        // Update existing secondary window (minimize + hide first, then re-launch without openAdditionalWindow)
        val secWin = ServiceWorkerUiWindowCoordinator.activeSecondaryWindowsForTests().single()
        secWin.setWindowState(WindowState.MINIMIZED)
        secWin.hide()
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(
                fragmentId = "w9.sec",
                arguments = FragmentBundle.of("k" to "v2"),
                openAdditionalWindow = false,
                bringToFront = true
            )
        )
        expect(secWin.getWindowState()).toEqual(WindowState.NORMAL)
        expect(secWin.fragmentContainer?.currentFragment?.arguments?.getString("k")).toEqual("v2")

        // Open additional secondary window of W9MainFrag
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(fragmentId = "w9.main", openAdditionalWindow = true)
        )
        expect(ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests()).toEqual(2)

        // Launch dialog fragment then re-launch to update existing dialog
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(fragmentId = "w9.dlg", arguments = FragmentBundle.of("step" to 1))
        )
        expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(1)
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(fragmentId = "w9.dlg", arguments = FragmentBundle.of("step" to 2))
        )
        expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(1)

        // Launch W9SingleWinFrag into main window (pushFragment, then clearTask = true)
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(fragmentId = "w9.single", clearTask = false)
        )
        expect(app.mainWindow.fragmentContainer?.currentFragment is W9SingleWinFrag).toBe(true)
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(fragmentId = "w9.sec", clearTask = true)
        )
        expect(app.mainWindow.fragmentContainer?.currentFragment is W9SecFrag).toBe(true)

        // Minimize main window and re-launch main fragment
        app.mainWindow.setWindowState(WindowState.MINIMIZED)
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(fragmentId = "w9.main", arguments = FragmentBundle.of("r" to "1"))
        )
        expect(app.mainWindow.getWindowState()).toEqual(WindowState.NORMAL)

        // Trigger secondary window close request callback (user clicking close button)
        val secNative = secWin.nativeImpl as W9FakeWindowNative
        expect(secNative.onCloseRequested?.invoke()).toBe(true)
        expect(ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests()).toEqual(1)

        // Reconnect channel triggers resendCoordinatorMounts()
        ServiceWorkerExtension.channel.disconnect()
        expect(ServiceWorkerExtension.channel.connect()).toBe(true)
        delay(30L)

        // Wrong app shutdown is ignored, real app shutdown cleans up remaining secondary & dialog windows
        ServiceWorkerUiWindowCoordinator.onAppShutdown(null)
        expect(ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests()).toEqual(0)
        expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(0)
        expect(ServiceWorkerUiWindowCoordinator.hasOpenCoordinatorFragments(app)).toBe(false)
        worker.performStop()
        }
    }
}

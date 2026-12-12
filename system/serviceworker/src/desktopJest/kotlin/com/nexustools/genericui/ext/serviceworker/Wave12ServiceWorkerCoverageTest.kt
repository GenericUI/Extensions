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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean

private class W12MainFrag : Fragment() {
    init {
        pageTitle = "W12 Main"
        routeKey = "/w12-main"
    }
}

private class W12SecFrag : Fragment() {
    override val windowChromePreference: WindowChromePreference = WindowChromePreference.BORDERLESS
    init {
        pageTitle = "W12 Secondary"
        routeKey = "/w12-sec"
    }
}

private class W12DlgFrag : Fragment() {
    override val windowChromePreference: WindowChromePreference = WindowChromePreference.CUSTOM_OVERLAY_CHROME
    init {
        pageTitle = "W12 Dialog"
        routeKey = "/w12-dlg"
    }
}

private class W12Worker : ServiceWorker() {
    var launchedJobRan = false
    fun runWorkerJob() = launch { launchedJobRan = true }
    fun callSyncHelpers() {
        notifyPeriodicWake()
    }
}

private class W12MinimalPlatformRuntime(
    override val isSupported: Boolean = true,
    override val supportsMultipleWindows: Boolean = false,
    override val supportsFragmentLaunch: Boolean = false,
    override val supportsDialogFragments: Boolean = false,
    override val supportsSystemTray: Boolean = false,
    override val supportsOngoingNotification: Boolean = false,
    override val supportsAutostart: Boolean = false
) : ServiceWorkerPlatformRuntime {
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

private class W12Module(
    override val moduleId: String,
    private val attachGate: CompletableDeferred<Unit>? = null,
    private val failAttach: Boolean = false,
    private val failStop: Boolean = false
) : ServiceWorkerModule {
    var ctx: ServiceWorkerModuleContext? = null
    var stopCount = 0
    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        ctx = context
        attachGate?.await()
        if (failAttach) throw IllegalStateException("w12-attach-fail")
        context.onMessage<String> { _, _ -> }
        context.onRequest<String> { _, req, reply -> reply.send("m:$req") }
        context.onRequest<Int, String> { _, v ->
            if (v < 0) throw IllegalArgumentException("w12-neg")
            "i:$v"
        }
    }

    override suspend fun onStop(context: ServiceWorkerModuleContext) {
        stopCount++
        if (failStop) throw IllegalStateException("w12-stop-fail")
    }
}

private class W12NoopModule(override val moduleId: String) : ServiceWorkerModule

private class W12RuntimeHost(
    override val isSupported: Boolean = true,
    override val supportsMultipleWindows: Boolean = true,
    override val supportsFragmentLaunch: Boolean = true,
    override val supportsDialogFragments: Boolean = true,
    override val supportsSystemTray: Boolean = false,
    override val supportsOngoingNotification: Boolean = false,
    override val supportsAutostart: Boolean = true
) : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {
    override val backendName: String = BackendTarget.Swing.displayName

    @Volatile var connected = false
    @Volatile var allowSend = true
    @Volatile var allowSendToClient = true
    @Volatile var worker: ServiceWorker? = null
    @Volatile var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    @Volatile var connectionChanged: ((Boolean) -> Unit)? = null
    val sentEnvelopes = mutableListOf<ServiceWorkerEnvelope>()
    val launched = mutableListOf<ServiceWorkerFragmentLaunchRequest>()
    val closed = mutableListOf<Pair<String, String?>>()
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
        connected = true
        worker?.dispatchClientConnected("w12-cli")
        onConnectionChanged(true)
        return true
    }

    override suspend fun disconnectClient() {
        if (connected) {
            connected = false
            connectionChanged?.invoke(false)
            worker?.dispatchClientDisconnected("w12-cli")
        }
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected || !allowSend) return false
        worker?.dispatchIncomingEnvelope("w12-cli", envelope.copy(clientId = "w12-cli"))
        return true
    }

    override fun updateNotification(title: String, text: String, subText: String?, icon: ResourceID?, actions: List<ServiceWorkerNotificationAction>) {}
    override fun updateTray(iconPathOrUrl: String?, iconResource: ResourceID?, tooltip: String?, badgeText: String?, menu: ContextMenu?, onClick: (() -> Unit)?, macosIconPathOrUrl: String?) {}
    override fun openMainWindow(route: String?) {}
    override fun closeMainWindow() {}
    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) {
        launched.add(request)
        ServiceWorkerUiWindowCoordinator.handleLaunchFragment(request)
    }
    override fun requestCloseFragment(fragmentId: String, instanceId: String?) {
        closed.add(fragmentId to instanceId)
        ServiceWorkerUiWindowCoordinator.handleCloseFragment(fragmentId, instanceId)
    }
    override fun stopSelf() {}
    override fun exitApplication(exitCode: Int) {}
    override fun isAutostartEnabled(): Boolean = false
    override fun setAutostartEnabled(enabled: Boolean): Boolean = false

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

private open class W12StubNative(val tag: String) : NativeImpl<Any> {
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

private class W12FakeContainerNative(prefix: String) : W12StubNative(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W12FakeWindowNative : W12StubNative("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    var showCalls = 0
    var restoreCalls = 0
    var bringToFrontCalls = 0
    var closeCalls = 0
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
    override fun setWindowState(state: WindowState) {
        if (this.state == WindowState.MINIMIZED && state == WindowState.NORMAL) {
            restoreCalls++
        }
        this.state = state
    }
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
    override fun bringToFront() { bringToFrontCalls++ }
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
}

private class W12FakeDialogNative : W12StubNative("dialog"), DialogWindowNativeImpl<Any> {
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

private class W12FakeAppNative : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = "w12-app"
    override var isDisposed: Boolean = false
    private var mode = ThemeMode.AUTO
    var exitCalls = 0
    override fun dispose() { isDisposed = true }
    override fun setThemeMode(mode: ThemeMode) { this.mode = mode }
    override fun getThemeMode(): ThemeMode = mode
    override fun runEventLoop(onStarted: () -> Unit) { onStarted() }
    override fun exitApplication(exitCode: Int) { exitCalls++ }
}

private class W12FakeNetMonitor : NetworkMonitorNativeImpl {
    override var isDisposed = false
    override fun dispose() { isDisposed = true }
    override fun isOnline(): Boolean = true
    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
}

private class W12FakeFactory : NativeFactory {
    val windows = mutableListOf<W12FakeWindowNative>()
    val dialogs = mutableListOf<W12FakeDialogNative>()
    val apps = mutableListOf<W12FakeAppNative>()
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = W12FakeAppNative().also { apps.add(it) }
    override fun createWindow(): WindowNativeImpl<*> = W12FakeWindowNative().also { windows.add(it) }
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W12FakeContainerNative(classPrefix)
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
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = W12FakeDialogNative().also { dialogs.add(it) }
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = W12FakeNetMonitor()
}

@JestSuite
val wave12ServiceWorkerCoverageSuite: JestSuiteNode = jestSuite("Wave12ServiceWorkerCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        Application.current = null
        FragmentRegistry.registerMetadata(W12MainFrag::class, FragmentMetadata(fragmentId = "w12.main", route = "/w12-main", multipleWindows = true))
        FragmentRegistry.registerNoArg(W12MainFrag::class) { W12MainFrag() }
        FragmentRegistry.registerMetadata(W12SecFrag::class, FragmentMetadata(fragmentId = "w12.sec", route = "/w12-sec", multipleWindows = true))
        FragmentRegistry.registerNoArg(W12SecFrag::class) { W12SecFrag() }
        FragmentRegistry.registerMetadata(W12DlgFrag::class, FragmentMetadata(fragmentId = "w12.dlg", route = "/w12-dlg", dialog = true, multipleWindows = false))
        FragmentRegistry.registerNoArg(W12DlgFrag::class) { W12DlgFrag() }
    }

    afterEach {
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        Application.current?.dispose()
        Application.current = null
        GenericUI.activeFactory = savedFactory
    }

    it("covers ServiceWorkerPlatformRuntime.DefaultImpls, ServiceWorkerModule.DefaultImpls, ServiceWorkerModuleContext, ServiceWorkerClient, and ServiceWorker edge cases", timeoutMs = 15_000L) {
        // 1. ServiceWorkerPlatformRuntime.DefaultImpls
        val minRt = W12MinimalPlatformRuntime()
        val opts = ServiceWorkerOptions(appId = "com.w12.sw", appName = "W12App")
        expect(minRt.prepareDesktopMainLaunch(emptyArray(), opts, "w12-sw")).toBe(true)
        expect(minRt.runDesktopWorkerMain(emptyArray(), opts, { W12Worker() }, {}, {}, {}, "w12-main")).toBe(0)
        expect(minRt.ensureBackgroundStarted(opts, null)).toBe(true)
        expect(minRt.isAutostartEnabled(opts)).toBe(false)
        expect(minRt.setAutostartEnabled(opts, true)).toBe(false)
        minRt.openMainWindowFromHost(opts, "/home")
        minRt.closeMainWindowFromHost(opts)
        minRt.onMainAppShutdown()
        expect(minRt.currentBackendTarget()).toBeNull()
        expect(minRt.activeWorker()).toBeNull()
        minRt.resetForTests()

        // 2. ServiceWorkerModule.DefaultImpls + ServiceWorkerModuleContext + ServiceWorker detached guards
        ServiceWorkerExtension.installRuntimeOverrideForTests(
            W12MinimalPlatformRuntime(supportsAutostart = true)
        )
        val detachedWorker = W12Worker()
        expect(detachedWorker.supportsMultipleWindows).toBe(ServiceWorkerExtension.supportsMultipleWindows)
        expect(detachedWorker.supportsDialogFragments).toBe(ServiceWorkerExtension.supportsDialogFragments)
        expect(detachedWorker.supportsAutostart).toBe(ServiceWorkerExtension.supportsAutostart)
        expect(detachedWorker.isAutostartEnabled()).toBe(ServiceWorkerExtension.isAutostartEnabled())
        var autostartFailed = false
        try {
            detachedWorker.setAutostartEnabled(false)
        } catch (_: ServiceWorkerAutostartUnsupportedException) {
            autostartFailed = true
        }
        expect(autostartFailed).toBe(true)
        ServiceWorkerExtension.installRuntimeOverrideForTests(W12RuntimeHost())
        detachedWorker.openMainWindow("/detached")
        detachedWorker.callSyncHelpers()
        var detachedDispatchErr = false
        try { detachedWorker.dispatchClientConnected("c-detached") } catch (_: ServiceWorkerIpcException) { detachedDispatchErr = true }
        expect(detachedDispatchErr).toBe(true)
        var detachedSendErr = false
        try { detachedWorker.sendToFragment<W12MainFrag>("hi") } catch (_: ServiceWorkerIpcException) { detachedSendErr = true }
        expect(detachedSendErr).toBe(true)
        var detachedStartErr = false
        try { detachedWorker.startFragmentAndAwait<W12MainFrag>(timeoutMs = 20L) } catch (_: ServiceWorkerIpcException) { detachedStartErr = true }
        expect(detachedStartErr).toBe(true)

        val noopMod = W12NoopModule("w12.noop")
        val fullMod = W12Module("w12.full")
        ServiceWorkerModuleRegistry.register(noopMod)
        ServiceWorkerModuleRegistry.register(fullMod)

        val rt = W12RuntimeHost(supportsSystemTray = false, supportsOngoingNotification = false)
        ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
        val worker = W12Worker()
        rt.worker = worker
        worker.attachAndStart(rt, opts)
        val channel = ServiceWorkerChannel({ rt }, { opts })
        try {
            expect(channel.connect()).toBe(true)
            withTimeout(3_000L) {
                while (fullMod.ctx == null) delay(10L)
            }
            val ctx = fullMod.ctx!!
            expect(ctx.backendTarget).toEqual(BackendTarget.Swing)
            worker.runWorkerJob()
            worker.callSyncHelpers()
            // Wait briefly for coroutine job & periodic wake dispatch
            withTimeout(2_000L) { while (!worker.launchedJobRan) delay(10L) }

            // Repeated dispatchClientConnected returns existing connected client
            val c1 = worker.dispatchClientConnected("w12-cli")
            val c2 = worker.dispatchClientConnected("w12-cli")
            expect(c1 === c2).toBe(true)

            // ServiceWorkerClient direct request / failure / close control branches
            val clientReqDisp = channel.onRequest<String> { req, reply ->
                if (req == "fail-client") reply.fail("") else reply.send("ok:$req")
            }
            expect(c1.request<String>("ping")).toEqual("ok:ping")
            var cliErr = false
            try { c1.request<String>("fail-client") } catch (_: ServiceWorkerIpcException) { cliErr = true }
            expect(cliErr).toBe(true)
            rt.allowSendToClient = false
            var cliSendFail = false
            try { c1.request<String>("ping") } catch (_: ServiceWorkerIpcException) { cliSendFail = true }
            expect(cliSendFail).toBe(true)
            rt.allowSendToClient = true
            expect(c1.sendControlCloseFragment("w12.sec", "inst-1")).toBe(true)
            clientReqDisp.dispose()

            // ServiceWorkerClient when disconnected
            c1.isConnected = false
            expect(c1.sendControlCloseFragment("w12.sec")).toBe(false)
            expect(ctx.sendToClient("w12-cli", "nope")).toBe(false)
            var cliDisconnErr = false
            try { c1.request<String>("ping") } catch (_: ServiceWorkerIpcException) { cliDisconnErr = true }
            expect(cliDisconnErr).toBe(true)
            c1.isConnected = true

            // Fragment message & request handlers (including exception -> reply.fail) + malformed control payloads
            val fMsgDisp = worker.onFragmentMessage<W12SecFrag, String> { _, _ -> }
            val fReqDisp = worker.onFragmentRequest<W12SecFrag, String> { _, payload, reply ->
                if (payload == "throw") throw IllegalStateException("frag-boom")
                reply.send("f:$payload")
            }
            val fTypedReqDisp = worker.onFragmentRequest<W12SecFrag, Int, String> { _, n -> "n:$n" }
            worker.dispatchIncomingEnvelope(
                "w12-cli",
                ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w12-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = BinaryValue.Null)
            )
            worker.dispatchIncomingEnvelope(
                "w12-cli",
                ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w12-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_UNMOUNTED, payload = BinaryValue.Null)
            )
            // Route-only mount fallback
            val routeMountPayload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("/w12-sec", "", "/w12-sec")
            worker.dispatchIncomingEnvelope(
                "w12-cli",
                ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w12-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = routeMountPayload)
            )
            expect(worker.isFragmentActive<W12SecFrag>()).toBe(true)
            expect(worker.activeFragments<W12SecFrag>().size).toBe(1)
            fMsgDisp.dispose()
            fReqDisp.dispose()
            fTypedReqDisp.dispose()

            // Channel request/tryRequest + throwing handler + targeted vs untargeted request routing
            val chTargeted = channel.onRequestForFragment("w12.sec", String::class) { _, r -> r.send("targeted") }
            val chWildcard = channel.onRequest<String> { _, r -> r.send("wild") }
            expect(worker.requestFromFragment(W12SecFrag::class, "hi", String::class)).toEqual("targeted")
            chTargeted.dispose()
            expect(worker.requestFromFragment(W12SecFrag::class, "hi", String::class)).toEqual("wild")
            chWildcard.dispose()

            // ServiceWorkerModuleContext startFragment<F> & startFragmentAndAwait<F> & onRequest<T, R> error
            ctx.startFragment<W12SecFrag>(args = FragmentBundle.of("x" to 1))
            var ctxAwaitTimeout = false
            try {
                ctx.startFragmentAndAwait<W12MainFrag>(timeoutMs = 25L)
            } catch (_: ServiceWorkerIpcException) {
                ctxAwaitTimeout = true
            }
            expect(ctxAwaitTimeout).toBe(true)
            val negRes = channel.tryRequest<String>(-5)
            expect(negRes.isFailure).toBe(true)

            // Waiter cancellation on performStop + module attach/stop lifecycle
            channel.disconnect()
        } finally {
            channel.disconnect()
            channel.reset()
            worker.performStop()
        }

        // Attach failure propagation + clean deferred attach/stop lifecycle
        ServiceWorkerModuleRegistry.clearForTesting()
        val failAttachMod = W12Module("w12.failAttach", failAttach = true)
        ServiceWorkerModuleRegistry.register(failAttachMod)
        val failWorker = W12Worker()
        var attachThrew = false
        try {
            failWorker.attachAndStart(rt, opts)
        } catch (_: IllegalStateException) {
            attachThrew = true
        } finally {
            failWorker.performStop()
        }
        expect(attachThrew).toBe(true)

        ServiceWorkerModuleRegistry.clearForTesting()
        val gate = CompletableDeferred<Unit>()
        val gatedMod = W12Module("w12.gatedStop", attachGate = gate, failStop = false)
        ServiceWorkerModuleRegistry.register(gatedMod)
        val stopWorker = W12Worker()
        stopWorker.attachAndStart(rt, opts)
        gate.complete(Unit)
        withTimeout(2_000L) { while (gatedMod.ctx == null) delay(10L) }
        stopWorker.performStop()
        expect(gatedMod.stopCount).toBe(1)
        ServiceWorkerModuleRegistry.clearForTesting()
    }

    it("covers ServiceWorkerChannel window control commands and ServiceWorkerUiWindowCoordinator lifecycle branches", timeoutMs = 15_000L) {
        val factory = W12FakeFactory()
        GenericUI.initialize(factory)

        val rt = W12RuntimeHost()
        val worker = W12Worker()
        val opts = ServiceWorkerOptions(appId = "com.w12.coord", appName = "W12Coord", hasWorker = true)

        val descriptor = GenericUiAppDescriptor(
            appId = "com.w12.coord",
            appName = "W12Coord",
            mainFragmentClass = W12MainFrag::class,
            mainFragmentFactory = { W12MainFrag() },
            providerInstallers = listOf {
                ServiceWorkerExtension.install(opts)
                ServiceWorkerExtension.registerWorkerFactory { worker }
                ServiceWorkerExtension.installRuntimeOverrideForTests(rt)
            },
            fragmentRegistrations = listOf(
                W12MainFrag::class to { _ -> W12MainFrag() },
                W12SecFrag::class to { _ -> W12SecFrag() },
                W12DlgFrag::class to { _ -> W12DlgFrag() }
            ),
            fragmentIds = mapOf(
                W12MainFrag::class to "w12.main",
                W12SecFrag::class to "w12.sec",
                W12DlgFrag::class to "w12.dlg"
            ),
            fragmentRoutes = mapOf(
                W12MainFrag::class to "/w12-main",
                W12SecFrag::class to "/w12-sec",
                W12DlgFrag::class to "/w12-dlg"
            ),
            fragmentMetadata = mapOf(
                W12SecFrag::class to FragmentMetadata(fragmentId = "w12.sec", route = "/w12-sec", multipleWindows = true),
                W12DlgFrag::class to FragmentMetadata(fragmentId = "w12.dlg", route = "/w12-dlg", dialog = true, multipleWindows = false)
            )
        )

        val app = GenericUiLaunchSequence.launch(
            factory = factory,
            args = emptyArray(),
            descriptor = descriptor,
            isSystemTarget = true
        ) as Application

        try {
            withTimeout(2_000L) {
                while (!ServiceWorkerExtension.channel.isConnected) delay(10L)
            }
            // Queue launch request while app is prepared / test activeSecondaryWindowsForTests & activeDialogWindowsForTests
            val coord = ServiceWorkerUiWindowCoordinator
            expect(coord.activeSecondaryWindowsForTests().isEmpty()).toBe(true)
            expect(coord.activeDialogWindowsForTests().isEmpty()).toBe(true)

            // Launch secondary & dialog windows, then inspect lists/counts and re-show hidden secondary/dialog
            coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w12.sec", route = "/w12-sec", openAdditionalWindow = true))
            coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w12.dlg", route = "/w12-dlg", openAdditionalWindow = false))
            expect(coord.activeSecondaryWindowCountForTests()).toBe(1)
            expect(coord.activeSecondaryWindowsForTests().size).toBe(1)
            expect(coord.activeDialogWindowCountForTests()).toBe(1)
            expect(coord.activeDialogWindowsForTests().size).toBe(1)

            // Hide secondary & dialog and re-launch to hit re-show branches
            factory.windows.last().visibleFlag = false
            factory.dialogs.last().visibleFlag = false
            coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w12.sec", route = "/w12-sec", openAdditionalWindow = false))
            coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w12.dlg", route = "/w12-dlg", openAdditionalWindow = false))

            // Channel CONTROL_OPEN_MAIN_WINDOW when mainWindow is hidden and MINIMIZED -> show + restore + bringToFront
            Application.current = app
            val mainWinNative = factory.windows.first()
            app.mainWindow.hide()
            app.mainWindow.minimize()
            expect(app.mainWindow.isVisible).toBe(false)
            expect(ServiceWorkerExtension.channel.isConnected).toBe(true)
            rt.incomingToClient?.invoke(
                ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, typeId = ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW, payload = BinaryValue.ofString("/w12-r"))
            )
            GenericUiThreading.flushAllQueues()
            expect(mainWinNative.visibleFlag).toBe(true)
            expect(mainWinNative.restoreCalls >= 1).toBe(true)
            expect(mainWinNative.bringToFrontCalls >= 1).toBe(true)

            // Shutdown ignores unrelated app, then cleans up active app
            val otherApp = Application(title = "Other")
            coord.onAppShutdown(otherApp)
            expect(coord.activeSecondaryWindowCountForTests()).toBe(1)
            coord.onAppShutdown(app)
            expect(coord.activeSecondaryWindowCountForTests()).toBe(0)
            expect(coord.activeDialogWindowCountForTests()).toBe(0)
        } finally {
            ServiceWorkerExtension.channel.disconnect()
            ServiceWorkerExtension.channel.reset()
            worker.performStop()
            ServiceWorkerUiWindowCoordinator.onAppShutdown(app)
        }
    }
}

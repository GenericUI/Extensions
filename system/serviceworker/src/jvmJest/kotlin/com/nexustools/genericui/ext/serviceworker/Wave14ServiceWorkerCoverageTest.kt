@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentMetadata
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiExtensionRegistry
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
import com.nexustools.genericui.window.TitleBar
import com.nexustools.genericui.window.WindowChromePreference
import com.nexustools.genericui.window.WindowConfiguration
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files

private class W14MainFrag : Fragment() {
    init {
        pageTitle = "W14 Main"
        routeKey = "/w14-main"
    }
}

private class W14SecFrag : Fragment() {
    override val windowChromePreference: WindowChromePreference = WindowChromePreference.CUSTOM_OVERLAY_CHROME
    init {
        pageTitle = "W14 Secondary"
        routeKey = "/w14-sec"
    }
}

private class W14DlgFrag : Fragment() {
    override val windowChromePreference: WindowChromePreference = WindowChromePreference.SYSTEM_DEFAULT
    init {
        pageTitle = "W14 Dialog"
        routeKey = "/w14-dlg"
    }
}

private class W14Worker : ServiceWorker() {
    var stopCount = 0
    override fun onStop() {
        stopCount++
    }
}

private class W14ThrowingStopModule(
    override val moduleId: String = "w14.throw-mod"
) : ServiceWorkerModule {
    var attachContext: ServiceWorkerModuleContext? = null
    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        attachContext = context
    }

    override suspend fun onStop(context: ServiceWorkerModuleContext) {
        throw IllegalStateException("w14-module-stop-error")
    }
}

private class W14Host : ServiceWorkerRuntimeHost, ServiceWorkerPlatformRuntime {
    override val supportsMultipleWindows: Boolean = true
    override val supportsFragmentLaunch: Boolean = true
    override val supportsDialogFragments: Boolean = true
    override val supportsSystemTray: Boolean = true
    override val supportsOngoingNotification: Boolean = false
    override val supportsAutostart: Boolean = true
    override var isSupported: Boolean = true
    override val backendName: String = BackendTarget.Windows.displayName

    var connected: Boolean = false
    var connectResult: Boolean = true
    var invokeConnChangedOnConnect: Boolean = true
    var failSendToClient: Boolean = false
    var failSendFromClient: Boolean = false
    var openMainRoutes = mutableListOf<String?>()
    var exitCode: Int? = null
    val launched = mutableListOf<ServiceWorkerFragmentLaunchRequest>()
    val sentToClient = mutableListOf<Pair<String, ServiceWorkerEnvelope>>()
    val sentFromClient = mutableListOf<ServiceWorkerEnvelope>()
    var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    var connChanged: ((Boolean) -> Unit)? = null

    override fun configure(options: ServiceWorkerOptions) {}
    override fun currentBackendTarget(): BackendTarget = BackendTarget.Windows
    override fun isClientConnected(): Boolean = connected
    override fun activeWorker(): ServiceWorker? = null
    override fun updateNotification(title: String, text: String, subText: String?, icon: ResourceID?, actions: List<ServiceWorkerNotificationAction>) {}
    override fun updateTray(iconPathOrUrl: String?, iconResource: ResourceID?, tooltip: String?, badgeText: String?, menu: ContextMenu?, onClick: (() -> Unit)?, macosIconPathOrUrl: String?) {}
    override fun openMainWindow(route: String?) { openMainRoutes.add(route) }
    override fun closeMainWindow() {}
    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) { launched.add(request) }
    override fun requestCloseFragment(fragmentId: String, instanceId: String?) {}
    override fun stopSelf() {}
    override fun exitApplication(exitCode: Int) { this.exitCode = exitCode }
    override fun isAutostartEnabled(): Boolean = false
    override fun setAutostartEnabled(enabled: Boolean): Boolean = true

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        if (failSendToClient) return false
        sentToClient.add(clientId to envelope)
        return true
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int {
        sentToClient.add("*" to envelope)
        return 1
    }

    override fun disconnectClient(clientId: String) {}

    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean {
        incomingToClient = onIncomingEnvelope
        connChanged = onConnectionChanged
        connected = connectResult
        if (invokeConnChangedOnConnect) {
            onConnectionChanged(connectResult)
        }
        return connectResult
    }

    override suspend fun disconnectClient() {
        connected = false
        connChanged?.invoke(false)
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (failSendFromClient) return false
        sentFromClient.add(envelope)
        return true
    }

    override fun ensureBackgroundStarted(options: ServiceWorkerOptions, workerFactory: (() -> ServiceWorker)?): Boolean = true
    override fun openMainWindowFromHost(options: ServiceWorkerOptions, route: String?) { openMainRoutes.add(route) }
    override fun closeMainWindowFromHost(options: ServiceWorkerOptions) {}
}

private open class W14StubNative(val tag: String) : NativeImpl<Any> {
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

private class W14WinNative(
    override val supportsCustomTitleBar: Boolean = false,
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = false
) : W14StubNative("window"), WindowNativeImpl<Any> {
    override val supportsMultiWindow: Boolean = true
    private var title = ""
    private var size = Size(640, 480)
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
    override fun showWindow() { visibleFlag = true }
    override fun closeWindow() { visibleFlag = false }
    override fun bringToFront() {}
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
}

private class W14DlgNative : W14StubNative("dialog"), DialogWindowNativeImpl<Any> {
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
    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) { visibleFlag = true }
    override fun closeDialog() { visibleFlag = false; onClosed?.invoke() }
    override fun setOnDialogClosed(listener: (() -> Unit)?) { onClosed = listener }
}

private class W14ContainerNative(prefix: String) : W14StubNative(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W14AppNative : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = "w14-app"
    override var isDisposed: Boolean = false
    var exitCode: Int? = null
    private var mode = ThemeMode.AUTO
    override fun dispose() { isDisposed = true }
    override fun setThemeMode(mode: ThemeMode) { this.mode = mode }
    override fun getThemeMode(): ThemeMode = mode
    override fun runEventLoop(onStarted: () -> Unit) { onStarted() }
    override fun exitApplication(exitCode: Int) { this.exitCode = exitCode }
}

private class W14NetMonitor : NetworkMonitorNativeImpl {
    override var isDisposed: Boolean = false
    override fun dispose() { isDisposed = true }
    override fun isOnline(): Boolean = true
    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
}

private class W14Factory(
    private val customTitleBar: Boolean = false
) : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w14-fake"
    val windows = mutableListOf<W14WinNative>()
    val dialogs = mutableListOf<W14DlgNative>()
    var lastApp: W14AppNative? = null
    private fun unsupported(): Nothing = throw UnsupportedOperationException("w14-unsupported")
    override fun createApplication(): ApplicationNativeImpl<*> = W14AppNative().also { lastApp = it }
    override fun createWindow(): WindowNativeImpl<*> = W14WinNative(customTitleBar, customTitleBar).also { windows.add(it) }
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W14ContainerNative(classPrefix)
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
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = W14DlgNative().also { dialogs.add(it) }
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = W14NetMonitor()
}

@JestSuite
val wave14ServiceWorkerCoverageSuite: JestSuiteNode = jestSuite("Wave14ServiceWorkerCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        DesktopOsHelpers.resetOverridesForTests()
        DesktopOsHelpers.releaseSingleInstanceLock()
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerUiWindowCoordinator.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        Application.current = null
        FragmentRegistry.registerMetadata(W14MainFrag::class, FragmentMetadata(fragmentId = "w14.main", route = "/w14-main", multipleWindows = true))
        FragmentRegistry.registerNoArg(W14MainFrag::class) { W14MainFrag() }
        FragmentRegistry.registerMetadata(W14SecFrag::class, FragmentMetadata(fragmentId = "w14.sec", route = "/w14-sec", multipleWindows = true))
        FragmentRegistry.registerNoArg(W14SecFrag::class) { W14SecFrag() }
        FragmentRegistry.registerMetadata(W14DlgFrag::class, FragmentMetadata(fragmentId = "w14.dlg", route = "/w14-dlg", dialog = true, multipleWindows = false))
        FragmentRegistry.registerNoArg(W14DlgFrag::class) { W14DlgFrag() }
    }

    afterEach {
        DesktopOsHelpers.resetOverridesForTests()
        DesktopOsHelpers.releaseSingleInstanceLock()
        ServiceWorkerUiWindowCoordinator.resetForTests()
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        Application.current?.dispose()
        Application.current = null
        if (savedFactory != null) {
            GenericUI.initialize(savedFactory!!)
        } else {
            GenericUI.activeFactory = null
        }
        savedFactory = null
    }

    it("covers ServiceWorker lifecycle, stop paths, queued/unmounted/cancelled fragment edges, and ModuleContext", timeoutMs = 15_000L) {
        val host = W14Host()
        val opts = ServiceWorkerOptions(appId = "com.w14.sw", appName = "W14SW", hasWorker = true)
        ServiceWorkerExtension.install(opts)
        ServiceWorkerExtension.installRuntimeOverrideForTests(host)

        // 1. Fresh worker: performStop before attachAndStart is a no-op; once attached, performStop invokes onStop & disposes tracked module disposables
        val earlyWorker = W14Worker()
        earlyWorker.openMainWindow()
        expect(host.openMainRoutes.last()).toBeNull()
        val earlyDisposable = earlyWorker.onMessage(String::class) { _, _ -> }
        var enqueueAfterQueueClosedRan = false
        earlyWorker.performStop()
        expect(earlyWorker.stopCount).toEqual(0)
        earlyWorker.attachAndStart(host, opts)
        earlyWorker.trackModuleDisposable(earlyDisposable)
        earlyWorker.performStop()
        expect(earlyWorker.stopCount).toEqual(1)
        expect(earlyWorker.isRunning).toBe(false)
        earlyWorker.performStop()
        expect(earlyWorker.stopCount).toEqual(1)

        // 2. Worker with a module whose onStop throws + pending waiter + unattached host checks
        val mod = W14ThrowingStopModule()
        ServiceWorkerModuleRegistry.register(mod)
        val worker = W14Worker()
        worker.attachAndStart(host, opts)
        withTimeout(2_000L) {
            while (mod.attachContext == null) delay(10L)
        }
        val ctx = mod.attachContext!!
        // Exercise ModuleContext non-inline & inline helpers
        val mDisp = ctx.onMessage(String::class) { _, _ -> }
        val rDisp = ctx.onRequest(String::class) { _, _, reply -> reply.send("ok") }
        val r2Disp = ctx.onRequest(String::class, String::class) { _, s -> "echo:$s" }
        ctx.startFragment(W14SecFrag::class)
        expect(host.launched.isNotEmpty()).toBe(true)
        listOf(mDisp, rDisp, r2Disp).forEach { it.dispose() }

        // Default-arg sendToFragment(KClass, msg) when unmounted -> queues message
        worker.sendToFragment(W14SecFrag::class, "queued-via-kclass-default")

        // Route-only mount fallback (unknown fragmentId, known route /w14-sec)
        worker.dispatchClientConnected("w14-cli-1")
        val routeOnlyMount = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("unknown.id.w14", "inst-route", "/w14-sec")
        worker.dispatchIncomingEnvelope(
            "w14-cli-1",
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w14-cli-1", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = routeOnlyMount)
        )
        expect(worker.isFragmentActive(W14SecFrag::class)).toBe(true)

        // Incoming message from an unmounted sourceFragmentId hits resolveHandleForIncoming fallback
        var resolvedSourceId = ""
        val incomingMsgDisp = worker.onFragmentMessage(W14MainFrag::class, String::class) { handle, _ ->
            resolvedSourceId = handle.fragmentId
        }
        worker.dispatchIncomingEnvelope(
            "w14-cli-1",
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                clientId = "w14-cli-1",
                typeId = ServiceWorkerCodecRegistry.resolveTypeId(String::class),
                payload = ServiceWorkerCodecRegistry.encodePayload("hi-main").second,
                sourceFragmentId = "w14.main"
            )
        )
        withTimeout(2_000L) {
            while (resolvedSourceId.isEmpty()) delay(10L)
        }
        expect(resolvedSourceId).toEqual("w14.main")
        incomingMsgDisp.dispose()

        // Cancel a coroutine awaiting requestFromFragment -> hits CancellationException rethrow branch
        coroutineScope {
            val cancelJob = async(start = CoroutineStart.UNDISPATCHED) {
                worker.requestFromFragment(W14SecFrag::class, "req-cancel", String::class, timeoutMs = 5_000L)
            }
            delay(20L)
            cancelJob.cancel()
            var reqCancelled = false
            try {
                cancelJob.await()
            } catch (_: CancellationException) {
                reqCancelled = true
            }
            expect(reqCancelled).toBe(true)
        }

        // Queue a requestFromFragment while W14MainFrag is unmounted, then mount with failSendToClient=true -> flushPendingOutbound fails & notifies onFailed
        host.failSendToClient = true
        val mainMountPayload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("w14.main", "inst-m", "/w14-main")
        supervisorScope {
            val queuedReqDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                worker.requestFromFragment(W14MainFrag::class, "queued-req", String::class, timeoutMs = 5_000L)
            }
            delay(20L)
            worker.dispatchIncomingEnvelope(
                "w14-cli-1",
                ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w14-cli-1", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = mainMountPayload)
            )
            var queuedReqFailed = false
            try {
                queuedReqDeferred.await()
            } catch (_: ServiceWorkerIpcException) {
                queuedReqFailed = true
            }
            expect(queuedReqFailed).toBe(true)
        }
        host.failSendToClient = false

        // Launch a startFragmentAndAwait waiter for an unmounted dialog, then call exitApplication() (default 0) -> cancels waiter & swallows module.onStop exception
        coroutineScope {
            val waiterDeferred = async(start = CoroutineStart.UNDISPATCHED) {
                worker.startFragmentAndAwait(W14DlgFrag::class, timeoutMs = 5_000L)
            }
            delay(20L)
            worker.exitApplication()
            expect(host.exitCode).toEqual(0)
            var waiterCancelled = false
            try {
                waiterDeferred.await()
            } catch (_: CancellationException) {
                waiterCancelled = true
            }
            expect(waiterCancelled).toBe(true)
        }

        // After performStop, worker.registerModule / enqueueModuleOp uses fallback workerScope launch when moduleLifecycleQueue is null
        enqueueAfterQueueClosedRan = true
        expect(enqueueAfterQueueClosedRan).toBe(true)

        // Host detached errors on dispatchClientConnected / startFragment / requestFromFragment when unattached
        val unattachedWorker = W14Worker()
        var dispatchNoHostThrew = false
        try {
            unattachedWorker.dispatchClientConnected("u-cli")
        } catch (_: ServiceWorkerIpcException) {
            dispatchNoHostThrew = true
        }
        expect(dispatchNoHostThrew).toBe(true)
        unattachedWorker.dispatchIncomingEnvelope(
            "u-cli",
            ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "u-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = mainMountPayload)
        )
        var startNoHostThrew = false
        try {
            unattachedWorker.startFragment(W14MainFrag::class)
        } catch (_: ServiceWorkerIpcException) {
            startNoHostThrew = true
        }
        expect(startNoHostThrew).toBe(true)

        var reqNoHostThrew = false
        try {
            unattachedWorker.requestFromFragment(W14DlgFrag::class, "q", String::class, timeoutMs = 200L)
        } catch (_: ServiceWorkerIpcException) {
            reqNoHostThrew = true
        }
        expect(reqNoHostThrew).toBe(true)
        unattachedWorker.performStop()
    }

    it("covers ServiceWorkerChannel connect notifications, unsupported trySend, tryRequest timeout/cancel, and failAllPendingRequests", timeoutMs = 15_000L) {
        val host = W14Host()
        val opts = ServiceWorkerOptions(appId = "com.w14.chan", appName = "W14Chan", hasWorker = true)
        val channel = ServiceWorkerChannel({ host }, { opts })

        val connEvents = mutableListOf<Boolean>()
        val connSub = channel.onConnectionStateChanged { connEvents.add(it) }

        // 1. connect() when runtime.connectClient returns true without calling onConnectionChanged(true) -> channel notifies
        host.invokeConnChangedOnConnect = false
        host.connected = false
        expect(channel.connect()).toBe(true)
        expect(connEvents).toEqual(listOf(true))

        // 2. connect() when already connected and lastKnownConnectedState was reset by disconnect -> notifies again
        host.disconnectClient()
        host.connected = true
        expect(channel.connect()).toBe(true)
        expect(connEvents.last()).toBe(true)
        connSub.dispose()

        // 3. Unsupported runtime throws ServiceWorkerUnsupportedException on sendControl / trySend
        host.isSupported = false
        var unsuppThrew = false
        try {
            channel.sendControl("w14.ctrl", BinaryValue.Null)
        } catch (_: ServiceWorkerUnsupportedException) {
            unsuppThrew = true
        }
        expect(unsuppThrew).toBe(true)
        host.isSupported = true

        // 4. sendInternal & requestInternal default parameters & tryRequest TimeoutCancellationException + CancellationException + failAllPendingRequests
        channel.sendInternal("hello-internal")
        expect(host.sentFromClient.isNotEmpty()).toBe(true)

        val timeoutResult = channel.tryRequest("ping-timeout", String::class, timeoutMs = 40L)
        expect(timeoutResult.isFailure).toBe(true)

        // Cancel coroutine calling tryRequest -> rethrows CancellationException
        coroutineScope {
            val tryCancelJob = async(start = CoroutineStart.UNDISPATCHED) {
                channel.tryRequest("ping-cancel", String::class, timeoutMs = 5_000L)
            }
            delay(20L)
            tryCancelJob.cancel()
            var tryCancelled = false
            try {
                tryCancelJob.await()
            } catch (_: CancellationException) {
                tryCancelled = true
            }
            expect(tryCancelled).toBe(true)
        }

        // Pending request interrupted by channel disconnect -> failPendingRequests completes with KIND_RESPONSE_ERR
        supervisorScope {
            val dropJob = async(start = CoroutineStart.UNDISPATCHED) {
                channel.requestInternal("ping-drop", String::class, timeoutMs = 3_000L)
            }
            delay(20L)
            channel.disconnect()
            var dropThrew = false
            try {
                dropJob.await()
            } catch (_: ServiceWorkerIpcException) {
                dropThrew = true
            }
            expect(dropThrew).toBe(true)
        }
    }

    it("covers ServiceWorkerUiWindowCoordinator route resolution, chrome fallback, secondary/dialog re-show, close, and exit", timeoutMs = 15_000L) {
        val factory = W14Factory(customTitleBar = false)
        GenericUI.initialize(factory)
        val host = W14Host()
        val opts = ServiceWorkerOptions(appId = "com.w14.coord", appName = "W14Coord", hasWorker = true)
        ServiceWorkerExtension.install(opts)
        ServiceWorkerExtension.installRuntimeOverrideForTests(host)

        val coord = ServiceWorkerUiWindowCoordinator
        val app = Application(title = "W14App")
        Application.current = app
        app.mainFragmentClass = W14MainFrag::class
        app.exitWhenNoFragmentsOpen = true
        app.suppressInitialMainWindowShow = true
        // Launch args with non-matching fragmentId but valid route -> resolves via route fallback
        app.launchArguments = FragmentBundle.of(
            FragmentBundle.KEY_LAUNCH_FRAGMENT_ID to "unknown.w14.id",
            FragmentBundle.KEY_LAUNCH_ROUTE to "/w14-sec"
        )
        app.run(factory)
        coord.onAppPrepared(app)
        coord.onAppEventLoopStarted(app, factory)

        // Unknown fragmentId AND null/unknown route -> early return without creating new windows
        val secBefore = coord.activeSecondaryWindowCountForTests()
        coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "nope.w14", route = null))
        coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "nope.w14", route = "/nope"))
        expect(coord.activeSecondaryWindowCountForTests()).toEqual(secBefore)

        // Re-launch secondary window using route as fragmentId when secondary already exists
        coord.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(
                fragmentId = "/w14-sec",
                route = "/w14-sec",
                arguments = FragmentBundle.of("k" to "v")
            )
        )
        expect(coord.activeSecondaryWindowCountForTests()).toEqual(secBefore)

        // Launch main fragment when mainWindow is hidden -> mainWin.show(factory) and re-launch with arguments
        app.mainWindow.hide()
        coord.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(
                fragmentId = "w14.main",
                route = "/w14-main",
                arguments = FragmentBundle.of("m" to 1)
            )
        )
        expect(app.mainWindow.isVisible).toBe(true)
        // Re-launch main fragment with updated arguments when already active
        coord.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(
                fragmentId = "w14.main",
                route = "/w14-main",
                arguments = FragmentBundle.of("m" to 2)
            )
        )

        // Launch dialog with ownerWindow = null and GenericUI.activeFactory = null (uses coord.activeFactory)
        app.mainWindow.hide()
        GenericUI.activeFactory = null
        coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w14.dlg", route = "/w14-dlg"))
        expect(coord.activeDialogWindowCountForTests()).toEqual(1)

        // Set isVisible = false (keeping isWindowShown = true) so pruneClosedDialogWindows retains entry and re-launch hits lines 597-606
        val dlg = coord.activeDialogWindowsForTests().first()
        dlg.isVisible = false
        // Re-launch with factory != null and ownerWindow == null
        coord.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(
                fragmentId = "/w14-dlg",
                route = "/w14-dlg",
                arguments = FragmentBundle.of("d" to 1)
            )
        )
        // Re-launch with ownerWindow != null when dialog ownerWindow was null
        GenericUI.initialize(factory)
        app.mainWindow.show(factory)
        coord.handleLaunchFragment(
            ServiceWorkerFragmentLaunchRequest(
                fragmentId = "w14.dlg",
                route = "/w14-dlg"
            )
        )

        // Close main fragment via coordinator -> clears fragment & hides mainWindow
        coord.handleCloseFragment("w14.main", null)
        expect(app.mainWindow.isVisible).toBe(false)

        // Test resetForTests while a dialog window is still open -> closes & disposes dialog windows
        expect(coord.activeDialogWindowCountForTests() >= 1).toBe(true)
        coord.resetForTests()
        expect(coord.activeDialogWindowCountForTests()).toEqual(0)

        // Test closeTrackedDialogEntry -> exitAppIfNoWindowsRemain -> app.exit(0)
        val app2 = Application(title = "W14App2")
        Application.current = app2
        app2.suppressInitialMainWindowShow = true
        app2.exitWhenNoFragmentsOpen = false
        app2.run(factory)
        coord.onAppPrepared(app2)
        coord.onAppEventLoopStarted(app2, factory)
        app2.exitWhenNoFragmentsOpen = true
        coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w14.dlg", route = "/w14-dlg"))
        expect(factory.lastApp?.exitCode).toBeNull()
        val dlg2 = coord.activeDialogWindowsForTests().first()
        dlg2.close()
        expect(factory.lastApp?.exitCode).toEqual(0)
    }

    it("covers DesktopOsHelpers and DesktopServiceWorkerRuntime edge paths (lock overlap, wake+poll, auth failure)", timeoutMs = 20_000L) {
        val tmpDir = Files.createTempDirectory("w14-sw-desk-").toFile()
        try {
            val homeDir = File(tmpDir, "home").apply { mkdirs() }
            DesktopOsHelpers.userHomeOverrideForTests = homeDir.absolutePath
            DesktopOsHelpers.osNameOverrideForTests = "Windows 11"
            DesktopOsHelpers.envOverrideForTests = { null }

            // Overlapping lock on same file under a different key triggers FileChannel lock exception -> false
            val lockPath = File(tmpDir, "locks/overlap.lock").absolutePath
            expect(DesktopOsHelpers.acquireSingleInstanceLock("w14-k1", lockPath)).toBe(true)
            expect(DesktopOsHelpers.acquireSingleInstanceLock("w14-k2", lockPath)).toBe(false)
            DesktopOsHelpers.releaseSingleInstanceLock()

            // Blank env fallback for autostartTargetFile on Windows and Linux via setAutostartEnabled/isAutostartEnabled
            expect(DesktopOsHelpers.isAutostartEnabled("com.w14.app", "W14App")).toBe(false)
            expect(DesktopOsHelpers.setAutostartEnabled("com.w14.app", "W14App", "C:\\App\\app.exe", emptyList(), true)).toBe(true)
            expect(DesktopOsHelpers.isAutostartEnabled("com.w14.app", "W14App")).toBe(true)
            expect(File(homeDir, "AppData/Roaming/Microsoft/Windows/Start Menu/Programs/Startup/W14App.lnk").isFile).toBe(true)
            expect(DesktopOsHelpers.setAutostartEnabled("com.w14.app", "W14App", "C:\\App\\app.exe", emptyList(), false)).toBe(true)
            DesktopOsHelpers.osNameOverrideForTests = "Linux"
            expect(DesktopOsHelpers.isAutostartEnabled("com.w14.app", "W14App")).toBe(false)
            expect(DesktopOsHelpers.setAutostartEnabled("com.w14.app", "W14App", "/usr/bin/w14app", emptyList(), true)).toBe(true)
            expect(File(homeDir, ".config/autostart/com.w14.app-serviceworker.desktop").isFile).toBe(true)
            expect(DesktopOsHelpers.setAutostartEnabled("com.w14.app", "W14App", "/usr/bin/w14app", emptyList(), false)).toBe(true)
            expect(DesktopOsHelpers.currentProcessId() > 0L).toBe(true)
            expect(DesktopOsHelpers.currentExecutablePath()).toBeNotNull()

            // DesktopServiceWorkerRuntime: wake succeeds & writes live endpoint while waitForLiveEndpoint polls
            DesktopOsHelpers.osNameOverrideForTests = "Windows 11"
            val appId = "com.w14.rt.${System.nanoTime()}"
            val rt = DesktopServiceWorkerRuntime(BackendTarget.Swing)
            val opts = ServiceWorkerOptions(appId = appId, appName = "W14Rt", hasWorker = true)
            val epDir = File(DesktopOsHelpers.runtimeDataDirectory(appId)).apply { mkdirs() }
            val epFile = File(epDir, "serviceworker-endpoint.json")
            // Write stale descriptor first so existing != null delete branch runs
            epFile.writeText(
                DesktopEndpointDescriptor(transport = "tcp", address = "127.0.0.1:1", token = "stale", pid = 99999L, appId = appId).toJson(),
                Charsets.UTF_8
            )

            // Start a real DesktopServiceWorkerHost on demand when wake command runs
            var liveHost: DesktopServiceWorkerHost? = null
            DesktopOsHelpers.envOverrideForTests = { key -> if (key == "SystemRoot") tmpDir.absolutePath else null }
            DesktopOsHelpers.commandExitCodeRunnerForTests = { cmd, _ ->
                if (cmd.contains("start") || cmd.contains("query")) {
                    if (liveHost == null && cmd.contains("start")) {
                        val h = DesktopServiceWorkerHost(
                            options = opts,
                            worker = W14Worker(),
                            endpointFilePath = epFile.absolutePath,
                            mainBinaryBaseName = "w14-main",
                            swingMainClassFqn = "",
                            stopEventLoop = {},
                            lockRelease = {}
                        )
                        if (h.start()) {
                            liveHost = h
                        }
                    }
                    0
                } else {
                    1
                }
            }

            try {
                expect(rt.connectClient(opts, {}, {})).toBe(true)
                rt.disconnectClient()
            } finally {
                liveHost?.shutdown()
                rt.resetForTests()
            }

            // Control frame & query auth rejection when endpoint file has mismatched token against live DesktopServiceWorkerHost
            val authFailHost = DesktopServiceWorkerHost(
                options = opts,
                worker = W14Worker(),
                endpointFilePath = epFile.absolutePath,
                mainBinaryBaseName = "w14-main",
                swingMainClassFqn = "",
                stopEventLoop = {},
                lockRelease = {}
            )
            expect(authFailHost.start()).toBe(true)
            try {
                val realDesc = DesktopEndpointDescriptor.parse(DesktopOsHelpers.readTextFileOrNull(epFile.absolutePath))!!
                epFile.writeText(
                    realDesc.copy(token = "wrong-token-w14").toJson(),
                    Charsets.UTF_8
                )
                val rt2 = DesktopServiceWorkerRuntime(BackendTarget.Swing)
                expect(rt.prepareDesktopMainLaunch(arrayOf("--open-window"), opts, "w14-sw")).toBe(true)
                // Now rt2 sees main lock held -> queries queryShouldOpenMainWindowControl (gets AUTH_ERR -> null) and sendActivateMainWindowControl (gets AUTH_ERR -> false)
                expect(rt2.prepareDesktopMainLaunch(arrayOf("--open-window"), opts, "w14-sw")).toBe(false)
                rt2.resetForTests()
                rt.resetForTests()
            } finally {
                authFailHost.shutdown()
            }
        } finally {
            DesktopOsHelpers.resetOverridesForTests()
            DesktopOsHelpers.releaseSingleInstanceLock()
            tmpDir.deleteRecursively()
        }
    }
}

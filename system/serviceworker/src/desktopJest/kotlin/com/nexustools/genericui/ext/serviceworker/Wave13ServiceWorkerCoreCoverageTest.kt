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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

private class W13MainFrag : Fragment() {
    init {
        pageTitle = "W13 Main"
        routeKey = "/w13-main"
    }
}

private class W13SecFrag : Fragment() {
    override val windowChromePreference: WindowChromePreference = WindowChromePreference.BORDERLESS
    init {
        pageTitle = "W13 Secondary"
        routeKey = "/w13-sec"
    }
}

private class W13DlgFrag : Fragment() {
    override val windowChromePreference: WindowChromePreference = WindowChromePreference.CUSTOM_OVERLAY_CHROME
    init {
        pageTitle = "W13 Dialog"
        routeKey = "/w13-dlg"
    }
}

private class W13Worker : ServiceWorker() {
    var stopCount = 0
    override fun onStop() {
        stopCount++
    }
}

private class W13Module(
    override val moduleId: String = "w13.mod",
    var throwOnStop: Boolean = false
) : ServiceWorkerModule {
    var ctx: ServiceWorkerModuleContext? = null
    var stopped = false

    override suspend fun onAttach(context: ServiceWorkerModuleContext) {
        ctx = context
    }

    override suspend fun onStop(context: ServiceWorkerModuleContext) {
        stopped = true
        if (throwOnStop) {
            throw IllegalStateException("w13-stop-boom")
        }
    }
}

private class W13Host : ServiceWorkerRuntimeHost, ServiceWorkerPlatformRuntime {
    override val supportsMultipleWindows: Boolean = true
    override val supportsFragmentLaunch: Boolean = true
    override val supportsDialogFragments: Boolean = true
    override val supportsSystemTray: Boolean = true
    override val supportsOngoingNotification: Boolean = false
    override val supportsAutostart: Boolean = true
    override val isSupported: Boolean = true
    override val backendName: String = BackendTarget.Windows.displayName

    var autostartState = false
    var autostartApplyResult = true
    var openMainCount = 0
    var closeMainCount = 0
    var exitCodeCalled: Int? = null
    var stopSelfCalled = false
    var failSendToClient = false
    var connectResult = true
    var sendEnvelopeResult = true
    var connected = false

    val launched = mutableListOf<ServiceWorkerFragmentLaunchRequest>()
    val closedFragments = mutableListOf<Pair<String, String?>>()
    val sentToClient = mutableListOf<Pair<String, ServiceWorkerEnvelope>>()
    val sentFromClient = mutableListOf<ServiceWorkerEnvelope>()
    var incomingToClient: ((ServiceWorkerEnvelope) -> Unit)? = null
    var connChanged: ((Boolean) -> Unit)? = null

    override fun configure(options: ServiceWorkerOptions) {}
    override fun currentBackendTarget(): BackendTarget = BackendTarget.Windows
    override fun isClientConnected(): Boolean = connected
    override fun activeWorker(): ServiceWorker? = null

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

    override fun openMainWindow(route: String?) { openMainCount++ }
    override fun closeMainWindow() { closeMainCount++ }
    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) { launched.add(request) }
    override fun requestCloseFragment(fragmentId: String, instanceId: String?) { closedFragments.add(fragmentId to instanceId) }
    override fun stopSelf() { stopSelfCalled = true }
    override fun exitApplication(exitCode: Int) { exitCodeCalled = exitCode }
    override fun isAutostartEnabled(): Boolean = autostartState
    override fun setAutostartEnabled(enabled: Boolean): Boolean {
        if (!autostartApplyResult) return false
        autostartState = enabled
        return true
    }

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
        onConnectionChanged(connectResult)
        return connectResult
    }

    override suspend fun disconnectClient() {
        connected = false
        connChanged?.invoke(false)
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!sendEnvelopeResult) return false
        sentFromClient.add(envelope)
        return true
    }

    override fun ensureBackgroundStarted(options: ServiceWorkerOptions, workerFactory: (() -> ServiceWorker)?): Boolean = true
    override fun isAutostartEnabled(options: ServiceWorkerOptions): Boolean = autostartState
    override fun setAutostartEnabled(options: ServiceWorkerOptions, enabled: Boolean): Boolean {
        if (!autostartApplyResult) return false
        autostartState = enabled
        return true
    }
    override fun openMainWindowFromHost(options: ServiceWorkerOptions, route: String?) { openMainCount++ }
    override fun closeMainWindowFromHost(options: ServiceWorkerOptions) { closeMainCount++ }
}

private open class W13StubNative(val tag: String) : NativeImpl<Any> {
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

private class W13WinNative : W13StubNative("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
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

private class W13DlgNative : W13StubNative("dialog"), DialogWindowNativeImpl<Any> {
    var shownFlag = false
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
    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) { visibleFlag = true; shownFlag = true }
    override fun closeDialog() { visibleFlag = false; shownFlag = false; onClosed?.invoke() }
    override fun setOnDialogClosed(listener: (() -> Unit)?) { onClosed = listener }
}

private class W13ContainerNative(prefix: String) : W13StubNative(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}

private class W13AppNative : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = "w13-app"
    override var isDisposed: Boolean = false
    private var mode = ThemeMode.AUTO
    override fun dispose() { isDisposed = true }
    override fun setThemeMode(mode: ThemeMode) { this.mode = mode }
    override fun getThemeMode(): ThemeMode = mode
    override fun runEventLoop(onStarted: () -> Unit) { onStarted() }
    override fun exitApplication(exitCode: Int) {}
}

private class W13NetMonitor : NetworkMonitorNativeImpl {
    override var isDisposed: Boolean = false
    override fun dispose() { isDisposed = true }
    override fun isOnline(): Boolean = true
    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
}

private class W13Factory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w13-fake"
    val windows = mutableListOf<W13WinNative>()
    val dialogs = mutableListOf<W13DlgNative>()
    private fun unsupported(): Nothing = throw UnsupportedOperationException("w13-unsupported")
    override fun createApplication(): ApplicationNativeImpl<*> = W13AppNative()
    override fun createWindow(): WindowNativeImpl<*> = W13WinNative().also { windows.add(it) }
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = W13ContainerNative(classPrefix)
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
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = W13DlgNative().also { dialogs.add(it) }
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = W13NetMonitor()
}

@JestSuite
val wave13ServiceWorkerCoreCoverageSuite: JestSuiteNode = jestSuite("Wave13ServiceWorkerCoreCoverageTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {
        savedFactory = GenericUI.activeFactory
        ServiceWorkerExtension.resetForTests()
        ServiceWorkerModuleRegistry.clearForTesting()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        Application.current = null
        FragmentRegistry.registerMetadata(W13MainFrag::class, FragmentMetadata(fragmentId = "w13.main", route = "/w13-main", multipleWindows = true))
        FragmentRegistry.registerNoArg(W13MainFrag::class) { W13MainFrag() }
        FragmentRegistry.registerMetadata(W13SecFrag::class, FragmentMetadata(fragmentId = "w13.sec", route = "/w13-sec", multipleWindows = true))
        FragmentRegistry.registerNoArg(W13SecFrag::class) { W13SecFrag() }
        FragmentRegistry.registerMetadata(W13DlgFrag::class, FragmentMetadata(fragmentId = "w13.dlg", route = "/w13-dlg", dialog = true, multipleWindows = false))
        FragmentRegistry.registerNoArg(W13DlgFrag::class) { W13DlgFrag() }
    }

    afterEach {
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

    it("covers ServiceWorker inline fragment helpers, sendToFragment/requestFromFragment edge cases, autostart, exitApplication, and ModuleContext", timeoutMs = 15_000L) {
        val host = W13Host()
        val opts = ServiceWorkerOptions(appId = "com.w13.core", appName = "W13Core", hasWorker = true)
        ServiceWorkerExtension.install(opts)
        ServiceWorkerExtension.installRuntimeOverrideForTests(host)

        val mod = W13Module("w13.mod")
        ServiceWorkerModuleRegistry.register(mod)
        expect(ServiceWorkerExtension.resolvedWorkerFactory()).toBeNotNull()

        val worker = W13Worker()
        // Unattached openMainWindow & setAutostartEnabled delegate to ServiceWorkerExtension
        worker.openMainWindow("/unattached")
        expect(host.openMainCount).toEqual(1)
        expect(worker.setAutostartEnabled(true)).toBe(true)
        expect(host.autostartState).toBe(true)

        // Autostart failure throws ServiceWorkerAutostartUnsupportedException
        host.autostartApplyResult = false
        var autoEx = false
        try {
            ServiceWorkerExtension.setAutostartEnabled(false)
        } catch (_: ServiceWorkerAutostartUnsupportedException) {
            autoEx = true
        }
        expect(autoEx).toBe(true)
        host.autostartApplyResult = true

        worker.attachAndStart(host, opts)
        try {
            withTimeout(2_000L) {
                while (mod.ctx == null) delay(10L)
            }
            val ctx = mod.ctx!!
            expect(worker.canOpenAdditionalWindow<W13SecFrag>()).toBe(true)
            expect(ServiceWorkerExtension.canOpenAdditionalWindow<W13SecFrag>()).toBe(true)

            // ServiceWorker inline startFragment overloads
            worker.startFragment<W13SecFrag>(args = FragmentBundle.of("a" to 1))
            worker.startFragment(W13SecFrag::class, "b" to 2, "c" to 3)
            worker.startFragment<W13SecFrag>("d" to 4)
            expect(host.launched.size).toEqual(3)

            // sendToFragment with launchIfNeeded = false when not mounted -> throws
            var noLaunchThrew = false
            try {
                worker.sendToFragment<W13SecFrag>("hello", launchIfNeeded = false)
            } catch (_: ServiceWorkerIpcException) {
                noLaunchThrew = true
            }
            expect(noLaunchThrew).toBe(true)

            // Queue a sendToFragment + requestFromFragment then closeFragment before mount -> evicts queue & triggers onFailed
            worker.sendToFragment<W13SecFrag>("queued-msg")
            worker.closeFragment<W13SecFrag>()
            expect(host.closedFragments.last().first).toEqual("w13.sec")

            // Mount client + fragment, then test active handle branches
            worker.dispatchClientConnected("w13-cli")
            val mountPayload = ServiceWorkerFragmentLaunchRequest.encodeMountControlPayload("w13.sec", "inst-1", "/w13-sec")
            worker.dispatchIncomingEnvelope(
                "w13-cli",
                ServiceWorkerEnvelope(kind = ServiceWorkerEnvelope.KIND_MESSAGE, clientId = "w13-cli", typeId = ServiceWorkerEnvelope.CONTROL_FRAGMENT_MOUNTED, payload = mountPayload)
            )
            expect(worker.isFragmentActive<W13SecFrag>()).toBe(true)
            expect(worker.activeFragments<W13SecFrag>().size).toEqual(1)

            // startFragmentAndAwait when already active and !openAdditionalWindow returns existing handle immediately
            val existingHandle = worker.startFragmentAndAwait<W13SecFrag>(openAdditionalWindow = false)
            expect(existingHandle.fragmentId).toEqual("w13.sec")

            // sendToFragment when mounted and sendToClient fails -> throws ServiceWorkerIpcException
            host.failSendToClient = true
            var sendFailThrew = false
            try {
                worker.sendToFragment<W13SecFrag>("will-fail")
            } catch (_: ServiceWorkerIpcException) {
                sendFailThrew = true
            }
            expect(sendFailThrew).toBe(true)
            host.failSendToClient = false

            // ServiceWorker inline handlers + ModuleContext inline helpers
            val d1 = worker.onMessage<String> { _, _ -> }
            val d2 = worker.onFragmentMessage<W13SecFrag, String> { _, _ -> }
            val d3 = worker.onRequest<String> { _, _, r -> r.send("ok") }
            val d4 = worker.onFragmentRequest<W13SecFrag, String> { _, _, r -> r.send("ok") }
            val d5 = worker.onFragmentRequest<W13SecFrag, String, String> { _, s -> "echo:$s" }
            val m1 = ctx.onMessage<String> { _, _ -> }
            val m2 = ctx.onRequest<String> { _, _, r -> r.send("mod-ok") }
            val m3 = ctx.onRequest<String, String> { _, s ->
                if (s == "boom") error("mod-boom")
                "mod:$s"
            }
            expect(ctx.sendToClient("missing-cli", "hi")).toBe(false)
            expect(ctx.sendToClient("w13-cli", "hi")).toBe(true)
            ctx.broadcast("broadcast-msg")
            ctx.openMainWindow("/r")
            ctx.closeMainWindow()
            ctx.startFragment<W13SecFrag>()
            listOf(d1, d2, d3, d4, d5, m1, m2, m3).forEach { it.dispose() }

            // Disconnected client requestInternal throws
            worker.dispatchClientDisconnected("w13-cli")
            expect(ctx.sendToClient("w13-cli", "hi")).toBe(false)
            var cliSendThrew = false
            try {
                existingHandle.client.request<String>("ping")
            } catch (_: ServiceWorkerIpcException) {
                cliSendThrew = true
            }
            expect(cliSendThrew).toBe(true)

            // ServiceWorkerChannel inline request/tryRequest & fail branches
            val channel = ServiceWorkerChannel({ host }, { opts })
            host.connectResult = false
            var connFailThrew = false
            try {
                channel.request<String>("ping")
            } catch (_: ServiceWorkerIpcException) {
                connFailThrew = true
            }
            expect(connFailThrew).toBe(true)

            host.connectResult = true
            host.sendEnvelopeResult = false
            val tryFail = channel.tryRequest<String>("ping", timeoutMs = 50L)
            expect(tryFail.isFailure).toBe(true)
            host.sendEnvelopeResult = true

            // exitApplication calls performStop + host.exitApplication
            worker.exitApplication(7)
            expect(host.exitCodeCalled).toEqual(7)
        } finally {
            worker.performStop()
        }
    }

    it("covers ServiceWorkerUiWindowCoordinator pending queue, suppressInitialMainWindowShow, dialog/secondary re-show, and exitAppIfNoWindowsRemain", timeoutMs = 15_000L) {
        val factory = W13Factory()
        val host = W13Host()
        val opts = ServiceWorkerOptions(appId = "com.w13.coord", appName = "W13Coord", hasWorker = true)
        ServiceWorkerExtension.install(opts)
        ServiceWorkerExtension.installRuntimeOverrideForTests(host)

        val coord = ServiceWorkerUiWindowCoordinator
        coord.resetForTests()

        val app = Application(title = "W13App")
        Application.current = app
        app.exitWhenNoFragmentsOpen = true
        app.suppressInitialMainWindowShow = true
        app.launchArguments = FragmentBundle.of(
            FragmentBundle.KEY_LAUNCH_FRAGMENT_ID to "w13.dlg",
            FragmentBundle.KEY_LAUNCH_ROUTE to "/w13-dlg"
        )

        // Queue a launch request BEFORE eventLoopStarted / factory is set -> lines 201-203
        coord.onAppPrepared(app)
        coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w13.sec", route = "/w13-sec"))

        // Now initialize factory & trigger eventLoopStarted -> drains pendingLaunchRequests and opens dialog via launchArguments
        GenericUI.initialize(factory)
        app.run(factory)
        coord.onAppPrepared(app)
        coord.onAppEventLoopStarted(app, factory)

        expect(coord.activeDialogWindowCountForTests() >= 1).toBe(true)
        expect(coord.activeSecondaryWindowCountForTests() >= 1).toBe(true)

        // Hide dialog with ownerWindow == null and GenericUI.activeFactory temporarily null -> hits factory != null branch
        val dlgNative = factory.dialogs.first()
        dlgNative.visibleFlag = false
        dlgNative.shownFlag = false
        GenericUI.activeFactory = null
        try {
            coord.handleLaunchFragment(ServiceWorkerFragmentLaunchRequest(fragmentId = "w13.dlg", route = "/w13-dlg"))
        } finally {
            GenericUI.initialize(factory)
        }

        // FragmentBinding inline overloads & post-dispose guard
        val frag = W13SecFrag()
        val binding = ServiceWorkerFragmentBinding(frag, channel = ServiceWorkerChannel({ host }, { opts }))
        val b1 = binding.onMessage<String> { }
        val b2 = binding.onRequest<String> { _, r -> r.send("ok") }
        val b3 = binding.onRequest<String, String> { s -> s }
        b1.dispose(); b2.dispose(); b3.dispose()
        binding.dispose()
        var dispReqThrew = false
        try {
            binding.request<String>("after-dispose")
        } catch (_: ServiceWorkerIpcException) {
            dispReqThrew = true
        }
        expect(dispReqThrew).toBe(true)

        // ServiceWorkerPlatformRuntime & ServiceWorkerModule default impls coverage
        val minRt = object : ServiceWorkerPlatformRuntime {
            override val isSupported = false
            override val supportsMultipleWindows = false
            override val supportsFragmentLaunch = false
            override val supportsDialogFragments = false
            override val supportsSystemTray = false
            override val supportsOngoingNotification = false
            override val supportsAutostart = false
            override fun configure(options: ServiceWorkerOptions) {}
            override fun isClientConnected() = false
            override fun currentBackendTarget(): BackendTarget? = null
            override suspend fun connectClient(options: ServiceWorkerOptions, onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit, onConnectionChanged: (Boolean) -> Unit) = false
            override suspend fun disconnectClient() {}
            override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope) = false
            override fun ensureBackgroundStarted(options: ServiceWorkerOptions, workerFactory: (() -> ServiceWorker)?) = false
        }
        expect(minRt.supportsMultipleWindows).toBe(false)
        expect(minRt.supportsFragmentLaunch).toBe(false)
        expect(minRt.supportsDialogFragments).toBe(false)
        expect(minRt.supportsSystemTray).toBe(false)
        expect(minRt.supportsOngoingNotification).toBe(false)
        expect(minRt.supportsAutostart).toBe(false)
        expect(minRt.isClientConnected()).toBe(false)
        expect(minRt.activeWorker()).toBeNull()
        expect(minRt.isAutostartEnabled(opts)).toBe(false)
        expect(minRt.setAutostartEnabled(opts, true)).toBe(false)
        minRt.openMainWindowFromHost(opts, null)
        minRt.closeMainWindowFromHost(opts)
        minRt.onMainAppShutdown()
        minRt.resetForTests()

        val minMod = object : ServiceWorkerModule {
            override val moduleId = "w13.minmod"
        }
        expect(minMod.moduleId).toEqual("w13.minmod")
        coord.onAppShutdown(app)
    }
}

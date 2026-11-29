@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker

import com.nexustools.genericui.component.dialog.DialogWindow
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentBundle
import com.nexustools.genericui.component.fragment.FragmentRegistry
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.ContextMenu
import com.nexustools.genericui.component.shell.FragmentApplication
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.core.GenericUiLaunchSequence
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.PositionMode
import com.nexustools.genericui.enums.bootstrap.ShadowElevation
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.dialog.DialogPresentationStyle
import com.nexustools.genericui.enums.fragment.FragmentState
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
import com.nexustools.genericui.geometry.EdgeInsets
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
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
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
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.NotificationManagerNativeImpl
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
import com.nexustools.genericui.window.WindowConfiguration
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.Volatile
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class MainFrag : Fragment() {
    init {
        pageTitle = "Main"
    }
}
private class SingletonFrag : Fragment() {
    init {
        pageTitle = "Singleton"
    }
}
private class MultiWindowFrag : Fragment() {
    init {
        pageTitle = "Multi Window"
    }
}
private class SingletonDialogFrag : Fragment() {
    var startedCount: Int = 0
    var resumedCount: Int = 0
    var pausedCount: Int = 0
    var stoppedCount: Int = 0
    var destroyedCount: Int = 0

    init {
        pageTitle = "Settings Dialog"
    }

    override fun onStart() {
        startedCount++
    }

    override fun onResume() {
        resumedCount++
    }

    override fun onPause() {
        pausedCount++
    }

    override fun onStop() {
        stoppedCount++
    }

    override fun onDestroy() {
        destroyedCount++
    }
}
private class UnregisteredFrag : Fragment()
private class TestWorker : ServiceWorker()
private class CapabilityMockRuntime(
    private val backendTarget: BackendTarget,
    override val isSupported: Boolean,
    override val supportsMultipleWindows: Boolean,
    override val supportsFragmentLaunch: Boolean,
    override val supportsDialogFragments: Boolean,
    override val supportsSystemTray: Boolean,
    override val supportsOngoingNotification: Boolean,
    override val supportsAutostart: Boolean,
    private val autostartApplyResult: Boolean = supportsAutostart,
    private val connectShouldSucceed: Boolean = false
) : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {

    override val backendName: String = backendTarget.displayName
    val launchRequests = mutableListOf<ServiceWorkerFragmentLaunchRequest>()

    override fun configure(options: ServiceWorkerOptions) = Unit
    override fun isClientConnected(): Boolean = false

    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean = connectShouldSucceed

    override suspend fun disconnectClient() = Unit
    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean = false

    override fun setAutostartEnabled(options: ServiceWorkerOptions, enabled: Boolean): Boolean =
        autostartApplyResult

    override fun updateNotification(
        title: String,
        text: String,
        subText: String?,
        icon: ResourceID?,
        actions: List<ServiceWorkerNotificationAction>
    ) = Unit

    override fun updateTray(
        iconPathOrUrl: String?,
        iconResource: ResourceID?,
        tooltip: String?,
        badgeText: String?,
        menu: ContextMenu?,
        onClick: (() -> Unit)?,
        macosIconPathOrUrl: String?
    ) = Unit

    override fun openMainWindow(route: String?) = Unit
    override fun closeMainWindow() = Unit

    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) {
        launchRequests.add(request)
    }

    override fun requestCloseFragment(fragmentId: String, instanceId: String?) = Unit
    override fun stopSelf() = Unit
    override fun exitApplication(exitCode: Int) = Unit
    override fun isAutostartEnabled(): Boolean = false
    override fun setAutostartEnabled(enabled: Boolean): Boolean = autostartApplyResult
    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean = false
    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int = 0
    override fun disconnectClient(clientId: String) = Unit
    override fun currentBackendTarget(): BackendTarget = backendTarget
}
private class InMemoryCoordinatorRuntime(
    private val worker: ServiceWorker
) : ServiceWorkerPlatformRuntime, ServiceWorkerRuntimeHost {

    override val backendName: String = BackendTarget.Swing.displayName
    override val isSupported: Boolean = true
    override val supportsMultipleWindows: Boolean = true
    override val supportsFragmentLaunch: Boolean = true
    override val supportsDialogFragments: Boolean = true
    override val supportsSystemTray: Boolean = true
    override val supportsOngoingNotification: Boolean = false
    override val supportsAutostart: Boolean = false

    @Volatile
    private var connected: Boolean = false

    @Volatile
    private var incomingToUi: ((ServiceWorkerEnvelope) -> Unit)? = null

    @Volatile
    private var connectionChanged: ((Boolean) -> Unit)? = null

    override fun configure(options: ServiceWorkerOptions) = Unit
    override fun isClientConnected(): Boolean = connected

    override fun ensureBackgroundStarted(
        options: ServiceWorkerOptions,
        workerFactory: (() -> ServiceWorker)?
    ): Boolean {
        if (!worker.isRunning) {
            worker.attachAndStart(this, options)
        }
        return true
    }

    override suspend fun connectClient(
        options: ServiceWorkerOptions,
        onIncomingEnvelope: (ServiceWorkerEnvelope) -> Unit,
        onConnectionChanged: (Boolean) -> Unit
    ): Boolean {
        if (!worker.isRunning) {
            worker.attachAndStart(this, options)
        }
        incomingToUi = onIncomingEnvelope
        connectionChanged = onConnectionChanged
        connected = true
        worker.dispatchClientConnected("ui-main")
        onConnectionChanged(true)
        return true
    }

    override suspend fun disconnectClient() {
        if (connected) {
            connected = false
            connectionChanged?.invoke(false)
            worker.dispatchClientDisconnected("ui-main")
        }
    }

    override suspend fun sendClientEnvelope(envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected) return false
        worker.dispatchIncomingEnvelope("ui-main", envelope.copy(clientId = "ui-main"))
        return true
    }

    override fun updateNotification(
        title: String,
        text: String,
        subText: String?,
        icon: ResourceID?,
        actions: List<ServiceWorkerNotificationAction>
    ) {
        throw ServiceWorkerOngoingNotificationUnsupportedException(backendName)
    }

    override fun updateTray(
        iconPathOrUrl: String?,
        iconResource: ResourceID?,
        tooltip: String?,
        badgeText: String?,
        menu: ContextMenu?,
        onClick: (() -> Unit)?,
        macosIconPathOrUrl: String?
    ) = Unit

    override fun openMainWindow(route: String?) {
        incomingToUi?.invoke(
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                correlationId = 0L,
                clientId = "ui-main",
                typeId = ServiceWorkerEnvelope.CONTROL_OPEN_MAIN_WINDOW,
                payload = route?.let { BinaryValue.ofString(it) } ?: BinaryValue.Null
            )
        )
    }

    override fun closeMainWindow() {
        incomingToUi?.invoke(
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                correlationId = 0L,
                clientId = "ui-main",
                typeId = ServiceWorkerEnvelope.CONTROL_CLOSE_MAIN_WINDOW,
                payload = BinaryValue.Null
            )
        )
    }

    override fun requestLaunchFragment(request: ServiceWorkerFragmentLaunchRequest) {
        incomingToUi?.invoke(
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                correlationId = 0L,
                clientId = "ui-main",
                typeId = ServiceWorkerEnvelope.CONTROL_LAUNCH_FRAGMENT,
                payload = request.toControlPayloadElement(),
                targetFragmentId = request.fragmentId
            )
        )
    }

    override fun requestCloseFragment(fragmentId: String, instanceId: String?) {
        incomingToUi?.invoke(
            ServiceWorkerEnvelope(
                kind = ServiceWorkerEnvelope.KIND_MESSAGE,
                correlationId = 0L,
                clientId = "ui-main",
                typeId = ServiceWorkerEnvelope.CONTROL_CLOSE_FRAGMENT,
                payload = ServiceWorkerFragmentLaunchRequest.encodeCloseControlPayload(fragmentId, instanceId),
                targetFragmentId = fragmentId
            )
        )
    }

    override fun stopSelf() = Unit
    override fun exitApplication(exitCode: Int) = Unit
    override fun isAutostartEnabled(): Boolean = false
    override fun setAutostartEnabled(enabled: Boolean): Boolean = false

    override suspend fun sendToClient(clientId: String, envelope: ServiceWorkerEnvelope): Boolean {
        if (!connected) return false
        incomingToUi?.invoke(envelope)
        return true
    }

    override suspend fun broadcastEnvelope(envelope: ServiceWorkerEnvelope): Int {
        if (!connected) return 0
        incomingToUi?.invoke(envelope)
        return 1
    }

    override fun disconnectClient(clientId: String) = Unit
    override fun activeWorker(): ServiceWorker = worker
    override fun currentBackendTarget(): BackendTarget = BackendTarget.Swing
}
private open class StubNativeImpl(val tag: String) : NativeImpl<Any> {
    override val nativeWidget: Any = tag
    override val componentClassPrefix: String = tag
    override var isDisposed: Boolean = false
    private var className: String = ""
    var visibleFlag: Boolean = true
    private var enabled: Boolean = true
    private var tooltip: String? = null

    override fun dispose() { isDisposed = true }
    override fun setClass(className: String) { this.className = className }
    override fun getClass(): String = className
    override fun addClass(className: String) { this.className = className }
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = this.className == className
    override fun setVisible(visible: Boolean) { this.visibleFlag = visible }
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
private class FakeContainerNativeImpl(prefix: String) : StubNativeImpl(prefix), ContainerNativeImpl<Any> {
    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
}
private class FakeWindowNativeImpl : StubNativeImpl("window"), WindowNativeImpl<Any> {
    override val supportsCustomTitleBar: Boolean = true
    override val supportsEmbeddedMenuBarInTitleBar: Boolean = true
    override val supportsMultiWindow: Boolean = true
    var showWindowCalls: Int = 0
    var closeWindowCalls: Int = 0
    var bringToFrontCalls: Int = 0
    private var title: String = ""
    private var size: Size = Size(1280, 800)
    private var state: WindowState = WindowState.NORMAL
    private var fullscreen: Boolean = false
    private var undecorated: Boolean = false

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
    override fun showWindow() { showWindowCalls++ }
    override fun closeWindow() { closeWindowCalls++ }
    override fun bringToFront() { bringToFrontCalls++ }
    override fun setOnWindowResize(listener: ((WindowConfiguration) -> Unit)?) {}
    override fun setOnWindowStateChanged(listener: ((WindowState) -> Unit)?) {}
    override fun setOnWindowFocusChanged(listener: ((Boolean) -> Unit)?) {}
    override fun setOnWindowCloseRequested(listener: (() -> Boolean)?) {}
}
private class FakeDialogWindowNativeImpl : StubNativeImpl("dialog-window"), DialogWindowNativeImpl<Any> {
    private var title: String = ""
    private var style: DialogPresentationStyle = DialogPresentationStyle.MODAL_CENTERED
    private var onClosed: (() -> Unit)? = null
    var showDialogCalls: Int = 0
    var closeDialogCalls: Int = 0
    var lastOwnerWindow: WindowNativeImpl<*>? = null

    override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {}
    override fun removeChildNative(childImpl: NativeImpl<*>) {}
    override fun clearChildrenNative() {}
    override fun setTitle(title: String) { this.title = title }
    override fun getTitle(): String = title
    override fun setPresentationStyle(style: DialogPresentationStyle) { this.style = style }
    override fun getPresentationStyle(): DialogPresentationStyle = style
    override fun setModal(modal: Boolean) {}
    override fun setFullscreen(fullscreen: Boolean) {}

    override fun showDialog(ownerWindow: WindowNativeImpl<*>?) {
        showDialogCalls++
        lastOwnerWindow = ownerWindow
    }

    override fun closeDialog() {
        closeDialogCalls++
    }

    override fun setOnDialogClosed(listener: (() -> Unit)?) {
        onClosed = listener
    }

    fun simulateUserClosed() {
        onClosed?.invoke()
    }
}
private class FakeApplicationNativeImpl : ApplicationNativeImpl<Any> {
    override val nativeApplication: Any = "fake-app"
    override var isDisposed: Boolean = false
    private var mode: ThemeMode = ThemeMode.AUTO
    var exitCalls: Int = 0
    var lastExitCode: Int? = null

    override fun dispose() { isDisposed = true }
    override fun setThemeMode(mode: ThemeMode) { this.mode = mode }
    override fun getThemeMode(): ThemeMode = mode
    override fun runEventLoop(onStarted: () -> Unit) {
        onStarted()
    }
    override fun exitApplication(exitCode: Int) {
        exitCalls++
        lastExitCode = exitCode
    }
}
private class FakeNetworkMonitorNativeImpl : NetworkMonitorNativeImpl {
    override var isDisposed: Boolean = false
    override fun dispose() { isDisposed = true }
    override fun isOnline(): Boolean = true
    override fun setOnConnectivityChanged(listener: ((Boolean) -> Unit)?) {}
}
private class FakeDesktopFactory : NativeFactory {
    val windows = mutableListOf<FakeWindowNativeImpl>()
    val dialogWindows = mutableListOf<FakeDialogWindowNativeImpl>()
    val apps = mutableListOf<FakeApplicationNativeImpl>()
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in test")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createApplication(): ApplicationNativeImpl<*> = FakeApplicationNativeImpl().also { apps.add(it) }
    override fun createWindow(): WindowNativeImpl<*> = FakeWindowNativeImpl().also { windows.add(it) }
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = FakeContainerNativeImpl(classPrefix)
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
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = FakeDialogWindowNativeImpl().also { dialogWindows.add(it) }
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNotificationManager(): NotificationManagerNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = FakeNetworkMonitorNativeImpl()
}
private fun registerStandardMetadata() {
    FragmentRegistry.register(MainFrag::class, multipleWindows = false, dialog = false) { MainFrag() }
    FragmentRegistry.registerMetadata(
        fragmentClass = MainFrag::class,
        fragmentId = "com.test.MainFrag",
        route = "/main",
        label = "Main",
        isMainFragment = true,
        multipleWindows = false,
        dialog = false
    )
    FragmentRegistry.register(SingletonFrag::class, multipleWindows = false, dialog = false) { SingletonFrag() }
    FragmentRegistry.registerMetadata(
        fragmentClass = SingletonFrag::class,
        fragmentId = "com.test.SingletonFrag",
        route = "/singleton",
        label = "Singleton",
        isMainFragment = false,
        multipleWindows = false,
        dialog = false
    )
    FragmentRegistry.register(MultiWindowFrag::class, multipleWindows = true, dialog = false) { MultiWindowFrag() }
    FragmentRegistry.registerMetadata(
        fragmentClass = MultiWindowFrag::class,
        fragmentId = "com.test.MultiWindowFrag",
        route = "/multi",
        label = "Multi",
        isMainFragment = false,
        multipleWindows = true,
        dialog = false
    )
    FragmentRegistry.register(SingletonDialogFrag::class, multipleWindows = false, dialog = true) { SingletonDialogFrag() }
    FragmentRegistry.registerMetadata(
        fragmentClass = SingletonDialogFrag::class,
        fragmentId = "com.test.SingletonDialogFrag",
        route = "/dialog",
        label = "Dialog",
        isMainFragment = false,
        multipleWindows = false,
        dialog = true
    )
}
private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
    withTimeout(timeoutMs) {
        while (!predicate()) {
            GenericUiThreading.flushAllQueues()
            delay(10L)
        }
        GenericUiThreading.flushAllQueues()
    }
}
private fun createCoordinatorDescriptor(
    worker: ServiceWorker,
    runtime: InMemoryCoordinatorRuntime
): GenericUiAppDescriptor = GenericUiAppDescriptor(
    appId = "com.test.swdialog",
    appName = "SwDialogApp",
    mainFragmentClass = MainFrag::class,
    mainFragmentFactory = { MainFrag() },
    applicationFactory = { FragmentApplication(MainFrag()) },
    providerInstallers = listOf {
        ServiceWorkerExtension.install(
            ServiceWorkerOptions(
                appId = "com.test.swdialog",
                appName = "SwDialogApp",
                openWindowOnLaunch = true,
                hasWorker = true
            )
        )
        ServiceWorkerExtension.registerWorkerFactory { worker }
        ServiceWorkerExtension.installRuntimeOverrideForTests(runtime)
    },
    fragmentRegistrations = listOf(
        MainFrag::class to { _ -> MainFrag() },
        SingletonFrag::class to { _ -> SingletonFrag() },
        MultiWindowFrag::class to { _ -> MultiWindowFrag() },
        SingletonDialogFrag::class to { _ -> SingletonDialogFrag() }
    ),
    fragmentIds = mapOf(
        MainFrag::class to "com.test.MainFrag",
        SingletonFrag::class to "com.test.SingletonFrag",
        MultiWindowFrag::class to "com.test.MultiWindowFrag",
        SingletonDialogFrag::class to "com.test.SingletonDialogFrag"
    ),
    fragmentRoutes = mapOf(
        MainFrag::class to "/main",
        SingletonFrag::class to "/singleton",
        MultiWindowFrag::class to "/multi",
        SingletonDialogFrag::class to "/dialog"
    ),
    fragmentMetadata = mapOf(
        MainFrag::class to FragmentRegistry.getMetadata(MainFrag::class)!!,
        SingletonFrag::class to FragmentRegistry.getMetadata(SingletonFrag::class)!!,
        MultiWindowFrag::class to FragmentRegistry.getMetadata(MultiWindowFrag::class)!!,
        SingletonDialogFrag::class to FragmentRegistry.getMetadata(SingletonDialogFrag::class)!!
    )
)

@JestSuite
val serviceWorkerStartFragmentAndExceptionsSuite: JestSuiteNode = jestSuite("ServiceWorkerStartFragmentAndExceptionsTest") {
    var savedFactory: NativeFactory? = null

    beforeEach {

        savedFactory = GenericUI.activeFactory
        ServiceWorkerExtension.resetForTests()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        Application.current = null

    }

    afterEach {

        ServiceWorkerExtension.resetForTests()
        FragmentRegistry.clear()
        GenericUiExtensionRegistry.clear()
        GenericUI.activeFactory = savedFactory
        Application.current = null

    }


    it("capabilityQueriesAndTypedExceptionsForUnsupportedBackendsAndValidation") {
        runDesktopBlockingTest {
                registerStandardMetadata()

                // 1. Completely unsupported runtime (iOS/iPadOS model)
                val iosRuntime = CapabilityMockRuntime(
                    backendTarget = BackendTarget.IOS,
                    isSupported = false,
                    supportsMultipleWindows = false,
                    supportsFragmentLaunch = false,
                    supportsDialogFragments = false,
                    supportsSystemTray = false,
                    supportsOngoingNotification = false,
                    supportsAutostart = false
                )
                ServiceWorkerExtension.installRuntimeOverrideForTests(iosRuntime)
                expect(ServiceWorkerExtension.isSupported).toBe(false)
                expect(ServiceWorkerExtension.supportsMultipleWindows).toBe(false)
                expect(ServiceWorkerExtension.supportsFragmentLaunch).toBe(false)
                expect(ServiceWorkerExtension.supportsDialogFragments).toBe(false)
                expect(ServiceWorkerExtension.supportsSystemTray).toBe(false)
                expect(ServiceWorkerExtension.supportsOngoingNotification).toBe(false)
                expect(ServiceWorkerExtension.supportsAutostart).toBe(false)
                expect(ServiceWorkerExtension.canOpenAdditionalWindow<MultiWindowFrag>()).toBe(false)

                var caughtFailure1: Throwable? = null
                try {
                    ServiceWorkerExtension.ensureStarted()
                } catch (t: Throwable) {
                    caughtFailure1 = t
                }
                expect(caughtFailure1 is ServiceWorkerUnsupportedException).toBe(true)
                var caughtFailure2: Throwable? = null
                try {
                    ServiceWorkerExtension.setAutostartEnabled(true)
                } catch (t: Throwable) {
                    caughtFailure2 = t
                }
                expect(caughtFailure2 is ServiceWorkerAutostartUnsupportedException).toBe(true)
                var caughtFailure3: Throwable? = null
                try {
                    ServiceWorkerExtension.channel.send("ping")
                } catch (t: Throwable) {
                    caughtFailure3 = t
                }
                expect(caughtFailure3 is ServiceWorkerUnsupportedException).toBe(true)
                var caughtFailure4: Throwable? = null
                try {
                    ServiceWorkerExtension.channel.request<String>("ping")
                } catch (t: Throwable) {
                    caughtFailure4 = t
                }
                expect(caughtFailure4 is ServiceWorkerUnsupportedException).toBe(true)

                val iosWorker = TestWorker()
                var caughtFailure5: Throwable? = null
                try {
                    iosWorker.startFragment<SingletonFrag>()
                } catch (t: Throwable) {
                    caughtFailure5 = t
                }
                expect(caughtFailure5 is ServiceWorkerFragmentLaunchUnsupportedException).toBe(true)
                var caughtFailure6: Throwable? = null
                try {
                    iosWorker.setTrayTooltip("No tray")
                } catch (t: Throwable) {
                    caughtFailure6 = t
                }
                expect(caughtFailure6 is SystemTrayUnsupportedException).toBe(true)
                var caughtFailure7: Throwable? = null
                try {
                    iosWorker.setNotificationTitle("No notif")
                } catch (t: Throwable) {
                    caughtFailure7 = t
                }
                expect(caughtFailure7 is ServiceWorkerOngoingNotificationUnsupportedException).toBe(true)

                // 2. Single-window mobile/web runtime with ongoing notification (Android model)
                val androidRuntime = CapabilityMockRuntime(
                    backendTarget = BackendTarget.Android,
                    isSupported = true,
                    supportsMultipleWindows = false,
                    supportsFragmentLaunch = true,
                    supportsDialogFragments = true,
                    supportsSystemTray = false,
                    supportsOngoingNotification = true,
                    supportsAutostart = true,
                    autostartApplyResult = false
                )
                ServiceWorkerExtension.installRuntimeOverrideForTests(androidRuntime)
                expect(ServiceWorkerExtension.canOpenAdditionalWindow<MultiWindowFrag>()).toBe(false)
                val androidWorker = TestWorker()
                androidWorker.attachAndStart(androidRuntime, ServiceWorkerOptions())
                try {
                    var caughtFailure8: Throwable? = null
                    try {
                        androidWorker.startFragment<MultiWindowFrag>(openAdditionalWindow = true)
                    } catch (t: Throwable) {
                        caughtFailure8 = t
                    }
                    expect(caughtFailure8 is MultipleWindowsUnsupportedException).toBe(true)
                    var caughtFailure9: Throwable? = null
                    try {
                        androidWorker.setTrayMenu(ContextMenu())
                    } catch (t: Throwable) {
                        caughtFailure9 = t
                    }
                    expect(caughtFailure9 is SystemTrayUnsupportedException).toBe(true)
                    var caughtFailure10: Throwable? = null
                    try {
                        androidWorker.setAutostartEnabled(true)
                    } catch (t: Throwable) {
                        caughtFailure10 = t
                    }
                    expect(caughtFailure10 is ServiceWorkerAutostartUnsupportedException).toBe(true)
                    androidWorker.setNotificationTitle("Active")
                    expect(androidWorker.notificationTitle).toEqual("Active")
                } finally {
                    androidWorker.performStop()
                }

                // 3. Desktop multi-window runtime with tray but no ongoing notifications
                val desktopRuntime = CapabilityMockRuntime(
                    backendTarget = BackendTarget.Swing,
                    isSupported = true,
                    supportsMultipleWindows = true,
                    supportsFragmentLaunch = true,
                    supportsDialogFragments = true,
                    supportsSystemTray = true,
                    supportsOngoingNotification = false,
                    supportsAutostart = true,
                    connectShouldSucceed = false
                )
                ServiceWorkerExtension.installRuntimeOverrideForTests(desktopRuntime)
                expect(ServiceWorkerExtension.canOpenAdditionalWindow<MultiWindowFrag>()).toBe(true)
                expect(ServiceWorkerExtension.canOpenAdditionalWindow<SingletonFrag>()).toBe(false)
                expect(ServiceWorkerExtension.canOpenAdditionalWindow<UnregisteredFrag>()).toBe(false)

                var caughtFailure11: Throwable? = null
                try {
                    ServiceWorkerExtension.channel.send("connect-failure")
                } catch (t: Throwable) {
                    caughtFailure11 = t
                }
                expect(caughtFailure11 is ServiceWorkerIpcException).toBe(true)

                val desktopWorker = TestWorker()
                desktopWorker.attachAndStart(desktopRuntime, ServiceWorkerOptions())
                try {
                    var caughtFailure12: Throwable? = null
                    try {
                        desktopWorker.startFragment<UnregisteredFrag>()
                    } catch (t: Throwable) {
                        caughtFailure12 = t
                    }
                    expect(caughtFailure12 is FragmentNotRegisteredException).toBe(true)
                    var caughtFailure13: Throwable? = null
                    try {
                        desktopWorker.startFragment<SingletonFrag>(openAdditionalWindow = true)
                    } catch (t: Throwable) {
                        caughtFailure13 = t
                    }
                    expect(caughtFailure13 is FragmentMultipleWindowsUnsupportedException).toBe(true)
                    var caughtFailure14: Throwable? = null
                    try {
                        desktopWorker.extendNotificationActions(ServiceWorkerNotificationAction("sync", "Sync"))
                    } catch (t: Throwable) {
                        caughtFailure14 = t
                    }
                    expect(caughtFailure14 is ServiceWorkerOngoingNotificationUnsupportedException).toBe(true)
                    var caughtFailure15: Throwable? = null
                    try {
                        desktopWorker.sendToFragment<SingletonFrag>("ping", launchIfNeeded = false)
                    } catch (t: Throwable) {
                        caughtFailure15 = t
                    }
                    expect(caughtFailure15 is ServiceWorkerIpcException).toBe(true)
                    var caughtFailure16: Throwable? = null
                    try {
                        desktopWorker.startFragmentAndAwait<SingletonFrag>(timeoutMs = 50L)
                    } catch (t: Throwable) {
                        caughtFailure16 = t
                    }
                    expect(caughtFailure16 is ServiceWorkerIpcException).toBe(true)
                    desktopWorker.startFragment<MultiWindowFrag>(
                        args = FragmentBundle.of("tab" to "first"),
                        openAdditionalWindow = true
                    )
                    expect(desktopRuntime.launchRequests.size).toEqual(2)
                    expect(desktopRuntime.launchRequests[0].openAdditionalWindow).toBe(false)
                    expect(desktopRuntime.launchRequests[1].openAdditionalWindow).toBe(true)
                } finally {
                    desktopWorker.performStop()
                }

                // 4. Dialog capability disabled
                val noDialogRuntime = CapabilityMockRuntime(
                    backendTarget = BackendTarget.Web,
                    isSupported = true,
                    supportsMultipleWindows = false,
                    supportsFragmentLaunch = true,
                    supportsDialogFragments = false,
                    supportsSystemTray = false,
                    supportsOngoingNotification = false,
                    supportsAutostart = false
                )
                ServiceWorkerExtension.installRuntimeOverrideForTests(noDialogRuntime)
                val webWorker = TestWorker()
                webWorker.attachAndStart(noDialogRuntime, ServiceWorkerOptions())
                try {
                    var caughtFailure17: Throwable? = null
                    try {
                        webWorker.startFragment<SingletonDialogFrag>()
                    } catch (t: Throwable) {
                        caughtFailure17 = t
                    }
                    expect(caughtFailure17 is UnsupportedBackendCapabilityException).toBe(true)
                } finally {
                    webWorker.performStop()
                }
            }
    }


    it("startFragmentReusesSingletonOrOpensAdditionalWindowWhenAllowed") {
        runDesktopBlockingTest {
                registerStandardMetadata()
                val worker = TestWorker()
                val runtime = InMemoryCoordinatorRuntime(worker)
                val factory = FakeDesktopFactory()

                val app = GenericUiLaunchSequence.launch(
                    factory = factory,
                    args = emptyArray(),
                    descriptor = createCoordinatorDescriptor(worker, runtime),
                    isSystemTarget = true
                ) as Application

                try {
                    expect(ServiceWorkerExtension.channel.connect()).toBe(true)
                    val firstHandle = worker.startFragmentAndAwait<MultiWindowFrag>(
                        args = FragmentBundle.of("tab" to "one"),
                        openAdditionalWindow = false,
                        timeoutMs = 5_000L
                    )
                    expect(firstHandle.fragmentId).toEqual("com.test.MultiWindowFrag")
                    expect(ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests()).toEqual(0)
                    expect(app.mainWindow.fragmentContainer?.currentFragment?.arguments?.getString("tab")).toEqual("one")

                    // Launching again with openAdditionalWindow = false updates the open in-window fragment.
                    worker.startFragment<MultiWindowFrag>(
                        args = FragmentBundle.of("tab" to "two"),
                        openAdditionalWindow = false
                    )
                    waitUntil { app.mainWindow.fragmentContainer?.currentFragment?.arguments?.getString("tab") == "two" }
                    expect(ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests()).toEqual(0)

                    // Launching with openAdditionalWindow = true spawns secondary window #1.
                    worker.startFragment<MultiWindowFrag>(
                        args = FragmentBundle.of("tab" to "three"),
                        openAdditionalWindow = true
                    )
                    waitUntil { ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests() == 1 }
                    val firstWin = ServiceWorkerUiWindowCoordinator.activeSecondaryWindowsForTests().single()
                    val firstNativeWin = firstWin.nativeImpl as FakeWindowNativeImpl
                    expect(firstWin.fragmentContainer?.currentFragment?.arguments?.getString("tab")).toEqual("three")

                    // Launching again with openAdditionalWindow = false reuses the existing secondary Window and updates args.
                    worker.startFragment<MultiWindowFrag>(
                        args = FragmentBundle.of("tab" to "four"),
                        openAdditionalWindow = false
                    )
                    waitUntil { firstWin.fragmentContainer?.currentFragment?.arguments?.getString("tab") == "four" }
                    expect(ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests()).toEqual(1)
                    expect(firstNativeWin.bringToFrontCalls >= 2).toBe(true)

                    // Launching with openAdditionalWindow = true spawns a distinct second Window.
                    worker.startFragment<MultiWindowFrag>(
                        args = FragmentBundle.of("tab" to "five"),
                        openAdditionalWindow = true
                    )
                    waitUntil { ServiceWorkerUiWindowCoordinator.activeSecondaryWindowCountForTests() == 2 }
                    val windows = ServiceWorkerUiWindowCoordinator.activeSecondaryWindowsForTests()
                    expect(windows.size).toEqual(2)
                    expect(windows[1] !== windows[0]).toBe(true)
                    expect(windows[1].fragmentContainer?.currentFragment?.arguments?.getString("tab")).toEqual("five")
                    expect(app.mainWindow.isDisposed).toBe(false)
                } finally {
                    worker.performStop()
                }
            }
    }


    it("coordinatorMountsAttachedDialogFragmentAboveMainWindowAndDelaysExitUntilDialogCloses") {
        runDesktopBlockingTest {
                registerStandardMetadata()
                val worker = TestWorker()
                val runtime = InMemoryCoordinatorRuntime(worker)
                val factory = FakeDesktopFactory()

                val app = GenericUiLaunchSequence.launch(
                    factory = factory,
                    args = emptyArray(),
                    descriptor = createCoordinatorDescriptor(worker, runtime),
                    isSystemTarget = true
                ) as Application

                val fakeApp = factory.apps.single()
                expect(app.suppressInitialMainWindowShow).toBe(false)

                try {
                    expect(ServiceWorkerExtension.channel.connect()).toBe(true)
                    val handle = worker.startFragmentAndAwait<SingletonDialogFrag>(
                        args = FragmentBundle.of("step" to 1),
                        timeoutMs = 5_000L
                    )
                    expect(handle.fragmentId).toEqual("com.test.SingletonDialogFrag")
                    expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(1)
                    val dialogWin: DialogWindow = ServiceWorkerUiWindowCoordinator.activeDialogWindowsForTests().single()
                    val dialogFrag = dialogWin.fragmentContainer?.currentFragment as? SingletonDialogFrag
                    expect(dialogFrag).toBeNotNull(); if (dialogFrag == null) throw AssertionError("Expected dialogFrag to be non-null")
                    expect(dialogWin.ownerWindow === app.mainWindow).toBe(true)
                    val dialogNative = dialogWin.nativeImpl as FakeDialogWindowNativeImpl
                    expect(dialogNative.lastOwnerWindow === app.mainWindow.nativeImpl).toBe(true)
                    expect(dialogFrag.arguments?.getInt("step")).toEqual(1)
                    expect(dialogFrag.state).toEqual(FragmentState.RESUMED)
                    expect(dialogFrag.startedCount).toEqual(1)
                    expect(dialogFrag.resumedCount).toEqual(1)

                    // Relaunching singleton dialog with openAdditionalWindow = false focuses & updates in place.
                    worker.startFragment<SingletonDialogFrag>(
                        args = FragmentBundle.of("step" to 2),
                        openAdditionalWindow = false
                    )
                    waitUntil { dialogFrag.arguments?.getInt("step") == 2 }
                    expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(1)
                    expect(dialogNative.showDialogCalls >= 2).toBe(true)

                    // Closing main window while dialog stays open must NOT exit the UI process.
                    worker.closeFragment<MainFrag>()
                    waitUntil { app.mainWindow.fragmentContainer?.currentFragment == null }
                    expect(fakeApp.exitCalls).toEqual(0)
                    expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(1)

                    // Closing final open dialog triggers fragment stop/destroy and clean app.exit(0).
                    worker.closeFragment<SingletonDialogFrag>()
                    waitUntil { fakeApp.exitCalls == 1 }
                    expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(0)
                    expect(fakeApp.lastExitCode).toEqual(0)
                    expect(dialogFrag.pausedCount >= 1).toBe(true)
                    expect(dialogFrag.stoppedCount >= 1).toBe(true)
                    expect(dialogFrag.destroyedCount >= 1).toBe(true)
                } finally {
                    worker.performStop()
                }
            }
    }


    it("coordinatorMountsStandaloneDialogWindowWhenMainSuppressedAndReattachesWhenMainOpens") {
        runDesktopBlockingTest {
                registerStandardMetadata()
                val worker = TestWorker()
                val runtime = InMemoryCoordinatorRuntime(worker)
                val factory = FakeDesktopFactory()

                val initialArgs = FragmentBundle.of("standalone" to true).toBase64Url()
                val app = GenericUiLaunchSequence.launch(
                    factory = factory,
                    args = arrayOf("--fragment=SingletonDialogFrag", "--fragment-args-b64=$initialArgs"),
                    descriptor = createCoordinatorDescriptor(worker, runtime),
                    isSystemTarget = true
                ) as Application

                val fakeApp = factory.apps.single()
                expect(app.suppressInitialMainWindowShow).toBe(true)
                expect(app.mainWindow.fragmentContainer?.currentFragment).toBeNull()
                expect(ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests()).toEqual(1)
                val dialogWin = ServiceWorkerUiWindowCoordinator.activeDialogWindowsForTests().single()
                val dialogNative = dialogWin.nativeImpl as FakeDialogWindowNativeImpl
                expect(dialogWin.ownerWindow).toBeNull()
                expect(dialogNative.lastOwnerWindow).toBeNull()

                try {
                    expect(ServiceWorkerExtension.channel.connect()).toBe(true)

                    // Opening MainFrag while standalone dialog is active attaches dialog overtop main window.
                    worker.startFragmentAndAwait<MainFrag>(timeoutMs = 5_000L)
                    waitUntil { app.mainWindow.fragmentContainer?.currentFragment is MainFrag }
                    waitUntil { dialogWin.ownerWindow === app.mainWindow }
                    expect(dialogNative.lastOwnerWindow === app.mainWindow.nativeImpl).toBe(true)
                    expect(fakeApp.exitCalls).toEqual(0)

                    // Simulating OS dialog close clears dialog tracking cleanly while keeping main window open.
                    dialogNative.simulateUserClosed()
                    waitUntil { ServiceWorkerUiWindowCoordinator.activeDialogWindowCountForTests() == 0 }
                    expect(fakeApp.exitCalls).toEqual(0)

                    // Closing the remaining main window exits Process 2 cleanly.
                    worker.closeFragment<MainFrag>()
                    waitUntil { fakeApp.exitCalls == 1 }
                    expect(fakeApp.lastExitCode).toEqual(0)
                } finally {
                    worker.performStop()
                }
            }
    }
}

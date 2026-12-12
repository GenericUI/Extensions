package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.alien.impl.AlienHostCanvasContainerAlienImpl
import com.nexustools.genericui.ext.alien.system.SystemAlienPlatformBridge
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W12JvmHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w12-alien-jvm-host"
    private val delegate = AlienFactory(this)
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createContainer(classPrefix: String) = delegate.createContainer(classPrefix)
    override fun createContainer(classPrefix: String, tagName: String) = delegate.createContainer(classPrefix, tagName)
    override fun createStyledContainer(classPrefix: String, tagName: String) = delegate.createStyledContainer(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String) = delegate.createStyledComponent(classPrefix, tagName)
    override fun createMenuBar() = delegate.createMenuBar()
    override fun createMenu() = delegate.createMenu()
    override fun createMenuItem(checkable: Boolean, radio: Boolean) = delegate.createMenuItem(checkable, radio)
    override fun createContextMenu() = delegate.createContextMenu()
    override fun createDockWorkspace() = delegate.createDockWorkspace()
    override fun createDockArea() = delegate.createDockArea()
    override fun createDockGroup() = delegate.createDockGroup()
    override fun createDockPanel() = delegate.createDockPanel()
    override fun createDockWindow() = delegate.createDockWindow()
    override fun createToolPalette() = delegate.createToolPalette()
    override fun createBookContainer() = delegate.createBookContainer()
    override fun createScrollView() = delegate.createScrollView()
    override fun createScrollView(tagName: String) = delegate.createScrollView(tagName)
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createButton(classPrefix: String) = delegate.createButton(classPrefix)
    override fun createStyledButton(classPrefix: String) = delegate.createStyledButton(classPrefix)
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) = delegate.createStyledTextInput(multiline, classPrefix)
    override fun createSelect() = delegate.createSelect()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) = delegate.createCheckbox(switchStyle, radioStyle)
    override fun createRangeSlider() = delegate.createRangeSlider()
    override fun createTab(closable: Boolean) = delegate.createTab(closable)
    override fun createTabContainer() = delegate.createTabContainer()
    override fun createNavbar() = delegate.createNavbar()
    override fun createBottomNavigationBar() = delegate.createBottomNavigationBar()
    override fun createProgressBar() = delegate.createProgressBar()
    override fun createSpinner() = delegate.createSpinner()
    override fun createPopover() = delegate.createPopover()
    override fun createDialogWindow() = delegate.createDialogWindow()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException()
    override fun createLazyList() = delegate.createLazyList()
    override fun createLazyGrid() = delegate.createLazyGrid()
    override fun createTreeView() = delegate.createTreeView()
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException()
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

@JestSuite
val wave12AlienSystemBridgeJvmSuite: JestSuiteNode = jestSuite("Wave12AlienSystemBridgeJvm") {

    test("SystemAlienPlatformBridge resolveChildFactory and createAlienRootContainerImpl all branches") {
        val prevFactory = GenericUI.activeFactory
        try {
            val hostFactory = W12JvmHostFactory()
            GenericUI.initialize(hostFactory, "W12SystemAlienBridge")
            val session = AlienRenderSession(hostFactory, 320, 240, offscreenOnly = true)
            val alienFactory = AlienFactory(hostFactory, session)
            val container = AlienContainer().apply {
                style.width = CssLength.px(320)
                style.height = CssLength.px(240)
            }

            expect(SystemAlienPlatformBridge.isWebPassThrough).toBe(false)
            expect(SystemAlienPlatformBridge.resolveChildFactory(container, alienFactory) { null } === alienFactory).toBe(true)
            expect(SystemAlienPlatformBridge.resolveChildFactory(container, hostFactory) { session } === session.alienFactory).toBe(true)
            val wrappedFactory = SystemAlienPlatformBridge.resolveChildFactory(container, hostFactory) { null }
            expect(wrappedFactory is AlienFactory).toBe(true)
            expect(SystemAlienPlatformBridge.resolveChildFactory(container, null) { null }).toBeNull()

            val directImpl = SystemAlienPlatformBridge.createAlienRootContainerImpl(container, alienFactory) { session }
            expect(directImpl).toBeNotNull()
            val hostCanvasImpl = SystemAlienPlatformBridge.createAlienRootContainerImpl(container, hostFactory) { session }
            expect(hostCanvasImpl is AlienHostCanvasContainerAlienImpl).toBe(true)
        } finally {
            GenericUI.activeFactory = prevFactory
        }
    }
}

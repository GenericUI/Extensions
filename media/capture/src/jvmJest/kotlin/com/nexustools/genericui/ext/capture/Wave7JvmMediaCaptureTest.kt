package com.nexustools.genericui.ext.capture

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.system.PermissionStatus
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
import com.nexustools.genericui.permission.PermissionId
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite

private class CapturePermFactory(
    private val createMgr: () -> PermissionManagerNativeImpl
) : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override val backendName: String = "wave7-capture-perm-stub"
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMenuBar(): MenuBarNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMenu(): MenuNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMenuItem(checkable: Boolean, radio: Boolean): MenuItemNativeImpl<*> = throw UnsupportedOperationException()
    override fun createContextMenu(): ContextMenuNativeImpl<*> = throw UnsupportedOperationException()
    override fun createDockWorkspace(): DockWorkspaceNativeImpl<*> = throw UnsupportedOperationException()
    override fun createDockArea(): DockAreaNativeImpl<*> = throw UnsupportedOperationException()
    override fun createDockGroup(): DockGroupNativeImpl<*> = throw UnsupportedOperationException()
    override fun createDockPanel(): DockPanelNativeImpl<*> = throw UnsupportedOperationException()
    override fun createDockWindow(): DockWindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createToolPalette(): ToolPaletteNativeImpl<*> = throw UnsupportedOperationException()
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = throw UnsupportedOperationException()
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> = throw UnsupportedOperationException()
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> = throw UnsupportedOperationException()
    override fun createBookContainer(): BookContainerNativeImpl<*> = throw UnsupportedOperationException()
    override fun createScrollView(): ScrollViewNativeImpl<*> = throw UnsupportedOperationException()
    override fun createDivider(): DividerNativeImpl<*> = throw UnsupportedOperationException()
    override fun createText(tagName: String, classPrefix: String): TextNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMarkdownView(): MarkdownViewNativeImpl<*> = throw UnsupportedOperationException()
    override fun createImage(): ImageNativeImpl<*> = throw UnsupportedOperationException()
    override fun createTable(): TableNativeImpl<*> = throw UnsupportedOperationException()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> = throw UnsupportedOperationException()
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> = throw UnsupportedOperationException()
    override fun createDropdown(): DropdownNativeImpl<*> = throw UnsupportedOperationException()
    override fun createTextInput(multiline: Boolean): TextInputNativeImpl<*> = throw UnsupportedOperationException()
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String): StyledTextInputNativeImpl<*> = throw UnsupportedOperationException()
    override fun createSelect(): SelectNativeImpl<*> = throw UnsupportedOperationException()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = throw UnsupportedOperationException()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = throw UnsupportedOperationException()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = throw UnsupportedOperationException()
    override fun createTabContainer(): TabContainerNativeImpl<*> = throw UnsupportedOperationException()
    override fun createNavbar(): NavbarNativeImpl<*> = throw UnsupportedOperationException()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = throw UnsupportedOperationException()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = throw UnsupportedOperationException()
    override fun createSpinner(): SpinnerNativeImpl<*> = throw UnsupportedOperationException()
    override fun createPopover(): PopoverNativeImpl<*> = throw UnsupportedOperationException()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException()
    override fun createLazyList(): LazyListNativeImpl<*> = throw UnsupportedOperationException()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = throw UnsupportedOperationException()
    override fun createTreeView(): TreeViewNativeImpl<*> = throw UnsupportedOperationException()
    override fun createPermissionManager(): PermissionManagerNativeImpl = createMgr()
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

@JestSuite
val wave7JvmMediaCaptureSuite: JestSuiteNode = jestSuite("Wave7JvmMediaCaptureTest") {

    it("testJvmMediaCaptureProviderPermissionManagerBranches", timeoutMs = 10_000L) {
        val provider = JvmMediaCaptureProvider()
        val prevFactory = GenericUI.activeFactory
        try {
            // Active PermissionManager returning GRANTED & throwing on dispose
            var disposedCalls = 0
            GenericUI.initialize(
                CapturePermFactory {
                    object : PermissionManagerNativeImpl {
                        override val isDisposed: Boolean = false
                        override fun checkPermission(permission: PermissionId): PermissionStatus = PermissionStatus.GRANTED
                        override fun requestPermission(permission: PermissionId, onResult: (PermissionStatus) -> Unit) {
                            onResult(PermissionStatus.GRANTED)
                        }
                        override fun dispose() {
                            disposedCalls++
                            throw IllegalStateException("dispose fail")
                        }
                    }
                },
                "Wave7CapturePerm1"
            )
            expect(provider.checkAudioPermission()).toEqual(PermissionStatus.GRANTED)
            expect(provider.checkVideoPermission()).toEqual(PermissionStatus.GRANTED)
            expect(disposedCalls).toEqual(2)

            // Active PermissionManager throwing in checkPermission falls back to PROMPT_REQUIRED
            GenericUI.initialize(
                CapturePermFactory {
                    object : PermissionManagerNativeImpl {
                        override val isDisposed: Boolean = false
                        override fun checkPermission(permission: PermissionId): PermissionStatus =
                            throw IllegalStateException("check fail")
                        override fun requestPermission(permission: PermissionId, onResult: (PermissionStatus) -> Unit) {
                            onResult(PermissionStatus.DENIED)
                        }
                        override fun dispose() {}
                    }
                },
                "Wave7CapturePerm2"
            )
            expect(provider.checkAudioPermission()).toEqual(PermissionStatus.PROMPT_REQUIRED)

            // createPermissionManager throwing falls back to PROMPT_REQUIRED
            GenericUI.initialize(
                CapturePermFactory { throw UnsupportedOperationException("no perm mgr") },
                "Wave7CapturePerm3"
            )
            expect(provider.checkVideoPermission()).toEqual(PermissionStatus.PROMPT_REQUIRED)
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory, "Wave7CaptureRestore")
            } else {
                GenericUI.activeFactory = null
            }
            provider.dispose()
        }
    }
}

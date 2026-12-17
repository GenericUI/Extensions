package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechRegistry
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.genericui.ext.text2speech.defaultPlatformText2SpeechFactory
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
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class CursesStubFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Curses
    override val backendName: String = "curses-stub"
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
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException()
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

@JestSuite
val wave7JvmText2SpeechSuite: JestSuiteNode = jestSuite("Wave7JvmText2SpeechTest") {
    afterEach {
        Text2SpeechRegistry.resetAll()
    }

    it("testSwingText2SpeechImplNoPauseSupportDisposeFailureAndOsDetection", timeoutMs = 10_000L) {
        val noPauseDriver = object : SwingHostTtsDriver {
            override val backendId: String = "no-pause-swing"
            override val capabilities: Text2SpeechCapabilities = Text2SpeechCapabilities(
                isSupported = true,
                backendId = backendId,
                supportsPauseResume = false
            )
            override fun probeSupport(): Boolean = true
            override fun listVoices(): List<SpeechVoice> = emptyList()
            override fun defaultVoice(): SpeechVoice? = null
            override fun defaultSettings(): SpeechDefaultSettings = SpeechDefaultSettings()
            override fun speak(utteranceId: String, text: String, options: SpeechOptions, onEvent: (Text2SpeechEvent) -> Unit) {}
            override fun cancelUtterance(utteranceId: String) {}
            override fun pause() {}
            override fun resume() {}
            override fun stop() {}
            override fun dispose() { throw IllegalStateException("driver dispose fail") }
        }
        val impl = SwingText2SpeechImpl(driver = noPauseDriver)
        try {
            var pauseThrew = false
            try { impl.pause() } catch (_: Text2SpeechUnsupportedException) { pauseThrew = true }
            expect(pauseThrew).toBe(true)

            var resumeThrew = false
            try { impl.resume() } catch (_: Text2SpeechUnsupportedException) { resumeThrew = true }
            expect(resumeThrew).toBe(true)
        } finally {
            impl.dispose() // swallows driver.dispose() exception
            impl.dispose() // idempotent
        }

        // detectHostDriver branches across Mac / Linux / Other OS
        val origOs = System.getProperty("os.name")
        try {
            System.setProperty("os.name", "Mac OS X")
            val mac = SwingText2SpeechImpl.detectHostDriver()
            expect(mac is JvmMacosSayDriver).toBe(true)
            mac?.dispose()

            System.setProperty("os.name", "Linux")
            val lin = SwingText2SpeechImpl.detectHostDriver()
            expect(lin is JvmLinuxEspeakDriver).toBe(true)
            lin?.dispose()

            System.setProperty("os.name", "Plan9")
            val other = SwingText2SpeechImpl.detectHostDriver()
            expect(other).toBeNull()
        } finally {
            if (origOs != null) System.setProperty("os.name", origOs)
        }

        // DefaultPlatformText2SpeechFactory.jvm.kt Curses branch
        val prevFactory = GenericUI.activeFactory
        try {
            GenericUI.initialize(CursesStubFactory(), "Wave7CursesTts")
            val nativeImpl = defaultPlatformText2SpeechFactory()!!.invoke()
            expect(nativeImpl.capabilities.isSupported).toBe(false)
            expect(nativeImpl.capabilities.backendId).toEqual("curses")
            nativeImpl.dispose()
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory, "Wave7RestoreTts")
            } else {
                GenericUI.activeFactory = null
            }
        }
    }

    it("testJvmLinuxEspeakMacosSayAndWindowsSapiDisposedAndUnsupportedGuards", timeoutMs = 15_000L) {
        // 1. JvmLinuxEspeakDriver missing library & dispose guards
        val missingEspeak = JvmLinuxEspeakDriver(libraryCandidates = emptyList())
        expect(missingEspeak.probeSupport()).toBe(false)
        expect(missingEspeak.capabilities.isSupported).toBe(false)
        expect(missingEspeak.capabilities.supportsPauseResume).toBe(false)
        expect(missingEspeak.capabilities.unavailableReason).toBeNotNull()

        var espeakSpeakThrew = false
        try { missingEspeak.speak("u-1", "Hi", SpeechOptions()) {} } catch (_: Text2SpeechUnsupportedException) {
            espeakSpeakThrew = true
        }
        expect(espeakSpeakThrew).toBe(true)

        var espeakPauseThrew = false
        try { missingEspeak.pause() } catch (_: Text2SpeechUnsupportedException) {
            espeakPauseThrew = true
        }
        expect(espeakPauseThrew).toBe(true)

        var espeakResumeThrew = false
        try { missingEspeak.resume() } catch (_: Text2SpeechUnsupportedException) {
            espeakResumeThrew = true
        }
        expect(espeakResumeThrew).toBe(true)

        var espeakCancelThrew = false
        try { missingEspeak.cancelUtterance("u-missing") } catch (_: Text2SpeechUnsupportedException) {
            espeakCancelThrew = true
        }
        expect(espeakCancelThrew).toBe(true)

        var espeakStopThrew = false
        try { missingEspeak.stop() } catch (_: Text2SpeechUnsupportedException) {
            espeakStopThrew = true
        }
        expect(espeakStopThrew).toBe(true)
        missingEspeak.dispose()
        missingEspeak.dispose() // idempotent

        var espeakDisposedThrew = false
        try { missingEspeak.listVoices() } catch (ex: Text2SpeechException) {
            espeakDisposedThrew = ex.errorCode == Text2SpeechErrorCode.DISPOSED
        }
        expect(espeakDisposedThrew).toBe(true)

        // 2. JvmMacosSayDriver disposed guards across lifecycle methods
        val macDriver = JvmMacosSayDriver()
        macDriver.dispose()
        macDriver.dispose()
        expect(macDriver.probeSupport()).toBe(false)
        expect(macDriver.capabilities.isSupported).toBe(false)

        var macDisposedVoices = false
        try { macDriver.listVoices() } catch (ex: Text2SpeechException) {
            macDisposedVoices = ex.errorCode == Text2SpeechErrorCode.DISPOSED
        }
        expect(macDisposedVoices).toBe(true)

        var macDisposedSpeak = false
        try { macDriver.speak("u-mac", "Hello", SpeechOptions()) {} } catch (ex: Text2SpeechException) {
            macDisposedSpeak = ex.errorCode == Text2SpeechErrorCode.DISPOSED
        }
        expect(macDisposedSpeak).toBe(true)

        // 3. JvmWindowsSapiDriver rate clamping and disposed guard on listVoices
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(0.1f)).toEqual(-10)
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(10.0f)).toEqual(10)

        val driver = JvmWindowsSapiDriver()
        try {
            if ("win" !in System.getProperty("os.name").orEmpty().lowercase()) {
                expect(driver.probeSupport()).toBe(false)
                expect(driver.capabilities.unavailableReason).toBeNotNull()
                var unsupportedThrew = false
                try { driver.listVoices() } catch (_: Text2SpeechUnsupportedException) {
                    unsupportedThrew = true
                }
                expect(unsupportedThrew).toBe(true)
            }
        } finally {
            driver.dispose()
            driver.dispose()
        }

        var sapiDisposedThrew = false
        try { driver.listVoices() } catch (ex: Text2SpeechException) {
            sapiDisposedThrew = ex.errorCode == Text2SpeechErrorCode.DISPOSED
        }
        expect(sapiDisposedThrew).toBe(true)
    }
}

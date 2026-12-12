package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.text2speech.SpeechDefaultSettings
import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.SpeechVoice
import com.nexustools.genericui.ext.text2speech.Text2SpeechCapabilities
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechEvent
import com.nexustools.genericui.ext.text2speech.Text2SpeechEventType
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
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

    it("testJvmLinuxEspeakAndMacosSayFailureCancellationAndPathLookup", timeoutMs = 15_000L) {
        val isWin = "win" in System.getProperty("os.name").orEmpty().lowercase()
        val ext = if (isWin) ".bat" else ".sh"
        val tempDir = File.createTempFile("wave7_tts_dir_", "")
        tempDir.delete()
        tempDir.mkdirs()

        val failScript = File(tempDir, "fail_tts$ext")
        val slowScript = File(tempDir, "slow_tts$ext")
        val missingLaterScript = File(tempDir, "vanish_tts$ext")
        try {
            if (isWin) {
                failScript.writeText("@echo off\r\nexit /b 3\r\n")
                slowScript.writeText("@echo off\r\nping -n 4 127.0.0.1 >nul\r\nexit /b 0\r\n")
                missingLaterScript.writeText("@echo off\r\nexit /b 0\r\n")
            } else {
                failScript.writeText("#!/bin/sh\nexit 3\n")
                slowScript.writeText("#!/bin/sh\nsleep 3\nexit 0\n")
                missingLaterScript.writeText("#!/bin/sh\nexit 0\n")
                failScript.setExecutable(true)
                slowScript.setExecutable(true)
                missingLaterScript.setExecutable(true)
            }

            // JvmLinuxEspeakDriver: pathOverride lookup for non-absolute binary name
            val pathEspeak = JvmLinuxEspeakDriver(
                binaryCandidates = listOf(failScript.name),
                pathOverride = tempDir.absolutePath
            )
            expect(pathEspeak.probeSupport()).toBe(true)

            // Non-zero exit code -> ERROR event
            val errLatch = CountDownLatch(1)
            var errEvent: Text2SpeechEvent? = null
            pathEspeak.speak("u-err", "Fail", SpeechOptions()) { ev ->
                if (ev.type == Text2SpeechEventType.ERROR) {
                    errEvent = ev
                    errLatch.countDown()
                }
            }
            expect(errLatch.await(5L, TimeUnit.SECONDS)).toBe(true)
            expect(errEvent?.errorCode).toEqual(Text2SpeechErrorCode.ENGINE_FAILURE)
            pathEspeak.dispose()
            pathEspeak.dispose() // idempotent

            // Disposed guard (probeSupport() returns false when disposed, so ensureSupported throws Text2SpeechUnsupportedException)
            var espeakDisposedThrew = false
            try { pathEspeak.listVoices() } catch (_: Text2SpeechUnsupportedException) {
                espeakDisposedThrew = true
            }
            expect(espeakDisposedThrew).toBe(true)

            // Cancelled mid-flight -> CANCELLED event (!stillTracked)
            val slowEspeak = JvmLinuxEspeakDriver(binaryCandidates = listOf(slowScript.absolutePath))
            val startedLatch = CountDownLatch(1)
            val cancelLatch = CountDownLatch(1)
            var gotCancelled = false
            slowEspeak.speak("u-slow", "Slow", SpeechOptions()) { ev ->
                if (ev.type == Text2SpeechEventType.STARTED) startedLatch.countDown()
                if (ev.type == Text2SpeechEventType.CANCELLED) {
                    gotCancelled = true
                    cancelLatch.countDown()
                }
            }
            if (startedLatch.await(3L, TimeUnit.SECONDS)) {
                slowEspeak.cancelUtterance("u-slow")
                cancelLatch.await(3L, TimeUnit.SECONDS)
                expect(gotCancelled).toBe(true)
            }
            slowEspeak.dispose()

            // ProcessBuilder.start() failure -> catch -> CANCELLED event
            val vanishEspeak = JvmLinuxEspeakDriver(binaryCandidates = listOf(missingLaterScript.absolutePath))
            expect(vanishEspeak.probeSupport()).toBe(true)
            missingLaterScript.delete()
            val catchLatch = CountDownLatch(1)
            var caughtCancel = false
            vanishEspeak.speak("u-vanish", "Vanish", SpeechOptions()) { ev ->
                if (ev.type == Text2SpeechEventType.CANCELLED) {
                    caughtCancel = true
                    catchLatch.countDown()
                }
            }
            expect(catchLatch.await(5L, TimeUnit.SECONDS)).toBe(true)
            expect(caughtCancel).toBe(true)
            vanishEspeak.dispose()

            // JvmMacosSayDriver: voiceId branch, no-options branch, exitCode != 0, cancellation, & disposed guard
            val failMac = JvmMacosSayDriver(sayExecutable = failScript.absolutePath)
            val macErrLatch = CountDownLatch(1)
            var macErr: Text2SpeechEvent? = null
            failMac.speak("m-err", "Fail Mac", SpeechOptions(voiceId = "Samantha")) { ev ->
                if (ev.type == Text2SpeechEventType.ERROR) {
                    macErr = ev
                    macErrLatch.countDown()
                }
            }
            expect(macErrLatch.await(5L, TimeUnit.SECONDS)).toBe(true)
            expect(macErr?.errorCode).toEqual(Text2SpeechErrorCode.ENGINE_FAILURE)

            // Neither voiceId nor languageTag set
            val macPlainLatch = CountDownLatch(1)
            failMac.speak("m-plain", "Plain", SpeechOptions()) { ev ->
                if (ev.type == Text2SpeechEventType.ERROR || ev.type == Text2SpeechEventType.COMPLETED) {
                    macPlainLatch.countDown()
                }
            }
            expect(macPlainLatch.await(5L, TimeUnit.SECONDS)).toBe(true)
            failMac.dispose()
            failMac.dispose()

            var macDisposedThrew = false
            try { failMac.listVoices() } catch (_: Text2SpeechUnsupportedException) {
                macDisposedThrew = true
            }
            expect(macDisposedThrew).toBe(true)

            val slowMac = JvmMacosSayDriver(sayExecutable = slowScript.absolutePath)
            val macStartLatch = CountDownLatch(1)
            val macCancelLatch = CountDownLatch(1)
            slowMac.speak("m-slow", "Slow Mac", SpeechOptions()) { ev ->
                if (ev.type == Text2SpeechEventType.STARTED) macStartLatch.countDown()
                if (ev.type == Text2SpeechEventType.CANCELLED) macCancelLatch.countDown()
            }
            if (macStartLatch.await(3L, TimeUnit.SECONDS)) {
                slowMac.cancelUtterance("m-slow")
                expect(macCancelLatch.await(3L, TimeUnit.SECONDS)).toBe(true)
            }
            slowMac.dispose()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    it("testJvmWindowsSapiDriverProtocolEdgeCases", timeoutMs = 10_000L) {
        fun b64(s: String): String = Base64.getEncoder().encodeToString(s.toByteArray(StandardCharsets.UTF_8))

        val driver = JvmWindowsSapiDriver(powershellExecutable = "/nonexistent/pwsh.exe")
        try {
            // Unspecified gender branch
            val unspecVoice = driver.parseVoiceLine(
                listOf("TTS:VOICE", b64("v-other"), b64("Other"), b64("de-DE"), "Robot", "0")
            )
            expect(unspecVoice?.gender).toEqual(com.nexustools.genericui.ext.text2speech.SpeechVoiceGender.UNSPECIFIED)

            // applyReadyLine matching defId when isDefault is false
            driver.applyReadyLine(
                listOf("TTS:READY", b64("v-other"), b64("Other"), b64("de-DE"), "0", "100"),
                listOf(unspecVoice!!)
            )
            expect(driver.defaultVoice()?.id).toEqual("v-other")

            // Invalid base64 hits decodeB64 catch
            val badB64Voice = driver.parseVoiceLine(
                listOf("TTS:VOICE", "!!!not-base64!!!", b64("Bad"), b64("en"), "Male", "0")
            )
            expect(badB64Voice?.id).toEqual("")
        } finally {
            driver.dispose()
            driver.dispose()
        }

        // Disposed JvmWindowsSapiDriver throws DISPOSED on listVoices
        var sapiDisposedThrew = false
        try { driver.listVoices() } catch (ex: Text2SpeechException) {
            sapiDisposedThrew = ex.errorCode == Text2SpeechErrorCode.DISPOSED
        }
        expect(sapiDisposedThrew).toBe(true)
    }
}

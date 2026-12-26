package com.nexustools.genericui.component.media

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.media.MediaExtension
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
import com.nexustools.genericui.nativeimpl.media.AudioPlayerNativeImpl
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
import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.system.ScreenWakeLockManager
import com.nexustools.genericui.system.WakeLockKind
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class RecordingWakeLockNativeImpl : ScreenWakeLockNativeImpl {
    override var isDisposed: Boolean = false
        private set

    private var held: Boolean = false
    val transitions: MutableList<Pair<String, WakeLockKind?>> = mutableListOf()

    override val isHeld: Boolean
        get() = !isDisposed && held

    override fun acquire(reason: String, kind: WakeLockKind) {
        if (isDisposed) return
        held = true
        transitions.add(reason to kind)
    }

    override fun release() {
        held = false
        transitions.add("release" to null)
    }

    override fun dispose() {
        if (!isDisposed) {
            isDisposed = true
            held = false
        }
    }
}

private class WakeLockTestNativeFactory(
    private val wakeLock: RecordingWakeLockNativeImpl
) : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in MediaScreenWakeLockTest")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override val supportsScreenWakeLock: Boolean = true
    override fun createScreenWakeLock(): ScreenWakeLockNativeImpl = wakeLock
    override fun createApplication(): ApplicationNativeImpl<*> = unsupported()
    override fun createWindow(): WindowNativeImpl<*> = unsupported()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = unsupported()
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
    override fun createSelect(editable: Boolean): SelectNativeImpl<*> = unsupported()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean): CheckboxNativeImpl<*> = unsupported()
    override fun createRangeSlider(): RangeSliderNativeImpl<*> = unsupported()
    override fun createTab(closable: Boolean): TabNativeImpl<*> = unsupported()
    override fun createTabContainer(): TabContainerNativeImpl<*> = unsupported()
    override fun createNavbar(): NavbarNativeImpl<*> = unsupported()
    override fun createBottomNavigationBar(): BottomNavigationBarNativeImpl<*> = unsupported()
    override fun createProgressBar(): ProgressBarNativeImpl<*> = unsupported()
    override fun createSpinner(): SpinnerNativeImpl<*> = unsupported()
    override fun createPopover(): PopoverNativeImpl<*> = unsupported()
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsupported()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
}

private class ControllableAudioNativeImpl : AudioPlayerNativeImpl {
    override var isDisposed: Boolean = false
        private set
    private var playingState: Boolean = false
    private var keepScreenOnFlag: Boolean = true
    private var onEndedCallback: (() -> Unit)? = null
    private var onErrorCallback: ((String) -> Unit)? = null
    private var onPlayingChanged: ((Boolean) -> Unit)? = null

    override fun setSource(url: String, options: MediaSourceOptions) {}
    override fun play() {
        playingState = true
        onPlayingChanged?.invoke(true)
    }
    override fun pause() {
        playingState = false
        onPlayingChanged?.invoke(false)
    }
    override fun stop() {
        playingState = false
        onPlayingChanged?.invoke(false)
    }
    override fun seekTo(seconds: Double) {}
    override fun getCurrentTimeSeconds(): Double = 0.0
    override fun getDurationSeconds(): Double = 60.0
    override fun isPlaying(): Boolean = playingState
    override fun setVolume(volume: Float) {}
    override fun getVolume(): Float = 1f
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedCallback = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorCallback = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingChanged = listener }
    override fun setKeepScreenOn(keepScreenOn: Boolean) {
        keepScreenOnFlag = keepScreenOn
    }
    override fun isKeepScreenOn(): Boolean = keepScreenOnFlag

    fun simulateEnded() {
        playingState = false
        onPlayingChanged?.invoke(false)
        onEndedCallback?.invoke()
    }

    fun simulateError(msg: String) {
        playingState = false
        onPlayingChanged?.invoke(false)
        onErrorCallback?.invoke(msg)
    }

    override fun dispose() {
        isDisposed = true
        playingState = false
    }
}

@JestSuite
val mediaScreenWakeLockSuite: JestSuiteNode = jestSuite("MediaScreenWakeLockTest") {
    lateinit var activeWakeLock: RecordingWakeLockNativeImpl
    var previousFactory: NativeFactory? = null

    beforeEach {
        previousFactory = GenericUI.activeFactory
        MediaExtension.resetProvidersForTest()
        activeWakeLock = RecordingWakeLockNativeImpl()
        GenericUI.initialize(WakeLockTestNativeFactory(activeWakeLock))
    }

    afterEach {
        MediaExtension.resetProvidersForTest()
        GenericUI.activeFactory = previousFactory
    }

    it("testKeepScreenOnEnabledByDefaultAndTogglesWithVideoAndAudioPlayback", timeoutMs = 10_000L) {
        val initialLocks = ScreenWakeLockManager.activeLockCount
        val video = VideoPlayer("https://example.com/episode.mp4")
        val audio = AudioPlayer("https://example.com/music.mp3")

        expect(video.keepScreenOn).toBe(true)
        expect(audio.keepScreenOn).toBe(true)
        expect(video.getAttribute("data-keep-screen-on")).toEqual("true")
        expect(ScreenWakeLockManager.isSupported).toBe(true)

        // Idle loaded players must NOT hold screen wake lock
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
        expect(activeWakeLock.isHeld).toBe(false)

        // Start VideoPlayer -> wake lock acquired
        video.play()
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)
        expect(activeWakeLock.isHeld).toBe(true)

        // Start AudioPlayer concurrently -> ref count is 2, wake lock remains held
        audio.play()
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 2)
        expect(activeWakeLock.isHeld).toBe(true)

        // Pause VideoPlayer while AudioPlayer still plays -> wake lock MUST stay held
        video.pause()
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)
        expect(activeWakeLock.isHeld).toBe(true)

        // Pause AudioPlayer -> all active players paused -> wake lock released immediately
        audio.pause()
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
        expect(activeWakeLock.isHeld).toBe(false)

        video.dispose()
        audio.dispose()
    }

    it("testDisablingKeepScreenOnMidPlaybackReleasesAndReEnablingReacquiresWakeLock", timeoutMs = 10_000L) {
        val initialLocks = ScreenWakeLockManager.activeLockCount
        val video = VideoPlayer("https://example.com/live.mp4")
        video.play()
        expect(video.isPlaying).toBe(true)
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)
        expect(activeWakeLock.isHeld).toBe(true)

        // Turn off keepScreenOn while still playing -> wake lock releases immediately, video stays playing
        video.keepScreenOn = false
        expect(video.getAttribute("data-keep-screen-on")).toEqual("false")
        expect(video.isPlaying).toBe(true)
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
        expect(activeWakeLock.isHeld).toBe(false)

        // Turn keepScreenOn back on while still playing -> wake lock re-acquires immediately
        video.keepScreenOn = true
        expect(video.getAttribute("data-keep-screen-on")).toEqual("true")
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)
        expect(activeWakeLock.isHeld).toBe(true)

        // Dispose while playing -> releases immediately
        video.dispose()
        expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
        expect(activeWakeLock.isHeld).toBe(false)
    }

    it("testSingleWakeLockPerPlayerDoesNotDoubleCountAndReleasesOnNativeEndOrError", timeoutMs = 10_000L) {
        var latestAudioNative: ControllableAudioNativeImpl? = null
        MediaExtension.registerProviders(
            audioPlayer = {
                ControllableAudioNativeImpl().also { latestAudioNative = it }
            }
        )
        val initialLocks = ScreenWakeLockManager.activeLockCount
        val audio = AudioPlayer("https://example.com/track.flac")
        try {
            audio.play()
            // Must count as exactly 1 active lock held by AudioPlayer
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)
            expect(activeWakeLock.isHeld).toBe(true)

            // Natural end from native player releases wake lock immediately
            latestAudioNative?.simulateEnded()
            expect(audio.isPlaying).toBe(false)
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
            expect(activeWakeLock.isHeld).toBe(false)

            // Resume and simulate native playback error -> releases wake lock immediately
            audio.play()
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks + 1)
            expect(activeWakeLock.isHeld).toBe(true)

            latestAudioNative?.simulateError("network lost")
            expect(audio.isPlaying).toBe(false)
            expect(ScreenWakeLockManager.activeLockCount).toEqual(initialLocks)
            expect(activeWakeLock.isHeld).toBe(false)
        } finally {
            audio.dispose()
            MediaExtension.resetProvidersForTest()
        }
    }
}

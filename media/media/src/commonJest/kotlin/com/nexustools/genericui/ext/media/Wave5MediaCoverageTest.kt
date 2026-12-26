package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputDevice
import com.nexustools.genericui.ext.media.vlc.VlcAudioOutputModule
import com.nexustools.genericui.ext.media.vlc.VlcBackendConfigHandler
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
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
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W5MediaDummyFactory(
    override val backendTarget: BackendTarget = BackendTarget.Swing,
    private val videoPlayerProvider: (() -> MediaHeadlessBufferPlayer)? = null
) : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("W5 media dummy factory")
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
    override fun createExtensionNativeImpl(component: AbstractComponent): NativeImpl<*>? =
        if (component is VideoPlayer) videoPlayerProvider?.invoke() else null
}

private class W5MountableVideoPlayer(
    private val factory: NativeFactory
) : VideoPlayer() {
    override fun resolveActiveFactory(): NativeFactory = factory
}

private fun buildW5Wav(sampleRate: Int = 8000, sampleCount: Int = 800): ByteArray {
    val dataBytes = sampleCount * 2
    val total = 44 + dataBytes
    val out = ByteArray(total)
    fun le32(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
        out[off + 2] = ((v ushr 16) and 0xFF).toByte()
        out[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    "RIFF".forEachIndexed { i, c -> out[i] = c.code.toByte() }
    le32(4, total - 8)
    "WAVE".forEachIndexed { i, c -> out[8 + i] = c.code.toByte() }
    "fmt ".forEachIndexed { i, c -> out[12 + i] = c.code.toByte() }
    le32(16, 16)
    out[20] = 1; out[22] = 1
    le32(24, sampleRate)
    le32(28, sampleRate * 2)
    out[32] = 2; out[34] = 16
    "data".forEachIndexed { i, c -> out[36 + i] = c.code.toByte() }
    le32(40, dataBytes)
    for (i in 0 until sampleCount) {
        val sample = if (i % 20 < 10) 4000 else -4000
        out[44 + i * 2] = (sample and 0xFF).toByte()
        out[44 + i * 2 + 1] = ((sample ushr 8) and 0xFF).toByte()
    }
    return out
}

@JestSuite
val wave5MediaCoverageSuite: JestSuiteNode = jestSuite("Wave5MediaCoverageTest") {

    it("covers MediaExtension lifecycle, factory invalidation, vlcConfigHandler, capabilities, and style registration", timeoutMs = 10_000L) {
        val prevFactory = GenericUI.activeFactory
        MediaExtension.resetProvidersForTest()
        try {
            val f1 = W5MediaDummyFactory()
            GenericUI.initialize(f1)
            var detachedCount = 0
            val handler = object : VlcBackendConfigHandler {
                override fun onVlcConfigurationChanged(config: VlcConfiguration) {}
                override fun listAudioOutputModules(): List<VlcAudioOutputModule> = emptyList()
                override fun listAudioOutputDevices(audioOutputModule: String): List<VlcAudioOutputDevice> = emptyList()
                override fun listSupportedHardwareDecodeModes(): List<VlcHardwareDecodeMode> = emptyList()
                override fun listSupportedVideoRenderers(): List<VlcVideoRendererMode> = emptyList()
                override fun onDetached() { detachedCount++ }
            }
            MediaExtension.registerProviders(vlcConfigHandler = handler)
            expect(MediaExtension.supportsVlcConfiguration).toBe(true)
            expect(MediaExtension.hasConfigurablePlayerSettings()).toBe(true)
            expect(MediaExtension.getPlayerSettingsSchema().fieldsByKey.isNotEmpty()).toBe(true)

            // Switching GenericUI.activeFactory invalidates auto-installed providers
            val f2 = W5MediaDummyFactory()
            GenericUI.initialize(f2)
            expect(MediaExtension.createVideoPlayerNative()).toBeNull()
            expect(detachedCount >= 1).toBe(true)

            MediaExtension.registerVlcConfigHandler(null)
            expect(MediaExtension.supportsVlcConfiguration).toBe(false)
            expect(MediaExtension.hasConfigurablePlayerSettings()).toBe(false)
            expect(MediaExtension.getPlayerSettingsSchema().fieldsByKey.isEmpty()).toBe(true)

            expect(MediaExtension.defaultStyleSheet()).toBeNotNull()
            expect(MediaExtension.ensureStyleSheetRegistered()).toBeNotNull()
            expect(MediaExtension.listVlcAudioOutputDevices()).toEqual(emptyList<VlcAudioOutputDevice>())
            expect(MediaExtension.getMediaCapabilities()).toEqual(
                MediaCapabilitiesReport(
                    videoCodecs = emptyMap(),
                    audioCodecs = emptyMap(),
                    containers = emptySet()
                )
            )
            expect(MediaExtension.isVideoCodecSupported(VideoCodec.H264)).toBe(false)
            expect(MediaExtension.isAudioCodecSupported(AudioCodec.AAC)).toBe(false)
            expect(MediaExtension.getSupportedVideoCodecs()).toEqual(emptySet<VideoCodec>())
            expect(MediaExtension.getSupportedAudioCodecs()).toEqual(emptySet<AudioCodec>())
            expect(MediaExtension.supportsAudioTrackSelection()).toBe(false)
            expect(MediaExtension.supportsSubtitleTrackSelection()).toBe(false)
            val sessionMgr = MediaExtension.createMediaSessionManagerNative()
            sessionMgr?.dispose()
            expect(MediaExtension.createMediaNotificationNative()).toBeNull()
            GenericUI.resetForTests()
            MediaExtension.resetProvidersForTest()
            expect(MediaExtension.createMediaSessionManagerNative()).toBeNull()
            expect(MediaExtension.createMediaNotificationNative()).toBeNull()
        } finally {
            MediaExtension.resetProvidersForTest()
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("covers MediaHeadlessBufferPlayer component methods, error URLs, loop/ended playback, and VideoPlayer pre-mount play sync", timeoutMs = 10_000L) {
        val prevFactory = GenericUI.activeFactory
        MediaExtension.resetProvidersForTest()
        try {
            val player = MediaHeadlessBufferPlayer()
            player.setClass("v-main extra")
            player.addClass("active")
            expect(player.hasClass("active")).toBe(true)
            player.removeClass("extra")
            expect(player.getClass()).toEqual("v-main active")
            player.setVisible(false)
            expect(player.isVisible()).toBe(false)
            player.setEnabled(false)
            expect(player.isEnabled()).toBe(false)
            player.setTooltipText("tip")
            expect(player.getTooltipText()).toEqual("tip")
            expect(player.getBounds()).toBeNotNull()
            player.applyComputedStyle(ComputedStyle())

            val errors = ArrayList<String>()
            var endedCount = 0
            player.setOnError { errors.add(it) }
            player.setOnEnded { endedCount++ }

            // Malformed data URL, unsupported data URL container, and missing file path
            player.setSource("data:video/mp4;base64,!!!invalid!!!")
            player.setSource("data:application/octet-stream;base64,AAAA")
            player.setSource("/nonexistent-wave5-media/sample.mp4")
            expect(errors.size).toEqual(3)

            // Duration override without bytes + WAV playback loop + ended
            player.setSource("https://stream.invalid/live.mp4", MediaSourceOptions(durationOverrideSeconds = 0.2))
            expect(player.isMediaReady()).toBe(true)

            val analyzer = AudioAnalyzer()
            try {
                player.attachAudioAnalyzer(analyzer)
                val wavUrl = DataUrlCodec.encodeBytes(buildW5Wav(), "audio/wav")
                player.setSource(wavUrl)
                player.setLoop(true)
                player.play()
                player.stepHeadlessPlaybackIfNeeded(0.25)
                expect(player.isPlaying()).toBe(true)

                player.setLoop(false)
                player.seekTo(0.05)
                player.stepHeadlessPlaybackIfNeeded(0.5)
                expect(endedCount >= 1).toBe(true)
                expect(player.isPlaying()).toBe(false)
                player.dispose()

                // VideoPlayer pre-mount play(), selectedAudioTrack, and native sync
                val headless = MediaHeadlessBufferPlayer()
                val factory = W5MediaDummyFactory { headless }
                GenericUI.initialize(factory)
                val vp = W5MountableVideoPlayer(factory)
                vp.setAudioTracks(listOf(MediaTrackInfo("a0", "English", "en", "aac", isDefault = true, isSelected = false)))
                expect(vp.selectAudioTrackByIndex(-1)).toBe(false)
                expect(vp.selectAudioTrackByIndex(0)).toBe(true)
                vp.selectSubtitleTrackByIndex(null)
                vp.play()
                vp.setSource(wavUrl)
                vp.ensureNativeImpl()
                expect(vp.isPlaying).toBe(true)
                vp.dispose()
            } finally {
                analyzer.dispose()
            }
        } finally {
            MediaExtension.resetProvidersForTest()
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }
}

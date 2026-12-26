package com.nexustools.genericui.component.media

import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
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
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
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
import com.nexustools.genericui.res.Resources
import com.nexustools.genericui.resources.DefaultResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceResolverNativeImpl
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.modules.stream.KNodeStream
import kotlinx.coroutines.delay

private fun buildTestWavBytes(sampleCount: Int = 800, sampleRate: Int = 8000): ByteArray {
    val payloadSize = sampleCount * 2
    val total = 44 + payloadSize
    val out = ByteArray(total)
    fun putAscii(off: Int, s: String) {
        for (i in s.indices) out[off + i] = s[i].code.toByte()
    }
    fun put16(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }
    fun put32(off: Int, v: Int) {
        out[off] = (v and 0xFF).toByte()
        out[off + 1] = ((v ushr 8) and 0xFF).toByte()
        out[off + 2] = ((v ushr 16) and 0xFF).toByte()
        out[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
    putAscii(0, "RIFF")
    put32(4, total - 8)
    putAscii(8, "WAVE")
    putAscii(12, "fmt ")
    put32(16, 16)
    put16(20, 1)
    put16(22, 1)
    put32(24, sampleRate)
    put32(28, sampleRate * 2)
    put16(32, 2)
    put16(34, 16)
    putAscii(36, "data")
    put32(40, payloadSize)
    for (i in 0 until sampleCount) {
        val sample = ((i % 32) - 16) * 512
        put16(44 + i * 2, sample)
    }
    return out
}

private class ResourceOverrideNativeFactory(
    private val urlOverrides: Map<Int, String>,
    private val byteOverrides: Map<Int, ByteArray>
) : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in PlayerResourceAndReadableTest")
    override val backendTarget: BackendTarget = BackendTarget.Swing
    override fun createResourceResolver(): ResourceResolverNativeImpl =
        object : DefaultResourceResolverNativeImpl() {
            override fun resolveUrl(resId: ResourceID): String =
                urlOverrides[resId.id] ?: super.resolveUrl(resId)

            override fun resolveBytes(resId: ResourceID): ByteArray? =
                byteOverrides[resId.id] ?: super.resolveBytes(resId)
        }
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

@JestSuite
val playerResourceAndReadableSuite: JestSuiteNode = jestSuite("PlayerResourceAndReadableTest") {
    var previousFactory: NativeFactory? = null
    val urlOverrides = mutableMapOf<Int, String>()
    val byteOverrides = mutableMapOf<Int, ByteArray>()

    beforeEach {
        MediaExtension.resetProvidersForTest()
        previousFactory = GenericUI.activeFactory
        urlOverrides.clear()
        byteOverrides.clear()
        GenericUI.activeFactory = ResourceOverrideNativeFactory(urlOverrides, byteOverrides)
    }

    afterEach {
        GenericUI.activeFactory = previousFactory
        urlOverrides.clear()
        byteOverrides.clear()
        MediaExtension.resetProvidersForTest()
    }

    it("VideoPlayer and AudioPlayer support ResourceID constructors and polymorphic setSource overloads", timeoutMs = 10_000L) {
        val sampleRes = ResourceID(
            id = 0x7F070101,
            type = ResourceType.RAW,
            name = "sample_clip",
            relativePath = "app/raw/sample_clip.mp4"
        )
        Resources.activeTable.registerResourceId(sampleRes)
        urlOverrides[sampleRes.id] = "https://assets.example.com/sample_clip.mp4"

        val videoFromRes = VideoPlayer(sampleRes)
        val audioFromRes = AudioPlayer(sampleRes)
        expect(videoFromRes.sourceResourceId).toEqual(sampleRes)
        expect(audioFromRes.sourceResourceId).toEqual(sampleRes)
        expect(videoFromRes.sourceUrl).toEqual("https://assets.example.com/sample_clip.mp4")
        expect(audioFromRes.sourceUrl).toEqual("https://assets.example.com/sample_clip.mp4")
        expect(videoFromRes.awaitMediaReady(200L)).toBe(true)
        expect(audioFromRes.awaitMediaReady(200L)).toBe(true)

        val players: List<Player> = listOf(videoFromRes, audioFromRes)
        for (p in players) {
            p.setSource("https://example.com/other.mp4")
            expect(p.sourceResourceId).toBeNull()
            expect(p.sourceUrl).toEqual("https://example.com/other.mp4")

            p.setSource(sampleRes, MediaSourceOptions(seekOffsetSeconds = 2.0, durationOverrideSeconds = 30.0))
            expect(p.sourceResourceId).toEqual(sampleRes)
            expect(p.seekOffsetSeconds).toEqual(2.0)
            expect(p.durationSeconds).toEqual(30.0)

            val stream = KNodeStream.readableFromBytes(buildTestWavBytes())
            p.setSource(stream, mimeType = "audio/wav", contentLength = 1644L, options = MediaSourceOptions(durationOverrideSeconds = 5.0))
            expect(p.sourceResourceId).toBeNull()
            expect(p.sourceUrl).toBeNull()
            expect(p.durationSeconds).toEqual(5.0)
            p.dispose()
        }
    }

    it("MediaHeadlessBufferPlayer decodes WAV from ResourceID and KNodeReadable", timeoutMs = 10_000L) {
        val wavBytes = buildTestWavBytes(sampleCount = 4000, sampleRate = 8000) // 0.5s
        val wavRes = ResourceID(
            id = 0x7F070102,
            type = ResourceType.RAW,
            name = "tone_wav",
            relativePath = "app/raw/tone_wav.wav"
        )
        Resources.activeTable.registerResourceId(wavRes)
        byteOverrides[wavRes.id] = wavBytes

        val headless = MediaHeadlessBufferPlayer()
        headless.setSourceResource(wavRes, MediaSourceOptions(seekOffsetSeconds = 0.1))
        expect(headless.isMediaReady()).toBe(true)
        expect(kotlin.math.abs(headless.getDurationSeconds() - 0.5) <= 0.05).toBe(true)
        expect(headless.getAudioTracks().size).toEqual(1)
        expect(kotlin.math.abs(headless.getCurrentTimeSeconds() - 0.1) <= 0.01).toBe(true)

        val stream = KNodeStream.readableFromBytes(wavBytes)
        var readyFromStream = false
        headless.setOnMediaReady { readyFromStream = true }
        headless.setSourceReadable(stream, mimeType = "audio/wav", contentLength = wavBytes.size.toLong())

        var waited = 0
        while (!headless.isMediaReady() && waited < 40) {
            delay(15L)
            waited++
        }
        expect(headless.isMediaReady()).toBe(true)
        expect(readyFromStream).toBe(true)
        expect(kotlin.math.abs(headless.getDurationSeconds() - 0.5) <= 0.05).toBe(true)
        headless.dispose()
    }

    it("VideoPlayerNativeImpl and AudioPlayerNativeImpl default setSourceResource delegates resolved URL", timeoutMs = 10_000L) {
        val resId = ResourceID(
            id = 0x7F070103,
            type = ResourceType.RAW,
            name = "delegated_clip",
            relativePath = "app/raw/delegated_clip.mp4"
        )
        Resources.activeTable.registerResourceId(resId)
        urlOverrides[resId.id] = "https://cdn.example.com/delegated_clip.mp4"

        var capturedVideoUrl: String? = null
        val videoNative = object : VideoPlayerNativeImpl<Any?> {
            override val nativeWidget: Any? = null
            override val componentClassPrefix: String = "video-player"
            override var isDisposed: Boolean = false
            override fun setClass(className: String) {}
            override fun getClass(): String = ""
            override fun addClass(className: String) {}
            override fun removeClass(className: String) {}
            override fun hasClass(className: String): Boolean = false
            override fun setVisible(visible: Boolean) {}
            override fun isVisible(): Boolean = true
            override fun setEnabled(enabled: Boolean) {}
            override fun isEnabled(): Boolean = true
            override fun setTooltipText(tooltip: String?) {}
            override fun getTooltipText(): String? = null
            override fun getBounds() = com.nexustools.genericui.geometry.Rect(0, 0, 0, 0)
            override fun applyComputedStyle(style: com.nexustools.genericui.style.css.ComputedStyle) {}
            override fun setOnClick(listener: (() -> Unit)?) {}
            override fun setOnDoubleClick(listener: (() -> Unit)?) {}
            override fun setOnContextMenu(listener: ((com.nexustools.genericui.event.PointerEvent) -> Unit)?) {}
            override fun setOnPointerDown(listener: ((com.nexustools.genericui.event.PointerEvent) -> Unit)?) {}
            override fun setOnPointerMove(listener: ((com.nexustools.genericui.event.PointerEvent) -> Unit)?) {}
            override fun setOnPointerUp(listener: ((com.nexustools.genericui.event.PointerEvent) -> Unit)?) {}
            override fun setOnWheel(listener: ((com.nexustools.genericui.event.WheelEvent) -> Unit)?) {}
            override fun setOnKeyDown(listener: ((com.nexustools.genericui.event.KeyEvent) -> Unit)?) {}
            override fun setOnKeyUp(listener: ((com.nexustools.genericui.event.KeyEvent) -> Unit)?) {}
            override fun dispose() { isDisposed = true }
            override fun setSource(url: String, options: MediaSourceOptions) { capturedVideoUrl = url }
            override fun play() {}
            override fun pause() {}
            override fun stop() {}
            override fun seekTo(seconds: Double) {}
            override fun getCurrentTimeSeconds(): Double = 0.0
            override fun getDurationSeconds(): Double = 0.0
            override fun isPlaying(): Boolean = false
            override fun setPlaybackSpeed(speed: Float) {}
            override fun getPlaybackSpeed(): Float = 1f
            override fun setVolume(volume: Float) {}
            override fun getVolume(): Float = 1f
            override fun setMuted(muted: Boolean) {}
            override fun isMuted(): Boolean = false
            override fun setResizeMode(mode: com.nexustools.genericui.enums.media.VideoResizeMode) {}
            override fun getResizeMode() = com.nexustools.genericui.enums.media.VideoResizeMode.FIT
            override fun getAudioTracks(): List<MediaTrackInfo> = emptyList()
            override fun selectAudioTrack(trackId: String): Boolean = false
            override fun getSubtitleTracks(): List<SubtitleTrackInfo> = emptyList()
            override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {}
            override fun selectSubtitleTrack(trackId: String?): Boolean = false
            override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
            override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
            override fun setOnDurationChanged(listener: ((Double) -> Unit)?) {}
            override fun setOnEnded(listener: (() -> Unit)?) {}
            override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) {}
            override fun setOnError(listener: ((String) -> Unit)?) {}
        }

        var capturedAudioUrl: String? = null
        val audioNative = object : AudioPlayerNativeImpl {
            override var isDisposed: Boolean = false
            override fun dispose() { isDisposed = true }
            override fun setSource(url: String, options: MediaSourceOptions) { capturedAudioUrl = url }
            override fun play() {}
            override fun pause() {}
            override fun stop() {}
            override fun seekTo(seconds: Double) {}
            override fun getCurrentTimeSeconds(): Double = 0.0
            override fun getDurationSeconds(): Double = 0.0
            override fun isPlaying(): Boolean = false
            override fun setVolume(volume: Float) {}
            override fun getVolume(): Float = 1f
            override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
            override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) {}
            override fun setOnEnded(listener: (() -> Unit)?) {}
            override fun setOnError(listener: ((String) -> Unit)?) {}
        }

        videoNative.setSourceResource(resId)
        audioNative.setSourceResource(resId)
        expect(capturedVideoUrl).toEqual("https://cdn.example.com/delegated_clip.mp4")
        expect(capturedAudioUrl).toEqual("https://cdn.example.com/delegated_clip.mp4")
        videoNative.dispose()
        audioNative.dispose()
    }
}

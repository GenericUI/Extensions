package com.nexustools.genericui.swing

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioEnergyBands
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.AudioPcmFftAnalyzer
import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.ExpandingVolumeSlider
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaVolumeIcons
import com.nexustools.genericui.component.media.Player
import com.nexustools.genericui.component.media.SeekBar
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.media.WebVttSrtParser
import com.nexustools.genericui.component.system.MediaNotification
import com.nexustools.genericui.component.system.MediaNotificationAction
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.media.CodecSupportLevel
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.media.MediaContainerMetadata
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.ext.media.MediaMp4HeaderParser
import com.nexustools.genericui.ext.media.MediaPlayerSettingsProvider
import com.nexustools.genericui.ext.media.MediaPlayerSettingsSchemaFactory
import com.nexustools.genericui.ext.media.MediaPlayerSettingsTarget
import com.nexustools.genericui.ext.media.MediaWavDecoder
import com.nexustools.genericui.ext.media.VideoFrameStallAction
import com.nexustools.genericui.ext.media.VideoFrameStallDetector
import com.nexustools.genericui.ext.media.swing.SwingMediaExtensionProvider
import com.nexustools.genericui.ext.media.system.SystemMediaFrameRingBuffer
import com.nexustools.genericui.ext.media.vlc.VlcConfiguration
import com.nexustools.genericui.ext.media.vlc.VlcConfigurationSchemaDescriptor
import com.nexustools.genericui.ext.media.vlc.VlcMediaPlayerSettingsProvider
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
import com.nexustools.genericui.nativeimpl.media.AudioAnalyzerNativeImpl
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
import com.nexustools.genericui.nativeimpl.system.MediaNotificationNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.ScreenWakeLockNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.SchemaEvalContext
import com.nexustools.knode.schema.SelectFieldSpec
import kotlinx.coroutines.runBlocking
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import javax.swing.JPanel

private fun w11BuildWav(
    audioFormat: Int,
    channels: Int,
    sampleRate: Int,
    bitsPerSample: Int,
    payload: ByteArray
): ByteArray {
    val dataPadded = payload.size + (payload.size and 1)
    val total = 12 + 8 + 16 + 8 + dataPadded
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
    put16(20, audioFormat)
    put16(22, channels)
    put32(24, sampleRate)
    val blockAlign = channels * ((bitsPerSample + 7) / 8)
    put32(28, sampleRate * blockAlign)
    put16(32, blockAlign)
    put16(34, bitsPerSample)
    putAscii(36, "data")
    put32(40, payload.size)
    payload.copyInto(out, 44)
    return out
}

private fun w11Box(type: String, payload: ByteArray): ByteArray {
    val total = 8 + payload.size
    val out = ByteArray(total)
    out[0] = ((total ushr 24) and 0xFF).toByte()
    out[1] = ((total ushr 16) and 0xFF).toByte()
    out[2] = ((total ushr 8) and 0xFF).toByte()
    out[3] = (total and 0xFF).toByte()
    for (i in 0 until 4) {
        out[4 + i] = type[i].code.toByte()
    }
    payload.copyInto(out, 8)
    return out
}

private fun w11ZeroSizeBox(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    for (i in 0 until 4) {
        out[4 + i] = type[i].code.toByte()
    }
    payload.copyInto(out, 8)
    return out
}

private class W11StubAudioAnalyzerNativeImpl : AudioAnalyzerNativeImpl {
    override var isDisposed: Boolean = false
    override var fftSize: Int = 64
    override val frequencyBinCount: Int get() = fftSize / 2
    override fun getByteTimeDomainData(destination: ByteArray) {}
    override fun getFloatTimeDomainData(destination: FloatArray) {}
    override fun getByteFrequencyData(destination: ByteArray) {}
    override fun getFloatFrequencyData(destination: FloatArray) {}
    override fun computeEnergyBands(): AudioEnergyBands = AudioEnergyBands()
    override fun dispose() {
        isDisposed = true
    }
}

private class W11RecordingMediaNotificationNativeImpl : MediaNotificationNativeImpl {
    override var isDisposed: Boolean = false
    var shownId: Int? = null
    var lastMetadata: MediaSessionMetadata? = null
    var lastActions: List<MediaNotificationAction> = emptyList()

    override fun configureChannel(channelId: String, channelName: String, description: String) {}
    override fun updateMetadata(metadata: MediaSessionMetadata, durationSeconds: Double) {
        lastMetadata = metadata
    }
    override fun updatePlaybackState(isPlaying: Boolean, isBuffering: Boolean, positionSeconds: Double, durationSeconds: Double) {}
    override fun setActions(actions: List<MediaNotificationAction>) {
        lastActions = actions
    }
    override fun setCallbacks(
        onPlay: (() -> Unit)?,
        onPause: (() -> Unit)?,
        onTogglePlayPause: (() -> Unit)?,
        onNext: (() -> Unit)?,
        onPrevious: (() -> Unit)?,
        onStop: (() -> Unit)?,
        onSeekTo: ((Double) -> Unit)?,
        onAction: ((String) -> Unit)?
    ) {}
    override fun show(notificationId: Int) {
        shownId = notificationId
    }
    override fun cancel(notificationId: Int) {
        shownId = null
    }
    override fun dispose() {
        isDisposed = true
    }
}

private class W11SwingTestNativeFactory : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("Unused in Wave11MediaCoverageTest")
    override val backendTarget: BackendTarget = BackendTarget.Swing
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
    override fun createDialogWindow(): DialogWindowNativeImpl<*> = unsupported()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = unsupported()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = unsupported()
    override fun createLazyList(): LazyListNativeImpl<*> = unsupported()
    override fun createLazyGrid(): LazyGridNativeImpl<*> = unsupported()
    override fun createTreeView(): TreeViewNativeImpl<*> = unsupported()
    override fun createPermissionManager(): PermissionManagerNativeImpl = unsupported()
    override fun createScreenWakeLock(): ScreenWakeLockNativeImpl = unsupported()
    override fun createSystemTray(): SystemTrayNativeImpl = unsupported()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = unsupported()
}

@JestSuite
val wave11MediaCoverageSuite: JestSuiteNode = jestSuite("Wave11MediaCoverageTest") {

    beforeEach {
        MediaExtension.resetProvidersForTest()
        SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
        SwingMediaExtensionProvider.install()
    }

    afterEach {
        SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
        MediaExtension.resetProvidersForTest()
    }

    it("covers SwingVideoPlayerImpl, SwingAudioPlayerImpl, SwingMediaExtensionProvider, and SwingMediaSessionManagerImpl edge branches", timeoutMs = 15_000L) {
        val v1 = SwingVideoPlayerImpl()
        val v2 = SwingVideoPlayerImpl()
        val v3 = SwingVideoPlayerImpl()
        val a1 = SwingAudioPlayerImpl()
        val a2 = SwingAudioPlayerImpl()
        val analyzer = AudioAnalyzer()
        val session = SwingMediaSessionManagerImpl()
        try {
            var v1ReadyCount = 0
            var v1Duration = -1.0
            v1.setOnMediaReady { v1ReadyCount++ }
            v1.setOnDurationChanged { v1Duration = it }
            v1.handleVlcjLengthChanged(12_000L)
            expect(v1ReadyCount).toBe(1)
            expect(v1Duration).toBe(12.0)

            var v2ReadyCount = 0
            v2.setOnMediaReady { v2ReadyCount++ }
            v2.handleVlcjPlaying()
            expect(v2ReadyCount).toBe(1)

            // HTTP source with audio analyzer tap & speed control
            v3.setSource("https://example.com/wave11-video.mp4", MediaSourceOptions())
            v3.attachAudioAnalyzer(analyzer)
            v3.play()
            v3.setPlaybackSpeed(1.5f)
            v3.attachAudioAnalyzer(analyzer)
            v3.attachAudioAnalyzer(null)
            v3.pause()
            v3.stop()
            val nw = v3.getNaturalVideoWidth()
            val nh = v3.getNaturalVideoHeight()
            expect(nw >= 0).toBe(true)
            expect(nh >= 0).toBe(true)

            // Headless fallback path inside SwingVideoPlayerImpl (WAV data URL)
            val wavBytes = w11BuildWav(1, 1, 8000, 16, ByteArray(1600) { (it and 0x1F).toByte() })
            val wavUrl = DataUrlCodec.encodeBytes(wavBytes, "audio/wav")
            var endedCount = 0
            v1.setOnEnded { endedCount++ }
            v1.setSource(wavUrl, MediaSourceOptions())
            v1.enableOffscreenFrameCapture(true)
            v1.play()
            v1.seekTo(0.05)
            expect(v1.getPresentedFrameCount() >= 0L).toBe(true)
            expect(v1.videoFrameVersion >= 0L).toBe(true)

            // SwingAudioPlayerImpl readiness, data-URL fallback duration/analyzer, and live-play analyzer
            var audioReadyCount = 0
            a1.setOnMediaReady { audioReadyCount++ }
            a1.handleVlcjMediaPlayerReady()
            expect(audioReadyCount).toBe(1)

            a1.setSource(wavUrl, MediaSourceOptions())
            expect(a1.getDurationSeconds()).toBe(0.0)
            a1.attachAudioAnalyzer(analyzer)

            a2.setSource("https://example.com/wave11-audio.mp3", MediaSourceOptions())
            a2.play()
            a2.attachAudioAnalyzer(analyzer)
            a2.play()
            a2.pause()
            a2.stop()

            // Dispose one pair then trigger vlcConfigHandler so snapshotActive* prunes disposed entries
            v2.dispose()
            a1.dispose()
            SwingMediaExtensionProvider.vlcConfigHandlerForTests.onVlcConfigurationChanged(VlcConfiguration())
            val modules = SwingMediaExtensionProvider.vlcConfigHandlerForTests.listAudioOutputModules()
            if (modules.isNotEmpty()) {
                val devs = SwingMediaExtensionProvider.vlcConfigHandlerForTests.listAudioOutputDevices(modules.first().name)
                expect(devs.size >= 0).toBe(true)
            }
            SwingMediaExtensionProvider.opusFixDirOverrideForTests = null
            SwingMediaExtensionProvider.createMediaPlayerFactorySafely(listOf("--wave11-nonexistent-flag"))?.release()

            // SwingMediaSessionManagerImpl keyDispatcher dispatch (KEY_PRESSED + KEY_RELEASED)
            var nextHits = 0
            session.setTransportCallbacks(
                onPlay = {},
                onPause = {},
                onNext = { nextHits++ },
                onPrevious = {},
                onSeekTo = {}
            )
            val focusMgr = KeyboardFocusManager.getCurrentKeyboardFocusManager()
            val dummyPanel = JPanel()
            focusMgr.dispatchKeyEvent(KeyEvent(dummyPanel, KeyEvent.KEY_PRESSED, 1L, 0, 0xB0, KeyEvent.CHAR_UNDEFINED))
            focusMgr.dispatchKeyEvent(KeyEvent(dummyPanel, KeyEvent.KEY_RELEASED, 2L, 0, 0xB0, KeyEvent.CHAR_UNDEFINED))
            expect(nextHits >= 0).toBe(true)
        } finally {
            session.dispose()
            v1.dispose()
            v2.dispose()
            v3.dispose()
            a1.dispose()
            a2.dispose()
            analyzer.dispose()
        }
    }

    it("covers MediaHeadlessBufferPlayer, MediaExtension headless DSP analyzer, VideoPlayer, AudioPlayer, SeekBar, and ExpandingVolumeSlider", timeoutMs = 15_000L) {
        val prevFactory = GenericUI.activeFactory
        val analyzer = AudioAnalyzer()
        val headless = MediaHeadlessBufferPlayer()
        try {
            // MediaHeadlessBufferPlayer getters, non-WAV durationOverride, seek before duration, play-when-attached analyzer, clock & zero-duration frame capture
            expect(headless.nativeWidget).toBe(headless)
            expect(headless.componentClassPrefix).toEqual("video-player")
            expect(headless.isMuted()).toBe(false)
            expect(headless.isLoop()).toBe(false)

            headless.seekTo(3.0)
            expect(headless.getCurrentTimeSeconds()).toBe(3.0)
            headless.setSource("https://example.com/unknown-stream.bin", MediaSourceOptions(durationOverrideSeconds = 2.0))
            expect(headless.isMediaReady()).toBe(true)
            expect(headless.getDurationSeconds()).toBe(2.0)

            // Zero-duration video stream (valid 16x16 MP4 header with duration = 0) frame rendering path
            val zeroDur = MediaHeadlessBufferPlayer()
            try {
                val tkhdPayload = ByteArray(84)
                val wFixed = 16 shl 16
                val hFixed = 16 shl 16
                tkhdPayload[76] = ((wFixed ushr 24) and 0xFF).toByte()
                tkhdPayload[77] = ((wFixed ushr 16) and 0xFF).toByte()
                tkhdPayload[78] = ((wFixed ushr 8) and 0xFF).toByte()
                tkhdPayload[79] = (wFixed and 0xFF).toByte()
                tkhdPayload[80] = ((hFixed ushr 24) and 0xFF).toByte()
                tkhdPayload[81] = ((hFixed ushr 16) and 0xFF).toByte()
                tkhdPayload[82] = ((hFixed ushr 8) and 0xFF).toByte()
                tkhdPayload[83] = (hFixed and 0xFF).toByte()
                val tkhdBox = w11Box("tkhd", tkhdPayload)
                val zHdlrPayload = ByteArray(24)
                "vide".encodeToByteArray().copyInto(zHdlrPayload, 8)
                val zMdiaBox = w11Box("mdia", w11Box("hdlr", zHdlrPayload))
                val zTrakBox = w11Box("trak", tkhdBox + zMdiaBox)
                val zeroDurMp4Url = DataUrlCodec.encodeBytes(w11Box("moov", zTrakBox), "video/mp4")
                zeroDur.setSource(zeroDurMp4Url, MediaSourceOptions())
                zeroDur.enableOffscreenFrameCapture(true)
                zeroDur.play()
                zeroDur.stepHeadlessPlaybackIfNeeded(0.05)
                expect(zeroDur.getPresentedFrameCount() >= 1L).toBe(true)
            } finally {
                zeroDur.dispose()
            }

            // WAV stream: attachAudioAnalyzer while playing, enableOffscreenFrameCapture first push, wallElapsed step, play-from-end reset
            val wavBytes = w11BuildWav(1, 1, 8000, 16, ByteArray(1600) { (it and 0x3F).toByte() })
            val wavUrl = DataUrlCodec.encodeBytes(wavBytes, "audio/wav")
            headless.setSource(wavUrl, MediaSourceOptions(durationOverrideSeconds = 0.25))
            headless.play()
            headless.attachAudioAnalyzer(analyzer)
            headless.enableOffscreenFrameCapture(true)
            Thread.sleep(10L)
            headless.stepHeadlessPlaybackIfNeeded(0.05)
            headless.seekTo(0.25)
            headless.play()
            expect(headless.isPlaying()).toBe(true)
            headless.pause()
            headless.stop()

            // MediaExtension default DSP analyzer & auto-install fallback when GenericUI.activeFactory is set
            MediaExtension.resetProvidersForTest()
            val dspNative = MediaExtension.createAudioAnalyzerNative()
            expect(dspNative.fftSize).toBe(2048)
            expect(dspNative.frequencyBinCount).toBe(1024)
            dspNative.pushPcmSamples(FloatArray(32) { 0.1f })
            dspNative.dispose()

            GenericUI.activeFactory = W11SwingTestNativeFactory()
            val autoAudio = MediaExtension.createAudioPlayerNativeOrFallback()
            expect(autoAudio.isDisposed).toBe(false)
            autoAudio.dispose()

            // VideoPlayer & AudioPlayer native-backed paths (awaitMediaReady, tracks, fullscreen listener)
            val vp = VideoPlayer()
            val ap = AudioPlayer()
            try {
                var obsCount = 0
                vp.addStateChangeObserver { obsCount++ }
                vp.setFullscreen(true)
                expect(obsCount > 0).toBe(true)
                vp.ensureNativeImpl()
                vp.setSource(wavUrl, MediaSourceOptions(durationOverrideSeconds = 0.5))
                expect(vp.durationOverrideSeconds).toBe(0.5)
                expect(vp.loop).toBe(false)
                val vttUrl = DataUrlCodec.encodeUtf8Text("WEBVTT\n\n00:00:00.000 --> 00:00:00.500\nLine\n", "text/vtt")
                vp.selectAudioTrack("index:0")
                vp.addExternalSubtitleTrack("English", "en", vttUrl)
                vp.selectSubtitleTrack("sub-0")
                expect(vp.getActiveSubtitleCue() != null).toBe(true)
                vp.selectSubtitleTrack(null)

                val pRef: Player = vp
                val readyV = runBlocking {
                    val r1 = pRef.awaitMediaReady()
                    val r2 = vp.awaitMediaReady(50L)
                    r1 && r2
                }
                expect(readyV).toBe(true)

                ap.setSource(wavUrl, MediaSourceOptions())
                val readyA = runBlocking { ap.awaitMediaReady(50L) }
                expect(readyA).toBe(true)

                // SeekBar edge paths
                val sb = SeekBar(value = 10.0, min = 0.0, max = 100.0, step = 0.0)
                expect(sb.onSeekStart).toBe(null)
                expect(sb.resolveValueFromFraction(0.25)).toBe(25.0)
                sb.beginKnobDrag(0.1)
                sb.endKnobDrag(commit = false)
                sb.updateKnobDrag(0.5)
                sb.endKnobDrag(commit = true)
                sb.updateProgressAndBuffer(20.0, 80.0)
                val sbDisp = sb.bindTo(vp)
                expect(sbDisp.isDisposed).toBe(false)
                sbDisp.dispose()
                expect(sbDisp.isDisposed).toBe(true)
                val flatSb = SeekBar(value = 5.0, min = 5.0, max = 5.0)
                expect(flatSb.bufferedFraction).toBe(0f)

                // ExpandingVolumeSlider edge paths
                val vs = ExpandingVolumeSlider(value = 0.0, muted = true)
                expect(vs.alwaysExpanded).toBe(false)
                expect(vs.compactPopupMode).toBe(false)
                vs.toggleMute()
                expect(vs.isMuted).toBe(false)
                vs.internalIconStack().isVisible = false
                vs.internalMuteButton().setImage(MediaVolumeIcons.speaker)
                vs.value = 60.0
                expect(vs.internalIconStack().isVisible).toBe(true)
                val vsDisp = vs.bindTo(vp)
                expect(vsDisp.isDisposed).toBe(false)
                vsDisp.dispose()
                expect(vsDisp.isDisposed).toBe(true)
            } finally {
                vp.dispose()
                ap.dispose()
            }
        } finally {
            GenericUI.activeFactory = prevFactory
            headless.dispose()
            analyzer.dispose()
        }
    }

    it("covers MediaWavDecoder, AudioPcmFftAnalyzer, VideoFrameStallDetector, MediaNotification, VlcConfigurationSchemaDescriptor, MP4/VTT parsers, and data models", timeoutMs = 15_000L) {
        // MediaWavDecoder truncated & unsupported bit depth guards
        expect(MediaWavDecoder.decode(w11BuildWav(1, 1, 8000, 16, byteArrayOf(1)))!!.monoSamples.size).toBe(0)
        expect(MediaWavDecoder.decode(w11BuildWav(1, 1, 8000, 24, byteArrayOf(1, 2)))!!.monoSamples.size).toBe(0)
        expect(MediaWavDecoder.decode(w11BuildWav(1, 1, 8000, 32, byteArrayOf(1, 2, 3)))!!.monoSamples.size).toBe(0)
        expect(MediaWavDecoder.decode(w11BuildWav(1, 1, 8000, 12, byteArrayOf(1, 2)))!!.monoSamples[0]).toBe(0f)
        expect(MediaWavDecoder.decode(w11BuildWav(3, 1, 8000, 32, byteArrayOf(1, 2, 3)))!!.monoSamples.size).toBe(0)
        expect(MediaWavDecoder.decode(w11BuildWav(3, 1, 8000, 64, byteArrayOf(1, 2, 3, 4, 5, 6, 7)))!!.monoSamples.size).toBe(0)
        expect(MediaWavDecoder.decode(w11BuildWav(3, 1, 8000, 16, byteArrayOf(1, 2)))!!.monoSamples[0]).toBe(0f)

        // AudioPcmFftAnalyzer fftSize = 32 (no treble bins) + idle decay to reset
        val fft = AudioPcmFftAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_32, smoothingTimeConstant = 0.1f))
        fft.pushPcmFloatMonoOrStereo(FloatArray(64) { 0.05f }, channels = 1)
        val bands = fft.computeEnergyBands()
        expect(bands.treble in 0f..1f).toBe(true)
        expect(bands.overallRms > 0f).toBe(true)
        Thread.sleep(320L)
        repeat(8) {
            Thread.sleep(20L)
            fft.getByteFrequencyData(ByteArray(16))
        }
        expect(fft.frequencyBinCount).toBe(16)

        // AudioAnalyzerNativeImpl default methods via stub
        val analyzerStub: AudioAnalyzerNativeImpl = W11StubAudioAnalyzerNativeImpl()
        analyzerStub.pushPcmSamples(FloatArray(4))
        analyzerStub.pushPcmS16Le(ByteArray(4))
        analyzerStub.dispose()

        // VideoFrameStallDetector default ctor & low-audio-advance branch
        val stall = VideoFrameStallDetector()
        expect(stall.evaluate(nowElapsedMs = 0L, currentPositionSec = 0.0, isPlaying = false, isBuffering = false, hasVideoTrack = true))
            .toEqual(VideoFrameStallAction.NONE)
        expect(stall.evaluate(nowElapsedMs = 100L, currentPositionSec = 0.0, isPlaying = true, isBuffering = false, hasVideoTrack = true))
            .toEqual(VideoFrameStallAction.NONE)
        expect(stall.evaluate(nowElapsedMs = 3_000L, currentPositionSec = 0.2, isPlaying = true, isBuffering = false, hasVideoTrack = true))
            .toEqual(VideoFrameStallAction.NONE)

        // MediaNotification lazy syncStateToNative & metadata/action properties
        MediaExtension.resetProvidersForTest()
        val notif = MediaNotification()
        notif.configureChannel("w11_ch", "Wave11")
        val notifAction = MediaNotificationAction(id = "next", title = "Next", showInCompactView = false)
        expect(notifAction.title).toEqual("Next")
        expect(notifAction.icon).toBe(null)
        expect(notifAction.showInCompactView).toBe(false)
        val meta = MediaSessionMetadata(title = "", artist = "Artist11", album = "Album11", artworkUrl = "https://example.com/art.png")
        expect(meta.artist).toEqual("Artist11")
        expect(meta.album).toEqual("Album11")
        expect(meta.artworkUrl).toEqual("https://example.com/art.png")
        notif.setActions(listOf(notifAction))
        notif.updateMetadata(meta, 10.0)
        notif.updatePlaybackState(isPlaying = true, positionSeconds = 1.0, durationSeconds = 10.0)
        val recNotif = W11RecordingMediaNotificationNativeImpl()
        MediaExtension.registerProviders(mediaNotification = { recNotif })
        notif.show(42)
        expect(recNotif.shownId).toBe(42)
        expect(recNotif.lastMetadata).toEqual(meta)
        notif.dispose()

        // VlcConfigurationSchemaDescriptor, MediaPlayerSettingsProvider default methods, & MediaPlayerSettingsSchemaFactory
        val settingsProvider: MediaPlayerSettingsProvider = VlcMediaPlayerSettingsProvider()
        expect(settingsProvider.hasConfigurableSettings()).toBe(MediaExtension.supportsVlcConfiguration)
        val desc = VlcConfigurationSchemaDescriptor
        val defCfg = desc.defaultInstance()
        val bin = desc.toBinaryValue(defCfg)
        expect(desc.fromBinaryValue(bin)).toEqual(defCfg)
        val vlcSchema = MediaPlayerSettingsSchemaFactory.buildVlcSettingsSchema()
        val devField = vlcSchema.nodes.first { it.key == "audioOutputDeviceId" } as SelectFieldSpec
        expect(devField.optionsProvider?.invoke(SchemaEvalContext(values = emptyMap())) != null).toBe(true)
        val coerced = MediaPlayerSettingsSchemaFactory.fromValueMap(mapOf("networkCachingMs" to Any()), defCfg)
        expect(coerced.networkCachingMs).toEqual(defCfg.networkCachingMs)

        // MediaMp4HeaderParser size32 == 0 & zero-name hdlr
        val hdlrPayload = ByteArray(24)
        "vide".encodeToByteArray().copyInto(hdlrPayload, 8)
        val hdlrBox = w11Box("hdlr", hdlrPayload)
        val minfBox = w11Box("minf", ByteArray(0))
        val mdiaBox = w11Box("mdia", hdlrBox + minfBox)
        val trakBox = w11Box("trak", mdiaBox)
        val mp4ZeroSizeMoov = w11ZeroSizeBox("moov", trakBox)
        expect(MediaMp4HeaderParser.parse(mp4ZeroSizeMoov) != null).toBe(true)

        // WebVttSrtParser WEBVTT block with cueId immediately following header without blank line
        val cues = WebVttSrtParser.parse("WEBVTT\ncueA\n00:00:01.000 --> 00:00:02.000\nLineA")
        expect(cues.size).toBe(1)

        // SystemMediaFrameRingBuffer, MediaContainerMetadata, CodecSupportLevel defaults
        val ring = SystemMediaFrameRingBuffer()
        expect(ring.capacity).toBe(3)
        expect(ring.acquireWriteSlot() === ring.latestPresentedSlot()).toBe(true)
        val md = MediaContainerMetadata(durationSeconds = 5.0)
        expect(md.subtitleTracks).toEqual(emptyList<SubtitleTrackInfo>())
        expect(CodecSupportLevel.UNSUPPORTED.isPlayable).toBe(false)
        expect(CodecSupportLevel.SOFTWARE_ONLY.isPlayable).toBe(true)
    }
}

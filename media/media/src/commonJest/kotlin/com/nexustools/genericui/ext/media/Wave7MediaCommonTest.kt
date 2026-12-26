package com.nexustools.genericui.ext.media

import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.AudioPlayer
import com.nexustools.genericui.component.media.MediaCapabilitiesReport
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleCue
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.modules.stream.KNodeStream
import com.nexustools.genericui.component.system.MediaNotification
import com.nexustools.genericui.component.system.MediaNotificationAction
import com.nexustools.genericui.component.system.MediaSessionManager
import com.nexustools.genericui.component.system.MediaSessionMetadata
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.media.AudioCodec
import com.nexustools.genericui.enums.media.CodecSupportLevel
import com.nexustools.genericui.enums.media.MediaContainer
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoCodec
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.media.vlc.VlcHardwareDecodeMode
import com.nexustools.genericui.ext.media.vlc.VlcVideoRendererMode
import com.nexustools.genericui.ext.mediacontrols.MediaControlAction
import com.nexustools.genericui.geometry.Rect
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
import com.nexustools.genericui.nativeimpl.system.MediaNotificationNativeImpl
import com.nexustools.genericui.nativeimpl.system.MediaSessionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabContainerNativeImpl
import com.nexustools.genericui.nativeimpl.tabs.TabNativeImpl
import com.nexustools.genericui.nativeimpl.typography.MarkdownViewNativeImpl
import com.nexustools.genericui.nativeimpl.typography.TextNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.it
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

private class W7StubFactory(
    override val backendTarget: BackendTarget = BackendTarget.Curses,
    private val videoImpl: VideoPlayerNativeImpl<*>? = null
) : NativeFactory {
    private fun unsupported(): Nothing = throw UnsupportedOperationException("W7 stub")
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
        if (component is VideoPlayer) videoImpl else null
}

private class W7CallbackVideoNativeImpl : VideoPlayerNativeImpl<Any?> {
    override val nativeWidget: Any? = null
    override val componentClassPrefix: String = "video"
    override var isDisposed: Boolean = false
    override fun dispose() { isDisposed = true }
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

    var readyFlag = false
    var playingFlag = false
    var timeSec = 0.0
    var durSec = 0.0
    var speedVal = 1.0f
    var volVal = 1.0f
    var mutedFlag = false
    var resizeVal = VideoResizeMode.FIT

    var onTimeUpdateCb: ((Double) -> Unit)? = null
    var onDurationChangedCb: ((Double) -> Unit)? = null
    var onEndedCb: (() -> Unit)? = null
    var onBufferingChangedCb: ((Boolean) -> Unit)? = null
    var onBufferingStateChangedCb: ((Boolean) -> Unit)? = null
    var onPlayingStateChangedCb: ((Boolean) -> Unit)? = null
    var onBufferedRangesChangedCb: ((List<Pair<Double, Double>>) -> Unit)? = null
    var onTracksChangedCb: (() -> Unit)? = null
    var onMediaReadyCb: (() -> Unit)? = null
    var onErrorCb: ((String) -> Unit)? = null
    var onBeforeFramePresentCb: ((Long, Double) -> Unit)? = null
    var authoritativeBufferingFlag = false

    override fun setSource(url: String, options: MediaSourceOptions) { authoritativeBufferingFlag = false }
    override fun play() { playingFlag = true }
    override fun pause() { playingFlag = false }
    override fun stop() { playingFlag = false; timeSec = 0.0; authoritativeBufferingFlag = false }
    override fun seekTo(seconds: Double) { timeSec = seconds }
    override fun getCurrentTimeSeconds(): Double = timeSec
    override fun getDurationSeconds(): Double = durSec
    override fun isPlaying(): Boolean = playingFlag
    override fun isBuffering(): Boolean = authoritativeBufferingFlag
    override fun setPlaybackSpeed(speed: Float) { speedVal = speed }
    override fun getPlaybackSpeed(): Float = speedVal
    override fun setVolume(volume: Float) { volVal = volume }
    override fun getVolume(): Float = volVal
    override fun setMuted(muted: Boolean) { mutedFlag = muted }
    override fun isMuted(): Boolean = mutedFlag
    override fun setResizeMode(mode: VideoResizeMode) { resizeVal = mode }
    override fun getResizeMode(): VideoResizeMode = resizeVal
    override fun getAudioTracks(): List<MediaTrackInfo> = emptyList()
    override fun selectAudioTrack(trackId: String): Boolean = true
    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = emptyList()
    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {}
    override fun selectSubtitleTrack(trackId: String?): Boolean = true
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
    override fun isMediaReady(): Boolean = readyFlag
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdateCb = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChangedCb = listener }
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedCb = listener }
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) { onBufferingChangedCb = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorCb = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChangedCb = listener }
    override fun setOnBufferingStateChanged(listener: ((Boolean) -> Unit)?) { onBufferingStateChangedCb = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) { onBufferedRangesChangedCb = listener }
    override fun setOnTracksChanged(listener: (() -> Unit)?) { onTracksChangedCb = listener }
    override fun setOnMediaReady(listener: (() -> Unit)?) { onMediaReadyCb = listener }
    override fun setOnBeforeFramePresent(listener: ((Long, Double) -> Unit)?) { onBeforeFramePresentCb = listener }
}

private class W7MountableVideo(private val f: NativeFactory) : VideoPlayer() {
    override fun resolveActiveFactory(): NativeFactory = f
}

@JestSuite
val wave7MediaCommonSuite: JestSuiteNode = jestSuite("Wave7MediaCommonTest") {

    it("testMediaNotificationPreInitStateSyncAndSessionManagerDefaults", timeoutMs = 10_000L) {
        val prevFactory = GenericUI.activeFactory
        val prevNotifFactory = MediaExtension.mediaNotificationFactory
        MediaExtension.resetProvidersForTest()
        try {
            // Create MediaNotification while no provider is registered, populate state, THEN register & show()
            // so ensureNativeImpl() + syncStateToNative() syncs channel, callbacks, actions, metadata, and playbackState!
            val notif = MediaNotification(
                initialChannelId = "ch-w7",
                initialChannelName = "Wave7",
                initialDescription = "Wave7 channel"
            )
            val action = MediaNotificationAction(
                id = "play_pause",
                title = "Play",
                standardAction = MediaControlAction.PLAY_PAUSE
            )
            notif.setActions(listOf(action))
            notif.updateMetadata(MediaSessionMetadata(title = "Song", artist = "Band", album = "LP"))
            notif.updatePlaybackState(isPlaying = true, isBuffering = true, positionSeconds = 12.0, durationSeconds = 90.0)

            var syncedChannel: String? = null
            var syncedActions = 0
            var syncedMeta = false
            var syncedPlayback = false
            val fakeNotif = object : MediaNotificationNativeImpl {
                override var isDisposed: Boolean = false
                override fun configureChannel(channelId: String, channelName: String, description: String) {
                    syncedChannel = channelId
                }
                override fun updateMetadata(metadata: MediaSessionMetadata, durationSeconds: Double) {
                    syncedMeta = true
                }
                override fun updatePlaybackState(isPlaying: Boolean, isBuffering: Boolean, positionSeconds: Double, durationSeconds: Double) {
                    syncedPlayback = true
                }
                override fun setActions(actions: List<MediaNotificationAction>) {
                    syncedActions = actions.size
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
                override fun show(notificationId: Int) {}
                override fun cancel(notificationId: Int) {}
                override fun dispose() { isDisposed = true }
            }
            val fakeSessionMgr = object : MediaSessionManagerNativeImpl {
                override var isDisposed: Boolean = false
                var cbCount = 0
                override fun updateMetadata(metadata: MediaSessionMetadata) {}
                override fun updatePlaybackState(isPlaying: Boolean, positionSeconds: Double, durationSeconds: Double) {}
                override fun setTransportCallbacks(
                    onPlay: (() -> Unit)?,
                    onPause: (() -> Unit)?,
                    onNext: (() -> Unit)?,
                    onPrevious: (() -> Unit)?,
                    onSeekTo: ((Double) -> Unit)?
                ) { cbCount++ }
                override fun dispose() { isDisposed = true }
            }
            MediaExtension.registerProviders(
                mediaNotification = { fakeNotif },
                mediaSessionManager = { fakeSessionMgr }
            )
            notif.show(77)
            expect(syncedChannel).toEqual("ch-w7")
            expect(syncedActions).toEqual(1)
            expect(syncedMeta).toBe(true)
            expect(syncedPlayback).toBe(true)
            notif.cancel(77)
            notif.dispose()

            // MediaSessionManager default-arg setTransportCallbacks
            val sessionMgr = MediaSessionManager()
            sessionMgr.setTransportCallbacks()
            expect(fakeSessionMgr.cbCount).toEqual(1)
            sessionMgr.dispose()
        } finally {
            MediaExtension.mediaNotificationFactory = prevNotifFactory
            MediaExtension.resetProvidersForTest()
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("testVideoPlayerAndAudioPlayerCallbacksAndAwaitMediaReady", timeoutMs = 10_000L) {
        val prevFactory = GenericUI.activeFactory
        MediaExtension.resetProvidersForTest()
        try {
            val nativeVideo = W7CallbackVideoNativeImpl()
            val factory = W7StubFactory(BackendTarget.Curses, nativeVideo)
            GenericUI.initialize(factory)

            val vp = W7MountableVideo(factory)
            vp.attachSubtitleCues(listOf(SubtitleCue("c1", 0.0, 5.0, "Hello")))
            expect(vp.subtitleCues.size).toEqual(1)

            vp.ensureNativeImpl()
            var readyCount = 0
            var timeVal = -1.0
            var durVal = -1.0
            var endedCount = 0
            var bufVal: Boolean? = null
            var bufStateVal: Boolean? = null
            var playStateVal: Boolean? = null
            var rangesVal: List<Pair<Double, Double>>? = null
            var tracksCount = 0
            var beforeFrame: Pair<Long, Double>? = null

            vp.onMediaReady = { readyCount++ }
            vp.onTimeUpdate = { timeVal = it }
            vp.onDurationChanged = { durVal = it }
            vp.onEnded = { endedCount++ }
            vp.onBufferingChanged = { bufVal = it }
            vp.onBufferingStateChanged = { bufStateVal = it }
            vp.onPlayingStateChanged = { playStateVal = it }
            vp.onBufferedRangesChanged = { rangesVal = it }
            vp.onTracksChanged = { tracksCount++ }
            vp.addBeforeFramePresentListener { f, ts -> beforeFrame = f to ts }

            coroutineScope {
                val awaitJob = async { vp.awaitMediaReady(timeoutMs = 2_000L) }
                delay(20L)
                nativeVideo.onDurationChangedCb?.invoke(45.0)
                expect(awaitJob.await()).toBe(true)
            }
            expect(readyCount).toEqual(1)
            expect(durVal).toEqual(45.0)

            nativeVideo.onTimeUpdateCb?.invoke(3.5)
            nativeVideo.onBufferingChangedCb?.invoke(true)
            nativeVideo.onBufferingStateChangedCb?.invoke(false)
            nativeVideo.onPlayingStateChangedCb?.invoke(true)
            nativeVideo.onBufferedRangesChangedCb?.invoke(listOf(0.0 to 10.0))
            nativeVideo.onTracksChangedCb?.invoke()
            nativeVideo.onBeforeFramePresentCb?.invoke(5L, 83.3)
            nativeVideo.onEndedCb?.invoke()

            expect(timeVal).toEqual(3.5)
            expect(bufVal).toEqual(false)
            expect(bufStateVal).toEqual(false)
            expect(playStateVal).toEqual(false)
            expect(rangesVal).toEqual(listOf(0.0 to 10.0))
            expect(tracksCount).toEqual(1)
            expect(beforeFrame).toEqual(5L to 83.3)
            expect(endedCount).toEqual(1)
            vp.dispose()

            // AudioPlayer native callbacks & pre-mount source sync
            val nativeAudio = object : AudioPlayerNativeImpl {
                override var isDisposed: Boolean = false
                var readyFlag = false
                var playingFlag = false
                var timeSec = 0.0
                var volVal = 1.0f
                var onTimeUpdateCb: ((Double) -> Unit)? = null
                var onDurationChangedCb: ((Double) -> Unit)? = null
                var onBufferedRangesChangedCb: ((List<Pair<Double, Double>>) -> Unit)? = null
                var onEndedCb: (() -> Unit)? = null
                var onErrorCb: ((String) -> Unit)? = null
                var onPlayingStateChangedCb: ((Boolean) -> Unit)? = null
                var onMediaReadyCb: (() -> Unit)? = null
                override fun setSource(url: String, options: MediaSourceOptions) { readyFlag = true }
                override fun play() { playingFlag = true }
                override fun pause() { playingFlag = false }
                override fun stop() { playingFlag = false; timeSec = 0.0 }
                override fun seekTo(seconds: Double) { timeSec = seconds }
                override fun getCurrentTimeSeconds(): Double = timeSec
                override fun getDurationSeconds(): Double = 10.0
                override fun isPlaying(): Boolean = playingFlag
                override fun setVolume(volume: Float) { volVal = volume }
                override fun getVolume(): Float = volVal
                override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) {}
                override fun isMediaReady(): Boolean = readyFlag
                override fun getBufferedRanges(): List<Pair<Double, Double>> = listOf(0.0 to 5.0)
                override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdateCb = listener }
                override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChangedCb = listener }
                override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) { onBufferedRangesChangedCb = listener }
                override fun setOnEnded(listener: (() -> Unit)?) { onEndedCb = listener }
                override fun setOnError(listener: ((String) -> Unit)?) { onErrorCb = listener }
                override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChangedCb = listener }
                override fun setOnMediaReady(listener: (() -> Unit)?) { onMediaReadyCb = listener }
                override fun dispose() { isDisposed = true }
            }
            val ap = AudioPlayer()
            ap.setSource("https://example.com/pre.mp3")
            MediaExtension.registerProviders(audioPlayer = { nativeAudio })
            expect(ap.bufferedRanges).toEqual(listOf(0.0 to 5.0))
            expect(ap.bufferedEndSeconds).toEqual(5.0)
            expect(ap.estimatedNetworkSpeedRatio).toEqual(1.0)
            expect(ap.getRequiredSafeBufferSeconds()).toEqual(0.0)

            ap.setSource("https://example.com/live.mp3", MediaSourceOptions(durationOverrideSeconds = 20.0))
            ap.play()
            ap.pause()
            ap.seekTo(4.0)
            nativeAudio.onDurationChangedCb?.invoke(25.0)
            nativeAudio.onTimeUpdateCb?.invoke(6.0)
            nativeAudio.onBufferedRangesChangedCb?.invoke(listOf(0.0 to 12.0))
            nativeAudio.onPlayingStateChangedCb?.invoke(true)
            nativeAudio.onErrorCb?.invoke("audio err")
            nativeAudio.onEndedCb?.invoke()
            ap.dispose()

            // AudioPlayer.awaitMediaReady suspension + wakeup
            val nativeAudio2 = object : AudioPlayerNativeImpl by nativeAudio {
                var ready2 = false
                var dur2Cb: ((Double) -> Unit)? = null
                override fun isMediaReady(): Boolean = ready2
                override fun setSource(url: String, options: MediaSourceOptions) {}
                override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { dur2Cb = listener }
            }
            MediaExtension.registerProviders(audioPlayer = { nativeAudio2 })
            val ap2 = AudioPlayer()
            ap2.setSource("https://example.com/wait.mp3")
            coroutineScope {
                val apAwait = async { ap2.awaitMediaReady(timeoutMs = 2_000L) }
                delay(20L)
                nativeAudio2.ready2 = true
                nativeAudio2.dur2Cb?.invoke(15.0)
                expect(apAwait.await()).toBe(true)
            }
            ap2.dispose()
        } finally {
            MediaExtension.resetProvidersForTest()
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("testMediaExtensionFallbackInstallHooksCapabilitiesAndAnalyzer", timeoutMs = 10_000L) {
        val prevFactory = GenericUI.activeFactory
        MediaExtension.resetProvidersForTest()
        try {
            // HeadlessDspAudioAnalyzerNativeImpl & AudioAnalyzer setters/default args
            val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))
            analyzer.fftSize = 512
            expect(analyzer.fftSize).toEqual(512)
            expect(analyzer.frequencyBinCount).toEqual(256)
            analyzer.pushPcmSamples(FloatArray(128))
            analyzer.pushPcmS16Le(ByteArray(128))
            analyzer.dispose()

            // MediaCapabilitiesReport 10-bit & container checks
            val report = MediaCapabilitiesReport(
                videoCodecs = mapOf(
                    VideoCodec.H264 to CodecSupportLevel.HARDWARE_ACCELERATED,
                    VideoCodec.HEVC to CodecSupportLevel.SOFTWARE_ONLY
                ),
                audioCodecs = mapOf(AudioCodec.AAC to CodecSupportLevel.SOFTWARE_ONLY),
                containers = setOf(MediaContainer.MP4)
            )
            expect(report.supportsVideo10Bit(VideoCodec.H264)).toBe(false)
            expect(report.supportsVideo10Bit(VideoCodec.HEVC)).toBe(true)
            expect(report.supportsVideo10Bit(VideoCodec.AV1)).toBe(false)
            expect(report.supportsContainer(MediaContainer.MP4)).toBe(true)

            val explicitReport = report.copy(highBitDepthVideoCodecs = setOf(VideoCodec.H264))
            expect(explicitReport.supportsVideo10Bit(VideoCodec.H264)).toBe(true)

            // LibVlcCodecSupportProvider catch fallbacks
            val throwingProbeProvider = LibVlcCodecSupportProvider(
                runtimeAvailabilityProbe = { throw IllegalStateException("probe err") }
            )
            expect(throwingProbeProvider.isRuntimeAvailable()).toBe(false)

            val throwingHwProvider = LibVlcCodecSupportProvider(
                runtimeAvailabilityProbe = { true },
                hardwareDecodeModeProbe = { throw IllegalStateException("hw mode err") },
                supportedHardwareModesProbe = { throw IllegalStateException("modes err") },
                videoRendererProbe = { throw IllegalStateException("renderer err") }
            )
            expect(throwingHwProvider.isHardwareDecodeActive()).toBe(false)

            val throwingModesOnly = LibVlcCodecSupportProvider(
                runtimeAvailabilityProbe = { true },
                hardwareDecodeModeProbe = { VlcHardwareDecodeMode.ANY },
                supportedHardwareModesProbe = { throw IllegalStateException("modes err") },
                videoRendererProbe = { throw IllegalStateException("renderer err") }
            )
            expect(throwingModesOnly.isHardwareDecodeActive()).toBe(true)
            expect(throwingModesOnly.queryMediaCapabilities().supportsHdr10).toBe(true)

            // MediaExtension installStyleSheetHook lifecycle invocation & settings values
            MediaExtension.installStyleSheetHook()
            val stubFactory = W7StubFactory(BackendTarget.Curses)
            GenericUI.initialize(stubFactory)
            val app = Application()
            for (hook in GenericUiExtensionRegistry.registeredLifecycleHooks()) {
                hook.onAppPrepared(app, GenericUiAppDescriptor("Wave7App"))
            }
            expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == MediaExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)

            expect(MediaExtension.getPlayerSettingsValues()).toEqual(emptyMap<String, Any?>())
            MediaExtension.applyPlayerSettingsValues(emptyMap())

            var missingVideoThrew = false
            try {
                MediaExtension.createVideoPlayerNativeOrFallback()
            } catch (_: com.nexustools.genericui.exception.UnsupportedBackendCapabilityException) {
                missingVideoThrew = true
            }
            expect(missingVideoThrew).toBe(true)
            val fallbackAnalyzer = MediaExtension.createAudioAnalyzerNative()
            fallbackAnalyzer.dispose()
        } finally {
            MediaExtension.resetProvidersForTest()
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("testVideoPlayerAuthoritativeIsBufferingAndZeroDriftAcrossSetSourceStopDispose", timeoutMs = 10_000L) {
        val prevFactory = GenericUI.activeFactory
        MediaExtension.resetProvidersForTest()
        try {
            val nativeVideo = W7CallbackVideoNativeImpl()
            val factory = W7StubFactory(BackendTarget.Curses, nativeVideo)
            GenericUI.initialize(factory)

            val vp = W7MountableVideo(factory)
            vp.ensureNativeImpl()

            val bufEvents = mutableListOf<Boolean>()
            val bufStateEvents = mutableListOf<Boolean>()
            vp.onBufferingChanged = { bufEvents.add(it) }
            vp.onBufferingStateChanged = { bufStateEvents.add(it) }

            // Native isBuffering() is authoritative with zero drift
            nativeVideo.authoritativeBufferingFlag = true
            expect(vp.isBuffering).toBe(true)
            nativeVideo.authoritativeBufferingFlag = false
            expect(vp.isBuffering).toBe(false)

            // stop() resets lastNativeBufferingState and notifies false if buffering was active
            nativeVideo.authoritativeBufferingFlag = true
            nativeVideo.onBufferingChangedCb?.invoke(true)
            expect(bufEvents).toEqual(listOf(true))
            expect(bufStateEvents).toEqual(listOf(true))
            vp.stop()
            expect(bufEvents).toEqual(listOf(true, false))
            expect(bufStateEvents).toEqual(listOf(true, false))

            // New buffering=true after stop() is NOT suppressed by stale lastNativeBufferingState
            nativeVideo.authoritativeBufferingFlag = true
            nativeVideo.onBufferingChangedCb?.invoke(true)
            expect(bufEvents).toEqual(listOf(true, false, true))

            // setSource(url) resets buffering and emits false when transitioning sources
            vp.setSource("https://example.com/a.mp4")
            expect(bufEvents).toEqual(listOf(true, false, true, false))
            nativeVideo.authoritativeBufferingFlag = true
            nativeVideo.onBufferingChangedCb?.invoke(true)
            expect(bufEvents.last()).toBe(true)

            // setSource(ResourceID) resets buffering and emits false
            vp.setSource(
                ResourceID(
                    id = 0x7F070199,
                    type = ResourceType.RAW,
                    name = "sample_w7",
                    relativePath = "app/raw/sample_w7.mp4"
                )
            )
            expect(bufEvents.last()).toBe(false)
            nativeVideo.authoritativeBufferingFlag = true
            nativeVideo.onBufferingChangedCb?.invoke(true)
            expect(bufEvents.last()).toBe(true)

            // setSource(KNodeReadable) resets buffering and emits false
            val stream = KNodeStream.readableFromBytes(byteArrayOf(1, 2, 3, 4))
            vp.setSource(stream, mimeType = "video/mp4", contentLength = 4L)
            expect(bufEvents.last()).toBe(false)

            // dispose() resets cleanly without firing callbacks after disposal
            nativeVideo.authoritativeBufferingFlag = true
            nativeVideo.onBufferingChangedCb?.invoke(true)
            val countBeforeDispose = bufEvents.size
            vp.dispose()
            expect(vp.isDisposed).toBe(true)
            expect(bufEvents.size).toEqual(countBeforeDispose)
        } finally {
            MediaExtension.resetProvidersForTest()
            if (prevFactory != null) GenericUI.initialize(prevFactory) else GenericUI.resetForTests()
        }
    }

    it("testMediaExtensionNetworkConnectivityListenerLifecycle", timeoutMs = 10_000L) {
        val receivedA = mutableListOf<Boolean>()
        val receivedB = mutableListOf<Boolean>()
        val subA = MediaExtension.addNetworkConnectivityListener { receivedA.add(it) }
        val subB = MediaExtension.addNetworkConnectivityListener { receivedB.add(it) }
        try {
            MediaExtension.notifyNetworkConnectivityChanged(false)
            MediaExtension.notifyNetworkConnectivityChanged(true)
            expect(receivedA).toEqual(listOf(false, true))
            expect(receivedB).toEqual(listOf(false, true))

            subA.dispose()
            expect(subA.isDisposed).toBe(true)
            MediaExtension.notifyNetworkConnectivityChanged(false)
            expect(receivedA).toEqual(listOf(false, true))
            expect(receivedB).toEqual(listOf(false, true, false))
        } finally {
            subA.dispose()
            subB.dispose()
        }
    }
}

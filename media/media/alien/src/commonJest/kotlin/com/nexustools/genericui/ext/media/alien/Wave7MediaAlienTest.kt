package com.nexustools.genericui.ext.media.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.MediaTrackInfo
import com.nexustools.genericui.component.media.SubtitleTrackInfo
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienFactory
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.impl.AlienImpl
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.MediaHeadlessBufferPlayer
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.media.VideoPlayerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave7AlienHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Web
    override val backendName: String = "wave7-alien-media-host"

    private val delegate = AlienFactory(this)

    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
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
    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> =
        ContainerAlienImpl(componentClassPrefix = classPrefix, tagName = "div")
    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> =
        ContainerAlienImpl(componentClassPrefix = classPrefix, tagName = tagName)
    override fun createStyledContainer(classPrefix: String, tagName: String): StyledContainerNativeImpl<*> =
        delegate.createStyledContainer(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String): StyledComponentNativeImpl<*> =
        delegate.createStyledComponent(classPrefix, tagName)
    override fun createBookContainer() = delegate.createBookContainer()
    override fun createScrollView() = delegate.createScrollView()
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createButton(classPrefix: String): ButtonNativeImpl<*> =
        object : ButtonNativeImpl<Any?>, AlienImpl(classPrefix) {
            private var txt = ""
            private var icn: String? = null
            override fun setText(text: String) { txt = text }
            override fun getText(): String = txt
            override fun setIcon(icon: String?) { icn = icon }
            override fun getIcon(): String? = icn
        }
    override fun createStyledButton(classPrefix: String): StyledButtonNativeImpl<*> =
        delegate.createStyledButton(classPrefix)
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) =
        delegate.createStyledTextInput(multiline, classPrefix)
    override fun createSelect() = delegate.createSelect()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) =
        delegate.createCheckbox(switchStyle, radioStyle)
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

private class FakeVideoDelegate : VideoPlayerNativeImpl<Any?> {
    override val nativeWidget: Any? = null
    override val componentClassPrefix: String = "video"
    private var disposed = false
    override val isDisposed: Boolean get() = disposed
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

    var playingState = false
    var currentTimeState = 0.0
    var durationState = 12.0
    var speedState = 1.0f
    var volumeState = 0.8f
    var mutedState = false
    var resizeModeState = VideoResizeMode.FIT
    var loopState = false
    var preloadState = MediaPreloadMode.AUTO
    var adaptiveState = true
    var antialiasingState = true
    var mediaReadyState = false
    var internalSubtitlesState = true
    var keepScreenOnState = true
    var offscreenCaptureState = false
    var naturalWidthState = 0
    var naturalHeightState = 0
    var frameVerState = 0L
    var presentedFrameCountState = 0L
    var frameBufferState: ImageBuffer? = null
    var lastSteppedDelta = 0.0
    var lastDurationOverride = 0.0
    var attachedAnalyzer: AudioAnalyzer? = null
    var selectedAudioId: String? = "a1"
    var selectedSubtitleId: String? = null

    val audioTracksList = mutableListOf(MediaTrackInfo("a1", "English", "en", isSelected = true))
    val subtitleTracksList = mutableListOf(SubtitleTrackInfo("s1", "English", "en", isSelected = false))
    var bufferedRangesList: List<Pair<Double, Double>> = listOf(0.0 to 4.0)

    var onTimeUpdateCb: ((Double) -> Unit)? = null
    var onDurationChangedCb: ((Double) -> Unit)? = null
    var onEndedCb: (() -> Unit)? = null
    var onBufferingChangedCb: ((Boolean) -> Unit)? = null
    var onErrorCb: ((String) -> Unit)? = null
    var onPlayingStateChangedCb: ((Boolean) -> Unit)? = null
    var onBufferingStateChangedCb: ((Boolean) -> Unit)? = null
    var onBufferedRangesChangedCb: ((List<Pair<Double, Double>>) -> Unit)? = null
    var onTracksChangedCb: (() -> Unit)? = null
    var onMediaReadyCb: (() -> Unit)? = null
    var onBeforeFramePresentCb: ((Long, Double) -> Unit)? = null

    override fun setSource(url: String, options: MediaSourceOptions) {}
    override fun updateDurationOverride(durationSeconds: Double) {
        lastDurationOverride = durationSeconds
        durationState = durationSeconds
    }
    override fun play() { playingState = true }
    override fun pause() { playingState = false }
    override fun stop() { playingState = false; currentTimeState = 0.0 }
    override fun seekTo(seconds: Double) { currentTimeState = seconds }
    override fun getCurrentTimeSeconds(): Double = currentTimeState
    override fun getDurationSeconds(): Double = durationState
    override fun isPlaying(): Boolean = playingState
    override fun setPlaybackSpeed(speed: Float) { speedState = speed }
    override fun getPlaybackSpeed(): Float = speedState
    override fun setVolume(volume: Float) { volumeState = volume }
    override fun getVolume(): Float = volumeState
    override fun setMuted(muted: Boolean) { mutedState = muted }
    override fun isMuted(): Boolean = mutedState
    override fun setResizeMode(mode: VideoResizeMode) { resizeModeState = mode }
    override fun getResizeMode(): VideoResizeMode = resizeModeState
    override fun setLoop(loop: Boolean) { loopState = loop }
    override fun isLoop(): Boolean = loopState
    override fun getAudioTracks(): List<MediaTrackInfo> = audioTracksList
    override fun getSelectedAudioTrackId(): String? = selectedAudioId
    override fun selectAudioTrack(trackId: String): Boolean {
        selectedAudioId = trackId
        return true
    }
    override fun getSubtitleTracks(): List<SubtitleTrackInfo> = subtitleTracksList
    override fun getSelectedSubtitleTrackId(): String? = selectedSubtitleId
    override fun addExternalSubtitleTrack(label: String, language: String, vttOrSrtUrl: String) {
        subtitleTracksList.add(SubtitleTrackInfo("ext-${subtitleTracksList.size}", label, language, isSelected = false))
    }
    override fun selectSubtitleTrack(trackId: String?): Boolean {
        selectedSubtitleId = trackId
        return true
    }
    override fun attachAudioAnalyzer(analyzer: AudioAnalyzer?) { attachedAnalyzer = analyzer }
    override fun setOnTimeUpdate(listener: ((Double) -> Unit)?) { onTimeUpdateCb = listener }
    override fun setOnDurationChanged(listener: ((Double) -> Unit)?) { onDurationChangedCb = listener }
    override fun setOnEnded(listener: (() -> Unit)?) { onEndedCb = listener }
    override fun setOnBufferingChanged(listener: ((Boolean) -> Unit)?) { onBufferingChangedCb = listener }
    override fun setOnError(listener: ((String) -> Unit)?) { onErrorCb = listener }
    override fun setOnPlayingStateChanged(listener: ((Boolean) -> Unit)?) { onPlayingStateChangedCb = listener }
    override fun setOnBufferingStateChanged(listener: ((Boolean) -> Unit)?) { onBufferingStateChangedCb = listener }
    override fun setOnBufferedRangesChanged(listener: ((List<Pair<Double, Double>>) -> Unit)?) { onBufferedRangesChangedCb = listener }
    override fun setOnTracksChanged(listener: (() -> Unit)?) { onTracksChangedCb = listener }
    override fun setPreloadMode(mode: MediaPreloadMode) { preloadState = mode }
    override fun getPreloadMode(): MediaPreloadMode = preloadState
    override fun setAdaptivePreloadBufferingEnabled(enabled: Boolean) { adaptiveState = enabled }
    override fun isAdaptivePreloadBufferingEnabled(): Boolean = adaptiveState
    override fun getBufferedRanges(): List<Pair<Double, Double>> = bufferedRangesList
    override fun getEstimatedNetworkSpeedRatio(): Double = 2.5
    override fun getRequiredSafeBufferSeconds(): Double = 1.5
    override fun setAntialiasing(antialiasing: Boolean) { antialiasingState = antialiasing }
    override fun isAntialiasing(): Boolean = antialiasingState
    override fun setOnMediaReady(listener: (() -> Unit)?) { onMediaReadyCb = listener }
    override fun isMediaReady(): Boolean = mediaReadyState
    override fun getPresentedFrameCount(): Long = presentedFrameCountState
    override fun setOnBeforeFramePresent(listener: ((frameIndex: Long, timestampMs: Double) -> Unit)?) {
        onBeforeFramePresentCb = listener
    }
    override fun setInternalSubtitlesEnabled(enabled: Boolean) { internalSubtitlesState = enabled }
    override fun isInternalSubtitlesEnabled(): Boolean = internalSubtitlesState
    override fun setKeepScreenOn(keepScreenOn: Boolean) { keepScreenOnState = keepScreenOn }
    override fun isKeepScreenOn(): Boolean = keepScreenOnState
    override fun enableOffscreenFrameCapture(enabled: Boolean) { offscreenCaptureState = enabled }
    override fun copyLatestVideoFrame(): ImageBuffer? = frameBufferState
    override val videoFrameVersion: Long get() = frameVerState
    override fun getNaturalVideoWidth(): Int = naturalWidthState
    override fun getNaturalVideoHeight(): Int = naturalHeightState
    override fun stepHeadlessPlaybackIfNeeded(deltaSeconds: Double) { lastSteppedDelta = deltaSeconds }
    override fun dispose() { disposed = true }
}

@JestSuite
val wave7MediaAlienSuite: JestSuiteNode = jestSuite("Wave7MediaAlienTest") {

    it("testMediaAlienExtensionRegistrationIdempotencyAndNonVideoFallback", timeoutMs = 10_000L) {
        val prevFactory = GenericUI.activeFactory
        val hostFactory = Wave7AlienHostFactory()
        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 100,
            initialHeight = 100,
            offscreenOnly = true
        )
        GenericUI.initialize(session.alienFactory, "Wave7MediaAlienRegTest")

        MediaExtension.clearProviders()
        MediaExtension.registerProviders(videoPlayer = { MediaHeadlessBufferPlayer() })
        try {
            MediaAlienExtension.unregister()
            MediaAlienExtension.unregister() // idempotent when already unregistered
            expect(MediaAlienExtension.isRegistered).toBe(false)

            MediaAlienExtension.register()
            MediaAlienExtension.register() // idempotent when already registered
            expect(MediaAlienExtension.isRegistered).toBe(true)

            // Provider returns null for non-VideoPlayer components (hits else -> null branch) and VideoPlayerAlienImpl for VideoPlayer
            expect(session.alienFactory.createExtensionNativeImpl(Container())).toBeNull()
            val createdVideoImpl = session.alienFactory.createExtensionNativeImpl(VideoPlayer())
            try {
                expect(createdVideoImpl is VideoPlayerAlienImpl).toBe(true)
            } finally {
                createdVideoImpl?.dispose()
            }

            // Default constructor path on VideoPlayerAlienImpl
            val defaultImpl = VideoPlayerAlienImpl()
            try {
                expect(defaultImpl.videoPlayerComponent).toBeNull()
                expect(defaultImpl.isDisposed).toBe(false)
            } finally {
                defaultImpl.dispose()
            }

            // Pre-disposed delegate skip path
            val preDisposed = FakeVideoDelegate().apply { dispose() }
            val implWithDisposedDelegate = VideoPlayerAlienImpl(delegateOverride = preDisposed)
            implWithDisposedDelegate.dispose()
            expect(implWithDisposedDelegate.isDisposed).toBe(true)
        } finally {
            MediaAlienExtension.unregister()
            MediaExtension.clearProviders()
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.activeFactory = null
            }
        }
    }

    it("testVideoPlayerAlienImplAllDelegateCallbacksAndMethods", timeoutMs = 10_000L) {
        val fake = FakeVideoDelegate()
        val impl = VideoPlayerAlienImpl(delegateOverride = fake)
        try {
            var timeUpdateVal = -1.0
            var durationVal = -1.0
            var endedCount = 0
            var bufferingVal: Boolean? = null
            var errorVal: String? = null
            var playingVal: Boolean? = null
            var bufferingStateVal: Boolean? = null
            var bufferedRangesVal: List<Pair<Double, Double>>? = null
            var tracksCount = 0
            var readyCount = 0
            var beforePresentVal: Pair<Long, Double>? = null

            impl.setOnTimeUpdate { timeUpdateVal = it }
            impl.setOnDurationChanged { durationVal = it }
            impl.setOnEnded { endedCount++ }
            impl.setOnBufferingChanged { bufferingVal = it }
            impl.setOnError { errorVal = it }
            impl.setOnPlayingStateChanged { playingVal = it }
            impl.setOnBufferingStateChanged { bufferingStateVal = it }
            impl.setOnBufferedRangesChanged { bufferedRangesVal = it }
            impl.setOnTracksChanged { tracksCount++ }
            impl.setOnMediaReady { readyCount++ }
            impl.setOnBeforeFramePresent { idx, ts -> beforePresentVal = idx to ts }

            fake.naturalWidthState = 640
            fake.naturalHeightState = 360
            fake.onTimeUpdateCb?.invoke(3.5)
            fake.onDurationChangedCb?.invoke(15.0)
            fake.onBufferingChangedCb?.invoke(true)
            fake.onBufferingStateChangedCb?.invoke(false)
            fake.onBufferedRangesChangedCb?.invoke(listOf(0.0 to 5.0))
            fake.onTracksChangedCb?.invoke()
            fake.onPlayingStateChangedCb?.invoke(true)
            fake.onBeforeFramePresentCb?.invoke(7L, 116.5)
            fake.onMediaReadyCb?.invoke()
            fake.onErrorCb?.invoke("decode-warn")
            fake.onEndedCb?.invoke()

            expect(timeUpdateVal).toEqual(3.5)
            expect(durationVal).toEqual(15.0)
            expect(bufferingVal).toEqual(true)
            expect(bufferingStateVal).toEqual(false)
            expect(bufferedRangesVal).toEqual(listOf(0.0 to 5.0))
            expect(tracksCount).toEqual(1)
            expect(playingVal).toEqual(true)
            expect(beforePresentVal).toEqual(7L to 116.5)
            expect(readyCount).toEqual(1)
            expect(errorVal).toEqual("decode-warn")
            expect(endedCount).toEqual(1)
            expect(impl.node.intrinsicWidth).toEqual(640f)
            expect(impl.node.intrinsicHeight).toEqual(360f)

            // Immediate callback invocation when delegate is already ready
            fake.mediaReadyState = true
            var immediateReady = 0
            impl.setOnMediaReady { immediateReady++ }
            expect(immediateReady).toEqual(1)
            impl.setOnMediaReady(null)

            // Exercise all delegated properties and controls
            impl.updateDurationOverride(22.5)
            expect(fake.lastDurationOverride).toEqual(22.5)
            expect(impl.getDurationSeconds()).toEqual(22.5)

            impl.play()
            expect(impl.isPlaying()).toBe(true)
            expect(impl.node.hasContinuousAnimation).toBe(true)
            impl.seekTo(4.25)
            expect(impl.getCurrentTimeSeconds()).toEqual(4.25)
            impl.pause()
            expect(impl.isPlaying()).toBe(false)

            impl.setPlaybackSpeed(1.5f)
            expect(impl.getPlaybackSpeed()).toEqual(1.5f)
            impl.setVolume(0.4f)
            expect(impl.getVolume()).toEqual(0.4f)
            impl.setMuted(true)
            expect(impl.isMuted()).toBe(true)
            impl.setLoop(true)
            expect(impl.isLoop()).toBe(true)

            expect(impl.getAudioTracks().size).toEqual(1)
            expect(impl.getSelectedAudioTrackId()).toEqual("a1")
            expect(impl.selectAudioTrack("a1")).toBe(true)

            expect(impl.getSubtitleTracks().size).toEqual(1)
            impl.addExternalSubtitleTrack("French", "fr", "https://example.com/fr.vtt")
            expect(impl.getSubtitleTracks().size).toEqual(2)
            expect(impl.selectSubtitleTrack("s1")).toBe(true)
            expect(impl.getSelectedSubtitleTrackId()).toEqual("s1")

            val analyzer = AudioAnalyzer(AudioAnalyzerConfig())
            impl.attachAudioAnalyzer(analyzer)
            expect(fake.attachedAnalyzer === analyzer).toBe(true)

            expect(impl.getBufferedRanges()).toEqual(listOf(0.0 to 4.0))
            expect(impl.getEstimatedNetworkSpeedRatio()).toEqual(2.5)
            expect(impl.getRequiredSafeBufferSeconds()).toEqual(1.5)
            expect(impl.isMediaReady()).toBe(true)
            fake.presentedFrameCountState = 42L
            expect(impl.getPresentedFrameCount()).toEqual(42L)
            impl.stepHeadlessPlaybackIfNeeded(0.016)
            expect(fake.lastSteppedDelta).toEqual(0.016)

            fake.frameVerState = 99L
            expect(impl.copyLatestVideoFrame()).toBeNull()
        } finally {
            impl.dispose()
        }
    }

    it("testVideoPlayerAlienImplMeasureAndPaintCornerCases", timeoutMs = 10_000L) {
        val fake = FakeVideoDelegate().apply {
            naturalWidthState = 200
            naturalHeightState = 100
        }
        val impl = VideoPlayerAlienImpl(delegateOverride = fake)
        try {
            val baseStyle = impl.node.resolveVisualStyle()

            // auto / none strings and preferredSize fallback
            impl.node.preferredSize = Size(120, 60)
            expect(
                impl.node.customMeasure!!.invoke(
                    800,
                    600,
                    baseStyle.copy(widthCss = "auto", heightCss = "auto", maxWidthCss = "none", maxHeightCss = "none")
                )
            ).toEqual(Size(120, 60))

            // Both cssW & cssH set + maxW/maxH clamping without recomputing clamped dimension when paired CSS is set
            impl.node.preferredSize = null
            expect(
                impl.node.customMeasure!!.invoke(
                    800,
                    600,
                    baseStyle.copy(
                        widthCss = "300px",
                        heightCss = "200px",
                        maxWidthCss = "150px",
                        maxHeightCss = "100px",
                        padding = EdgeInsets.all(5)
                    )
                )
            ).toEqual(Size(160, 110))

            // maxHeight clamping when widthCss is null and aspectRatio is set
            expect(
                impl.node.customMeasure!!.invoke(
                    800,
                    600,
                    baseStyle.copy(heightCss = "300px", maxHeightCss = "100px", aspectRatio = 1.5f)
                )
            ).toEqual(Size(150, 100))

            // Paint with zero/negative content area returns early
            val canvas = DefaultCpuImageBuffer(100, 100)
            val ctx = DefaultCpuContext2DBackend(canvas)
            impl.node.customPaint!!.invoke(ctx, Rect(0, 0, 0, 100), baseStyle)

            // Paint while playing with non-uniform corner radii and tall poster for FILL vertical crop branch
            fake.playingState = true
            val tallPoster = ImageBuffer(20, 80, PixelFormat.RGBA_8888).apply {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        setPixel(x, y, RgbaColor(240, 40, 20, 255))
                    }
                }
            }
            impl.posterImage = tallPoster
            impl.posterImage = tallPoster // same reference no-op setter
            impl.setResizeMode(VideoResizeMode.FILL)
            val asymStyle = baseStyle.copy(
                cornerRadii = CssCornerRadii.px(12f, 0f, 0f, 0f)
            )
            impl.node.customPaint!!.invoke(ctx, Rect(0, 0, 100, 100), asymStyle)
            expect(fake.lastSteppedDelta > 0.0).toBe(true)
            expect(canvas.getPixel(50, 50).r > 200).toBe(true)
        } finally {
            impl.dispose()
        }
    }
}

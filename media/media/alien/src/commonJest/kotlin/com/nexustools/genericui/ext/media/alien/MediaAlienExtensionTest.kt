package com.nexustools.genericui.ext.media.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.media.AudioAnalyzer
import com.nexustools.genericui.component.media.AudioAnalyzerConfig
import com.nexustools.genericui.component.media.AudioFftSize
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.media.MediaPreloadMode
import com.nexustools.genericui.enums.media.VideoResizeMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienFactory
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.impl.AlienImpl
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.nativeimpl.action.ButtonNativeImpl
import com.nexustools.genericui.nativeimpl.action.StyledButtonNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.layout.StyledContainerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.surface.StyledComponentNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.res.DataUrlCodec
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class TestHostNativeFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Web
    override val backendName: String = "test-alien-media-host"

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
private fun hasNonZeroOpaquePixels(buffer: com.nexustools.genericui.image.ImageBuffer, scanW: Int, scanH: Int): Boolean {
    val maxX = minOf(scanW, buffer.width)
    val maxY = minOf(scanH, buffer.height)
    for (y in 4 until maxY step 8) {
        for (x in 4 until maxX step 8) {
            val px = buffer.getPixel(x, y)
            if (px.a == 255 && (px.r > 15 || px.g > 15 || px.b > 15)) {
                return true
            }
        }
    }
    return false
}
private fun buildSineWavPcm16(sampleRate: Int, durationSeconds: Double, freqHz: Double): ByteArray {
    val sampleCount = (sampleRate * durationSeconds).roundToInt().coerceAtLeast(1)
    val dataBytes = sampleCount * 2
    val totalSize = 44 + dataBytes
    val out = ByteArray(totalSize)
    writeAscii(out, 0, "RIFF")
    writeInt32Le(out, 4, totalSize - 8)
    writeAscii(out, 8, "WAVE")
    writeAscii(out, 12, "fmt ")
    writeInt32Le(out, 16, 16)
    writeInt16Le(out, 20, 1) // PCM
    writeInt16Le(out, 22, 1) // mono
    writeInt32Le(out, 24, sampleRate)
    writeInt32Le(out, 28, sampleRate * 2)
    writeInt16Le(out, 32, 2)
    writeInt16Le(out, 34, 16)
    writeAscii(out, 36, "data")
    writeInt32Le(out, 40, dataBytes)
    for (i in 0 until sampleCount) {
        val angle = 2.0 * PI * freqHz * (i.toDouble() / sampleRate.toDouble())
        val sample = (sin(angle) * 24000.0).roundToInt().coerceIn(-32767, 32767)
        writeInt16Le(out, 44 + i * 2, sample)
    }
    return out
}
private fun buildSyntheticIsoBmffMp4(width: Int, height: Int, durationMs: Int): ByteArray {
    val ftyp = box("ftyp", ByteArray(16).apply {
        writeAscii(this, 0, "isom")
        writeInt32Be(this, 4, 512)
        writeAscii(this, 8, "isom")
        writeAscii(this, 12, "avc1")
    })
    val mvhd = box("mvhd", ByteArray(100).apply {
        writeInt32Be(this, 12, 1000) // timescale
        writeInt32Be(this, 16, durationMs)
        writeInt32Be(this, 20, 0x00010000) // rate 1.0
        writeInt16Be(this, 24, 0x0100) // volume 1.0
        writeInt32Be(this, 36, 0x00010000)
        writeInt32Be(this, 52, 0x00010000)
        writeInt32Be(this, 68, 0x40000000)
        writeInt32Be(this, 96, 2) // next track ID
    })
    val tkhd = box("tkhd", ByteArray(84).apply {
        this[3] = 3
        writeInt32Be(this, 12, 1) // track ID
        writeInt32Be(this, 20, durationMs)
        writeInt32Be(this, 40, 0x00010000)
        writeInt32Be(this, 56, 0x00010000)
        writeInt32Be(this, 72, 0x40000000)
        writeInt32Be(this, 76, width shl 16)
        writeInt32Be(this, 80, height shl 16)
    })
    val mdhd = box("mdhd", ByteArray(24).apply {
        writeInt32Be(this, 12, 1000)
        writeInt32Be(this, 16, durationMs)
        writeInt16Be(this, 20, 0x55C4) // und
    })
    val hdlr = box("hdlr", ByteArray(25).apply {
        writeAscii(this, 8, "vide")
    })
    val avc1 = box("avc1", ByteArray(78).apply {
        writeInt16Be(this, 6, 1)
        writeInt16Be(this, 24, width)
        writeInt16Be(this, 26, height)
        writeInt32Be(this, 28, 0x00480000)
        writeInt32Be(this, 32, 0x00480000)
        writeInt16Be(this, 40, 1)
        writeInt16Be(this, 74, 24)
        writeInt16Be(this, 76, 0xFFFF)
    })
    val stsd = box("stsd", ByteArray(8 + avc1.size).apply {
        writeInt32Be(this, 4, 1)
        avc1.copyInto(this, 8)
    })
    val stsz = box("stsz", ByteArray(12).apply {
        writeInt32Be(this, 8, 360)
    })
    val stbl = box("stbl", stsd + stsz)
    val minf = box("minf", stbl)
    val mdia = box("mdia", mdhd + hdlr + minf)
    val trak = box("trak", tkhd + mdia)
    val moov = box("moov", mvhd + trak)
    val mdat = box("mdat", ByteArray(16))
    return ftyp + moov + mdat
}
private fun box(type: String, payload: ByteArray): ByteArray {
    val out = ByteArray(8 + payload.size)
    writeInt32Be(out, 0, out.size)
    writeAscii(out, 4, type)
    payload.copyInto(out, 8)
    return out
}
private fun writeAscii(dst: ByteArray, offset: Int, text: String) {
    for (i in text.indices) {
        dst[offset + i] = text[i].code.toByte()
    }
}
private fun writeInt16Le(dst: ByteArray, offset: Int, v: Int) {
    dst[offset] = (v and 0xFF).toByte()
    dst[offset + 1] = ((v ushr 8) and 0xFF).toByte()
}
private fun writeInt32Le(dst: ByteArray, offset: Int, v: Int) {
    dst[offset] = (v and 0xFF).toByte()
    dst[offset + 1] = ((v ushr 8) and 0xFF).toByte()
    dst[offset + 2] = ((v ushr 16) and 0xFF).toByte()
    dst[offset + 3] = ((v ushr 24) and 0xFF).toByte()
}
private fun writeInt16Be(dst: ByteArray, offset: Int, v: Int) {
    dst[offset] = ((v ushr 8) and 0xFF).toByte()
    dst[offset + 1] = (v and 0xFF).toByte()
}
private fun writeInt32Be(dst: ByteArray, offset: Int, v: Int) {
    dst[offset] = ((v ushr 24) and 0xFF).toByte()
    dst[offset + 1] = ((v ushr 16) and 0xFF).toByte()
    dst[offset + 2] = ((v ushr 8) and 0xFF).toByte()
    dst[offset + 3] = (v and 0xFF).toByte()
}

@JestSuite
val mediaAlienExtensionSuite: JestSuiteNode = jestSuite("MediaAlienExtensionTest") {
    lateinit var hostFactory: TestHostNativeFactory

    beforeEach {

        AlienExtension.clearAlienExtensionImplsForTests()
        hostFactory = TestHostNativeFactory()
        GenericUI.initialize(hostFactory, "MediaAlienExtensionTestApp")

    }

    afterEach {

        MediaAlienExtension.unregister()
        AlienExtension.clearAlienExtensionImplsForTests()

    }


    it("testMediaAlienExtensionRegistrationAndFactoryResolution", timeoutMs = 15_000L) {

        MediaAlienExtension.register()
        MediaAlienExtension.register()
        expect(MediaAlienExtension.isRegistered).toBe(true)

        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 400,
            initialHeight = 300,
            offscreenOnly = true
        )

        val player = object : VideoPlayer() {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        player.ensureNativeImpl()
        val impl = (player.nativeImpl).also { expect(it is VideoPlayerAlienImpl).toBe(true) } as VideoPlayerAlienImpl
        expect(impl.node.tagName).toEqual("video")
        expect(impl.node.componentClassPrefix).toEqual("video-player")
        expect(session.underlaySlots.isEmpty()).toBe(true)
        expect(impl.node.customMeasure!!(1000, 1000, impl.node.resolveVisualStyle())).toEqual(Size(300, 150))

        // Nested container propagation also creates VideoPlayerAlienImpl
        val container = object : Container("col") {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        val nestedPlayer = VideoPlayer()
        container.addChild(nestedPlayer)
        container.ensureNativeImpl()
        expect(nestedPlayer.nativeImpl is VideoPlayerAlienImpl).toBe(true)// Unregister cleanly stops matching VideoPlayer
        MediaAlienExtension.unregister()
        expect(MediaAlienExtension.isRegistered).toBe(false)
        expect(session.alienFactory.createExtensionNativeImpl(VideoPlayer())).toBeNull()

        // Re-register cleanly works again
        MediaAlienExtension.register()
        expect(MediaAlienExtension.isRegistered).toBe(true)
        expect(session.alienFactory.createExtensionNativeImpl(VideoPlayer()) is VideoPlayerAlienImpl).toBe(true)
        player.dispose()
        container.dispose()

    }


    it("testMp4DataUriPlaybackSeekFrameSteppingAndOffscreenRender", timeoutMs = 15_000L) {

        MediaAlienExtension.register()

        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 320,
            initialHeight = 200,
            offscreenOnly = true
        )
        GenericUI.initialize(session.alienFactory, "MediaAlienMp4Test")

        val mp4DataUrl = DataUrlCodec.encodeBytes(
            bytes = buildSyntheticIsoBmffMp4(width = 320, height = 180, durationMs = 12_000),
            mimeType = "video/mp4"
        )
        val vttDataUrl = DataUrlCodec.encodeUtf8Text(
            text = "WEBVTT\n\n00:00:01.000 --> 00:00:04.000\nAlien Video Subtitle\n",
            mimeType = "text/vtt"
        )

        val player = object : VideoPlayer() {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        player.ensureNativeImpl()
        val impl = (player.nativeImpl).also { expect(it is VideoPlayerAlienImpl).toBe(true) } as VideoPlayerAlienImpl
        session.rootNode.addChild(impl.node)

        player.setSource(mp4DataUrl)
        player.addExternalSubtitleTrack("English", "en", vttDataUrl)

        expect(player.durationSeconds in 11.5..12.5).toBe(true)
        expect(player.naturalWidth).toEqual(320)
        expect(player.naturalHeight).toEqual(180)
        expect(player.isMediaReady).toBe(true)
        expect(impl.node.intrinsicWidth).toEqual(320f)
        expect(impl.node.intrinsicHeight).toEqual(180f)
        expect(player.getActiveSubtitleCueText(2.0)).toEqual("Alien Video Subtitle")

        val initialBuffer = session.renderFrameToBuffer(16.67f)
        expect(session.underlaySlots.isEmpty()).toBe(true)
        expect(impl.videoFrameVersion >= 1L).toBe(true)
        expect(hasNonZeroOpaquePixels(initialBuffer, 320, 180)).toBe(true)

        val initialSnapshot = initialBuffer.bytes.copyOf()

        player.playbackSpeed = 2.0f
        player.volume = 0.65f
        player.isMuted = true
        player.loop = true
        player.resizeMode = VideoResizeMode.STRETCH
        player.play()
        expect(player.isPlaying).toBe(true)
        expect(impl.node.hasContinuousAnimation).toBe(true)

        var latestBuffer = initialBuffer
        for (step in 0 until 8) {
            latestBuffer = session.renderFrameToBuffer(50f)
        }
        expect(player.currentTimeSeconds > 0.0).toBe(true)
        expect(player.videoFrameVersion > 1L).toBe(true)
        expect(initialSnapshot.contentEquals(latestBuffer.bytes)).toBe(false)

        player.pause()
        expect(player.isPlaying).toBe(false)
        expect(impl.node.hasContinuousAnimation).toBe(false)

        player.seekTo(6.0)
        expect(player.currentTimeSeconds in 5.9..6.1).toBe(true)
        val afterSeekBuf = session.renderFrameToBuffer(16.67f)
        expect(hasNonZeroOpaquePixels(afterSeekBuf, 320, 180)).toBe(true)
        expect(player.volume).toEqual(0.65f)
        expect(player.isMuted).toBe(true)
        expect(player.loop).toBe(true)

        player.isMuted = false
        expect(player.isMuted).toBe(false)
        player.dispose()

    }


    it("testWavDataUriDrivesAudioAnalyzerInsideAlienSession", timeoutMs = 15_000L) {

        MediaAlienExtension.register()

        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 300,
            initialHeight = 150,
            offscreenOnly = true
        )
        GenericUI.initialize(session.alienFactory, "MediaAlienWavTest")

        val wavBytes = buildSineWavPcm16(sampleRate = 44100, durationSeconds = 0.6, freqHz = 440.0)
        val wavDataUrl = DataUrlCodec.encodeBytes(wavBytes, "audio/wav")

        val analyzer = AudioAnalyzer(AudioAnalyzerConfig(fftSize = AudioFftSize.FFT_1024))
        val player = object : VideoPlayer() {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        player.ensureNativeImpl()
        val impl = (player.nativeImpl).also { expect(it is VideoPlayerAlienImpl).toBe(true) } as VideoPlayerAlienImpl
        session.rootNode.addChild(impl.node)

        player.attachAudioAnalyzer(analyzer)
        player.setSource(wavDataUrl)

        expect(player.durationSeconds in 0.58..0.62).toBe(true)
        expect(player.getAudioTracks().isNotEmpty()).toBe(true)

        player.volume = 1.0f
        player.isMuted = false
        player.play()
        expect(player.isPlaying).toBe(true)

        for (step in 0 until 6) {
            session.renderFrameToBuffer(20f)
        }

        val freqBins = ByteArray(analyzer.frequencyBinCount)
        analyzer.getByteFrequencyData(freqBins)
        val maxBin = freqBins.maxOfOrNull { it.toInt() and 0xFF } ?: 0
        val bands = analyzer.computeEnergyBands()
        expect(maxBin > 0).toBe(true)
        expect(bands.lowMid > 0f || bands.bass > 0f || bands.mid > 0f).toBe(true)

        player.isMuted = true
        for (step in 0 until 8) {
            session.renderFrameToBuffer(20f)
        }
        player.pause()
        analyzer.dispose()
        player.dispose()

    }

    it("testVideoPlayerAlienImplResizeModesCssMeasurementsAndLifecycleDelegation", timeoutMs = 15_000L) {
        MediaAlienExtension.register()
        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 400,
            initialHeight = 300,
            offscreenOnly = true
        )
        GenericUI.initialize(session.alienFactory, "MediaAlienResizeMeasureTest")

        val mp4DataUrl = DataUrlCodec.encodeBytes(
            bytes = buildSyntheticIsoBmffMp4(width = 320, height = 180, durationMs = 6_000),
            mimeType = "video/mp4"
        )
        val player = object : VideoPlayer() {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        player.ensureNativeImpl()
        val impl = player.nativeImpl as VideoPlayerAlienImpl
        session.rootNode.addChild(impl.node)

        // CSS sizing, aspect-ratio, and max-width/max-height constraints in measureVideoContentSize
        val baseStyle = impl.node.resolveVisualStyle()
        expect(impl.node.customMeasure!!(800, 600, baseStyle.copy(widthCss = "200px"))).toEqual(Size(200, 100))
        expect(impl.node.customMeasure!!(800, 600, baseStyle.copy(heightCss = "100px"))).toEqual(Size(200, 100))
        expect(impl.node.customMeasure!!(800, 600, baseStyle.copy(widthCss = "400px", maxWidthCss = "160px"))).toEqual(Size(160, 80))
        expect(impl.node.customMeasure!!(800, 600, baseStyle.copy(heightCss = "400px", maxHeightCss = "120px"))).toEqual(Size(240, 120))

        impl.setSource(mp4DataUrl)
        impl.setPreloadMode(MediaPreloadMode.METADATA)
        expect(impl.getPreloadMode()).toEqual(MediaPreloadMode.METADATA)
        impl.setAdaptivePreloadBufferingEnabled(false)
        expect(impl.isAdaptivePreloadBufferingEnabled()).toBe(false)
        impl.setInternalSubtitlesEnabled(false)
        expect(impl.isInternalSubtitlesEnabled()).toBe(false)
        impl.setKeepScreenOn(false)
        expect(impl.isKeepScreenOn()).toBe(false)
        impl.setAntialiasing(false)
        expect(impl.isAntialiasing()).toBe(false)
        impl.enableOffscreenFrameCapture(false) // Alien always keeps capture enabled

        for (mode in listOf(VideoResizeMode.FIT, VideoResizeMode.FILL, VideoResizeMode.STRETCH)) {
            impl.setResizeMode(mode)
            expect(impl.getResizeMode()).toEqual(mode)
            val rendered = session.renderFrameToBuffer(16.67f)
            expect(hasNonZeroOpaquePixels(rendered, 320, 180)).toBe(true)
        }

        impl.stop()
        expect(impl.isPlaying()).toBe(false)
        expect(impl.getCurrentTimeSeconds()).toEqual(0.0)

        impl.dispose()
        impl.dispose() // idempotent
        expect(impl.isDisposed).toBe(true)
    }

    it("testVideoPlayerAlienImplPosterImageRenderingAndResizeModes", timeoutMs = 15_000L) {
        MediaAlienExtension.register()
        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 160,
            initialHeight = 120,
            offscreenOnly = true
        )
        GenericUI.initialize(session.alienFactory, "MediaAlienPosterTest")

        val player = object : VideoPlayer() {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        player.ensureNativeImpl()
        val impl = player.nativeImpl as VideoPlayerAlienImpl
        impl.node.preferredSize = Size(160, 120)
        session.rootNode.addChild(impl.node)

        expect(impl.posterImage).toBeNull()
        val emptyBuf = session.renderFrameToBuffer(16.67f)
        expect(emptyBuf.getPixel(80, 60)).toEqual(RgbaColor(0, 0, 0, 255))

        // 40x20 (2:1) solid green poster rendered inside 160x120 viewport
        val posterBuf = ImageBuffer(40, 20, PixelFormat.RGBA_8888).apply {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    setPixel(x, y, RgbaColor(0, 220, 40, 255))
                }
            }
        }
        impl.posterImage = posterBuf

        // FIT: 40x20 scales to 160x80 centered vertically (y in 20 until 100) with black letterbox bars
        impl.setResizeMode(VideoResizeMode.FIT)
        val fitBuf = session.renderFrameToBuffer(16.67f)
        val fitTopBar = fitBuf.getPixel(80, 5)
        val fitCenter = fitBuf.getPixel(80, 60)
        expect(fitTopBar).toEqual(RgbaColor(0, 0, 0, 255))
        expect(fitCenter.g > 180 && fitCenter.r < 30).toBe(true)

        // FILL: crops horizontally to cover full 160x120 including top strip
        impl.setResizeMode(VideoResizeMode.FILL)
        val fillBuf = session.renderFrameToBuffer(16.67f)
        val fillTop = fillBuf.getPixel(80, 5)
        val fillCenter = fillBuf.getPixel(80, 60)
        expect(fillTop.g > 180 && fillTop.r < 30).toBe(true)
        expect(fillCenter.g > 180 && fillCenter.r < 30).toBe(true)

        // STRETCH: fills full 160x120
        impl.setResizeMode(VideoResizeMode.STRETCH)
        val stretchBuf = session.renderFrameToBuffer(16.67f)
        expect(stretchBuf.getPixel(4, 4).g > 180).toBe(true)
        expect(stretchBuf.getPixel(155, 115).g > 180).toBe(true)

        // Once real video source is loaded, decoded video frame takes precedence over posterImage
        val mp4DataUrl = DataUrlCodec.encodeBytes(
            bytes = buildSyntheticIsoBmffMp4(width = 160, height = 120, durationMs = 4_000),
            mimeType = "video/mp4"
        )
        impl.setSource(mp4DataUrl)
        val videoFrameBuf = session.renderFrameToBuffer(16.67f)
        expect(impl.videoFrameVersion >= 1L).toBe(true)
        expect(hasNonZeroOpaquePixels(videoFrameBuf, 160, 120)).toBe(true)

        player.dispose()
    }

    it("testVideoPlayerAlienImplBorderRadiusClipping", timeoutMs = 15_000L) {
        MediaAlienExtension.register()
        val session = AlienRenderSession(
            hostFactory = hostFactory,
            initialWidth = 120,
            initialHeight = 120,
            offscreenOnly = true
        )
        GenericUI.initialize(session.alienFactory, "MediaAlienRadiusClipTest")

        val player = object : VideoPlayer() {
            override fun resolveActiveFactory(): NativeFactory = session.alienFactory
        }
        player.ensureNativeImpl()
        val impl = player.nativeImpl as VideoPlayerAlienImpl
        val posterBuf = ImageBuffer(60, 60, PixelFormat.RGBA_8888).apply {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    setPixel(x, y, RgbaColor(20, 160, 240, 255))
                }
            }
        }
        impl.posterImage = posterBuf
        impl.setResizeMode(VideoResizeMode.STRETCH)

        // 1. Direct paintVideoFrame verification against white canvas background
        val directCanvas = DefaultCpuImageBuffer(120, 120)
        val directCtx = DefaultCpuContext2DBackend(directCanvas)
        directCtx.setFillColor(RgbaColor.WHITE)
        directCtx.fillRect(0f, 0f, 120f, 120f)
        val baseStyle = impl.node.resolveVisualStyle().copy(borderRadiusPx = 30f)
        impl.node.customPaint!!.invoke(directCtx, Rect(0, 0, 120, 120), baseStyle)

        // Outside the 30px rounded corner (1, 1) must remain white; inside (60, 60) must be blue poster
        expect(directCanvas.getPixel(1, 1)).toEqual(RgbaColor.WHITE)
        expect(directCanvas.getPixel(118, 118)).toEqual(RgbaColor.WHITE)
        val directCenter = directCanvas.getPixel(60, 60)
        expect(directCenter.b > 200 && directCenter.g > 120).toBe(true)

        // 2. Full AlienRenderSession render with ComputedStyle borderRadius
        session.rootNode.authorComputedStyle = ComputedStyle(
            backgroundColor = RgbaColor(240, 240, 240, 255)
        )
        impl.node.authorComputedStyle = ComputedStyle(
            width = CssLength.px(120f),
            height = CssLength.px(120f),
            borderRadius = CssCornerRadii.px(30f)
        )
        session.rootNode.addChild(impl.node)
        val rendered = session.renderFrameToBuffer(16.67f)
        expect(rendered.getPixel(1, 1)).toEqual(RgbaColor(240, 240, 240, 255))
        expect(rendered.getPixel(60, 60).b > 200).toBe(true)

        player.dispose()
    }
}

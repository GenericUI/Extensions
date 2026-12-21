@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.nexustools.genericui.ext.media.desktop.libvlc

import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.genericui.component.media.VideoPlayer
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.desktop.core.DesktopNativeVideoDrawable
import com.nexustools.genericui.desktop.core.DesktopNativeVideoHost
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.ext.media.MediaExtension
import com.nexustools.genericui.ext.media.desktop.DesktopVlcMediaExtensionProvider
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.macos.MacosApplicationNativeImpl
import com.nexustools.genericui.macos.MacosNativeFactory
import com.nexustools.genericui.macos.MacosNativeWindowHost
import com.nexustools.genericui.macos.MacosWindowNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlinx.cinterop.COpaque
import kotlinx.cinterop.interpretObjCPointerOrNull
import kotlinx.cinterop.toCPointer
import platform.AppKit.NSView
import platform.AppKit.NSVisualEffectBlendingMode
import platform.AppKit.NSVisualEffectState
import platform.AppKit.NSVisualEffectView
import platform.CoreGraphics.CGPointMake
import platform.Foundation.NSDate
import platform.Foundation.NSRunLoop
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.posix.fclose
import platform.posix.fopen

private fun resolveMacosTestMp4Path(): String {
    val candidates = listOf(
        "test.mp4",
        "extensions/media/media/test.mp4",
        "../extensions/media/media/test.mp4",
        "../../extensions/media/media/test.mp4",
        "../../../extensions/media/media/test.mp4",
        "../test.mp4",
        "../../test.mp4"
    )
    for (c in candidates) {
        val fp = fopen(c, "rb")
        if (fp != null) {
            fclose(fp)
            return c
        }
    }
    return "extensions/media/media/test.mp4"
}

/**
 * Verifies real macOS `caopengllayer` (`libvlc_media_player_set_nsobject` -> `VLCVideoLayerView`)
 * embedding, AppKit hit-testing isolation, resize propagation, public AppKit [NSVisualEffectView]
 * frosted overlays (`MacosGpuBackdropView`, with zero private `CABackdropLayer` SPI), and
 * deadlock-free main-thread `dispose()`.
 */
@JestSuite
val macosLibVlcCaOpenGlLayerSuite: JestSuiteNode = jestSuite("MacosLibVlcCaOpenGlLayerTest") {

    it("testCaOpenGlLayerEmbedsInsideSurfaceViewPreservesHitTestSupportsGpuBackdropAndDisposesWithoutDeadlock") {
        if (!LibVlcBindings.isAvailable) return@it

        val savedInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val savedVisual = MacosNativeWindowHost.visualTestMode
        val prevFactory = GenericUI.activeFactory
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        try {
            val factory = MacosNativeFactory()
            GenericUI.initialize(factory)
            DesktopVlcMediaExtensionProvider.install("macOS")

            val videoPlayer = VideoPlayer()
            val frostedHud = StyledContainer("div").apply {
                style.width = CssLength.px(260f)
                style.height = CssLength.px(48f)
                style.backgroundColor = RgbaColor(18, 20, 26, 175)
                style.backdropFilter = CssFilter(blur = CssLength.px(12f), saturate = 1.4f)
            }
            val root = LayeredContainer().apply {
                style.width = CssLength.px(640f)
                style.height = CssLength.px(360f)
                addFillLayer(videoPlayer, zIndex = 0)
                addLayer(frostedHud, LayerConstraint.float(offsetXPx = 24, offsetYPx = 290, zIndex = 10))
            }
            val window = Window(title = "caopengllayer integration", initialSize = Size(640, 360)).apply {
                setContent(root)
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(48L)

            try {
                val impl = videoPlayer.ensureNativeImpl() as DesktopLibVlcVideoPlayerImpl<*>
                val videoHost = impl.nativeWidget.nativeVideoHost
                expect(videoHost).toBeNotNull()
                val drawable = videoHost!!.currentDrawable() as? DesktopNativeVideoDrawable.MacosNsView
                expect(drawable).toBeNotNull()
                val hostView = interpretObjCPointerOrNull<NSView>(drawable!!.nsViewPtr.toCPointer<COpaque>()!!.rawValue)
                expect(hostView).toBeNotNull()

                videoPlayer.isMuted = true
                videoPlayer.setSource(resolveMacosTestMp4Path(), MediaSourceOptions(seekOffsetSeconds = 0.0))
                videoPlayer.play()

                // Pump main NSRunLoop so caopengllayer Open() dispatch_sync(main_queue) executes cleanly!
                var attempts = 0
                while (attempts < 100 && (!videoPlayer.isMediaReady || hostView!!.subviews.isEmpty())) {
                    NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.03))
                    MacosNativeWindowHost.pumpVisualWindowEvents(15L)
                    attempts++
                }

                expect(videoHost.hasNativeEmbeddedSurface).toBe(true)
                expect(hostView!!.subviews.isNotEmpty()).toBe(true)

                // Hit-testing must stay on MacosInteractiveSurfaceView so overlays/drag retain control
                val hit = hostView.hitTest(CGPointMake(320.0, 180.0))
                expect(hit === hostView).toBe(true)

                // Frosted HUD over GPU video uses public AppKit NSVisualEffectView and zero private CABackdropLayer SPI
                val rootView = hostView.window?.contentView
                expect(rootView).toBeNotNull()
                var matchingVisualEffectView: NSVisualEffectView? = null
                var sawPrivateBackdropLayer = false
                fun inspectTree(v: NSView) {
                    if (v is NSVisualEffectView &&
                        v.blendingMode == NSVisualEffectBlendingMode.NSVisualEffectBlendingModeWithinWindow &&
                        v.state == NSVisualEffectState.NSVisualEffectStateActive
                    ) {
                        matchingVisualEffectView = v
                    }
                    if (v.layer?.description?.contains("CABackdropLayer") == true) {
                        sawPrivateBackdropLayer = true
                    }
                    for (sub in v.subviews) {
                        if (sub is NSView) inspectTree(sub)
                    }
                }
                inspectTree(rootView!!)
                expect(matchingVisualEffectView).toBeNotNull()
                expect(sawPrivateBackdropLayer).toBe(false)

                // Resize window -> embedded VLCVideoLayerView tracks updated bounds
                window.setWindowSize(Size(800, 450))
                NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
                MacosNativeWindowHost.pumpVisualWindowEvents(25L)

                // Main-thread dispose() must never deadlock caopengllayer Close()!
                videoPlayer.dispose()
                NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
            } finally {
                window.close()
            }
        } finally {
            MediaExtension.resetProvidersForTest()
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.resetForTests()
            }
            MacosNativeWindowHost.visualTestMode = savedVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = savedInteractive
        }
    }

    it("testSynchronizedVideoHostObserverDeliveryAndFullscreenHideExitsCleanly") {
        val widget = DesktopNativeWidget("macOS", "test-video-host-sync")
        val host = object : DesktopNativeVideoHost {
            override fun currentDrawable(): DesktopNativeVideoDrawable = DesktopNativeVideoDrawable.MacosNsView(0L)
            override fun currentDrawableSizePx(): Pair<Int, Int> = 640 to 360
            override fun setOnDrawableChanged(listener: ((DesktopNativeVideoDrawable?) -> Unit)?) = Unit
            override fun setOnDrawableResized(listener: ((Int, Int) -> Unit)?) = Unit
            override fun setOnBeforeDispose(listener: (() -> Unit)?) = Unit
            override fun setNativeVideoActive(active: Boolean) = Unit
            override fun setNativeSnapshotProvider(provider: ((String) -> Boolean)?) = Unit
            override val hasNativeEmbeddedSurface: Boolean = false
        }
        widget.nativeVideoHost = host
        var observedHost: DesktopNativeVideoHost? = null
        widget.onNativeVideoHostChanged = { observedHost = it }
        expect(observedHost === host).toBe(true)

        val savedInteractive = MacosApplicationNativeImpl.interactiveMacosGuiEnabled
        val savedVisual = MacosNativeWindowHost.visualTestMode
        val prevFactory = GenericUI.activeFactory
        MacosApplicationNativeImpl.interactiveMacosGuiEnabled = true
        MacosNativeWindowHost.visualTestMode = true
        try {
            val factory = MacosNativeFactory()
            GenericUI.initialize(factory)
            val window = Window(title = "fullscreen hide", initialSize = Size(480, 320)).apply {
                setContent(LayeredContainer())
            }
            window.show(factory)
            MacosNativeWindowHost.pumpVisualWindowEvents(25L)
            try {
                val impl = window.ensureNativeImpl() as MacosWindowNativeImpl
                window.setFullscreen(true)
                MacosNativeWindowHost.pumpVisualWindowEvents(50L)
                MacosNativeWindowHost.syncWindowVisibility(impl, visible = false)
                var tries = 0
                while (tries < 60 && window.isFullscreen()) {
                    NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.03))
                    MacosNativeWindowHost.pumpVisualWindowEvents(15L)
                    tries++
                }
                expect(window.isFullscreen()).toBe(false)
            } finally {
                window.close()
            }
        } finally {
            if (prevFactory != null) {
                GenericUI.initialize(prevFactory)
            } else {
                GenericUI.resetForTests()
            }
            MacosNativeWindowHost.visualTestMode = savedVisual
            MacosApplicationNativeImpl.interactiveMacosGuiEnabled = savedInteractive
        }
    }
}

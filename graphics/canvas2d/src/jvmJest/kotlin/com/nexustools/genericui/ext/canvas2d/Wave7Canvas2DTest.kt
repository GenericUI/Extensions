package com.nexustools.genericui.ext.canvas2d

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.canvas2d.swing.SwingCanvas2DProvider
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.theme.ThemeStyleSheetRegistry
import com.nexustools.genericui.swing.SwingCanvas2DImpl
import com.nexustools.genericui.swing.SwingNativeFactory
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave7Canvas2DSuite: JestSuiteNode = jestSuite("Wave7Canvas2DTest") {

    beforeEach {
        VBlankWatcher.reset()
    }

    afterEach {
        GenericUI.activeFactory = null
        VBlankWatcher.reset()
    }

    it("covers Canvas2D realization/pre-attach flush sync, Canvas2DExtension defaults, ScrollCanvas2D, PrintableCanvasDocument, and SwingCanvas2DImpl defaults", timeoutMs = 15_000L) {
        // Canvas2DExtension style lifecycle hook
        Canvas2DExtension.ensureStyleSheetRegistered()
        ThemeStyleSheetRegistry.unregisterCompiledThemeStyleSheet(Canvas2DExtension.DEFAULT_STYLE_MODULE_ID)
        val dummyApp = Application()
        GenericUiExtensionRegistry.dispatchAppPrepared(dummyApp, GenericUiAppDescriptor())
        expect(ThemeStyleSheetRegistry.getCompiledThemeEntries().any { it.first == Canvas2DExtension.DEFAULT_STYLE_MODULE_ID }).toBe(true)
        dummyApp.dispose()

        // SwingCanvas2DProvider & SwingCanvas2DImpl defaults
        SwingCanvas2DProvider.install()
        val defaultProviderCtx = SwingCanvas2DProvider.createSwingCanvas2DContext()
        expect(defaultProviderCtx.width).toEqual(800)
        defaultProviderCtx.imageBuffer.dispose()

        val defaultSwingImpl = SwingCanvas2DImpl()
        expect(defaultSwingImpl.getSurfaceWidth()).toEqual(800)
        expect(defaultSwingImpl.getSurfaceHeight()).toEqual(600)
        defaultSwingImpl.dispose()

        // Canvas2DExtension default-arg helpers
        val extNative = Canvas2DExtension.createCanvas2DNative()
        expect(extNative.getSurfaceWidth()).toEqual(800)
        extNative.dispose()

        expect(Canvas2DExtension.createScrollCanvas2DNativeOrNull()).toBeNull()
        val extScrollNative = Canvas2DExtension.createScrollCanvas2DNative()
        expect(extScrollNative.getSurfaceWidth()).toEqual(800)
        extScrollNative.dispose()

        val extBuf = Canvas2DExtension.createImageBuffer()
        val extCtx = Canvas2DExtension.createContext()
        val stamp = ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(4 * 4 * 4) { 0x7F.toByte() })
        Canvas2DExtension.drawImage(extCtx, stamp)
        expect(extBuf.width).toEqual(800)
        extBuf.dispose()
        extCtx.imageBuffer.dispose()

        // Canvas2D default constructor, viewport fallbacks, syncSurfaceSize, and native attach with pre-attach dirty/flushed buffer
        val defaultCanvas = Canvas2D()
        expect(defaultCanvas.initialWidth).toEqual(800)
        expect(defaultCanvas.initialHeight).toEqual(600)
        defaultCanvas.style.width = null
        defaultCanvas.style.height = null
        expect(defaultCanvas.viewportWidth).toEqual(800)
        expect(defaultCanvas.viewportHeight).toEqual(600)
        defaultCanvas.getContext()
        defaultCanvas.syncSurfaceSize(32, 24)
        expect(defaultCanvas.viewportWidth).toEqual(32)
        expect(defaultCanvas.viewportHeight).toEqual(24)
        var presentedNotified = false
        defaultCanvas.onSurfacePresented = { presentedNotified = true }
        defaultCanvas.notifyBeforeFramePresent(3L)
        expect(defaultCanvas.presentedFrameCount).toEqual(3L)
        defaultCanvas.drawImage(stamp)
        defaultCanvas.swapBuffers()
        expect(presentedNotified).toBe(true)
        defaultCanvas.dispose()

        val swingFactory = SwingNativeFactory()
        GenericUI.initialize(swingFactory)
        val realizedCanvas = object : Canvas2D(width = 24, height = 16) {
            override fun resolveActiveFactory(): NativeFactory = swingFactory
        }
        val preCtx = realizedCanvas.getContext()
        preCtx.setFillColor(RgbaColor(10, 20, 30, 255))
        preCtx.fillRect(0f, 0f, 24f, 16f)
        preCtx.imageBuffer.flush()
        // Change CSS dimensions so nativeCtx dimensions differ during syncStateToNative transfer
        realizedCanvas.style.width = CssLength.px(32)
        realizedCanvas.style.height = CssLength.px(20)
        val impl = realizedCanvas.ensureNativeImpl() as SwingCanvas2DImpl
        expect(realizedCanvas.hasNativeRenderingContext()).toBe(true)
        expect(realizedCanvas.imageBuffer === impl.getRenderingContext().imageBuffer).toBe(true)
        expect(realizedCanvas.resolveRenderingContext() === impl.getRenderingContext()).toBe(true)
        impl.requestSingleRender()
        impl.applyComponentStyle(ComponentStyle().apply {
            width = CssLength.px(40)
            height = CssLength.px(28)
        })
        expect(impl.getSurfaceWidth()).toEqual(40)
        expect(realizedCanvas.surfaceWidth).toEqual(40)
        realizedCanvas.dispose()

        // ScrollCanvas2D defaults, realized container path, and SystemScrollCanvas2DNativeImpl defaults
        val defaultSysScroll = SystemScrollCanvas2DNativeImpl()
        expect(defaultSysScroll.getSurfaceWidth()).toEqual(800)
        defaultSysScroll.dispose()

        val defaultScroll = ScrollCanvas2D()
        expect(defaultScroll.viewportWidth).toEqual(800)
        defaultScroll.dispose()

        val realizedScroll = object : ScrollCanvas2D(viewportWidth = 48, viewportHeight = 36, contentWidth = 160, contentHeight = 120) {
            override fun resolveActiveFactory(): NativeFactory = swingFactory
            fun triggerSync() = syncStateToNative()
        }
        realizedScroll.ensureNativeImpl()
        realizedScroll.dispatchVBlankFrame()
        realizedScroll.drawImage(stamp)
        val attachedNative = SystemScrollCanvas2DNativeImpl(48, 36, 160, 120)
        realizedScroll.attachScrollNativeImpl(attachedNative)
        realizedScroll.triggerSync()
        realizedScroll.setContentSize(200, 150)
        realizedScroll.setViewportSize(64, 48)
        expect(realizedScroll.contentWidth).toEqual(200)
        expect(realizedScroll.viewportWidth).toEqual(64)
        attachedNative.dispose()
        realizedScroll.dispose()

        // PrintableCanvasDocument defaults + CanvasTextLayoutHelper blank paragraph continuation
        val doc = PrintableCanvasDocument()
        expect(doc.pageWidthPx).toEqual(2480)
        expect(doc.pageHeightPx).toEqual(3508)
        val blankPage = doc.createPage()
        expect(blankPage.hasClass("printable-page")).toBe(true)
        val overflowPages = doc.createOverflowTextPages(
            initialOverflowText = "First\n\nSecond\n\nThird",
            textBounds = Rect(0, 0, 200, 90)
        )
        expect(overflowPages.isNotEmpty()).toBe(true)
        doc.clearPages()
        doc.dispose()
    }
}

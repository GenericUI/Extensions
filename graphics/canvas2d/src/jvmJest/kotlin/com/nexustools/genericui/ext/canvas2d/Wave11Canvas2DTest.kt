package com.nexustools.genericui.ext.canvas2d

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.media.CurveEditor
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.GenericUiAppDescriptor
import com.nexustools.genericui.core.GenericUiExtensionRegistry
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.canvas2d.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.canvas2d.res.R
import com.nexustools.genericui.ext.canvas2d.res.RC
import com.nexustools.genericui.ext.canvas2d.res.Resource
import com.nexustools.genericui.ext.canvas2d.swing.SwingCanvas2DProvider
import com.nexustools.genericui.ext.gpu.VBlankWatcher
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBuffer2DContext
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.Canvas2DNativeImpl
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.swing.SwingCanvas2DImpl
import com.nexustools.genericui.swing.SwingNativeFactory
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.image.BufferedImage
import javax.swing.JComponent

/**
 * Intentionally omits overrides for [setOnSurfaceResizedListener] and
 * [setOnBeforeFramePresentListener] to exercise [Canvas2DNativeImpl] default methods.
 */
private class Wave11StubCanvas2DNativeImpl(
    private val context: ImageBuffer2DContext,
    private var surfaceW: Int = context.width,
    private var surfaceH: Int = context.height,
    private var boundsRect: Rect = Rect(0, 0, surfaceW, surfaceH)
) : Canvas2DNativeImpl<Any> {
    override val nativeWidget: Any = "wave11-stub-canvas2d"
    override val componentClassPrefix: String = "canvas-2d"
    override var isDisposed: Boolean = false
        private set

    private var classStr: String = componentClassPrefix
    private var visibleFlag: Boolean = true
    private var enabledFlag: Boolean = true
    private var tooltipStr: String? = null

    override fun getRenderingContext(): ImageBuffer2DContext = context
    override fun setVBlankLoopActive(active: Boolean, onVBlankFrame: (explicitTimestampMs: Double?) -> Unit) {}
    override fun requestSingleRender() {}
    override fun setPointerEventsPassThrough(passThrough: Boolean) {}
    override fun getSurfaceWidth(): Int = surfaceW
    override fun getSurfaceHeight(): Int = surfaceH
    override fun getDevicePixelRatio(): Float = 1.0f
    override fun captureFrameToRgba(): ByteArray = ByteArray(0)
    override fun captureFrameToJpeg(quality: Int): ByteArray = ByteArray(0)

    override fun setClass(className: String) { classStr = className }
    override fun getClass(): String = classStr
    override fun addClass(className: String) { classStr = "$classStr $className".trim() }
    override fun removeClass(className: String) {
        classStr = classStr.split(Regex("\\s+")).filter { it != className }.joinToString(" ")
    }
    override fun hasClass(className: String): Boolean = className in classStr.split(Regex("\\s+"))
    override fun setVisible(visible: Boolean) { visibleFlag = visible }
    override fun isVisible(): Boolean = visibleFlag
    override fun setEnabled(enabled: Boolean) { enabledFlag = enabled }
    override fun isEnabled(): Boolean = enabledFlag
    override fun setTooltipText(tooltip: String?) { tooltipStr = tooltip }
    override fun getTooltipText(): String? = tooltipStr
    override fun getBounds(): Rect = boundsRect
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
    override fun dispose() {
        isDisposed = true
    }
}

private class Wave11ExtensionOverrideFactory(
    private val delegate: NativeFactory,
    private val extensionHandler: (AbstractComponent) -> NativeImpl<*>?
) : NativeFactory by delegate {
    override fun createExtensionNativeImpl(component: AbstractComponent): NativeImpl<*>? =
        extensionHandler(component) ?: delegate.createExtensionNativeImpl(component)
}

private class Wave11NullContextCanvas2D(
    width: Int = 16,
    height: Int = 16
) : Canvas2D(width = width, height = height) {
    override fun resolveRenderingContext(): ImageBuffer2DContext? = null
}

private class Wave11SyncCanvas2D(
    width: Int = 30,
    height: Int = 20,
    doubleBuffer: Boolean = true
) : Canvas2D(width = width, height = height, doubleBuffer = doubleBuffer) {
    fun invokeSyncStateToNative() = syncStateToNative()
}

@JestSuite
val wave11Canvas2DSuite: JestSuiteNode = jestSuite("Wave11Canvas2DTest") {

    beforeEach {
        VBlankWatcher.reset()
    }

    afterEach {
        GenericUI.activeFactory = null
        VBlankWatcher.reset()
    }

    it("covers generated R, RC, Resource, and Canvas2DExtension edge branches", timeoutMs = 15_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        expect(R).toBe(Resource)
        expect(Resource.style.style.name).toEqual("style")

        // Touch all RC entry properties and lookup helpers
        expect(RC.drawable).toBe(Resource.drawable)
        expect(RC.string).toBe(Resource.string)
        expect(RC.color).toBe(Resource.color)
        expect(RC.dimen).toBe(Resource.dimen)
        expect(RC.integer).toBe(Resource.integer)
        expect(RC.bool).toBe(Resource.bool)
        expect(RC.raw).toBe(Resource.raw)
        expect(RC.font).toBe(Resource.font)
        expect(RC.xml).toBe(Resource.xml)
        expect(RC.style).toBe(Resource.style)

        val rawId = ResourceID(
            id = 0x6c0c0099,
            type = ResourceType.RAW,
            name = "wave11_raw",
            relativePath = "gui/ext/graphics/canvas2d/raw/wave11_raw.bin",
            nativeLibraryGroupId = "genericui-ext-canvas2d"
        )
        expect(RC.getString(rawId)).toEqual("wave11_raw")
        expect(RC.getString(rawId, "arg1")).toEqual("wave11_raw")
        expect(RC.getColor(rawId)).toEqual(RgbaColor.BLACK)
        expect(RC.getDimen(rawId)).toBe(0f)
        expect(RC.getDrawable(rawId)).toBeNull()

        // Touch all Resource entry properties and lookup helpers
        expect(Resource.getString(rawId, "fmt")).toEqual("wave11_raw")
        expect(Resource.getColor(rawId)).toEqual(RgbaColor.BLACK)
        expect(Resource.getDimenPx(rawId)).toBe(0f)
        expect(Resource.getInteger(rawId)).toBe(0)
        expect(Resource.getBool(rawId)).toBe(false)
        expect(Resource.getUrl(R.style.style).isNotEmpty()).toBe(true)
        expect(Resource.getBytes(R.style.style)).toBeNull()
        var styleOpenReadableThrew = false
        try {
            Resource.openReadable(R.style.style)
        } catch (_: IllegalArgumentException) {
            styleOpenReadableThrew = true
        }
        expect(styleOpenReadableThrew).toBe(true)
        var styleOpenStreamThrew = false
        try {
            Resource.openStream(R.style.style)
        } catch (_: IllegalArgumentException) {
            styleOpenStreamThrew = true
        }
        expect(styleOpenStreamThrew).toBe(true)
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
        expect(Canvas2DExtension.defaultStyleSheet().rules.isNotEmpty()).toBe(true)

        // Canvas2DExtension app-prepared hook when already registered, extractImageBuffer sub-regions, and scroll factory
        Canvas2DExtension.ensureStyleSheetRegistered()
        val dummyApp = Application()
        GenericUiExtensionRegistry.dispatchAppPrepared(dummyApp, GenericUiAppDescriptor())
        dummyApp.dispose()

        val ctx = Canvas2DExtension.createContext(width = 20, height = 20, doubleBuffer = false)
        val fullWrongSizeFallback = Canvas2DExtension.extractImageBuffer(ctx, x = 2, y = 0, width = 10, height = 10)
        expect(fullWrongSizeFallback.width).toBe(10)
        expect(fullWrongSizeFallback.height).toBe(10)
        val yOffsetExtract = Canvas2DExtension.extractImageBuffer(ctx, x = 0, y = 2, width = 20, height = 10)
        expect(yOffsetExtract.width).toBe(20)
        expect(yOffsetExtract.height).toBe(10)
        val heightMismatchExtract = Canvas2DExtension.extractImageBuffer(ctx, x = 0, y = 0, width = 20, height = 10)
        expect(heightMismatchExtract.height).toBe(10)
        ctx.imageBuffer.dispose()

        val scrollFactoryField = Canvas2DExtension::class.java.getDeclaredField("scrollCanvas2dNativeFactory").apply {
            isAccessible = true
        }
        val prevScrollFactory = scrollFactoryField.get(Canvas2DExtension)
        try {
            Canvas2DExtension.registerScrollCanvas2DFactory { vw, vh, cw, ch ->
                SystemScrollCanvas2DNativeImpl(vw, vh, cw, ch)
            }
            val orNullImpl = Canvas2DExtension.createScrollCanvas2DNativeOrNull(32, 24, 64, 48)
            expect(orNullImpl).toBeNotNull()
            orNullImpl!!.dispose()

            val customScrollImpl = Canvas2DExtension.createScrollCanvas2DNative(32, 24, 64, 48)
            expect(customScrollImpl.getSurfaceWidth()).toBe(32)
            customScrollImpl.dispose()
        } finally {
            scrollFactoryField.set(Canvas2DExtension, prevScrollFactory)
        }
    }

    it("covers SwingCanvas2DImpl style null/partial branches, imageBuffer getter, panel repaint reuse/resize, and null listener", timeoutMs = 15_000L) {
        SwingCanvas2DProvider.install()
        val impl = SwingCanvas2DImpl(initialWidth = 32, initialHeight = 24)
        try {
            expect(impl.imageBuffer.width).toBe(32)
            // onBeforeFramePresentListener is null initially
            impl.requestSingleRender()

            // No explicit width or height
            impl.applyComponentStyle(ComponentStyle())
            expect(impl.getSurfaceWidth()).toBe(32)

            // Non-positive px & auto length -> both resolve to null/non-positive
            impl.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(0)
                height = CssLength.AUTO
            })
            expect(impl.getSurfaceWidth()).toBe(32)

            // Only width set (height == null)
            impl.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(48)
            })
            expect(impl.getSurfaceWidth()).toBe(48)
            expect(impl.getSurfaceHeight()).toBe(24)

            // Only height set (width == null)
            impl.applyComponentStyle(ComponentStyle().apply {
                height = CssLength.px(36)
            })
            expect(impl.getSurfaceWidth()).toBe(48)
            expect(impl.getSurfaceHeight()).toBe(36)

            // Same size -> no resize, no listener fire
            var resizeCalls = 0
            impl.setOnSurfaceResizedListener { _, _ -> resizeCalls++ }
            impl.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(48)
                height = CssLength.px(36)
            })
            expect(resizeCalls).toBe(0)

            // Null listener after setting one
            impl.setOnSurfaceResizedListener(null)
            impl.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(52)
            })
            expect(impl.getSurfaceWidth()).toBe(52)

            val panel = impl.nativeWidget as JComponent
            panel.setSize(52, 36)
            val img1 = BufferedImage(52, 36, BufferedImage.TYPE_INT_ARGB)
            val g1 = img1.createGraphics()
            try {
                panel.paint(g1)
                // Second paint at identical size reuses argbScratch and backingImage
                panel.paint(g1)
            } finally {
                g1.dispose()
            }

            // Resize width only -> img.width != w branch in paintComponent
            impl.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(60)
                height = CssLength.px(36)
            })
            panel.setSize(60, 36)
            val img2 = BufferedImage(60, 36, BufferedImage.TYPE_INT_ARGB)
            val g2 = img2.createGraphics()
            try {
                panel.paint(g2)
            } finally {
                g2.dispose()
            }

            // Resize height only -> img.height != h branch in paintComponent
            impl.applyComponentStyle(ComponentStyle().apply {
                width = CssLength.px(60)
                height = CssLength.px(44)
            })
            panel.setSize(60, 44)
            val img3 = BufferedImage(60, 44, BufferedImage.TYPE_INT_ARGB)
            val g3 = img3.createGraphics()
            try {
                panel.paint(g3)
            } finally {
                g3.dispose()
            }
        } finally {
            impl.dispose()
        }
    }

    it("covers Canvas2D, Canvas2DNativeImpl defaults, and CurveEditor missed branches", timeoutMs = 15_000L) {
        val curve = CurveEditor(width = 64, height = 64)
        expect(curve.onCurveChanged).toBeNull()
        curve.dispose()

        // Pre-buffer / pre-native Canvas2D state branches
        val preCanvas = Wave11SyncCanvas2D(width = 30, height = 20, doubleBuffer = true)
        expect(preCanvas.doubleBuffer).toBe(true)
        expect(preCanvas.targetPixelWidth).toBe(30)
        expect(preCanvas.targetPixelHeight).toBe(20)
        expect(preCanvas.onSurfacePresented).toBeNull()
        preCanvas.style.width = null
        preCanvas.style.height = null
        expect(preCanvas.intrinsicWidth).toBe(30)
        expect(preCanvas.intrinsicHeight).toBe(20)
        preCanvas.antialias = false
        preCanvas.invokeSyncStateToNative()

        // Create backingImageBuffer with null style -> intrinsic uses backingImageBuffer
        val buf = preCanvas.imageBuffer
        expect(buf.width).toBe(30)
        expect(preCanvas.intrinsicWidth).toBe(30)
        expect(preCanvas.intrinsicHeight).toBe(20)

        // Non-positive CSS sizes -> explicitWidthPx/explicitHeightPx return null
        preCanvas.style.width = CssLength.px(0)
        preCanvas.style.height = CssLength.AUTO
        expect(preCanvas.viewportWidth).toBe(30)
        expect(preCanvas.viewportHeight).toBe(20)

        // Dispose viewport listener twice
        val vpSub = preCanvas.addViewportSizeListener { _, _ -> }
        vpSub.dispose()
        vpSub.dispose()

        // notifyBeforeFramePresent deduplication and smaller frameIndex
        preCanvas.notifyBeforeFramePresent(4L)
        preCanvas.notifyBeforeFramePresent(4L)
        preCanvas.notifyBeforeFramePresent(2L)
        expect(preCanvas.presentedFrameCount).toBe(4L)

        // Dirty surface VBlank presentation with onSurfacePresented callback set
        var presentedCount = 0
        preCanvas.onSurfacePresented = { presentedCount++ }
        val preCtx = preCanvas.getContext()
        preCtx.setFillColor(RgbaColor(200, 100, 50, 255))
        preCtx.fillRect(0f, 0f, 10f, 10f)
        VBlankWatcher.stepFrame(16.0)
        expect(presentedCount).toBe(1)
        preCanvas.dispose()

        // Null-context Canvas2D subclass fallbacks
        val nullCtxCanvas = Wave11NullContextCanvas2D(width = 16, height = 16)
        expect(nullCtxCanvas.getContext().width).toBe(16)
        val stamp = ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(4 * 4 * 4))
        nullCtxCanvas.drawImage(stamp)
        val fallbackImg = nullCtxCanvas.toImageBuffer()
        expect(fallbackImg.width).toBe(16)
        expect(fallbackImg.height).toBe(16)
        nullCtxCanvas.dispose()

        // Stub Canvas2DNativeImpl via extension factory (exercises Canvas2DNativeImpl defaults + bounds fallback)
        val swingFactory = SwingNativeFactory()
        val stubCtx = Canvas2DExtension.createContext(width = 24, height = 18)
        val stubZeroSurface = Wave11StubCanvas2DNativeImpl(
            context = stubCtx,
            surfaceW = 0,
            surfaceH = 0,
            boundsRect = Rect(0, 0, 77, 55)
        )
        val boundsFactory = Wave11ExtensionOverrideFactory(swingFactory) { comp ->
            if (comp is Canvas2D) stubZeroSurface else null
        }
        val boundsCanvas = object : Canvas2D(width = 24, height = 18) {
            override fun resolveActiveFactory(): NativeFactory = boundsFactory
        }
        boundsCanvas.ensureNativeImpl()
        boundsCanvas.style.width = null
        boundsCanvas.style.height = null
        expect(boundsCanvas.viewportWidth).toBe(77)
        expect(boundsCanvas.viewportHeight).toBe(55)
        boundsCanvas.dispose()
        stubCtx.imageBuffer.dispose()

        // Stub with zero surface and zero bounds -> targetPixelWidth/Height fallback
        val stubCtx2 = Canvas2DExtension.createContext(width = 24, height = 18)
        val stubZeroAll = Wave11StubCanvas2DNativeImpl(
            context = stubCtx2,
            surfaceW = 0,
            surfaceH = 0,
            boundsRect = Rect.ZERO
        )
        val zeroFactory = Wave11ExtensionOverrideFactory(swingFactory) { comp ->
            if (comp is Canvas2D) stubZeroAll else null
        }
        val zeroCanvas = object : Canvas2D(width = 25, height = 19) {
            override fun resolveActiveFactory(): NativeFactory = zeroFactory
        }
        zeroCanvas.ensureNativeImpl()
        zeroCanvas.style.width = null
        zeroCanvas.style.height = null
        expect(zeroCanvas.viewportWidth).toBe(25)
        expect(zeroCanvas.viewportHeight).toBe(19)
        zeroCanvas.dispose()
        stubCtx2.imageBuffer.dispose()

        // Realized Canvas2D with null style at attach time, clean pre-attach buffer, and dirty un-flushed resize transfer
        val nullStyleRealized = object : Canvas2D(width = 20, height = 14) {
            override fun resolveActiveFactory(): NativeFactory = swingFactory
        }
        nullStyleRealized.style.width = null
        nullStyleRealized.style.height = null
        nullStyleRealized.ensureNativeImpl()
        expect(nullStyleRealized.viewportWidth).toBe(800)
        expect(nullStyleRealized.viewportHeight).toBe(600)
        nullStyleRealized.syncSurfaceSize(800, 600)
        nullStyleRealized.syncSurfaceSize(64, 48)
        expect(nullStyleRealized.surfaceWidth).toBe(64)
        nullStyleRealized.dispose()

        // Clean (non-dirty) backingImageBuffer before attach
        val cleanPreCanvas = object : Canvas2D(width = 20, height = 14) {
            override fun resolveActiveFactory(): NativeFactory = swingFactory
        }
        expect(cleanPreCanvas.imageBuffer.isDirty).toBe(false)
        cleanPreCanvas.ensureNativeImpl()
        cleanPreCanvas.dispose()

        // Dirty (un-flushed) backingImageBuffer with different target size than extension-provided nativeCtx
        val smallSwingImpl = SwingCanvas2DImpl(16, 12)
        val smallFactory = Wave11ExtensionOverrideFactory(swingFactory) { comp ->
            if (comp is Canvas2D) smallSwingImpl else null
        }
        val dirtyTransferCanvas = object : Canvas2D(width = 20, height = 14) {
            override fun resolveActiveFactory(): NativeFactory = smallFactory
        }
        val dirtyPreCtx = dirtyTransferCanvas.getContext()
        dirtyPreCtx.setFillColor(RgbaColor(10, 20, 30, 255))
        dirtyPreCtx.fillRect(0f, 0f, 10f, 10f)
        dirtyTransferCanvas.style.width = null
        dirtyTransferCanvas.style.height = null
        dirtyTransferCanvas.ensureNativeImpl()
        expect(smallSwingImpl.getSurfaceWidth()).toBe(20)
        expect(smallSwingImpl.getSurfaceHeight()).toBe(14)
        dirtyTransferCanvas.dispose()
    }

    it("covers ScrollCanvas2D, SystemScrollCanvas2DNativeImpl, PrintableCanvasDocument, and CanvasTextLayoutHelper", timeoutMs = 15_000L) {
        // CanvasTextLayoutHelper uncovered branches
        val textBuf = Canvas2DExtension.createImageBuffer(width = 120, height = 80)
        val textCtx = textBuf.getContext()
        expect(
            CanvasTextLayoutHelper.fillTextFitted(
                ctx = textCtx,
                text = "NonEmpty",
                bounds = Rect(0, 0, 0, 40),
                initialFontSizePx = 22f
            )
        ).toBe(22f)
        val shrunkNoTrunc = CanvasTextLayoutHelper.fillTextFitted(
            ctx = textCtx,
            text = "VeryLongHeadingWithoutCustomTruncator",
            bounds = Rect(0, 0, 40, 30),
            initialFontSizePx = 24f,
            minFontSizePx = 10f,
            customTruncator = null
        )
        expect(shrunkNoTrunc < 24f).toBe(true)
        val shrunkEmptyTrunc = CanvasTextLayoutHelper.fillTextFitted(
            ctx = textCtx,
            text = "VeryLongHeadingWithEmptyTruncator",
            bounds = Rect(0, 0, 40, 30),
            initialFontSizePx = 24f,
            minFontSizePx = 10f,
            customTruncator = { "" }
        )
        expect(shrunkEmptyTrunc < 24f).toBe(true)
        expect(
            CanvasTextLayoutHelper.fillTextAreaWithOverflow(
                ctx = textCtx,
                text = "Hello",
                bounds = Rect(0, 0, 100, 0)
            )
        ).toEqual("")
        expect(
            CanvasTextLayoutHelper.fillTextAreaWithOverflow(
                ctx = textCtx,
                text = "  leading   spaces  \n*italic* **adjacent** *end*",
                bounds = Rect(0, 0, 120, 80),
                fontSizePx = 14f
            )
        ).toEqual("")
        expect(
            CanvasTextLayoutHelper.fillTextAreaWithOverflow(
                ctx = textCtx,
                text = "SupercalifragilisticexpialidociousWord",
                bounds = Rect(0, 0, 30, 60),
                fontSizePx = 20f
            )
        ).toEqual("")
        textBuf.dispose()

        // PrintableCanvasDocument uncovered branches
        val doc = PrintableCanvasDocument(pageWidthPx = 160, pageHeightPx = 120)
        expect(doc.onPrintRequested).toBeNull()
        doc.printDocument()
        expect(doc.printCount).toBe(1)
        val noProgressPages = doc.createOverflowTextPages(
            initialOverflowText = "Unrenderable",
            textBounds = Rect(0, 0, 100, 5),
            fontSizePx = 36f
        )
        expect(noProgressPages.size).toBe(1)
        val sparseGridPages = doc.renderMultiUpGrid(
            items = listOf("OnlyOneItem"),
            columns = 2,
            rows = 2
        ) { _, _, _ -> null }
        expect(sparseGridPages.size).toBe(1)
        doc.dispose()

        // SystemScrollCanvas2DNativeImpl uncovered branches
        val sysNative = SystemScrollCanvas2DNativeImpl(80, 60, 240, 180)
        expect(sysNative.nativeWidget).toEqual("system-scroll-canvas-2d")
        expect(sysNative.getPreferredSize()).toBeNull()
        expect(sysNative.getAttributesSnapshot().isEmpty()).toBe(true)

        val pe = PointerEvent(x = 4f, y = 5f)
        val we = WheelEvent(x = 4f, y = 5f, deltaX = 2f, deltaY = 3f)
        val ke = KeyEvent(key = "A")

        // No listeners set -> all dispatch methods return false
        expect(sysNative.dispatchClick()).toBe(false)
        expect(sysNative.dispatchDoubleClick()).toBe(false)
        expect(sysNative.dispatchContextMenu(pe)).toBe(false)
        expect(sysNative.dispatchPointerDown(pe)).toBe(false)
        expect(sysNative.dispatchPointerMove(pe)).toBe(false)
        expect(sysNative.dispatchPointerUp(pe)).toBe(false)
        expect(sysNative.dispatchPointerEnter(pe)).toBe(false)
        expect(sysNative.dispatchPointerLeave(pe)).toBe(false)
        expect(sysNative.dispatchWheel(we)).toBe(false)
        expect(sysNative.dispatchKeyDown(ke)).toBe(false)
        expect(sysNative.dispatchKeyUp(ke)).toBe(false)

        sysNative.setOnClick {}
        sysNative.setOnDoubleClick {}
        sysNative.setOnContextMenu {}
        sysNative.setOnPointerDown {}
        sysNative.setOnPointerMove {}
        sysNative.setOnPointerUp {}
        sysNative.setOnPointerEnter {}
        sysNative.setOnPointerLeave {}
        sysNative.setOnWheel {}
        sysNative.setOnKeyDown {}
        sysNative.setOnKeyUp {}

        // Disabled -> all return false
        sysNative.setEnabled(false)
        expect(sysNative.dispatchDoubleClick()).toBe(false)
        expect(sysNative.dispatchContextMenu(pe)).toBe(false)
        expect(sysNative.dispatchPointerDown(pe)).toBe(false)
        expect(sysNative.dispatchPointerMove(pe)).toBe(false)
        expect(sysNative.dispatchPointerUp(pe)).toBe(false)
        expect(sysNative.dispatchPointerEnter(pe)).toBe(false)
        expect(sysNative.dispatchPointerLeave(pe)).toBe(false)
        expect(sysNative.dispatchWheel(we)).toBe(false)
        expect(sysNative.dispatchKeyDown(ke)).toBe(false)
        expect(sysNative.dispatchKeyUp(ke)).toBe(false)

        // Enabled + passThrough -> pointer/click/wheel return false, key events return true
        sysNative.setEnabled(true)
        sysNative.setPointerEventsPassThrough(true)
        expect(sysNative.dispatchClick()).toBe(false)
        expect(sysNative.dispatchDoubleClick()).toBe(false)
        expect(sysNative.dispatchContextMenu(pe)).toBe(false)
        expect(sysNative.dispatchPointerMove(pe)).toBe(false)
        expect(sysNative.dispatchPointerUp(pe)).toBe(false)
        expect(sysNative.dispatchPointerEnter(pe)).toBe(false)
        expect(sysNative.dispatchPointerLeave(pe)).toBe(false)
        expect(sysNative.dispatchWheel(we)).toBe(false)
        expect(sysNative.dispatchKeyDown(ke)).toBe(true)
        expect(sysNative.dispatchKeyUp(ke)).toBe(true)

        // VBlank inactive + single render
        sysNative.setVBlankLoopActive(false) {}
        sysNative.requestSingleRender()

        // Scroll clamping & no-op scroll positions
        sysNative.setScrollPosition(0, 0)
        sysNative.setScrollPosition(40, 0)
        sysNative.setScrollPosition(40, 30)
        sysNative.setScrollableContentSize(80, 60)
        expect(sysNative.getScrollX()).toBe(0)
        expect(sysNative.getScrollY()).toBe(0)
        sysNative.setViewportSize(80, 60)

        // ComputedStyle edge branches
        sysNative.applyComputedStyle(ComputedStyle(display = CssDisplay.NONE))
        expect(sysNative.isVisible()).toBe(false)
        sysNative.applyComputedStyle(ComputedStyle(visibility = CssVisibility.VISIBLE))
        expect(sysNative.isVisible()).toBe(true)
        sysNative.applyComputedStyle(ComputedStyle(visibility = CssVisibility.COLLAPSE))
        expect(sysNative.isVisible()).toBe(false)
        sysNative.applyComputedStyle(ComputedStyle(width = CssLength.px(100)))
        expect(sysNative.getSurfaceWidth()).toBe(100)
        expect(sysNative.getSurfaceHeight()).toBe(60)
        sysNative.applyComputedStyle(ComputedStyle(height = CssLength.px(70)))
        expect(sysNative.getSurfaceWidth()).toBe(100)
        expect(sysNative.getSurfaceHeight()).toBe(70)
        sysNative.applyComputedStyle(ComputedStyle(width = CssLength.px(100), height = CssLength.px(70)))
        sysNative.applyComputedStyle(ComputedStyle(width = CssLength.px(0), height = CssLength.AUTO))
        expect(sysNative.getLastComputedStyle()).toBeNotNull()

        sysNative.dispose()
        sysNative.setViewportSize(50, 50)
        expect(sysNative.dispatchDoubleClick()).toBe(false)
        expect(sysNative.dispatchContextMenu(pe)).toBe(false)
        expect(sysNative.dispatchPointerDown(pe)).toBe(false)
        expect(sysNative.dispatchPointerMove(pe)).toBe(false)
        expect(sysNative.dispatchPointerUp(pe)).toBe(false)
        expect(sysNative.dispatchPointerEnter(pe)).toBe(false)
        expect(sysNative.dispatchPointerLeave(pe)).toBe(false)
        expect(sysNative.dispatchWheel(we)).toBe(false)
        expect(sysNative.dispatchKeyUp(ke)).toBe(false)

        // ScrollCanvas2D uncovered branches
        val sc = ScrollCanvas2D(viewportWidth = 80, viewportHeight = 60, contentWidth = 80, contentHeight = 60)
        expect(sc.doubleBuffer).toBe(true)
        expect(sc.bottomScrollBar.isEnabled).toBe(false)
        expect(sc.rightScrollBar.isEnabled).toBe(false)

        val vpListener: (Int, Int) -> Unit = { _, _ -> }
        val vpReg1 = sc.addViewportSizeListener(vpListener)
        val vpReg2 = sc.addViewportSizeListener(vpListener)
        vpReg1.dispose()
        vpReg2.dispose()

        // No-op content & viewport resize
        sc.setContentSize(80, 60)
        sc.setViewportSize(80, 60)
        sc.scrollTo(0, 0)

        // Content & viewport clamping
        sc.setContentSize(200, 160)
        sc.scrollTo(120, 100)
        expect(sc.scrollX).toBe(120)
        expect(sc.scrollY).toBe(100)
        sc.setContentSize(80, 160)
        expect(sc.scrollX).toBe(0)
        expect(sc.scrollY).toBe(100)
        sc.setContentSize(80, 60)
        expect(sc.scrollY).toBe(0)

        sc.setContentSize(200, 160)
        sc.scrollTo(100, 90)
        sc.setViewportSize(120, 60)
        expect(sc.scrollX).toBe(80)
        sc.setViewportSize(120, 100)
        expect(sc.scrollY).toBe(60)
        sc.scrollTo(80, 65)
        expect(sc.scrollY).toBe(60)

        // Wheel handlers & shiftKey with non-zero deltaX
        sc.onWheel?.invoke(WheelEvent(0f, 0f, -10f, 0f))
        sc.viewportCanvas.onWheel?.invoke(WheelEvent(0f, 0f, 0f, -10f))
        sc.handleWheelEvent(WheelEvent(0f, 0f, 5f, 5f, shiftKey = true))

        // Attached native context & scroll listener clamping/dedup
        val attached = SystemScrollCanvas2DNativeImpl(120, 100, 200, 160)
        sc.attachScrollNativeImpl(attached)
        expect(sc.getContext().width).toBe(120)
        attached.setScrollPosition(sc.scrollX, sc.scrollY)
        attached.setScrollPosition(sc.scrollX, (sc.scrollY - 5).coerceAtLeast(0))
        attached.dispose()
        sc.dispose()

        // ScrollCanvas2D.createNativeImpl extension-provided path
        val swingFactory = SwingNativeFactory()
        val extScrollNative = SystemScrollCanvas2DNativeImpl(40, 30, 100, 80)
        val scrollFactory = Wave11ExtensionOverrideFactory(swingFactory) { comp ->
            if (comp is ScrollCanvas2D) extScrollNative else null
        }
        val extScrollCanvas = object : ScrollCanvas2D(40, 30, 100, 80) {
            override fun resolveActiveFactory(): NativeFactory = scrollFactory
        }
        val createdImpl = extScrollCanvas.ensureNativeImpl()
        expect(createdImpl).toBe(extScrollNative)
        extScrollCanvas.dispose()
    }
}

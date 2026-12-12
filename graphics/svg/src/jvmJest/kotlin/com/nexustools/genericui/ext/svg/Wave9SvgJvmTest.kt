package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.svg.system.SystemSvgNativeImpl
import com.nexustools.genericui.ext.svg.system.SystemSvgProvider
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.lang.reflect.Proxy

private class Wave9FakeImageNativeImpl : ImageNativeImpl<String> {
    override val nativeWidget: String = "w9-img"
    override val componentClassPrefix: String = "img-fluid"
    override var isDisposed: Boolean = false
    var lastBuffer: ImageBuffer? = null
    private var fit = ObjectFit.CONTAIN
    private var cls = ""
    private var vis = true
    private var en = true
    private var tip: String? = null
    override fun setSourceUrl(url: String?) {}
    override fun getSourceUrl(): String? = null
    override fun setImageBuffer(buffer: ImageBuffer?) { lastBuffer = buffer }
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { this.fit = fit }
    override fun getObjectFit(): ObjectFit = fit
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) { cls = "$cls $className".trim() }
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) { vis = visible }
    override fun isVisible(): Boolean = vis
    override fun setEnabled(enabled: Boolean) { en = enabled }
    override fun isEnabled(): Boolean = en
    override fun setTooltipText(tooltip: String?) { tip = tooltip }
    override fun getTooltipText(): String? = tip
    override fun getBounds(): Rect = Rect.ZERO
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerLeave(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() { isDisposed = true }
}

private class Wave9MinimalSvgNativeImpl : SvgNativeImpl<String> {
    override val nativeWidget: String = "w9-svg"
    override val componentClassPrefix: String = "svg"
    override var isDisposed: Boolean = false
    private var cls = ""
    private var vis = true
    private var en = true
    private var tip: String? = null
    override fun syncSvgScene(svg: Svg) {}
    override fun invalidateSvgScene() {}
    override fun setClass(className: String) { cls = className }
    override fun getClass(): String = cls
    override fun addClass(className: String) { cls = "$cls $className".trim() }
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) { vis = visible }
    override fun isVisible(): Boolean = vis
    override fun setEnabled(enabled: Boolean) { en = enabled }
    override fun isEnabled(): Boolean = en
    override fun setTooltipText(tooltip: String?) { tip = tooltip }
    override fun getTooltipText(): String? = tip
    override fun getBounds(): Rect = Rect.ZERO
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerLeave(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() { isDisposed = true }
}

private fun w9ProxyFactory(img: Wave9FakeImageNativeImpl): NativeFactory = Proxy.newProxyInstance(
    NativeFactory::class.java.classLoader,
    arrayOf(NativeFactory::class.java)
) { _, method, _ ->
    when (method.name) {
        "getBackendTarget" -> BackendTarget.Swing
        "getBackendName" -> "Wave9Swing"
        "getIsStyleSheetEngineEnabled" -> false
        "getIgnoresAestheticStylesOnStandardComponents" -> false
        "createImage" -> img
        else -> when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            else -> null
        }
    }
} as NativeFactory

@JestSuite
val wave9SvgJvmSuite: JestSuiteNode = jestSuite("Wave9SvgJvmTest") {

    afterEach {
        SvgExtension.resetProviderForTests()
    }

    it("covers SvgNativeImpl.DefaultImpls and SystemSvgNativeImpl bounds/style/sync resize branches") {
        val minSvg: SvgNativeImpl<String> = Wave9MinimalSvgNativeImpl()
        expect(minSvg.hitTestViewport(5f, 5f)).toBeNull()

        SystemSvgProvider.install()
        val fakeImg = Wave9FakeImageNativeImpl()
        val factory = w9ProxyFactory(fakeImg)
        val svg = Svg(viewBox = SvgViewBox(0f, 0f, 40f, 40f), svgWidth = 40f, svgHeight = 40f).apply {
            addChild(SvgRect(0f, 0f, 20f, 20f).apply { fill = SvgPaint.SolidColor(RgbaColor.RED) })
        }
        val impl = SystemSvgNativeImpl(svg, factory)
        impl.setBounds(0, 0, 60, 60)
        expect(fakeImg.lastBuffer?.width).toEqual(60)
        impl.applyComponentStyle(ComponentStyle().apply {
            width = CssLength.px(80)
            height = CssLength.px(80)
        })
        impl.syncSvgScene(svg)
        impl.dispose()
    }
}

package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.svg.system.SystemSvgNativeImpl
import com.nexustools.genericui.ext.svg.system.SystemSvgProvider
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.nativeimpl.content.ImageNativeImpl
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import java.lang.reflect.Proxy

private class CoverageFakeImageNativeImpl : ImageNativeImpl<String> {
    override val nativeWidget: String = "cov-image-widget"
    override val componentClassPrefix: String = "img-cov"
    override var isDisposed: Boolean = false

    var lastBuffer: ImageBuffer? = null
    var objectFitVal: ObjectFit = ObjectFit.CONTAIN
    var boundsVal: Rect = Rect.ZERO
    var onClickCb: (() -> Unit)? = null
    var onDoubleClickCb: (() -> Unit)? = null
    var onContextMenuCb: ((PointerEvent) -> Unit)? = null
    var onMoveCb: ((PointerEvent) -> Unit)? = null
    var onDownCb: ((PointerEvent) -> Unit)? = null
    var onUpCb: ((PointerEvent) -> Unit)? = null
    var onEnterCb: ((PointerEvent) -> Unit)? = null
    var onLeaveCb: ((PointerEvent) -> Unit)? = null
    var onWheelCb: ((WheelEvent) -> Unit)? = null
    var onKeyDownCb: ((KeyEvent) -> Unit)? = null
    var onKeyUpCb: ((KeyEvent) -> Unit)? = null

    private val clsSet = linkedSetOf<String>()
    private var visible = true
    private var enabled = true
    private var tooltip: String? = null
    private var hovered = false
    private var focused = false
    private var focusable = false
    private var activePressed = false
    val attrs = linkedMapOf<String, String?>()
    var batchDepth = 0
    var computedStyleCalls = 0
    var componentStyleCalls = 0
    var bootstrapCalls = 0
    var configuredTransitions: List<CssTransitionSpec> = emptyList()
    var framePresentListener: ((Long, Double?) -> Unit)? = null

    override fun setSourceUrl(url: String?) {}
    override fun getSourceUrl(): String? = null
    override fun setImageBuffer(buffer: ImageBuffer?) { lastBuffer = buffer }
    override fun setFallbackText(fallback: String?) {}
    override fun setObjectFit(fit: ObjectFit) { objectFitVal = fit }
    override fun getObjectFit(): ObjectFit = objectFitVal

    override fun setClass(className: String) {
        clsSet.clear()
        className.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { clsSet.add(it) }
    }
    override fun getClass(): String = clsSet.joinToString(" ")
    override fun getClasses(): Set<String> = clsSet.toSet()
    override fun addClass(className: String) { clsSet.add(className) }
    override fun removeClass(className: String) { clsSet.remove(className) }
    override fun hasClass(className: String): Boolean = className in clsSet
    override fun setVisible(visible: Boolean) { this.visible = visible }
    override fun isVisible(): Boolean = visible
    override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
    override fun isEnabled(): Boolean = enabled
    override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
    override fun getTooltipText(): String? = tooltip
    override fun setAttribute(name: String, value: String?) { attrs[name] = value }
    override fun getBounds(): Rect = boundsVal
    override fun applyComputedStyle(style: ComputedStyle) { computedStyleCalls++ }
    override fun applyComponentStyle(style: ComponentStyle) { componentStyleCalls++ }
    override fun applyComponentBootstrap(bootstrap: ComponentBootstrap) { bootstrapCalls++ }
    override fun beginBatchAttach() { batchDepth++ }
    override fun endBatchAttach() { batchDepth-- }
    override fun setHoveredState(hovered: Boolean) { this.hovered = hovered }
    override fun isHoveredState(): Boolean = hovered
    override fun setFocusedState(focused: Boolean) { this.focused = focused }
    override fun isFocusedState(): Boolean = focused
    override fun setFocusable(focusable: Boolean) { this.focusable = focusable }
    override fun isFocusable(): Boolean = focusable
    override fun setActivePressedState(active: Boolean) { this.activePressed = active }
    override fun isActivePressedState(): Boolean = activePressed
    override fun supportsNativeTransitions(): Boolean = true
    override fun configureNativeTransitions(specs: List<CssTransitionSpec>) { configuredTransitions = specs }
    override fun runNativeTransition(
        property: String,
        fromValue: String?,
        toValue: String,
        spec: CssTransitionSpec,
        onComplete: () -> Unit
    ): Boolean {
        onComplete()
        return true
    }
    override fun scheduleDelayed(delayMs: Int, action: () -> Unit): Boolean {
        action()
        return true
    }
    override fun setOnBeforeTargetFramePresent(listener: ((Long, Double?) -> Unit)?) {
        framePresentListener = listener
    }

    override fun setOnClick(listener: (() -> Unit)?) { onClickCb = listener }
    override fun setOnDoubleClick(listener: (() -> Unit)?) { onDoubleClickCb = listener }
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) { onContextMenuCb = listener }
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) { onDownCb = listener }
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) { onMoveCb = listener }
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) { onUpCb = listener }
    override fun setOnPointerEnter(listener: ((PointerEvent) -> Unit)?) { onEnterCb = listener }
    override fun setOnPointerLeave(listener: ((PointerEvent) -> Unit)?) { onLeaveCb = listener }
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) { onWheelCb = listener }
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) { onKeyDownCb = listener }
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) { onKeyUpCb = listener }
    override fun dispose() { isDisposed = true }
}

private fun makeCovFactory(fakeImage: CoverageFakeImageNativeImpl): NativeFactory = Proxy.newProxyInstance(
    NativeFactory::class.java.classLoader,
    arrayOf(NativeFactory::class.java)
) { _, method, _ ->
    when (method.name) {
        "getBackendTarget" -> BackendTarget.Swing
        "getBackendName" -> "CovSwing"
        "getIsStyleSheetEngineEnabled" -> false
        "getIgnoresAestheticStylesOnStandardComponents" -> false
        "createImage" -> fakeImage
        "createExtensionNativeImpl" -> null
        "toString" -> "CovProxyFactory"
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
val systemSvgNativeImplCoverageSuite: JestSuiteNode = jestSuite("SystemSvgNativeImplCoverageTest") {
    afterEach {
        SvgExtension.resetProviderForTests()
    }

    it("covers SvgExtension registration and SystemSvgNativeImpl forwarding, bounds, pointer, and dispose") {
        SvgExtension.resetProviderForTests()
        expect(SvgExtension.hasRegisteredProvider()).toBe(false)
        val fakeImage = CoverageFakeImageNativeImpl()
        val factory = makeCovFactory(fakeImage)

        val svg = Svg(viewBox = SvgViewBox(0f, 0f, 100f, 100f), svgWidth = 80f, svgHeight = 80f)
        var clickCount = 0
        val rect = SvgRect(10f, 10f, 60f, 60f).apply {
            fill = SvgPaint.SolidColor(RgbaColor.RED)
            onClick = { clickCount++ }
        }
        svg.addChild(rect)

        val nativeImpl = SvgExtension.createSvgNative(svg, factory) as SystemSvgNativeImpl
        expect(SvgExtension.hasRegisteredProvider()).toBe(true)
        expect(nativeImpl.nativeWidget).toEqual("cov-image-widget")
        expect(nativeImpl.componentClassPrefix).toEqual("img-cov")
        expect(nativeImpl.renderedBuffer).toBeNull()

        // syncSvgScene triggers initial render
        nativeImpl.syncSvgScene(svg)
        expect(nativeImpl.renderedBuffer).toBeNotNull()
        expect(nativeImpl.renderedBuffer?.width).toEqual(80)

        // Delegate bounds fallback when currentBounds is ZERO
        fakeImage.boundsVal = Rect(0, 0, 120, 120)
        expect(nativeImpl.getBounds()).toEqual(Rect(0, 0, 120, 120))
        nativeImpl.syncSvgScene(svg)
        expect(nativeImpl.renderedBuffer?.width).toEqual(120)

        fakeImage.boundsVal = Rect.ZERO
        nativeImpl.setBounds(Rect(5, 5, 90, 90))
        expect(nativeImpl.getBounds()).toEqual(Rect(5, 5, 90, 90))
        expect(nativeImpl.measureIntrinsicSize(60, 60)).toEqual(Size(60, 60))

        // Class, visibility, enabled, tooltip, attribute forwarding
        nativeImpl.setClass("c1 c2")
        expect(nativeImpl.getClass()).toEqual("c1 c2")
        expect(nativeImpl.getClasses()).toEqual(setOf("c1", "c2"))
        nativeImpl.addClass("c3")
        expect(nativeImpl.hasClass("c3")).toBe(true)
        nativeImpl.removeClass("c2")
        expect(nativeImpl.hasClass("c2")).toBe(false)

        nativeImpl.setVisible(false)
        expect(nativeImpl.isVisible()).toBe(false)
        nativeImpl.setEnabled(false)
        expect(nativeImpl.isEnabled()).toBe(false)
        nativeImpl.setTooltipText("svg-tip")
        expect(nativeImpl.getTooltipText()).toEqual("svg-tip")
        nativeImpl.setAttribute("aria-label", "logo")
        expect(fakeImage.attrs["aria-label"]).toEqual("logo")

        // Style, bootstrap, batch, state, transition, timer forwarding
        nativeImpl.applyComputedStyle(ComputedStyle())
        expect(fakeImage.computedStyleCalls).toEqual(1)
        val style = ComponentStyle().apply { width = CssLength(110f, CssUnit.PX) }
        nativeImpl.applyComponentStyle(style)
        expect(fakeImage.componentStyleCalls).toEqual(1)
        nativeImpl.applyComponentBootstrap(ComponentBootstrap().apply { type = BootstrapType.PRIMARY })
        expect(fakeImage.bootstrapCalls).toEqual(1)

        nativeImpl.beginBatchAttach()
        nativeImpl.endBatchAttach()
        expect(fakeImage.batchDepth).toEqual(0)

        nativeImpl.setHoveredState(true)
        expect(nativeImpl.isHoveredState()).toBe(true)
        nativeImpl.setFocusedState(true)
        expect(nativeImpl.isFocusedState()).toBe(true)
        nativeImpl.setFocusable(true)
        expect(nativeImpl.isFocusable()).toBe(true)
        nativeImpl.setActivePressedState(true)
        expect(nativeImpl.isActivePressedState()).toBe(true)

        expect(nativeImpl.supportsNativeTransitions()).toBe(true)
        val spec = CssTransitionSpec(CssTransitionProperty.All, CssLength(50f, CssUnit.MS))
        nativeImpl.configureNativeTransitions(listOf(spec))
        expect(fakeImage.configuredTransitions.size).toEqual(1)
        var transitioned = false
        expect(nativeImpl.runNativeTransition("opacity", "0", "1", spec) { transitioned = true }).toBe(true)
        expect(transitioned).toBe(true)
        var delayed = false
        expect(nativeImpl.scheduleDelayed(10) { delayed = true }).toBe(true)
        expect(delayed).toBe(true)
        nativeImpl.setOnBeforeTargetFramePresent { _, _ -> }
        expect(fakeImage.framePresentListener).toBeNotNull()

        // Event forwarding + delegate callbacks (down, up, leave, click with & without last pointer)
        var compDown = 0; var compMove = 0; var compUp = 0; var compLeave = 0; var compClick = 0
        nativeImpl.setOnPointerDown { compDown++ }
        nativeImpl.setOnPointerMove { compMove++ }
        nativeImpl.setOnPointerUp { compUp++ }
        nativeImpl.setOnPointerLeave { compLeave++ }
        nativeImpl.setOnClick { compClick++ }
        nativeImpl.setOnDoubleClick {}
        nativeImpl.setOnContextMenu {}
        nativeImpl.setOnPointerEnter {}
        nativeImpl.setOnWheel {}
        nativeImpl.setOnKeyDown {}
        nativeImpl.setOnKeyUp {}

        fakeImage.onDownCb?.invoke(PointerEvent(30f, 30f, button = 0))
        fakeImage.onUpCb?.invoke(PointerEvent(30f, 30f, button = 0))
        fakeImage.onClickCb?.invoke()
        fakeImage.onLeaveCb?.invoke(PointerEvent(30f, 30f, button = 0))
        fakeImage.onClickCb?.invoke() // without last pointer
        expect(compDown).toEqual(1)
        expect(compUp).toEqual(1)
        expect(compLeave).toEqual(1)
        expect(compClick).toEqual(2)

        nativeImpl.simulatePointerMove(PointerEvent(35f, 35f, button = 0))
        nativeImpl.simulatePointerClick(35f, 35f)
        expect(clickCount >= 2).toBe(true)

        // Dispose idempotency and post-dispose guards
        nativeImpl.dispose()
        nativeImpl.dispose()
        expect(nativeImpl.isDisposed).toBe(true)
        expect(nativeImpl.renderNow()).toBeNull()
        nativeImpl.syncSvgScene(svg)
        nativeImpl.invalidateSvgScene()
        nativeImpl.applyComponentStyle(style)
    }
}

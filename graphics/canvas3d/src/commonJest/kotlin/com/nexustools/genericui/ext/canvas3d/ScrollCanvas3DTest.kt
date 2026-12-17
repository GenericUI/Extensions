package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.core.FramePresentTarget
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val scrollCanvas3DSuite: JestSuiteNode = jestSuite("ScrollCanvas3DTest") {
    beforeEach {

        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.OPENGL_ES,
            GpuBackendSupport(
                backend = GpuBackendType.OPENGL_ES,
                hardwareAvailable = true,
                softwareAvailable = true
            )
        )
        Canvas3DRegistry.overrideSupportForTesting(
            GpuBackendType.VULKAN,
            GpuBackendSupport(
                backend = GpuBackendType.VULKAN,
                hardwareAvailable = true,
                softwareAvailable = true
            )
        )

    }

    afterEach {

        Canvas3DRegistry.resetForTesting()

    }


    it("testScrollCanvas3DViewportOnlySwapchainAndSystemScrollbars", timeoutMs = 15_000L) {

        val scrollGl = ScrollCanvas3D(
            viewportWidth = 640,
            viewportHeight = 480,
            contentWidth = 4096,
            contentHeight = 3072,
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED
        )

        // The physical 3D canvas swapchain is strictly viewport-sized (640x480), NOT 4096x3072!
        expect(scrollGl.viewportWidth).toEqual(640)
        expect(scrollGl.viewportHeight).toEqual(480)
        expect(scrollGl.contentWidth).toEqual(4096)
        expect(scrollGl.contentHeight).toEqual(3072)
        expect(scrollGl.viewportCanvas.style.width).toEqual(CssLength.px(640))
        expect(scrollGl.viewportCanvas.style.height).toEqual(CssLength.px(480))
        expect(scrollGl.maxScrollX).toEqual(3456)
        expect(scrollGl.maxScrollY).toEqual(2592)

        // On System targets, ScrollCanvas3D contains the viewport 3D canvas + right & bottom scrollbar components
        expect(scrollGl.children.size).toEqual(3)
        expect(scrollGl.children[0] === scrollGl.viewportCanvas).toBe(true)
        expect(scrollGl.children[1] === scrollGl.rightScrollBar).toBe(true)
        expect(scrollGl.children[2] === scrollGl.bottomScrollBar).toBe(true)
        expect(scrollGl.rightScrollBar.hasClass("scroll-canvas-scrollbar-right")).toBe(true)
        expect(scrollGl.bottomScrollBar.hasClass("scroll-canvas-scrollbar-bottom")).toBe(true)

        var lastGlScrollX = -1
        var lastGlScrollY = -1
        var glRenderCount = 0
        scrollGl.onScroll { sx, sy, vw, vh, cw, ch ->
            lastGlScrollX = sx
            lastGlScrollY = sy
            expect(vw).toEqual(640)
            expect(vh).toEqual(480)
            expect(cw).toEqual(4096)
            expect(ch).toEqual(3072)
            val gl = (scrollGl.resolveGLContext()).also { expect(it).toBeNotNull() }!!
            gl.viewport(0, 0, vw, vh)
            gl.clear(setOf(GLClearBuffer.COLOR))
            glRenderCount++
        }

        scrollGl.scrollTo(500, 700)
        expect(scrollGl.scrollX).toEqual(500)
        expect(scrollGl.scrollY).toEqual(700)
        expect(lastGlScrollX).toEqual(500)
        expect(lastGlScrollY).toEqual(700)
        expect(scrollGl.bottomScrollBar.value).toEqual(500.0)
        expect(scrollGl.rightScrollBar.value).toEqual(700.0)
        expect(glRenderCount).toEqual(1)

        // Move right & bottom scrollbars
        scrollGl.rightScrollBar.onValueChanged?.invoke(1200.0)
        scrollGl.bottomScrollBar.onValueChanged?.invoke(1600.0)
        expect(scrollGl.scrollX).toEqual(1600)
        expect(scrollGl.scrollY).toEqual(1200)
        expect(glRenderCount).toEqual(3)

        // Wheel event on 3D canvas
        scrollGl.handleWheelEvent(WheelEvent(x = 50f, y = 50f, deltaX = -100f, deltaY = 80f))
        expect(scrollGl.scrollX).toEqual(1500)
        expect(scrollGl.scrollY).toEqual(1280)
        expect(glRenderCount).toEqual(4)

        // Verify Vulkan ScrollCanvas3D as well
        val scrollVk = ScrollCanvas3D(
            viewportWidth = 800,
            viewportHeight = 600,
            contentWidth = 3200,
            contentHeight = 2400,
            backend = GpuBackendType.VULKAN,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED
        )
        expect(scrollVk.children[0] === scrollVk.viewportCanvas).toBe(true)
        expect(scrollVk.children[1] === scrollVk.rightScrollBar).toBe(true)
        expect(scrollVk.children[2] === scrollVk.bottomScrollBar).toBe(true)
        expect(scrollVk.resolveVKContext()).toBeNotNull()
        expect(scrollVk.resolveRenderingContext() is VKContext).toBe(true)
        expect(scrollGl.resolveRenderingContext() is GLContext).toBe(true)

    }


    it("testCanvas3DAndScrollCanvas3DViewportAndIntrinsicProviders", timeoutMs = 15_000L) {

        val glCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = 800,
            height = 600
        )
        val glViewport: ViewportSurfaceProvider = glCanvas
        val glIntrinsic: IntrinsicSizeProvider = glCanvas
        expect(glViewport.viewportExcludesScrollbars).toBe(false)
        expect(glViewport.viewportWidth).toEqual(800)
        expect(glViewport.viewportHeight).toEqual(600)
        expect(glIntrinsic.intrinsicWidth).toEqual(800)
        expect(glIntrinsic.intrinsicHeight).toEqual(600)

        val glResizes = mutableListOf<Pair<Int, Int>>()
        val glSub = glViewport.addViewportSizeListener { w, h -> glResizes.add(w to h) }
        glCanvas.syncSurfaceSize(640, 480)
        expect(glViewport.viewportWidth).toEqual(640)
        expect(glViewport.viewportHeight).toEqual(480)
        expect(glResizes).toEqual(listOf(640 to 480))
        glSub.dispose()

        val scrollGl = ScrollCanvas3D(
            viewportWidth = 640,
            viewportHeight = 480,
            contentWidth = 2560,
            contentHeight = 1920,
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED
        )
        val scrollViewport: ViewportSurfaceProvider = scrollGl
        val scrollIntrinsic: IntrinsicSizeProvider = scrollGl
        val scrollFrameTarget: FramePresentTarget = scrollGl
        expect(scrollViewport.viewportExcludesScrollbars).toBe(true)
        expect(scrollViewport.viewportWidth).toEqual(640)
        expect(scrollViewport.viewportHeight).toEqual(480)
        expect(scrollIntrinsic.intrinsicWidth).toEqual(640)
        expect(scrollIntrinsic.intrinsicHeight).toEqual(480)
        expect(scrollFrameTarget.presentedFrameCount).toEqual(0L)

        var presentedCount = 0
        val presentListener: (Long, Double) -> Unit = { _, _ -> presentedCount++ }
        scrollFrameTarget.addBeforeFramePresentListener(presentListener)
        scrollGl.viewportCanvas.notifyBeforeFramePresent(3L, 50.0)
        expect(presentedCount).toEqual(1)
        expect(scrollFrameTarget.presentedFrameCount).toEqual(3L)
        scrollFrameTarget.removeBeforeFramePresentListener(presentListener)

        val scrollResizes = mutableListOf<Pair<Int, Int>>()
        val scrollSub = scrollViewport.addViewportSizeListener { w, h -> scrollResizes.add(w to h) }
        scrollGl.setViewportSize(960, 540)
        expect(scrollViewport.viewportWidth).toEqual(960)
        expect(scrollViewport.viewportHeight).toEqual(540)
        expect(scrollResizes).toEqual(listOf(960 to 540))

        scrollGl.setContentSize(3000, 2000)
        scrollGl.scrollTo(120, 140)
        scrollGl.scrollBy(30, 60)
        expect(scrollGl.scrollX).toEqual(150)
        expect(scrollGl.scrollY).toEqual(200)
        scrollSub.dispose()
        scrollGl.setViewportSize(800, 600)
        expect(scrollResizes.size).toEqual(1)
        scrollGl.dispose()

    }

    it("testSystemScrollCanvas3DNativeImplAttributesStylesListenersAndDispose", timeoutMs = 15_000L) {
        val nativeGl = SystemScrollCanvas3DNativeImpl(
            initialViewportWidth = 320,
            initialViewportHeight = 240,
            initialContentWidth = 1280,
            initialContentHeight = 960,
            backend = GpuBackendType.OPENGL_ES
        )
        expect(nativeGl.isWebScrollContainer).toBe(false)
        expect(nativeGl.getBounds()).toEqual(Rect(0, 0, 320, 240))
        expect(nativeGl.getDevicePixelRatio()).toEqual(1.0f)

        // CSS class manipulation
        nativeGl.setClass("base-3d")
        nativeGl.addClass("extra")
        expect(nativeGl.hasClass("extra")).toBe(true)
        nativeGl.removeClass("extra")
        expect(nativeGl.hasClass("extra")).toBe(false)

        // Attributes
        nativeGl.setAttribute("data-scene", "main")
        nativeGl.setAttribute("aria-label", "3D Viewport")
        expect(nativeGl.getAttribute("data-scene")).toEqual("main")
        expect(nativeGl.getAttributesSnapshot().size).toEqual(2)
        nativeGl.setAttribute("data-scene", null)
        expect(nativeGl.getAttribute("data-scene")).toBeNull()

        // ComputedStyle application
        nativeGl.applyComputedStyle(
            ComputedStyle(
                opacity = 0.65f,
                visibility = CssVisibility.HIDDEN,
                pointerEvents = CssPointerEvents.NONE,
                width = CssLength.px(400),
                height = CssLength.px(300)
            )
        )
        expect(nativeGl.getOpacity()).toEqual(0.65f)
        expect(nativeGl.isVisible()).toBe(false)
        expect(nativeGl.isPointerEventsPassThrough()).toBe(true)
        expect(nativeGl.getSurfaceWidth()).toEqual(400)
        expect(nativeGl.getSurfaceHeight()).toEqual(300)
        expect(nativeGl.getPreferredSize()).toEqual(Size(400, 300))

        // Pointer events are blocked when passThrough is true, key events still dispatch when enabled
        var clicks = 0
        var dblClicks = 0
        var ctxMenus = 0
        var downs = 0
        var moves = 0
        var ups = 0
        var enters = 0
        var leaves = 0
        var wheels = 0
        var keyDowns = 0
        var keyUps = 0
        nativeGl.setOnClick { clicks++ }
        nativeGl.setOnDoubleClick { dblClicks++ }
        nativeGl.setOnContextMenu { ctxMenus++ }
        nativeGl.setOnPointerDown { downs++ }
        nativeGl.setOnPointerMove { moves++ }
        nativeGl.setOnPointerUp { ups++ }
        nativeGl.setOnPointerEnter { enters++ }
        nativeGl.setOnPointerLeave { leaves++ }
        nativeGl.setOnWheel { wheels++ }
        nativeGl.setOnKeyDown { keyDowns++ }
        nativeGl.setOnKeyUp { keyUps++ }

        expect(nativeGl.dispatchClick()).toBe(false)
        expect(nativeGl.dispatchPointerDown(PointerEvent(x = 1f, y = 2f))).toBe(false)
        expect(nativeGl.dispatchKeyDown(KeyEvent(key = "A"))).toBe(true)
        expect(keyDowns).toEqual(1)

        // Re-enable visibility & pointer events via ComputedStyle
        nativeGl.applyComputedStyle(
            ComputedStyle(
                visibility = CssVisibility.VISIBLE,
                display = CssDisplay.BLOCK,
                pointerEvents = CssPointerEvents.AUTO
            )
        )
        expect(nativeGl.isVisible()).toBe(true)
        expect(nativeGl.isPointerEventsPassThrough()).toBe(false)

        expect(nativeGl.dispatchClick()).toBe(true)
        expect(nativeGl.dispatchDoubleClick()).toBe(true)
        expect(nativeGl.dispatchContextMenu(PointerEvent(x = 5f, y = 6f))).toBe(true)
        expect(nativeGl.dispatchPointerDown(PointerEvent(x = 5f, y = 6f))).toBe(true)
        expect(nativeGl.dispatchPointerMove(PointerEvent(x = 7f, y = 8f))).toBe(true)
        expect(nativeGl.dispatchPointerUp(PointerEvent(x = 7f, y = 8f))).toBe(true)
        expect(nativeGl.dispatchPointerEnter(PointerEvent(x = 7f, y = 8f))).toBe(true)
        expect(nativeGl.dispatchPointerLeave(PointerEvent(x = 7f, y = 8f))).toBe(true)
        expect(nativeGl.dispatchWheel(WheelEvent(x = 1f, y = 1f, deltaX = 0f, deltaY = 12f))).toBe(true)
        expect(nativeGl.dispatchKeyUp(KeyEvent(key = "A"))).toBe(true)

        expect(clicks).toEqual(1)
        expect(dblClicks).toEqual(1)
        expect(ctxMenus).toEqual(1)
        expect(downs).toEqual(1)
        expect(moves).toEqual(1)
        expect(ups).toEqual(1)
        expect(enters).toEqual(1)
        expect(leaves).toEqual(1)
        expect(wheels).toEqual(1)
        expect(keyUps).toEqual(1)

        // Disabled state gates all event dispatches
        nativeGl.setEnabled(false)
        expect(nativeGl.dispatchClick()).toBe(false)
        expect(nativeGl.dispatchKeyDown(KeyEvent(key = "B"))).toBe(false)
        nativeGl.setEnabled(true)

        // Display NONE hides component
        nativeGl.applyComputedStyle(ComputedStyle(display = CssDisplay.NONE))
        expect(nativeGl.isVisible()).toBe(false)

        // Scroll, render, capture RGBA/JPEG
        val gl = nativeGl.getRenderingContext() as GLContext
        gl.clearColor(0.2f, 0.4f, 0.8f, 1f)
        gl.clear(setOf(GLClearBuffer.COLOR))
        expect(nativeGl.captureFrameToRgba().size).toEqual(400 * 300 * 4)
        expect(nativeGl.captureFrameToJpeg(80).size > 4).toBe(true)

        var vblankCalls = 0
        nativeGl.setVBlankLoopActive(true) { vblankCalls++ }
        nativeGl.requestSingleRender()
        expect(vblankCalls).toEqual(1)

        // Dispose releases GPU context and stops further dispatches / context access
        nativeGl.dispose()
        expect(nativeGl.isDisposed).toBe(true)
        expect(nativeGl.dispatchClick()).toBe(false)
        expect(nativeGl.dispatchKeyDown(KeyEvent(key = "C"))).toBe(false)
        nativeGl.requestSingleRender()
        expect(vblankCalls).toEqual(1)
        nativeGl.dispose() // idempotent

        var postDisposeError: IllegalStateException? = null
        try {
            nativeGl.getRenderingContext()
        } catch (t: IllegalStateException) {
            postDisposeError = t
        }
        expect(postDisposeError).toBeNotNull()

        // Also test Vulkan SystemScrollCanvas3DNativeImpl dispose without lazy-creating GL context
        val nativeVk = SystemScrollCanvas3DNativeImpl(
            initialViewportWidth = 64,
            initialViewportHeight = 64,
            backend = GpuBackendType.VULKAN
        )
        expect(nativeVk.getRenderingContext() is VKContext).toBe(true)
        expect(nativeVk.captureFrameToRgba().size).toEqual(64 * 64 * 4)
        nativeVk.dispose()
        expect(nativeVk.isDisposed).toBe(true)
    }
}

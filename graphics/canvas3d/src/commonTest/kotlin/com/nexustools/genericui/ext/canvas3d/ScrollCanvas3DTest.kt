package com.nexustools.genericui.ext.canvas3d

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.component.media.GLContext
import com.nexustools.genericui.component.media.VKContext
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.ext.overlay.AbstractOverlay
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


    it("testScrollCanvas3DViewportOnlySwapchainAndSystemScrollbars") {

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


    it("testCanvas3DAndScrollCanvas3DOverlayHostsExcludeScrollbarsAndHaveNoDefaultOverlay") {

        val glCanvas = Canvas3D(
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = 800,
            height = 600
        )
        val glHost = glCanvas.withOverlay()
        expect(glHost.activeOverlay).toBeNull()
        expect(glHost.canvas3D === glCanvas).toBe(true)
        expect(glHost.overlayRoot.style.width).toEqual(CssLength.px(800))
        expect(glHost.overlayRoot.style.height).toEqual(CssLength.px(600))

        val vkCanvas = Canvas3D(
            backend = GpuBackendType.VULKAN,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
            width = 1024,
            height = 768
        )
        val vkOverlay = object : AbstractOverlay("test-vk-overlay") {}
        val vkHost = vkCanvas.attachOverlay(vkOverlay)
        expect(vkHost.activeOverlay === vkOverlay).toBe(true)
        expect(vkHost.canvas3D === vkCanvas).toBe(true)
        expect(vkHost.overlayRoot.style.width).toEqual(CssLength.px(1024))
        expect(vkHost.overlayRoot.style.height).toEqual(CssLength.px(768))

        val scrollGl = ScrollCanvas3D(
            viewportWidth = 640,
            viewportHeight = 480,
            contentWidth = 2560,
            contentHeight = 1920,
            backend = GpuBackendType.OPENGL_ES,
            acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED
        )
        val scrollHost = scrollGl.withOverlay()
        expect(scrollHost.activeOverlay).toBeNull()
        expect(scrollHost.overlayCoversScrollbars).toBe(false)
        expect(scrollHost.overlayRoot.style.width).toEqual(CssLength.px(640))
        expect(scrollHost.overlayRoot.style.height).toEqual(CssLength.px(480))
        expect(scrollHost.overlayRoot.getAttribute("data-excludes-scrollbars")).toEqual("true")

        val scrollOverlay = object : AbstractOverlay("scroll-3d-overlay") {}
        scrollHost.attachOverlay(scrollOverlay)
        expect(scrollHost.activeOverlay === scrollOverlay).toBe(true)
        expect(scrollOverlay.style.width).toEqual(CssLength.px(640))
        expect(scrollOverlay.style.height).toEqual(CssLength.px(480))

        scrollGl.setViewportSize(960, 540)
        expect(scrollHost.overlayRoot.style.width).toEqual(CssLength.px(960))
        expect(scrollHost.overlayRoot.style.height).toEqual(CssLength.px(540))
        expect(scrollOverlay.style.width).toEqual(CssLength.px(960))
        expect(scrollOverlay.style.height).toEqual(CssLength.px(540))

    }
}

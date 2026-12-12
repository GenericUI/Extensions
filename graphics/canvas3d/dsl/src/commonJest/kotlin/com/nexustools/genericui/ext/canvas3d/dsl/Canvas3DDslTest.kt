package com.nexustools.genericui.ext.canvas3d.dsl

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.canvas3d.ScrollCanvas3D
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val canvas3DDslSuite: JestSuiteNode = jestSuite("Canvas3DDslTest") {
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


    it("testCanvas3DAndScrollCanvas3DDsl", timeoutMs = 15_000L) {

        var lastScrollX = 0
        var lastScrollY = 0
        val root = buildDiv {
            canvas3D(
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                width = 800,
                height = 600,
                id = "gl3d"
            )
            canvas3D(
                backend = GpuBackendType.VULKAN,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                width = 800,
                height = 600,
                id = "vk3d"
            )
            scrollCanvas3D(
                viewportWidth = 640,
                viewportHeight = 480,
                contentWidth = 2560,
                contentHeight = 1920,
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                id = "scrollGl",
                onScroll = { sx, sy, _, _, _, _ ->
                    lastScrollX = sx
                    lastScrollY = sy
                }
            )
            scrollCanvas3D(
                viewportWidth = 640,
                viewportHeight = 480,
                contentWidth = 2560,
                contentHeight = 1920,
                backend = GpuBackendType.VULKAN,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                id = "scrollVk"
            )
        }
        expect(root.children.size).toEqual(4)
        val gl = root.children[0] as Canvas3D
        val vk = root.children[1] as Canvas3D
        val scrollGl = root.children[2] as ScrollCanvas3D
        val scrollVk = root.children[3] as ScrollCanvas3D
        expect(gl.id).toEqual("gl3d")
        expect(vk.id).toEqual("vk3d")
        expect(scrollGl.id).toEqual("scrollGl")
        expect(scrollVk.id).toEqual("scrollVk")

        scrollGl.scrollTo(400, 600)
        expect(lastScrollX).toEqual(400)
        expect(lastScrollY).toEqual(600)

    }

    it("testCanvas3DDslClassesBlocksAndSurfaceProviders", timeoutMs = 15_000L) {
        var canvasRenderCount = 0
        var scrollRenderCount = 0
        var scrollEvents = 0

        val root = buildDiv {
            canvas3D(
                backend = GpuBackendType.OPENGL_ES,
                width = 128,
                height = 96,
                id = "c3d-extra",
                classes = "viewport-gl",
                onRender = { _, _, _, _ -> canvasRenderCount++ }
            ) {
                setAttribute("data-mode", "preview")
            }
            scrollCanvas3D(
                viewportWidth = 240,
                viewportHeight = 180,
                contentWidth = 1000,
                contentHeight = 800,
                backend = GpuBackendType.OPENGL_ES,
                id = "sc3d-extra",
                classes = "scroll-gl",
                onScroll = { _, _, _, _, _, _ -> scrollEvents++ },
                onRender = { _, _, _, _ -> scrollRenderCount++ }
            ) {
                scrollTo(50, 60)
            }
        }

        expect(root.children.size).toEqual(2)
        val c3d = root.children[0] as Canvas3D
        expect(c3d.hasClass("viewport-gl")).toBe(true)
        expect(c3d.getAttribute("data-mode")).toEqual("preview")
        c3d.dispatchVBlankFrame(16.0)
        expect(canvasRenderCount).toEqual(1)
        val c3dViewport: ViewportSurfaceProvider = c3d
        val c3dIntrinsic: IntrinsicSizeProvider = c3d
        expect(c3dViewport.viewportWidth).toEqual(128)
        expect(c3dViewport.viewportHeight).toEqual(96)
        expect(c3dViewport.viewportExcludesScrollbars).toBe(false)
        expect(c3dIntrinsic.intrinsicWidth).toEqual(128)
        expect(c3dIntrinsic.intrinsicHeight).toEqual(96)

        val sc3d = root.children[1] as ScrollCanvas3D
        expect(sc3d.hasClass("scroll-gl")).toBe(true)
        expect(sc3d.scrollX).toEqual(50)
        expect(sc3d.scrollY).toEqual(60)
        sc3d.viewportCanvas.dispatchVBlankFrame(16.0)
        expect(scrollRenderCount).toEqual(1)
        expect(scrollEvents >= 1).toBe(true)
        val sc3dViewport: ViewportSurfaceProvider = sc3d
        val sc3dIntrinsic: IntrinsicSizeProvider = sc3d
        expect(sc3dViewport.viewportWidth).toEqual(240)
        expect(sc3dViewport.viewportHeight).toEqual(180)
        expect(sc3dViewport.viewportExcludesScrollbars).toBe(true)
        expect(sc3dIntrinsic.intrinsicWidth).toEqual(240)
        expect(sc3dIntrinsic.intrinsicHeight).toEqual(180)
    }
}

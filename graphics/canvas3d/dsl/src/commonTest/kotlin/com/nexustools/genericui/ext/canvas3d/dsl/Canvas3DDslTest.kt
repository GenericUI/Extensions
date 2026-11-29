package com.nexustools.genericui.ext.canvas3d.dsl

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.ext.canvas3d.Canvas3DRegistry
import com.nexustools.genericui.ext.canvas3d.ScrollCanvas3D
import com.nexustools.genericui.ext.canvas3d.overlay.Canvas3DOverlayHost
import com.nexustools.genericui.ext.canvas3d.overlay.ScrollCanvas3DOverlayHost
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.gpu.GpuAccelerationPolicy
import com.nexustools.genericui.ext.gpu.GpuBackendSupport
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.style.css.CssLength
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


    it("testCanvas3DAndScrollCanvas3DDsl") {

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


    it("testCanvas3DOverlayHostDslBuilders") {

        val root = buildDiv {
            canvas3DOverlayHost(
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                width = 800,
                height = 600,
                id = "glHost"
            )
            canvas3DOverlayHost(
                backend = GpuBackendType.VULKAN,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                width = 800,
                height = 600,
                id = "vkHost"
            )
            scrollCanvas3DOverlayHost(
                viewportWidth = 640,
                viewportHeight = 480,
                contentWidth = 2560,
                contentHeight = 1920,
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                id = "scrollGlHost"
            )
            scrollCanvas3DOverlayHost(
                viewportWidth = 640,
                viewportHeight = 480,
                contentWidth = 2560,
                contentHeight = 1920,
                backend = GpuBackendType.VULKAN,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                id = "scrollVkHost"
            )
        }
        expect(root.children.size).toEqual(4)
        val glHost = root.children[0] as Canvas3DOverlayHost
        val vkHost = root.children[1] as Canvas3DOverlayHost
        val scrollGlHost = root.children[2] as ScrollCanvas3DOverlayHost
        val scrollVkHost = root.children[3] as ScrollCanvas3DOverlayHost
        expect(glHost.activeOverlay).toBeNull()
        expect(vkHost.activeOverlay).toBeNull()
        expect(scrollGlHost.activeOverlay).toBeNull()
        expect(scrollVkHost.activeOverlay).toBeNull()
        expect(scrollGlHost.overlayRoot.style.width).toEqual(CssLength.px(640))
        expect(scrollGlHost.overlayRoot.style.height).toEqual(CssLength.px(480))
        expect(scrollVkHost.overlayRoot.style.width).toEqual(CssLength.px(640))
        expect(scrollVkHost.overlayRoot.style.height).toEqual(CssLength.px(480))

    }
}

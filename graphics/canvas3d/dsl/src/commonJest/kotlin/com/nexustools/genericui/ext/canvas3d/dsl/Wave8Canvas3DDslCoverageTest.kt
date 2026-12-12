package com.nexustools.genericui.ext.canvas3d.dsl

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.Canvas3DConfig
import com.nexustools.genericui.component.media.GLContextAttributes
import com.nexustools.genericui.component.media.VKDeviceAttributes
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
val wave8Canvas3DDslCoverageSuite: JestSuiteNode = jestSuite("Wave8Canvas3DDslCoverageTest") {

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

    it("covers all default arguments, null/blank/non-blank classes and id, and callbacks in DslCanvas3DBuilders") {
        var canvasRenderCalls = 0
        var scrollRenderCalls = 0
        var scrollEventCalls = 0
        var lastScrollX = -1
        var lastScrollY = -1

        val customConfig = Canvas3DConfig(
            gl = GLContextAttributes(antialias = false, stencil = true),
            vulkan = VKDeviceAttributes(enableValidation = true)
        )

        val root = buildDiv(id = "wave8-c3d-root") {
            // 1. All-default invocations (VULKAN, HARDWARE_PREFERRED, 800x600, null id/classes/callbacks/block)
            canvas3D()
            scrollCanvas3D()

            // 2. Blank classes & blank id with null callbacks/block
            canvas3D(
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
                config = customConfig,
                width = 320,
                height = 200,
                id = "   ",
                classes = "   ",
                onRender = null,
                block = null
            )
            scrollCanvas3D(
                viewportWidth = 300,
                viewportHeight = 200,
                contentWidth = 900,
                contentHeight = 600,
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.SOFTWARE_ONLY,
                config = customConfig,
                id = "\t ",
                classes = "\t ",
                onScroll = null,
                onRender = null,
                block = null
            )

            // 3. Fully populated invocations (non-blank id/classes, all callbacks, non-null blocks)
            canvas3D(
                backend = GpuBackendType.VULKAN,
                acceleration = GpuAccelerationPolicy.HARDWARE_ONLY,
                config = customConfig,
                width = 512,
                height = 384,
                id = "w8-c3d",
                classes = "w8-c3d-cls",
                onRender = { _, _, _, _ -> canvasRenderCalls++ }
            ) {
                setAttribute("data-renderer", "vk")
            }
            scrollCanvas3D(
                viewportWidth = 480,
                viewportHeight = 360,
                contentWidth = 1440,
                contentHeight = 1080,
                backend = GpuBackendType.OPENGL_ES,
                acceleration = GpuAccelerationPolicy.HARDWARE_PREFERRED,
                config = customConfig,
                id = "w8-sc3d",
                classes = "w8-sc3d-cls",
                onScroll = { sx, sy, _, _, _, _ ->
                    scrollEventCalls++
                    lastScrollX = sx
                    lastScrollY = sy
                },
                onRender = { _, _, _, _ -> scrollRenderCalls++ }
            ) {
                setAttribute("data-scene", "orbit")
            }
        }

        expect(root.children.size).toEqual(6)

        // Defaults
        val c3dDefault = root.children[0] as Canvas3D
        expect(c3dDefault.backend).toEqual(GpuBackendType.VULKAN)
        expect(c3dDefault.acceleration).toEqual(GpuAccelerationPolicy.HARDWARE_PREFERRED)
        expect(c3dDefault.intrinsicWidth).toEqual(800)
        expect(c3dDefault.intrinsicHeight).toEqual(600)
        expect(c3dDefault.id).toBeNull()

        val sc3dDefault = root.children[1] as ScrollCanvas3D
        expect(sc3dDefault.backend).toEqual(GpuBackendType.VULKAN)
        expect(sc3dDefault.viewportWidth).toEqual(800)
        expect(sc3dDefault.viewportHeight).toEqual(600)
        expect(sc3dDefault.contentWidth).toEqual(800)
        expect(sc3dDefault.contentHeight).toEqual(600)
        expect(sc3dDefault.id).toBeNull()

        // Blank id/classes
        val c3dBlank = root.children[2] as Canvas3D
        expect(c3dBlank.id).toBeNull()
        expect(c3dBlank.hasClass("   ")).toBe(false)
        expect(c3dBlank.backend).toEqual(GpuBackendType.OPENGL_ES)
        expect(c3dBlank.acceleration).toEqual(GpuAccelerationPolicy.SOFTWARE_ONLY)
        expect(c3dBlank.config).toEqual(customConfig)
        c3dBlank.dispatchVBlankFrame(16.0)

        val sc3dBlank = root.children[3] as ScrollCanvas3D
        expect(sc3dBlank.id).toBeNull()
        expect(sc3dBlank.viewportWidth).toEqual(300)
        expect(sc3dBlank.contentWidth).toEqual(900)
        sc3dBlank.scrollTo(80, 90)
        expect(sc3dBlank.scrollX).toEqual(80)
        expect(sc3dBlank.scrollY).toEqual(90)

        // Full
        val c3dFull = root.children[4] as Canvas3D
        expect(c3dFull.id).toEqual("w8-c3d")
        expect(c3dFull.hasClass("w8-c3d-cls")).toBe(true)
        expect(c3dFull.getAttribute("data-renderer")).toEqual("vk")
        expect(c3dFull.acceleration).toEqual(GpuAccelerationPolicy.HARDWARE_ONLY)
        c3dFull.dispatchVBlankFrame(16.0)
        expect(canvasRenderCalls).toEqual(1)

        val sc3dFull = root.children[5] as ScrollCanvas3D
        expect(sc3dFull.id).toEqual("w8-sc3d")
        expect(sc3dFull.hasClass("w8-sc3d-cls")).toBe(true)
        expect(sc3dFull.getAttribute("data-scene")).toEqual("orbit")
        sc3dFull.scrollTo(220, 140)
        expect(scrollEventCalls >= 1).toBe(true)
        expect(lastScrollX).toEqual(220)
        expect(lastScrollY).toEqual(140)
        sc3dFull.viewportCanvas.dispatchVBlankFrame(16.0)
        expect(scrollRenderCalls).toEqual(1)
    }
}

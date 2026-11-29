package com.nexustools.genericui.ext.canvas3d.web

import com.nexustools.genericui.component.media.Canvas3D
import com.nexustools.genericui.component.media.GLClearBuffer
import com.nexustools.genericui.ext.canvas3d.Canvas3DExtension
import com.nexustools.genericui.ext.canvas3d.ScrollCanvas3D
import com.nexustools.genericui.ext.gpu.GpuBackendType
import com.nexustools.genericui.web.WebCanvas3DImpl
import com.nexustools.genericui.web.WebGLContextImpl
import com.nexustools.genericui.web.WebScrollCanvas3DImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webScrollCanvas3DSuite: JestSuiteNode = jestSuite("WebScrollCanvas3DTest") {

    it("testWebScrollCanvas3DDomStructureAndSimulatedScrolling") {

        WebCanvas3DProvider.install()

        val impl = Canvas3DExtension.createScrollCanvas3DNative(
            viewportWidth = 640,
            viewportHeight = 480,
            contentWidth = 4000,
            contentHeight = 3000,
            backend = GpuBackendType.OPENGL_ES
        ) as WebScrollCanvas3DImpl

        expect(impl.isWebScrollContainer).toBe(true)
        val rootEl = impl.nativeWidget
        expect(rootEl.tagName).toEqual("genericui:scrollcanvas3d")
        expect(rootEl.style["position"]).toEqual("relative")
        expect(rootEl.style["overflow"]).toEqual("auto")

        expect(rootEl.children.size).toEqual(2)
        val sizerDiv = impl.contentSizerDiv
        val canvasEl = impl.canvasElement
        expect(sizerDiv.tagName).toEqual("div")
        expect(sizerDiv.style["width"]).toEqual("4000px")
        expect(sizerDiv.style["height"]).toEqual("3000px")

        expect(canvasEl.tagName).toEqual("canvas")
        expect(canvasEl.style["position"]).toEqual("absolute")
        expect(canvasEl.style["left"]).toEqual("0")
        expect(canvasEl.style["top"]).toEqual("0")
        expect(canvasEl.style["width"]).toEqual("0")
        expect(canvasEl.style["height"]).toEqual("0")
        expect(canvasEl.getAttribute("width")).toEqual("640")
        expect(canvasEl.getAttribute("height")).toEqual("480")

        val scrollCanvas = ScrollCanvas3D(
            viewportWidth = 640,
            viewportHeight = 480,
            contentWidth = 4000,
            contentHeight = 3000,
            backend = GpuBackendType.OPENGL_ES
        )
        scrollCanvas.attachScrollNativeImpl(impl)

        var notifiedX = 0
        var notifiedY = 0
        scrollCanvas.onScroll { sx, sy, _, _, _, _ ->
            notifiedX = sx
            notifiedY = sy
        }

        rootEl.scrollLeft = 512.0
        rootEl.scrollTop = 768.0
        rootEl.dispatchEvent("scroll")

        expect(scrollCanvas.scrollX).toEqual(512)
        expect(scrollCanvas.scrollY).toEqual(768)
        expect(notifiedX).toEqual(512)
        expect(notifiedY).toEqual(768)

        scrollCanvas.scrollTo(1024, 1536)
        expect(rootEl.scrollLeft).toEqual(1024.0)
        expect(rootEl.scrollTop).toEqual(1536.0)

    }


    it("testWebCanvas3DProviderAndWebGl2ContextCreation") {

        WebCanvas3DProvider.install(enableWebGpu = false, enableWebGl2 = true)

        expect(Canvas3D.detectSupport(GpuBackendType.VULKAN).hardwareAvailable).toBe(false)
        expect(Canvas3D.detectSupport(GpuBackendType.OPENGL_ES).hardwareAvailable).toBe(true)

        val glContext = WebCanvas3DProvider.createContext(
            backend = GpuBackendType.OPENGL_ES,
            width = 512,
            height = 384
        )
        expect(glContext is WebGLContextImpl).toBe(true)

        val canvasImpl = WebCanvas3DImpl(
            activeBackend = GpuBackendType.OPENGL_ES,
            initialWidth = 512,
            initialHeight = 384
        )
        expect(canvasImpl.glContext).toBeNotNull()
        expect(canvasImpl.nativeWidget.getAttribute("data-context")).toEqual("webgl2")

        var resizedW = 0
        var resizedH = 0
        canvasImpl.setOnSurfaceResized { _, w, h ->
            resizedW = w
            resizedH = h
        }

        var renderFrames = 0
        canvasImpl.setVBlankLoopActive(true) {
            renderFrames++
            canvasImpl.glContext?.clearColor(0.1f, 0.2f, 0.3f, 1.0f)
            canvasImpl.glContext?.clear(setOf(GLClearBuffer.COLOR))
        }

        canvasImpl.nativeWidget.clientWidth = 1024
        canvasImpl.nativeWidget.clientHeight = 576
        canvasImpl.stepRequestAnimationFrame(16.0)

        expect(renderFrames).toEqual(1)
        expect(resizedW).toEqual(1024)
        expect(resizedH).toEqual(576)
        expect(canvasImpl.getSurfaceWidth()).toEqual(1024)
        expect(canvasImpl.getSurfaceHeight()).toEqual(576)

        canvasImpl.dispose()
        WebCanvas3DProvider.install()

    }
}

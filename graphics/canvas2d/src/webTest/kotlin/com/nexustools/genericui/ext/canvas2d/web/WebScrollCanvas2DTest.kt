package com.nexustools.genericui.ext.canvas2d.web

import com.nexustools.genericui.ext.canvas2d.Canvas2DExtension
import com.nexustools.genericui.ext.canvas2d.ScrollCanvas2D
import com.nexustools.genericui.web.WebScrollCanvas2DImpl
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webScrollCanvas2DSuite: JestSuiteNode = jestSuite("WebScrollCanvas2DTest") {

    it("testWebScrollCanvas2DDomStructureAndSimulatedScrolling") {

        WebCanvas2DProvider.install()

        val impl = Canvas2DExtension.createScrollCanvas2DNative(
            viewportWidth = 500,
            viewportHeight = 350,
            contentWidth = 3000,
            contentHeight = 2000
        ) as WebScrollCanvas2DImpl

        expect(impl.isWebScrollContainer).toBe(true)
        val rootEl = impl.nativeWidget
        expect(rootEl.tagName).toEqual("genericui:scrollcanvas2d")
        expect(rootEl.style["position"]).toEqual("relative")
        expect(rootEl.style["overflow"]).toEqual("auto")

        expect(rootEl.children.size).toEqual(2)
        val sizerDiv = impl.contentSizerDiv
        val canvasEl = impl.canvasElement
        expect(sizerDiv.tagName).toEqual("div")
        expect(sizerDiv.style["width"]).toEqual("3000px")
        expect(sizerDiv.style["height"]).toEqual("2000px")

        expect(canvasEl.tagName).toEqual("canvas")
        expect(canvasEl.style["position"]).toEqual("absolute")
        expect(canvasEl.style["left"]).toEqual("0")
        expect(canvasEl.style["top"]).toEqual("0")
        expect(canvasEl.style["width"]).toEqual("0")
        expect(canvasEl.style["height"]).toEqual("0")
        expect(canvasEl.getAttribute("width")).toEqual("500")
        expect(canvasEl.getAttribute("height")).toEqual("350")

        // Bind to ScrollCanvas2D and verify bidirectional scroll synchronization
        val scrollCanvas = ScrollCanvas2D(
            viewportWidth = 500,
            viewportHeight = 350,
            contentWidth = 3000,
            contentHeight = 2000
        )
        scrollCanvas.attachScrollNativeImpl(impl)

        var notifiedX = 0
        var notifiedY = 0
        scrollCanvas.onScroll { sx, sy, _, _, _, _ ->
            notifiedX = sx
            notifiedY = sy
        }

        // Simulate browser DOM scroll event
        rootEl.scrollLeft = 420.0
        rootEl.scrollTop = 680.0
        rootEl.dispatchEvent("scroll")

        expect(scrollCanvas.scrollX).toEqual(420)
        expect(scrollCanvas.scrollY).toEqual(680)
        expect(notifiedX).toEqual(420)
        expect(notifiedY).toEqual(680)

        // Programmatic scrollTo updates DOM scrollLeft / scrollTop
        scrollCanvas.scrollTo(800, 950)
        expect(rootEl.scrollLeft).toEqual(800.0)
        expect(rootEl.scrollTop).toEqual(950.0)

    }
}

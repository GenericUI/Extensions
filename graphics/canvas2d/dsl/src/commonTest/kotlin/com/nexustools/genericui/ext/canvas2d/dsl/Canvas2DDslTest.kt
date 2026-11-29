package com.nexustools.genericui.ext.canvas2d.dsl

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.media.CurveEditor
import com.nexustools.genericui.ext.canvas2d.ScrollCanvas2D
import com.nexustools.genericui.ext.canvas2d.overlay.Canvas2DOverlayHost
import com.nexustools.genericui.ext.canvas2d.overlay.ScrollCanvas2DOverlayHost
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val canvas2DDslSuite: JestSuiteNode = jestSuite("Canvas2DDslTest") {

    it("testCanvas2DAndCurveEditorAndScrollCanvas2DDsl") {

        var lastScrollX = 0
        var lastScrollY = 0
        val root = buildDiv {
            canvas2D(width = 640, height = 480, id = "c2d")
            curveEditor(width = 200, height = 200, id = "curve")
            scrollCanvas2D(
                viewportWidth = 500,
                viewportHeight = 400,
                contentWidth = 2000,
                contentHeight = 1600,
                id = "scroll2d",
                onScroll = { sx, sy, _, _, _, _ ->
                    lastScrollX = sx
                    lastScrollY = sy
                }
            )
        }
        expect(root.children.size).toEqual(3)
        val c2d = root.children[0] as Canvas2D
        val curve = root.children[1] as CurveEditor
        val scroll2d = root.children[2] as ScrollCanvas2D
        expect(c2d.id).toEqual("c2d")
        expect(curve.id).toEqual("curve")
        expect(scroll2d.id).toEqual("scroll2d")
        expect(scroll2d.viewportWidth).toEqual(500)
        expect(scroll2d.viewportHeight).toEqual(400)
        expect(scroll2d.contentWidth).toEqual(2000)
        expect(scroll2d.contentHeight).toEqual(1600)

        scroll2d.scrollTo(250, 350)
        expect(lastScrollX).toEqual(250)
        expect(lastScrollY).toEqual(350)

    }


    it("testCanvas2DOverlayHostDslBuilders") {

        val root = buildDiv {
            canvas2DOverlayHost(width = 640, height = 480, id = "c2dHost")
            scrollCanvas2DOverlayHost(
                viewportWidth = 500,
                viewportHeight = 400,
                contentWidth = 2000,
                contentHeight = 1600,
                id = "scroll2dHost"
            )
        }
        expect(root.children.size).toEqual(2)
        val c2dHost = root.children[0] as Canvas2DOverlayHost
        val scroll2dHost = root.children[1] as ScrollCanvas2DOverlayHost
        expect(c2dHost.activeOverlay).toBeNull()
        expect(scroll2dHost.activeOverlay).toBeNull()
        expect(c2dHost.overlayRoot.style.width).toEqual(CssLength.px(640))
        expect(c2dHost.overlayRoot.style.height).toEqual(CssLength.px(480))
        expect(scroll2dHost.overlayRoot.style.width).toEqual(CssLength.px(500))
        expect(scroll2dHost.overlayRoot.style.height).toEqual(CssLength.px(400))

    }
}

package com.nexustools.genericui.ext.canvas2d.dsl

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.media.CurveEditor
import com.nexustools.genericui.core.IntrinsicSizeProvider
import com.nexustools.genericui.core.ViewportSurfaceProvider
import com.nexustools.genericui.ext.canvas2d.ScrollCanvas2D
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.geometry.Point
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val canvas2DDslSuite: JestSuiteNode = jestSuite("Canvas2DDslTest") {

    it("testCanvas2DAndCurveEditorAndScrollCanvas2DDsl", timeoutMs = 15_000L) {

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

    it("testCanvas2DDslClassesCallbacksAndSurfaceProviders", timeoutMs = 15_000L) {
        var canvasRenders = 0
        var scrollRenders = 0
        var curveChanges = 0
        var scrollCallbacks = 0

        val root = buildDiv {
            canvas2D(
                width = 120,
                height = 90,
                id = "c2d-full",
                classes = "c2d-cls",
                onRender = { _, _, _, _ -> canvasRenders++ }
            ) {
                setAttribute("data-kind", "canvas")
            }
            curveEditor(
                width = 150,
                height = 150,
                controlPoint1 = Point(0.2f, 0.1f),
                controlPoint2 = Point(0.8f, 0.9f),
                id = "curve-full",
                classes = "curve-cls",
                onCurveChanged = { _, _ -> curveChanges++ }
            ) {
                controlPoint1 = Point(0.25f, 0.25f)
            }
            scrollCanvas2D(
                viewportWidth = 200,
                viewportHeight = 140,
                contentWidth = 800,
                contentHeight = 600,
                id = "sc2d-full",
                classes = "sc2d-cls",
                onScroll = { _, _, _, _, _, _ -> scrollCallbacks++ },
                onRender = { _, _, _, _ -> scrollRenders++ }
            ) {
                scrollTo(20, 30)
            }
        }

        expect(root.children.size).toEqual(3)
        val c2d = root.children[0] as Canvas2D
        expect(c2d.hasClass("c2d-cls")).toBe(true)
        expect(c2d.getAttribute("data-kind")).toEqual("canvas")
        c2d.dispatchVBlankFrame(16.0)
        expect(canvasRenders).toEqual(1)
        val c2dViewport: ViewportSurfaceProvider = c2d
        val c2dIntrinsic: IntrinsicSizeProvider = c2d
        expect(c2dViewport.viewportWidth).toEqual(120)
        expect(c2dViewport.viewportHeight).toEqual(90)
        expect(c2dViewport.viewportExcludesScrollbars).toBe(false)
        expect(c2dIntrinsic.intrinsicWidth).toEqual(120)
        expect(c2dIntrinsic.intrinsicHeight).toEqual(90)

        val curve = root.children[1] as CurveEditor
        expect(curve.hasClass("curve-cls")).toBe(true)
        expect(curveChanges).toEqual(1)

        val sc2d = root.children[2] as ScrollCanvas2D
        expect(sc2d.hasClass("sc2d-cls")).toBe(true)
        expect(sc2d.scrollX).toEqual(20)
        sc2d.dispatchVBlankFrame(16.0)
        expect(scrollRenders).toEqual(1)
        expect(scrollCallbacks >= 1).toBe(true)

        val scViewport: ViewportSurfaceProvider = sc2d
        val scIntrinsic: IntrinsicSizeProvider = sc2d
        expect(scViewport.viewportWidth).toEqual(200)
        expect(scViewport.viewportHeight).toEqual(140)
        expect(scViewport.viewportExcludesScrollbars).toBe(true)
        expect(scIntrinsic.intrinsicWidth).toEqual(200)
        expect(scIntrinsic.intrinsicHeight).toEqual(140)
    }
}

package com.nexustools.genericui.ext.canvas2d.dsl

import com.nexustools.genericui.component.media.Canvas2D
import com.nexustools.genericui.component.media.CurveEditor
import com.nexustools.genericui.ext.canvas2d.ScrollCanvas2D
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferPaintStyle
import com.nexustools.genericui.geometry.Point
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave8Canvas2DDslCoverageSuite: JestSuiteNode = jestSuite("Wave8Canvas2DDslCoverageTest") {

    it("covers all default arguments, null/blank/non-blank classes and id, and optional callbacks in DslCanvas2DBuilders") {
        var scrollCalls = 0
        var lastScrollX = -1
        var lastScrollY = -1
        var canvasRenderCalls = 0
        var scrollRenderCalls = 0
        var curveChangeCalls = 0

        val root = buildDiv(id = "wave8-c2d-root") {
            // 1. All-default invocations (null classes, null id, null callbacks, null block)
            scrollCanvas2D()
            canvas2D()
            curveEditor()

            // 2. Blank classes & blank id (exercises !isNullOrBlank() false branch with non-null blank strings)
            scrollCanvas2D(
                viewportWidth = 320,
                viewportHeight = 240,
                contentWidth = 960,
                contentHeight = 720,
                id = "   ",
                classes = "   ",
                onScroll = null,
                onRender = null,
                block = null
            )
            canvas2D(
                width = 160,
                height = 120,
                id = "\t ",
                classes = "\t ",
                onRender = null,
                block = null
            )
            curveEditor(
                width = 180,
                height = 180,
                id = " ",
                classes = " ",
                onCurveChanged = null,
                block = null
            )

            // 3. Fully populated invocations (non-blank classes/id, all callbacks, non-null blocks)
            scrollCanvas2D(
                viewportWidth = 400,
                viewportHeight = 300,
                contentWidth = 1200,
                contentHeight = 900,
                id = "w8-sc2d",
                classes = "w8-scroll-cls",
                onScroll = { sx, sy, _, _, _, _ ->
                    scrollCalls++
                    lastScrollX = sx
                    lastScrollY = sy
                },
                onRender = { ctx, _, _, _ ->
                    scrollRenderCalls++
                    ctx.fillStyle = ImageBufferPaintStyle.solid(RgbaColor.RED)
                    ctx.fillRect(0f, 0f, 10f, 10f)
                }
            ) {
                setAttribute("data-scroll", "active")
            }

            canvas2D(
                width = 256,
                height = 192,
                id = "w8-c2d",
                classes = "w8-canvas-cls",
                onRender = { ctx, _, _, _ ->
                    canvasRenderCalls++
                    ctx.fillStyle = ImageBufferPaintStyle.solid(RgbaColor.GREEN)
                    ctx.fillRect(1f, 1f, 8f, 8f)
                }
            ) {
                setAttribute("data-canvas", "ready")
            }

            curveEditor(
                width = 220,
                height = 220,
                controlPoint1 = Point(0.15f, 0.25f),
                controlPoint2 = Point(0.85f, 0.75f),
                id = "w8-curve",
                classes = "w8-curve-cls",
                onCurveChanged = { _, _ -> curveChangeCalls++ }
            ) {
                controlPoint2 = Point(0.9f, 0.8f)
            }
        }

        expect(root.children.size).toEqual(9)

        // Default components
        val scDefault = root.children[0] as ScrollCanvas2D
        expect(scDefault.viewportWidth).toEqual(800)
        expect(scDefault.viewportHeight).toEqual(600)
        expect(scDefault.contentWidth).toEqual(800)
        expect(scDefault.contentHeight).toEqual(600)
        expect(scDefault.id).toBeNull()

        val c2dDefault = root.children[1] as Canvas2D
        expect(c2dDefault.intrinsicWidth).toEqual(800)
        expect(c2dDefault.intrinsicHeight).toEqual(600)
        expect(c2dDefault.id).toBeNull()

        val curveDefault = root.children[2] as CurveEditor
        expect(curveDefault.intrinsicWidth).toEqual(240)
        expect(curveDefault.intrinsicHeight).toEqual(240)
        expect(curveDefault.controlPoint1).toEqual(Point(0.42f, 0.0f))
        expect(curveDefault.controlPoint2).toEqual(Point(0.58f, 1.0f))
        expect(curveDefault.id).toBeNull()

        // Blank id/classes components
        val scBlank = root.children[3] as ScrollCanvas2D
        expect(scBlank.id).toBeNull()
        expect(scBlank.hasClass("   ")).toBe(false)
        expect(scBlank.viewportWidth).toEqual(320)
        expect(scBlank.contentWidth).toEqual(960)
        scBlank.scrollTo(100, 120)
        expect(scBlank.scrollX).toEqual(100)
        expect(scBlank.scrollY).toEqual(120)

        val c2dBlank = root.children[4] as Canvas2D
        expect(c2dBlank.id).toBeNull()
        expect(c2dBlank.intrinsicWidth).toEqual(160)
        c2dBlank.dispatchVBlankFrame(16.0)

        val curveBlank = root.children[5] as CurveEditor
        expect(curveBlank.id).toBeNull()
        expect(curveBlank.intrinsicWidth).toEqual(180)

        // Fully populated components
        val scFull = root.children[6] as ScrollCanvas2D
        expect(scFull.id).toEqual("w8-sc2d")
        expect(scFull.hasClass("w8-scroll-cls")).toBe(true)
        expect(scFull.getAttribute("data-scroll")).toEqual("active")
        scFull.scrollTo(150, 210)
        expect(scrollCalls >= 1).toBe(true)
        expect(lastScrollX).toEqual(150)
        expect(lastScrollY).toEqual(210)
        scFull.dispatchVBlankFrame(16.0)
        expect(scrollRenderCalls).toEqual(1)

        val c2dFull = root.children[7] as Canvas2D
        expect(c2dFull.id).toEqual("w8-c2d")
        expect(c2dFull.hasClass("w8-canvas-cls")).toBe(true)
        expect(c2dFull.getAttribute("data-canvas")).toEqual("ready")
        c2dFull.dispatchVBlankFrame(16.0)
        expect(canvasRenderCalls).toEqual(1)

        val curveFull = root.children[8] as CurveEditor
        expect(curveFull.id).toEqual("w8-curve")
        expect(curveFull.hasClass("w8-curve-cls")).toBe(true)
        expect(curveFull.controlPoint1).toEqual(Point(0.15f, 0.25f))
        expect(curveFull.controlPoint2).toEqual(Point(0.9f, 0.8f))
        expect(curveChangeCalls).toEqual(1)
    }
}

package com.nexustools.genericui.ext.svg.dsl

import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.SvgCircle
import com.nexustools.genericui.ext.svg.SvgClipPath
import com.nexustools.genericui.ext.svg.SvgEllipse
import com.nexustools.genericui.ext.svg.SvgFillRule
import com.nexustools.genericui.ext.svg.SvgGradientUnits
import com.nexustools.genericui.ext.svg.SvgGroup
import com.nexustools.genericui.ext.svg.SvgLine
import com.nexustools.genericui.ext.svg.SvgLinearGradient
import com.nexustools.genericui.ext.svg.SvgPaint
import com.nexustools.genericui.ext.svg.SvgPath
import com.nexustools.genericui.ext.svg.SvgPoint
import com.nexustools.genericui.ext.svg.SvgPolygon
import com.nexustools.genericui.ext.svg.SvgPolyline
import com.nexustools.genericui.ext.svg.SvgPreserveAspectRatio
import com.nexustools.genericui.ext.svg.SvgRadialGradient
import com.nexustools.genericui.ext.svg.SvgRect
import com.nexustools.genericui.ext.svg.SvgText
import com.nexustools.genericui.ext.svg.SvgTransform
import com.nexustools.genericui.ext.svg.SvgUse
import com.nexustools.genericui.ext.svg.SvgViewBox
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave8SvgDslCoverageSuite: JestSuiteNode = jestSuite("Wave8SvgDslCoverageTest") {

    it("covers buildSvg, svgFromXml, container svg builders, gradients, clipPaths, shapes, helpers, and rendering") {
        var clickCount = 0

        // 1. Standalone buildSvg with all defaults vs blank strings vs explicit values
        val emptySvg = buildSvg()
        expect(emptySvg.id).toBeNull()
        expect(emptySvg.style.width).toBeNull()
        expect(emptySvg.style.height).toBeNull()

        val blankSvg = buildSvg(
            viewBox = SvgViewBox(0f, 0f, 80f, 80f),
            width = 80f,
            height = 80f,
            preserveAspectRatio = SvgPreserveAspectRatio.DEFAULT,
            id = "  ",
            classes = "  ",
            widthPx = null,
            heightPx = 80
        ) {
            rect(
                x = 2f,
                y = 2f,
                width = 20f,
                height = 20f,
                rx = 2f,
                ry = 2f,
                id = "  ",
                className = "  ",
                fill = null,
                stroke = null,
                strokeWidth = null,
                opacity = null,
                transform = "  ",
                clipPathId = "  "
            )
        }
        expect(blankSvg.id).toBeNull()
        expect(blankSvg.style.width).toBeNull()
        expect(blankSvg.style.height).toEqual(CssLength.px(80))
        expect((blankSvg.children[0] as SvgRect).id).toBeNull()

        // 2. Rich SVG scene exercising every defs, gradient, stop, clipPath, shape, and transform helper
        val scene = buildSvg(
            width = 120f,
            height = 120f,
            preserveAspectRatio = SvgPreserveAspectRatio(
                SvgPreserveAspectRatio.Align.X_MID_Y_MID,
                SvgPreserveAspectRatio.MeetOrSlice.MEET
            ),
            id = "w8-scene",
            classes = "w8-svg-cls",
            widthPx = 120,
            heightPx = 120
        ) {
            viewBox(0f, 0f, 120f, 120f)
            defs {
                linearGradient()
                linearGradient(
                    id = "w8-lg",
                    x1 = 0f,
                    y1 = 0f,
                    x2 = 1f,
                    y2 = 1f,
                    gradientUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX,
                    spreadMethod = "pad"
                ) {
                    stop(0f, RgbaColor(255, 0, 0, 255))
                    stop(0.5f, "#00ff00", opacity = 0.8f)
                    stop(1f, RgbaColor(0, 0, 255, 255), opacity = 0.9f)
                }
                radialGradient()
                radialGradient(
                    id = "w8-rg",
                    cx = 0.5f,
                    cy = 0.5f,
                    r = 0.5f,
                    fx = 0.4f,
                    fy = 0.4f,
                    gradientUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX,
                    spreadMethod = "reflect"
                ) {
                    stop(0f, "#ffffff")
                    stop(1f, RgbaColor(20, 40, 200, 255), opacity = 0.75f)
                }
                clipPath()
                clipPath(id = "w8-clip", clipPathUnits = SvgGradientUnits.USER_SPACE_ON_USE) {
                    rect(x = 0f, y = 0f, width = 100f, height = 100f)
                }
            }

            // Default shapes
            g()
            rect()
            circle()
            ellipse()
            line()
            polyline()
            polyline("0,0 10,10")
            polygon()
            polygon("0,0 10,0 5,10")
            path()
            text()
            use()

            // Populated shapes inside group
            g(
                id = "w8-grp",
                className = "grp-cls",
                fill = SvgPaint.SolidColor(RgbaColor.RED),
                stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                strokeWidth = 1f,
                opacity = 1f,
                transform = "translate(0, 0)",
                clipPathId = "w8-clip"
            ) {
                rect(
                    x = 0f,
                    y = 0f,
                    width = 60f,
                    height = 60f,
                    rx = 4f,
                    ry = 4f,
                    id = "w8-rect",
                    className = "rect-cls",
                    fill = SvgPaint.GradientRef("w8-lg"),
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 2f,
                    opacity = 0.95f,
                    transform = "translate(2, 2)",
                    clipPathId = "w8-clip"
                ) {
                    fillGradient("w8-lg")
                    fillGradient("w8-lg", fallbackColor = RgbaColor.RED)
                    strokeColor(RgbaColor.BLUE)
                    strokeColor(RgbaColor.BLACK, width = 2f)
                    onClick { clickCount++ }
                }
                circle(
                    cx = 80f,
                    cy = 30f,
                    r = 15f,
                    id = "w8-circle",
                    className = "circle-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.GREEN),
                    stroke = SvgPaint.SolidColor(RgbaColor.WHITE),
                    strokeWidth = 1.5f,
                    opacity = 0.9f,
                    transform = "translate(1, 1)",
                    clipPathId = "w8-clip"
                ) {
                    fillColor(RgbaColor(0, 220, 0, 255))
                    stroke("navy")
                    stroke("navy", width = 2f)
                }
                ellipse(
                    cx = 30f,
                    cy = 85f,
                    rx = 18f,
                    ry = 10f,
                    id = "w8-ellipse",
                    className = "ellipse-cls",
                    fill = SvgPaint.GradientRef("w8-rg"),
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 1f,
                    opacity = 0.85f,
                    transform = "scale(1.0)",
                    clipPathId = "w8-clip"
                ) {
                    translate(2f)
                    translate(1f, 3f)
                    scale(1.1f)
                    scale(1.0f, 0.9f)
                    rotate(10f)
                    rotate(5f, 30f, 85f)
                    skewX(3f)
                    skewY(2f)
                    transform("translate(0, 0)")
                }
                line(
                    x1 = 5f,
                    y1 = 105f,
                    x2 = 55f,
                    y2 = 105f,
                    id = "w8-line",
                    className = "line-cls",
                    stroke = SvgPaint.SolidColor(RgbaColor.RED),
                    strokeWidth = 2f,
                    opacity = 0.8f,
                    transform = "translate(0, 0)",
                    clipPathId = "w8-clip"
                )
                polyline(
                    points = listOf(SvgPoint(5f, 110f), SvgPoint(20f, 115f), SvgPoint(35f, 110f)),
                    id = "w8-pl-list",
                    className = "pl-cls",
                    fill = SvgPaint.None,
                    stroke = SvgPaint.SolidColor(RgbaColor.BLUE),
                    strokeWidth = 1.5f,
                    opacity = 0.9f,
                    transform = "translate(0, 0)",
                    clipPathId = "w8-clip"
                )
                polyline(
                    points = "40,110 55,115 70,110",
                    id = "w8-pl-str",
                    className = "pl-str-cls",
                    fill = SvgPaint.None,
                    stroke = SvgPaint.SolidColor(RgbaColor.GREEN),
                    strokeWidth = 1.5f,
                    opacity = 0.9f,
                    transform = "translate(0, 0)",
                    clipPathId = "w8-clip"
                )
                polygon(
                    points = listOf(SvgPoint(70f, 70f), SvgPoint(95f, 70f), SvgPoint(82f, 95f)),
                    id = "w8-pg-list",
                    className = "pg-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.RED),
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 1f,
                    opacity = 0.9f,
                    transform = "translate(0, 0)",
                    clipPathId = "w8-clip"
                )
                polygon(
                    points = "75,95 95,95 85,112",
                    id = "w8-pg-str",
                    className = "pg-str-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.BLUE),
                    stroke = SvgPaint.SolidColor(RgbaColor.WHITE),
                    strokeWidth = 1f,
                    opacity = 0.85f,
                    transform = "translate(0, 0)",
                    clipPathId = "w8-clip"
                )
                path(
                    d = "M 5 5 L 25 5 L 25 25 Z",
                    id = "w8-path",
                    className = "path-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.GREEN),
                    fillRule = SvgFillRule.EVENODD,
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 1f,
                    opacity = 0.9f,
                    transform = "translate(0, 0)",
                    clipPathId = "w8-clip"
                ) {
                    fill("#ff8800")
                }
                text(
                    x = 10f,
                    y = 50f,
                    content = "W8",
                    fontSize = 14f,
                    fontFamily = "monospace",
                    fontWeight = "bold",
                    textAnchor = "start",
                    id = "w8-text",
                    className = "txt-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.BLACK),
                    stroke = SvgPaint.SolidColor(RgbaColor.WHITE),
                    strokeWidth = 0.5f,
                    opacity = 1f,
                    transform = "translate(0, 0)",
                    clipPathId = "w8-clip"
                )
                use(
                    href = "#w8-circle",
                    x = 5f,
                    y = 5f,
                    width = 16f,
                    height = 16f,
                    id = "w8-use",
                    className = "use-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.RED),
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 1f,
                    opacity = 0.75f,
                    transform = "translate(0, 0)",
                    clipPathId = "w8-clip"
                )
            }
        }

        expect(scene.id).toEqual("w8-scene")
        expect(scene.hasClass("w8-svg-cls")).toBe(true)
        expect(scene.defs.children.size).toEqual(6)
        expect(scene.findById("w8-lg") is SvgLinearGradient).toBe(true)
        expect(scene.findById("w8-rg") is SvgRadialGradient).toBe(true)
        expect(scene.findById("w8-clip") is SvgClipPath).toBe(true)
        expect(scene.findById("w8-grp") is SvgGroup).toBe(true)
        expect((scene.findById("w8-path") as SvgPath).fillRule).toEqual(SvgFillRule.EVENODD)
        expect((scene.findById("w8-text") as SvgText).text).toEqual("W8")
        expect((scene.findById("w8-use") as SvgUse).href).toEqual("#w8-circle")
        expect((scene.findById("w8-pl-list") as SvgPolyline).points.size).toEqual(3)
        expect((scene.findById("w8-pg-str") as SvgPolygon).points.size).toEqual(3)
        expect((scene.findById("w8-line") as SvgLine).x2).toEqual(55f)
        expect((scene.findById("w8-ellipse") as SvgEllipse).transformList).toEqual(listOf(SvgTransform.Translate(0f, 0f)))

        (scene.findById("w8-rect") as SvgRect).onClick?.invoke()
        expect(clickCount).toEqual(1)

        val buf = scene.renderToImageBuffer(120, 120)
        expect(buf.getPixel(81, 31).g > 150).toBe(true)

        // 3. Invalid stop colors throw IllegalArgumentException
        expect {
            buildSvg {
                defs {
                    linearGradient(id = "bad-lg") {
                        stop(0.2f, "not-a-valid-color")
                    }
                }
            }
        }.toThrow()
        expect {
            buildSvg {
                defs {
                    radialGradient(id = "bad-rg") {
                        stop(0.2f, "not-a-valid-color")
                    }
                }
            }
        }.toThrow()

        // 4. svgFromXml & AbstractContainer.svg / svgFromXml blank vs non-blank & defaults
        val xmlDef = svgFromXml("""<svg><circle id="xd" cx="4" cy="4" r="2"/></svg>""")
        expect(xmlDef.id).toBeNull()
        expect(xmlDef.style.width).toBeNull()

        val xmlFull = svgFromXml(
            svgMarkup = """<svg><rect id="xf" width="6" height="6"/></svg>""",
            id = "xml-id",
            classes = "xml-c",
            widthPx = 32,
            heightPx = 32
        ) {
            (findById("xf") as SvgRect).width = 8f
        }
        expect(xmlFull.id).toEqual("xml-id")
        expect(xmlFull.hasClass("xml-c")).toBe(true)
        expect(xmlFull.style.width).toEqual(CssLength.px(32))
        expect(xmlFull.style.height).toEqual(CssLength.px(32))
        expect((xmlFull.findById("xf") as SvgRect).width).toEqual(8f)

        val host = buildDiv {
            svg()
            svg(
                viewBox = SvgViewBox(0f, 0f, 40f, 40f),
                width = 40f,
                height = 40f,
                preserveAspectRatio = SvgPreserveAspectRatio.DEFAULT,
                id = "host-svg",
                classes = "host-svg-cls",
                widthPx = 40,
                heightPx = 40
            ) {
                circle(cx = 20f, cy = 20f, r = 10f, id = "hc")
            }
            svgFromXml("""<svg><line x1="0" y1="0" x2="10" y2="10"/></svg>""")
            svgFromXml(
                svgMarkup = """<svg><circle id="xc" cx="5" cy="5" r="3"/></svg>""",
                id = "host-xml",
                classes = "host-xml-cls",
                widthPx = 20,
                heightPx = 20
            )
        }
        expect(host.children.size).toEqual(4)
        expect((host.children[1] as Svg).id).toEqual("host-svg")
        expect((host.children[3] as Svg).id).toEqual("host-xml")
    }
}

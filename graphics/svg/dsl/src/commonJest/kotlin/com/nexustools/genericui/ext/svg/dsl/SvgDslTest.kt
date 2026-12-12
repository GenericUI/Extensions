package com.nexustools.genericui.ext.svg.dsl

import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.svg.*
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val svgDslSuite: JestSuiteNode = jestSuite("SvgDslTest") {

    it("buildStandaloneSvgWithDefsTransformsAndRender") {

        val vector = buildSvg(width = 100f, height = 100f, id = "logo") {
            viewBox(0f, 0f, 100f, 100f)
            defs {
                linearGradient(id = "grad", x1 = 0f, y1 = 0f, x2 = 1f, y2 = 0f) {
                    stop(0f, "#ff0000")
                    stop(1f, RgbaColor(0, 0, 255, 255))
                }
                clipPath(id = "clip-box") {
                    rect(x = 0f, y = 0f, width = 80f, height = 100f)
                }
            }
            rect(x = 0f, y = 0f, width = 100f, height = 100f, id = "backdrop", clipPathId = "clip-box") {
                fillGradient("grad")
            }
            g(id = "shapes", transform = "translate(10, 10)") {
                circle(cx = 20f, cy = 20f, r = 10f, id = "orb") {
                    fillColor(RgbaColor(0, 255, 0, 255))
                }
                polygon(points = "40,10 60,10 50,30", id = "tri") {
                    fill("#ffffff")
                }
                line(x1 = 0f, y1 = 50f, x2 = 60f, y2 = 50f) {
                    stroke("#ffff00", width = 3f)
                }
                text(x = 5f, y = 75f, content = "GO", fontSize = 16f) {
                    fill("#000000")
                }
            }
        }

        expect(vector.defs.children.size).toEqual(2)
        expect(vector.findById("orb") is SvgCircle).toBe(true)
        expect(vector.findById("tri") is SvgPolygon).toBe(true)
        val buf = vector.renderToImageBuffer(100, 100)
        // Left gradient clipped area vs clipped-out area at x = 90
        expect(buf.getPixel(5, 95).r > 200).toBe(true)
        expect(buf.getPixel(90, 95).a).toEqual(0)

        // Green orb translated by (10, 10) from cx=20, cy=20 -> (30, 30)
        expect(buf.getPixel(30, 30).g > 240).toBe(true)
        expect(vector.hitTest(30f, 30f, 100f, 100f) === vector.findById("orb")).toBe(true)
        expect(vector.hitTest(90f, 95f, 100f, 100f)).toBeNull()

    }


    it("mountSvgInsideGenericUiContainerDsl") {

        val container = buildDiv(id = "root") {
            svg(viewBox = SvgViewBox(0f, 0f, 50f, 50f), id = "inline-icon", widthPx = 50, heightPx = 50) {
                path("M 5 5 L 45 5 L 45 45 Z", id = "wing") {
                    fill("red")
                }
            }
            svgFromXml("""<svg viewBox="0 0 20 20"><circle id="dot" cx="10" cy="10" r="5" fill="blue"/></svg>""") {
                val dot = findById("dot") as SvgCircle
                dot.r = 8f
            }
        }

        expect(container.children.size).toEqual(2)
        val first = (container.children[0]).also { expect(it is Svg).toBe(true) } as Svg
        expect(first.id).toEqual("inline-icon")
        expect(first.style.width).toEqual(CssLength.px(50))
        expect(first.findById("wing") is SvgPath).toBe(true)
        val second = (container.children[1]).also { expect(it is Svg).toBe(true) } as Svg
        val dot = (second.findById("dot")).also { expect(it is SvgCircle).toBe(true) } as SvgCircle
        expect(dot.r).toEqual(8f)

    }

    it("exercisesAllSvgDslElementAndTransformHelpers") {
        var clicked = 0
        val doc = buildSvg(
            viewBox = SvgViewBox(0f, 0f, 120f, 120f),
            width = 120f,
            height = 120f,
            id = "full-dsl",
            classes = "vector-scene",
            widthPx = 120,
            heightPx = 120
        ) {
            defs {
                radialGradient(id = "rg", cx = 0.5f, cy = 0.5f, r = 0.5f) {
                    stop(0f, "#ffffff")
                    stop(1f, RgbaColor(0, 128, 255, 255), opacity = 0.9f)
                }
            }
            ellipse(cx = 40f, cy = 40f, rx = 20f, ry = 12f, id = "ell", fill = SvgPaint.GradientRef("rg")) {
                strokeColor(RgbaColor.BLACK, width = 2f)
                translate(5f, 5f)
                scale(1.1f)
                rotate(10f)
                skewX(2f)
                skewY(1f)
                onClick { clicked++ }
            }
            polyline(points = "10,90 30,70 50,90", id = "pl") {
                stroke("green", width = 3f)
            }
            polygon(points = listOf(SvgPoint(70f, 70f), SvgPoint(100f, 70f), SvgPoint(85f, 100f)), id = "pg") {
                fill("purple")
                transform("translate(2, 2)")
            }
            use(href = "#ell", x = 30f, y = 10f, width = 20f, height = 20f, id = "u")
        }

        expect(doc.hasClass("vector-scene")).toBe(true)
        expect(doc.findById("rg") is SvgRadialGradient).toBe(true)
        val ell = doc.findById("ell") as SvgEllipse
        expect(ell.transformList.size).toEqual(5)
        ell.onClick?.invoke()
        expect(clicked).toEqual(1)
        expect(doc.findById("pl") is SvgPolyline).toBe(true)
        expect(doc.findById("pg") is SvgPolygon).toBe(true)
        expect(doc.findById("u") is SvgUse).toBe(true)
    }

    it("exercisesEveryDslBuilderDefaultAndExplicitOverloadsAndErrorBranches") {
        // Standalone buildSvg default & explicit optional parameters
        val emptyDefaultSvg = buildSvg {}
        expect(emptyDefaultSvg.children.isEmpty()).toBe(true)

        var badLinearErr: Throwable? = null
        var badRadialErr: Throwable? = null

        val richSvg = buildSvg(
            viewBox = SvgViewBox(0f, 0f, 200f, 200f),
            width = 200f,
            height = 200f,
            preserveAspectRatio = SvgPreserveAspectRatio(
                SvgPreserveAspectRatio.Align.X_MAX_Y_MAX,
                SvgPreserveAspectRatio.MeetOrSlice.SLICE
            ),
            id = "rich-svg",
            classes = "alpha beta",
            widthPx = 200,
            heightPx = 200
        ) {
            viewBox(0f, 0f, 200f, 200f)
            defs {
                linearGradient()
                linearGradient(
                    id = "lg-user",
                    x1 = 0f,
                    y1 = 0f,
                    x2 = 200f,
                    y2 = 0f,
                    gradientUnits = SvgGradientUnits.USER_SPACE_ON_USE,
                    spreadMethod = "reflect"
                ) {
                    stop(0f, RgbaColor.RED, opacity = 0.8f)
                    stop(1f, "#00ff00", opacity = 0.9f)
                    try {
                        stop(0.5f, "not-a-color-xyz")
                    } catch (t: IllegalArgumentException) {
                        badLinearErr = t
                    }
                }
                radialGradient()
                radialGradient(
                    id = "rg-user",
                    cx = 50f,
                    cy = 50f,
                    r = 40f,
                    fx = 45f,
                    fy = 45f,
                    gradientUnits = SvgGradientUnits.USER_SPACE_ON_USE,
                    spreadMethod = "repeat"
                ) {
                    stop(0f, RgbaColor.WHITE, opacity = 1f)
                    stop(1f, "blue", opacity = 0.5f)
                    try {
                        stop(0.5f, "bad-radial-color")
                    } catch (t: IllegalArgumentException) {
                        badRadialErr = t
                    }
                }
                clipPath()
                clipPath(id = "cp-obj", clipPathUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }

            // Default parameter calls
            g {}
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

            // Fully populated calls exercising every mountSvgElement branch
            val group = g(
                id = "grp-full",
                className = "grp-cls",
                fill = SvgPaint.SolidColor(RgbaColor.RED),
                stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                strokeWidth = 2f,
                opacity = 0.9f,
                transform = "translate(5, 5)",
                clipPathId = "cp-obj"
            ) {
                rect(
                    x = 1f,
                    y = 2f,
                    width = 30f,
                    height = 20f,
                    rx = 3f,
                    ry = 4f,
                    id = "r-full",
                    className = "shape",
                    fill = SvgPaint.GradientRef("lg-user"),
                    stroke = SvgPaint.SolidColor(RgbaColor.BLUE),
                    strokeWidth = 1.5f,
                    opacity = 0.85f,
                    transform = "scale(1.1)",
                    clipPathId = "cp-obj"
                ) {
                    fillGradient("lg-user", fallbackColor = RgbaColor.RED)
                    strokeColor(RgbaColor.BLACK)
                    stroke("green")
                    translate(3f)
                    scale(1.2f, 0.8f)
                    rotate(15f, 10f, 10f)
                }
                circle(
                    cx = 40f,
                    cy = 40f,
                    r = 12f,
                    id = "c-full",
                    className = "dot",
                    fill = SvgPaint.SolidColor(RgbaColor.GREEN),
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 1f,
                    opacity = 0.7f,
                    transform = "rotate(5)",
                    clipPathId = "cp-obj"
                )
                ellipse(
                    cx = 80f,
                    cy = 40f,
                    rx = 14f,
                    ry = 8f,
                    id = "e-full",
                    className = "oval",
                    fill = SvgPaint.GradientRef("rg-user"),
                    stroke = SvgPaint.SolidColor(RgbaColor.RED),
                    strokeWidth = 1f,
                    opacity = 0.75f,
                    transform = "skewX(2)",
                    clipPathId = "cp-obj"
                )
                line(
                    x1 = 0f,
                    y1 = 0f,
                    x2 = 20f,
                    y2 = 20f,
                    id = "l-full",
                    className = "edge",
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 2f,
                    opacity = 0.8f,
                    transform = "skewY(1)",
                    clipPathId = "cp-obj"
                )
                polyline(
                    points = listOf(SvgPoint(0f, 0f), SvgPoint(10f, 20f)),
                    id = "pl-list",
                    className = "pl-cls",
                    fill = SvgPaint.None,
                    stroke = SvgPaint.SolidColor(RgbaColor.BLUE),
                    strokeWidth = 1f,
                    opacity = 0.9f,
                    transform = "translate(1, 2)",
                    clipPathId = "cp-obj"
                )
                polyline(
                    points = "0,10 10,20 20,10",
                    id = "pl-str",
                    className = "pl-cls2",
                    fill = SvgPaint.None,
                    stroke = SvgPaint.SolidColor(RgbaColor.GREEN),
                    strokeWidth = 2f,
                    opacity = 0.6f,
                    transform = "translate(2, 3)",
                    clipPathId = "cp-obj"
                )
                polygon(
                    points = listOf(SvgPoint(0f, 0f), SvgPoint(20f, 0f), SvgPoint(10f, 20f)),
                    id = "pg-list",
                    className = "pg-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.RED),
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 1f,
                    opacity = 0.95f,
                    transform = "translate(1, 1)",
                    clipPathId = "cp-obj"
                )
                polygon(
                    points = "5,5 25,5 15,25",
                    id = "pg-str",
                    className = "pg-cls2",
                    fill = SvgPaint.SolidColor(RgbaColor.BLUE),
                    stroke = SvgPaint.SolidColor(RgbaColor.WHITE),
                    strokeWidth = 1.5f,
                    opacity = 0.8f,
                    transform = "scale(1.05)",
                    clipPathId = "cp-obj"
                )
                path(
                    d = "M 0 0 L 20 0 L 20 20 Z M 5 5 L 15 5 L 15 15 Z",
                    id = "p-full",
                    className = "path-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.RED),
                    fillRule = SvgFillRule.EVENODD,
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 1f,
                    opacity = 0.9f,
                    transform = "translate(2, 2)",
                    clipPathId = "cp-obj"
                )
                text(
                    x = 12f,
                    y = 24f,
                    content = "Hello",
                    fontSize = 18f,
                    fontFamily = "monospace",
                    fontWeight = "bold",
                    textAnchor = "middle",
                    id = "t-full",
                    className = "txt-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.BLACK),
                    stroke = SvgPaint.SolidColor(RgbaColor.WHITE),
                    strokeWidth = 0.5f,
                    opacity = 0.88f,
                    transform = "translate(0, 1)",
                    clipPathId = "cp-obj"
                )
                use(
                    href = "#c-full",
                    x = 10f,
                    y = 10f,
                    width = 24f,
                    height = 24f,
                    id = "u-full",
                    className = "use-cls",
                    fill = SvgPaint.SolidColor(RgbaColor.BLUE),
                    stroke = SvgPaint.SolidColor(RgbaColor.BLACK),
                    strokeWidth = 1f,
                    opacity = 0.7f,
                    transform = "translate(1, 0)",
                    clipPathId = "cp-obj"
                )
            }
            expect(group.children.size).toEqual(11)
        }

        expect(badLinearErr is IllegalArgumentException).toBe(true)
        expect(badRadialErr is IllegalArgumentException).toBe(true)
        expect(richSvg.findById("p-full")?.let { (it as SvgPath).fillRule }).toEqual(SvgFillRule.EVENODD)

        // Standalone svgFromXml with all options vs defaults + container svg/svgFromXml overloads
        val parsedFull = svgFromXml(
            svgMarkup = """<svg viewBox="0 0 10 10"><rect x="1" y="1" width="8" height="8" fill="#112233"/></svg>""",
            id = "xml-full",
            classes = "xml-cls",
            widthPx = 40,
            heightPx = 40
        ) {}
        expect(parsedFull.id).toEqual("xml-full")
        expect(parsedFull.hasClass("xml-cls")).toBe(true)
        expect(parsedFull.style.width).toEqual(CssLength.px(40))

        val parsedDefault = svgFromXml("""<svg><circle cx="2" cy="2" r="1"/></svg>""")
        expect(parsedDefault.children.size).toEqual(1)

        val host = buildDiv(id = "dsl-host") {
            svg {}
            svg(
                viewBox = SvgViewBox(0f, 0f, 30f, 30f),
                width = 30f,
                height = 30f,
                preserveAspectRatio = SvgPreserveAspectRatio.DEFAULT,
                id = "mounted-full",
                classes = "mounted-cls",
                widthPx = 30,
                heightPx = 30
            ) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f)
            }
            svgFromXml("""<svg><line x1="0" y1="0" x2="5" y2="5"/></svg>""")
            svgFromXml(
                svgMarkup = """<svg><rect width="4" height="4"/></svg>""",
                id = "mounted-xml",
                classes = "xml-mounted",
                widthPx = 16,
                heightPx = 16
            ) {}
        }
        expect(host.children.size).toEqual(4)
    }
}

package com.nexustools.genericui.ext.svg.dsl

import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.SvgCircle
import com.nexustools.genericui.ext.svg.SvgFillRule
import com.nexustools.genericui.ext.svg.SvgGradientUnits
import com.nexustools.genericui.ext.svg.SvgLine
import com.nexustools.genericui.ext.svg.SvgLinearGradient
import com.nexustools.genericui.ext.svg.SvgPaint
import com.nexustools.genericui.ext.svg.SvgPath
import com.nexustools.genericui.ext.svg.SvgPoint
import com.nexustools.genericui.ext.svg.SvgRadialGradient
import com.nexustools.genericui.ext.svg.SvgRect
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val svgDslCoverageSuite: JestSuiteNode = jestSuite("SvgDslCoverageTest") {

    it("covers radialGradient and linearGradient stop default opacity and color overloads") {
        val scene = buildSvg(width = 60f, height = 60f) {
            viewBox(0f, 0f, 60f, 60f)
            defs {
                linearGradient(id = "lg-def") {
                    // RgbaColor overload with default opacity = 1f
                    stop(0f, RgbaColor.RED)
                    // String overload with default opacity = 1f
                    stop(1f, "#0000ff")
                }
                radialGradient(id = "rg-def") {
                    // RgbaColor overload with default opacity = 1f (exercises stop$default)
                    stop(0f, RgbaColor.GREEN)
                    // String overload with default opacity = 1f
                    stop(1f, "yellow")
                }
            }
            rect(x = 0f, y = 0f, width = 30f, height = 60f, id = "left") {
                fillGradient("lg-def")
            }
            rect(x = 30f, y = 0f, width = 30f, height = 60f, id = "right") {
                fillGradient("rg-def", fallbackColor = RgbaColor.BLACK)
            }
        }

        val lg = scene.findById("lg-def") as SvgLinearGradient
        expect(lg.stops.size).toEqual(2)
        expect(lg.stops[0].opacity).toEqual(1f)
        expect(lg.stops[1].opacity).toEqual(1f)

        val rg = scene.findById("rg-def") as SvgRadialGradient
        expect(rg.stops.size).toEqual(2)
        expect(rg.stops[0].color).toEqual(RgbaColor.GREEN)
        expect(rg.stops[0].opacity).toEqual(1f)
        expect(rg.stops[1].opacity).toEqual(1f)

        val buf = scene.renderToImageBuffer(60, 60)
        // Left rect spans x=[0,30): RgbaColor.RED (r=220) at x=0 -> #0000ff (b=255) at x=30
        expect(buf.getPixel(1, 30).r > 200).toBe(true)
        expect(buf.getPixel(28, 30).b > 200).toBe(true)
        // Right rect spans x=[30,60): radialGradient centered at (45,30) with RgbaColor.GREEN (25,135,84) -> yellow (255,255,0)
        val radialCenter = buf.getPixel(45, 30)
        expect(radialCenter.g > 120 && radialCenter.g > radialCenter.r && radialCenter.g > radialCenter.b).toBe(true)
        expect(buf.getPixel(58, 30).r > 200).toBe(true)
    }

    it("covers blank vs null vs set attributes across buildSvg svgFromXml container svg and mountSvgElement") {
        val blankStandalone = buildSvg(
            classes = "   ",
            id = "   ",
            widthPx = null,
            heightPx = 48
        ) {
            rect(
                x = 1f,
                y = 2f,
                width = 10f,
                height = 10f,
                id = "   ",
                className = "   ",
                fill = null,
                stroke = null,
                strokeWidth = null,
                opacity = null,
                transform = "   ",
                clipPathId = "   "
            ) {
                strokeColor(RgbaColor.BLUE)
                translate(2f)
                scale(2f)
                rotate(45f)
            }
            line(x1 = 0f, y1 = 0f, x2 = 10f, y2 = 10f, id = "line-str") {
                stroke("#112233")
            }
            path(d = "M 0 0 L 10 0 L 10 10 Z", fillRule = null, id = "path-null-rule")
            path(d = "M 0 0 L 8 0 L 8 8 Z", fillRule = SvgFillRule.NONZERO, id = "path-nonzero")
            polyline(points = listOf(SvgPoint(0f, 0f), SvgPoint(5f, 5f)), id = "poly-pts")
            polygon(points = listOf(SvgPoint(0f, 0f), SvgPoint(8f, 0f), SvgPoint(4f, 8f)), id = "pg-pts")
        }

        expect(blankStandalone.id).toBeNull()
        expect(blankStandalone.style.width).toBeNull()
        expect(blankStandalone.style.height).toEqual(CssLength.px(48))

        val r = blankStandalone.children[0] as SvgRect
        expect(r.id).toBeNull()
        expect(r.stroke).toEqual(SvgPaint.SolidColor(RgbaColor.BLUE))
        expect(r.transformList.size).toEqual(3)

        val l = blankStandalone.findById("line-str") as SvgLine
        expect(l.stroke is SvgPaint.SolidColor).toBe(true)

        val pNull = blankStandalone.findById("path-null-rule") as SvgPath
        expect(pNull.fillRule).toEqual(SvgFillRule.NONZERO)

        val xmlBlank = svgFromXml(
            svgMarkup = """<svg viewBox="0 0 10 10"><circle id="c1" cx="5" cy="5" r="3"/></svg>""",
            id = "   ",
            classes = "   ",
            widthPx = 32,
            heightPx = null
        )
        expect(xmlBlank.id).toBeNull()
        expect(xmlBlank.style.width).toEqual(CssLength.px(32))
        expect(xmlBlank.style.height).toBeNull()
        expect(xmlBlank.findById("c1") is SvgCircle).toBe(true)

        val host = buildDiv {
            svg(
                widthPx = 64,
                heightPx = null,
                id = "   ",
                classes = "   "
            ) {
                defs {
                    clipPath(id = "cp", clipPathUnits = SvgGradientUnits.USER_SPACE_ON_USE) {
                        rect(0f, 0f, 20f, 20f)
                    }
                }
                circle(cx = 10f, cy = 10f, r = 5f, clipPathId = "cp")
            }
            svgFromXml(
                svgMarkup = """<svg><rect id="xr" width="5" height="5"/></svg>""",
                id = "   ",
                classes = "   ",
                widthPx = null,
                heightPx = 24
            )
        }

        expect(host.children.size).toEqual(2)
        val mountedSvg = host.children[0] as Svg
        expect(mountedSvg.style.width).toEqual(CssLength.px(64))
        expect(mountedSvg.style.height).toBeNull()
        val mountedXml = host.children[1] as Svg
        expect(mountedXml.style.width).toBeNull()
        expect(mountedXml.style.height).toEqual(CssLength.px(24))
    }
}

package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave9SvgCoverageSuite: JestSuiteNode = jestSuite("Wave9SvgCoverageTest") {

    it("covers SVG element default constructors, SvgTransform matrix conversions, and SvgPathCommand defaults") {
        val r = SvgRect()
        val c = SvgCircle()
        val e = SvgEllipse()
        val l = SvgLine()
        val poly = SvgPolygon()
        val pl = SvgPolyline()
        val p = SvgPath()
        val t = SvgText()
        val u = SvgUse()
        val lg = SvgLinearGradient()
        val rg = SvgRadialGradient()
        val stop = SvgGradientStop()
        val cp = SvgClipPath()
        val flt = SvgFilter()
        val fBlur = SvgFeGaussianBlur()
        val fCm = SvgFeColorMatrix()
        val fOff = SvgFeOffset()
        val fFl = SvgFeFlood()
        val fDs = SvgFeDropShadow()
        val fo = SvgForeignObject()
        val defs = SvgDefs()

        expect(r.width).toEqual(0f)
        expect(c.r).toEqual(0f)
        expect(e.rx).toEqual(0f)
        expect(l.x2).toEqual(0f)
        expect(poly.points.size).toEqual(0)
        expect(pl.points.size).toEqual(0)
        expect(p.commands.size).toEqual(0)
        expect(t.text).toEqual("")
        expect(u.targetId).toEqual("")
        expect(lg.x2).toEqual(1f)
        expect(rg.r).toEqual(0.5f)
        expect(stop.offset).toEqual(0f)
        expect(cp.tagName).toEqual("clipPath")
        expect(flt.tagName).toEqual("filter")
        expect(fBlur.stdDeviationX).toEqual(0f)
        expect(fCm.type).toEqual("matrix")
        expect(fOff.dx).toEqual(0f)
        expect(fFl.floodOpacity).toEqual(1f)
        expect(fDs.dx).toEqual(2f)
        expect(fo.contentHtml).toEqual("")
        expect(defs.tagName).toEqual("defs")

        // SvgTransform matrix/scale/rotate/skewX/skewY
        val transforms = listOf(
            SvgTransform.translate(5f),
            SvgTransform.scale(2f),
            SvgTransform.rotate(45f, 10f, 10f),
            SvgTransform.skewX(15f),
            SvgTransform.skewY(15f),
            SvgTransform.matrix(1f, 0.1f, 0.2f, 1f, 3f, 4f)
        )
        for (tr in transforms) {
            expect(tr.toMatrix().a.isFinite()).toBe(true)
            expect(tr.toSvgString().isNotEmpty()).toBe(true)
        }

        // SvgPathCommand defaults
        val cmds = listOf(
            SvgPathCommand.MoveTo(1f, 2f),
            SvgPathCommand.LineTo(3f, 4f),
            SvgPathCommand.HorizontalLineTo(5f),
            SvgPathCommand.VerticalLineTo(6f),
            SvgPathCommand.QuadraticBezierTo(1f, 2f, 3f, 4f),
            SvgPathCommand.CubicBezierTo(1f, 2f, 3f, 4f, 5f, 6f),
            SvgPathCommand.SmoothCubicBezierTo(3f, 4f, 5f, 6f),
            SvgPathCommand.SmoothQuadraticBezierTo(5f, 6f),
            SvgPathCommand.ArcTo(5f, 5f, 0f, false, true, 10f, 10f),
            SvgPathCommand.ClosePath
        )
        for (cmd in cmds) {
            expect(cmd.toSvgString().isNotEmpty()).toBe(true)
        }
    }

    it("covers SvgSoftwareRasterizer EVENODD fill, clipPath on group/use/foreignObject/text, dash/join/cap edge cases, and flood filter bounds") {
        val xml = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 120 120">
              <defs>
                <rect id="src-box" x="10" y="10" width="20" height="20" fill="#ff0000" />
                <clipPath id="cp-small"><rect x="15" y="15" width="10" height="10" /></clipPath>
                <linearGradient id="lg-user" gradientUnits="userSpaceOnUse" x1="0" y1="0" x2="40" y2="0">
                  <stop offset="0" stop-color="#ff0000" />
                  <stop offset="1" stop-color="#0000ff" />
                </linearGradient>
                <filter id="f-user-flood" filterUnits="userSpaceOnUse" x="5" y="5" width="30" height="30">
                  <feFlood flood-color="#00ff00" flood-opacity="0.5" />
                </filter>
                <filter id="f-nobounds-flood" filterUnits="userSpaceOnUse" x="0" y="0" width="40" height="40">
                  <feGaussianBlur stdDeviation="1" />
                </filter>
              </defs>
              <g id="g-clipped" clip-path="url(#cp-small)">
                <rect x="10" y="10" width="20" height="20" fill="url(#lg-user)" />
              </g>
              <use id="u-plain" href="#src-box" />
              <use id="u-clipped" href="#src-box" clip-path="url(#cp-small)" />
              <text id="t-clipped" x="50" y="30" font-size="14" clip-path="url(#cp-small)">Clip</text>
              <foreignObject id="fo-clipped" x="50" y="40" width="30" height="20" clip-path="url(#cp-small)"><div>Hi</div></foreignObject>
              <rect x="5" y="5" width="25" height="25" fill="#123456" filter="url(#f-user-flood)" data-custom="val" />
              <polygon points="50,70 90,70 55,105 70,55 85,105" fill="#ffaa00" fill-rule="evenodd" />
              <path d="M 10 80 L 40 80 L 12 82 Z" fill="none" stroke="#00aa00" stroke-width="4" stroke-linejoin="miter" stroke-linecap="round" stroke-dasharray="3,2,5" />
              <path d="M 10 95 L 40 95 L 25 110" fill="none" stroke="#aa00aa" stroke-width="3" stroke-linejoin="bevel" stroke-linecap="round" stroke-dasharray="none" />
              <path d="M 90 10 Z" fill="none" stroke="#111111" stroke-width="4" stroke-linecap="round" />
              <unknownTag />
            </svg>
        """.trimIndent()

        val svg = Svg.fromXml(xml)
        val rendered = svg.renderToImageBuffer(120, 120)
        expect(rendered.width).toEqual(120)

        // Hit-test outside clipPath on group, use, text, foreignObject, and rounded rect corner
        expect(svg.hitTest(12f, 12f, 120f, 120f)).toBeNotNull() // hits u-plain at (12, 12)
        expect(svg.hitTest(55f, 25f, 120f, 120f)).toBeNull() // outside cp-small for t-clipped
        expect(svg.hitTest(60f, 50f, 120f, 120f)).toBeNull() // outside cp-small for fo-clipped

        // Round-trip serialize empty/self-closing elements & custom attributes
        val outXml = SvgXmlSerializer.serialize(svg)
        expect(outXml.contains("gradientUnits=\"userSpaceOnUse\"")).toBe(true)
        expect(outXml.contains("data-custom=\"val\"")).toBe(true)
        expect(outXml.contains("<feFlood")).toBe(true)
        expect(outXml.contains("<use")).toBe(true)

        // Standalone SvgElement custom attribute & empty children serialization
        val standalone = Svg(viewBox = SvgViewBox(0f, 0f, 50f, 50f)).apply {
            defs.addChild(SvgFilter(id = "sf").apply {
                addChild(SvgFeGaussianBlur(1.5f))
                addChild(SvgFeDropShadow(1f, 1f, 2f))
                addChild(SvgFeFlood(RgbaColor.RED, 0.5f))
            })
            addChild(SvgRect(0f, 0f, 10f, 10f).apply { attributes["data-tag"] = "1" })
            addChild(SvgUse(href = "#sf"))
        }
        val sXml = SvgXmlSerializer.serialize(standalone)
        expect(sXml.contains("data-tag=\"1\"")).toBe(true)

        // SvgColorParser rgb/rgba/hsl & invalid cases
        expect(SvgColorParser.parse("rgb(10, 20, 30)")).toBeNotNull()
        expect(SvgColorParser.parse("unknown-color-token")).toBeNull()
        expect(SvgPaint.parse("url(#missing)")).toEqual(SvgPaint.GradientRef("missing"))
    }
}

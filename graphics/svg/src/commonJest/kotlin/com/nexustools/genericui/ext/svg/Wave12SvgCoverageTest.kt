package com.nexustools.genericui.ext.svg

import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave12SvgCoverageSuite: JestSuiteNode = jestSuite("Wave12SvgCoverageTest") {

    it("covers SvgDocumentParser nested defs, SvgXmlSerializer empty tags, SvgDefs, SvgFilter, SvgPathParser, SvgColorParser, and SvgPreserveAspectRatio", timeoutMs = 15_000L) {
        // SvgDocumentParser nested <defs> inside <g> + SvgDefs attachOwner & findByIdRecursive miss
        val parsed = Svg.fromXml(
            """
            <svg width="64" height="64" viewBox="0 0 64 64">
                <g id="wrap">
                    <defs id="nestedDefs">
                        <rect id="defRect" x="2" y="2" width="10" height="10" fill="hsl(120, 0.5, 0.5)"/>
                    </defs>
                    <use href="#defRect"/>
                </g>
            </svg>
            """.trimIndent()
        )
        expect(parsed.findById("defRect")).toBeNotNull()
        expect(parsed.defs.findById("nonexistent_id")).toBeNull()
        val extraDefs = SvgDefs().apply { addChild(SvgRect(width = 4f, height = 4f).apply { id = "extraR" }) }
        parsed.addChild(extraDefs)
        expect(parsed.findById("missing_everywhere")).toBeNull()

        // SvgXmlSerializer: toXml() default, gradientUnits userSpaceOnUse, empty foreignObject/linearGradient/radialGradient/g
        val serSvg = Svg(svgWidth = 40f, svgHeight = 40f).apply {
            defs.addChild(SvgLinearGradient(gradientUnits = SvgGradientUnits.USER_SPACE_ON_USE).apply { id = "lgEmpty" })
            defs.addChild(SvgRadialGradient(gradientUnits = SvgGradientUnits.USER_SPACE_ON_USE).apply { id = "rgEmpty" })
            addChild(SvgForeignObject(x = 0f, y = 0f, width = 10f, height = 10f, contentHtml = ""))
            addChild(SvgGroup().apply { id = "emptyG" })
        }
        val compactXml = serSvg.toXml()
        expect(compactXml.contains("gradientUnits=\"userSpaceOnUse\"")).toBe(true)
        expect(compactXml.contains("<foreignObject")).toBe(true)
        expect(compactXml.contains("<g id=\"emptyG\"/>")).toBe(true)

        // SvgFilter insertChild re-index same parent + SvgFeGaussianBlur setStdDeviation default
        val flt = SvgFilter().apply { id = "flt1" }
        val blur = SvgFeGaussianBlur().apply { setStdDeviation(2.5f) }
        flt.addChild(blur)
        flt.insertChild(0, blur)
        expect(flt.children.size).toEqual(1)
        expect(blur.stdDeviationY).toEqual(2.5f)

        // SvgElement default getters + Svg querySelector + SvgTransform.AffineMatrix default ctor
        val rawPath = SvgPath()
        expect(rawPath.strokeOpacity).toEqual(1f)
        expect(rawPath.strokeLinecap).toEqual(SvgStrokeLinecap.BUTT)
        expect(rawPath.strokeLinejoin).toEqual(SvgStrokeLinejoin.MITER)
        expect(rawPath.strokeDashoffset).toEqual(0f)
        expect(rawPath.resolveSubpaths().isEmpty()).toBe(true)
        expect(parsed.querySelectorAll("rect").isNotEmpty()).toBe(true)
        val ident = SvgTransform.AffineMatrix(1f, 0f, 0f, 1f)
        expect(ident.mapX(5f, 6f)).toEqual(5f)

        // SvgPreserveAspectRatio Align.NONE + defer prefix
        val parDefer = SvgPreserveAspectRatio.parse("defer none")
        expect(parDefer?.align).toEqual(SvgPreserveAspectRatio.Align.NONE)
        val mNone = parDefer!!.computeViewportMatrix(SvgViewBox(0f, 0f, 10f, 10f), 40f, 20f)
        expect(mNone.e + 0f).toEqual(0f)
        expect(mNone.a).toEqual(4f)

        // SvgPathParser: unknown command break, degenerate quad/cubic (lenSq < 1e-8), arc sweep=1 negative dTheta
        val parsedCmds = SvgPathParser.parseCommands("M 10 10 Q 12 12 10 10 C 12 12 14 14 10 10 A 10 10 0 0 1 20 10 Z @")
        expect(parsedCmds.isNotEmpty()).toBe(true)
        val subpaths = SvgPathParser.flattenSubpaths(parsedCmds, tolerance = 0.25f)
        expect(subpaths.isNotEmpty()).toBe(true)

        // SvgColorParser parsePercent01 non-% fallback in hsl()
        val hslColor = SvgColorParser.parse("hsl(120, 0.5, 0.5)")
        expect(hslColor).toBeNotNull()
    }

    it("covers SvgSoftwareRasterizer evenodd fill, dashed strokes, miter limits, 1D blur, feFlood empty alpha, gradients, clipPath hitTest, and builtin dot glyphs", timeoutMs = 15_000L) {
        val svg = Svg.fromXml(
            """
            <svg width="80" height="80" viewBox="0 0 80 80">
                <defs>
                    <linearGradient id="lgZeroW" x1="0" y1="0" x2="0" y2="1">
                        <stop offset="0" stop-color="#ff0000"/>
                        <stop offset="1" stop-color="#0000ff"/>
                    </linearGradient>
                    <radialGradient id="rgFocal" gradientUnits="userSpaceOnUse" cx="40" cy="40" r="20" fx="30" fy="40">
                        <stop offset="0.2" stop-color="#ff0000"/>
                        <stop offset="0.8" stop-color="#00ff00"/>
                    </radialGradient>
                    <clipPath id="clipUse">
                        <use href="#clipRect"/>
                    </clipPath>
                    <mask id="maskUse">
                        <use href="#clipRect"/>
                    </mask>
                    <rect id="clipRect" x="5" y="5" width="30" height="30" rx="6" ry="6"/>
                    <filter id="blurH" filterUnits="userSpaceOnUse" x="0" y="0" width="80" height="80">
                        <feGaussianBlur stdDeviation="2 0"/>
                    </filter>
                    <filter id="floodEmpty">
                        <feFlood flood-color="#112233" flood-opacity="0.5"/>
                    </filter>
                </defs>
                <path id="evenOddPath" d="M 5 5 L 25 5 L 25 25 L 5 25 Z M 10 10 L 20 10 L 20 20 L 10 20 Z" fill="#ff0000" fill-rule="evenodd" clip-path="url(#clipUse)"/>
                <polygon id="closedPoly" points="40,5 60,5 60,25 40,5" fill="#00ff00" mask="url(#maskUse)"/>
                <path id="dashedStroke" d="M 5 35 L 45 35" stroke="#0000ff" stroke-width="3" stroke-dasharray="4 4"/>
                <path id="miterEdge" d="M 5 50 L 25 50 L 5 50 M 30 50 L 55 52 L 30 54" fill="none" stroke="#ff00ff" stroke-width="4" stroke-linejoin="miter"/>
                <line id="zeroGradLine" x1="65" y1="10" x2="65" y2="30" stroke="url(#lgZeroW)" stroke-width="2"/>
                <rect id="radialRect" x="20" y="25" width="40" height="40" fill="url(#rgFocal)"/>
                <rect id="blurRect" x="5" y="60" width="20" height="10" fill="#228844" filter="url(#blurH)"/>
                <rect id="emptyFloodRect" x="0" y="0" width="20" height="20" fill="none" filter="url(#floodEmpty)"/>
                <line id="zeroLenLine" x1="70" y1="70" x2="70" y2="70" stroke="#111111" stroke-width="6"/>
                <text x="10" y="75" font-size="10">i.!</text>
            </svg>
            """.trimIndent()
        )
        // Add defs/filter directly to svg children to cover non-drawable skip in renderNode & hitTest
        svg.addChild(SvgDefs())
        svg.addChild(SvgFilter().apply { id = "topFilter" })

        val buf = svg.renderToImageBuffer(80, 80)
        expect(buf.width).toEqual(80)
        expect(buf.height).toEqual(80)

        // Hit-tests: rounded rect inside mid-band & bottom-corner, zero-length stroked line, clipPath use, filter skip
        expect(svg.hitTest(8f, 20f, 80f, 80f)).toBeNotNull()
        expect(svg.hitTest(8f, 33f, 80f, 80f)).toBeNull()
        expect(svg.hitTest(70f, 70f, 80f, 80f)).toBeNotNull()
        val clipRectOnly = Svg.fromXml(
            """
            <svg width="40" height="40">
                <rect id="rr" x="0" y="0" width="30" height="30" rx="8" ry="8" fill="#000"/>
            </svg>
            """.trimIndent()
        )
        expect(clipRectOnly.hitTest(3f, 15f, 40f, 40f)).toBeNotNull()
        expect(clipRectOnly.hitTest(3f, 27f, 40f, 40f)).toBeNotNull()
    }
}

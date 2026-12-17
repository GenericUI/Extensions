package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val svgParserPathAndFontSuite: JestSuiteNode = jestSuite("SvgParserPathAndFontTest") {

    it("parsesAndFlattensAllSvgPathCommandsIncludingImplicitRelativeArcsAndBeziers") {
        expect(SvgPathParser.parseCommands("")).toEqual(emptyList<SvgPathCommand>())
        expect(SvgPathParser.flattenSubpaths(emptyList())).toEqual(emptyList<SvgPathParser.Subpath>())

        val d = "M 0 0 10 0 h 10 v 10 H 15 V 20 C 15 30 25 30 25 20 s 10 -10 10 0 Q 45 5 55 20 t 10 0 A 10 5 30 0 1 75 20 a 10 10 0 1 0 10 10 z m 5 5 l 5 5"
        val cmds = SvgPathParser.parseCommands(d)
        expect(cmds.size >= 13).toBe(true)

        val formatted = SvgPathParser.formatCommands(cmds)
        expect(formatted.contains("M")).toBe(true)
        expect(formatted.contains("A")).toBe(true)
        expect(formatted.contains("Z")).toBe(true)

        val subpaths = SvgPathParser.flattenSubpaths(cmds, tolerance = 0.1f)
        expect(subpaths.size).toEqual(2)
        expect(subpaths[0].closed).toBe(true)
        expect(subpaths[1].closed).toBe(false)
        expect(subpaths[0].points.size > 15).toBe(true)

        // Zero-radius degenerate arc falls back to straight line endpoint
        val degArc = SvgPathParser.parseCommands("M 0 0 A 0 0 0 0 0 20 30")
        val degSubs = SvgPathParser.flattenSubpaths(degArc)
        expect(degSubs.size).toEqual(1)
        expect(degSubs[0].points.last()).toEqual(SvgPoint(20f, 30f))
    }

    it("buildsStrokeSubpathsForAllPrintableAsciiCharsAndAnchors") {
        expect(SvgBuiltinFont.measureTextWidth("", 16f)).toEqual(0f)
        expect(SvgBuiltinFont.measureTextWidth("ABC", 20f) > 0f).toBe(true)
        expect(SvgBuiltinFont.buildTextStrokeSubpaths("", 0f, 0f, 16f, "start")).toEqual(emptyList<List<SvgPoint>>())
        expect(SvgBuiltinFont.buildTextStrokeSubpaths("A", 0f, 0f, 0f, "start")).toEqual(emptyList<List<SvgPoint>>())

        val allAscii = (32..126).map { it.toChar() }.joinToString("")
        val startSubs = SvgBuiltinFont.buildTextStrokeSubpaths(allAscii, 10f, 20f, 12f, "start")
        val midSubs = SvgBuiltinFont.buildTextStrokeSubpaths("Hi!", 50f, 20f, 12f, "middle")
        val endSubs = SvgBuiltinFont.buildTextStrokeSubpaths("Hi!", 50f, 20f, 12f, "end")
        val fallbackSubs = SvgBuiltinFont.buildTextStrokeSubpaths("\u2605", 0f, 10f, 12f, "start")

        expect(startSubs.size > 100).toBe(true)
        expect(midSubs.isNotEmpty()).toBe(true)
        expect(endSubs.isNotEmpty()).toBe(true)
        expect(fallbackSubs.size).toEqual(1)
        expect(endSubs.first().first().x < midSubs.first().first().x).toBe(true)
    }

    it("parsesAllSvgElementsUnitsTransformsAndSerializesRoundTrip") {
        val xml = """
            <svg xmlns="http://www.w3.org/2000/svg" id="rootSvg" class="icon main" width="120px" height="80pt" viewBox="0 0 100 100" preserveAspectRatio="xMidYMid slice" data-role="badge">
              <defs>
                <linearGradient id="lg" x1="0%" y1="0%" x2="100%" y2="0%" gradientUnits="userSpaceOnUse" spreadMethod="reflect" gradientTransform="translate(5 5)">
                  <stop offset="0%" stop-color="#ff0000" stop-opacity="0.8"/>
                  <stop offset="1" stop-color="rgb(0, 128, 255)"/>
                </linearGradient>
                <radialGradient id="rg" cx="50%" cy="50%" r="50%" fx="40%" fy="40%" spreadMethod="repeat" gradientTransform="scale(1.1)">
                  <stop offset="0" stop-color="white"/>
                  <stop offset="1" stop-color="black"/>
                </radialGradient>
                <clipPath id="cp" clipPathUnits="objectBoundingBox">
                  <rect x="0" y="0" width="1" height="1"/>
                </clipPath>
              </defs>
              <g id="grp" opacity="0.9" transform="translate(2 3) rotate(15 10 10) skewX(5) skewY(2) matrix(1 0 0 1 0 0)">
                <rect id="r1" x="5" y="5" width="30" height="20" rx="4" fill="url(#lg)" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="bevel" stroke-dasharray="4,2" stroke-dashoffset="1" clip-path="url(#cp)"/>
                <ellipse id="e1" cx="60" cy="30" rx="15" ry="10" fill="url(#rg)"/>
                <polyline id="pl" points="5,80 20,70 35,85" fill="none" stroke="#112233"/>
                <polygon id="pg" points="50,60 70,60 60,80" fill="rgb(10, 200, 50)" fill-rule="evenodd"/>
                <text id="t1" x="10" y="95" font-size="10" font-family="monospace" font-weight="bold" text-anchor="end">A&amp;B &lt;C&gt;</text>
                <use id="u1" xlink:href="#e1" x="5" y="5" width="20" height="20"/>
                <rect id="hiddenRect" x="0" y="0" width="5" height="5" display="none"/>
              </g>
            </svg>
        """.trimIndent()

        val svg = SvgDocumentParser.parse(xml)
        expect(svg.id).toEqual("rootSvg")
        expect(svg.getAttribute("data-role")).toEqual("badge")
        expect(svg.preserveAspectRatio.meetOrSlice).toEqual(SvgPreserveAspectRatio.MeetOrSlice.SLICE)
        expect(svg.findById("lg") is SvgLinearGradient).toBe(true)
        expect(svg.findById("rg") is SvgRadialGradient).toBe(true)
        expect(svg.findById("cp") is SvgClipPath).toBe(true)
        expect(svg.findById("e1") is SvgEllipse).toBe(true)
        expect(svg.findById("pl") is SvgPolyline).toBe(true)
        expect(svg.findById("pg") is SvgPolygon).toBe(true)
        expect(svg.findById("hiddenRect")?.visible).toBe(false)

        val t1 = svg.findById("t1") as SvgText
        expect(t1.text).toEqual("A&B <C>")
        expect(t1.fontFamily).toEqual("monospace")
        expect(t1.fontWeight).toEqual("bold")
        expect(t1.textAnchor).toEqual("end")

        val outXml = SvgXmlSerializer.serialize(svg, pretty = true)
        expect(outXml.contains("&amp;")).toBe(true)
        expect(outXml.contains("radialGradient")).toBe(true)
        expect(outXml.contains("ellipse")).toBe(true)
        expect(outXml.contains("polyline")).toBe(true)
        expect(outXml.contains("polygon")).toBe(true)
        expect(outXml.contains("display=\"none\"")).toBe(true)

        val reparsed = SvgDocumentParser.parse(outXml)
        expect(reparsed.findById("e1") is SvgEllipse).toBe(true)
        expect((reparsed.findById("t1") as SvgText).text).toEqual("A&B <C>")

        // Missing <svg> root throws IllegalArgumentException
        var missingSvgErr: IllegalArgumentException? = null
        try {
            SvgDocumentParser.parse("<div>no svg</div>")
        } catch (t: IllegalArgumentException) {
            missingSvgErr = t
        }
        expect(missingSvgErr).toBeNotNull()

        // Mutate element classes & transformList
        val r1 = reparsed.findById("r1") as SvgRect
        r1.addClass("alpha beta")
        expect(r1.hasClass("alpha")).toBe(true)
        r1.removeClass("alpha")
        expect(r1.hasClass("alpha")).toBe(false)
        r1.classList.clear()
        expect(r1.className).toEqual("")
        r1.strokeLinecap = SvgStrokeLinecap.SQUARE
        r1.strokeLinejoin = SvgStrokeLinejoin.ROUND
        r1.fillOpacity = 0.75f
        r1.strokeOpacity = 0.5f
        expect(abs(r1.fillOpacity - 0.75f) < 1e-4f).toBe(true)
    }
}

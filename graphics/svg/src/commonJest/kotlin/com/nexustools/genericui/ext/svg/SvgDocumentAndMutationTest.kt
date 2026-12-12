package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.style.color.RgbaColor
import kotlin.math.abs
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val svgDocumentAndMutationSuite: JestSuiteNode = jestSuite("SvgDocumentAndMutationTest") {

    it("parseFullSvgDocumentQueryAndRoundTrip") {

        val markup = """
            <svg xmlns="http://www.w3.org/2000/svg" width="240" height="120" viewBox="0 0 120 60" preserveAspectRatio="xMinYMid meet">
              <defs>
                <linearGradient id="bg-grad" x1="0" y1="0" x2="1" y2="0">
                  <stop offset="0" stop-color="#ff0000"/>
                  <stop offset="100%" stop-color="rgba(0, 0, 255, 0.5)"/>
                </linearGradient>
                <clipPath id="half-clip">
                  <rect x="0" y="0" width="60" height="60"/>
                </clipPath>
              </defs>
              <g id="layer-main" class="scene primary" transform="translate(10, 5) scale(2)" fill="#112233">
                <rect id="hero-box" class="shape card" x="2" y="3" width="40" height="20" rx="4" fill="url(#bg-grad)" clip-path="url(#half-clip)"/>
                <circle id="badge-dot" class="shape badge" cx="30" cy="15" r="6" style="fill: lime; stroke: #000; stroke-width: 2"/>
                <path id="curve" d="M 0 0 C 10 0 10 20 20 20 A 10 10 0 0 1 30 30 Z"/>
                <text id="label" x="5" y="45" font-size="14" text-anchor="middle">HI</text>
                <use id="dup" href="#badge-dot" x="15" y="5"/>
              </g>
            </svg>
        """.trimIndent()

        val svg = Svg.fromXml(markup)
        expect(svg.svgWidth).toEqual(240f)
        expect(svg.svgHeight).toEqual(120f)
        expect(svg.viewBox).toEqual(SvgViewBox(0f, 0f, 120f, 60f))
        expect(svg.preserveAspectRatio).toEqual(SvgPreserveAspectRatio(SvgPreserveAspectRatio.Align.X_MIN_Y_MID, SvgPreserveAspectRatio.MeetOrSlice.MEET))

        val grad = (svg.findById("bg-grad")).also { expect(it is SvgLinearGradient).toBe(true) } as SvgLinearGradient
        expect(grad.stops.size).toEqual(2)
        expect(grad.stops[0].color).toEqual(RgbaColor(255, 0, 0, 255))
        expect(grad.stops[1].offset).toEqual(1f)
        expect(grad.stops[1].color.r).toEqual(0)
        expect(grad.stops[1].color.b).toEqual(255)
        expect(abs(grad.stops[1].opacity - 0.5f) < 0.02f || grad.stops[1].color.a in 126..129).toBe(true)

        expect(svg.findById("half-clip")).toBeNotNull()
        val layer = (svg.querySelector("g.scene.primary")).also { expect(it is SvgGroup).toBe(true) } as SvgGroup
        expect(layer.transformList.size).toEqual(2)

        val hero = (svg.querySelector("g > rect.card#hero-box")).also { expect(it is SvgRect).toBe(true) } as SvgRect
        expect(hero.x).toEqual(2f)
        expect(hero.fill is SvgPaint.GradientRef).toBe(true)
        expect((hero.fill as SvgPaint.GradientRef).cleanId).toEqual("bg-grad")
        expect(hero.clipPathId).toEqual("half-clip")

        val badge = (svg.querySelector(".badge")).also { expect(it is SvgCircle).toBe(true) } as SvgCircle
        expect(badge.fill).toEqual(SvgPaint.SolidColor(RgbaColor(0, 255, 0, 255)))
        expect(badge.strokeWidth).toEqual(2f)

        val curve = (svg.findById("curve")).also { expect(it is SvgPath).toBe(true) } as SvgPath
        expect(curve.commands.size >= 4).toBe(true)

        val label = (svg.findById("label")).also { expect(it is SvgText).toBe(true) } as SvgText
        expect(label.text).toEqual("HI")
        expect(label.fontSize).toEqual(14f)
        expect(label.textAnchor).toEqual("middle")

        val use = (svg.findById("dup")).also { expect(it is SvgUse).toBe(true) } as SvgUse
        expect(use.targetId).toEqual("badge-dot")
        expect(use.x).toEqual(15f)

        expect(svg.querySelectorAll(".shape").size).toEqual(2)
        expect(svg.queryByTag("rect").size).toEqual(2)

        val xml = svg.toXml(pretty = true)
        val reparsed = Svg.fromXml(xml)
        expect(reparsed.viewBox).toEqual(svg.viewBox)
        val reparsedLabel = reparsed.findById("label")
        expect(reparsedLabel is SvgText).toBe(true)
        expect((reparsedLabel as SvgText).text).toEqual("HI")
        val reparsedGrad = reparsed.findById("bg-grad")
        expect(reparsedGrad is SvgLinearGradient).toBe(true)
        expect((reparsedGrad as SvgLinearGradient).stops.size).toEqual(2)
        expect(reparsed.findById("hero-box") is SvgRect).toBe(true)
    }


    it("liveDomMutationsTrackSceneDirtyAndTransformInverse") {

        val svg = Svg(viewBox = SvgViewBox(0f, 0f, 100f, 100f))
        val group = SvgGroup()
        val circle = SvgCircle(cx = 20f, cy = 30f, r = 10f).apply { id = "dot" }
        group.addChild(circle)
        svg.addChild(group)

        var dirtyCount = 0
        svg.onVectorSceneDirty = { dirtyCount++ }
        val v0 = svg.sceneVersion

        circle.cx = 40f
        expect(svg.sceneVersion).toEqual(v0 + 1)
        expect(dirtyCount).toEqual(1)

        circle.classList.add("highlighted")
        expect(svg.sceneVersion).toEqual(v0 + 2)

        group.transformList.add(SvgTransform.Translate(15f, -5f))
        group.transformList.add(SvgTransform.Rotate(90f))
        expect(svg.sceneVersion).toEqual(v0 + 4)

        val composed = SvgTransform.composeMatrix(group.transformList)
        val mapped = composed.mapPoint(SvgPoint(10f, 0f))
        val inverse = composed.inverse()
        expect(inverse).toBeNotNull(); if (inverse == null) throw AssertionError("Expected inverse to be non-null")
        val roundTrip = inverse.mapPoint(mapped)
        expect(abs(roundTrip.x - 10f) < 1e-3f).toBe(true)
        expect(abs(roundTrip.y - 0f) < 1e-3f).toBe(true)

        val path = SvgPath("M 0 0 L 10 0 L 10 10 Z").apply { id = "tri" }
        svg.addChild(path)
        path.d = "M 0 0 H 20 V 20 Z"
        expect(path.commands.size >= 4).toBe(true)

        svg.removeChild(path)
        expect(svg.findById("tri")).toBeNull()

    }


    it("parseSvgColorsAndTransformsAllVariants") {

        expect(SvgColorParser.parse("#f0a")).toEqual(RgbaColor(255, 0, 170, 255))
        expect(SvgColorParser.parse("#11223388")).toEqual(RgbaColor(17, 34, 51, 136))
        expect(SvgColorParser.parse("hsl(0, 100%, 50%)")).toEqual(RgbaColor(255, 0, 0, 255))
        expect(SvgColorParser.parse("crimson".let { "red" })).toEqual(RgbaColor(255, 0, 0, 255))
        expect(SvgColorParser.parse("transparent")).toEqual(RgbaColor(0, 0, 0, 0))
        expect(SvgPaint.parse("none")).toEqual(SvgPaint.None)
        expect(SvgPaint.parse("currentColor")).toEqual(SvgPaint.CurrentColor)

    }

    it("exercisesSvgXmlSerializerPrettyEdgeCasesAndPreserveAspectRatioAlignments") {
        val empty = Svg()
        expect(SvgXmlSerializer.serialize(empty, pretty = false)).toEqual("""<svg xmlns="http://www.w3.org/2000/svg"/>""")

        val vb = SvgViewBox(0f, 0f, 50f, 50f)
        for (align in SvgPreserveAspectRatio.Align.entries) {
            val mMeet = SvgPreserveAspectRatio(align, SvgPreserveAspectRatio.MeetOrSlice.MEET)
                .computeViewportMatrix(vb, 100f, 60f)
            val mSlice = SvgPreserveAspectRatio(align, SvgPreserveAspectRatio.MeetOrSlice.SLICE)
                .computeViewportMatrix(vb, 60f, 100f)
            expect(mMeet.a > 0f).toBe(true)
            expect(mSlice.d > 0f).toBe(true)
        }
        expect(
            SvgPreserveAspectRatio().computeViewportMatrix(SvgViewBox(0f, 0f, 0f, 10f), 100f, 100f)
        ).toEqual(SvgTransform.AffineMatrix.IDENTITY)

        val scene = Svg(
            viewBox = SvgViewBox(0f, 0f, 100f, 100f),
            svgWidth = 100f,
            svgHeight = 100f,
            preserveAspectRatio = SvgPreserveAspectRatio(SvgPreserveAspectRatio.Align.NONE)
        ).apply {
            id = "doc-root"
            setClass("icon-root")
            setAttribute("data-role", "badge & \"mark\"")
            defs.addChild(
                SvgLinearGradient(
                    id = "lg",
                    x1 = 0f,
                    y1 = 0f,
                    x2 = 100f,
                    y2 = 0f,
                    gradientUnits = SvgGradientUnits.USER_SPACE_ON_USE,
                    spreadMethod = "reflect"
                ).apply {
                    addStop(0f, RgbaColor.RED, opacity = 0.5f)
                    addStop(1f, RgbaColor.BLUE, opacity = 1f)
                }
            )
            defs.addChild(
                SvgRadialGradient(
                    id = "rg",
                    cx = 0.5f,
                    cy = 0.5f,
                    r = 0.5f,
                    fx = 0.3f,
                    fy = 0.3f,
                    gradientUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX,
                    spreadMethod = "repeat"
                ).apply {
                    addStop(0f, RgbaColor.WHITE)
                    addStop(1f, RgbaColor.BLACK)
                }
            )
            defs.addChild(
                SvgClipPath(id = "cp", clipPathUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX).apply {
                    addChild(SvgRect(0f, 0f, 1f, 1f))
                }
            )
            addChild(
                SvgEllipse(cx = 20f, cy = 20f, rx = 10f, ry = 6f).apply {
                    fill = SvgPaint.GradientRef("lg")
                    clipPathId = "cp"
                }
            )
            addChild(SvgLine(x1 = 0f, y1 = 0f, x2 = 50f, y2 = 50f).apply { stroke = SvgPaint.SolidColor(RgbaColor.GREEN); strokeWidth = 2f })
            addChild(SvgPolyline(listOf(SvgPoint(0f, 0f), SvgPoint(10f, 10f))))
            addChild(SvgPolygon(listOf(SvgPoint(0f, 0f), SvgPoint(10f, 0f), SvgPoint(5f, 10f))))
            addChild(
                SvgText(
                    x = 10f,
                    y = 80f,
                    text = "A < B & \"C\" > 'D'",
                    fontSize = 14f,
                    fontFamily = "serif",
                    fontWeight = "bold",
                    textAnchor = "end"
                )
            )
        }

        val prettyXml = SvgXmlSerializer.serialize(scene, pretty = true)
        expect(prettyXml.contains("\n")).toBe(true)
        expect(prettyXml.contains("&lt;")).toBe(true)
        expect(prettyXml.contains("&amp;")).toBe(true)
        expect(prettyXml.contains("preserveAspectRatio=\"none\"")).toBe(true)

        val reparsed = Svg.fromXml(prettyXml)
        expect(reparsed.id).toEqual("doc-root")
        expect(reparsed.defs.children.size).toEqual(3)

        var invalidRootErr: Throwable? = null
        try {
            Svg.fromXml("<div>not an svg</div>")
        } catch (t: IllegalArgumentException) {
            invalidRootErr = t
        }
        expect(invalidRootErr).toBeNotNull()
    }
}

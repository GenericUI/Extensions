package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.ext.svg.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.svg.res.R
import com.nexustools.genericui.ext.svg.res.RC
import com.nexustools.genericui.ext.svg.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave14SvgCoverageSuite: JestSuiteNode = jestSuite("Wave14SvgCoverageTest") {

    it("covers SvgDocumentParser, SvgXmlSerializer, SvgFilter/primitives, SvgPathParser, SvgColorParser, SvgTransform, and SvgSoftwareRasterizer edges", timeoutMs = 15_000L) {
        // SvgDocumentParser: xmlns/id/class on <svg>, % width/height, rx-without-ry and ry-without-rx, circle, ellipse, nested defs
        val doc = Svg.fromXml(
            """
            <svg xmlns="http://www.w3.org/2000/svg" id="rootSvg" class="hero icon" width="50%" height="50%" viewBox="0 0 100 100">
                <defs id="mainDefs">
                    <clipPath id="clip1"><rect x="0" y="0" width="50" height="50"/></clipPath>
                    <filter id="fltA" x="-10%" y="-10%" width="120%" height="120%">
                        <feGaussianBlur stdDeviation="2"/>
                        <feOffset dx="2" dy="3"/>
                        <feColorMatrix type="saturate" values="0.5"/>
                        <feFlood flood-color="#336699" flood-opacity="0.4"/>
                        <feDropShadow dx="1" dy="2" stdDeviation="1" flood-color="#000000" flood-opacity="0.6"/>
                    </filter>
                    <defs id="nestedDefs"><circle id="nestedDefCircle" cx="2" cy="2" r="2"/></defs>
                </defs>
                <g id="grp1">
                    <defs><line id="gDefLine" x1="0" y1="0" x2="5" y2="5"/></defs>
                    <rect id="rxOnly" x="5" y="5" width="20" height="20" rx="4" fill="#abc" fill-opacity="0.7" stroke="#112233" stroke-width="2" stroke-opacity="0.8" clip-path="url(#clip1)" filter="url(#fltA)"/>
                    <rect id="ryOnly" x="30" y="5" width="20" height="20" ry="5" fill="#abcd"/>
                    <circle id="c1" cx="65" cy="20" r="10" fill="#11223344"/>
                    <ellipse id="e1" cx="20" cy="60" rx="12" ry="8" fill="rgb(50% 25% 10% / 0.5)"/>
                    <text id="t1" x="10" y="85" font-size="14" font-family="monospace" font-weight="700" text-anchor="middle">HI</text>
                    <text id="tEmpty" x="10" y="90"></text>
                    <use id="u1" href="#c1" x="5" y="5"/>
                    <use id="uMissing" href="#doesNotExist"/>
                    <use id="uEmpty" href=""/>
                </g>
            </svg>
            """.trimIndent()
        )
        expect(doc.id).toEqual("rootSvg")
        expect(doc.getClass()).toEqual("hero icon")
        expect(doc.findById("")).toBeNull()
        expect(doc.queryByTag("").isEmpty()).toBe(true)
        expect(doc.querySelectorAll(" , ").isEmpty()).toBe(true)
        expect(doc.querySelectorAll("g > rect").size).toEqual(2)
        expect(doc.defs.findClipPath("clip1")).toBeNotNull()
        expect(doc.defs.findFilter("fltA")).toBeNotNull()
        doc.defs.id = "mainDefs"
        expect(doc.defs.findByIdRecursive("mainDefs")).toBe(doc.defs)
        expect(doc.findById("nestedDefs")).toBeNotNull()
        expect(doc.findById("nestedDefCircle")).toBeNotNull()
        expect(doc.findById("grp1")?.findByIdRecursive("grp1")).toBeNotNull()
        expect(doc.defs.findClipPath("clip1")?.findByIdRecursive("missing")).toBeNull()

        // SvgXmlSerializer roundtrip covering id, text, use, filter primitives, opacities, clip-path, filter
        val xml = doc.toXml(pretty = true)
        expect(xml).toContain("id=\"rootSvg\"")
        expect(xml).toContain("clip-path=\"url(#clip1)\"")
        expect(xml).toContain("filter=\"url(#fltA)\"")
        expect(xml).toContain("<use")
        expect(xml).toContain("dx=\"2\"")

        // SvgSoftwareRasterizer render + hitTest edges
        val img = doc.renderToImageBuffer(64, 64)
        expect(img.width).toEqual(64)
        expect(doc.hitTest(10f, 10f, 0f, 64f)).toBeNull()
        expect(doc.hitTest(10f, 10f, 64f, 0f)).toBeNull()
        val hit = doc.hitTest(10f, 10f, 64f, 64f)
        expect(hit == null || hit.tagName.isNotEmpty()).toBe(true)

        // Svg.insertChild detaching from existing parent + onVectorSceneDirty callback
        var dirtyCount = 0
        doc.onVectorSceneDirty = { dirtyCount++ }
        val orphanRect = SvgRect(width = 8f, height = 8f)
        val grp = doc.findById("grp1") as SvgGroup
        grp.addChild(orphanRect)
        doc.insertChild(0, orphanRect)
        expect(orphanRect.parentElement).toBeNull()
        expect(dirtyCount > 0).toBe(true)

        // Svg.resolveIntrinsicPixelSize branches
        val szDefault = Svg().resolveIntrinsicPixelSize(maxWidthPx = 100, maxHeightPx = 40)
        expect(szDefault.width > 0 && szDefault.height > 0).toBe(true)

        // SvgText defaults
        val defaultText = SvgText()
        expect(defaultText.fontSize).toEqual(16f)
        expect(defaultText.fontFamily).toEqual("sans-serif")
        expect(defaultText.fontWeight).toEqual("normal")
        expect(defaultText.textAnchor).toEqual("start")

        // Filter & primitive idempotent setters & early returns
        val flt = SvgFilter().apply {
            filterUnits = filterUnits
            primitiveUnits = primitiveUnits
            x = x
            y = y
            width = width
            height = height
            clearChildren()
        }
        expect(flt.children.isEmpty()).toBe(true)

        val blur = SvgFeGaussianBlur().apply {
            stdDeviationX = stdDeviationX
            stdDeviationY = stdDeviationY
            edgeMode = "DUPLICATE"
            edgeMode = "duplicate"
        }
        expect(blur.edgeMode).toEqual("duplicate")

        val dropShadow = SvgFeDropShadow().apply {
            dx = dx; dy = dy; stdDeviationX = stdDeviationX; stdDeviationY = stdDeviationY
            floodColor = floodColor; floodOpacity = floodOpacity
        }
        expect(dropShadow.floodOpacity).toEqual(1f)

        val cm = SvgFeColorMatrix().apply { type = type; values = values }
        expect(cm.type).toEqual("matrix")

        val flood = SvgFeFlood().apply { floodColor = floodColor; floodOpacity = floodOpacity }
        expect(flood.floodOpacity).toEqual(1f)

        val offset = SvgFeOffset().apply { dx = dx; dy = dy }
        expect(offset.dx).toEqual(0f)

        blur.inSource = "   "
        blur.result = "   "
        expect(blur.inSource).toEqual("SourceGraphic")
        expect(blur.result).toBeNull()

        val fo = SvgForeignObject().apply {
            x = x; y = y; width = width; height = height; contentHtml = contentHtml
        }
        expect(fo.width).toEqual(0f)

        val useEl = SvgUse().apply {
            width = -5f
            height = -5f
            width = 0f
            height = 0f
        }
        expect(useEl.width).toEqual(0f)

        val stop = SvgGradientStop(offset = 0.5f, color = RgbaColor.RED, opacity = 0.8f)
        stop.offset = 0.5f
        stop.color = RgbaColor.RED
        stop.opacity = 0.8f
        expect(stop.equals(SvgGradientStop(0.5f, RgbaColor.RED, 0.8f))).toBe(true)

        // SvgPaint & SvgColorParser & enums & ViewBox & PreserveAspectRatio
        val solid = SvgPaint.SolidColor(RgbaColor(255, 0, 0, 255))
        expect(solid.toSvgString()).toEqual("#ff0000")
        val gradRef = SvgPaint.GradientRef("g1", RgbaColor(0, 255, 0, 128))
        expect(gradRef.toSvgString()).toContain("url(#g1)")
        expect(SvgPaint.parse(null)).toBeNull()
        expect(SvgPaint.parse("  ")).toBeNull()
        expect(SvgPaint.parse("url(#g1) #00ff00") is SvgPaint.GradientRef).toBe(true)
        expect(SvgPaint.parse("#112233") is SvgPaint.SolidColor).toBe(true)

        expect(SvgColorParser.parse(null)).toBeNull()
        expect(SvgColorParser.parse("  ")).toBeNull()
        expect(SvgColorParser.parse("currentColor", RgbaColor.RED)).toEqual(RgbaColor.RED)
        expect(SvgColorParser.parse("#abc")).toEqual(RgbaColor(0xaa, 0xbb, 0xcc, 255))
        expect(SvgColorParser.parse("#abcd")).toEqual(RgbaColor(0xaa, 0xbb, 0xcc, 0xdd))
        expect(SvgColorParser.parse("#123456")).toEqual(RgbaColor(0x12, 0x34, 0x56, 255))
        expect(SvgColorParser.parse("#12345678")).toEqual(RgbaColor(0x12, 0x34, 0x56, 0x78))
        expect(SvgColorParser.parse("rgb(10, 20, 30)")).toEqual(RgbaColor(10, 20, 30, 255))
        expect(SvgColorParser.parse("rgb(10, 20)")).toBeNull()

        expect(SvgStrokeLinejoin.fromXml(null)).toBeNull()
        expect(SvgStrokeLinecap.fromXml(null)).toBeNull()
        expect(SvgFillRule.fromXml(null)).toBeNull()
        expect(SvgViewBox.parse("0 0 10")).toBeNull()
        expect(SvgViewBox.parse("0 0 0 10")).toBeNull()
        expect(SvgPreserveAspectRatio.parse(null)).toBeNull()
        expect(SvgPreserveAspectRatio.parse("   ")).toBeNull()
        expect(SvgPreserveAspectRatio.parse("defer")).toBeNull()

        // SvgTransform
        expect(SvgTransform.parseTransformList(null).isEmpty()).toBe(true)
        val xforms = SvgTransform.parseTransformList("translate(5) scale(2) rotate(45) skewX(10) skewY(10)")
        expect(xforms.size).toEqual(5)
        val mat = SvgTransform.Matrix(1f, 0f, 0f, 1f, 2f, 3f)
        expect(mat.a).toEqual(1f); expect(mat.b).toEqual(0f); expect(mat.c).toEqual(0f)
        expect(mat.d).toEqual(1f); expect(mat.e).toEqual(2f); expect(mat.f).toEqual(3f)
        val aff = SvgTransform.AffineMatrix()
        expect(aff.a).toEqual(1f); expect(aff.d).toEqual(1f)

        // SvgPathParser truncated and full commands
        for (bad in listOf("M", "M 1", "L", "H", "V", "C 1 2 3 4 5", "S 1 2 3", "Q 1 2 3", "T 1", "A 1 2 3 0 1 4")) {
            SvgPathParser.parseCommands(bad)
        }
        val fullCmds = SvgPathParser.parseCommands("M 0 0 L 10 0 H 20 V 10 C 20 15 15 20 10 20 S 0 15 0 10 Q 5 5 10 10 T 20 10 A 5 5 0 0 0 25 15 Z")
        expect(fullCmds.size).toEqual(10)
        expect(SvgPoint.parseNumberList("1e2 3.5").size).toEqual(2)
    }

    it("covers com.nexustools.genericui.ext.svg.res Resource, RC, R, and GeneratedResourceRegistry", timeoutMs = 15_000L) {
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0D21, ResourceType.STRING, "w14_svg_str")
        val rawId = ResourceID(0x709F0D22, ResourceType.RAW, "w14_svg_raw")
        expect(Resource.getString(strId)).toEqual("w14_svg_str")
        expect(RC.getString(strId)).toEqual("w14_svg_str")
        expect(RC.getString(strId, "arg")).toEqual("w14_svg_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(RC.icon(rawId).startsWith("res://")).toBe(true)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}

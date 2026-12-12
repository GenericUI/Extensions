package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave5SvgFilterAndRasterizerSuite: JestSuiteNode = jestSuite("Wave5SvgFilterAndRasterizerTest") {

    it("covers SvgFilter, all filter primitive classes, SvgForeignObject, SvgDefs, and SvgXmlSerializer") {
        val svg = Svg(viewBox = SvgViewBox(0f, 0f, 120f, 120f))

        val filter = SvgFilter(id = "fx").apply {
            x = -0.2f
            y = -0.2f
            width = 1.4f
            height = 1.4f
            filterUnits = SvgGradientUnits.USER_SPACE_ON_USE
            primitiveUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX
        }
        val blur = SvgFeGaussianBlur(1f, 2f, "wrap").apply {
            id = "blur1"
            inSource = "SourceGraphic"
            result = "blurred"
            x = 0f
            y = 0f
            width = 1f
            height = 1f
            setStdDeviation(2f, 3f)
            edgeMode = "none"
        }
        val cm = SvgFeColorMatrix("saturate", "0.5").apply {
            id = "cm1"
            type = "hueRotate"
            values = "45"
        }
        val offset = SvgFeOffset(1f, 2f).apply {
            id = "off1"
            dx = 3f
            dy = 4f
        }
        val flood = SvgFeFlood(RgbaColor.RED, 0.8f).apply {
            id = "fl1"
            floodColor = RgbaColor.BLUE
            floodOpacity = 0.5f
        }
        val shadow = SvgFeDropShadow(1f, 1f, 2f, 2f, RgbaColor.BLACK, 0.7f).apply {
            id = "ds1"
            dx = 4f
            dy = 5f
            stdDeviationX = 1.5f
            stdDeviationY = 2.5f
            floodColor = RgbaColor(10, 20, 30, 255)
            floodOpacity = 0.6f
        }

        filter.addChild(blur)
        filter.addChild(cm)
        filter.addChild(offset)
        filter.addChild(flood)
        filter.addChild(shadow)
        expect(filter.findByIdRecursive("ds1")).toBe(shadow)
        expect(filter.findByIdRecursive("missing")).toBeNull()
        val tagged = ArrayList<SvgElement>()
        filter.collectByTagRecursive("feoffset", tagged)
        expect(tagged.size).toEqual(1)
        val desc = ArrayList<SvgElement>()
        filter.collectAllDescendants(desc)
        expect(desc.size).toEqual(6)

        val clonedFilter = filter.cloneElement()
        expect(clonedFilter.children.size).toEqual(5)
        expect(clonedFilter.removeChild(clonedFilter.children.last())).toBe(true)
        clonedFilter.clearChildren()
        expect(clonedFilter.children.size).toEqual(0)

        svg.defs.addChild(filter)
        expect(svg.defs.findByIdRecursive("fx")).toBe(filter)
        val defsAll = ArrayList<SvgElement>()
        svg.defs.collectAllDescendants(defsAll)
        expect(defsAll.size >= 6).toBe(true)

        val fo = SvgForeignObject(x = 5f, y = 10f, width = 80f, height = 30f, contentHtml = "<p>Init</p>").apply {
            x = 10f
            y = 15f
            width = 90f
            height = 35f
            contentHtml = "<div class=\"card\"><b>Hi</b></div>"
        }
        val foClone = fo.cloneElement()
        expect(foClone.contentHtml).toEqual(fo.contentHtml)
        svg.addChild(fo)

        val xml = SvgXmlSerializer.serialize(svg)
        expect(xml.contains("<filter")).toBe(true)
        expect(xml.contains("<feGaussianBlur")).toBe(true)
        expect(xml.contains("<feColorMatrix")).toBe(true)
        expect(xml.contains("<feOffset")).toBe(true)
        expect(xml.contains("<feFlood")).toBe(true)
        expect(xml.contains("<feDropShadow")).toBe(true)
        expect(xml.contains("<foreignObject")).toBe(true)

        val reparsed = Svg.fromXml(xml)
        expect(reparsed.findById("fx")).toBeNotNull()
        expect(reparsed.queryByTag("foreignObject").size).toEqual(1)
    }

    it("covers SvgSoftwareRasterizer filters (saturate, hueRotate, luminanceToAlpha, matrix, flood, offset, dropShadow), linecaps, clipPath group/use, and rounded rect hitTest") {
        val xml = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 120 120">
              <defs>
                <rect id="clip-src" x="0" y="0" width="40" height="40" />
                <clipPath id="clip-gu">
                  <g>
                    <use href="#clip-src" x="10" y="10" />
                  </g>
                </clipPath>
                <filter id="f-sat" x="-0.2" y="-0.2" width="1.4" height="1.4" primitiveUnits="objectBoundingBox">
                  <feColorMatrix type="saturate" values="0.2" />
                </filter>
                <filter id="f-hue">
                  <feColorMatrix type="hueRotate" values="90" />
                </filter>
                <filter id="f-lum">
                  <feColorMatrix type="luminanceToAlpha" />
                </filter>
                <filter id="f-mat">
                  <feColorMatrix type="matrix" values="0 1 0 0 0  0 0 1 0 0  1 0 0 0 0  0 0 0 1 0" />
                </filter>
                <filter id="f-mat-bad">
                  <feColorMatrix type="matrix" values="1 2" />
                </filter>
                <filter id="f-flood-obb" primitiveUnits="objectBoundingBox">
                  <feFlood x="0.1" y="0.1" width="0.8" height="0.8" flood-color="#00ff00" flood-opacity="0.7" result="fl" />
                  <feOffset in="fl" dx="2" dy="2" />
                </filter>
                <filter id="f-flood-user" primitiveUnits="userSpaceOnUse">
                  <feFlood x="2" y="2" width="10" height="10" flood-color="#ff00ff" flood-opacity="0.8" />
                </filter>
                <filter id="f-drop">
                  <feDropShadow dx="2" dy="2" stdDeviation="1" flood-color="#000000" flood-opacity="0.5" />
                </filter>
              </defs>
              <rect id="r-sat" x="5" y="5" width="20" height="20" fill="#ff3300" filter="url(#f-sat)" />
              <rect id="r-hue" x="30" y="5" width="20" height="20" fill="#ff3300" filter="url(#f-hue)" />
              <rect id="r-lum" x="55" y="5" width="20" height="20" fill="#ffffff" filter="url(#f-lum)" />
              <rect id="r-mat" x="80" y="5" width="20" height="20" fill="#ff0000" filter="url(#f-mat)" />
              <rect id="r-bad" x="5" y="30" width="20" height="20" fill="#00ff00" filter="url(#f-mat-bad)" />
              <rect id="r-flood-obb" x="30" y="30" width="20" height="20" fill="#112233" filter="url(#f-flood-obb)" />
              <rect id="r-flood-user" x="55" y="30" width="20" height="20" fill="#112233" filter="url(#f-flood-user)" />
              <rect id="r-drop" x="80" y="30" width="20" height="20" fill="#336699" filter="url(#f-drop)" />
              <rect id="r-clipped" x="0" y="0" width="60" height="60" fill="#ff0000" clip-path="url(#clip-gu)" />
              <rect id="r-rounded" x="10" y="70" width="50" height="30" rx="12" ry="12" fill="#0088ff" />
              <line x1="70" y1="80" x2="110" y2="80" stroke="#00aa00" stroke-width="6" stroke-linecap="square" />
              <line x1="70" y1="95" x2="110" y2="95" stroke="#aa00aa" stroke-width="6" stroke-linecap="round" />
              <foreignObject x="10" y="102" width="100" height="16">
                <div class="info" hidden>Text &amp; <span>nested</span><br/></div>
              </foreignObject>
            </svg>
        """.trimIndent()

        val svg = Svg.fromXml(xml)
        val buf = svg.renderToImageBuffer(120, 120)
        expect(buf.width).toEqual(120)
        expect(buf.height).toEqual(120)

        // Hit-test inside clipped group/use (10..50, 10..50) vs outside (55, 55)
        expect(svg.hitTest(20f, 20f, 120f, 120f)).toBeNotNull()
        expect(svg.hitTest(58f, 58f, 120f, 120f)).toBeNull()

        // Hit-test rounded rect: center hits, extreme outer corner inside bbox misses due to rx/ry!
        expect(svg.hitTest(35f, 85f, 120f, 120f) === svg.findById("r-rounded")).toBe(true)
        expect(svg.hitTest(10.5f, 70.5f, 120f, 120f)).toBeNull()
    }
}

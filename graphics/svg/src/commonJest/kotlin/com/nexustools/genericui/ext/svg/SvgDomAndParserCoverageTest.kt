package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val svgDomAndParserCoverageSuite: JestSuiteNode = jestSuite("SvgDomAndParserCoverageTest") {

    it("exercises SvgElement classList, attributes, transformList, style props, and dirty tracking") {
        val svg = Svg(viewBox = SvgViewBox(0f, 0f, 100f, 100f))
        var dirtyCount = 0
        svg.onVectorSceneDirty = { dirtyCount++ }

        val rect = SvgRect(x = 1f, y = 2f, width = 30f, height = 20f, rx = 3f, ry = 4f)
        svg.addChild(rect)
        val vStart = svg.sceneVersion

        // classList operations: add, blank add, remove, iterator.remove, clear
        expect(rect.classList.add("   ")).toBe(false)
        expect(rect.classList.add("alpha")).toBe(true)
        expect(rect.classList.add("beta")).toBe(true)
        expect(rect.classList.size).toEqual(2)
        expect(rect.classList.remove("beta")).toBe(true)
        expect(rect.classList.remove("missing")).toBe(false)
        val clsIt = rect.classList.iterator()
        expect(clsIt.hasNext()).toBe(true)
        expect(clsIt.next()).toEqual("alpha")
        clsIt.remove()
        expect(rect.classList.size).toEqual(0)

        rect.addClass("one two")
        expect(rect.hasClass("one")).toBe(true)
        rect.addClass("one") // no-op
        rect.removeClass("two missing")
        expect(rect.hasClass("two")).toBe(false)
        rect.classList.clear()
        rect.classList.clear() // no-op when empty

        // className same-order no-op vs reorder vs replace
        rect.className = "a b"
        val vAfterSet = svg.sceneVersion
        rect.className = "a b"
        expect(svg.sceneVersion).toEqual(vAfterSet)
        rect.className = "b a"
        expect(svg.sceneVersion > vAfterSet).toBe(true)

        // id normalization & no-op
        rect.id = "  box1  "
        expect(rect.id).toEqual("box1")
        val vId = svg.sceneVersion
        rect.id = "box1"
        expect(svg.sceneVersion).toEqual(vId)

        // opacity, fill, stroke, linecap, linejoin, dasharray, dashoffset, clipPath, filter, visible
        rect.opacity = 1.5f
        expect(rect.opacity).toEqual(1f)
        rect.opacity = 0.75f
        rect.opacity = 0.75f
        rect.fill = SvgPaint.SolidColor(RgbaColor.RED)
        rect.fill = SvgPaint.SolidColor(RgbaColor.RED)
        rect.fillOpacity = 0.6f
        rect.fillOpacity = 0.6f
        rect.fillRule = SvgFillRule.EVENODD
        rect.fillRule = SvgFillRule.EVENODD
        rect.stroke = SvgPaint.CurrentColor
        rect.stroke = SvgPaint.CurrentColor
        rect.strokeWidth = -5f
        expect(rect.strokeWidth).toEqual(0f)
        rect.strokeWidth = 2f
        rect.strokeWidth = 2f
        rect.strokeOpacity = 0.4f
        rect.strokeOpacity = 0.4f
        rect.strokeLinecap = SvgStrokeLinecap.SQUARE
        rect.strokeLinecap = SvgStrokeLinecap.SQUARE
        rect.strokeLinejoin = SvgStrokeLinejoin.ROUND
        rect.strokeLinejoin = SvgStrokeLinejoin.ROUND
        rect.strokeDasharray = listOf(4f, 2f)
        rect.strokeDasharray = listOf(4f, 2f)
        rect.strokeDashoffset = 1.5f
        rect.strokeDashoffset = 1.5f
        rect.clipPathId = "url(#clip1)"
        rect.clipPathId = "#clip1"
        expect(rect.clipPathId).toEqual("clip1")
        rect.filterRef = "none"
        expect(rect.filterRef).toBeNull()
        rect.filterRef = "url(#filt1)"
        rect.filterRef = "#filt1"
        expect(rect.filterRef).toEqual("filt1")
        rect.visible = false
        rect.visible = false
        rect.visible = true

        // transformList add, set, removeAt, setTransform
        rect.transformList.add(SvgTransform.translate(5f, 6f))
        val prevT = rect.transformList.set(0, SvgTransform.scale(2f, 3f))
        expect(prevT).toEqual(SvgTransform.Translate(5f, 6f))
        rect.transformList.set(0, SvgTransform.scale(2f, 3f))
        expect(rect.transformList.removeAt(0)).toEqual(SvgTransform.Scale(2f, 3f))
        rect.setTransform("rotate(45 10 10)")
        expect(rect.transformList.size).toEqual(1)

        // attributes map: put, same put, entries.add, entries.iterator.remove, remove, clear
        rect.attributes["data-a"] = "1"
        rect.attributes["data-a"] = "1"
        rect.attributes["data-b"] = "2"
        val entries = rect.attributes.entries
        expect(entries.size).toEqual(2)
        val entryToAdd = object : MutableMap.MutableEntry<String, String> {
            override val key: String = "data-c"
            override val value: String = "3"
            override fun setValue(newValue: String): String = newValue
        }
        expect(entries.add(entryToAdd)).toBe(true)
        expect(entries.add(entryToAdd)).toBe(false)
        val attrIt = entries.iterator()
        expect(attrIt.hasNext()).toBe(true)
        val firstEntry = attrIt.next()
        expect(firstEntry.key).toEqual("data-a")
        attrIt.remove()
        expect(rect.attributes.containsKey("data-a")).toBe(false)
        expect(rect.attributes.remove("data-b")).toEqual("2")
        expect(rect.attributes.remove("missing")).toBeNull()
        rect.attributes.clear()
        rect.attributes.clear()
        expect(rect.attributes.size).toEqual(0)
        expect(dirtyCount > 0).toBe(true)
        expect(svg.sceneVersion > vStart).toBe(true)
    }

    it("exercises all SVG shape, container, gradient, and filter DOM mutations and cloning") {
        val svg = Svg(viewBox = SvgViewBox(0f, 0f, 200f, 200f))
        svg.xmlns = "   "
        expect(svg.xmlns).toEqual("http://www.w3.org/2000/svg")
        svg.xmlns = "http://www.w3.org/2000/svg"
        svg.xmlns = "urn:custom:svg"
        svg.svgWidth = -10f
        expect(svg.svgWidth).toEqual(0f)
        svg.svgWidth = 200f
        svg.svgHeight = 150f

        // SvgRect setters + clone
        val r = SvgRect(1f, 2f, 30f, 40f, 2f, 3f)
        r.x = 1f; r.x = 5f
        r.y = 2f; r.y = 6f
        r.width = 30f; r.width = -1f; expect(r.width).toEqual(0f); r.width = 50f
        r.height = 40f; r.height = 60f
        r.rx = 2f; r.rx = 4f
        r.ry = 3f; r.ry = 5f
        val rClone = r.cloneElement()
        expect(rClone.width).toEqual(50f)

        // SvgCircle setters + clone
        val c = SvgCircle(10f, 10f, 5f)
        c.cx = 10f; c.cx = 15f
        c.cy = 10f; c.cy = 20f
        c.r = 5f; c.r = -2f; expect(c.r).toEqual(0f); c.r = 12f
        expect(c.cloneElement().r).toEqual(12f)

        // SvgEllipse setters + clone
        val el = SvgEllipse(10f, 20f, 8f, 4f)
        el.cx = 10f; el.cx = 12f
        el.cy = 20f; el.cy = 22f
        el.rx = 8f; el.rx = 14f
        el.ry = 4f; el.ry = 9f
        expect(el.cloneElement().ry).toEqual(9f)

        // SvgLine setters + clone
        val ln = SvgLine(0f, 0f, 10f, 10f)
        ln.x1 = 0f; ln.x1 = 2f
        ln.y1 = 0f; ln.y1 = 3f
        ln.x2 = 10f; ln.x2 = 18f
        ln.y2 = 10f; ln.y2 = 22f
        expect(ln.cloneElement().x2).toEqual(18f)

        // SvgPolyline & SvgPolygon setters + clone
        val pl = SvgPolyline(listOf(SvgPoint(0f, 0f), SvgPoint(5f, 5f)))
        pl.points = listOf(SvgPoint(0f, 0f), SvgPoint(5f, 5f))
        pl.points = listOf(SvgPoint(1f, 1f), SvgPoint(9f, 9f))
        expect(pl.cloneElement().points.size).toEqual(2)

        val pg = SvgPolygon(listOf(SvgPoint(0f, 0f), SvgPoint(10f, 0f), SvgPoint(5f, 10f)))
        pg.points = listOf(SvgPoint(0f, 0f), SvgPoint(10f, 0f), SvgPoint(5f, 10f))
        pg.points = listOf(SvgPoint(1f, 1f), SvgPoint(12f, 1f), SvgPoint(6f, 12f))
        expect(pg.cloneElement().points.size).toEqual(3)

        // SvgPath commands setter, d no-op, resolveSubpaths cache reuse & invalidation, clone
        val path = SvgPath("M 0 0 L 10 10")
        path.d = "M 0 0 L 10 10"
        val sub1 = path.resolveSubpaths(0.25f)
        val sub2 = path.resolveSubpaths(0.25f)
        expect(sub1 === sub2).toBe(true)
        val sub3 = path.resolveSubpaths(2.0f)
        expect(sub3.isNotEmpty()).toBe(true)
        path.commands = listOf(SvgPathCommand.MoveTo(0f, 0f), SvgPathCommand.LineTo(20f, 20f))
        expect(path.d.contains("20")).toBe(true)
        expect(path.cloneElement().d).toEqual(path.d)

        // SvgText setters + clone
        val txt = SvgText(1f, 2f, "Hello", 12f, "serif", "bold", "middle")
        txt.x = 1f; txt.x = 5f
        txt.y = 2f; txt.y = 15f
        txt.text = "Hello"; txt.text = "World"
        txt.fontSize = 12f; txt.fontSize = 0f; expect(txt.fontSize).toEqual(0.1f); txt.fontSize = 18f
        txt.fontFamily = "serif"; txt.fontFamily = "  "; expect(txt.fontFamily).toEqual("sans-serif"); txt.fontFamily = "mono"
        txt.fontWeight = "bold"; txt.fontWeight = " "; expect(txt.fontWeight).toEqual("normal"); txt.fontWeight = "700"
        txt.textAnchor = "middle"; txt.textAnchor = " "; expect(txt.textAnchor).toEqual("start"); txt.textAnchor = "END"
        expect(txt.textAnchor).toEqual("end")
        expect(txt.cloneElement().text).toEqual("World")

        // SvgUse setters + clone
        val use = SvgUse("#r1", 1f, 2f, 10f, 10f)
        use.href = "#r1"; use.href = " #c1 "
        expect(use.targetId).toEqual("c1")
        use.x = 1f; use.x = 4f
        use.y = 2f; use.y = 8f
        use.width = 10f; use.width = -3f; expect(use.width).toEqual(0f); use.width = 20f
        use.height = 10f; use.height = 25f
        expect(use.cloneElement().targetId).toEqual("c1")

        // SvgLinearGradient, SvgRadialGradient, SvgGradientStop
        val stop0 = SvgGradientStop(0f, RgbaColor.RED, 0.5f)
        val stop1 = SvgGradientStop(1f, RgbaColor.BLUE, 1f)
        val lg = SvgLinearGradient("lg1", 0f, 0f, 1f, 0f, stops = listOf(stop0))
        svg.defs.addChild(lg)
        lg.x1 = 0f; lg.x1 = 0.1f
        lg.y1 = 0f; lg.y1 = 0.2f
        lg.x2 = 1f; lg.x2 = 0.9f
        lg.y2 = 0f; lg.y2 = 0.8f
        lg.gradientUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX
        lg.gradientUnits = SvgGradientUnits.USER_SPACE_ON_USE
        lg.spreadMethod = "pad"; lg.spreadMethod = "  "; expect(lg.spreadMethod).toEqual("pad")
        lg.spreadMethod = "REPEAT"
        expect(lg.spreadMethod).toEqual("repeat")
        lg.gradientTransform.add(SvgTransform.translate(1f, 2f))
        lg.gradientTransform.set(0, SvgTransform.rotate(30f))
        expect(lg.gradientTransform.removeAt(0)).toEqual(SvgTransform.Rotate(30f))
        lg.stops.add(stop1)
        lg.stops.set(1, SvgGradientStop(0.8f, RgbaColor.GREEN, 0.9f))
        expect(stop1.ownerGradient).toBeNull()
        val removedStop = lg.stops.removeAt(1)
        expect(removedStop.ownerGradient).toBeNull()

        stop0.offset = 0f; stop0.offset = 0.2f
        stop0.color = RgbaColor.RED; stop0.color = RgbaColor.WHITE
        stop0.opacity = 0.5f; stop0.opacity = 0.7f
        val stopCopy = stop0.copy()
        expect(stopCopy).toEqual(stop0)
        expect(stopCopy.hashCode()).toEqual(stop0.hashCode())
        expect(stopCopy == stop1).toBe(false)
        expect(lg.cloneElement().stops.size).toEqual(1)

        val rgStop = SvgGradientStop(0f, RgbaColor.BLACK, 1f)
        val rg = SvgRadialGradient("rg1", 0.5f, 0.5f, 0.5f, 0.2f, 0.2f, stops = listOf(rgStop))
        svg.defs.addChild(rg)
        rg.cx = 0.5f; rg.cx = 0.4f
        rg.cy = 0.5f; rg.cy = 0.6f
        rg.r = 0.5f; rg.r = -1f; expect(rg.r).toEqual(0f); rg.r = 0.7f
        rg.fx = 0.2f; rg.fx = 0.3f
        rg.fy = 0.2f; rg.fy = 0.35f
        rg.gradientUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX
        rg.gradientUnits = SvgGradientUnits.USER_SPACE_ON_USE
        rg.spreadMethod = "pad"; rg.spreadMethod = "   "; rg.spreadMethod = "reflect"
        rg.gradientTransform.add(SvgTransform.scale(2f))
        rg.gradientTransform.set(0, SvgTransform.skewX(10f))
        rg.gradientTransform.removeAt(0)
        rg.addStop(0.5f, RgbaColor.GREEN)
        rg.stops.set(1, SvgGradientStop(0.9f, RgbaColor.BLUE))
        rg.stops.removeAt(1)
        expect(rg.cloneElement().spreadMethod).toEqual("reflect")

        // SvgDefs, SvgGroup, SvgClipPath container operations & reparenting
        val grp = SvgGroup().apply { id = "g1" }
        grp.addChild(r)
        grp.insertChild(0, r) // reorder inside same parent
        grp.addChild(c)
        svg.addChild(grp)
        // Reparent r from grp to svg
        svg.insertChild(0, r)
        expect(r.parentElement).toBeNull()
        expect(grp.removeChild(r)).toBe(false)
        expect(grp.removeChild(c)).toBe(true)
        grp.clearChildren() // empty no-op
        grp.addChild(el)
        val grpClone = grp.cloneElement()
        expect(grpClone.children.size).toEqual(1)
        grp.clearChildren()
        expect(grp.children.size).toEqual(0)

        val clip = SvgClipPath("clipA").apply {
            clipPathUnits = SvgGradientUnits.USER_SPACE_ON_USE
            clipPathUnits = SvgGradientUnits.OBJECT_BOUNDING_BOX
            addChild(ln)
            insertChild(0, ln)
        }
        svg.defs.addChild(clip)
        expect(svg.defs.findClipPath("clipA") === clip).toBe(true)
        expect(svg.defs.findFilter("missing")).toBeNull()
        val defsClone = svg.defs.cloneElement()
        expect(defsClone.children.size).toEqual(svg.defs.children.size)
        expect(clip.cloneElement().children.size).toEqual(1)
        expect(clip.removeChild(ln)).toBe(true)
        expect(clip.removeChild(ln)).toBe(false)
        clip.addChild(pl)
        clip.clearChildren()
        clip.clearChildren()

        svg.defs.insertChild(0, lg) // reorder inside defs
        expect(svg.defs.removeChild(rg)).toBe(true)
        expect(svg.defs.removeChild(rg)).toBe(false)
        svg.defs.clearChildren()
        svg.defs.clearChildren()
        svg.clearChildren()
        svg.clearChildren()
        expect(svg.children.size).toEqual(0)
    }

    it("exercises Svg intrinsic sizing, selectors, path parser edge cases, color/transform/aspect parsers") {
        // Svg.resolveIntrinsicPixelSize branches
        val svgSized = Svg(viewBox = SvgViewBox(0f, 0f, 100f, 50f))
        svgSized.style.width = CssLength(200f, CssUnit.PX)
        expect(svgSized.resolveIntrinsicPixelSize()).toEqual(com.nexustools.genericui.geometry.Size(200, 100))
        svgSized.style.width = null
        svgSized.style.height = CssLength(100f, CssUnit.PX)
        expect(svgSized.resolveIntrinsicPixelSize()).toEqual(com.nexustools.genericui.geometry.Size(200, 100))
        svgSized.style.width = CssLength(300f, CssUnit.PX)
        svgSized.style.height = CssLength(120f, CssUnit.PX)
        expect(svgSized.resolveIntrinsicPixelSize(maxWidthPx = 150, maxHeightPx = 60))
            .toEqual(com.nexustools.genericui.geometry.Size(150, 60))
        val svgNoVb = Svg()
        expect(svgNoVb.resolveIntrinsicPixelSize(maxWidthPx = 100, maxHeightPx = 40).height).toEqual(40)

        // querySelectorAll edge cases: empty, invalid trailing dot, comma union, wildcard, descendant vs direct child
        val root = Svg()
        val outer = SvgGroup().apply { id = "outer"; addClass("wrap") }
        val inner = SvgGroup().apply { id = "inner" }
        val leaf = SvgCircle(5f, 5f, 3f).apply { id = "dot"; addClass("c1") }
        inner.addChild(leaf)
        outer.addChild(inner)
        root.addChild(outer)
        expect(root.querySelectorAll("   ").size).toEqual(0)
        expect(root.querySelectorAll(".").size).toEqual(0)
        expect(root.querySelectorAll("#outer > circle").size).toEqual(0)
        expect(root.querySelectorAll("#outer circle").size).toEqual(1)
        expect(root.querySelectorAll("*, #dot.c1").size >= 3).toBe(true)

        // SvgPathParser & SvgPathCommand edge cases
        expect(SvgPathParser.parseCommands("123 M 0 0 L 10 0 C 1 2 3 4 5 6 S 7 8 9 10 Q 1 2 3 4 T 5 6 A 2 2 0 1 1 10 10 Z").isNotEmpty()).toBe(true)
        // Invalid flag in arc + malformed scientific notation rollback + relative smooth commands without preceding move
        val weirdCmds = SvgPathParser.parseCommands("l 5 5 s 2 2 4 0 t 3 0 A 1 1 0 0 1 15 15 A 1 1 0 2 0 20 20")
        expect(weirdCmds.size >= 4).toBe(true)
        val subWeird = SvgPathParser.flattenSubpaths(weirdCmds, tolerance = 0.2f)
        expect(subWeird.isNotEmpty()).toBe(true)
        // Arc scaling (lambda > 1) and both sweep branches
        val arcCmds = SvgPathParser.parseCommands("M 0 0 A 2 1 30 0 1 20 0 A 2 1 30 1 0 0 0")
        expect(SvgPathParser.flattenSubpaths(arcCmds).isNotEmpty()).toBe(true)
        // Sci-notation numbers in path and points
        val sciCmds = SvgPathParser.parseCommands("M 1e+1 2.5E-1 L 3eX 4")
        expect(sciCmds.isNotEmpty()).toBe(true)
        expect(SvgPoint.parsePoints("  ")).toEqual(emptyList<SvgPoint>())
        expect(SvgPoint.parsePoints("1.5e+1,2.5e-1 3e+ 4 garbage 5")).toEqual(listOf(SvgPoint(15f, 0.25f), SvgPoint(3f, 4f)))
        expect(SvgPoint.formatSvgNumber(Float.NaN)).toEqual("0")
        expect(SvgPoint.formatSvgNumber(1.2500f)).toEqual("1.25")

        // SvgPathCommand toSvgString relative & absolute
        expect(SvgPathCommand.CubicBezierTo(1f, 2f, 3f, 4f, 5f, 6f, true).toSvgString().startsWith("c")).toBe(true)
        expect(SvgPathCommand.SmoothCubicBezierTo(3f, 4f, 5f, 6f, true).toSvgString().startsWith("s")).toBe(true)
        expect(SvgPathCommand.QuadraticBezierTo(1f, 2f, 3f, 4f, true).toSvgString().startsWith("q")).toBe(true)
        expect(SvgPathCommand.SmoothQuadraticBezierTo(3f, 4f, true).toSvgString().startsWith("t")).toBe(true)
        expect(SvgPathCommand.ArcTo(5f, 5f, 0f, true, false, 10f, 10f, true).toSvgString().startsWith("a")).toBe(true)

        // SvgColorParser edge cases: #RGBA, rgb% with /, hsl units (deg/rad/grad/turn), saturation=0, sectors
        expect(SvgColorParser.parse("#f08c")).toEqual(RgbaColor(255, 0, 136, 204))
        expect(SvgColorParser.parse("#zzzz")).toBeNull()
        expect(SvgColorParser.parse("#12345")).toBeNull()
        expect(SvgColorParser.parse("rgb(100% 50% 0% / 50%)")).toBeNotNull()
        expect(SvgColorParser.parse("hsl(120deg 100% 50% / 0.5)")).toBeNotNull()
        expect(SvgColorParser.parse("hsl(3.14159rad 50% 50%)")).toBeNotNull()
        expect(SvgColorParser.parse("hsl(200grad 50% 50%)")).toBeNotNull()
        expect(SvgColorParser.parse("hsl(0.75turn 50% 50%)")).toBeNotNull()
        expect(SvgColorParser.parse("hsl(0 0% 50%)")).toEqual(RgbaColor(128, 128, 128, 255))
        expect(SvgColorParser.parse("hsl(240 100% 25%)")).toBeNotNull()
        expect(SvgColorParser.parse("rebeccapurple")).toBeNotNull()

        // SvgTransform edge cases
        val singular = SvgTransform.AffineMatrix(1f, 2f, 2f, 4f, 0f, 0f)
        expect(singular.inverse()).toBeNull()
        val tList = SvgTransform.parseTransformList("translate (10) scale(2, 3) rotate(45) skewX(10) skewY(15) matrix(1 0 0 1 2 3) bad")
        expect(tList.size).toEqual(6)
        expect(SvgTransform.formatTransformList(tList).contains("skewX(10)")).toBe(true)
        expect(SvgTransform.parseTransformList("translate(1, 2")).toEqual(emptyList<SvgTransform>())

        // SvgPreserveAspectRatio & SvgPaint edge cases
        expect(SvgPreserveAspectRatio.parse("   ")).toBeNull()
        expect(SvgPreserveAspectRatio.parse("unknown meet")).toBeNull()
        expect(SvgPreserveAspectRatio.parse("xMinYMax invalid")?.meetOrSlice).toEqual(SvgPreserveAspectRatio.MeetOrSlice.MEET)
        expect(SvgPaint.parse("url(#grad) #ff0000")).toEqual(SvgPaint.GradientRef("grad", RgbaColor(255, 0, 0, 255)))
        expect(SvgPaint.GradientRef("grad", RgbaColor(255, 0, 0, 255)).toSvgString()).toEqual("url(#grad) #ff0000")
        expect(SvgPaint.parse("inherit")).toBeNull()
        expect(SvgPaint.parse("")).toBeNull()
    }

    it("exercises SvgSoftwareRasterizer filters, foreignObject, nested clipPath, focal radial gradient, dashed strokes, and viewport fallbacks") {
        // 1. Viewport without viewBox (svgWidth/svgHeight and none)
        val noVb = Svg(svgWidth = 40f, svgHeight = 40f).apply {
            addChild(SvgRect(0f, 0f, 40f, 40f).apply { fill = SvgPaint.CurrentColor })
        }
        val noVbBuf = noVb.renderToImageBuffer(80, 80)
        expect(noVbBuf.getPixel(40, 40).a).toEqual(255)

        val rawIdentity = Svg().apply {
            addChild(SvgRect(0f, 0f, 10f, 10f).apply { fill = SvgPaint.GradientRef("missing-id", RgbaColor(10, 200, 30, 255)) })
        }
        val rawBuf = rawIdentity.renderToImageBuffer(20, 20)
        expect(rawBuf.getPixel(5, 5)).toEqual(RgbaColor(10, 200, 30, 255))

        // 2. Complex clipPath with <g>, <use>, cycle guard, and nested parent clip
        val svgClip = Svg(viewBox = SvgViewBox(0f, 0f, 100f, 100f)).apply {
            defs.addChild(SvgRect(0f, 0f, 50f, 50f).apply { id = "mask-rect" })
            defs.addChild(SvgClipPath("outer-clip").apply {
                addChild(SvgRect(0f, 0f, 80f, 80f))
            })
            defs.addChild(SvgClipPath("inner-clip").apply {
                addChild(SvgGroup().apply {
                    addChild(SvgUse(href = "#mask-rect", x = 10f, y = 10f))
                })
            })
            addChild(SvgGroup().apply {
                clipPathId = "outer-clip"
                addChild(SvgRect(0f, 0f, 100f, 100f).apply {
                    fill = SvgPaint.SolidColor(RgbaColor(255, 0, 0, 255))
                    clipPathId = "inner-clip"
                })
            })
        }
        val clipBuf = svgClip.renderToImageBuffer(100, 100)
        expect(clipBuf.getPixel(30, 30).r > 200).toBe(true)
        expect(clipBuf.getPixel(5, 5).a).toEqual(0)

        // 3. Radial gradient with off-center focal point + negative dashoffset + odd dasharray + round caps
        val svgGrad = Svg(viewBox = SvgViewBox(0f, 0f, 100f, 100f)).apply {
            defs.addChild(SvgRadialGradient("fgrad", cx = 0.5f, cy = 0.5f, r = 0.5f, fx = 0.25f, fy = 0.25f).apply {
                addStop(0f, RgbaColor.WHITE)
                addStop(1f, RgbaColor.BLUE)
            })
            addChild(SvgCircle(50f, 50f, 40f).apply {
                fill = SvgPaint.GradientRef("fgrad")
                stroke = SvgPaint.SolidColor(RgbaColor.RED)
                strokeWidth = 6f
                strokeLinecap = SvgStrokeLinecap.ROUND
                strokeLinejoin = SvgStrokeLinejoin.MITER
                strokeDasharray = listOf(8f, 4f, 6f) // odd length -> doubled
                strokeDashoffset = -5f
            })
            // Text with fill=None and stroke=None (early return)
            addChild(SvgText(10f, 10f, "NOOP").apply {
                fill = SvgPaint.None
                stroke = SvgPaint.None
            })
        }
        val gradBuf = svgGrad.renderToImageBuffer(100, 100)
        expect(gradBuf.getPixel(35, 35).a > 200).toBe(true)

        // 4. Filter pipeline: SourceAlpha, BackgroundImage, BackgroundAlpha, feDropShadow, feGaussianBlur (vertical-only), feColorMatrix, feOffset, feFlood
        val svgFilter = Svg(viewBox = SvgViewBox(0f, 0f, 80f, 80f)).apply {
            defs.addChild(SvgFilter("f1").apply {
                addChild(SvgFeFlood(RgbaColor(0, 100, 200, 128), floodOpacity = 0.8f).apply { result = "fl" })
                addChild(SvgFeOffset(dx = 2f, dy = 2f).apply { inSource = "SourceAlpha"; result = "off" })
                addChild(SvgFeGaussianBlur(stdDeviationX = 0f, stdDeviationY = 1.5f).apply { inSource = "off"; result = "blurV" })
                addChild(SvgFeColorMatrix(type = "saturate", values = "0.5").apply { inSource = "BackgroundImage"; result = "bg" })
                addChild(SvgFeDropShadow(dx = 3f, dy = 3f, stdDeviationX = 1.5f, stdDeviationY = 1.5f, floodColor = RgbaColor.BLACK, floodOpacity = 0.7f).apply {
                    inSource = "SourceGraphic"
                })
            })
            addChild(SvgRect(15f, 15f, 30f, 30f).apply {
                fill = SvgPaint.SolidColor(RgbaColor(255, 80, 0, 255))
                filterRef = "f1"
            })
        }
        val filtBuf = svgFilter.renderToImageBuffer(80, 80)
        expect(filtBuf.getPixel(30, 30).a > 200).toBe(true)
        // Drop shadow halo outside bottom-right of rect
        expect(filtBuf.getPixel(47, 47).a > 0).toBe(true)

        // 5. ForeignObject rendering
        val svgFo = Svg(viewBox = SvgViewBox(0f, 0f, 60f, 60f)).apply {
            addChild(SvgForeignObject(10f, 10f, 30f, 20f, "<p>Hi</p>").apply {
                id = "fo1"
                opacity = 0.9f
            })
        }
        val foRendered = SvgSoftwareRasterizer.render(svgFo, 60, 60) { _, w, h ->
            ImageBuffer(w, h, PixelFormat.RGBA_8888).apply {
                fill(RgbaColor(0, 200, 100, 255))
            }
        }
        expect(foRendered.getPixel(20, 20).g > 150).toBe(true)
        expect(foRendered.getPixel(2, 2).a).toEqual(0)

        // 6. Document parser & XML serializer round-trip with <g><defs>, <feFlood>, <filter> primitives
        val filterDoc = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 60 60">
              <defs>
                <filter id="fx">
                  <feFlood flood-color="#00ff00" flood-opacity="0.5" x="0" y="0" width="60" height="60"/>
                  <feDropShadow dx="1" dy="2" stdDeviation="1 2" flood-color="#000000" flood-opacity="0.6"/>
                </filter>
              </defs>
              <g>
                <defs><rect id="nestedDef" x="0" y="0" width="5" height="5"/></defs>
                <rect x="5" y="5" width="20" height="20" filter="url(#fx)" stroke="#111" stroke-dasharray="3,2" stroke-dashoffset="1"/>
              </g>
            </svg>
        """.trimIndent()
        val parsedFx = Svg.fromXml(filterDoc)
        val outFx = parsedFx.toXml(pretty = true)
        expect(outFx.contains("feFlood")).toBe(true)
        expect(outFx.contains("feDropShadow")).toBe(true)
        expect(outFx.contains("stroke-dasharray")).toBe(true)
    }
}

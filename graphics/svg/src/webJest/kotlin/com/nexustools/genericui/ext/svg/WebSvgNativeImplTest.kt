package com.nexustools.genericui.ext.svg

import com.nexustools.genericui.component.htmlcompat.Div
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.ext.svg.web.WebSvgDomBridge
import com.nexustools.genericui.ext.svg.web.WebSvgNativeImpl
import com.nexustools.genericui.ext.svg.web.WebSvgProvider
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.web.WebNativeFactory
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class TestWebHostRoot(private val factory: NativeFactory) : Div() {
    override fun resolveActiveFactory(): NativeFactory? = factory
}

@JestSuite
val webSvgNativeImplSuite: JestSuiteNode = jestSuite("WebSvgNativeImplTest") {
    afterEach {

        SvgExtension.resetProviderForTests()

    }


    it("webSvgSyncsDomHierarchyMutationsAndEvents") {

        WebSvgProvider.install()
        val svg = Svg(
            viewBox = SvgViewBox(0f, 0f, 120f, 80f),
            svgWidth = 120f,
            svgHeight = 80f
        ).apply {
            id = "root-svg-host"
        }

        var groupClicks = 0
        var rectClicks = 0
        var entered = 0
        var left = 0

        svg.defs.addChild(
            SvgLinearGradient(id = "sky").apply {
                addStop(0f, RgbaColor(0, 120, 255, 255))
                addStop(1f, RgbaColor(255, 255, 255, 255))
            }
        )
        val group = SvgGroup().apply {
            id = "card-group"
            onClick = { groupClicks++ }
        }
        val rect = SvgRect(x = 10f, y = 10f, width = 60f, height = 40f).apply {
            id = "hero-rect"
            fill = SvgPaint.GradientRef("sky")
            onClick = { rectClicks++ }
            onPointerEnter = { entered++ }
            onPointerLeave = { left++ }
        }
        val label = SvgText(x = 20f, y = 65f, text = "OK", fontSize = 18f).apply {
            id = "status-text"
        }
        group.addChild(rect)
        svg.addChild(group)
        svg.addChild(label)

        val host = TestWebHostRoot(WebNativeFactory())
        host.addChild(svg)

        val impl = (svg.ensureNativeImpl()).also { expect(it is WebSvgNativeImpl).toBe(true) } as WebSvgNativeImpl
        expect(impl.nativeWidget.tagName).toEqual("genericui:svg")
        expect(impl.hitTestViewport(30f, 25f) === rect).toBe(true)

        if (!WebSvgDomBridge.isBrowserEnvironment()) {
            expect(impl.svgRootElement.tagName).toEqual("svg")
            expect(impl.svgRootElement.getAttribute("viewBox")).toEqual("0 0 120 80")

            val domRect = (impl.findSvgDomById("hero-rect")).also { expect(it).toBeNotNull() }!!
            expect(domRect.getAttribute("fill")).toEqual("url(#sky)")
            expect(impl.findSvgDomById("status-text")?.textContent).toEqual("OK")

            // Mutate SVG scene graph and verify live sync onto DOM nodes
            rect.width = 90f
            label.text = "LIVE"
            expect(impl.findSvgDomById("hero-rect")?.getAttribute("width")).toEqual("90")
            expect(impl.findSvgDomById("status-text")?.textContent).toEqual("LIVE")

            val updatedRectDom = (impl.findSvgDomById("hero-rect")).also { expect(it).toBeNotNull() }!!
            updatedRectDom.dispatchEvent("mouseenter")
            updatedRectDom.click()
            updatedRectDom.dispatchEvent("mouseleave")

            expect(entered).toEqual(1)
            expect(left).toEqual(1)
            expect(rectClicks).toEqual(1)
            expect(groupClicks).toEqual(1)

            val html = impl.nativeWidget.toOuterHtml()
            expect(html.contains("<svg")).toBe(true)
            expect(html.contains("linearGradient")).toBe(true)
            expect(html.contains("LIVE")).toBe(true)
        } else {
            expect(impl.nativeWidget.nativeBrowserPeer).toBeNotNull()
            rect.width = 90f
            expect(impl.hitTestViewport(85f, 25f) === rect).toBe(true)
        }

    }
}

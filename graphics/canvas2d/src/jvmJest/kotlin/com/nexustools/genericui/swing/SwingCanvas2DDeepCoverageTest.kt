package com.nexustools.genericui.swing

import com.nexustools.genericui.ext.canvas2d.Canvas2DExtension
import com.nexustools.genericui.ext.canvas2d.swing.SwingCanvas2DProvider
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import java.awt.image.BufferedImage
import javax.swing.JComponent

@JestSuite
val swingCanvas2DDeepCoverageSuite: JestSuiteNode = jestSuite("SwingCanvas2DDeepCoverageTest") {

    it("covers SwingCanvas2DProvider, SwingCanvas2DImpl styling, VBlank swap, and SwingCanvas2DPanel paintComponent", timeoutMs = 15_000L) {
        SwingCanvas2DProvider.install()
        val standaloneCtx = SwingCanvas2DProvider.createSwingCanvas2DContext(32, 24)
        expect(standaloneCtx.width).toEqual(32)
        standaloneCtx.imageBuffer.dispose()

        val impl = Canvas2DExtension.createCanvas2DNative(48, 36) as SwingCanvas2DImpl
        try {
            expect(impl.getSurfaceWidth()).toEqual(48)
            expect(impl.getSurfaceHeight()).toEqual(36)

            var resizedTo: Pair<Int, Int>? = null
            var beforePresentCalls = 0
            impl.setOnSurfaceResizedListener { w, h -> resizedTo = w to h }
            impl.setOnBeforeFramePresentListener { _, _ -> beforePresentCalls++ }

            val style = ComponentStyle().apply {
                width = CssLength.px(64)
                height = CssLength.px(40)
            }
            impl.applyComponentStyle(style)
            expect(resizedTo).toEqual(64 to 40)
            expect(impl.getSurfaceWidth()).toEqual(64)
            expect(impl.getSurfaceHeight()).toEqual(40)

            val ctx = impl.getRenderingContext()
            ctx.setFillColor(RgbaColor(220, 40, 60, 255))
            ctx.fillRect(0f, 0f, 64f, 40f)
            impl.requestSingleRender()
            expect(beforePresentCalls).toEqual(1)

            val rgba = impl.captureFrameToRgba()
            expect(rgba.size).toEqual(64 * 40 * 4)

            val panel = impl.nativeWidget as JComponent
            panel.setSize(64, 40)
            val targetImg = BufferedImage(64, 40, BufferedImage.TYPE_INT_ARGB)
            val g2 = targetImg.createGraphics()
            try {
                panel.paint(g2)
            } finally {
                g2.dispose()
            }
            val centerPixel = targetImg.getRGB(32, 20)
            val r = (centerPixel ushr 16) and 0xFF
            expect(r >= 200).toBe(true)
        } finally {
            impl.dispose()
        }
    }
}

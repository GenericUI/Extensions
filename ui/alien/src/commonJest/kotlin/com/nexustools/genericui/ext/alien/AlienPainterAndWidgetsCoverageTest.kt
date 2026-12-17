package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuContext2DBackend
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val alienPainterAndWidgetsCoverageSuite: JestSuiteNode = jestSuite("AlienPainterAndWidgetsCoverageTest") {

    it("AlienBootstrapPainter paints focus rings, outer/inset shadows, gradients, per-side dashed/dotted borders, text decorations, and cutTransparentHole") {
        val buf = DefaultCpuImageBuffer(180, 140)
        val ctx = DefaultCpuContext2DBackend(buf)

        // 1. Focus ring + outer & inset CssShadowList + LinearGradient + per-side dashed/dotted borders + outline
        val boxStyle = AlienResolvedVisualStyle(
            backgroundColor = RgbaColor(240, 245, 255, 255),
            backgroundGradient = LinearGradient(
                45f,
                GradientStop(RgbaColor.RED, 0f),
                GradientStop(RgbaColor.BLUE, 1f)
            ),
            focusRingColor = RgbaColor(13, 110, 253, 96),
            focusRingSpreadPx = 4f,
            boxShadowList = CssShadowList.of(
                CssShadow.px(offsetX = 2f, offsetY = 3f, blurRadius = 4f, spreadRadius = 1f, color = RgbaColor(0, 0, 0, 100), inset = false),
                CssShadow.px(offsetX = 1f, offsetY = 1f, blurRadius = 3f, spreadRadius = 1f, color = RgbaColor(0, 0, 0, 80), inset = true)
            ),
            cornerRadii = CssCornerRadii.px(8, 12, 6, 4),
            borderTopWidthPx = 2f,
            borderRightWidthPx = 3f,
            borderBottomWidthPx = 2f,
            borderLeftWidthPx = 1f,
            borderTopColor = RgbaColor.RED,
            borderRightColor = RgbaColor.GREEN,
            borderBottomColor = RgbaColor.BLUE,
            borderLeftColor = RgbaColor.BLACK,
            borderTopStyle = "dashed",
            borderRightStyle = "dotted",
            borderBottomStyle = "solid",
            borderLeftStyle = "dashed",
            outlineWidthPx = 2f,
            outlineStyle = "dashed",
            outlineColor = RgbaColor(255, 128, 0, 200),
            outlineOffsetPx = 2f
        )
        AlienBootstrapPainter.paintBoxSurface(ctx, Rect(16, 16, 120, 80), boxStyle)

        // 2. RadialGradient (ellipse) + soft CSS box-shadow + background image layer
        val smallImg = ImageBuffer(4, 4, PixelFormat.RGBA_8888, bytes = ByteArray(4 * 4 * 4) { 255.toByte() })
        val radialStyle = AlienResolvedVisualStyle(
            backgroundColor = RgbaColor.WHITE,
            backgroundImage = CssBackgroundImage.layered(
                CssBackgroundImage.fromGradient(
                    RadialGradient(
                        centerX = 0.5f,
                        centerY = 0.5f,
                        radiusX = 0.6f,
                        radiusY = 0.3f,
                        shape = RadialGradientShape.ELLIPSE,
                        stops = listOf(GradientStop(RgbaColor.GREEN, 0f), GradientStop(RgbaColor.TRANSPARENT, 1f))
                    )
                ),
                CssBackgroundImage.fromImageBuffer(smallImg)
            ),
            backgroundSize = "cover",
            boxShadowCss = "0px 4px 16px rgba(0, 0, 0, 0.3)",
            borderRadiusPercent = 25f,
            borderWidthPx = 2f,
            borderColor = RgbaColor.BLACK,
            borderStyle = "solid"
        )
        AlienBootstrapPainter.paintBoxSurface(ctx, Rect(20, 20, 80, 50), radialStyle)

        // 3. paintImageBuffer across all ObjectFit modes (with and without rounded clip)
        for (fit in ObjectFit.entries) {
            AlienBootstrapPainter.paintImageBuffer(ctx, Rect(10, 10, 24, 16), smallImg, fit, radialStyle)
            AlienBootstrapPainter.paintImageBuffer(ctx, Rect(10, 10, 24, 16), smallImg, fit, null)
        }

        // 4. paintListMarker variants
        for ((idx, listStyle) in listOf("disc", "circle", "square", "lower-alpha", "upper-alpha", "decimal").withIndex()) {
            AlienBootstrapPainter.paintListMarker(
                ctx,
                Rect(30, 20 + idx * 14, 80, 14),
                AlienResolvedVisualStyle(listStyleType = listStyle, textColor = RgbaColor.BLACK),
                itemIndex = idx + 1
            )
        }

        // 5. paintPseudoElementBox (:before and :after)
        val pseudoStyle = AlienResolvedVisualStyle(
            content = "*",
            position = "absolute",
            rightCss = "4px",
            topCss = "2px",
            backgroundColor = RgbaColor.RED,
            textColor = RgbaColor.WHITE,
            padding = EdgeInsets(2, 4, 2, 4)
        )
        AlienBootstrapPainter.paintPseudoElementBox(ctx, Rect(10, 10, 80, 30), pseudoStyle, isAfter = true)

        // 6. paintText: uppercase/capitalize, textShadow, underline/line-through/overline, word wrapping, ellipsis
        val textStyle1 = AlienResolvedVisualStyle(
            textColor = RgbaColor.BLACK,
            textTransform = "uppercase",
            textDecoration = CssTextDecoration.UNDERLINE,
            textShadow = CssShadow.px(1f, 1f, 2f, color = RgbaColor(0, 0, 0, 180)),
            textAlign = "center",
            textOverflow = "ellipsis",
            lineClamp = 1
        )
        AlienBootstrapPainter.paintText(ctx, "Very long label that should ellipsize cleanly", Rect(4, 4, 40, 20), textStyle1)

        val textStyle2 = AlienResolvedVisualStyle(
            textColor = RgbaColor.BLACK,
            textTransform = "capitalize",
            textDecoration = CssTextDecoration.LINE_THROUGH,
            textShadowCss = "1px 1px 2px #000000",
            wordBreak = CssWordBreak.BREAK_ALL,
            whiteSpace = "pre-wrap",
            textAlign = "right",
            lineClamp = 2,
            textOverflow = "ellipsis"
        )
        AlienBootstrapPainter.paintText(ctx, "hello world\nsuperlongunbreakableword here", Rect(4, 24, 60, 50), textStyle2, verticalCenter = false)

        // 7. cutTransparentHole clears pixels to RGBA transparent and honors borderRadiusPx
        AlienBootstrapPainter.cutTransparentHole(ctx, Rect(0, 0, 10, 10))
        expect(buf.getPixel(5, 5).a).toBe(0)
        ctx.setFillColor(RgbaColor.BLUE)
        ctx.fillRect(20f, 20f, 20f, 20f)
        AlienBootstrapPainter.cutTransparentHole(ctx, Rect(20, 20, 20, 20), borderRadiusPx = 6f)
        expect(buf.getPixel(30, 30).a).toBe(0)
        expect(buf.getPixel(20, 20).a).toBe(255)
        AlienBootstrapPainter.clearBackgroundImageCache()
    }

    it("AlienGridLayoutSolver resolves percentage, min-content, max-content, fit-content, and minmax tracks") {
        val grid = AlienWidgetNode(tagName = "div").apply {
            computedStyle = com.nexustools.genericui.style.css.ComputedStyle(
                display = com.nexustools.genericui.enums.css.CssDisplay.GRID,
                width = CssLength.px(300),
                height = CssLength.px(120),
                gridTemplateColumns = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.percent(25)),
                        CssGridTrackSize.MinMax(CssLength.px(40), CssLength.fr(1)),
                        CssGridTrackSize.FitContent(CssLength.px(90))
                    )
                ),
                gridTemplateRows = CssGridTrackList(
                    tracks = listOf(
                        CssGridTrackSize.Fixed(CssLength.MIN_CONTENT),
                        CssGridTrackSize.Fixed(CssLength.MAX_CONTENT)
                    )
                )
            )
        }
        val c1 = AlienWidgetNode(tagName = "div").apply { preferredSize = com.nexustools.genericui.geometry.Size(50, 30) }
        val c2 = AlienWidgetNode(tagName = "div").apply { preferredSize = com.nexustools.genericui.geometry.Size(60, 40) }
        val c3 = AlienWidgetNode(tagName = "div").apply { preferredSize = com.nexustools.genericui.geometry.Size(70, 25) }
        grid.addChild(c1)
        grid.addChild(c2)
        grid.addChild(c3)

        AlienLayoutEngine.layoutTree(grid, 300f, 120f)
        expect(c1.bounds.width).toBe(75) // 25% of 300
        expect(c3.bounds.width <= 90).toBe(true)
        expect(c2.bounds.width > 40).toBe(true)
    }
}

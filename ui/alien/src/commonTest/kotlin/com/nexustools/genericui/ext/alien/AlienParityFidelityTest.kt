package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.alien.impl.TextAlienImpl
import com.nexustools.genericui.ext.imageprocessing.context2d.PlatformFontEngine
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.NotificationManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

private class ParityTestFactory : NativeFactory {
    override val backendTarget = BackendTarget.Windows
    override val backendName = "test-alien-parity"
    private val d = AlienFactory(this)
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMenuBar() = d.createMenuBar()
    override fun createMenu() = d.createMenu()
    override fun createMenuItem(checkable: Boolean, radio: Boolean) = d.createMenuItem(checkable, radio)
    override fun createContextMenu() = d.createContextMenu()
    override fun createDockWorkspace() = d.createDockWorkspace()
    override fun createDockArea() = d.createDockArea()
    override fun createDockGroup() = d.createDockGroup()
    override fun createDockPanel() = d.createDockPanel()
    override fun createDockWindow() = d.createDockWindow()
    override fun createToolPalette() = d.createToolPalette()
    override fun createBookContainer() = d.createBookContainer()
    override fun createContainer(classPrefix: String) = d.createContainer(classPrefix)
    override fun createContainer(classPrefix: String, tagName: String) = d.createContainer(classPrefix, tagName)
    override fun createStyledContainer(classPrefix: String, tagName: String) = d.createStyledContainer(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String) = d.createStyledComponent(classPrefix, tagName)
    override fun createScrollView() = d.createScrollView()
    override fun createDivider() = d.createDivider()
    override fun createText(tagName: String, classPrefix: String) = d.createText(tagName, classPrefix)
    override fun createMarkdownView() = d.createMarkdownView()
    override fun createImage() = d.createImage()
    override fun createTable() = d.createTable()
    override fun createButton(classPrefix: String) = d.createButton(classPrefix)
    override fun createStyledButton(classPrefix: String) = d.createStyledButton(classPrefix)
    override fun createDropdown() = d.createDropdown()
    override fun createTextInput(multiline: Boolean) = d.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) = d.createStyledTextInput(multiline, classPrefix)
    override fun createSelect() = d.createSelect()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) = d.createCheckbox(switchStyle, radioStyle)
    override fun createRangeSlider() = d.createRangeSlider()
    override fun createTab(closable: Boolean) = d.createTab(closable)
    override fun createTabContainer() = d.createTabContainer()
    override fun createNavbar() = d.createNavbar()
    override fun createBottomNavigationBar() = d.createBottomNavigationBar()
    override fun createProgressBar() = d.createProgressBar()
    override fun createSpinner() = d.createSpinner()
    override fun createPopover() = d.createPopover()
    override fun createDialogWindow() = d.createDialogWindow()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException()
    override fun createLazyList() = d.createLazyList()
    override fun createLazyGrid() = d.createLazyGrid()
    override fun createTreeView() = d.createTreeView()
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException()
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException()
    override fun createNotificationManager(): NotificationManagerNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

@JestSuite
val alienParityFidelitySuite: JestSuiteNode = jestSuite("AlienParityFidelityTest") {

    beforeEach {
        AlienExtension.useSystemCanvasRenderer()
        GenericUI.initialize(ParityTestFactory())
    }

    afterEach {
        AlienExtension.useSystemCanvasRenderer()
    }

    it("measures text with real font metrics rather than fixed character estimate") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(400)
            style.height = CssLength.px(200)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val wideText = Text("WWWWWWWW").apply {
            style.fontSize = CssLength.px(18)
        }
        val narrowText = Text("iiiiiiii").apply {
            style.fontSize = CssLength.px(18)
        }
        alienRoot.addChild(wideText)
        alienRoot.addChild(narrowText)
        session.forceFullRepaint(0f)

        val wideW = (wideText.nativeImpl as TextAlienImpl).node.measuredSize.width
        val narrowW = (narrowText.nativeImpl as TextAlienImpl).node.measuredSize.width
        expect(wideW > narrowW + 20).toBe(true)

        val directFm = PlatformFontEngine.fontMetrics("sans-serif", 18f)
        expect(directFm.lineHeight >= directFm.ascent + directFm.descent).toBe(true)
    }

    it("IFC aligns inline items on shared baseline and wraps overflowing runs") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(240)
            style.height = CssLength.px(200)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val row = Container().apply {
            style.width = CssLength.px(200)
            style.padding = CssEdgeLengths.ZERO
        }
        val smallInline = Container().apply {
            style.width = CssLength.px(40)
            style.height = CssLength.px(16)
            applyComputedStyle(ComputedStyle(display = CssDisplay.INLINE_BLOCK, verticalAlign = CssVerticalAlign.BASELINE))
        }
        val tallInline = Container().apply {
            style.width = CssLength.px(40)
            style.height = CssLength.px(48)
            applyComputedStyle(ComputedStyle(display = CssDisplay.INLINE_BLOCK, verticalAlign = CssVerticalAlign.BASELINE))
        }
        val wrappedThird = Container().apply {
            style.width = CssLength.px(150)
            style.height = CssLength.px(20)
            applyComputedStyle(ComputedStyle(display = CssDisplay.INLINE_BLOCK))
        }
        row.addChild(smallInline)
        row.addChild(tallInline)
        row.addChild(wrappedThird)
        alienRoot.addChild(row)
        session.forceFullRepaint(0f)

        val sBounds = (smallInline.nativeImpl as ContainerAlienImpl).node.bounds
        val tBounds = (tallInline.nativeImpl as ContainerAlienImpl).node.bounds
        val wBounds = (wrappedThird.nativeImpl as ContainerAlienImpl).node.bounds

        // Baseline-aligned small inline box sits near bottom of tall inline box on the same line
        expect(sBounds.y > tBounds.y).toBe(true)
        expect(sBounds.x >= 0 && tBounds.x >= sBounds.right).toBe(true)
        // Third item exceeds 200px available width and wraps to the next line box
        expect(wBounds.y >= tBounds.bottom).toBe(true)
    }

    it("CSS2.1 vertical margins collapse in normal flow and stay isolated in flex containers") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(400)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val normalCol = Container().apply {
            style.width = CssLength.px(160)
        }
        val b1 = Container().apply {
            style.width = CssLength.px(100)
            style.height = CssLength.px(30)
            style.marginBottom = CssLength.px(20)
        }
        val b2 = Container().apply {
            style.width = CssLength.px(100)
            style.height = CssLength.px(30)
            style.marginTop = CssLength.px(12)
        }
        normalCol.addChild(b1)
        normalCol.addChild(b2)

        val flexCol = Container().apply {
            style.width = CssLength.px(160)
            style.display = CssDisplay.FLEX
            style.flexDirection = FlexDirection.COLUMN
        }
        val f1 = Container().apply {
            style.width = CssLength.px(100)
            style.height = CssLength.px(30)
            style.marginBottom = CssLength.px(20)
        }
        val f2 = Container().apply {
            style.width = CssLength.px(100)
            style.height = CssLength.px(30)
            style.marginTop = CssLength.px(12)
        }
        flexCol.addChild(f1)
        flexCol.addChild(f2)

        alienRoot.addChild(normalCol)
        alienRoot.addChild(flexCol)
        session.forceFullRepaint(0f)

        val b1Bounds = (b1.nativeImpl as ContainerAlienImpl).node.bounds
        val b2Bounds = (b2.nativeImpl as ContainerAlienImpl).node.bounds
        // Normal flow collapses max(20, 12) = 20px
        expect(b2Bounds.y - b1Bounds.bottom).toEqual(20)

        val f1Bounds = (f1.nativeImpl as ContainerAlienImpl).node.bounds
        val f2Bounds = (f2.nativeImpl as ContainerAlienImpl).node.bounds
        // Flex container never collapses margins: 20 + 12 = 32px
        expect(f2Bounds.y - f1Bounds.bottom).toEqual(32)
    }

    it("Flexbox W3C 9.7 iterative freeze redistributes clamped space and supports vertical auto margins") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(300)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val row = Container().apply {
            style.width = CssLength.px(300)
            style.height = CssLength.px(60)
            style.display = CssDisplay.FLEX
            style.flexDirection = FlexDirection.ROW
        }
        val item1 = Container().apply {
            style.flexGrow = 1f
            style.maxWidth = CssLength.px(40)
            style.height = CssLength.px(40)
        }
        val item2 = Container().apply {
            style.flexGrow = 1f
            style.height = CssLength.px(40)
        }
        val item3 = Container().apply {
            style.flexGrow = 1f
            style.height = CssLength.px(40)
        }
        row.addChild(item1)
        row.addChild(item2)
        row.addChild(item3)

        val colCenter = Container().apply {
            style.width = CssLength.px(100)
            style.height = CssLength.px(100)
            style.display = CssDisplay.FLEX
            style.flexDirection = FlexDirection.COLUMN
            style.alignItems = AlignItems.START
        }
        val autoCentered = Container().apply {
            style.width = CssLength.px(40)
            style.height = CssLength.px(20)
            applyComputedStyle(
                ComputedStyle(
                    marginTop = CssLength.AUTO,
                    marginBottom = CssLength.AUTO
                )
            )
        }
        colCenter.addChild(autoCentered)

        alienRoot.addChild(row)
        alienRoot.addChild(colCenter)
        session.forceFullRepaint(0f)

        val w1 = (item1.nativeImpl as ContainerAlienImpl).node.bounds.width
        val w2 = (item2.nativeImpl as ContainerAlienImpl).node.bounds.width
        val w3 = (item3.nativeImpl as ContainerAlienImpl).node.bounds.width
        expect(w1).toEqual(40)
        // Leftover 260px split equally (130px each) among unfrozen items 2 & 3
        expect(abs(w2 - 130) <= 1).toBe(true)
        expect(abs(w3 - 130) <= 1).toBe(true)

        val colBounds = (colCenter.nativeImpl as ContainerAlienImpl).node.bounds
        val autoBounds = (autoCentered.nativeImpl as ContainerAlienImpl).node.bounds
        expect(abs((autoBounds.y - colBounds.y) - 40) <= 1).toBe(true)
    }

    it("Grid auto-fit collapses empty tracks and expands occupied tracks") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(200)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val grid = Container().apply {
            style.width = CssLength.px(320)
            style.height = CssLength.px(100)
            applyComputedStyle(
                ComputedStyle(
                    display = CssDisplay.GRID,
                    gridTemplateColumns = CssGridTrackList.parse("repeat(auto-fit, minmax(80px, 1fr))")
                )
            )
        }
        val g1 = Container().apply { style.height = CssLength.px(50) }
        val g2 = Container().apply { style.height = CssLength.px(50) }
        grid.addChild(g1)
        grid.addChild(g2)
        alienRoot.addChild(grid)
        session.forceFullRepaint(0f)

        val b1 = (g1.nativeImpl as ContainerAlienImpl).node.bounds
        val b2 = (g2.nativeImpl as ContainerAlienImpl).node.bounds
        // 2 empty 80px tracks collapse -> 2 occupied tracks expand to ~160px each
        expect(b1.width >= 155).toBe(true)
        expect(b2.width >= 155).toBe(true)
    }

    it("clips overflow hidden rounded-rect children, blurs box-shadows with Gaussian SDF, and evaluates multi-stop gradients") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(240)
            style.height = CssLength.px(200)
            style.backgroundColor = RgbaColor(255, 255, 255, 255)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        // 1. Overflow hidden + borderRadius clips bright red child outside corner arc
        val clippedParent = Container().apply {
            style.width = CssLength.px(60)
            style.height = CssLength.px(60)
            style.overflow = OverflowBehavior.HIDDEN
            style.backgroundColor = RgbaColor(255, 255, 255, 255)
            applyComputedStyle(
                ComputedStyle(
                    borderRadius = CssCornerRadii.all(CssLength.px(24))
                )
            )
        }
        val redFillChild = Container().apply {
            style.width = CssLength.px(80)
            style.height = CssLength.px(80)
            style.backgroundColor = RgbaColor(255, 0, 0, 255)
        }
        clippedParent.addChild(redFillChild)

        // 2. Multi-stop 90deg linear-gradient (Red -> Green -> Blue)
        val gradientBox = Container().apply {
            style.width = CssLength.px(100)
            style.height = CssLength.px(40)
            style.backgroundImage = com.nexustools.genericui.style.css.CssBackgroundImage(
                gradient = LinearGradient(
                    angleDegrees = 90f,
                    stops = listOf(
                        GradientStop(RgbaColor(255, 0, 0, 255), 0.0f),
                        GradientStop(RgbaColor(0, 255, 0, 255), 0.5f),
                        GradientStop(RgbaColor(0, 0, 255, 255), 1.0f)
                    )
                )
            )
        }

        // 3. Analytical Gaussian box-shadow box
        val shadowBox = Container().apply {
            style.width = CssLength.px(40)
            style.height = CssLength.px(40)
            style.marginLeft = CssLength.px(30)
            style.marginTop = CssLength.px(20)
            style.backgroundColor = RgbaColor(255, 255, 255, 255)
            style.boxShadow = CssShadowList(listOf(CssShadow.px(0f, 0f, blurRadius = 16f, color = RgbaColor(0, 0, 0, 200))))
        }

        alienRoot.addChild(clippedParent)
        alienRoot.addChild(gradientBox)
        alienRoot.addChild(shadowBox)
        session.forceFullRepaint(0f)

        val buf = session.canvas2D.getContext().imageBuffer

        // Corner (2, 2) of 60x60 rounded box (r=24) must NOT be red; center (30, 30) IS red
        val cornerPx = buf.getPixel(2, 2)
        expect(cornerPx.r > 200 && cornerPx.g < 40).toBe(false)
        expect(buf.getPixel(30, 30)).toEqual(RgbaColor(255, 0, 0, 255))

        // Midpoint of 3-stop gradient (x=50, y=80) must be GREEN (not gray/purple!)
        val gBounds = (gradientBox.nativeImpl as ContainerAlienImpl).node.bounds
        val midPx = buf.getPixel(gBounds.x + gBounds.width / 2, gBounds.y + gBounds.height / 2)
        expect(midPx.g > 200 && midPx.r < 60 && midPx.b < 60).toBe(true)

        // Gaussian shadow falloff outside shadowBox left edge decays smoothly
        val sBounds = (shadowBox.nativeImpl as ContainerAlienImpl).node.bounds
        val nearLum = buf.getPixel(sBounds.x - 2, sBounds.y + 20).r
        val midLum = buf.getPixel(sBounds.x - 8, sBounds.y + 20).r
        val farLum = buf.getPixel(sBounds.x - 28, sBounds.y + 20).r
        expect(nearLum < midLum).toBe(true)
        expect(midLum < farLum).toBe(true)
        expect(farLum).toEqual(255)
    }

    it("composites group opacity via offscreen buffer without double-blending overlapping siblings") {
        val alienRoot = AlienContainer().apply {
            style.width = CssLength.px(120)
            style.height = CssLength.px(120)
            style.backgroundColor = RgbaColor(255, 255, 255, 255)
        }
        alienRoot.ensureNativeImpl()
        val session = alienRoot.renderSession!!

        val group = Container().apply {
            style.width = CssLength.px(80)
            style.height = CssLength.px(80)
            style.opacity = 0.5f
        }
        // Bottom child is red, top overlapping child is blue -> as a single opacity=0.5 group on white bg,
        // the overlap pixel is 50% blue + 50% white -> (128, 128, 255), NOT red bleeding through blue!
        val bottomChild = Container().apply {
            style.width = CssLength.px(60)
            style.height = CssLength.px(60)
            style.backgroundColor = RgbaColor(255, 0, 0, 255)
        }
        val topOverlapChild = Container().apply {
            style.width = CssLength.px(60)
            style.height = CssLength.px(60)
            applyComputedStyle(ComputedStyle(position = com.nexustools.genericui.enums.css.CssPosition.ABSOLUTE, top = CssLength.ZERO, left = CssLength.ZERO))
            style.backgroundColor = RgbaColor(0, 0, 255, 255)
        }
        group.addChild(bottomChild)
        group.addChild(topOverlapChild)
        alienRoot.addChild(group)
        session.forceFullRepaint(0f)

        val overlapPx = session.canvas2D.getContext().imageBuffer.getPixel(20, 20)
        // Red channel and green channel should be equal (~128 from white background), proving opaque blue occludes red inside the offscreen group!
        expect(abs(overlapPx.r - overlapPx.g) <= 4).toBe(true)
        expect(overlapPx.b >= 245).toBe(true)
    }
}

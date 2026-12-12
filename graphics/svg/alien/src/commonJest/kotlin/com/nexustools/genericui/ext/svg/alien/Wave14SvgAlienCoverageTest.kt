package com.nexustools.genericui.ext.svg.alien

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.ext.alien.AlienContainer
import com.nexustools.genericui.ext.alien.AlienExtension
import com.nexustools.genericui.ext.alien.AlienFactory
import com.nexustools.genericui.ext.alien.AlienRenderSession
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.svg.Svg
import com.nexustools.genericui.ext.svg.SvgForeignObject
import com.nexustools.genericui.ext.svg.SvgPaint
import com.nexustools.genericui.ext.svg.SvgRect
import com.nexustools.genericui.ext.svg.SvgViewBox
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageColorSpace
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.layout.ContainerNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.bootstrap.ComponentBootstrap
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class W14AlienHostNativeFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w14-mock-host"
    private val delegate = AlienFactory(this)

    inner class HostContainer(
        override val componentClassPrefix: String,
        tagName: String
    ) : ContainerNativeImpl<Any?> by ContainerAlienImpl(componentClassPrefix, tagName) {
        private val children = mutableListOf<NativeImpl<*>>()
        override val nativeWidget: Any = "w14-container"
        override fun addChildNative(childImpl: NativeImpl<*>, index: Int) {
            if (index < 0 || index >= children.size) children.add(childImpl) else children.add(index, childImpl)
        }
        override fun removeChildNative(childImpl: NativeImpl<*>) { children.remove(childImpl) }
        override fun clearChildrenNative() { children.clear() }
    }

    override fun createContainer(classPrefix: String): ContainerNativeImpl<*> = HostContainer(classPrefix, "div")
    override fun createContainer(classPrefix: String, tagName: String): ContainerNativeImpl<*> = HostContainer(classPrefix, tagName)
    override fun createStyledContainer(classPrefix: String, tagName: String) = delegate.createStyledContainer(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String) = delegate.createStyledComponent(classPrefix, tagName)
    override fun createButton(classPrefix: String) = delegate.createButton(classPrefix)
    override fun createStyledButton(classPrefix: String) = delegate.createStyledButton(classPrefix)
    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createMenuBar() = delegate.createMenuBar()
    override fun createMenu() = delegate.createMenu()
    override fun createMenuItem(checkable: Boolean, radio: Boolean) = delegate.createMenuItem(checkable, radio)
    override fun createContextMenu() = delegate.createContextMenu()
    override fun createDockWorkspace() = delegate.createDockWorkspace()
    override fun createDockArea() = delegate.createDockArea()
    override fun createDockGroup() = delegate.createDockGroup()
    override fun createDockPanel() = delegate.createDockPanel()
    override fun createDockWindow() = delegate.createDockWindow()
    override fun createToolPalette() = delegate.createToolPalette()
    override fun createBookContainer() = delegate.createBookContainer()
    override fun createScrollView() = delegate.createScrollView()
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) = delegate.createStyledTextInput(multiline, classPrefix)
    override fun createSelect() = delegate.createSelect()
    override fun createCheckbox(switchStyle: Boolean, radioStyle: Boolean) = delegate.createCheckbox(switchStyle, radioStyle)
    override fun createRangeSlider() = delegate.createRangeSlider()
    override fun createTab(closable: Boolean) = delegate.createTab(closable)
    override fun createTabContainer() = delegate.createTabContainer()
    override fun createNavbar() = delegate.createNavbar()
    override fun createBottomNavigationBar() = delegate.createBottomNavigationBar()
    override fun createProgressBar() = delegate.createProgressBar()
    override fun createSpinner() = delegate.createSpinner()
    override fun createPopover() = delegate.createPopover()
    override fun createDialogWindow() = delegate.createDialogWindow()
    override fun createFileBrowserDialog(): FileBrowserDialogNativeImpl = throw UnsupportedOperationException()
    override fun createStandardDialogs(): StandardDialogsNativeImpl = throw UnsupportedOperationException()
    override fun createLazyList() = delegate.createLazyList()
    override fun createLazyGrid() = delegate.createLazyGrid()
    override fun createTreeView() = delegate.createTreeView()
    override fun createPermissionManager(): PermissionManagerNativeImpl = throw UnsupportedOperationException()
    override fun createSystemTray(): SystemTrayNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}

@JestSuite
val wave14SvgAlienCoverageSuite: JestSuiteNode = jestSuite("Wave14SvgAlienCoverageTest") {

    it("covers SvgAlienExtension non-Svg miss & double unregister, plus SvgAlienImpl sizing, CSS lengths, foreignObject, callbacks, hover, and dispose", timeoutMs = 15_000L) {
        AlienExtension.useSystemCanvasRenderer()
        val hostFactory = W14AlienHostNativeFactory()
        GenericUI.initialize(hostFactory, "Wave14SvgAlienTest")
        SvgAlienExtension.register()
        try {
            val session = AlienRenderSession(hostFactory = hostFactory, initialWidth = 300, initialHeight = 200)

            // Non-Svg component returns null from SvgAlienExtension provider
            val plainContainer = Container()
            expect(session.alienFactory.createExtensionNativeImpl(plainContainer)).toBeNull()

            // Standalone SvgAlienImpl with session = null and svgHeight-only + viewBox
            val heightRatioSvg = Svg(viewBox = SvgViewBox(0f, 0f, 100f, 50f), svgHeight = 40f).apply {
                addChild(SvgRect(0f, 0f, 40f, 40f).apply { fill = SvgPaint.SolidColor(RgbaColor.RED) })
                addChild(SvgForeignObject(0f, 0f, 20f, 20f, "<b>hi</b>"))
            }
            val standaloneImpl = SvgAlienImpl(heightRatioSvg)
            expect(standaloneImpl.svgComponent).toBe(heightRatioSvg)

            // foreignObjectRenderer setter (new + idempotent) and renderNow()
            val foRenderer: (SvgForeignObject, Int, Int) -> ImageBuffer? = { _, w, h ->
                ImageBuffer(w.coerceAtLeast(1), h.coerceAtLeast(1), PixelFormat.RGBA_8888, ImageColorSpace.SRGB, ByteArray(w.coerceAtLeast(1) * h.coerceAtLeast(1) * 4))
            }
            standaloneImpl.foreignObjectRenderer = foRenderer
            standaloneImpl.foreignObjectRenderer = foRenderer
            val firstBuf = standaloneImpl.renderNow()
            expect(firstBuf).toBeNotNull()
            expect(standaloneImpl.renderedWidthPx).toEqual(80)
            expect(standaloneImpl.renderedHeightPx).toEqual(40)

            // Component callbacks (click before any pointer move/down hits !hasLastPointer branch, plus pointerMove/Down/Up/Enter/Leave)
            var clickCount = 0
            var downCount = 0
            var moveCount = 0
            var upCount = 0
            var enterCount = 0
            var leaveCount = 0
            standaloneImpl.setOnClick { clickCount++ }
            standaloneImpl.setOnPointerDown { downCount++ }
            standaloneImpl.setOnPointerMove { moveCount++ }
            standaloneImpl.setOnPointerUp { upCount++ }
            standaloneImpl.setOnPointerEnter { enterCount++ }
            standaloneImpl.setOnPointerLeave { leaveCount++ }

            standaloneImpl.node.onClick?.invoke()
            expect(clickCount).toEqual(1)

            standaloneImpl.setHoveredState(true)
            standaloneImpl.setHoveredState(false)
            expect(enterCount).toEqual(1)
            expect(leaveCount).toEqual(1)

            standaloneImpl.node.onPointerMove?.invoke(PointerEvent(x = 10f, y = 10f))
            standaloneImpl.node.onPointerDown?.invoke(PointerEvent(x = 10f, y = 10f))
            standaloneImpl.node.onPointerUp?.invoke(PointerEvent(x = 10f, y = 10f))
            expect(moveCount).toEqual(1)
            expect(downCount).toEqual(1)
            expect(upCount).toEqual(1)

            // applyComponentBootstrap with null and non-null display
            standaloneImpl.applyComponentBootstrap(ComponentBootstrap().apply { display = null })
            expect(standaloneImpl.node.styleSnapshot.display).toEqual(DisplayMode.INLINE_BLOCK)
            standaloneImpl.applyComponentBootstrap(ComponentBootstrap().apply { display = DisplayMode.BLOCK })
            expect(standaloneImpl.node.styleSnapshot.display).toEqual(DisplayMode.BLOCK)

            // applyComponentStyle with CSS height-only, maxWidth/maxHeight, rem/em/%/0px/auto
            standaloneImpl.applyComponentStyle(
                ComponentStyle().apply {
                    width = CssLength.px(60)
                    height = CssLength.px(30)
                    maxWidth = CssLength.rem(4f)
                    maxHeight = CssLength.em(2f)
                }
            )
            standaloneImpl.applyComponentStyle(ComponentStyle().apply { width = CssLength.percent(50f) })
            standaloneImpl.applyComponentStyle(ComponentStyle().apply { height = CssLength.px(45) })
            standaloneImpl.applyComponentStyle(ComponentStyle().apply { width = CssLength.AUTO; height = CssLength.px(0) })

            // syncSvgScene with a different Svg instance
            val replacementSvg = Svg(svgWidth = 50f, svgHeight = 50f)
            standaloneImpl.syncSvgScene(replacementSvg)
            expect(standaloneImpl.renderedWidthPx).toEqual(50)

            // Mounted inside AlienContainer with 0x0 or CSS sizing and padding
            val root = AlienContainer().apply {
                style.width = CssLength.px(250)
                style.height = CssLength.px(200)
            }
            root.ensureNativeImpl()
            val mountedSvg = Svg(viewBox = SvgViewBox(0f, 0f, 100f, 50f)).apply {
                style.height = CssLength.px(40)
            }
            root.addChild(mountedSvg)
            val mountedImpl = mountedSvg.nativeImpl as SvgAlienImpl
            root.renderSession!!.forceFullRepaint(0f)
            expect(mountedImpl.renderedWidthPx).toEqual(80)
            expect(mountedImpl.renderedHeightPx).toEqual(40)

            // Dispose guards on syncSvgScene, invalidateSvgScene, renderNow, applyComponentStyle
            standaloneImpl.dispose()
            standaloneImpl.syncSvgScene(replacementSvg)
            standaloneImpl.invalidateSvgScene()
            standaloneImpl.applyComponentStyle(ComponentStyle().apply { width = CssLength.px(120) })
            expect(standaloneImpl.renderNow()).toBe(standaloneImpl.renderedBuffer)
        } finally {
            SvgAlienExtension.unregister()
            SvgAlienExtension.unregister() // idempotent second unregister (!registered branch)
            expect(SvgAlienExtension.isRegistered).toBe(false)
            AlienExtension.useSystemCanvasRenderer()
        }
    }
}

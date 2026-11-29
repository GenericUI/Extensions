package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.alien.impl.AlienImpl
import com.nexustools.genericui.ext.alien.impl.ContainerAlienImpl
import com.nexustools.genericui.ext.imageprocessing.context2d.DefaultCpuImageBuffer
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.NotificationManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.css.PrecompiledStyleSheet
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class W3cTestHostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "w3c-test-alien-host"

    private val delegate = AlienFactory(this)

    override fun createApplication(): ApplicationNativeImpl<*> = throw UnsupportedOperationException()
    override fun createWindow(): WindowNativeImpl<*> = throw UnsupportedOperationException()
    override fun createContainer(classPrefix: String) = delegate.createContainer(classPrefix)
    override fun createContainer(classPrefix: String, tagName: String) = delegate.createContainer(classPrefix, tagName)
    override fun createStyledContainer(classPrefix: String, tagName: String) = delegate.createStyledContainer(classPrefix, tagName)
    override fun createStyledComponent(classPrefix: String, tagName: String) = delegate.createStyledComponent(classPrefix, tagName)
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
    override fun createButton(classPrefix: String) = delegate.createButton(classPrefix)
    override fun createStyledButton(classPrefix: String) = delegate.createStyledButton(classPrefix)
    override fun createDropdown() = delegate.createDropdown()
    override fun createTextInput(multiline: Boolean) = delegate.createTextInput(multiline)
    override fun createStyledTextInput(multiline: Boolean, classPrefix: String) =
        delegate.createStyledTextInput(multiline, classPrefix)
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
    override fun createNotificationManager(): NotificationManagerNativeImpl = throw UnsupportedOperationException()
    override fun createNetworkMonitor(): NetworkMonitorNativeImpl = throw UnsupportedOperationException()
}
private class DummyExtWidget(classPrefix: String = "dummy-ext") :
    AbstractComponent(componentClassPrefix = classPrefix, htmlTag = "div") {
    override fun createNativeImpl(factory: NativeFactory): NativeImpl<*> =
        factory.createExtensionNativeImpl(this) ?: DummyHostExtImpl()
}
private class DummyExtAlienImpl(
    session: AlienRenderSession?
) : AlienImpl(componentClassPrefix = "dummy-ext", tagName = "div", session = session)
private class DummyHostExtImpl : NativeImpl<Any?> {
    override val nativeWidget: Any? = Any()
    override val componentClassPrefix: String = "dummy-host-ext"
    override fun setClass(className: String) {}
    override fun getClass(): String = ""
    override fun getClasses(): Set<String> = emptySet()
    override fun addClass(className: String) {}
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = false
    override fun setVisible(visible: Boolean) {}
    override fun isVisible(): Boolean = true
    override fun setEnabled(enabled: Boolean) {}
    override fun isEnabled(): Boolean = true
    override fun setTooltipText(tooltip: String?) {}
    override fun getTooltipText(): String? = null
    override fun getBounds(): Rect = Rect(0, 0, 0, 0)
    override fun applyComputedStyle(style: ComputedStyle) {}
    override fun setOnClick(listener: (() -> Unit)?) {}
    override fun setOnDoubleClick(listener: (() -> Unit)?) {}
    override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
    override fun dispose() {}
}
private fun precompiledSheet(name: String, css: String): PrecompiledStyleSheet {
    val parsed = CssStyleSheet.parse(css)
    return object : PrecompiledStyleSheet {
        override val name: String = name
        override val styleSheet: CssStyleSheet = parsed
        override val rawCss: String = css
        override val keyframes: Map<String, Map<String, Map<String, String>>>
            get() = parsed.keyframes
    }
}
private fun node(
    session: AlienRenderSession,
    tagName: String = "div",
    id: String? = null,
    vararg classes: String
): AlienWidgetNode {
    val w = AlienWidgetNode(componentClassPrefix = "", tagName = tagName, session = session)
    if (!id.isNullOrEmpty()) w.attributes["id"] = id
    if (classes.isNotEmpty()) {
        w.styleSnapshot = w.styleSnapshot.copy(customClasses = LinkedHashSet(classes.toList()))
    }
    return w
}

@JestSuite
val alienW3cComplianceAndExtensionContractSuite: JestSuiteNode = jestSuite("AlienW3cComplianceAndExtensionContractTest") {
    lateinit var hostFactory: W3cTestHostFactory

    fun newPureCssSession(
        css: String,
        width: Int = 600,
        height: Int = 400
    ): AlienRenderSession {
        val session = AlienRenderSession(hostFactory, width, height, offscreenOnly = true)
        session.styleSheets.clear()
        session.styleSheets.add(precompiledSheet("PureW3cSheet", css))
        return session
    }

    beforeEach {

        AlienExtension.useSystemCanvasRenderer()
        AlienExtension.clearAlienExtensionImplsForTests()
        hostFactory = W3cTestHostFactory()
        GenericUI.initialize(hostFactory, "W3cAlienComplianceTest")

    }

    afterEach {

        AlienExtension.clearAlienExtensionImplsForTests()

    }


    it("testExtensionImplProviderContractAndDirectContainerAttachment") {

        val session = AlienRenderSession(hostFactory, 320, 240, offscreenOnly = true)
        val alienFactory = AlienFactory(hostFactory, session)
        val parentImpl = ContainerAlienImpl(componentClassPrefix = "container", tagName = "div", session = session)
        session.rootNode.addChild(parentImpl.node)

        var seenFactory: NativeFactory? = null
        var seenSession: AlienRenderSession? = null
        var callCount = 0

        val provider = AlienExtensionImplProvider { component, activeSession, factory ->
            callCount++
            seenSession = activeSession
            seenFactory = factory
            if (component is DummyExtWidget && component.componentClassPrefix == "alien-supported") {
                DummyExtAlienImpl(activeSession)
            } else {
                null
            }
        }

        // Idempotent registration
        AlienExtension.registerAlienExtensionImpl(provider)
        AlienExtension.registerAlienExtensionImpl(provider)

        val selfRenderedChild = DummyExtWidget("alien-supported")
        val rawSelfRenderedImpl = alienFactory.createExtensionNativeImpl(selfRenderedChild)
        expect(rawSelfRenderedImpl).toBeNotNull()
        expect(rawSelfRenderedImpl is DummyExtAlienImpl).toBe(true)
        val selfRenderedImpl = rawSelfRenderedImpl as DummyExtAlienImpl
        expect(callCount).toEqual(1)
        expect(seenSession === session).toBe(true)
        expect(seenFactory === hostFactory).toBe(true)

        // ContainerAlienImpl must attach AlienImpl extension children directly without an underlay slot
        parentImpl.addChildNative(selfRenderedImpl, -1)
        expect(session.underlaySlots.isEmpty()).toBe(true)
        expect(parentImpl.node.children.contains(selfRenderedImpl.node)).toBe(true)

        // Unmatched extension widget falls back to non-Alien impl -> underlay slot created cleanly
        val underlayFallbackWidget = DummyExtWidget("needs-host-underlay")
        expect(alienFactory.createExtensionNativeImpl(underlayFallbackWidget)).toBeNull()
        val fallbackImpl = DummyHostExtImpl()
        parentImpl.addChildNative(fallbackImpl, -1)
        expect(session.underlaySlots.size).toEqual(1)

        parentImpl.removeChildNative(selfRenderedImpl)
        expect(parentImpl.node.children.contains(selfRenderedImpl.node)).toBe(false)

        AlienExtension.unregisterAlienExtensionImpl(provider)
        expect(alienFactory.createExtensionNativeImpl(selfRenderedChild)).toBeNull()

    }


    it("testOffscreenRenderSessionAndDirtyTileExtraction") {

        val session = newPureCssSession(
            """
            #stage { width: 128px; height: 96px; background-color: #102030; }
            #box { width: 40px; height: 30px; background-color: #ff0000; }
            #box.green { background-color: #00ff00; }
            """.trimIndent(),
            width = 128,
            height = 96
        )

        expect(session.offscreenOnly).toBe(true)
        expect(session.canvas2D.nativeImpl).toBeNull()
        expect(session.offscreenBuffer.width).toEqual(128)
        expect(session.offscreenBuffer.height).toEqual(96)

        val stage = node(session, "div", "stage")
        val box = node(session, "div", "box")
        stage.addChild(box)
        session.rootNode.addChild(stage)

        // First frame captures full viewport tiles
        val initialTiles = session.consumeDirtyTiles(tileSize = 64)
        expect(initialTiles.size).toEqual(4)
        val topLeftTile = initialTiles.first { it.x == 0 && it.y == 0 }
        expect(topLeftTile.width).toEqual(64)
        expect(topLeftTile.height).toEqual(64)
        // Pixel (10, 10) inside #box should be solid red
        val p10 = (10 * topLeftTile.width + 10) * 4
        expect(topLeftTile.rgbaBytes[p10].toInt() and 0xFF).toEqual(255)
        expect(topLeftTile.rgbaBytes[p10 + 1].toInt() and 0xFF).toEqual(0)

        // Clean frame must emit zero dirty tiles
        val cleanTiles = session.consumeDirtyTiles(tileSize = 64)
        expect(cleanTiles.isEmpty()).toBe(true)

        // Mutating box inside top-left tile repaints only tile(s) intersecting box
        box.styleSnapshot = box.styleSnapshot.copy(customClasses = linkedSetOf("green"))
        box.invalidateBounds()
        val mutatedTiles = session.consumeDirtyTiles(tileSize = 64)
        expect(mutatedTiles.size).toEqual(1)
        expect(mutatedTiles[0].x).toEqual(0)
        expect(mutatedTiles[0].y).toEqual(0)
        expect(mutatedTiles[0].rgbaBytes[p10].toInt() and 0xFF).toEqual(0)
        expect(mutatedTiles[0].rgbaBytes[p10 + 1].toInt() and 0xFF).toEqual(255)

        // Resizing viewport resizes offscreenBuffer and triggers full tile sync
        session.resizeViewport(160, 110)
        expect(session.offscreenBuffer.width).toEqual(160)
        expect(session.offscreenBuffer.height).toEqual(110)
        val resizedTiles = session.consumeDirtyTiles(tileSize = 64)
        expect(resizedTiles.size).toEqual(6)

    }


    it("testFlexboxRowReverseOrderGrowShrinkAndWrapAlignContent") {

        val session = newPureCssSession(
            """
            #flex-row {
                display: flex;
                flex-direction: row-reverse;
                justify-content: flex-start;
                align-items: stretch;
                width: 300px;
                height: 60px;
            }
            #a { order: 2; flex-basis: 40px; flex-grow: 1; }
            #b { order: 1; flex-basis: 80px; flex-grow: 2; }
            #flex-wrap {
                display: flex;
                flex-wrap: wrap;
                align-content: space-between;
                column-gap: 10px;
                row-gap: 20px;
                width: 110px;
                height: 100px;
            }
            .cell { width: 50px; height: 25px; }
            """.trimIndent(),
            width = 500,
            height = 300
        )

        val row = node(session, "div", "flex-row")
        val a = node(session, "div", "a")
        val b = node(session, "div", "b")
        row.addChild(a)
        row.addChild(b)

        val wrap = node(session, "div", "flex-wrap")
        val c1 = node(session, "div", "c1", "cell")
        val c2 = node(session, "div", "c2", "cell")
        val c3 = node(session, "div", "c3", "cell")
        wrap.addChild(c1)
        wrap.addChild(c2)
        wrap.addChild(c3)

        session.rootNode.addChild(row)
        session.rootNode.addChild(wrap)

        session.layoutEngine.performLayout(session.rootNode, 500, 300)

        // Order sorts #b (order 1) before #a (order 2), then row-reverse places #b on the right!
        // Free space = 300 - (40 + 80) = 180; a gets +60 => 100, b gets +120 => 200
        expect(b.bounds.width).toEqual(200)
        expect(a.bounds.width).toEqual(100)
        expect(b.bounds.x).toEqual(100)
        expect(a.bounds.x).toEqual(0)
        expect(a.bounds.height).toEqual(60)
        expect(b.bounds.height).toEqual(60)

        // Wrapped container: 50 + 10 + 50 = 110 fits row 1; c3 wraps to row 2 at bottom due to align-content: space-between
        expect(c1.bounds.y).toEqual(wrap.bounds.y)
        expect(c2.bounds.x).toEqual(c1.bounds.x + 60)
        expect(c3.bounds.x).toEqual(wrap.bounds.x)
        expect(c3.bounds.y).toEqual(wrap.bounds.y + 75)

    }


    it("testCssGridFrTracksTemplateAreasAndAutoFillSpan") {

        val session = newPureCssSession(
            """
            #grid-main {
                display: grid;
                width: 320px;
                height: 200px;
                grid-template-columns: 100px 1fr 2fr;
                grid-template-rows: 40px 60px;
                column-gap: 10px;
                row-gap: 10px;
            }
            #g-span { grid-column: 1 / span 2; grid-row: 1; }
            #g-third { grid-column: 3; grid-row: 1 / span 2; }
            #grid-areas {
                display: grid;
                width: 200px;
                height: 100px;
                grid-template-columns: 60px 140px;
                grid-template-rows: 30px 70px;
                grid-template-areas: "hdr hdr" "nav main";
            }
            #hdr { grid-area: hdr; }
            #nav { grid-area: nav; }
            #main { grid-area: main; }
            #grid-autofill {
                display: grid;
                width: 200px;
                grid-template-columns: repeat(auto-fill, minmax(90px, 1fr));
                grid-auto-rows: 25px;
            }
            """.trimIndent(),
            width = 500,
            height = 500
        )

        val gridMain = node(session, "div", "grid-main")
        val gSpan = node(session, "div", "g-span")
        val gThird = node(session, "div", "g-third")
        val gCell = node(session, "div", "g-cell")
        gridMain.addChild(gSpan)
        gridMain.addChild(gThird)
        gridMain.addChild(gCell)

        val gridAreas = node(session, "div", "grid-areas")
        val hdr = node(session, "div", "hdr")
        val nav = node(session, "div", "nav")
        val main = node(session, "div", "main")
        gridAreas.addChild(hdr)
        gridAreas.addChild(nav)
        gridAreas.addChild(main)

        val gridAuto = node(session, "div", "grid-autofill")
        val af1 = node(session, "div")
        val af2 = node(session, "div")
        val af3 = node(session, "div")
        gridAuto.addChild(af1)
        gridAuto.addChild(af2)
        gridAuto.addChild(af3)

        session.rootNode.addChild(gridMain)
        session.rootNode.addChild(gridAreas)
        session.rootNode.addChild(gridAuto)

        session.layoutEngine.performLayout(session.rootNode, 500, 500)

        // Tracks: 100px + 10 gap + 67px (1fr of 200) + 10 gap + 133px (2fr of 200) = 320
        expect(gSpan.bounds.x).toEqual(0)
        expect(gSpan.bounds.width in 176..178).toBe(true)
        expect(gSpan.bounds.height).toEqual(40)
        expect(gThird.bounds.height).toEqual(110)
        expect(gCell.bounds.x).toEqual(0)
        expect(gCell.bounds.y).toEqual(gridMain.bounds.y + 50)

        // Template areas
        expect(hdr.bounds.width).toEqual(200)
        expect(hdr.bounds.height).toEqual(30)
        expect(nav.bounds.width).toEqual(60)
        expect(nav.bounds.y).toEqual(gridAreas.bounds.y + 30)
        expect(main.bounds.x).toEqual(gridAreas.bounds.x + 60)
        expect(main.bounds.width).toEqual(140)

        // Auto-fill 200px / 90px => 2 columns of 100px each; 3rd child wraps to row 2
        expect(af1.bounds.width).toEqual(100)
        expect(af2.bounds.x).toEqual(gridAuto.bounds.x + 100)
        expect(af3.bounds.y).toEqual(gridAuto.bounds.y + 25)

    }


    it("testHtmlTableLayoutColspanRowspanAndBoxSizingContentBoxVsBorderBox") {

        val session = newPureCssSession(
            """
            #tbl { display: table; width: 300px; border-collapse: collapse; }
            #cbox { width: 100px; height: 50px; padding: 10px; border: 5px solid #000000; }
            #bbox { box-sizing: border-box; width: 100px; height: 50px; padding: 10px; border: 5px solid #000000; }
            """.trimIndent(),
            width = 500,
            height = 400
        )

        val tbl = node(session, "table", "tbl")
        val thead = node(session, "thead")
        val trHead = node(session, "tr")
        val thSpan = node(session, "th").apply { attributes["colspan"] = "2"; preferredSize = Size(160, 24) }
        val th3 = node(session, "th").apply { preferredSize = Size(80, 24) }
        trHead.addChild(thSpan)
        trHead.addChild(th3)
        thead.addChild(trHead)

        val tbody = node(session, "tbody")
        val tr1 = node(session, "tr")
        val tdRowSpan = node(session, "td").apply { attributes["rowspan"] = "2"; preferredSize = Size(60, 20) }
        val td1b = node(session, "td").apply { preferredSize = Size(80, 30) }
        val td1c = node(session, "td").apply { preferredSize = Size(80, 30) }
        tr1.addChild(tdRowSpan)
        tr1.addChild(td1b)
        tr1.addChild(td1c)

        val tr2 = node(session, "tr")
        val td2b = node(session, "td").apply { preferredSize = Size(80, 25) }
        val td2c = node(session, "td").apply { preferredSize = Size(80, 25) }
        tr2.addChild(td2b)
        tr2.addChild(td2c)

        tbody.addChild(tr1)
        tbody.addChild(tr2)
        tbl.addChild(thead)
        tbl.addChild(tbody)

        val cbox = node(session, "div", "cbox")
        val bbox = node(session, "div", "bbox")

        session.rootNode.addChild(tbl)
        session.rootNode.addChild(cbox)
        session.rootNode.addChild(bbox)

        session.layoutEngine.performLayout(session.rootNode, 500, 400)

        expect(th3.bounds.x).toEqual(thSpan.bounds.right)
        expect(thSpan.bounds.width + th3.bounds.width).toEqual(300)
        expect(tbl.bounds.width - tdRowSpan.bounds.width).toEqual(td1b.bounds.width + td1c.bounds.width)
        expect(tdRowSpan.bounds.height).toEqual(55)
        expect(td2b.bounds.x).toEqual(td1b.bounds.x)

        expect(cbox.resolveVisualStyle().boxSizing).toEqual(CssBoxSizing.CONTENT_BOX)
        expect(cbox.bounds.width).toEqual(130)
        expect(cbox.bounds.height).toEqual(80)

        expect(bbox.resolveVisualStyle().boxSizing).toEqual(CssBoxSizing.BORDER_BOX)
        expect(bbox.bounds.width).toEqual(100)
        expect(bbox.bounds.height).toEqual(50)

    }


    it("testCustomVarsStickyPositionTransformHitTestAndWheelScroll") {

        val session = newPureCssSession(
            """
            #vars-parent {
                --gap-w: 40px;
                width: 200px;
                height: 200px;
            }
            #vars-child {
                width: calc(100% - var(--gap-w));
                height: clamp(20px, 50%, 70px);
                background-color: #112233;
            }
            #scroller {
                overflow-y: auto;
                width: 200px;
                height: 100px;
            }
            #sticky {
                position: sticky;
                top: 10px;
                width: 180px;
                height: 20px;
            }
            #spacer { width: 180px; height: 220px; }
            #clipper {
                overflow: hidden;
                width: 80px;
                height: 80px;
            }
            #overflowed-child {
                width: 140px;
                height: 40px;
            }
            #ghost-overlay {
                width: 80px;
                height: 40px;
                pointer-events: none;
            }
            #invisible-op {
                width: 50px;
                height: 50px;
                opacity: 0;
            }
            #hidden-vis {
                width: 50px;
                height: 50px;
                visibility: hidden;
            }
            """.trimIndent(),
            width = 500,
            height = 600
        )

        val varsParent = node(session, "div", "vars-parent")
        val varsChild = node(session, "div", "vars-child")
        varsParent.addChild(varsChild)

        val scroller = node(session, "div", "scroller")
        val sticky = node(session, "div", "sticky")
        val spacer = node(session, "div", "spacer")
        scroller.addChild(sticky)
        scroller.addChild(spacer)

        val clipper = node(session, "div", "clipper")
        val overflowedChild = node(session, "div", "overflowed-child")
        val ghostOverlay = node(session, "div", "ghost-overlay")
        clipper.addChild(overflowedChild)
        clipper.addChild(ghostOverlay)

        val opZero = node(session, "div", "invisible-op")
        val visHidden = node(session, "div", "hidden-vis")

        session.rootNode.addChild(varsParent)
        session.rootNode.addChild(scroller)
        session.rootNode.addChild(clipper)
        session.rootNode.addChild(opZero)
        session.rootNode.addChild(visHidden)

        session.layoutEngine.performLayout(session.rootNode, 500, 600)

        expect(varsChild.bounds.width).toEqual(160)
        expect(varsChild.bounds.height).toEqual(70)

        // Scroll down 60px via WheelEvent and relayout
        expect(scroller.resolveVisualStyle().overflowY).toEqual(OverflowBehavior.AUTO)
        val scrollerCenterX = scroller.bounds.x + 20f
        val scrollerCenterY = scroller.bounds.y + 20f
        expect(session.eventDispatcher.dispatchWheel(WheelEvent(x = scrollerCenterX, y = scrollerCenterY, deltaX = 0f, deltaY = 60f))).toBe(true)
        expect(scroller.scrollOffsetY).toEqual(60)
        session.layoutEngine.performLayout(session.rootNode, 500, 600)
        expect(sticky.bounds.y).toEqual(scroller.bounds.y + 10)

        // overflow: hidden must prevent hit-testing outside clipper bounds (x + 120 > clipper.right)
        expect(session.eventDispatcher.elementFromPoint(clipper.bounds.x + 120f, overflowedChild.bounds.y + 10f)).toBeNull()
        expect(session.eventDispatcher.elementFromPoint(clipper.bounds.x + 10f, overflowedChild.bounds.y + 10f) === overflowedChild).toBe(true)

        // opacity: 0 MUST still receive pointer hit tests per W3C spec; visibility: hidden MUST NOT
        expect(session.eventDispatcher.elementFromPoint(opZero.bounds.x + 10f, opZero.bounds.y + 10f) === opZero).toBe(true)
        val visHit = session.eventDispatcher.elementFromPoint(visHidden.bounds.x + 10f, visHidden.bounds.y + 10f)
        expect(visHit === visHidden).toBe(false)

        // Move pointer-events: none node right on top of overflowedChild and confirm passthrough
        ghostOverlay.bounds = Rect(overflowedChild.bounds.x, overflowedChild.bounds.y, 40, 40)
        expect(session.eventDispatcher.elementFromPoint(overflowedChild.bounds.x + 15f, overflowedChild.bounds.y + 15f) === overflowedChild).toBe(true)

    }


    it("testPseudoElementsKeyframesAndClippedCustomPaint") {

        val session = newPureCssSession(
            """
            @keyframes fadeShift {
                0% { opacity: 0; }
                100% { opacity: 1; }
            }
            #badge {
                width: 60px;
                height: 60px;
                border-radius: 20px;
                overflow: hidden;
                opacity: 0.5;
                animation-name: fadeShift;
                animation-duration: 100ms;
                animation-fill-mode: forwards;
            }
            #badge::before {
                content: "★";
                color: #ffff00;
            }
            """.trimIndent(),
            width = 100,
            height = 100
        )

        val srcImg = DefaultCpuImageBuffer(width = 40, height = 40)
        val bluePixels = ByteArray(40 * 40 * 4)
        for (i in 0 until 40 * 40) {
            val base = i * 4
            bluePixels[base] = 0
            bluePixels[base + 1] = 0
            bluePixels[base + 2] = 255.toByte()
            bluePixels[base + 3] = 255.toByte()
        }
        srcImg.writePixelsRgba(bluePixels, 40, 40, 0, 0)

        val badge = node(session, "div", "badge").apply {
            customPaint = { ctx, bounds, style ->
                AlienBootstrapPainter.paintImageBuffer(ctx, bounds, srcImg, ObjectFit.FILL, style)
            }
        }
        session.rootNode.addChild(badge)

        // Resolve and step keyframes across two frames
        session.renderFrameToBuffer(deltaMs = 0f)
        val badgeStyle = badge.resolveVisualStyle()
        expect(badgeStyle.beforeStyle).toBeNotNull()
        expect(badgeStyle.beforeStyle?.content).toEqual("★")

        val bufAfterHalf = session.renderFrameToBuffer(deltaMs = 100f)
        // Center pixel of badge at (30, 30) should carry blue channel from srcImg
        val rgba = bufAfterHalf.readPixelsRgba(0, 0, 100, 100)
        val centerIdx = (30 * 100 + 30) * 4
        expect((rgba[centerIdx + 2].toInt() and 0xFF) > 0).toBe(true)
        // Top-left extreme corner (0, 0) is outside 20px rounded corner clip -> must stay transparent
        expect(rgba[3].toInt() and 0xFF).toEqual(0)

    }
}

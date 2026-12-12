package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.nativeimpl.dialog.FileBrowserDialogNativeImpl
import com.nexustools.genericui.nativeimpl.dialog.StandardDialogsNativeImpl
import com.nexustools.genericui.nativeimpl.shell.ApplicationNativeImpl
import com.nexustools.genericui.nativeimpl.shell.WindowNativeImpl
import com.nexustools.genericui.nativeimpl.system.NetworkMonitorNativeImpl
import com.nexustools.genericui.nativeimpl.system.PermissionManagerNativeImpl
import com.nexustools.genericui.nativeimpl.system.SystemTrayNativeImpl
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssSelectorCompound
import com.nexustools.genericui.style.css.CssSelectorNode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class Wave14HostFactory : NativeFactory {
    override val backendTarget: BackendTarget = BackendTarget.Windows
    override val backendName: String = "wave14-style-pass-host"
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
    override fun createScrollView(tagName: String) = delegate.createScrollView(tagName)
    override fun createDivider() = delegate.createDivider()
    override fun createText(tagName: String, classPrefix: String) = delegate.createText(tagName, classPrefix)
    override fun createMarkdownView() = delegate.createMarkdownView()
    override fun createImage() = delegate.createImage()
    override fun createTable() = delegate.createTable()
    override fun createButton(classPrefix: String) = delegate.createButton(classPrefix)
    override fun createStyledButton(classPrefix: String) = delegate.createStyledButton(classPrefix)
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

private class Wave14SelectorNode(
    override val selectorTagName: String = "div",
    override val selectorId: String? = null,
    override val selectorClasses: Set<String> = emptySet(),
    override val selectorAttributes: Map<String, String> = emptyMap(),
    override val selectorIsEnabled: Boolean = true
) : CssSelectorNode {
    override var selectorParent: CssSelectorNode? = null
    private val mutableChildren = mutableListOf<Wave14SelectorNode>()
    override val selectorChildren: List<CssSelectorNode>
        get() = mutableChildren

    fun addChild(child: Wave14SelectorNode): Wave14SelectorNode {
        child.selectorParent = this
        mutableChildren.add(child)
        return child
    }
}

@JestSuite
val alienWave14StylePassAndSelectorCacheSuite: JestSuiteNode = jestSuite("AlienWave14StylePassAndSelectorCacheTest") {

    it("caches functional pseudo-class chains on CssSelectorCompound without altering data class equality or matching") {
        val root = Wave14SelectorNode(selectorTagName = "section", selectorClasses = setOf("shell"))
        val cardPrimary = root.addChild(
            Wave14SelectorNode(
                selectorTagName = "article",
                selectorId = "featured",
                selectorClasses = setOf("card", "active"),
                selectorAttributes = mapOf("data-kind" to "hero")
            )
        )
        val badge = cardPrimary.addChild(
            Wave14SelectorNode(selectorTagName = "span", selectorClasses = setOf("badge", "pill"))
        )
        val cardMuted = root.addChild(
            Wave14SelectorNode(
                selectorTagName = "article",
                selectorClasses = setOf("card", "muted"),
                selectorIsEnabled = false
            )
        )
        val trailingNote = root.addChild(
            Wave14SelectorNode(selectorTagName = "p", selectorClasses = setOf("note"))
        )

        val complexChain = CssSelectorCompound.parseChain(
            "article.card:not(.muted, [data-kind='legacy']):is(.active, .pinned):where(section > article, #other):has(> span.badge, ~ p.note)"
        )
        val adjacentHasChain = CssSelectorCompound.parseChain("article:has(+ p.note)")
        val emptyHasChain = CssSelectorCompound.parseChain("article:has(>   )")

        // Evaluate repeatedly to exercise both cold lazy initialization and warm cached chains
        repeat(5) {
            expect(CssSelectorCompound.matchesChain(complexChain, cardPrimary)).toBe(true)
            expect(CssSelectorCompound.matchesChain(complexChain, cardMuted)).toBe(false)
            expect(CssSelectorCompound.matchesChain(complexChain, badge)).toBe(false)
            expect(CssSelectorCompound.matchesChain(adjacentHasChain, cardMuted)).toBe(true)
            expect(CssSelectorCompound.matchesChain(adjacentHasChain, cardPrimary)).toBe(false)
            expect(CssSelectorCompound.matchesChain(adjacentHasChain, trailingNote)).toBe(false)
            expect(CssSelectorCompound.matchesChain(emptyHasChain, cardPrimary)).toBe(false)
        }

        // Verify data class equality, hashCode, toString, and copy depend strictly on primary constructor properties
        val rawSelector = "div:not(.hidden):is(.a, .b):where(.x, .y):has(> span.icon)"
        val evaluated = CssSelectorCompound.parseCompound(rawSelector)
        val untouched = CssSelectorCompound.parseCompound(rawSelector)

        val hostWithIcon = Wave14SelectorNode(selectorTagName = "div", selectorClasses = setOf("a", "x"))
        hostWithIcon.addChild(Wave14SelectorNode(selectorTagName = "span", selectorClasses = setOf("icon")))
        expect(CssSelectorCompound.matchesCompound(evaluated, hostWithIcon)).toBe(true)

        expect(evaluated == untouched).toBe(true)
        expect(evaluated.hashCode()).toBe(untouched.hashCode())
        expect(evaluated.toString()).toBe(untouched.toString())

        val copied = evaluated.copy(notSelectors = listOf(".a"))
        expect(copied == evaluated).toBe(false)
        expect(CssSelectorCompound.matchesCompound(copied, hostWithIcon)).toBe(false)
        expect(CssSelectorCompound.matchesCompound(evaluated, hostWithIcon)).toBe(true)
    }

    it("stepAnimationsAndRepaint wraps stepNodeAnimationsRecursive in an active style pass across deep AlienWidgetNode trees") {
        val session = AlienRenderSession(Wave14HostFactory(), 800, 600, offscreenOnly = true)
        session.styleSheets.clear()

        val depth = 40
        var parent: AlienWidgetNode = session.rootNode
        var leaf: AlienWidgetNode = session.rootNode
        for (i in 0 until depth) {
            val child = AlienWidgetNode(tagName = "div", session = session).apply {
                computedStyle = ComputedStyle(
                    display = CssDisplay.BLOCK,
                    width = CssLength.px(400),
                    height = CssLength.px(12),
                    textColor = if (i == 0) RgbaColor(20, 140, 220, 255) else null
                )
                if (i == depth - 1) {
                    hasContinuousAnimation = true
                }
            }
            parent.addChild(child)
            parent = child
            leaf = child
        }

        // Initial layout + repaint pass succeeds on the 40-level deep tree and leaves no dangling active pass
        val initialRegions = session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 16f)
        expect(initialRegions.isNotEmpty()).toBe(true)
        expect(session.activeStylePassId).toBe(-1L)
        expect(session.repaintManager.repaintFrameCount).toBe(1L)
        expect(leaf.bounds.width).toBe(400)
        expect(leaf.bounds.height).toBe(12)

        // Drain any remaining dirty regions and disable layout dirty so only stepNodeAnimationsRecursive executes
        session.repaintManager.updateTracker.drainDirtyRegions(session.viewportWidth, session.viewportHeight)
        session.isLayoutDirty = false
        leaf.hasContinuousAnimation = false

        val passBeforeStepOnly = session.beginStylePass()
        session.endStylePass()

        val noRepaintRegions = session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 16f)
        expect(noRepaintRegions.isEmpty()).toBe(true)
        expect(session.activeStylePassId).toBe(-1L)

        // stepNodeAnimationsRecursive consumed exactly one style pass ID (+1) even with layout/paint skipped
        val passAfterStepOnly = session.beginStylePass()
        session.endStylePass()
        expect(passAfterStepOnly).toBe(passBeforeStepOnly + 2L)

        // Re-running with an already-active outer style pass preserves the outer pass ID cleanly
        val outerPassId = session.beginStylePass()
        try {
            session.repaintManager.stepAnimationsAndRepaint(session, deltaMs = 16f)
            expect(session.activeStylePassId).toBe(outerPassId)
        } finally {
            session.endStylePass()
        }
        expect(session.activeStylePassId).toBe(-1L)
    }
}

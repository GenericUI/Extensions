package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.fragment.Fragment
import com.nexustools.genericui.component.fragment.FragmentContainer
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.Spacer
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.component.shell.Window
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.window.TitleBarControlsPlacement
import com.nexustools.genericui.enums.window.WindowState
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.TitleCapabilities
import com.nexustools.genericui.window.WindowChromeRole

/**
 * Self-contained lightweight windowed titlebar for floating desktop PiP windows.
 * Uses Stage A [WindowChromeRole] roles and window-drag markers directly without any
 * dependency on `:extensions:ui:overlay`.
 */
open class PipWindowTitleBar(
    enabled: Boolean = true,
    heightPx: Int = DEFAULT_HEIGHT_PX,
    title: String? = null,
    attachedWindow: IWindow? = null
) : StyledContainer(
    classPrefix = "pip-overlay-window-titlebar",
    tagName = "genericui:pip-window-title-bar"
) {

    @get:kotlin.jvm.JvmName("isTitleBarEnabled")
    @set:kotlin.jvm.JvmName("setTitleBarEnabled")
    var enabled: Boolean = enabled
        set(value) {
            if (field == value) return
            field = value
            syncFromWindow()
        }

    var heightPx: Int = heightPx
        set(value) {
            if (field == value) return
            field = value
            syncFromWindow()
        }

    var title: String? = title
        set(value) {
            if (field == value) return
            field = value
            syncFromWindow()
        }

    var onCloseAction: (() -> Unit)? = null
    var onDragMoveAction: (() -> Unit)? = null
    var onVisibilityOrHeightChanged: ((active: Boolean, effectiveHeightPx: Int) -> Unit)? = null
    internal var onChromeInteraction: ((isDoubleClick: Boolean) -> Unit)? = null
    internal var onHoverPinnedChanged: ((Boolean) -> Unit)? = null

    private var explicitBoundWindow: IWindow? = attachedWindow
    private var observedFullscreenComponent: AbstractComponent? = null
    private var observedFullscreenDisposable: Disposable? = null
    private var lastSyncedActive: Boolean? = null
    private var lastSyncedHeightPx: Int? = null
    private var lastSyncedWindow: IWindow? = null
    private var lastHudVisible: Boolean = true
    private var lastHudAlpha: Float = 1f
    private var childButtonPressed: Boolean = false
    private var titleBarBodyHovered: Boolean = false
    private var nativeControlsHovered: Boolean = false
    private var lastDispatchedHoverPinned: Boolean = false
    private var lastSyncedChromeWindow: IWindow? = null
    private var lastSyncedChromeState: com.nexustools.genericui.window.OverlayTitleBarChromeState? = null

    val attachedWindow: IWindow?
        get() = resolveAttachedWindow()

    val isWindowedTitleBarActive: Boolean
        get() = evaluateWindowedTitleBarActive(resolveAttachedWindow())

    val effectiveHeightPx: Int
        get() = if (isWindowedTitleBarActive) resolveBarHeightPx() else 0

    val resolvedControlsPlacement: TitleBarControlsPlacement
        get() = resolvePlacement(resolveCapabilities(resolveAttachedWindow()))

    val titleLabel: Text = Text("").apply {
        addClass("pip-window-title-text fw-semibold text-truncate")
        windowChromeRole = WindowChromeRole.TITLE_TEXT
        bootstrap.fontWeight = FontWeight.SEMIBOLD
        bootstrap.textOverflow = TextOverflow.ELLIPSIS
    }

    val closeButton: StyledButton = StyledButton(
        text = "✕",
        icon = null,
        type = BootstrapType.NONE,
        size = BootstrapSize.SM,
        outline = false
    ).apply {
        windowChromeRole = WindowChromeRole.CLOSE_BUTTON
        addClass("pip-window-titlebar-btn pip-window-titlebar-close")
        setAttribute("data-window-control", "close")
        onPointerDown = {
            childButtonPressed = true
            onChromeInteraction?.invoke(false)
        }
        onDoubleClick = {
            childButtonPressed = true
            onChromeInteraction?.invoke(true)
        }
        onClick = {
            childButtonPressed = false
            onChromeInteraction?.invoke(false)
            val custom = onCloseAction
            if (custom != null) {
                custom.invoke()
            } else {
                resolveAttachedWindow()?.close()
            }
        }
    }

    val controlsContainer: HStack = HStack(gapPx = 6).apply {
        addClass("pip-window-controls")
        windowChromeRole = WindowChromeRole.CONTROLS_GROUP
        bootstrap.alignItems = AlignItems.CENTER
    }

    val trailingAccessorySlot: HStack = HStack(gapPx = 4).apply {
        addClass("pip-window-trailing-accessories")
        bootstrap.alignItems = AlignItems.CENTER
    }

    val leadingSlot: HStack = HStack(gapPx = 8).apply {
        addClass("pip-window-titlebar-leading")
        windowChromeRole = WindowChromeRole.LEADING_SLOT
        bootstrap.alignItems = AlignItems.CENTER
    }

    val centerSlot: HStack = HStack(gapPx = 6).apply {
        addClass("pip-window-titlebar-center")
        windowChromeRole = WindowChromeRole.CENTER_SLOT
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.justifyContent = JustifyContent.CENTER
    }

    val trailingSlot: HStack = HStack(gapPx = 6).apply {
        addClass("pip-window-titlebar-trailing")
        windowChromeRole = WindowChromeRole.TRAILING_SLOT
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.justifyContent = JustifyContent.END
    }

    init {
        PipExtension.ensureStyleSheetRegistered()
        addClass("pip-overlay-window-titlebar gui-overlay-titlebar pip-overlay-window-titlebar-dark")
        windowChromeRole = WindowChromeRole.TITLE_BAR
        isWindowDragRegion = true
        setAttribute("data-pip-role", "window-title-bar")
        bootstrap.display = DisplayMode.FLEX
        bootstrap.flexDirection = FlexDirection.ROW
        bootstrap.alignItems = AlignItems.CENTER
        bootstrap.justifyContent = JustifyContent.BETWEEN

        controlsContainer.addChild(closeButton)
        addChild(leadingSlot)
        addChild(centerSlot)
        addChild(trailingSlot)

        onPointerDown = { ev ->
            if (consumeChildButtonPress()) {
                onChromeInteraction?.invoke(false)
            } else {
                val isMultiClick = ev.clickCount >= 2
                onChromeInteraction?.invoke(isMultiClick)
                if (isWindowedTitleBarActive && ev.button == 0 && !isMultiClick) {
                    val customDrag = onDragMoveAction
                    if (customDrag != null) {
                        customDrag.invoke()
                    } else {
                        val win = resolveAttachedWindow()
                        if (win != null && !(win is Window && !win.isWindowShown)) {
                            win.startSystemMove()
                        }
                    }
                }
            }
        }
        onClick = {
            consumeChildButtonPress()
            onChromeInteraction?.invoke(false)
        }
        onDoubleClick = {
            consumeChildButtonPress()
            onChromeInteraction?.invoke(true)
        }
        onPointerEnter = {
            if (isWindowedTitleBarActive) {
                titleBarBodyHovered = true
                reconcileHoverPinned()
            }
        }
        onPointerLeave = {
            titleBarBodyHovered = false
            reconcileHoverPinned()
        }

        syncFromWindow(attachedWindow)
    }

    fun bindWindow(window: IWindow?) {
        explicitBoundWindow = window
        syncFromWindow(window)
    }

    fun addTrailingAccessory(component: AbstractComponent) {
        if (!trailingAccessorySlot.children.contains(component)) {
            trailingAccessorySlot.addChild(component)
        }
    }

    fun removeAccessory(component: AbstractComponent) {
        if (trailingAccessorySlot.children.contains(component)) {
            trailingAccessorySlot.removeChild(component)
        }
    }

    fun resolveAttachedWindow(): IWindow? {
        explicitBoundWindow?.let { return it }
        var cur: AbstractComponent? = parent
        while (cur != null) {
            if (cur is IWindow) return cur
            if (cur is Fragment) {
                cur.hostingWindow?.let { return it }
                cur.attachedWindow?.let { return it }
            }
            if (cur is FragmentContainer) {
                cur.hostingIWindow?.let { return it }
            }
            cur = cur.parent
        }
        return null
    }

    fun syncFromWindow(window: IWindow? = null) {
        val resolvedWin = window ?: resolveAttachedWindow()
        lastSyncedWindow = resolvedWin
        attachFullscreenObserverIfNeeded(resolvedWin)

        val caps = resolveCapabilities(resolvedWin)
        val active = evaluateWindowedTitleBarActive(resolvedWin)
        val effectiveHeight = if (active) resolveBarHeightPx() else 0
        val placement = resolvePlacement(caps)

        setAttribute("data-titlebar-active", active.toString())
        setAttribute("data-height-px", effectiveHeight.toString())
        setAttribute("data-native-titlebar-controls", caps.usesNativeClientTitleBarControls.toString())
        setAttribute("data-controls-placement", placement.name)

        if (active) {
            isVisible = true
            removeClass("pip-overlay-window-titlebar-inactive")
            if (caps.prefersTranslucentCustomTitleBarBackdrop) {
                addClass("pip-overlay-window-titlebar-blurred")
            } else {
                removeClass("pip-overlay-window-titlebar-blurred")
            }
            val heightLen = CssLength.px(effectiveHeight)
            style.height = heightLen
            style.minHeight = heightLen
            style.maxHeight = heightLen

            val resolvedTitle = title?.takeIf { it.isNotBlank() }
                ?: resolvedWin?.getTitle()
                ?: ""
            if (titleLabel.text != resolvedTitle) {
                titleLabel.text = resolvedTitle
            }
            titleLabel.isVisible = !caps.usesNativeClientTitleBarTitle && resolvedTitle.isNotBlank()
            closeButton.isVisible = !caps.usesNativeClientTitleBarControls
            controlsContainer.isVisible = !caps.usesNativeClientTitleBarControls

            arrangePlacement(placement)
        } else {
            val resolvedTitle = title?.takeIf { it.isNotBlank() }
                ?: resolvedWin?.getTitle()
                ?: ""
            if (titleLabel.text != resolvedTitle) {
                titleLabel.text = resolvedTitle
            }
            isVisible = false
            clearAllHoverPins()
            addClass("pip-overlay-window-titlebar-inactive")
            style.height = CssLength.px(0)
            style.minHeight = CssLength.px(0)
            style.maxHeight = CssLength.px(0)
        }

        if (lastSyncedActive != active || lastSyncedHeightPx != effectiveHeight) {
            lastSyncedActive = active
            lastSyncedHeightPx = effectiveHeight
            onVisibilityOrHeightChanged?.invoke(active, effectiveHeight)
        }
        val isFs = resolvedWin?.let { it.isFullscreen() || it.getWindowState() == WindowState.FULLSCREEN } == true
        resolvedWin?.setOnNativeTitleBarHoverChanged { hovered ->
            if (!isDisposed) {
                nativeControlsHovered = hovered
                reconcileHoverPinned()
            }
        }
        val nextChromeState = com.nexustools.genericui.window.OverlayTitleBarChromeState(
            visible = active && lastHudVisible,
            alpha = if (active) lastHudAlpha else 0f,
            transitionDurationMs = 0,
            heightPx = effectiveHeight,
            showClose = true,
            showMinimize = false,
            showMaximize = false,
            titleText = titleLabel.text,
            isFullscreen = isFs
        )
        if (resolvedWin != null && (resolvedWin !== lastSyncedChromeWindow || !sameOverlayChromeWithoutDuration(lastSyncedChromeState, nextChromeState))) {
            lastSyncedChromeWindow = resolvedWin
            lastSyncedChromeState = nextChromeState
            resolvedWin.syncOverlayTitleBarChrome(nextChromeState)
        }
    }

    internal fun syncHudVisibilityToNativeChrome(
        visible: Boolean,
        alpha: Float,
        transitionDurationMs: Int
    ) {
        if (isDisposed) return
        val clampedAlpha = alpha.coerceIn(0f, 1f)
        lastHudVisible = visible
        lastHudAlpha = clampedAlpha
        val resolvedWin = lastSyncedWindow ?: resolveAttachedWindow() ?: return
        val active = evaluateWindowedTitleBarActive(resolvedWin)
        val isFs = resolvedWin.isFullscreen() || resolvedWin.getWindowState() == WindowState.FULLSCREEN
        val nextChromeState = com.nexustools.genericui.window.OverlayTitleBarChromeState(
            visible = active && visible,
            alpha = if (active) clampedAlpha else 0f,
            transitionDurationMs = transitionDurationMs,
            heightPx = if (active) resolveBarHeightPx() else 0,
            showClose = true,
            showMinimize = false,
            showMaximize = false,
            titleText = titleLabel.text,
            isFullscreen = isFs
        )
        lastSyncedChromeWindow = resolvedWin
        lastSyncedChromeState = nextChromeState
        resolvedWin.syncOverlayTitleBarChrome(nextChromeState)
    }

    override fun onAttachNative(impl: NativeImpl<*>) {
        super.onAttachNative(impl)
        syncFromWindow()
    }

    override fun onAncestorHierarchyChanged() {
        super.onAncestorHierarchyChanged()
        syncFromWindow()
    }

    override fun dispose() {
        clearAllHoverPins()
        lastSyncedChromeWindow = null
        lastSyncedChromeState = null
        observedFullscreenDisposable?.dispose()
        observedFullscreenDisposable = null
        observedFullscreenComponent = null
        (lastSyncedWindow ?: explicitBoundWindow)?.let { win ->
            win.setOnNativeTitleBarHoverChanged(null)
            win.syncOverlayTitleBarChrome(null)
        }
        lastSyncedWindow = null
        super.dispose()
    }

    private fun evaluateWindowedTitleBarActive(window: IWindow?): Boolean {
        if (!enabled || window == null) return false
        if (window.isFullscreen() || window.getWindowState() == WindowState.FULLSCREEN) return false
        val caps = resolveCapabilities(window)
        return caps.isTitleBarRequired && caps.supportsCustomTitleBar && caps.canEmbedComponentsInTitleBar
    }

    private fun resolveCapabilities(window: IWindow?): TitleCapabilities =
        window?.titleCapabilities
            ?: GenericUI.activeFactory?.defaultTitleCapabilities
            ?: Application.current?.mainWindow?.titleCapabilities
            ?: TitleCapabilities()

    private fun resolvePlacement(caps: TitleCapabilities): TitleBarControlsPlacement =
        when (caps.defaultControlsPlacement) {
            TitleBarControlsPlacement.LEADING -> TitleBarControlsPlacement.LEADING
            else -> TitleBarControlsPlacement.TRAILING
        }

    private fun resolveBarHeightPx(): Int {
        val win = resolveAttachedWindow()
        val preferred = win?.titleCapabilities?.preferredOverlayTitleBarHeightPx
        return if (preferred != null && win.isFullscreen() != true && heightPx == DEFAULT_HEIGHT_PX) {
            preferred.coerceAtLeast(24)
        } else {
            heightPx.coerceAtLeast(24)
        }
    }

    private fun arrangePlacement(placement: TitleBarControlsPlacement) {
        leadingSlot.clearChildren()
        centerSlot.clearChildren()
        trailingSlot.clearChildren()

        when (placement) {
            TitleBarControlsPlacement.LEADING -> {
                addClass("pip-window-titlebar-leading-placement")
                removeClass("pip-window-titlebar-trailing-placement")
                leadingSlot.addChild(controlsContainer)
                centerSlot.addChild(titleLabel)
                trailingSlot.addChild(trailingAccessorySlot)
            }
            else -> {
                addClass("pip-window-titlebar-trailing-placement")
                removeClass("pip-window-titlebar-leading-placement")
                leadingSlot.addChild(titleLabel)
                leadingSlot.addChild(Spacer.fill())
                trailingSlot.addChild(trailingAccessorySlot)
                trailingSlot.addChild(controlsContainer)
            }
        }
    }

    private fun attachFullscreenObserverIfNeeded(window: IWindow?) {
        val target = window as? AbstractComponent
        if (target === observedFullscreenComponent) return
        observedFullscreenDisposable?.dispose()
        observedFullscreenDisposable = null
        observedFullscreenComponent = null
        if (target != null && !target.isDisposed) {
            observedFullscreenComponent = target
            observedFullscreenDisposable = target.addFullscreenListener {
                syncFromWindow()
            }
        }
    }

    private fun consumeChildButtonPress(): Boolean {
        val pressed = childButtonPressed
        childButtonPressed = false
        return pressed
    }

    private fun reconcileHoverPinned() {
        val combined = titleBarBodyHovered || nativeControlsHovered
        if (combined != lastDispatchedHoverPinned) {
            lastDispatchedHoverPinned = combined
            onHoverPinnedChanged?.invoke(combined)
        }
    }

    private fun clearAllHoverPins() {
        titleBarBodyHovered = false
        nativeControlsHovered = false
        reconcileHoverPinned()
    }

    private fun sameOverlayChromeWithoutDuration(
        a: com.nexustools.genericui.window.OverlayTitleBarChromeState?,
        b: com.nexustools.genericui.window.OverlayTitleBarChromeState
    ): Boolean {
        if (a == null) return false
        return a.visible == b.visible &&
            kotlin.math.abs(a.alpha - b.alpha) < 0.002f &&
            a.heightPx == b.heightPx &&
            a.showClose == b.showClose &&
            a.showMinimize == b.showMinimize &&
            a.showMaximize == b.showMaximize &&
            a.titleText == b.titleText &&
            a.isFullscreen == b.isFullscreen
    }

    companion object {
        const val DEFAULT_HEIGHT_PX: Int = 32
    }
}

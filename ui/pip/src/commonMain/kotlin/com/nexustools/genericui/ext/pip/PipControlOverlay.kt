package com.nexustools.genericui.ext.pip

import com.nexustools.genericui.component.action.Button
import com.nexustools.genericui.component.action.styled.StyledButton
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.layout.ContainerStackingMode
import com.nexustools.genericui.component.layout.HStack
import com.nexustools.genericui.component.layout.LayerAlignment
import com.nexustools.genericui.component.layout.LayerConstraint
import com.nexustools.genericui.component.layout.LayeredContainer
import com.nexustools.genericui.component.layout.Spacer
import com.nexustools.genericui.component.layout.styled.StyledContainer
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.core.UiTimerScheduler
import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.window.IWindow
import com.nexustools.genericui.window.WindowChromeRole
import kotlin.math.hypot

/**
 * Self-contained floating Picture-in-Picture control HUD overlay extending [LayeredContainer].
 *
 * Manages drag-vs-click/double-click routing on [dragSurface], 2000ms auto-hide animations on
 * [chromeContainer], optional windowed [PipWindowTitleBar] chrome (when hosted in a desktop PiP
 * utility window), and non-window fallback chrome cleanly with zero dependencies on
 * `:extensions:ui:overlay`.
 */
class PipControlOverlay(
    var onRestoreRequested: () -> Unit = {},
    var onCloseRequested: () -> Unit = {},
    var onDragMoveRequested: () -> Unit = {},
    actions: List<PipAction> = emptyList(),
    var onPrimaryActionRequested: (() -> Unit)? = null,
    var onDoubleClickRequested: (() -> Unit)? = null
) : LayeredContainer(
    tagName = "genericui:pip-overlay",
    classPrefix = "gui-pip-overlay"
) {

    val dragSurface: Container = Container("genericui:pip-drag-surface", "pip-drag-surface").apply {
        addClass("pip-drag-surface")
        windowChromeRole = WindowChromeRole.DRAG_REGION
        isWindowDragRegion = true
        setAttribute("data-pip-drag-surface", "true")
    }

    internal val chromeContainer: LayeredContainer = LayeredContainer(
        tagName = "genericui:pip-chrome",
        classPrefix = "gui-pip-chrome"
    ).apply {
        addClass("gui-pip-chrome")
    }

    internal val topScrim: StyledContainer = StyledContainer(
        tagName = "genericui:pip-top-scrim",
        classPrefix = "pip-top-scrim"
    ).apply {
        addClass("pip-top-scrim")
    }

    private val bottomScrim: StyledContainer = StyledContainer(
        tagName = "genericui:pip-bottom-scrim",
        classPrefix = "pip-bottom-scrim"
    ).apply {
        addClass("pip-bottom-scrim")
    }

    val windowTitleBar: PipWindowTitleBar = PipWindowTitleBar(
        enabled = true,
        heightPx = PipWindowTitleBar.DEFAULT_HEIGHT_PX,
        title = null
    )

    val titleLabel: Text
        get() = if (windowTitleBar.isWindowedTitleBarActive) windowTitleBar.titleLabel else fallbackTitleLabel

    val closeButton: Button
        get() = if (windowTitleBar.isWindowedTitleBarActive) windowTitleBar.closeButton else fallbackCloseButton

    internal val fallbackTitleLabel: Text = Text("", paragraph = false, classPrefix = "pip-title").apply {
        addClass("pip-title")
        isVisible = false
    }

    val restoreButton: Button = createChromeButton(
        text = "⤢",
        tooltip = "Restore",
        role = "restore"
    ) {
        showTemporarily()
        onRestoreRequested()
    }

    internal val fallbackCloseButton: Button = createChromeButton(
        text = "✕",
        tooltip = "Close PiP",
        role = "close"
    ) {
        showTemporarily()
        onCloseRequested()
    }

    private val fallbackControlsRow: HStack = HStack(gapPx = 4).apply {
        addChild(restoreButton)
        addChild(fallbackCloseButton)
    }

    internal val topBar: HStack = HStack(gapPx = 6).apply {
        addClass("pip-top-bar")
        bootstrap.justifyContent = JustifyContent.BETWEEN
        bootstrap.alignItems = AlignItems.CENTER
        addChild(fallbackTitleLabel)
        addChild(Spacer.fill())
        addChild(fallbackControlsRow)
    }

    private val bottomBar: HStack = HStack(gapPx = 8).apply {
        addClass("pip-bottom-bar")
        bootstrap.justifyContent = JustifyContent.CENTER
        bootstrap.alignItems = AlignItems.CENTER
    }

    private val actionButtonList = mutableListOf<Button>()
    private var actionsList: List<PipAction> = emptyList()
    private var restoreMountedInTitleBar: Boolean = false
    private var autoHideTimerId: Int = -1
    private var clickDebounceTimerId: Int = -1
    private var hoverPinnedCount: Int = 0
    private var titleBarHoverPinned: Boolean = false

    private var pressActive: Boolean = false
    private var dragTriggered: Boolean = false
    private var suppressNextClickAfterDrag: Boolean = false
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var downScreenX: Float = 0f
    private var downScreenY: Float = 0f
    private var hasScreenOrigin: Boolean = false

    var customTitleBarEnabled: Boolean
        get() = windowTitleBar.enabled
        set(value) {
            windowTitleBar.enabled = value
            syncChromeMode()
        }

    val currentActions: List<PipAction>
        get() = actionsList

    val actionButtons: List<Button>
        get() = actionButtonList.toList()

    var titleText: String = ""
        private set

    var isChromeVisible: Boolean = true
        private set

    init {
        PipExtension.ensureStyleSheetRegistered()
        stackingMode = ContainerStackingMode.LAYERED
        surfaceThemeOverride = ThemeMode.DARK
        addClass("gui-pip-overlay")
        setAttribute("borderRadiusPx", "0")
        setAttribute("data-pip-overlay", "true")

        windowTitleBar.onCloseAction = {
            showTemporarily()
            onCloseRequested()
        }
        windowTitleBar.onDragMoveAction = {
            showTemporarily()
            onDragMoveRequested()
        }
        windowTitleBar.onVisibilityOrHeightChanged = { _, _ ->
            syncChromeMode()
        }
        windowTitleBar.onHoverPinnedChanged = { pinned ->
            titleBarHoverPinned = pinned
            if (pinned) {
                cancelAutoHideTimer()
                showTemporarily()
            } else {
                scheduleAutoHideTimer()
            }
        }
        windowTitleBar.onChromeInteraction = {
            cancelClickDebounceTimer()
            showTemporarily()
        }

        addLayer(dragSurface, LayerConstraint.fill(zIndex = 0))
        chromeContainer.addLayer(
            topScrim,
            LayerConstraint.float(
                alignment = LayerAlignment.TOP_START,
                zIndex = 0,
                passThroughPointerEvents = true
            )
        )
        chromeContainer.addLayer(
            bottomScrim,
            LayerConstraint.float(
                alignment = LayerAlignment.BOTTOM_START,
                zIndex = 0,
                passThroughPointerEvents = true
            )
        )
        chromeContainer.addLayer(
            topBar,
            LayerConstraint.float(alignment = LayerAlignment.TOP_START, zIndex = 1)
        )
        chromeContainer.addLayer(
            bottomBar,
            LayerConstraint.float(alignment = LayerAlignment.BOTTOM_CENTER, zIndex = 1)
        )
        chromeContainer.addLayer(
            windowTitleBar,
            LayerConstraint.float(
                alignment = LayerAlignment.TOP_START,
                offsetXPx = 0,
                offsetYPx = 0,
                zIndex = WINDOW_TITLE_BAR_Z_INDEX,
                passThroughPointerEvents = false
            )
        )
        addLayer(
            chromeContainer,
            LayerConstraint.fill(zIndex = 1, passThroughPointerEvents = true)
        )

        bindDragSurfaceHandlers()
        updateActions(actions)
        syncChromeMode()
        showTemporarily()
    }

    fun updateActions(actions: List<PipAction>) {
        actionsList = actions.toList()
        for (existing in bottomBar.children.toList()) {
            bottomBar.removeChild(existing)
            existing.dispose()
        }
        actionButtonList.clear()

        for (action in actionsList) {
            val btn = createChromeButton(
                text = glyphFor(action),
                tooltip = action.label,
                role = "action-${action.id}"
            ) {
                if (action.enabled) {
                    showTemporarily()
                    action.onTrigger()
                }
            }.apply {
                isEnabled = action.enabled
                setAttribute("data-pip-action-id", action.id)
                setAttribute("data-pip-action-icon", action.icon.name)
            }
            actionButtonList.add(btn)
            bottomBar.addChild(btn)
        }

        val hasActions = actionsList.isNotEmpty()
        bottomBar.isVisible = isChromeVisible && hasActions
        bottomScrim.isVisible = isChromeVisible && hasActions
    }

    fun setOverlayTitle(title: String) {
        val normalized = title.trim()
        titleText = normalized
        windowTitleBar.title = normalized.ifEmpty { null }
        fallbackTitleLabel.text = normalized
        syncChromeMode()
    }

    fun showTemporarily() {
        if (isDisposed) return
        applyChromeVisibility(true)
        scheduleAutoHideTimer()
    }

    fun hideChromeImmediately() {
        if (isDisposed) return
        cancelAutoHideTimer()
        applyChromeVisibility(false, instant = true)
    }

    fun syncWindowChrome(window: IWindow? = null) {
        if (isDisposed) return
        windowTitleBar.syncFromWindow(window)
        syncChromeMode()
    }

    override fun onAttachNative(impl: NativeImpl<*>) {
        super.onAttachNative(impl)
        syncWindowChrome()
    }

    override fun onAncestorHierarchyChanged() {
        super.onAncestorHierarchyChanged()
        syncWindowChrome()
    }

    override fun dispose() {
        cancelAutoHideTimer()
        cancelClickDebounceTimer()
        pressActive = false
        dragTriggered = false
        suppressNextClickAfterDrag = false
        super.dispose()
    }

    private fun bindDragSurfaceHandlers() {
        dragSurface.onPointerEnter = {
            showTemporarily()
        }
        dragSurface.onPointerDown = { event ->
            showTemporarily()
            if (event.button == 0 && event.clickCount < 2) {
                pressActive = true
                dragTriggered = false
                suppressNextClickAfterDrag = false
                downX = event.x
                downY = event.y
                downScreenX = event.screenX
                downScreenY = event.screenY
                hasScreenOrigin = (event.screenX != 0f || event.screenY != 0f)
            } else {
                pressActive = false
                dragTriggered = false
            }
        }
        dragSurface.onPointerMove = { event ->
            showTemporarily()
            if (pressActive && !dragTriggered && !isTouchPrimary()) {
                val useScreen = hasScreenOrigin && (event.screenX != 0f || event.screenY != 0f)
                val dx = if (useScreen) event.screenX - downScreenX else event.x - downX
                val dy = if (useScreen) event.screenY - downScreenY else event.y - downY
                if (hypot(dx.toDouble(), dy.toDouble()) >= DEFAULT_DRAG_SLOP_PX.toDouble()) {
                    dragTriggered = true
                    pressActive = false
                    suppressNextClickAfterDrag = true
                    cancelClickDebounceTimer()
                    onDragMoveRequested()
                }
            }
        }
        dragSurface.onPointerUp = {
            pressActive = false
            if (dragTriggered) {
                suppressNextClickAfterDrag = true
                dragTriggered = false
            }
        }
        dragSurface.onClick = {
            if (dragTriggered || suppressNextClickAfterDrag) {
                suppressNextClickAfterDrag = false
                dragTriggered = false
            } else if (isTouchPrimary()) {
                if (isChromeVisible) {
                    hideChromeImmediately()
                } else {
                    showTemporarily()
                }
            } else {
                showTemporarily()
                cancelClickDebounceTimer()
                clickDebounceTimerId = UiTimerScheduler.setTimeout(DEFAULT_CLICK_DEBOUNCE_MS) {
                    clickDebounceTimerId = -1
                    if (!isDisposed) {
                        onPrimaryActionRequested?.invoke()
                    }
                }
            }
        }
        dragSurface.onDoubleClick = {
            val blocked = dragTriggered || suppressNextClickAfterDrag
            pressActive = false
            dragTriggered = false
            suppressNextClickAfterDrag = false
            cancelClickDebounceTimer()
            if (!blocked && !isTouchPrimary()) {
                showTemporarily()
                (onDoubleClickRequested ?: onRestoreRequested).invoke()
            }
        }
    }

    private fun isWmManagingWindowChrome(): Boolean {
        val win = windowTitleBar.attachedWindow ?: return false
        val caps = win.titleCapabilities
        return caps.isTitleBarRequired && (!caps.supportsCustomTitleBar || !caps.canEmbedComponentsInTitleBar)
    }

    private fun syncChromeMode() {
        val windowedActive = windowTitleBar.isWindowedTitleBarActive
        val wmManagesChrome = !windowedActive && isWmManagingWindowChrome()
        if (windowedActive != restoreMountedInTitleBar) {
            restoreMountedInTitleBar = windowedActive
            if (windowedActive) {
                fallbackControlsRow.removeChild(restoreButton)
                restoreButton.addClass("pip-restore-btn-titlebar")
                windowTitleBar.addTrailingAccessory(restoreButton)
            } else {
                windowTitleBar.removeAccessory(restoreButton)
                restoreButton.removeClass("pip-restore-btn-titlebar")
                fallbackControlsRow.addChild(restoreButton, 0)
            }
        }
        updateTopFallbackChromeVisibility(
            visible = isChromeVisible,
            windowedActive = windowedActive,
            wmManagesChrome = wmManagesChrome
        )
    }

    private fun applyChromeVisibility(visible: Boolean, instant: Boolean = false) {
        isChromeVisible = visible
        chromeContainer.isVisible = true
        chromeContainer.removeClass(INSTANT_FADE_CLASS)
        if (visible) {
            chromeContainer.removeClass(HIDDEN_CLASS)
        } else {
            chromeContainer.addClass(HIDDEN_CLASS)
        }
        chromeContainer.setAttribute("data-hud-opacity", if (visible) "1.0" else "0.0")
        windowTitleBar.syncHudVisibilityToNativeChrome(
            visible = visible,
            alpha = if (visible) 1f else 0f,
            transitionDurationMs = if (instant) 0 else 180
        )
        val windowedActive = windowTitleBar.isWindowedTitleBarActive
        val wmManagesChrome = !windowedActive && isWmManagingWindowChrome()
        updateTopFallbackChromeVisibility(
            visible = visible,
            windowedActive = windowedActive,
            wmManagesChrome = wmManagesChrome
        )
        val showActions = visible && actionsList.isNotEmpty()
        bottomScrim.isVisible = showActions
        bottomBar.isVisible = showActions
        if (showActions) {
            bottomBar.removeClass("pip-bar-inactive")
        } else {
            bottomBar.addClass("pip-bar-inactive")
        }
    }

    private fun updateTopFallbackChromeVisibility(
        visible: Boolean,
        windowedActive: Boolean,
        wmManagesChrome: Boolean
    ) {
        val showFallbackTop = visible && !windowedActive
        fallbackTitleLabel.isVisible = showFallbackTop && !wmManagesChrome && titleText.isNotEmpty()
        fallbackCloseButton.isVisible = showFallbackTop && !wmManagesChrome
        topScrim.isVisible = showFallbackTop && !wmManagesChrome
        topBar.isVisible = showFallbackTop
        if (showFallbackTop) {
            topBar.removeClass("pip-bar-inactive")
        } else {
            topBar.addClass("pip-bar-inactive")
        }
    }

    private fun createChromeButton(
        text: String,
        tooltip: String,
        role: String,
        onClickAction: () -> Unit
    ): StyledButton = StyledButton(
        text = text,
        type = null,
        size = BootstrapSize.SM
    ).apply {
        addClass("pip-chrome-btn")
        setAttribute("data-pip-role", role)
        tooltipText = tooltip
        onPointerEnter = {
            hoverPinnedCount += 1
            cancelAutoHideTimer()
            showTemporarily()
        }
        onPointerLeave = {
            hoverPinnedCount = (hoverPinnedCount - 1).coerceAtLeast(0)
            if (hoverPinnedCount == 0 && !titleBarHoverPinned) {
                scheduleAutoHideTimer()
            }
        }
        onPointerMove = {
            cancelAutoHideTimer()
            showTemporarily()
        }
        onClick = {
            cancelClickDebounceTimer()
            onClickAction()
        }
    }

    private fun scheduleAutoHideTimer() {
        cancelAutoHideTimer()
        if (isDisposed || hoverPinnedCount > 0 || titleBarHoverPinned) return
        autoHideTimerId = UiTimerScheduler.setTimeout(AUTO_HIDE_DELAY_MS) {
            autoHideTimerId = -1
            if (!isDisposed && hoverPinnedCount == 0 && !titleBarHoverPinned) {
                applyChromeVisibility(false)
            }
        }
    }

    private fun cancelAutoHideTimer() {
        val id = autoHideTimerId
        autoHideTimerId = -1
        if (id > 0) {
            UiTimerScheduler.clearTimer(id)
        }
    }

    private fun cancelClickDebounceTimer() {
        val id = clickDebounceTimerId
        clickDebounceTimerId = -1
        if (id > 0) {
            UiTimerScheduler.clearTimer(id)
        }
    }

    private fun isTouchPrimary(): Boolean =
        GenericUI.activeFactory?.backendTarget?.isTouchPrimary == true

    private fun glyphFor(action: PipAction): String = when (action.icon) {
        PipActionIcon.PLAY -> "▶"
        PipActionIcon.PAUSE -> "⏸"
        PipActionIcon.PREVIOUS -> "⏮"
        PipActionIcon.NEXT -> "⏭"
        PipActionIcon.SKIP_BACKWARD -> "⏪"
        PipActionIcon.SKIP_FORWARD -> "⏩"
        PipActionIcon.MUTE -> "🔇"
        PipActionIcon.UNMUTE -> "🔊"
        PipActionIcon.RESTORE -> "⤢"
        PipActionIcon.CLOSE -> "✕"
        PipActionIcon.CUSTOM -> action.label.trim().take(2).ifEmpty { "•" }
    }

    companion object {
        const val AUTO_HIDE_DELAY_MS: Int = 2000
        const val DEFAULT_CLICK_DEBOUNCE_MS: Int = 250
        private const val DEFAULT_DRAG_SLOP_PX: Float = 5f
        private const val WINDOW_TITLE_BAR_Z_INDEX: Int = 25
        private const val HIDDEN_CLASS: String = "hidden"
        private const val INSTANT_FADE_CLASS: String = "pip-instant-fade"
    }
}
